package dev.capsulearena.client.animation;

import java.util.List;
import dev.capsulearena.combat.SourceActionTiming;
import dev.capsulearena.combat.SourceOwnerAxisMotionCursor;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceActionDrawClockTest {
    private static SourceActionTiming.Plan plan() {
        var control = new SourceActionTiming.Profile("0209", "atk03_stay", "2931", List.of());
        return SourceActionTiming.resolveSampled(control, 16, 1.3f);
    }
    @Test void firstDrawUsesReplicatedAgeAndRolloverCannotRewindTheEpoch() {
        var clock = new SourceActionDrawClock(); var p = plan();
        var epoch = new SourceActionDrawClock.Epoch("10001", 4, "2931");
        var late = clock.sample(epoch, p, 12, .9f);
        assertEquals(p.delayedFrameAtSourceUpdates(14.7), late.frame(), 1e-6);
        assertTrue(late.frame() > 9, "a late first draw is not a new frame-zero animation");
        var rollover = clock.sample(epoch, p, 12, .1f);
        assertEquals(late, rollover);
        var updated = clock.sample(epoch, p, 15, .2f);
        assertTrue(updated.frame() > late.frame());
    }
    @Test void actionFormOrAnimationChangesCannotReusePreviousAge() {
        var clock = new SourceActionDrawClock(); var p = plan();
        clock.sample(new SourceActionDrawClock.Epoch("10001", 4, "2931"), p, 18, 0);
        assertEquals(0, clock.sample(new SourceActionDrawClock.Epoch("10001", 5, "2931"), p, 0, 0).frame());
        clock.sample(new SourceActionDrawClock.Epoch("10001", 5, "2931"), p, 18, 0);
        assertEquals(0, clock.sample(new SourceActionDrawClock.Epoch("10002", 5, "2931"), p, 0, 0).frame());
        clock.sample(new SourceActionDrawClock.Epoch("10002", 5, "2931"), p, 18, 0);
        assertEquals(0, clock.sample(new SourceActionDrawClock.Epoch("10002", 5, "other"), p, 0, 0).frame());
        clock.clear();
        assertEquals(0, clock.sample(new SourceActionDrawClock.Epoch("10002", 5, "other"), p, 0, 0).frame());
    }
    @Test void terminalCapAndMalformedSnapshotsAreExplicit() {
        var clock = new SourceActionDrawClock(); var p = plan();
        var epoch = new SourceActionDrawClock.Epoch("10001", 4, "2931");
        assertEquals(15, clock.sample(epoch, p, Integer.MAX_VALUE, 1).frame());
        assertThrows(IllegalArgumentException.class, () -> clock.sample(epoch, p, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> clock.sample(epoch, p, 0, Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> clock.sample(epoch, p, 0, 1.1f));
    }
    @Test void confirmedScopedPredictionKeepsItsFloorUntilTheSourceClockCatchesUp() {
        assertEquals(8, SourceActionDrawClock.presentationFrame(8, 3, true));
        assertEquals(10, SourceActionDrawClock.presentationFrame(8, 10, true));
        assertEquals(3, SourceActionDrawClock.presentationFrame(8, 3, false), "a fresh/rejected action does not inherit that floor");
        assertThrows(IllegalArgumentException.class, () -> SourceActionDrawClock.presentationFrame(Float.NaN, 3, true));
    }

    @Test void authoritativeSameAniWriterDoesNotRetimeHistoryFromFrameZero() {
        var clock = new SourceActionDrawClock();
        var epoch = new SourceActionDrawClock.Epoch("11037", 9, "10993");
        var profile = new SourceActionTiming.Profile("1954", "atk01_stay02", "10993", List.of());
        var before = clock.sampleAuthoritative(epoch, profile, 9,
                new SourceOwnerAxisMotionCursor.Snapshot(17, 8.0f, 1.0f,
                        1.0f, 0, 0, 0), 0.0f);
        assertEquals(8.0f, before.frame());
        var rewritten = clock.sampleAuthoritative(epoch, profile, 9,
                new SourceOwnerAxisMotionCursor.Snapshot(17, 8.0f, 1.6f,
                        1.6f, 0, 0, 1), 0.5f);
        assertEquals(8.0f, rewritten.frame(), "rate write retains the terminal raw frame");
        assertEquals(1, clock.writerSerial());
        var stale = clock.sampleAuthoritative(epoch, profile, 9,
                new SourceOwnerAxisMotionCursor.Snapshot(9, 4.0f, 1.6f,
                        1.6f, 0, 0, 1), 0.0f);
        assertEquals(8.0f, stale.frame(), "late snapshots cannot rewind retained raw history");
    }

    @Test void authoritativeProjectionExecutesWholeUpdateRateAndStopWriters() {
        var profile = new SourceActionTiming.Profile("m", "a", "i", List.of(
                new SourceActionTiming.Control(1, 0, 17, 2.0f),
                new SourceActionTiming.Control(2, 1, 18, 2.0f)));
        var epoch = new SourceActionDrawClock.Epoch("u", 1, "i");
        var clock = new SourceActionDrawClock();
        var stopped = clock.sampleAuthoritative(epoch, profile, 8,
                new SourceOwnerAxisMotionCursor.Snapshot(
                        0, 0.0f, 1.0f, 1.0f, 0, 0, 0), 1.0f);
        assertEquals(2.0f, stopped.frame(), 1e-6);
        assertEquals(0.0f, stopped.rate(), 1e-6,
                "STOPDELAY applies after the whole update that crossed frame 2");

        var held = new SourceActionDrawClock().sampleAuthoritative(epoch, profile, 8,
                new SourceOwnerAxisMotionCursor.Snapshot(
                        3, 2.0f, 0.0f, 1.0f, 2, 0, 0), 0.5f);
        assertEquals(2.0f, held.frame(), 1e-6);
        assertEquals(0.0f, held.rate(), 1e-6);

        var resumed = new SourceActionDrawClock().sampleAuthoritative(epoch, profile, 8,
                new SourceOwnerAxisMotionCursor.Snapshot(
                        3, 2.0f, 0.0f, 1.0f, 2, 0, 0), 1.0f);
        assertEquals(2.5f, resumed.frame(), 1e-6);
        assertEquals(1.0f, resumed.rate(), 1e-6);
    }
}
