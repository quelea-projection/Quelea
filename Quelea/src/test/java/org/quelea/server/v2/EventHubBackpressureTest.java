package org.quelea.server.v2;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.eclipse.jetty.websocket.api.Callback;
import org.eclipse.jetty.websocket.api.Session;
import org.junit.jupiter.api.Test;

class EventHubBackpressureTest {
    private static final DeviceAuth AUTH = token -> Optional.of(new DeviceAuth.Device("d", "phone", Scope.CONTROL));

    /** A session whose writes only finish when the test completes their callback. */
    private static final class SlowSession {
        final List<String> writes = new ArrayList<>();
        final List<Callback> callbacks = new ArrayList<>();
        boolean open = true;
        int closeCode;
        final Session session = (Session) Proxy.newProxyInstance(Session.class.getClassLoader(),
                new Class<?>[]{Session.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "isOpen" -> open;
                    case "sendText" -> {
                        writes.add((String) args[0]);
                        callbacks.add((Callback) args[1]);
                        yield null;
                    }
                    case "close" -> {
                        open = false;
                        closeCode = (int) args[0];
                        yield null;
                    }
                    default -> null;
                });
    }

    @Test
    void sendsInOrderAndClosesAClientWhoseSendQueueFills() {
        var dispatcher = Executors.newSingleThreadExecutor();
        EventHub hub = new EventHub(new FakeQueleaControl(), AUTH, new RemoteEventBus(dispatcher));
        try {
            SlowSession socket = new SlowSession();
            EventHub.Client client = hub.new Client(false);
            client.onWebSocketOpen(socket.session);
            client.onWebSocketText("{\"type\":\"auth\",\"token\":\"t\"}");
            client.deliver(1, "event-1", true);
            client.deliver(2, "event-2", true);
            assertEquals(1, socket.writes.size(), "only one write may be in flight");
            socket.callbacks.get(0).succeed();
            assertEquals("event-1", socket.writes.get(1));
            socket.callbacks.get(1).succeed();
            assertEquals("event-2", socket.writes.get(2));
            for (int i = 0; i < EventHub.MAX_PENDING_MESSAGES; i++) {
                client.deliver(3 + i, "event", true);
            }
            assertEquals(EventHub.CLOSE_SLOW_CLIENT, socket.closeCode);
            assertEquals(0, hub.clientCount());
            socket.callbacks.get(2).succeed(); // late callbacks after close are harmless
        } finally {
            hub.close();
            dispatcher.shutdownNow();
        }
    }

    @Test
    void snapshotBufferIsAlsoBounded() throws Exception {
        var dispatcher = Executors.newSingleThreadExecutor();
        var worker = Executors.newSingleThreadExecutor();
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        FakeQueleaControl fake = new FakeQueleaControl();
        QueleaControl slow = (QueleaControl) Proxy.newProxyInstance(QueleaControl.class.getClassLoader(),
                new Class<?>[]{QueleaControl.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getState")) {
                        reading.countDown();
                        release.await();
                    }
                    try { return method.invoke(fake, args); }
                    catch (java.lang.reflect.InvocationTargetException ex) { throw ex.getCause(); }
                });
        EventHub hub = new EventHub(slow, AUTH, new RemoteEventBus(dispatcher));
        try {
            SlowSession socket = new SlowSession();
            EventHub.Client client = hub.new Client(false);
            client.onWebSocketOpen(socket.session);
            var task = worker.submit(() -> client.onWebSocketText("{\"type\":\"auth\",\"token\":\"t\"}"));
            assertTrue(reading.await(5, TimeUnit.SECONDS));
            for (int i = 0; i <= EventHub.MAX_PENDING_MESSAGES; i++) client.deliver(i + 1, "event", true);
            assertEquals(EventHub.CLOSE_SLOW_CLIENT, socket.closeCode);
            release.countDown();
            task.get(5, TimeUnit.SECONDS);
            assertTrue(socket.writes.isEmpty());
        } finally {
            release.countDown();
            hub.close();
            worker.shutdownNow();
            dispatcher.shutdownNow();
        }
    }

    @Test
    void oversizedMessageAndDispatcherOverflowDisconnectClients() {
        var dispatcher = Executors.newSingleThreadExecutor();
        EventHub hub = new EventHub(new FakeQueleaControl(), AUTH, new RemoteEventBus(dispatcher));
        try {
            SlowSession slow = new SlowSession();
            EventHub.Client first = hub.new Client(false);
            first.onWebSocketOpen(slow.session);
            first.onWebSocketText("{\"type\":\"auth\",\"token\":\"t\"}");
            first.deliver(1, "x".repeat(EventHub.MAX_PENDING_BYTES + 1), true);
            assertEquals(EventHub.CLOSE_SLOW_CLIENT, slow.closeCode);

            SlowSession connected = new SlowSession();
            EventHub.Client second = hub.new Client(false);
            second.onWebSocketOpen(connected.session);
            second.onWebSocketText("{\"type\":\"auth\",\"token\":\"t\"}");
            hub.onOverflow();
            assertEquals(EventHub.CLOSE_SLOW_CLIENT, connected.closeCode);
            assertEquals(0, hub.clientCount());
        } finally {
            hub.close();
            dispatcher.shutdownNow();
        }
    }
}
