package dev.capsulearena.movement;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link MovementState} transition rules — verifying the original
 * CUnitMoveFSM state transition table.
 */
class MovementStateTransitionTest {

    // =========================================================================
    // Specific transition checks
    // =========================================================================

    @Nested
    @DisplayName("WAIT transitions")
    class WaitTransitions {

        @Test
        @DisplayName("WAIT -> RUN allowed")
        void waitToRun() {
            assertTrue(MovementState.WAIT.canTransitionTo(MovementState.RUN));
        }

        @Test
        @DisplayName("WAIT -> BOOST_START allowed")
        void waitToBoostStart() {
            assertTrue(MovementState.WAIT.canTransitionTo(MovementState.BOOST_START));
        }

        @Test
        @DisplayName("WAIT -> DASH allowed")
        void waitToDash() {
            assertTrue(MovementState.WAIT.canTransitionTo(MovementState.DASH));
        }

        @Test
        @DisplayName("WAIT -> TRANSFORM allowed")
        void waitToTransform() {
            assertTrue(MovementState.WAIT.canTransitionTo(MovementState.TRANSFORM));
        }

        @Test
        @DisplayName("WAIT -> BOOST_END blocked")
        void waitToBoostEnd() {
            assertFalse(MovementState.WAIT.canTransitionTo(MovementState.BOOST_END));
        }

        @Test
        @DisplayName("WAIT -> WAIT blocked (self-transition)")
        void waitToWait() {
            assertFalse(MovementState.WAIT.canTransitionTo(MovementState.WAIT));
        }
    }

    @Nested
    @DisplayName("RUN transitions")
    class RunTransitions {

        @Test
        @DisplayName("RUN -> WAIT allowed")
        void runToWait() {
            assertTrue(MovementState.RUN.canTransitionTo(MovementState.WAIT));
        }

        @Test
        @DisplayName("RUN -> BOOST_START allowed")
        void runToBoostStart() {
            assertTrue(MovementState.RUN.canTransitionTo(MovementState.BOOST_START));
        }

        @Test
        @DisplayName("RUN -> DASH allowed")
        void runToDash() {
            assertTrue(MovementState.RUN.canTransitionTo(MovementState.DASH));
        }
    }

    @Nested
    @DisplayName("BOOST_DASH transitions")
    class BoostDashTransitions {

        @Test
        @DisplayName("BOOST_DASH -> WAIT allowed")
        void boostDashToWait() {
            assertTrue(MovementState.BOOST_DASH.canTransitionTo(MovementState.WAIT));
        }

        @Test
        @DisplayName("BOOST_DASH -> BOOST_END allowed")
        void boostDashToBoostEnd() {
            assertTrue(MovementState.BOOST_DASH.canTransitionTo(MovementState.BOOST_END));
        }

        @Test
        @DisplayName("BOOST_START -> RUN blocked")
        void boostStartToRun() {
            assertFalse(MovementState.BOOST_START.canTransitionTo(MovementState.RUN));
        }
    }

    @Nested
    @DisplayName("KNOCKDOWN transitions")
    class KnockdownTransitions {

        @Test
        @DisplayName("KNOCKDOWN -> KNOCKDOWN_RECOVERY allowed")
        void knockdownToRecovery() {
            assertTrue(MovementState.KNOCKDOWN.canTransitionTo(MovementState.KNOCKDOWN_RECOVERY));
        }

        @Test
        @DisplayName("KNOCKDOWN -> WAIT allowed")
        void knockdownToWait() {
            assertTrue(MovementState.KNOCKDOWN.canTransitionTo(MovementState.WAIT));
        }

        @Test
        @DisplayName("KNOCKDOWN -> BOOST_START blocked")
        void knockdownToBoostBlocked() {
            assertFalse(MovementState.KNOCKDOWN.canTransitionTo(MovementState.BOOST_START));
        }

        @Test
        @DisplayName("KNOCKDOWN -> RUN blocked")
        void knockdownToRun() {
            assertFalse(MovementState.KNOCKDOWN.canTransitionTo(MovementState.RUN));
        }
    }

    // =========================================================================
    // HURT/KNOCKDOWN can always be entered from any state
    // =========================================================================

    @ParameterizedTest
    @EnumSource(value = MovementState.class,
            names = {"HURT", "KNOCKDOWN", "KNOCK_UP", "DEATH", "TAG_WAIT", "APPEAR", "BURROW"},
            mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("HURT can be entered from combat-active states")
    void hurtFromCombatActiveStates(MovementState source) {
        assertTrue(source.canTransitionTo(MovementState.HURT),
                source + " should allow transition to HURT");
    }

    @ParameterizedTest
    @EnumSource(value = MovementState.class,
            names = {"KNOCKDOWN", "KNOCKDOWN_RECOVERY", "DEATH", "TAG_WAIT", "APPEAR", "BURROW"},
            mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("KNOCKDOWN can be entered from most combat-active states")
    void knockdownFromCombatActiveStates(MovementState source) {
        assertTrue(source.canTransitionTo(MovementState.KNOCKDOWN),
                source + " should allow transition to KNOCKDOWN");
    }

    // =========================================================================
    // State properties
    // =========================================================================

    @Nested
    @DisplayName("State properties")
    class PropertyTests {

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
        @DisplayName("WAIT requires 0.0 energy")
        void waitNoEnergy() {
            assertEquals(0.0f, MovementState.WAIT.boostEnergyRequired(), 1e-4f);
        }

        @Test
        @DisplayName("fromId returns correct states")
        void fromId() {
            assertEquals(MovementState.WAIT, MovementState.fromId(0x01));
            assertEquals(MovementState.RUN, MovementState.fromId(0x02));
            assertEquals(MovementState.KNOCKDOWN, MovementState.fromId(0x0C));
        }

        @Test
        @DisplayName("fromId with unknown ID returns UNKNOWN")
        void fromIdUnknown() {
            assertEquals(MovementState.UNKNOWN, MovementState.fromId(99));
        }
    }
}
