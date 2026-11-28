package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class SourceRangedPreparationPoseTest {
    @Test void aDelayAfterTheReleasePreservesTheSampledReleaseFrame() {
        var rate = new SourceActionTiming.Control(0, 25, 17, 2.5f);
        var release = new SourceActionTiming.Control(30, 28, 12, 1);
        var delay = new SourceActionTiming.Control(30, 29, 18, 0);
        var baseline = SourceRangedPreparationPose.releasePlan(profile(List.of(rate, release)), 50);
        var revised = SourceRangedPreparationPose.releasePlan(profile(List.of(rate, release, delay)), 50);

        assertNotNull(baseline);
        assertNotNull(revised);
        assertEquals(baseline.messages(), revised.messages());
        int releaseUpdate = baseline.messages().getFirst().sourceUpdate();
        assertEquals(baseline.delayedFrameAtSourceUpdates(releaseUpdate), revised.delayedFrameAtSourceUpdates(releaseUpdate));
    }

    @Test void aDelayBeforeTheReleaseStillRequiresItsClockOwner() {
        var delay = new SourceActionTiming.Control(30, 27, 18, 0);
        var release = new SourceActionTiming.Control(30, 28, 12, 1);
        assertNull(SourceRangedPreparationPose.releasePlan(profile(List.of(delay, release)), 50));
    }

    private static SourceActionTiming.Profile profile(List<SourceActionTiming.Control> controls) {
        return new SourceActionTiming.Profile("model", "prepare", "clip", controls);
    }
}
