package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SourceJumpTerrainRulesTest {
    private static final int ORDINARY = 0;
    private static final int LOW_GRAVITY = SourceTerrainFlags.LOW_GRAVITY;
    private static final int FLIGHT = SourceTerrainFlags.FLIGHT;
    private static final int REENTRY = SourceTerrainFlags.REENTRY;

    @Test void groundEntersTheAirStateOnFlightTerrainUnlessAnObjectIsBelow() {
        assertTrue(SourceJumpTerrainRules.groundEntersAirState(FLIGHT, true, false, false));
        assertTrue(SourceJumpTerrainRules.groundEntersAirState(FLIGHT, false, false, false));
        assertFalse(SourceJumpTerrainRules.groundEntersAirState(FLIGHT, false, true, false));
    }

    @Test void lowGravityTerrainEntersTheAirStateOnlyOffTheTerrain() {
        assertTrue(SourceJumpTerrainRules.groundEntersAirState(LOW_GRAVITY, false, false, false));
        assertFalse(SourceJumpTerrainRules.groundEntersAirState(LOW_GRAVITY, true, false, false));
        assertFalse(SourceJumpTerrainRules.groundEntersAirState(LOW_GRAVITY, false, true, false));
    }

    @Test void otherTerrainKeepsGround() {
        for (int flags : new int[] {ORDINARY, REENTRY, SourceTerrainFlags.LOW_FRICTION, SourceTerrainFlags.FALLING_SPACE})
            for (boolean terrain : new boolean[] {false, true})
                for (boolean object : new boolean[] {false, true})
                    assertFalse(SourceJumpTerrainRules.groundEntersAirState(flags, terrain, object, false));
    }

    @Test void deepWaterEntersTheAirStateWithNeitherContact() {
        assertTrue(SourceJumpTerrainRules.groundEntersAirState(ORDINARY, false, false, true));
        assertFalse(SourceJumpTerrainRules.groundEntersAirState(ORDINARY, true, false, true), "standing on the bottom");
        assertFalse(SourceJumpTerrainRules.groundEntersAirState(ORDINARY, false, true, true), "over an object");
    }

    @Test void flightTerrainReturnsToGroundOnlyOverAnObjectWithTheKeyUp() {
        assertTrue(SourceJumpTerrainRules.airStateReturnsToGround(FLIGHT, true, false));
        assertFalse(SourceJumpTerrainRules.airStateReturnsToGround(FLIGHT, true, true));
        assertFalse(SourceJumpTerrainRules.airStateReturnsToGround(FLIGHT, false, false));
        assertFalse(SourceJumpTerrainRules.airStateReturnsToGround(LOW_GRAVITY, true, false));
    }

    @Test void onlyFlightTerrainRefusesTheReleasedLanding() {
        assertFalse(SourceJumpTerrainRules.releasedContactLands(FLIGHT));
        assertFalse(SourceJumpTerrainRules.releasedContactLands(FLIGHT | LOW_GRAVITY));
        assertTrue(SourceJumpTerrainRules.releasedContactLands(LOW_GRAVITY));
        assertTrue(SourceJumpTerrainRules.releasedContactLands(ORDINARY));
    }

    @Test void terrain1500ClearsTheSecondJumpAgain() {
        assertTrue(SourceJumpTerrainRules.secondJumpStaysUsed(ORDINARY));
        assertTrue(SourceJumpTerrainRules.secondJumpStaysUsed(SourceTerrainFlags.FALLING_SPACE));
        for (int flags : new int[] {LOW_GRAVITY, FLIGHT, REENTRY})
            assertFalse(SourceJumpTerrainRules.secondJumpStaysUsed(flags));
    }

    @Test void fallingSpeedIntegratesAtAFifthOnTerrain0x500() {
        assertEquals(-0.2f, SourceJumpCurve.integratedStep(-1.0f, FLIGHT));
        assertEquals(-0.2f, SourceJumpCurve.integratedStep(-1.0f, LOW_GRAVITY));
        assertEquals(1.0f, SourceJumpCurve.integratedStep(1.0f, FLIGHT));
        assertEquals(-1.0f, SourceJumpCurve.integratedStep(-1.0f, REENTRY));
        assertEquals(-1.0f, SourceJumpCurve.integratedStep(-1.0f, ORDINARY));
    }

    @Test void ordinaryTerrainKeepsTheReleasedAndDiveTicks() {
        var released = SourceJumpCurve.minecraftReleasedTick(-3.0f, 1.0f, ORDINARY);
        var unflagged = SourceJumpCurve.minecraftReleasedTick(-3.0f, 1.0f);
        assertEquals(unflagged.minecraftDelta(), released.minecraftDelta());
        assertEquals(SourceJumpCurve.minecraftDiveTick(-3.0f, 1.0f).minecraftDelta(),
                SourceJumpCurve.minecraftDiveTick(-3.0f, 1.0f, ORDINARY).minecraftDelta());
        var lowGravity = SourceJumpCurve.minecraftReleasedTick(-3.0f, 1.0f, LOW_GRAVITY);
        assertEquals(released.finalSourceStep(), lowGravity.finalSourceStep());
        assertEquals(released.minecraftDelta() * 0.2, lowGravity.minecraftDelta(), 1e-6);
    }
}
