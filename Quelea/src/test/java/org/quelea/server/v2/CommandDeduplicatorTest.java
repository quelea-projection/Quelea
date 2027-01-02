package org.quelea.server.v2;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CommandDeduplicatorTest {
    @Test
    void sameKeyReplaysTheResultAndRejectsDifferentCommands() {
        CommandDeduplicator guard = new CommandDeduplicator();
        AtomicInteger calls = new AtomicInteger();
        assertEquals("done", guard.execute("device-a", "key", "POST /next {}", () -> {
            calls.incrementAndGet();
            return "done";
        }));
        assertEquals("done", guard.execute("device-a", "key", "POST /next {}", () -> {
            fail("A retry must not execute again");
            return null;
        }));
        assertEquals("idempotency_conflict", assertThrows(ApiException.class,
                () -> guard.execute("device-a", "key", "POST /previous {}", () -> null)).getCode());
        assertEquals("other device", guard.execute("device-b", "key", "POST /next {}", () -> "other device"));
        assertEquals(1, calls.get());
    }

    @Test
    void concurrentRetryIsRejectedUntilTheFirstCommandCompletes() throws Exception {
        CommandDeduplicator guard = new CommandDeduplicator();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var worker = Executors.newSingleThreadExecutor();
        CompletableFuture<Object> first = CompletableFuture.supplyAsync(() -> guard.execute("a", "k", "next", () -> {
            started.countDown();
            try { release.await(); } catch (InterruptedException ex) { throw new IllegalStateException(ex); }
            return "done";
        }), worker);
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            ApiException busy = assertThrows(ApiException.class, () -> guard.execute("a", "k", "next", () -> "twice"));
            assertEquals("command_in_progress", busy.getCode());
        } finally {
            release.countDown();
            worker.shutdown();
            assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
        }
        assertEquals("done", first.get(5, TimeUnit.SECONDS));
        assertEquals("done", guard.execute("a", "k", "next", () -> "twice"));
    }

    @Test
    void startedCommandStaysProtectedUntilItFinishesEvenPastRetention() throws Exception {
        AtomicLong time = new AtomicLong();
        CommandDeduplicator guard = new CommandDeduplicator(time::get, 1, Duration.ofSeconds(1));
        var fxThread = Executors.newSingleThreadExecutor();
        FxCall fx = new FxCall(fxThread, () -> false);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger changes = new AtomicInteger();
        try {
            var timeout = assertThrows(FxCall.TimeoutException.class, () -> guard.execute("a", "k", "next", () ->
                    fx.call(() -> {
                        started.countDown();
                        release.await();
                        changes.incrementAndGet();
                        return "done";
                    }, Duration.ofMillis(300))));
            assertTrue(started.await(1, TimeUnit.SECONDS));
            assertTrue(timeout.started());
            time.addAndGet(Duration.ofHours(2).toNanos());
            assertEquals("command_in_progress", assertThrows(ApiException.class,
                    () -> guard.execute("a", "k", "next", () -> "twice")).getCode());
            assertEquals("idempotency_full", assertThrows(ApiException.class,
                    () -> guard.execute("a", "new", "next", () -> "twice")).getCode());
            release.countDown();
            fxThread.submit(() -> { }).get(5, TimeUnit.SECONDS);
            assertThrows(FxCall.TimeoutException.class, () -> guard.execute("a", "k", "next", () -> "twice"));
            assertEquals(1, changes.get());
            time.addAndGet(Duration.ofSeconds(1).toNanos());
            assertEquals("new", guard.execute("a", "k", "next", () -> "new"));
        } finally {
            release.countDown();
            fxThread.shutdownNow();
        }
    }

    @Test
    void fullCacheRejectsNewCommandsRatherThanForgettingUnexpiredKeys() {
        AtomicLong time = new AtomicLong();
        CommandDeduplicator guard = new CommandDeduplicator(time::get, 1, Duration.ofSeconds(1));
        guard.execute("a", "one", "next", () -> "done");
        assertEquals("idempotency_full", assertThrows(ApiException.class,
                () -> guard.execute("a", "two", "next", () -> "twice")).getCode());
        time.addAndGet(Duration.ofSeconds(1).toNanos());
        assertEquals("allowed", guard.execute("a", "two", "next", () -> "allowed"));
    }

    @Test
    void largeResponsesAreNotRetainedButStillCannotBeReexecuted() {
        CommandDeduplicator guard = new CommandDeduplicator();
        String result = "x".repeat(130 * 1024);
        assertEquals(result, guard.execute("a", "k", "large", () -> result));
        assertEquals("outcome_unknown", assertThrows(ApiException.class,
                () -> guard.execute("a", "k", "large", () -> "twice")).getCode());
    }
}
