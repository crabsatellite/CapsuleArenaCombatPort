package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceFunnelLinkedTargetRuntimeTest {
    @Test
    void strictFiveHundredFiftyUnitLinkThresholdIsPreserved() {
        double unitsPerBlock = ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
        double boundary = SourceFunnelLinkedTargetRuntime.LINK_DISTANCE_RAW / unitsPerBlock;

        assertTrue(SourceFunnelLinkedTargetRuntime.isLinked(
                boundary - 1.0E-6, 0.0, 0.0,
                0.0, 0.0, 0.0, unitsPerBlock));
        assertFalse(SourceFunnelLinkedTargetRuntime.isLinked(
                boundary, 0.0, 0.0,
                0.0, 0.0, 0.0, unitsPerBlock));
        assertFalse(SourceFunnelLinkedTargetRuntime.isLinked(
                boundary + 1.0E-6, 0.0, 0.0,
                0.0, 0.0, 0.0, unitsPerBlock));
    }

    @Test
    void linkedTargetOverridesTheDirectionClassConsumer() {
        assertEquals(SourceShieldHitResolver.CLASS_2,
                SourceFunnelLinkedTargetRuntime.resolveDirectionClass(
                        SourceShieldHitResolver.CLASS_4, true));
        assertEquals(SourceShieldHitResolver.CLASS_4,
                SourceFunnelLinkedTargetRuntime.resolveDirectionClass(
                        SourceShieldHitResolver.CLASS_4, false));
    }

    @Test
    void linkedBeamUsesFourTimesRadiusOrTwoDuringBoostStart() {
        assertEquals(4.0f,
                SourceFunnelLinkedTargetRuntime.linkedBeamCollisionRadiusMultiplier(false));
        assertEquals(2.0f,
                SourceFunnelLinkedTargetRuntime.linkedBeamCollisionRadiusMultiplier(true));
    }
}
