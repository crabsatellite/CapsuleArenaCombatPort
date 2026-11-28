package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceModelDistanceOpacityRuntimeTest {
    @Test
    void standardSceneUsesProjectedDepthAndTwentyToTwentyFiveThousandFade() {
        var near = SourceModelDistanceOpacityRuntime.evaluate(19_999.0f, 1,
                true, false, SourceModelDistanceOpacityRuntime.STANDARD_SCENE_PROFILE);
        var middle = SourceModelDistanceOpacityRuntime.evaluate(22_500.0f, 1,
                true, false, SourceModelDistanceOpacityRuntime.STANDARD_SCENE_PROFILE);
        var end = SourceModelDistanceOpacityRuntime.evaluate(25_000.0f, 1,
                true, false, SourceModelDistanceOpacityRuntime.STANDARD_SCENE_PROFILE);
        var beyond = SourceModelDistanceOpacityRuntime.evaluate(25_100.0f, 1,
                true, false, SourceModelDistanceOpacityRuntime.STANDARD_SCENE_PROFILE);
        assertEquals(1.0f, near.factorEC());
        assertEquals(0.5f, middle.factorEC());
        assertEquals(0.0f, end.factorEC());
        assertTrue(beyond.factorEC() < 0.0f, "source far tail is not clamped");
        assertFalse(middle.nearBranch());
    }

    @Test
    void minecraftProjectionUsesFortySourceUnitsPerBlock() {
        assertEquals(20_000.0f, SourceModelDistanceOpacityRuntime.projectedDepthRaw(
                0.0, 0.0, 500.0, 0.0, 0.0, 1.0));
        assertEquals(22_500.0f, SourceModelDistanceOpacityRuntime.projectedDepthRaw(
                300.0, 0.0, 450.0, 0.0, 0.0, 1.25));
    }

    @Test
    void forceUnityAndNearClampRemainIndependent() {
        assertEquals(1.0f, SourceModelDistanceOpacityRuntime.evaluate(
                30_000.0f, 0, true, true,
                SourceModelDistanceOpacityRuntime.STANDARD_SCENE_PROFILE).factorEC());
        var custom = new SourceModelDistanceOpacityRuntime.Profile(
                10, 10, 10, 10, 10, 10, 100, 50);
        var near = SourceModelDistanceOpacityRuntime.evaluate(
                0.0f, 0, true, false, custom);
        assertTrue(near.nearBranch());
        assertEquals(0.2f, near.factorEC());
    }

    @Test
    void exactZeroDepthNaNMapsOnlyAtTheQueueBoundary() {
        float raw = SourceModelDistanceOpacityRuntime.evaluate(
                0.0f, 0, true, false,
                SourceModelDistanceOpacityRuntime.STANDARD_SCENE_PROFILE).factorEC();
        assertTrue(Float.isNaN(raw));
        assertEquals(0.0f, SourceModelDistanceOpacityRuntime.queueEquivalentFactor(raw));
        assertEquals(-0.25f,
                SourceModelDistanceOpacityRuntime.queueEquivalentFactor(-0.25f));
    }
}
