package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SourceMeleeCollisionTest {
    @Test
    void zeroWeaponDimensionsUseLiteralUnitFallback() {
        var dimensions = SourceMeleeCollision.resolveDimensions(
                profile(0.0f, 0.0f, 0.0f), 6.0f, 1.0f, 1.0f);
        assertTrue(dimensions.unitFallback());
        assertEquals(1.5f, dimensions.forwardOffsetBlocks(), 0.000001f);
        assertEquals(1.5f, dimensions.verticalOffsetBlocks(), 0.000001f);
        assertEquals(1.25f, dimensions.radiusBlocks(), 0.000001f);
    }

    @Test
    void unitFallbackMultipliesForwardAndRadiusBySpeedButNotHeight() {
        var dimensions = SourceMeleeCollision.resolveDimensions(profile(0,0,0),6,1.7f,1.25f);
        assertEquals(2.55f,dimensions.forwardOffsetBlocks(),.000001f);
        assertEquals(1.5f,dimensions.verticalOffsetBlocks(),.000001f);
        assertEquals(2.65625f,dimensions.radiusBlocks(),.000001f);
    }

    @Test
    void explicitWeaponDimensionsKeepPointContactAndCustomRadiusScale() {
        var point = SourceMeleeCollision.resolveDimensions(
                profile(50.0f, 80.0f, 0.0f), 6.0f, 1.0f, 1.0f);
        assertFalse(point.unitFallback());
        assertEquals(1.25f, point.forwardOffsetBlocks(), 0.000001f);
        assertEquals(2.0f, point.verticalOffsetBlocks(), 0.000001f);
        assertEquals(0.0f, point.radiusBlocks(), 0.000001f);

        var volume = SourceMeleeCollision.resolveDimensions(
                profile(60.0f, 100.0f, 70.0f), 6.0f, 1.0f, 1.25f);
        assertEquals(2.1875f, volume.radiusBlocks(), 0.000001f);
    }

    private static WeaponSourceProfile profile(float width, float height, float radius) {
        return new WeaponSourceProfile(
                1, 1, 0, 800, 0, 0, "atk01_dash01", "atk01_dash02", 0.0f,
                1.0f, 0, 0, 0, 1, 200, 1000,
                0, 0, 0, width, height, radius, "",
                "", "", "", "", "", "", 0, "", "", Map.of(), "", 1.0f,
                "", "", "", 0.0f, 0, 0, 0, "", 0.0f,
                List.of(), "not-applicable", ProjectileSubWeaponProfile.UNRESOLVED,
                "literal-test-profile");
    }
}
