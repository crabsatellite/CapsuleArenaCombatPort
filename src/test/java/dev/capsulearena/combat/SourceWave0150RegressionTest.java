package dev.capsulearena.combat;

import dev.capsulearena.movement.SourceJumpCurve;
import dev.capsulearena.movement.SourceReleasedJumpMotion;
import dev.capsulearena.movement.SourceTerrainFlags;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure JUnit regressions for Wave 3 water and space DiveControl physics. */
public class SourceWave0150RegressionTest {
    @Test
    void diveTickSkips0x500FallingDampingOnSpaceAndLowGravity() {
        var ordinary = SourceJumpCurve.minecraftDiveTick(-3.0f, 1.0f, 0);
        var flight = SourceJumpCurve.minecraftDiveTick(-3.0f, 1.0f, SourceTerrainFlags.FLIGHT);
        var lowGrav = SourceJumpCurve.minecraftDiveTick(-3.0f, 1.0f, SourceTerrainFlags.LOW_GRAVITY);
        assertEquals(ordinary.minecraftDelta(), flight.minecraftDelta(), 1e-6);
        assertEquals(ordinary.minecraftDelta(), lowGrav.minecraftDelta(), 1e-6);
        assertTrue(flight.finalSourceStep() <= -5.0f && flight.minecraftDelta() < -0.35);
    }

    @Test
    void waterAndSpaceReleasedDiveContextsMatchNativeSpeedRatios() {
        var passiveWater = new SourceJumpCurve.ReleasedContext(
                10001, 0, 9, true, true, false, false, false, 1.0f, 1.0f, 0);
        var divingWater = new SourceJumpCurve.ReleasedContext(
                10001, 0, 9, true, true, false, false, true, 1.0f, 1.0f, 0);
        var passiveWaterTick = SourceReleasedJumpMotion.resolve(-5.0f, List.of(passiveWater, passiveWater, passiveWater));
        var divingWaterTick = SourceReleasedJumpMotion.resolve(-5.0f, List.of(divingWater, divingWater, divingWater));
        assertEquals(passiveWaterTick.minecraftDelta() * 5.0, divingWaterTick.minecraftDelta(), 1e-5);

        var passiveSpace = new SourceJumpCurve.ReleasedContext(
                10001, 0, 9, false, false, false, false, false, 1.0f, 1.0f, SourceTerrainFlags.FLIGHT);
        var divingSpace = new SourceJumpCurve.ReleasedContext(
                10001, 0, 9, false, false, false, false, true, 1.0f, 1.0f, SourceTerrainFlags.FLIGHT);
        var passiveSpaceTick = SourceReleasedJumpMotion.resolve(-0.1f, List.of(passiveSpace, passiveSpace, passiveSpace));
        var divingSpaceTick = SourceReleasedJumpMotion.resolve(-9.0f, List.of(divingSpace, divingSpace, divingSpace));
        assertTrue(Math.abs(passiveSpaceTick.minecraftDelta()) < 0.01);
        assertTrue(divingSpaceTick.minecraftDelta() < -0.7);
    }
}
