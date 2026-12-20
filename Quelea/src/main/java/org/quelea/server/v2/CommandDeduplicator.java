/*
 * This file is part of Quelea, free projection software for churches.
 * It is distributed under the GNU General Public License, version 3 or later.
 */
package org.quelea.server.v2;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Remembers keyed commands so a retry cannot execute the same action twice. */
final class CommandDeduplicator {
    static final Duration RETENTION = Duration.ofMinutes(30);
    private static final int MAX_ENTRIES = 4096;
    private static final int MAX_RESULT_BYTES = 16 * 1024;

    private record Key(String device, String request) { }
    private record Outcome(Object value, RuntimeException error) {
        Object get() {
            if (error != null) throw error;
            return value;
        }
    }
    private static final class Entry {
        final String fingerprint;
        Outcome outcome;
        long finishedAt;
        Entry(String fingerprint) { this.fingerprint = fingerprint; }
    }

    private final Map<Key, Entry> entries = new HashMap<>();
    private final LongSupplier clock;
    private final int limit;
    private final long retentionNanos;

    CommandDeduplicator() {
        this(System::nanoTime, MAX_ENTRIES, RETENTION);
    }

    CommandDeduplicator(LongSupplier clock, int limit, Duration retention) {
        this.clock = clock;
        this.limit = limit;
        this.retentionNanos = retention.toNanos();
    }

    Object execute(String device, String key, String request, Supplier<Object> action) {
        if (key == null || !key.matches("[A-Za-z0-9_-]{1,128}")) {
            throw ApiException.badRequest("Idempotency-Key must contain 1 to 128 letters, numbers, hyphens or underscores");
        }
        Key identity = new Key(device, key);
        String fingerprint = digest(request);
        Entry entry;
        synchronized (this) {
            long now = clock.getAsLong();
            entries.values().removeIf(e -> e.outcome != null && now - e.finishedAt >= retentionNanos);
            entry = entries.get(identity);
            if (entry != null) {
                if (!entry.fingerprint.equals(fingerprint)) {
                    throw new ApiException(409, "idempotency_conflict", "This request key was used for a different command");
                }
                if (entry.outcome == null) {
                    throw new ApiException(409, "command_in_progress", "The original command is still running");
                }
                return entry.outcome.get();
            }
            if (entries.size() >= limit) {
                throw new ApiException(503, "idempotency_full", "Too many recent commands; try again later");
            }
            entry = new Entry(fingerprint);
            entries.put(identity, entry);
        }

        try {
            Object result = action.get();
            Outcome remembered = Json.write(result).getBytes(StandardCharsets.UTF_8).length <= MAX_RESULT_BYTES
                    ? new Outcome(result, null)
                    : new Outcome(null, outcomeUnknown("The original response was too large to retain; check the current state"));
            finish(entry, remembered);
            return result;
        } catch (FxCall.TimeoutException ex) {
            finishAfterTask(entry, ex.started(), ex.finished(), ex);
            throw ex;
        } catch (FxCall.InterruptedCallException ex) {
            finishAfterTask(entry, ex.started(), ex.finished(), ex);
            throw ex;
        } catch (RuntimeException ex) {
            finish(entry, new Outcome(null, ex));
            throw ex;
        } catch (Error ex) {
            finish(entry, new Outcome(null, outcomeUnknown("The command may have taken effect; check the current state")));
            throw ex;
        }
    }

    private void finishAfterTask(Entry entry, boolean started, java.util.concurrent.CompletableFuture<Void> finished,
            RuntimeException error) {
        if (started) {
            finished.whenComplete((unused, failure) -> finish(entry, new Outcome(null, error)));
        } else {
            finish(entry, new Outcome(null, error));
        }
    }

    private synchronized void finish(Entry entry, Outcome outcome) {
        entry.outcome = outcome;
        entry.finishedAt = clock.getAsLong();
    }

    static ApiException outcomeUnknown(String message) {
        return new ApiException(503, "outcome_unknown", message);
    }

    private static String digest(String request) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(request.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
}
