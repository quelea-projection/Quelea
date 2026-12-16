package org.quelea.server.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Pairing end to end: the real server with a real registry and pairing
 * service, against a fake Quelea.
 */
class PairingApiTest {

    @TempDir
    Path dir;

    private final HttpClient http = HttpClient.newHttpClient();
    private ExecutorService dispatcher;
    private DeviceRegistry registry;
    private PairingService pairing;
    private RemoteApiServer server;

    @BeforeEach
    void setUp() throws Exception {
        dispatcher = Executors.newSingleThreadExecutor();
        registry = new DeviceRegistry(dir.resolve("devices.json"), new MutableClock(), new SecureRandom());
        pairing = new PairingService(registry);
        server = new RemoteApiServer(new RemoteApiServer.Config(0, false, "test", null), new FakeQueleaControl(),
                new RemoteEventBus(dispatcher), registry, pairing);
        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop();
        dispatcher.shutdownNow();
    }

    private HttpResponse<String> send(String method, String path, String token, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + server.getPort() + path))
                .timeout(Duration.ofSeconds(5))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonObject json(HttpResponse<String> response) {
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private static String errorCode(HttpResponse<String> response) {
        return json(response).getAsJsonObject("error").get("code").getAsString();
    }

    private String pairWithCode(String name) throws Exception {
        String code = pairing.open(Scope.CONTROL).code();
        HttpResponse<String> response = send("POST", "/api/v2/pair", null,
                "{\"code\":\"" + code + "\",\"name\":\"" + name + "\",\"platform\":\"ios\"}");
        assertEquals(200, response.statusCode(), response.body());
        return json(response).get("token").getAsString();
    }

    @Test
    void infoShowsWhetherPairingIsOpen() throws Exception {
        assertFalse(json(send("GET", "/api/v2/info", null, null)).get("pairing").getAsBoolean());
        pairing.open(Scope.CONTROL);
        assertTrue(json(send("GET", "/api/v2/info", null, null)).get("pairing").getAsBoolean());
    }

    @Test
    void pairedTokenOpensTheApi() throws Exception {
        String code = pairing.open(Scope.CONTROL).code();
        HttpResponse<String> paired = send("POST", "/api/v2/pair", null,
                "{\"code\":\"" + code + "\",\"name\":\"Arvids iPhone\",\"platform\":\"ios\"}");
        assertEquals(200, paired.statusCode());
        JsonObject body = json(paired);
        assertTrue(body.get("deviceId").getAsString().startsWith("d_"));
        assertEquals("control", body.get("scope").getAsString());
        String token = body.get("token").getAsString();

        assertEquals(200, send("GET", "/api/v2/state", token, null).statusCode());
        assertEquals(200, send("POST", "/api/v2/live/next", token, null).statusCode());
    }

    @Test
    void codePairingReportsStorageFailureWithoutIssuingAToken() throws Exception {
        String code = pairing.open(Scope.CONTROL).code();
        Path obstruction = dir.resolve("devices.json.tmp");
        Files.createDirectory(obstruction);
        HttpResponse<String> response = send("POST", "/api/v2/pair", null,
                "{\"code\":\"" + code + "\",\"name\":\"Phone\"}");
        assertEquals(503, response.statusCode());
        assertEquals("pairing_not_saved", errorCode(response));
        assertFalse(json(response).has("token"));
        assertTrue(registry.list().isEmpty());
        assertTrue(new DeviceRegistry(dir.resolve("devices.json")).list().isEmpty());
        assertFalse(pairing.isOpen());

        Files.delete(obstruction);
        String token = pairWithCode("Phone");
        assertTrue(new DeviceRegistry(dir.resolve("devices.json")).authenticate(token).isPresent());
    }

    @Test
    void approvalPairingReportsStorageFailureToPollingDevice() throws Exception {
        String id = json(send("POST", "/api/v2/pair/requests", null, "{\"name\":\"Phone\"}")).get("id").getAsString();
        Path obstruction = dir.resolve("devices.json.tmp");
        Files.createDirectory(obstruction);
        var failure = assertThrows(DeviceRegistry.PersistenceException.class, () -> pairing.approve(id, Scope.CONTROL));
        assertEquals(DeviceRegistry.PersistenceException.Operation.PAIR, failure.getOperation());
        for (int i = 0; i < 2; i++) {
            JsonObject status = json(send("GET", "/api/v2/pair/requests/" + id, null, null));
            assertEquals("storage_error", status.get("status").getAsString());
            assertTrue(status.get("device").isJsonNull());
        }
        assertTrue(registry.list().isEmpty());
        assertTrue(new DeviceRegistry(dir.resolve("devices.json")).list().isEmpty());
        Files.delete(obstruction);
        String retryId = json(send("POST", "/api/v2/pair/requests", null, "{\"name\":\"Phone\"}")).get("id").getAsString();
        pairing.approve(retryId, Scope.CONTROL);
        JsonObject approved = json(send("GET", "/api/v2/pair/requests/" + retryId, null, null));
        String token = approved.getAsJsonObject("device").get("token").getAsString();
        assertTrue(new DeviceRegistry(dir.resolve("devices.json")).authenticate(token).isPresent());
    }

    @Test
    void pairingErrors() throws Exception {
        assertEquals("pairing_closed", errorCode(send("POST", "/api/v2/pair", null,
                "{\"code\":\"ABCDEF\",\"name\":\"x\"}")));
        pairing.open(Scope.CONTROL);
        HttpResponse<String> wrong = send("POST", "/api/v2/pair", null, "{\"code\":\"ZZZZZZ\",\"name\":\"x\"}");
        assertEquals(401, wrong.statusCode());
        assertEquals("wrong_secret", errorCode(wrong));
        assertEquals(400, send("POST", "/api/v2/pair", null, "{\"code\":\"ZZZZZZ\"}").statusCode());
        assertEquals(400, send("POST", "/api/v2/pair", null, "{\"name\":\"x\"}").statusCode());
    }

    @Test
    void tooManyWrongCodesGive429() throws Exception {
        pairing.open(Scope.CONTROL);
        HttpResponse<String> last = null;
        for (int i = 0; i < PairingService.MAX_FAILURES; i++) {
            last = send("POST", "/api/v2/pair", null, "{\"code\":\"ZZZZZZ\",\"name\":\"x\"}");
        }
        assertEquals(429, last.statusCode());
        assertEquals("locked", errorCode(last));
    }

    @Test
    void passwordDoesNotPair() throws Exception {
        assertEquals(400, send("POST", "/api/v2/pair", null,
                "{\"password\":\"quelea\",\"name\":\"Laptop\",\"platform\":\"web\"}").statusCode());
    }

    @Test
    void deviceCanUnpairItself() throws Exception {
        String token = pairWithCode("Phone");
        HttpResponse<String> response = send("DELETE", "/api/v2/devices/me", token, null);
        assertEquals(200, response.statusCode());
        assertEquals(401, send("GET", "/api/v2/state", token, null).statusCode());
        assertTrue(registry.list().isEmpty());
    }

    @Test
    void failedUnpairReportsTheDeviceIsStillPairedAndCanBeRetried() throws Exception {
        String token = pairWithCode("Phone");
        Path obstruction = dir.resolve("devices.json.tmp");
        Files.createDirectory(obstruction);
        HttpResponse<String> failed = send("DELETE", "/api/v2/devices/me", token, null);
        assertEquals(503, failed.statusCode());
        assertEquals("revocation_not_saved", errorCode(failed));
        assertTrue(json(failed).getAsJsonObject("error").get("message").getAsString().contains("still paired"));
        assertEquals(200, send("GET", "/api/v2/state", token, null).statusCode());
        assertEquals(1, registry.list().size());

        Files.delete(obstruction);
        assertEquals(200, send("DELETE", "/api/v2/devices/me", token, null).statusCode());
        assertEquals(401, send("GET", "/api/v2/state", token, null).statusCode());
        assertTrue(new DeviceRegistry(dir.resolve("devices.json")).authenticate(token).isEmpty());
    }

    @Test
    void revokingClosesTheDevicesWebSocket() throws Exception {
        String token = pairWithCode("Phone");
        BlockingQueue<JsonObject> messages = new LinkedBlockingQueue<>();
        CompletableFuture<Integer> closed = new CompletableFuture<>();
        WebSocket socket = http.newWebSocketBuilder().buildAsync(
                URI.create("ws://localhost:" + server.getPort() + "/api/v2/ws"), new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                        messages.add(JsonParser.parseString(data.toString()).getAsJsonObject());
                        ws.request(1);
                        return null;
                    }

                    @Override
                    public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
                        closed.complete(statusCode);
                        return null;
                    }
                }).get(5, TimeUnit.SECONDS);
        socket.sendText("{\"type\":\"auth\",\"token\":\"" + token + "\"}", true);
        JsonObject snapshot = messages.poll(5, TimeUnit.SECONDS);
        assertNotNull(snapshot);
        assertEquals("snapshot", snapshot.get("type").getAsString());

        registry.revoke(registry.list().getFirst().id());

        JsonObject revoked = messages.poll(5, TimeUnit.SECONDS);
        assertNotNull(revoked);
        assertEquals("device.revoked", revoked.get("type").getAsString());
        assertEquals(EventHub.CLOSE_UNAUTHORIZED, closed.get(5, TimeUnit.SECONDS));
    }

    @Test
    void revokingBeforeTheDeviceIsRegisteredClosesTheAuthenticatingSocket() throws Exception {
        blockedAuthentication(1, true);
    }

    @Test
    void revokingAfterTheDeviceIsRegisteredClosesTheAuthenticatingSocket() throws Exception {
        blockedAuthentication(2, true);
    }

    @Test
    void aBlockedFinalTokenCheckStillTimesOut() throws Exception {
        blockedAuthentication(2, false);
    }

    @Test
    void revokingWhileTheSnapshotIsBeingReadDoesNotSendIt() throws Exception {
        DeviceRegistry.Paired paired = registry.pair("Phone", "test", Scope.CONTROL);
        CountDownLatch reading = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        FakeQueleaControl fake = new FakeQueleaControl();
        QueleaControl slow = (QueleaControl) java.lang.reflect.Proxy.newProxyInstance(
                QueleaControl.class.getClassLoader(), new Class<?>[]{QueleaControl.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getState")) {
                        reading.countDown();
                        if (!resume.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Snapshot test timed out");
                    }
                    try {
                        return method.invoke(fake, args);
                    } catch (java.lang.reflect.InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                });
        server.stop();
        server = new RemoteApiServer(new RemoteApiServer.Config(0, false, "test", null), slow,
                new RemoteEventBus(dispatcher), registry, pairing);
        server.start();
        BlockingQueue<JsonObject> messages = new LinkedBlockingQueue<>();
        CompletableFuture<Integer> closed = new CompletableFuture<>();
        WebSocket socket = http.newWebSocketBuilder().buildAsync(
                URI.create("ws://localhost:" + server.getPort() + "/api/v2/ws"), new WebSocket.Listener() {
                    @Override public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                        messages.add(JsonParser.parseString(data.toString()).getAsJsonObject());
                        ws.request(1);
                        return null;
                    }
                    @Override public CompletionStage<?> onClose(WebSocket ws, int code, String reason) {
                        closed.complete(code);
                        return null;
                    }
                }).get(5, TimeUnit.SECONDS);
        try {
            socket.sendText("{\"type\":\"auth\",\"token\":\"" + paired.token() + "\"}", true);
            assertTrue(reading.await(3, TimeUnit.SECONDS));
            assertTrue(registry.revoke(paired.deviceId()));
            resume.countDown();
            assertEquals(EventHub.CLOSE_UNAUTHORIZED, closed.get(3, TimeUnit.SECONDS));
            assertTrue(messages.stream().noneMatch(message -> "snapshot".equals(message.get("type").getAsString())));
        } finally {
            resume.countDown();
            socket.abort();
        }
    }

    private void blockedAuthentication(int pauseOnCall, boolean revoke) throws Exception {
        DeviceRegistry.Paired paired = registry.pair("Phone", "test", Scope.CONTROL);
        CountDownLatch checked = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        DeviceAuth delayed = new DeviceAuth() {
            @Override
            public Optional<Device> authenticate(String token) {
                Optional<Device> result = registry.authenticate(token);
                if (calls.incrementAndGet() == pauseOnCall) {
                    checked.countDown();
                    try {
                        if (!resume.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Authentication test timed out");
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(ex);
                    }
                }
                return result;
            }

            @Override
            public void addRevokedListener(Consumer<String> listener) {
                registry.addRevokedListener(listener);
            }
        };
        server.stop();
        RemoteEventBus bus = new RemoteEventBus(dispatcher);
        server = new RemoteApiServer(new RemoteApiServer.Config(0, false, "test", null), new FakeQueleaControl(),
                bus, delayed, pairing);
        server.start();
        BlockingQueue<JsonObject> messages = new LinkedBlockingQueue<>();
        CompletableFuture<Integer> closed = new CompletableFuture<>();
        WebSocket socket = http.newWebSocketBuilder().buildAsync(
                URI.create("ws://localhost:" + server.getPort() + "/api/v2/ws"), new WebSocket.Listener() {
                    @Override public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                        messages.add(JsonParser.parseString(data.toString()).getAsJsonObject());
                        ws.request(1);
                        return null;
                    }
                    @Override public CompletionStage<?> onClose(WebSocket ws, int code, String reason) {
                        closed.complete(code);
                        return null;
                    }
                    @Override public void onError(WebSocket ws, Throwable error) {
                        closed.completeExceptionally(error);
                    }
                }).get(5, TimeUnit.SECONDS);
        try {
            socket.sendText("{\"type\":\"auth\",\"token\":\"" + paired.token() + "\"}", true);
            assertTrue(checked.await(3, TimeUnit.SECONDS), "authentication did not reach the intended point");
            if (revoke) {
                assertTrue(registry.revoke(paired.deviceId()));
                resume.countDown();
                assertEquals(EventHub.CLOSE_UNAUTHORIZED, closed.get(3, TimeUnit.SECONDS));
            } else {
                assertEquals(EventHub.CLOSE_BAD_MESSAGE, closed.get(EventHub.AUTH_TIMEOUT.toSeconds() + 3, TimeUnit.SECONDS));
                resume.countDown();
            }
            bus.publish(new RemoteEvent.RecordingChanged(true));
            dispatcher.submit(() -> { }).get(5, TimeUnit.SECONDS);
            assertTrue(messages.stream().noneMatch(message -> "snapshot".equals(message.get("type").getAsString())
                    || "recording".equals(message.get("type").getAsString())),
                    "a closed connection must not receive a snapshot or later events");
            assertEquals(revoke ? 401 : 200, send("GET", "/api/v2/state", paired.token(), null).statusCode());
        } finally {
            resume.countDown();
            socket.abort();
        }
    }

    @Test
    void requestPairsOnceAllowedInQuelea() throws Exception {
        java.util.List<PairingService.Request> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
        pairing.addRequestListener(asked::add);
        HttpResponse<String> created = send("POST", "/api/v2/pair/requests", null,
                "{\"name\":\"Pixel\",\"platform\":\"android\"}");
        assertEquals(200, created.statusCode(), created.body());
        String id = json(created).get("id").getAsString();
        assertEquals(1, asked.size());
        assertEquals("Pixel", asked.get(0).name());
        assertNotNull(asked.get(0).address());

        assertEquals("pending", json(send("GET", "/api/v2/pair/requests/" + id, null, null)).get("status").getAsString());
        assertEquals("busy", errorCode(send("POST", "/api/v2/pair/requests", null, "{\"name\":\"Other\"}")),
                "one request at a time");

        pairing.approve(id, Scope.CONTROL);
        JsonObject approved = json(send("GET", "/api/v2/pair/requests/" + id, null, null));
        assertEquals("approved", approved.get("status").getAsString());
        String token = approved.getAsJsonObject("device").get("token").getAsString();
        assertEquals(200, send("GET", "/api/v2/state", token, null).statusCode());
        assertEquals("expired", json(send("GET", "/api/v2/pair/requests/" + id, null, null)).get("status").getAsString(),
                "the token is handed out once");
    }

    @Test
    void pollingDuringDeviceRegistrationDoesNotReportExpired() throws Exception {
        String id = json(send("POST", "/api/v2/pair/requests", null, "{\"name\":\"Pixel\"}")).get("id").getAsString();
        CountDownLatch registering = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        registry.addChangeListener(() -> {
            registering.countDown();
            try {
                if (!finish.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Registration test timed out");
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            }
        });
        ExecutorService worker = Executors.newSingleThreadExecutor();
        CompletableFuture<DeviceRegistry.Paired> approval = CompletableFuture.supplyAsync(
                () -> pairing.approve(id, Scope.CONTROL), worker);
        try {
            assertTrue(registering.await(5, TimeUnit.SECONDS));
            JsonObject status = json(send("GET", "/api/v2/pair/requests/" + id, null, null));
            assertEquals("pending", status.get("status").getAsString());
        } finally {
            finish.countDown();
            worker.shutdown();
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
        }
        DeviceRegistry.Paired device = approval.get(5, TimeUnit.SECONDS);
        JsonObject status = json(send("GET", "/api/v2/pair/requests/" + id, null, null));
        assertEquals("approved", status.get("status").getAsString());
        assertEquals(device.token(), status.getAsJsonObject("device").get("token").getAsString());
        assertEquals(200, send("GET", "/api/v2/state", device.token(), null).statusCode());
    }

    @Test
    void deniedRequestBlocksTheAddressForAWhile() throws Exception {
        String id = json(send("POST", "/api/v2/pair/requests", null, "{\"name\":\"Pixel\"}")).get("id").getAsString();
        pairing.deny(id);
        assertEquals("denied", json(send("GET", "/api/v2/pair/requests/" + id, null, null)).get("status").getAsString());
        assertEquals("locked", errorCode(send("POST", "/api/v2/pair/requests", null, "{\"name\":\"Pixel\"}")));
    }

    @Test
    void cancelledRequestStopsWaiting() throws Exception {
        String id = json(send("POST", "/api/v2/pair/requests", null, "{\"name\":\"Pixel\"}")).get("id").getAsString();
        assertEquals(200, send("DELETE", "/api/v2/pair/requests/" + id, null, null).statusCode());
        assertEquals(null, pairing.pendingRequest());
        assertEquals(null, pairing.approve(id, Scope.CONTROL), "nothing left to allow");
    }
}
