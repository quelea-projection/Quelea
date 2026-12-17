/*
 * This file is part of Quelea, free projection software for churches.
 *
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.quelea.server.v2;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Lets new devices pair: with a short code shown in Quelea, or by asking and
 * being allowed in Quelea. The remote control password does not pair: it is
 * often widely known, and gives control without anyone at Quelea seeing who
 * connects.
 * <p>
 * A code is six characters, works once and expires after
 * {@link #CODE_LIFETIME}. Five wrong codes in a row close pairing until it is
 * opened again in Quelea, so a code cannot be guessed.
 * <p>
 * A request waits for an answer in Quelea for {@link #REQUEST_LIFETIME}.
 * Only one request waits at a time, so a device cannot fill the screen
 * with them, and an address whose request was denied must wait
 * {@link #DENIED_LOCKOUT} before it asks again.
 */
public final class PairingService {

    public static final Duration CODE_LIFETIME = Duration.ofMinutes(2);
    public static final Duration REQUEST_LIFETIME = Duration.ofMinutes(1);
    public static final Duration DENIED_LOCKOUT = Duration.ofMinutes(2);
    static final int MAX_FAILURES = 5;
    /**
     * No 0/O, 1/I/L: the code is read off a screen and typed.
     */
    private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final int CODE_LENGTH = 6;

    /**
     * Why pairing failed; the API turns it into an error code.
     */
    public enum Failure {
        /**
         * No code is open, or it expired.
         */
        CLOSED,
        /**
         * The code is wrong.
         */
        WRONG,
        /**
         * Too many wrong attempts.
         */
        LOCKED,
        /**
         * Another device's request is waiting for an answer or being approved.
         */
        BUSY
    }

    /**
     * Thrown when a device could not pair.
     */
    public static final class PairingException extends RuntimeException {

        private final Failure failure;

        PairingException(Failure failure, String message) {
            super(message);
            this.failure = failure;
        }

        public Failure getFailure() {
            return failure;
        }
    }

    /**
     * An open pairing code.
     *
     * @param code the code to show.
     * @param scope what a device that pairs with it may do.
     * @param expires when it stops working.
     */
    public record OpenCode(String code, Scope scope, Instant expires) {
    }

    /**
     * A device asking to pair, waiting for an answer in Quelea.
     *
     * @param id the request's id; the device asks for the answer with it.
     * @param name the device's name.
     * @param platform the device's platform, may be null.
     * @param address the address the request came from, may be null.
     * @param expires when the request is dropped if nobody answers.
     */
    public record Request(String id, String name, String platform, String address, Instant expires) {
    }

    /**
     * Where a request stands.
     */
    public enum RequestState {
        PENDING, APPROVED, DENIED, EXPIRED, STORAGE_ERROR, CANCEL_FAILED
    }

    /**
     * The answer to a request.
     *
     * @param state where it stands.
     * @param paired the new device and its token, only when approved.
     */
    public record RequestStatus(RequestState state, DeviceRegistry.Paired paired) {
    }

    private final DeviceRegistry registry;
    private final Clock clock;
    private final SecureRandom random;
    private final List<Consumer<DeviceRegistry.Paired>> pairedListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<Request>> requestListeners = new CopyOnWriteArrayList<>();

    // Guarded by this.
    private OpenCode open;
    private int codeFailures;
    private Request pending;
    private Request approving;
    private boolean approvalCancelled;
    /**
     * Answers not yet picked up by their device, by request id.
     */
    private final Map<String, RequestStatus> answers = new HashMap<>();
    private final Set<String> cancelledAnswers = new HashSet<>();
    private final Map<String, Instant> answerExpiry = new HashMap<>();
    private final Map<String, Instant> deniedUntil = new HashMap<>();

    /**
     * @param registry where paired devices are stored.
     */
    public PairingService(DeviceRegistry registry) {
        this(registry, Clock.systemUTC(), new SecureRandom());
    }

    PairingService(DeviceRegistry registry, Clock clock, SecureRandom random) {
        this.registry = registry;
        this.clock = clock;
        this.random = random;
    }

    /**
     * Open pairing with a new code, replacing any open one.
     *
     * @param scope what a device that pairs with the code may do.
     * @return the code to show.
     */
    public synchronized OpenCode open(Scope scope) {
        StringBuilder code = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        open = new OpenCode(code.toString(), scope, clock.instant().plus(CODE_LIFETIME));
        codeFailures = 0;
        return open;
    }

