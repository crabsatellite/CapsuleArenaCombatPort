package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SourceMeleeTrackingRuntimeTest {
    @Test void normalFacingEligibilityAllowsZeroButRejectsBackHemisphere() {
        assertTrue(SourceMeleeTrackingRuntime.admitsForwardTarget(0,0,1,8,0,0));
        assertTrue(SourceMeleeTrackingRuntime.admitsForwardTarget(0,0,1,0,0,8));
        assertFalse(SourceMeleeTrackingRuntime.admitsForwardTarget(0,0,1,0,0,-8));
        assertFalse(SourceMeleeTrackingRuntime.admitsForwardTarget(0,0,Double.NaN,0,0,8));
    }
    @Test
    void authenticatesDirectAndTrackingExtraAttackBranches() {
        assertTrue(SourceMeleeTrackingRuntime.usesTracking(1, 0));
        assertFalse(SourceMeleeTrackingRuntime.usesTracking(1, 1));
        assertFalse(SourceMeleeTrackingRuntime.usesTracking(2, 0));
    }

    @Test
    void resolvesZeroFactorAndSourceQuickStepInput() {
        assertEquals(0.95f,
                SourceMeleeTrackingRuntime.resolveTrackingFactor(0.0f), 1.0e-7f);
        assertEquals(0.95f,
                SourceMeleeTrackingRuntime.resolveTrackingFactor(4.0f), 1.0e-7f);
        assertEquals(0.0f,
                SourceMeleeTrackingRuntime.resolveTrackingFactor(-1.0f), 1.0e-7f);
        assertEquals(725.0 / 60.0 / 2.5000002 * 0.95,
                SourceMeleeTrackingRuntime.sourceInputPerUpdate(725, 0.0f), 1.0e-7);
    }

    @Test
    void stepsOneSourceUpdateWithLiteralPointSixRecurrenceOrCoasts() {
        var forward = new SourceMeleeTrackingRuntime.Horizontal(0.0, 1.0);
        var velocity = SourceMeleeTrackingRuntime.Horizontal.ZERO;
        double displacement = 0.0;
        double travelled = 0.0;
        double[] expected = {4.0, 6.4, 7.84};
        for (double speed : expected) {
            velocity = SourceMeleeTrackingRuntime.stepVelocity(velocity, forward, 4.0);
            assertEquals(speed, velocity.z(), 1.0e-9);
            displacement += SourceMeleeTrackingRuntime.displacementBlocks(velocity).z();
            travelled += velocity.length();
        }
        assertEquals((4.0 + 6.4 + 7.84) / 40.0, displacement, 1.0e-9);
        assertEquals(18.24, travelled, 1.0e-9);
        // No written input (+0x1F0 zero) leaves Move coasting.
        assertEquals(7.84 * 0.9,
                SourceMeleeTrackingRuntime.stepVelocity(velocity, forward, 0.0).z(), 1.0e-9);
    }

    @Test
    void clampsTurnPerSourceUpdateWithoutPositiveDotGate() {
        assertEquals(45.0f,
                SourceMeleeTrackingRuntime.turnToward(0.0f, 90.0f, 3), 1.0e-6f);
        assertEquals(-45.0f,
                SourceMeleeTrackingRuntime.turnToward(0.0f, -90.0f, 3), 1.0e-6f);
        assertEquals(75.0,
                SourceMeleeTrackingRuntime.acquisitionRangeBlocks(3000), 1.0e-9);
        assertEquals(85.0,
                SourceMeleeTrackingRuntime.acquisitionRangeBlocks(3000, 400.0f),
                1.0e-9);
    }

    @Test
    void verticalTrackingStepsOneSourceUpdateAtATime() {
        assertEquals(0.05, SourceMeleeTrackingRuntime.verticalStepBlocks(0, 1), 1.0e-9);
        assertEquals(0.142625, threeVerticalSteps(0, 1), 1.0e-9);
        assertEquals(-0.142625, threeVerticalSteps(0, -1), 1.0e-9);
        assertEquals(0.75, threeVerticalSteps(0, 10), 1.0e-9);
        assertEquals(0.0, threeVerticalSteps(7, 7), 1.0e-9);
    }

    private static double threeVerticalSteps(double currentY, double targetY) {
        double vertical = 0.0;
        for (int update = 0; update < 3; update++) {
            vertical += SourceMeleeTrackingRuntime.verticalStepBlocks(currentY + vertical, targetY);
        }
        return vertical;
    }

    @Test
    void theCoastTakesTheTerrainsFactorAndKeepsExactlyPointNineOnNormalGround() {
        assertEquals(0.9, SourceMeleeTrackingRuntime.coastFactor(dev.capsulearena.movement.FrictionModel.TerrainType.NORMAL));
        assertEquals((double) 0.97f, SourceMeleeTrackingRuntime.coastFactor(dev.capsulearena.movement.FrictionModel.TerrainType.ICE));
        var velocity = new SourceMeleeTrackingRuntime.Horizontal(10.0, 0.0);
        var forward = new SourceMeleeTrackingRuntime.Horizontal(0.0, 1.0);
        assertEquals(SourceMeleeTrackingRuntime.stepVelocity(velocity, forward, 0.0),
                SourceMeleeTrackingRuntime.stepVelocity(velocity, forward, 0.0, 0.9));
        assertEquals(10.0 * 0.97f, SourceMeleeTrackingRuntime.stepVelocity(velocity, forward, 0.0, 0.97f).x(), 1e-9);
    }
}
