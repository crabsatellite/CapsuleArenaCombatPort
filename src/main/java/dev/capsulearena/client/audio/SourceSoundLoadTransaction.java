package dev.capsulearena.client.audio;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;
import java.util.function.Function;

/** Pure load phase of C4B500's load-before-sample-selection order. This phase
 * cannot stop/bind/select a sample. Failed loads leave the bank untouched; the
 * caller separately stores the native zero return. No retries or filename RNG
 * rerolls. The duration is only a fail-closed host watchdog. */
public final class SourceSoundLoadTransaction {
    private SourceSoundLoadTransaction() { }
    public record Loaded<E,S,R,B>(E events,S sound,R random,CompletableFuture<B> future,B buffer) { }
    public record Result<E,S,R,B>(Loaded<E,S,R,B> loaded,S selected,CompletableFuture<B> future,String disposition,String failure,
                                 long startedNanos,long completedNanos) { }
    public static <E,S,R,B> Result<E,S,R,B> prepare(E events,R random,
            BiFunction<E,R,S> choose,Function<S,String> unsupported,
            Function<S,CompletableFuture<B>> decode) {
        return prepare(events,random,choose,unsupported,decode,SourceSoundStartFence.HOST_WATCHDOG);
    }
    static <E,S,R,B> Result<E,S,R,B> prepare(E events,R random,
            BiFunction<E,R,S> choose,Function<S,String> unsupported,
            Function<S,CompletableFuture<B>> decode,Duration watchdog) {
        long started=System.nanoTime();
        if(events==null)return failed("source-event-absent","",started,null,null);
        S sound=choose.apply(events,random); // exactly one weighted selection
        String reason=unsupported.apply(sound);
        if(!reason.isEmpty())return failed(reason,"",started,sound,null);
        CompletableFuture<B> future=Objects.requireNonNull(decode.apply(sound));
        try {
            B buffer=Objects.requireNonNull(future.get(watchdog.toNanos(),TimeUnit.NANOSECONDS));
            return new Result<>(new Loaded<>(events,sound,random,future,buffer),sound,future,
                    "static-buffer-ready","",started,System.nanoTime());
        } catch(ExecutionException failure) {
            return failed("source-buffer-failed",failure.getCause().toString(),started,sound,future);
        } catch(InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("source 2D load boundary interrupted",failure);
        } catch(TimeoutException failure) {
            throw new IllegalStateException("source 2D load boundary timed out",failure);
        }
    }
    private static <E,S,R,B> Result<E,S,R,B> failed(String reason,String failure,long started,S selected,CompletableFuture<B> future) {
        return new Result<>(null,selected,future,reason,failure,started,System.nanoTime());
    }
}
