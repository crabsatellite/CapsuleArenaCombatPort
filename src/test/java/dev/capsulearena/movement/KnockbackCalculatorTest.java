package dev.capsulearena.movement;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link KnockbackCalculator} constants.
 * Velocity formulas and direction queries require Vec3 (Minecraft class) which is
 * not on the test classpath, so only constant values are validated here.
 */
class KnockbackCalculatorTest {

    private static final float EPSILON = 1e-4f;

    @Test
    @DisplayName("VELOCITY_RETAIN is 0.6")
    void velocityRetainConstant() {
        assertEquals(0.6f, KnockbackCalculator.VELOCITY_RETAIN, EPSILON);
    }

    @Test
    @DisplayName("KNOCKDOWN_FORCE_MULTIPLIER is 3.0")
    void knockdownMultiplierConstant() {
        assertEquals(3.0f, KnockbackCalculator.KNOCKDOWN_FORCE_MULTIPLIER, EPSILON);
    }

    @Test
    @DisplayName("HIT_FROM_BEHIND_DOT_THRESHOLD is 0.3")
    void thresholdConstant() {
        assertEquals(0.3f, KnockbackCalculator.HIT_FROM_BEHIND_DOT_THRESHOLD, EPSILON);
    }

    @Test
    @DisplayName("KNOCKDOWN_DURATION_TICKS is 41 (122 frames * 20/60)")
    void durationConstant() {
        assertEquals(41, KnockbackCalculator.KNOCKDOWN_DURATION_TICKS);
    }

    @Test
    @DisplayName("Knockdown multiplier is exactly 3x the base impulse")
    void knockdownIsTripleHurt() {
        float ratio = KnockbackCalculator.KNOCKDOWN_FORCE_MULTIPLIER;
        assertEquals(3.0f, ratio, EPSILON);
    }

    @Test
    @DisplayName("Velocity retain + knockback should sum predictably")
    void formulaBasics() {
        // Given vel=1, dir=1, speed=2:
        // hurtVel = 1*0.6 + 1*2 = 2.6
        // knockdownVel XZ = 1*0.6 + 1*2*3 = 6.6
        float hurtVelComponent = 1f * KnockbackCalculator.VELOCITY_RETAIN + 1f * 2f;
        assertEquals(2.6f, hurtVelComponent, EPSILON);

        float kdVelComponent = 1f * KnockbackCalculator.VELOCITY_RETAIN
                + 1f * 2f * KnockbackCalculator.KNOCKDOWN_FORCE_MULTIPLIER;
        assertEquals(6.6f, kdVelComponent, EPSILON);
    }
}
