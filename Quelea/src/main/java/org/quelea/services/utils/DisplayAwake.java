package org.quelea.services.utils;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import com.sun.jna.Platform;
import com.sun.jna.Pointer;
import com.sun.jna.win32.StdCallLibrary;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Keeps the display awake until Quelea exits, without changing power settings. */
public final class DisplayAwake implements AutoCloseable {
    private static final Logger LOGGER = LoggerUtils.getLogger();
    private final CountDownLatch release = new CountDownLatch(1);
    private final Thread worker;

    @FunctionalInterface
    interface Acquire {
        AutoCloseable acquire() throws Exception;
    }

    private DisplayAwake(Acquire acquire) {
        worker = new Thread(() -> {
            try (AutoCloseable ignored = acquire.acquire()) {
                release.await();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } catch (Exception | LinkageError ex) {
                LOGGER.log(Level.WARNING, "Could not prevent the display from sleeping", ex);
            }
        }, "display-awake");
        worker.setDaemon(true);
        worker.start();
    }

    public static DisplayAwake start() {
        return new DisplayAwake(DisplayAwake::inhibit);
    }

    static DisplayAwake start(Acquire acquire) {
        return new DisplayAwake(acquire);
    }

    @Override
    public void close() {
        release.countDown();
        try {
            worker.join(2000);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static AutoCloseable inhibit() throws IOException {
        if (Platform.isWindows()) {
            WindowsPower power = Native.load("kernel32", WindowsPower.class);
            int continuous = 0x80000000;
            if (power.SetThreadExecutionState(continuous | 0x00000002 | 0x00000001) == 0) {
                throw new IOException("SetThreadExecutionState failed: " + Native.getLastError());
            }
            // Windows associates the request with the calling thread.
            return () -> power.SetThreadExecutionState(continuous);
        }
        if (Platform.isMac()) {
            Process process = new ProcessBuilder("/usr/bin/caffeinate", "-di", "-w",
                    Long.toString(ProcessHandle.current().pid())).start();
            return process::destroy;
        }
        if (Platform.isLinux()) {
            return inhibitLinux();
        }
        throw new IOException("Unsupported operating system");
    }

    private interface WindowsPower extends StdCallLibrary {
        int SetThreadExecutionState(int flags);
    }

    private interface Gio extends Library {
        Pointer g_bus_get_sync(int busType, Pointer cancellable, Pointer error);
        Pointer g_dbus_connection_call_sync(Pointer connection, String busName, String path,
                String iface, String method, Pointer parameters, Pointer replyType,
                int flags, int timeout, Pointer cancellable, Pointer error);
    }

    private interface Glib extends Library {
        Pointer g_variant_new_string(String value);
        Pointer g_variant_new_uint32(int value);
        Pointer g_variant_new_variant(Pointer value);
        Pointer g_variant_new_dict_entry(Pointer key, Pointer value);
        Pointer g_variant_type_new(String type);
        void g_variant_type_free(Pointer type);
        Pointer g_variant_new_array(Pointer elementType, Pointer[] children, NativeLong length);
        Pointer g_variant_new_tuple(Pointer[] children, NativeLong length);
        Pointer g_variant_get_child_value(Pointer value, NativeLong index);
        int g_variant_get_uint32(Pointer value);
        String g_variant_get_string(Pointer value, Pointer length);
        void g_variant_unref(Pointer value);
    }

    private interface GObject extends Library {
        void g_object_unref(Pointer object);
    }

    private static AutoCloseable inhibitLinux() throws IOException {
        Gio gio = Native.load("gio-2.0", Gio.class);
        Glib glib = Native.load("glib-2.0", Glib.class);
        GObject objects = Native.load("gobject-2.0", GObject.class);
        Pointer connection = gio.g_bus_get_sync(2, null, null); // session bus
        if (connection == null) throw new IOException("No desktop session bus");
        String service = "org.freedesktop.ScreenSaver";
        String path = "/org/freedesktop/ScreenSaver";
        Pointer args = glib.g_variant_new_tuple(new Pointer[]{glib.g_variant_new_string("Quelea"),
            glib.g_variant_new_string("Presentation in progress")}, new NativeLong(2));
        Pointer reply = gio.g_dbus_connection_call_sync(connection, service, path, service,
                "Inhibit", args, null, 0, 3000, null, null);
        if (reply == null) {
            try {
                return inhibitPortal(gio, glib, objects, connection);
            } catch (IOException | RuntimeException | LinkageError ex) {
                objects.g_object_unref(connection);
                throw ex;
            }
        }
        Pointer cookieValue = glib.g_variant_get_child_value(reply, new NativeLong(0));
        int cookie = glib.g_variant_get_uint32(cookieValue);
        glib.g_variant_unref(cookieValue);
        glib.g_variant_unref(reply);
        return () -> {
            try {
                Pointer releaseArgs = glib.g_variant_new_tuple(new Pointer[]{glib.g_variant_new_uint32(cookie)}, new NativeLong(1));
                Pointer released = gio.g_dbus_connection_call_sync(connection, service, path, service,
                        "UnInhibit", releaseArgs, null, 0, 1000, null, null);
                if (released != null) glib.g_variant_unref(released);
            } finally {
                objects.g_object_unref(connection);
            }
        };
    }

    /** The portal is accessible to sandboxed apps when direct D-Bus is not. */
    private static AutoCloseable inhibitPortal(Gio gio, Glib glib, GObject objects, Pointer connection) throws IOException {
        String service = "org.freedesktop.portal.Desktop";
        Pointer entry = glib.g_variant_new_dict_entry(glib.g_variant_new_string("reason"),
                glib.g_variant_new_variant(glib.g_variant_new_string("Presentation in progress")));
        Pointer type = glib.g_variant_type_new("{sv}");
        Pointer options;
        try {
            options = glib.g_variant_new_array(type, new Pointer[]{entry}, new NativeLong(1));
        } finally {
            glib.g_variant_type_free(type);
        }
        Pointer args = glib.g_variant_new_tuple(new Pointer[]{glib.g_variant_new_string(""),
            glib.g_variant_new_uint32(12), options}, new NativeLong(3)); // suspend and idle
        Pointer reply = gio.g_dbus_connection_call_sync(connection, service, "/org/freedesktop/portal/desktop",
                "org.freedesktop.portal.Inhibit", "Inhibit", args, null, 0, 3000, null, null);
        if (reply == null) throw new IOException("Desktop did not accept idle inhibition");
        Pointer handleValue = glib.g_variant_get_child_value(reply, new NativeLong(0));
        String handle = glib.g_variant_get_string(handleValue, null);
        glib.g_variant_unref(handleValue);
        glib.g_variant_unref(reply);
        return () -> {
            try {
                Pointer released = gio.g_dbus_connection_call_sync(connection, service, handle,
                        "org.freedesktop.portal.Request", "Close", null, null, 0, 1000, null, null);
                if (released != null) glib.g_variant_unref(released);
            } finally {
                objects.g_object_unref(connection);
            }
        };
    }
}
