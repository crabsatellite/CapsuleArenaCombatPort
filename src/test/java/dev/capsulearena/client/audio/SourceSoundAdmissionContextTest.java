package dev.capsulearena.client.audio;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;

class SourceSoundAdmissionContextTest {
    private static final class Voice implements SourceSoundHostVoice {
        final java.util.List<String> reasons = new ArrayList<>();
        public void onHostPlaybackRejected(String reason) { reasons.add(reason); }
    }
    @Test void noChannelReturnRejectsReservationAndClearsContext() {
        var voice = new Voice();
        SourceSoundAdmissionContext.play(voice, () -> assertSame(voice, SourceSoundAdmissionContext.current()), () -> false);
        assertEquals(java.util.List.of("host-no-channel"), voice.reasons); assertNull(SourceSoundAdmissionContext.current());
    }
    @Test void acceptedChannelDoesNotRejectPendingBuffer() {
        var voice = new Voice(); SourceSoundAdmissionContext.play(voice, () -> {}, () -> true);
        assertTrue(voice.reasons.isEmpty()); assertNull(SourceSoundAdmissionContext.current());
    }
    @Test void failedActualFutureNotifiesCapturedOwnerAndPreservesException() {
        var first = new Voice(); var successor = new Voice(); var failed = new CompletableFuture<String>();
        var observed = new java.util.concurrent.atomic.AtomicReference<CompletableFuture<String>>();
        SourceSoundAdmissionContext.play(first, () -> observed.set(SourceSoundAdmissionContext.observeBuffer(failed)), () -> true);
        assertSame(failed,observed.get(),"host must consume original cached future, not a dependent observer stage");
        SourceSoundAdmissionContext.play(successor, () -> failed.completeExceptionally(new java.io.IOException("fixture")), () -> true);
        assertThrows(CompletionException.class, () -> observed.get().join());
        assertEquals(java.util.List.of("host-buffer-failed"), first.reasons); assertTrue(successor.reasons.isEmpty());
        assertNull(SourceSoundAdmissionContext.current());
    }
    @Test void nestedPlayRestoresOuterIdentityEvenWhenInnerThrows() {
        var outer = new Voice(); var inner = new Voice();
        SourceSoundAdmissionContext.play(outer, () -> {
            assertThrows(IllegalStateException.class, () -> SourceSoundAdmissionContext.play(inner,
                    () -> { throw new IllegalStateException("fixture"); }, () -> false));
            assertSame(outer, SourceSoundAdmissionContext.current());
        }, () -> true);
        assertEquals(java.util.List.of("host-play-exception", "host-no-channel"), inner.reasons);
        assertTrue(outer.reasons.isEmpty()); assertNull(SourceSoundAdmissionContext.current());
    }
    @Test void unownedSoundAndSuccessfulBufferAreNotAltered() {
        var future = CompletableFuture.completedFuture("literal buffer");
        assertSame(future, SourceSoundAdmissionContext.observeBuffer(future));
        SourceSoundAdmissionContext.play(null, () -> assertNull(SourceSoundAdmissionContext.current()), () -> {throw new AssertionError();});
        var voice = new Voice();
        SourceSoundAdmissionContext.play(voice, () -> {var observed=SourceSoundAdmissionContext.observeBuffer(future);assertSame(future,observed);assertEquals("literal buffer",observed.join());}, () -> true);
        assertTrue(voice.reasons.isEmpty());
    }
    @Test void nestedUnownedSoundMasksOuterSourceAndCannotRetireIt() {
        var outer = new Voice(); var failure = CompletableFuture.<String>failedFuture(new java.io.IOException("other mod"));
        SourceSoundAdmissionContext.play(outer, () -> {
            SourceSoundAdmissionContext.play(null, () -> {
                assertNull(SourceSoundAdmissionContext.current());
                assertSame(failure, SourceSoundAdmissionContext.observeBuffer(failure));
            }, () -> false);
            assertSame(outer, SourceSoundAdmissionContext.current());
        }, () -> true);
        assertTrue(outer.reasons.isEmpty()); assertNull(SourceSoundAdmissionContext.current());
    }
}