    /**
     * Close pairing; the open code stops working.
     */
    public synchronized void close() {
        open = null;
    }

    /**
     * @return true if a code is open and has not expired.
     */
    public synchronized boolean isOpen() {
        return current() != null;
    }

    /**
     * Pair with a code.
     *
     * @param code the code the user typed or scanned; case does not matter.
     * @param name the device's name.
     * @param platform the device's platform, may be null.
     * @return the new device and its token.
     * @throws PairingException if the code is wrong, expired or pairing is
     * closed.
     * @throws DeviceRegistry.PersistenceException if the device could not be
     * saved; the code is consumed and the device is not paired.
     */
    public DeviceRegistry.Paired pairWithCode(String code, String name, String platform) {
        Scope scope;
        synchronized (this) {
            OpenCode current = current();
            if (current == null) {
                throw new PairingException(Failure.CLOSED, "Pairing is not open in Quelea");
            }
            String given = code == null ? "" : code.strip().toUpperCase(Locale.ROOT);
            if (!constantTimeEquals(given, current.code())) {
                codeFailures++;
                if (codeFailures >= MAX_FAILURES) {
                    open = null;
                    throw new PairingException(Failure.LOCKED, "Too many wrong codes; open pairing again in Quelea");
                }
                throw new PairingException(Failure.WRONG, "Wrong pairing code");
            }
            // One code, one device.
            open = null;
            scope = current.scope();
        }
        return paired(registry.pair(name, platform, scope));
    }

    /**
     * Ask to pair. The request waits until it is allowed or denied in
     * Quelea (see {@link #addRequestListener}) or expires; the device asks
     * for the answer with {@link #requestStatus}.
     *
     * @param name the device's name.
     * @param platform the device's platform, may be null.
     * @param address the address the request came from, may be null.
     * @return the request.
     * @throws PairingException if another request is waiting, or this
     * address was denied a moment ago.
     */
    public Request request(String name, String platform, String address) {
        Request request;
        synchronized (this) {
            Instant now = clock.instant();
            prune(now);
            if (address != null && deniedUntil.containsKey(address)) {
                throw new PairingException(Failure.LOCKED, "The request was denied; try again in a few minutes");
            }
            if (pending != null || approving != null) {
                throw new PairingException(Failure.BUSY, "Another device is waiting for an answer; try again soon");
            }
            byte[] bytes = new byte[18];
            random.nextBytes(bytes);
            String id = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            request = new Request(id, name, platform, address, now.plus(REQUEST_LIFETIME));
            pending = request;
        }
        requestListeners.forEach(listener -> listener.accept(request));
        return request;
    }

    /**
     * Allow a request: the device pairs.
     *
     * @param id the request's id.
     * @param scope what the device may do.
     * @return the new device, or null if the request is no longer waiting or
     * was cancelled while approval was in progress.
     * @throws DeviceRegistry.PersistenceException if the pairing could not be
     * saved, or a cancelled approval could not be revoked.
     */
    public DeviceRegistry.Paired approve(String id, Scope scope) {
        Request request;
        synchronized (this) {
            request = take(id);
            if (request == null) {
                return null;
            }
            approving = request;
            approvalCancelled = false;
        }
        DeviceRegistry.Paired device;
        try {
            device = registry.pair(request.name(), request.platform(), scope);
        } catch (DeviceRegistry.PersistenceException ex) {
            synchronized (this) {
                if (!approvalCancelled) {
                    answer(id, new RequestStatus(RequestState.STORAGE_ERROR, null));
                }
                approving = null;
                approvalCancelled = false;
            }
            throw ex;
        } catch (RuntimeException | Error ex) {
            synchronized (this) {
                approving = null;
                approvalCancelled = false;
            }
            throw ex;
        }
        boolean cancelled;
        synchronized (this) {
            cancelled = approvalCancelled;
            approving = null;
            approvalCancelled = false;
            if (!cancelled) {
                answer(id, new RequestStatus(RequestState.APPROVED, device));
            }
        }
        if (cancelled) {
            registry.revoke(device.deviceId());
            return null;
        }
        return paired(device);
    }

    /**
     * Deny a request. The address it came from cannot ask again for
     * {@link #DENIED_LOCKOUT}.
     *
     * @param id the request's id.
     */
    public synchronized void deny(String id) {
        Request request = take(id);
        if (request == null) {
            return;
        }
        if (request.address() != null) {
            deniedUntil.put(request.address(), clock.instant().plus(DENIED_LOCKOUT));
        }
        answer(id, new RequestStatus(RequestState.DENIED, null));
    }

