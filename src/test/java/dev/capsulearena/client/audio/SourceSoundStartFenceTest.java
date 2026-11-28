package dev.capsulearena.client.audio;

import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class SourceSoundStartFenceTest {
    @Test void audioOrOtherExecutorCannotEnterTheClientSourcePlaybackBoundary() {
        assertDoesNotThrow(()->SourceSharedSound2D.requireSourceThread(true));
        assertThrows(IllegalStateException.class,()->SourceSharedSound2D.requireSourceThread(false));
    }
    @Test void pendingBufferCannotReturnUntilAnActualCallback() throws Exception {
        var fence = new SourceSoundStartFence();
        var entered = new CountDownLatch(1);
        try (var caller = Executors.newSingleThreadExecutor()) {
            var returned = caller.submit(() -> { entered.countDown(); fence.await(); });
            assertTrue(entered.await(1, TimeUnit.SECONDS));
            assertFalse(returned.isDone());
            assertEquals("pending", fence.snapshot().outcome());
            fence.channelObserved(); returned.get(1, TimeUnit.SECONDS);
            var receipt = fence.snapshot();
            assertEquals("actual-channel-callback", receipt.outcome());
            assertTrue(receipt.observedAtNanos() > 0);
            assertTrue(receipt.returnedAtNanos() >= receipt.observedAtNanos());
        }
    }
    @Test void immediateRejectedHostReturnsWithoutPretendingItStarted() {
        var fence = new SourceSoundStartFence(); fence.hostRejected(); fence.await();
        assertEquals("actual-host-rejection", fence.snapshot().outcome());
        assertTrue(fence.snapshot().returnedAtNanos() >= fence.snapshot().observedAtNanos());
        fence.channelObserved(); // a late callback cannot rewrite the earlier rejection
        assertEquals("actual-host-rejection", fence.snapshot().outcome());
    }
    @Test void watchdogDoesNotInventCompletionOrScheduleAReplay() {
        var fence = new SourceSoundStartFence();
        assertThrows(IllegalStateException.class, () -> fence.await(Duration.ofNanos(1)));
        assertEquals("pending", fence.snapshot().outcome());
        assertEquals(0, fence.snapshot().observedAtNanos());
        assertEquals(0, fence.snapshot().returnedAtNanos());
    }
    @Test void interruptIsPreservedAndCannotReportABoundaryReturn() {
        var fence = new SourceSoundStartFence(); Thread.currentThread().interrupt();
        try {
            assertThrows(IllegalStateException.class, fence::await);
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(0, fence.snapshot().returnedAtNanos());
        } finally { Thread.interrupted(); }
    }
    @Test void sameCallerStartThenRestartOrdersActualHostCallbacksBeforeNextSourceCall() {
        var schedule = new ArrayList<String>();
        var pool = new SourceHitSoundPool<SourceSharedSound2D.Voice>();
        var slot = pool.select(0,"hit",v->true,v->fail());
        long handle = slot.handle();
        try (var audio = Executors.newSingleThreadExecutor()) {
            for (int i=0; i<2; i++) {
                int index=i;
                if (i>0) slot=pool.select(handle,"hit",v->true,v->{v.retireSource();schedule.add("retire0");});
                var voice = new SourceSharedSound2DTest.Voice(); slot.bind(voice);
                SourceSharedSound2D.playNow(voice, () -> CompletableFuture.runAsync(
                        () -> { schedule.add("start"+index); voice.startFence().channelObserved(); },audio));
                schedule.add("return"+i);
                assertEquals(handle,slot.handle());
                assertFalse(voice.retired);
            }
        }
        assertEquals(java.util.List.of("start0","return0","retire0","start1","return1"),schedule);
    }
    @Test void productionPlayFailurePropagatesAndDoesNotRetry() {
        var voice = new SourceSharedSound2DTest.Voice(); var calls = new java.util.concurrent.atomic.AtomicInteger();
        assertThrows(IllegalArgumentException.class, () -> SourceSharedSound2D.playNow(voice,
                () -> { calls.incrementAndGet(); throw new IllegalArgumentException("host"); }));
        assertEquals(1,calls.get()); assertTrue(voice.retired);
        assertEquals("pending",voice.startFence().snapshot().outcome());
    }
}
