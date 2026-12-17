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

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;

/**
 * Runs work on the JavaFX thread from a network thread and waits for the
 * result, but never longer than a timeout. A network thread must never block
 * the FX thread or wait on it indefinitely: a stuck FX thread would otherwise
 * also hang every remote client.
 * <p>
 * A task that has not started when the timeout expires is cancelled and will
 * not run later. A task that has started cannot safely be cancelled and may
 * still finish after the caller times out.
 */
public final class FxCall {

    /**
     * The default time to wait for the FX thread.
     */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(2);

    private static final FxCall FX = new FxCall(Platform::runLater, Platform::isFxApplicationThread);

    private final Executor fxExecutor;
    private final BooleanSupplier onFxThread;

    FxCall(Executor fxExecutor, BooleanSupplier onFxThread) {
        this.fxExecutor = fxExecutor;
        this.onFxThread = onFxThread;
    }

    /**
     * @return the instance that runs work on the real JavaFX thread.
     */
    public static FxCall fx() {
        return FX;
    }

    /**
     * Run a task on the FX thread and return its result, waiting at most
     * {@link #DEFAULT_TIMEOUT}.
     *
     * @param task the task to run.
     * @param <T> the result type.
     * @return the task's result.
     * @throws TimeoutException if the FX thread did not finish in time.
     */
    public <T> T call(Callable<T> task) {
        return call(task, DEFAULT_TIMEOUT);
    }

    /**
     * Run a task on the FX thread and return its result.
     *
     * @param task the task to run.
     * @param timeout how long to wait for the FX thread.
     * @param <T> the result type.
     * @return the task's result.
     * @throws TimeoutException if the FX thread did not finish in time.
     */
    public <T> T call(Callable<T> task, Duration timeout) {
        if (onFxThread.getAsBoolean()) {
            try {
                return task.call();
            } catch (RuntimeException ex) {
                throw ex;
            } catch (Exception ex) {
                throw new CallException(ex);
            }
        }
        CompletableFuture<Void> finished = new CompletableFuture<>();
        FutureTask<T> future = new FutureTask<>(task) {
            @Override protected void done() { finished.complete(null); }
        };
        // Claiming the task and cancelling it must be atomic. FutureTask's
        // cancel(false) can report success even after its callable has begun.
        AtomicInteger state = new AtomicInteger(0); // 0 queued, 1 started, 2 cancelled
        fxExecutor.execute(() -> {
            if (state.compareAndSet(0, 1)) {
                future.run();
            }
        });
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException ex) {
            boolean cancelledBeforeStart = state.compareAndSet(0, 2);
            if (cancelledBeforeStart) future.cancel(false);
            throw new TimeoutException(timeout, !cancelledBeforeStart, finished);
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new CallException(cause);
        } catch (InterruptedException ex) {
            boolean cancelledBeforeStart = state.compareAndSet(0, 2);
            if (cancelledBeforeStart) future.cancel(false);
            Thread.currentThread().interrupt();
            throw new InterruptedCallException(ex, !cancelledBeforeStart, finished);
        }
    }

    /**
     * Run a task on the FX thread and wait for it, at most
     * {@link #DEFAULT_TIMEOUT}.
     *
     * @param task the task to run.
     * @throws TimeoutException if the FX thread did not finish in time.
     */
    public void run(Runnable task) {
        call(() -> {
            task.run();
            return null;
        });
    }

    /**
     * Thrown when the FX thread did not finish a task within the timeout.
     */
    public static final class TimeoutException extends RuntimeException {

        private final boolean started;
        private final CompletableFuture<Void> finished;

        TimeoutException(Duration timeout) {
            this(timeout, false, CompletableFuture.completedFuture(null));
        }

        TimeoutException(Duration timeout, boolean started, CompletableFuture<Void> finished) {
            super("The JavaFX thread did not respond within " + timeout.toMillis() + " ms");
            this.started = started;
            this.finished = finished;
        }

        /** Whether the task may still complete after this exception. */
        public boolean started() {
            return started;
        }

        CompletableFuture<Void> finished() { return finished; }
    }

    /** An interrupted wait may also leave an already-started command running. */
    public static final class InterruptedCallException extends RuntimeException {
        private final boolean started;
        private final CompletableFuture<Void> finished;

        InterruptedCallException(InterruptedException cause, boolean started, CompletableFuture<Void> finished) {
            super(cause);
            this.started = started;
            this.finished = finished;
        }

        boolean started() { return started; }
        CompletableFuture<Void> finished() { return finished; }
    }

    /**
     * Wraps a checked exception thrown by a task.
     */
    public static final class CallException extends RuntimeException {

        CallException(Throwable cause) {
            super(cause);
        }
    }
}