    /**
     * Withdraw a request, for example when the device stops waiting. An
     * approval being registered is revoked once registration finishes; an
     * approved token that has not yet been collected is revoked immediately.
     *
     * @param id the request's id.
     * @throws DeviceRegistry.PersistenceException if an unclaimed device
     * could not be revoked; its approval remains available for a retry.
     */
    public synchronized void cancel(String id) {
        take(id);
        if (approving != null && approving.id().equals(id)) {
            approvalCancelled = true;
        }
        RequestStatus answer = answers.get(id);
        if (answer != null && answer.state() == RequestState.APPROVED) {
            cancelledAnswers.add(id);
            // Retain the answer if saving the revocation fails. A later
            // cancellation can then retry, and a poll cannot collect the
            // token while revocation is being saved.
            registry.revoke(answer.paired().deviceId());
        }
        answers.remove(id);
        cancelledAnswers.remove(id);
        answerExpiry.remove(id);
    }

    /**
     * Where a request stands. Approval in progress is reported as pending,
     * even after the deadline for the operator's decision. An approval is
     * handed out once: the token is not kept after it is collected.
     * A storage error can be polled again until it expires.
     *
     * @param id the request's id.
     * @return the answer; unknown ids are {@link RequestState#EXPIRED}.
     */
    public synchronized RequestStatus requestStatus(String id) {
        prune(clock.instant());
        if (cancelledAnswers.contains(id)) {
            return new RequestStatus(RequestState.CANCEL_FAILED, null);
        }
        if ((pending != null && pending.id().equals(id))
                || (approving != null && !approvalCancelled && approving.id().equals(id))) {
            return new RequestStatus(RequestState.PENDING, null);
        }
        RequestStatus answer = answers.get(id);
        // A storage failure contains no secret and can safely be polled again
        // if the response was lost. Successful tokens are still handed out once.
        if (answer == null || answer.state() != RequestState.STORAGE_ERROR) {
            answerExpiry.remove(id);
            answers.remove(id);
        }
        return answer == null ? new RequestStatus(RequestState.EXPIRED, null) : answer;
    }

    /**
     * @return the request waiting for an answer, or null.
     */
    public synchronized Request pendingRequest() {
        prune(clock.instant());
        return pending;
    }

    /**
     * @param listener called, on the requesting thread, when a device asks
     * to pair; Quelea shows the question.
     */
    public void addRequestListener(Consumer<Request> listener) {
        requestListeners.add(listener);
    }

    /**
     * @param listener a listener added with {@link #addRequestListener}.
     */
    public void removeRequestListener(Consumer<Request> listener) {
        requestListeners.remove(listener);
    }

    private Request take(String id) {
        prune(clock.instant());
        if (pending == null || !pending.id().equals(id)) {
            return null;
        }
        Request request = pending;
        pending = null;
        return request;
    }

    private void answer(String id, RequestStatus status) {
        answers.put(id, status);
        // The device asks every few seconds; an answer nobody picks up goes.
        answerExpiry.put(id, clock.instant().plus(REQUEST_LIFETIME));
    }

    private void prune(Instant now) {
        if (pending != null && !now.isBefore(pending.expires())) {
            pending = null;
        }
        answerExpiry.entrySet().removeIf(entry -> {
            if (cancelledAnswers.contains(entry.getKey())) return false;
            boolean old = !now.isBefore(entry.getValue());
            if (old) {
                answers.remove(entry.getKey());
                cancelledAnswers.remove(entry.getKey());
            }
            return old;
        });
        deniedUntil.values().removeIf(until -> !now.isBefore(until));
    }

    /**
     * @param listener called after a device has paired, for example to
     * close the pairing dialog.
     */
    public void addPairedListener(Consumer<DeviceRegistry.Paired> listener) {
        pairedListeners.add(listener);
    }

    /**
     * @param listener a listener added with {@link #addPairedListener}.
     */
    public void removePairedListener(Consumer<DeviceRegistry.Paired> listener) {
        pairedListeners.remove(listener);
    }

    private DeviceRegistry.Paired paired(DeviceRegistry.Paired paired) {
        pairedListeners.forEach(listener -> listener.accept(paired));
        return paired;
    }

    private OpenCode current() {
        if (open != null && !clock.instant().isBefore(open.expires())) {
            open = null;
        }
        return open;
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
