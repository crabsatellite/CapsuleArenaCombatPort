package dev.capsulearena.client.audio;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

class SourceSoundPoolTest {
    @Test void matchingOccupiedSampleRestartsButEarlierIdleSlotCanDuplicateTheId() {
        var pool = new SourceSoundPool<String>(3); var stopped = new ArrayList<String>();
        var first = pool.register(1, s -> s.equals("playing"), stopped::add); first.replace("idle");
        // Arrange a later playing ID without freeing the earlier one yet.
        first.replace("playing");
        var later = pool.register(2, s -> s.equals("playing"), stopped::add); later.replace("playing");
        assertSame(later, pool.register(2, s -> s.equals("playing"), stopped::add));
        first.replace("idle");
        var duplicated = pool.register(2, s -> s.equals("playing"), stopped::add);
        assertSame(first, duplicated); assertEquals(2, first.id()); assertEquals(2, later.id());
        assertSame(first, pool.find(2)); assertEquals("playing", later.voice());
        assertEquals(java.util.List.of("idle"), stopped);
    }

    @Test void fullPoolDoesNotQueueOrStealAPlayingDifferentResource() {
        var pool = new SourceSoundPool<String>(2); var stopped = new ArrayList<String>();
        pool.register(1, s -> true, stopped::add).replace("one");
        pool.register(2, s -> true, stopped::add).replace("two");
        assertNull(pool.register(3, s -> true, stopped::add));
        assertNull(pool.find(3)); assertTrue(stopped.isEmpty());
        assertEquals(2, pool.playingCount(s -> true));
    }

    @Test void parametersBelongToPhysicalSlotAndSurviveRebinding() {
        var pool = new SourceSoundPool<String>(2); var stopped = new ArrayList<String>();
        var slot = pool.register(1, s -> false, stopped::add);
        slot.setVolume(.35f); slot.setDistance(100, 500); slot.replace("ended");
        var rebound = pool.register(2, s -> false, stopped::add);
        assertSame(slot, rebound); assertEquals(.35f, rebound.volume());
        assertEquals(100, rebound.nearRaw()); assertEquals(500, rebound.farRaw());
        assertEquals(java.util.List.of("ended"), stopped);
    }

    @Test void releaseOnlyFindsTheFirstMatchingIdNotUnrelatedOrLaterDuplicateSamples() {
        var pool = new SourceSoundPool<String>(3); var stopped = new ArrayList<String>();
        var first = pool.register(1, s -> true, stopped::add); first.replace("one");
        var later = pool.register(2, s -> true, stopped::add); later.replace("later-two");
        pool.register(3, s -> true, stopped::add).replace("three");
        pool.register(2, s -> !s.equals("one"), stopped::add).replace("first-two");
        stopped.clear(); pool.releaseFirst(2, stopped::add);
        assertEquals(java.util.List.of("first-two"), stopped); assertEquals(0, first.id());
        assertEquals("later-two", pool.find(2).voice()); assertEquals("three", pool.find(3).voice());
    }
}
