package dev.capsulearena.client.audio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SourceHitSoundPoolTest {
    private static final class Voice { boolean playing = true, stopped; }
    private SourceHitSoundPool.Slot<Voice> select(SourceHitSoundPool<Voice> pool, long handle, String path) {
        return pool.select(handle, path, voice -> voice.playing, voice -> { voice.playing = false; voice.stopped = true; });
    }
    @Test void sameCallerRestartsItsHandleAndReplacesFilenameWithoutAllocatingAnother() {
        var pool = new SourceHitSoundPool<Voice>();
        var first = select(pool, 0, "sdrs\\0126.zsd"); var voice = new Voice(); first.bind(voice);
        long handle = first.handle();
        var repeated = select(pool, handle, "sdrs\\0126.zsd");
        assertSame(first, repeated); assertEquals(handle, repeated.handle()); assertTrue(voice.stopped);
        repeated.bind(new Voice());
        assertSame(first, select(pool, handle, "sdrs\\0014.zsd"));
        assertEquals(handle, first.handle()); assertEquals("sdrs\\0014.zsd", first.path());
    }
    @Test void identicalFilenamesAcrossCallersDoNotShareAHandle() {
        var pool = new SourceHitSoundPool<Voice>();
        var first = select(pool, 0, "same"); first.bind(new Voice());
        var second = select(pool, 0, "same"); second.bind(new Voice());
        assertNotEquals(first.handle(), second.handle()); assertEquals(0, first.index()); assertEquals(1, second.index());
    }
    @Test void fullPoolDropsNewCallerImmediatelyButAdmitsExistingHandleReplay() {
        var pool = new SourceHitSoundPool<Voice>(); long firstHandle = 0;
        for (int i = 0; i < 4; i++) { var slot = select(pool, 0, "same"); slot.bind(new Voice()); if (i == 0) firstHandle = slot.handle(); }
        assertNull(select(pool, 0, "another"));
        assertEquals(0, select(pool, firstHandle, "another").index());
    }
    @Test void firstFinishedSampleWinsAndGetsAFreshHandle() {
        var pool = new SourceHitSoundPool<Voice>();
        var first = select(pool, 0, "a"); var ended = new Voice(); first.bind(ended); long old = first.handle();
        var second = select(pool, 0, "a"); second.bind(new Voice());
        ended.playing = false;
        var rebound = select(pool, 0, "b");
        assertSame(first, rebound); assertNotEquals(old, rebound.handle()); assertTrue(ended.stopped);
        assertTrue(second.voice().playing);
    }
    @Test void missingPathDoesNotRestartOrAllocate() {
        var pool = new SourceHitSoundPool<Voice>(); var slot = select(pool, 0, "a"); var voice = new Voice(); slot.bind(voice);
        assertNull(select(pool, slot.handle(), "")); assertFalse(voice.stopped); assertNull(pool.find(0));
    }
    @Test void sceneTeardownStopsEveryVoiceAndClearsHandlesWithoutReusingAllocationIds() {
        var pool = new SourceHitSoundPool<Voice>(); var slot = select(pool, 0, "a"); var voice = new Voice(); slot.bind(voice);
        long old = slot.handle(); pool.clear(v -> { v.stopped = true; v.playing = false; });
        assertTrue(voice.stopped); assertTrue(pool.snapshot(v -> v.playing).stream().allMatch(s -> s.handle() == 0 && !s.playing()));
        assertTrue(select(pool, 0, "a").handle() > old);
    }
}
