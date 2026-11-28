package dev.capsulearena.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ArenaTargetReticlePlanTest {

    @org.junit.jupiter.api.BeforeAll
    static void engineResources() {
        dev.capsulearena.content.EngineResourcesFixture.installImported();
    }
    @Test
    void literalSourceStripsAndUvsArePreserved() {
        assertEquals(794, ArenaTargetReticlePlan.ACQUIRED_LEFT.x());
        assertEquals(965, ArenaTargetReticlePlan.ACQUIRED_RIGHT.x());
        assertEquals(54, ArenaTargetReticlePlan.ACQUIRED_LEFT.y());
        assertEquals(27, ArenaTargetReticlePlan.ACQUIRED_LEFT.width());
        assertEquals(76, ArenaTargetReticlePlan.ACQUIRED_LEFT.height());
        assertEquals(807, ArenaTargetReticlePlan.TRACKED_LEFT.x());
        assertEquals(962, ArenaTargetReticlePlan.TRACKED_RIGHT.x());
        assertEquals(157, ArenaTargetReticlePlan.TRACKED_RIGHT.y());
        assertEquals(235.0f / 1024, ArenaTargetReticlePlan.TRACKED_RIGHT.v1());
        assertEquals(794.0f / 1024.0f,
                ArenaTargetReticlePlan.ACQUIRED_LEFT.u0(), 0.0f);
        assertEquals(992.0f / 1024.0f,
                ArenaTargetReticlePlan.ACQUIRED_RIGHT.u1(), 0.0f);
    }

    @Test
    void sourceEntryScaleUsesSixtyHertzToTwentyTpsAdapter() {
        var state = new SourceTargetReticleState();
        assertEquals(2.72f, state.advance(1, 12, false, 0).scale(), 0.00001);
        // Same-time renders must not consume source updates.
        assertEquals(2.72f, state.advance(1, 12, false, 0).scale(), 0.00001);
        assertEquals(1.88f, state.advance(1, 12, false, 50).scale(), 0.00001);
        assertEquals(1, state.advance(1, 12, false, 150).scale());
    }

    @Test
    void modeEdgesResetAnimationAndOnlyOneToTwoPlaysCue() {
        var state = new SourceTargetReticleState();
        state.advance(1, 12, false, 0);
        state.advance(1, 12, false, 150);
        var acquired = state.advance(1, 12, true, 150);
        assertTrue(acquired.playAcquiredSound());
        assertEquals(ArenaTargetReticlePlan.Mode.ACQUIRED, acquired.mode());
        assertEquals(2.72f, acquired.scale(), .00001);
        assertFalse(state.advance(1, 12, true, 150).playAcquiredSound());
        assertFalse(state.advance(1, 12, true, 200).playAcquiredSound());
        var release = state.advance(1, 12, false, 200);
        assertFalse(release.playAcquiredSound());
        assertEquals(2.72f, release.scale(), .00001);
        assertTrue(state.advance(1, 12, true, 250).playAcquiredSound());
    }

    @Test
    void targetChangeDoesNotPretendToBeModeChangeOrReplayCue() {
        var state = new SourceTargetReticleState();
        assertTrue(state.advance(1, -1, true, 0).playAcquiredSound());
        state.advance(1, -1, true, 200);
        var newTarget = state.advance(1, 12, true, 200);
        assertFalse(newTarget.playAcquiredSound());
        assertEquals(2.72f, newTarget.scale(), .00001);
        assertEquals(1, state.advance(1, 12, true, 400).scale());
        assertEquals(2.72f, state.advance(2, 12, false, 0).scale(), .00001);
    }

    @Test
    void literalPivotIsNotCenteredScaledOrIndependentlyMirrored() {
        var acquired = ArenaTargetReticlePlan.compile(12, 1, ArenaTargetReticlePlan.Mode.ACQUIRED, 1.125f);
        assertEquals(-1.65f, acquired.quad().left(), .00001);
        assertEquals(-.975f, acquired.quad().right(), .00001);
        assertEquals(.875f, acquired.quad().top(), .00001);
        assertEquals(-1.025f, acquired.quad().bottom(), .00001);
        var entry = ArenaTargetReticlePlan.compile(12, 3, ArenaTargetReticlePlan.Mode.ACQUIRED, 1.125f);
        assertEquals(acquired.quad().left(), entry.quad().left());
        assertEquals(acquired.quad().top(), entry.quad().top());
        assertEquals(2.025f, entry.widthBlocks(), .00001);
        var tracked = ArenaTargetReticlePlan.compile(12, 1, ArenaTargetReticlePlan.Mode.TRACKED, 1.125f);
        assertEquals(.425f, tracked.widthBlocks(), .00001);
        assertEquals(2.05f, tracked.heightBlocks(), .00001);
    }

    @Test
    void missingTargetFailsClosed() {
        assertThrows(IllegalArgumentException.class,
                () -> ArenaTargetReticlePlan.compile(-1, 1, ArenaTargetReticlePlan.Mode.TRACKED, 1));
    }

    @Test
    void sourceUnitPivotConsumesSceneScaleFormula() {
        assertEquals(1.125f,
                ArenaTargetReticlePlan.sourceUnitPivotOffsetBlocks(6.0f), 0.0f);
        assertEquals(0.75f,
                ArenaTargetReticlePlan.sourceUnitPivotOffsetBlocks(4.0f), 0.0f);
        assertThrows(IllegalArgumentException.class,
                () -> ArenaTargetReticlePlan.sourceUnitPivotOffsetBlocks(0.0f));
        float unit11063MaximumX=11.537344932556152f;
        float horizontal=ArenaTargetReticlePlan.sourceHorizontalExtentBlocks(true,6,unit11063MaximumX);
        assertEquals(1.7306017f,horizontal,.000001f);
        assertEquals(-2.2556016f,ArenaTargetReticlePlan.compile(12,1,
                ArenaTargetReticlePlan.Mode.ACQUIRED,horizontal).quad().left(),.000001f);
        assertEquals(1.125f,ArenaTargetReticlePlan.sourceHorizontalExtentBlocks(false,6,Float.NaN),0f,
                "non-model native branch must not read model bounds");
        assertEquals(-.3f,ArenaTargetReticlePlan.sourceHorizontalExtentBlocks(true,6,-2),.000001f,
                "common MAX X is signed,not a radius or clamped half-width");
        assertDoesNotThrow(()->ArenaTargetReticlePlan.compile(12,1,ArenaTargetReticlePlan.Mode.ACQUIRED,-.3f));
        assertThrows(IllegalArgumentException.class,()->ArenaTargetReticlePlan.sourceHorizontalExtentBlocks(true,6,Float.NaN));
    }
}
