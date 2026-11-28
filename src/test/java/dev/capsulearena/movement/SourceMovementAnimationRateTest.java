package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SourceMovementAnimationRateTest {
    @Test
    void unit10001MotiveRateSelectsLiteralBoostPhaseRates() {
        float motive = 2.6400001f;
        assertEquals(motive, SourceMovementAnimationRate.boostRate(motive, 0, 1, false), 0.000001f);
        assertEquals(1.0f, SourceMovementAnimationRate.boostRate(motive, 0, 2, false), 0.000001f);
        assertEquals(motive, SourceMovementAnimationRate.boostRate(motive, 0, 3, false), 0.000001f);
        assertEquals(13.200001f, SourceMovementAnimationRate.boostRate(motive, 0, 2, true), 0.00001f);
        assertEquals(15.840001f, SourceMovementAnimationRate.boostRate(motive, 0, 3, true), 0.00001f);
    }

    @Test
    void c1cIsAUnitScaleAdditiveAnimationBonusWithoutPointZeroZeroOneConversion() {
        float motive = 2.6400001f;
        assertEquals(92.6400001f,
                SourceMovementAnimationRate.jumpOrTransformRate(motive, 90.0f), 0.00001f);
        assertEquals(103.2f,
                SourceMovementAnimationRate.boostRate(motive, 90.0f, 2, true), 0.00001f);
        assertEquals(1.0f,
                SourceMovementAnimationRate.boostRate(motive, 90.0f, 2, false), 0.00001f);
    }

    @Test
    void runRateConvertsTheAdaptedVelocityBackToSourceFrameUnits() {
        assertEquals(0.6603315f,
                SourceMovementAnimationRate.runRateFromMinecraftSpeed(0.19809945),
                0.00001f);
        assertEquals(1.0f,
                SourceMovementAnimationRate.runRateFromMinecraftSpeed(0.01),
                0.00001f);
    }
}
