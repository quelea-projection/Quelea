package org.quelea.server.v2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Path;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PairingServiceTest {

    @TempDir
    Path dir;

    private final MutableClock clock = new MutableClock();
    private DeviceRegistry registry;
    private PairingService pairing;

    @BeforeEach
    void setUp() {
        registry = new DeviceRegistry(dir.resolve("devices.json"), clock, new SecureRandom());
        pairing = new PairingService(registry, clock, new SecureRandom());
    }

    private PairingService.Failure failure(Runnable attempt) {
        return assertThrows(PairingService.PairingException.class, attempt::run).getFailure();
    }

    @Test
    void codeLooksRightAndPairsOnce() {
        PairingService.OpenCode code = pairing.open(Scope.CONTROL);
        assertTrue(code.code().matches("[2-9A-HJKMNP-Z]{6}"), code.code());
        assertTrue(pairing.isOpen());

        DeviceRegistry.Paired paired = pairing.pairWithCode(code.code().toLowerCase(), "Phone", "ios");
        assertEquals(Scope.CONTROL, paired.scope());
        assertTrue(registry.authenticate(paired.token()).isPresent());
        assertFalse(pairing.isOpen(), "one code, one device");
        assertEquals(PairingService.Failure.CLOSED, failure(() -> pairing.pairWithCode(code.code(), "Other", "ios")));
    }

    @Test
    void viewOnlyCodeGivesViewScope() {
        PairingService.OpenCode code = pairing.open(Scope.VIEW);
        assertEquals(Scope.VIEW, pairing.pairWithCode(code.code(), "Stage", "android").scope());
    }

    @Test
    void codeExpires() {
        PairingService.OpenCode code = pairing.open(Scope.CONTROL);
        clock.advance(PairingService.CODE_LIFETIME);
        assertFalse(pairing.isOpen());
        assertEquals(PairingService.Failure.CLOSED, failure(() -> pairing.pairWithCode(code.code(), "Phone", "ios")));
    }

    @Test
    void fiveWrongCodesClosePairing() {
        PairingService.OpenCode code = pairing.open(Scope.CONTROL);
        for (int i = 1; i < PairingService.MAX_FAILURES; i++) {
            assertEquals(PairingService.Failure.WRONG, failure(() -> pairing.pairWithCode("ZZZZZZ", "x", "x")));
        }
        assertEquals(PairingService.Failure.LOCKED, failure(() -> pairing.pairWithCode("ZZZZZZ", "x", "x")));
        assertEquals(PairingService.Failure.CLOSED, failure(() -> pairing.pairWithCode(code.code(), "x", "x")),
                "even the right code no longer works");

        PairingService.OpenCode reopened = pairing.open(Scope.CONTROL);
        assertTrue(pairing.pairWithCode(reopened.code(), "x", "x").token().length() > 0);
    }

    @Test
    void closeStopsTheCode() {
        PairingService.OpenCode code = pairing.open(Scope.CONTROL);
        pairing.close();
        assertEquals(PairingService.Failure.CLOSED, failure(() -> pairing.pairWithCode(code.code(), "x", "x")));
    }

    @Test
    void listenersHearAboutPairing() {
        List<String> names = new ArrayList<>();
        pairing.addPairedListener(paired -> names.add(paired.name()));
        pairing.pairWithCode(pairing.open(Scope.CONTROL).code(), "Phone", "ios");
        assertEquals(List.of("Phone"), names);
    }

    @Test
    void requestExpiresUnanswered() {
        PairingService.Request request = pairing.request("Phone", "ios", "10.0.0.5");
        assertEquals(PairingService.RequestState.PENDING, pairing.requestStatus(request.id()).state());
        clock.advance(PairingService.REQUEST_LIFETIME);
        assertEquals(PairingService.RequestState.EXPIRED, pairing.requestStatus(request.id()).state());
        assertEquals(null, pairing.approve(request.id(), Scope.CONTROL));
        // Someone else may ask now.
        pairing.request("Tablet", "android", "10.0.0.6");
    }

    @Test
    void viewOnlyApprovalGivesViewScope() {
        PairingService.Request request = pairing.request("Stage", "android", null);
        DeviceRegistry.Paired paired = pairing.approve(request.id(), Scope.VIEW);
        assertEquals(Scope.VIEW, paired.scope());
        assertEquals(paired, pairing.requestStatus(request.id()).paired());
    }

    @Test
    void deniedAddressMayAskAgainLater() {
        pairing.deny(pairing.request("Phone", "ios", "10.0.0.5").id());
        assertEquals(PairingService.Failure.LOCKED, failure(() -> pairing.request("Phone", "ios", "10.0.0.5")));
        pairing.request("Other", "ios", "10.0.0.6");
        pairing.cancel(pairing.pendingRequest().id());
        clock.advance(PairingService.DENIED_LOCKOUT);
        pairing.request("Phone", "ios", "10.0.0.5");
    }

    @Test
    void pollingDuringApprovalRemainsPendingUntilTheTokenIsReady() throws Exception {
        var request = pairing.request("Phone", "ios", "10.0.0.5");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        blockFirstRegistryChange(entered, release);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CompletableFuture<DeviceRegistry.Paired> approval = CompletableFuture.supplyAsync(
                () -> pairing.approve(request.id(), Scope.CONTROL), executor);
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertEquals(PairingService.RequestState.PENDING, pairing.requestStatus(request.id()).state());
            assertEquals(PairingService.Failure.BUSY, failure(() -> pairing.request("Other", "web", null)));
            assertNull(pairing.approve(request.id(), Scope.CONTROL), "an approval must not be started twice");
            clock.advance(PairingService.REQUEST_LIFETIME);
            assertEquals(PairingService.RequestState.PENDING, pairing.requestStatus(request.id()).state(),
                    "expiry applies while waiting for a decision, not after approval has started");
        } finally {
            release.countDown();
            executor.shutdown();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
        DeviceRegistry.Paired device = approval.get(5, TimeUnit.SECONDS);
        assertEquals(device, pairing.requestStatus(request.id()).paired());
        assertTrue(registry.authenticate(device.token()).isPresent());
        assertEquals(PairingService.RequestState.EXPIRED, pairing.requestStatus(request.id()).state());
    }

    @Test
    void cancellationDuringApprovalDoesNotLeaveAPairedDevice() throws Exception {
        var request = pairing.request("Phone", "ios", "10.0.0.5");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        blockFirstRegistryChange(entered, release);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CompletableFuture<DeviceRegistry.Paired> approval = CompletableFuture.supplyAsync(
                () -> pairing.approve(request.id(), Scope.CONTROL), executor);
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            pairing.cancel(request.id());
            assertEquals(PairingService.RequestState.EXPIRED, pairing.requestStatus(request.id()).state());
        } finally {
            release.countDown();
            executor.shutdown();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
        assertNull(approval.get(5, TimeUnit.SECONDS));
        assertTrue(registry.list().isEmpty());
        pairing.request("Other", "web", null);
    }

    @Test
    void failedRevocationAfterCancellingAnApprovalIsReported() throws Exception {
        var request = pairing.request("Phone", "ios", "10.0.0.5");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        blockFirstRegistryChange(entered, release);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CompletableFuture<DeviceRegistry.Paired> approval = CompletableFuture.supplyAsync(
                () -> pairing.approve(request.id(), Scope.CONTROL), executor);
        Path obstruction = dir.resolve("devices.json.tmp");
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            pairing.cancel(request.id());
            Files.createDirectory(obstruction);
            release.countDown();
            var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> approval.get(5, TimeUnit.SECONDS));
            assertTrue(failure.getCause() instanceof DeviceRegistry.PersistenceException);
            assertEquals(1, registry.list().size(), "the unrevoked device remains visible for the operator");
            Files.delete(obstruction);
            assertTrue(registry.revoke(registry.list().getFirst().id()));
            assertTrue(registry.list().isEmpty());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void cancellingAnUnclaimedApprovalRevokesIt() {
        var request = pairing.request("Phone", "ios", "10.0.0.5");
        var device = pairing.approve(request.id(), Scope.CONTROL);
        pairing.cancel(request.id());
        assertEquals(PairingService.RequestState.EXPIRED, pairing.requestStatus(request.id()).state());
        assertTrue(registry.authenticate(device.token()).isEmpty());
    }

    @Test
    void failedCancellationOfAnUnclaimedApprovalCanBeRetried() throws Exception {
        var request = pairing.request("Phone", "ios", "10.0.0.5");
        var device = pairing.approve(request.id(), Scope.CONTROL);
        Path obstruction = dir.resolve("devices.json.tmp");
        Files.createDirectory(obstruction);
        assertThrows(DeviceRegistry.PersistenceException.class, () -> pairing.cancel(request.id()));
        assertTrue(registry.authenticate(device.token()).isPresent());
        assertEquals(PairingService.RequestState.CANCEL_FAILED, pairing.requestStatus(request.id()).state());
        assertNull(pairing.requestStatus(request.id()).paired());
        clock.advance(PairingService.REQUEST_LIFETIME.plusSeconds(1));
        assertEquals(PairingService.RequestState.CANCEL_FAILED, pairing.requestStatus(request.id()).state());
        Files.delete(obstruction);
        pairing.cancel(request.id());
        assertTrue(registry.authenticate(device.token()).isEmpty());
        assertEquals(PairingService.RequestState.EXPIRED, pairing.requestStatus(request.id()).state());
        assertTrue(new DeviceRegistry(dir.resolve("devices.json")).authenticate(device.token()).isEmpty());
    }

    @Test
    void cancellationAfterTheTokenIsCollectedDoesNotRevokeIt() {
        var request = pairing.request("Phone", "ios", "10.0.0.5");
        var device = pairing.approve(request.id(), Scope.CONTROL);
        assertEquals(device, pairing.requestStatus(request.id()).paired());
        pairing.cancel(request.id());
        assertTrue(registry.authenticate(device.token()).isPresent());
    }

    @Test
    void failureBeforeDeviceRegistrationDoesNotBlockAnotherRequest() {
        SecureRandom broken = new SecureRandom() {
            @Override public void nextBytes(byte[] bytes) { throw new IllegalStateException("Random generator failed"); }
        };
        DeviceRegistry failingRegistry = new DeviceRegistry(dir.resolve("failing.json"), clock, broken);
        PairingService service = new PairingService(failingRegistry, clock, new SecureRandom());
        var request = service.request("Phone", "ios", null);
        assertThrows(IllegalStateException.class, () -> service.approve(request.id(), Scope.CONTROL));
        assertEquals(PairingService.RequestState.EXPIRED, service.requestStatus(request.id()).state());
        service.request("Other", "web", null);
    }

    @Test
    void failingRegistryListenerDoesNotLoseAnApproval() {
        registry.addChangeListener(() -> { throw new IllegalStateException("Listener failed"); });
        var request = pairing.request("Phone", "ios", null);
        var device = pairing.approve(request.id(), Scope.CONTROL);
        assertEquals(device, pairing.requestStatus(request.id()).paired());
        assertTrue(registry.authenticate(device.token()).isPresent());
    }

    @Test
    void tokenIsAvailableWhilePairingListenersRun() throws Exception {
        var request = pairing.request("Phone", "ios", null);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        pairing.addPairedListener(device -> {
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Listener test timed out");
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            }
        });
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CompletableFuture<DeviceRegistry.Paired> approval = CompletableFuture.supplyAsync(
                () -> pairing.approve(request.id(), Scope.CONTROL), executor);
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            var status = pairing.requestStatus(request.id());
            assertEquals(PairingService.RequestState.APPROVED, status.state());
            assertTrue(registry.authenticate(status.paired().token()).isPresent());
        } finally {
            release.countDown();
            executor.shutdown();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
        assertEquals("Phone", approval.get(5, TimeUnit.SECONDS).name());
    }

    private void blockFirstRegistryChange(CountDownLatch entered, CountDownLatch release) {
        AtomicBoolean first = new AtomicBoolean(true);
        registry.addChangeListener(() -> {
            if (first.getAndSet(false)) {
                entered.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting for test");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
            }
        });
    }
}
