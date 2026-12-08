package org.quelea.services.utils;

import com.sun.jna.Native;
import com.sun.jna.Platform;
import com.sun.jna.win32.StdCallLibrary;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class DisplayAwakeTest {
    @Test
    void holdsAndReleasesOnTheSameThread() throws Exception {
        CountDownLatch acquired = new CountDownLatch(1);
        CountDownLatch released = new CountDownLatch(1);
        AtomicReference<Thread> owner = new AtomicReference<>();
        AtomicReference<Thread> releaser = new AtomicReference<>();
        DisplayAwake awake = DisplayAwake.start(() -> {
            owner.set(Thread.currentThread());
            acquired.countDown();
            return () -> { releaser.set(Thread.currentThread()); released.countDown(); };
        });
        try {
            Assertions.assertTrue(acquired.await(5, TimeUnit.SECONDS));
            Assertions.assertEquals(1, released.getCount());
        } finally {
            awake.close();
        }
        Assertions.assertTrue(released.await(5, TimeUnit.SECONDS));
        Assertions.assertSame(owner.get(), releaser.get());
        awake.close(); // safe when JavaFX stop and the shutdown hook both run
    }

    public interface WindowsPower extends StdCallLibrary {
        int SetThreadExecutionState(int flags);
    }

    @Test
    void windowsCanAcquireAndReleaseDisplayRequest() throws Exception {
        Assumptions.assumeTrue(Platform.isWindows());
        var acquire = DisplayAwake.class.getDeclaredMethod("inhibit");
        acquire.setAccessible(true);
        WindowsPower power = Native.load("kernel32", WindowsPower.class);
        int continuous = 0x80000000;
        try (AutoCloseable ignored = (AutoCloseable) acquire.invoke(null)) {
            Assertions.assertEquals(3, power.SetThreadExecutionState(continuous | 3) & 3);
        }
        Assertions.assertEquals(0, power.SetThreadExecutionState(continuous) & 3);
    }
}
