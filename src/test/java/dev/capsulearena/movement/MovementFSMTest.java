package dev.capsulearena.movement;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link MovementFSM} — state transitions, tick dispatch,
 * animation names, and energy gate checks.
 *
 * MovementFSM runtime bridge contracts are covered by {@link MovementFsmRuntimeBridgeTest}.
 */
class MovementFSMTest {
    // =========================================================================
    // MovementState transition rules tested via transitionTo logic
    // =========================================================================

    @Nested
    @DisplayName("State transition rules")
    class TransitionRuleTests {

        @Test
        @DisplayName("WAIT allows transition to RUN")
        void waitToRun() {
            assertTrue(MovementState.WAIT.canTransitionTo(MovementState.RUN));
        }

        @Test
        @DisplayName("WAIT allows transition to BOOST_START")
        void waitToBoostStart() {
            assertTrue(MovementState.WAIT.canTransitionTo(MovementState.BOOST_START));
        }

        @Test
        @DisplayName("RUN allows transition to WAIT")
        void runToWait() {
            assertTrue(MovementState.RUN.canTransitionTo(MovementState.WAIT));
        }

        @Test
        @DisplayName("KNOCKDOWN -> BOOST_START is blocked")
        void knockdownToBoostBlocked() {
            assertFalse(MovementState.KNOCKDOWN.canTransitionTo(MovementState.BOOST_START));
        }
    }

    // =========================================================================
    // Animation name expectations per state
    // =========================================================================

    @Nested
    @DisplayName("Animation name expectations")
    class AnimationNameTests {

        @Test
        @DisplayName("WAIT animation is 'wait_01'")
        void waitAnimation() {
            assertEquals("wait_01", MovementState.WAIT.animationName());
        }

        @Test
        @DisplayName("RUN animation is 'run_forward'")
        void runAnimation() {
            assertEquals("run_forward", MovementState.RUN.animationName());
        }

        @Test
        @DisplayName("BOOST_START animation is 'boost_forward_01'")
        void boostStartAnimation() {
            assertEquals("boost_forward_01", MovementState.BOOST_START.animationName());
        }

        @Test
        @DisplayName("HURT animation is 'hurt'")
        void hurtAnimation() {
            assertEquals("hurt", MovementState.HURT.animationName());
        }

        @Test
        @DisplayName("KNOCKDOWN animation is 'knockdown'")
        void knockdownAnimation() {
            assertEquals("knockdown", MovementState.KNOCKDOWN.animationName());
        }

        @Test
        @DisplayName("Legacy recovery continues 'knockdown', not a second ANI")
        void knockdownRecoveryAnimation() {
            assertEquals("knockdown", MovementState.KNOCKDOWN_RECOVERY.animationName());
        }

        @Test
        @DisplayName("BOOST_END animation is 'boost_forward_03'")
        void boostEndAnimation() {
            assertEquals("boost_forward_03", MovementState.BOOST_END.animationName());
        }

        @Test
        @DisplayName("TRANSFORM animation is 'change_ms'")
        void transformAnimation() {
            assertEquals("change_ms", MovementState.TRANSFORM.animationName());
        }
    }

    // =========================================================================
    // Energy thresholds
    // =========================================================================

    @Nested
    @DisplayName("Energy thresholds")
    class EnergyTests {

        @Test
        @DisplayName("BOOST_START requires 10.0 energy")
        void boostStartEnergy() {
            assertEquals(10.0f, MovementState.BOOST_START.boostEnergyRequired(), 1e-4f);
        }

        @Test
        @DisplayName("DASH requires 15.0 energy")
        void dashEnergy() {
            assertEquals(15.0f, MovementState.DASH.boostEnergyRequired(), 1e-4f);
        }

        @Test
        @DisplayName("THRUST_START command admission requires 15.0 energy")
        void thrustStartEnergy() {
            assertEquals(15.0f, MovementState.THRUST_START.boostEnergyRequired(), 1e-4f);
        }

        @Test
        @DisplayName("WAIT requires 0.0 energy (free)")
        void waitNoEnergy() {
            assertEquals(0.0f, MovementState.WAIT.boostEnergyRequired(), 1e-4f);
        }

        @Test
        @DisplayName("RUN requires 0.0 energy (free)")
        void runNoEnergy() {
            assertEquals(0.0f, MovementState.RUN.boostEnergyRequired(), 1e-4f);
        }

        @Test
        @DisplayName("HURT requires 0.0 energy (forced)")
        void hurtNoEnergy() {
            assertEquals(0.0f, MovementState.HURT.boostEnergyRequired(), 1e-4f);
        }
    }

    // =========================================================================
    // Grounded / airborne flags
    // =========================================================================

    @Nested
    @DisplayName("Grounded / airborne flags")
    class GroundedTests {

        @Test
        @DisplayName("WAIT is grounded")
        void waitGrounded() {
            assertTrue(MovementState.WAIT.isGrounded());
        }

        @Test
        @DisplayName("RUN is grounded")
        void runGrounded() {
            assertTrue(MovementState.RUN.isGrounded());
        }

        @Test
        @DisplayName("BOOST_START is not grounded by default")
        void boostStartNotGrounded() {
            assertFalse(MovementState.BOOST_START.isGrounded());
        }

        @Test
        @DisplayName("KNOCKDOWN is not grounded")
        void knockdownNotGrounded() {
            assertFalse(MovementState.KNOCKDOWN.isGrounded());
        }
    }

    // =========================================================================
    // State ID lookup
    // =========================================================================

    @Test
    @DisplayName("All states have unique IDs")
    void uniqueStateIds() {
        MovementState[] states = MovementState.values();
        for (int i = 0; i < states.length; i++) {
            for (int j = i + 1; j < states.length; j++) {
                assertNotEquals(states[i].getStateId(), states[j].getStateId(),
                        states[i] + " and " + states[j] + " have duplicate IDs");
            }
        }
    }

    @Test
    @DisplayName("fromId roundtrips for all states")
    void fromIdRoundtrip() {
        for (MovementState s : MovementState.values()) {
            assertEquals(s, MovementState.fromId(s.getStateId()),
                    "fromId(" + s.getStateId() + ") should return " + s);
        }
    }
}
