package dev.capsulearena.client.audio;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** C4B500 calls AIL_start_sample before returning, including retained-handle
 * restarts. MC's buffer future and sound executor otherwise let the next source
 * call retire a sample which has never started. This host boundary waits only
 * for the actual start callback or actual rejection: no play, retry, delay or
 * minimum sample lifetime is manufactured. The timeout is a fail-closed host
 * watchdog, not a source timing constant. Never wait on the sound executor. */
public final class SourceSoundStartFence {
    public static final Duration HOST_WATCHDOG = Duration.ofSeconds(5);
    public record Completion(String outcome, long observedAtNanos) { }
    public record Snapshot(String outcome, long observedAtNanos, long returnedAtNanos) { }
    private final CompletableFuture<Completion> completion = new CompletableFuture<>();
    private volatile long returnedAtNanos;

    public void channelObserved() {
        completion.complete(new Completion("actual-channel-callback", System.nanoTime()));
    }
    public void hostRejected() {
        completion.complete(new Completion("actual-host-rejection", System.nanoTime()));
    }
    public void await() { await(HOST_WATCHDOG); }
    void await(Duration watchdog) {
        try {
            completion.get(watchdog.toNanos(), TimeUnit.NANOSECONDS);
            returnedAtNanos = System.nanoTime();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("source 2D host start boundary interrupted", failure);
        } catch (TimeoutException | ExecutionException failure) {
            throw new IllegalStateException("source 2D host start boundary failed", failure);
        }
    }
    public Snapshot snapshot() {
        Completion observed = completion.getNow(null);
        return new Snapshot(observed == null ? "pending" : observed.outcome(),
                observed == null ? 0 : observed.observedAtNanos(), returnedAtNanos);
    }
}
