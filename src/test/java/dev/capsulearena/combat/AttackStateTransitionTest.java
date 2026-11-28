package dev.capsulearena.combat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link AttackState} transition rules — verifying the original
 * CUnitAttackFSM state transition table.
 */
class AttackStateTransitionTest {

    // =========================================================================
    // IDLE transitions
    // =========================================================================

    @Nested
    @DisplayName("IDLE transitions")
    class IdleTransitions {

        @Test
        @DisplayName("IDLE -> MELEE_TRACKING allowed")
        void toMeleeTracking() {
            assertTrue(AttackState.IDLE.canTransitionTo(AttackState.MELEE_TRACKING));
        }

        @Test
        @DisplayName("IDLE -> RANGE_ATTACK allowed")
        void toRangeAttack() {
            assertTrue(AttackState.IDLE.canTransitionTo(AttackState.RANGE_ATTACK));
        }

        @Test
        @DisplayName("IDLE -> SPECIAL_ATTACK allowed")
        void toSpecialAttack() {
            assertTrue(AttackState.IDLE.canTransitionTo(AttackState.SPECIAL_ATTACK));
        }

        @Test
        @DisplayName("IDLE -> GUARD_START allowed")
        void toGuardStart() {
            assertTrue(AttackState.IDLE.canTransitionTo(AttackState.GUARD_START));
        }

        @Test
        @DisplayName("IDLE -> SNIPING allowed")
        void toSniping() {
            assertTrue(AttackState.IDLE.canTransitionTo(AttackState.SNIPING));
        }

        @Test
        @DisplayName("IDLE -> FUNNEL_DEPLOY allowed")
        void toFunnelDeploy() {
            assertTrue(AttackState.IDLE.canTransitionTo(AttackState.FUNNEL_DEPLOY));
        }

        @Test
        @DisplayName("IDLE -> MELEE_ATTACK allowed (for non-MELEE weapon types in slot 0)")
        void toMeleeAttackAllowed() {
            assertTrue(AttackState.IDLE.canTransitionTo(AttackState.MELEE_ATTACK));
        }

        @Test
        @DisplayName("IDLE -> IDLE blocked (self-transition)")
        void toIdleBlocked() {
            assertFalse(AttackState.IDLE.canTransitionTo(AttackState.IDLE));
        }
    }

    // =========================================================================
    // MELEE_ATTACK transitions
    // =========================================================================

    @Nested
    @DisplayName("MELEE_ATTACK transitions")
    class MeleeAttackTransitions {

        @Test
        @DisplayName("MELEE_ATTACK -> MELEE_RECOVERY allowed")
        void toRecovery() {
            assertTrue(AttackState.MELEE_ATTACK.canTransitionTo(AttackState.MELEE_RECOVERY));
        }

        @Test
        @DisplayName("MELEE_ATTACK -> MELEE_ATTACK allowed (combo continuation)")
        void toSelf() {
            assertTrue(AttackState.MELEE_ATTACK.canTransitionTo(AttackState.MELEE_ATTACK));
        }

        @Test
        @DisplayName("MELEE_ATTACK -> IDLE blocked")
        void toIdleBlocked() {
            assertFalse(AttackState.MELEE_ATTACK.canTransitionTo(AttackState.IDLE));
        }

        @Test
        @DisplayName("MELEE_ATTACK -> RANGE_ATTACK blocked")
        void toRangeBlocked() {
            assertFalse(AttackState.MELEE_ATTACK.canTransitionTo(AttackState.RANGE_ATTACK));
        }
    }

    // =========================================================================
    // KNOCKDOWN transitions
    // =========================================================================

    @Nested
    @DisplayName("KNOCKDOWN transitions")
    class KnockdownTransitions {

        @Test
        @DisplayName("KNOCKDOWN -> IDLE allowed")
        void toIdle() {
            assertTrue(AttackState.KNOCKDOWN.canTransitionTo(AttackState.IDLE));
        }

        @Test
        @DisplayName("KNOCKDOWN -> MELEE_TRACKING blocked")
        void toMeleeBlocked() {
            assertFalse(AttackState.KNOCKDOWN.canTransitionTo(AttackState.MELEE_TRACKING));
        }

        @Test
        @DisplayName("KNOCKDOWN -> RANGE_ATTACK blocked")
        void toRangeBlocked() {
            assertFalse(AttackState.KNOCKDOWN.canTransitionTo(AttackState.RANGE_ATTACK));
        }
    }

    // =========================================================================
    // HURT_FLINCH / KNOCKDOWN can be entered from ANY state
    // =========================================================================

    @ParameterizedTest
    @EnumSource(AttackState.class)
    @DisplayName("HURT_FLINCH can be entered from any state")
    void hurtFromAnyState(AttackState source) {
        assertTrue(source.canTransitionTo(AttackState.HURT_FLINCH),
                source + " should allow transition to HURT_FLINCH");
    }

    @ParameterizedTest
    @EnumSource(AttackState.class)
    @DisplayName("KNOCKDOWN can be entered from any state")
    void knockdownFromAnyState(AttackState source) {
        assertTrue(source.canTransitionTo(AttackState.KNOCKDOWN),
                source + " should allow transition to KNOCKDOWN");
    }

    // =========================================================================
    // Additional transition rules
    // =========================================================================

    @Nested
    @DisplayName("Other transitions")
    class OtherTransitions {

        @Test
        @DisplayName("RANGE_ATTACK -> RANGE_RECOVERY allowed")
        void rangeToRecovery() {
            assertTrue(AttackState.RANGE_ATTACK.canTransitionTo(AttackState.RANGE_RECOVERY));
        }

        @Test
        @DisplayName("RANGE_ATTACK -> IDLE blocked")
        void rangeToIdleBlocked() {
            assertFalse(AttackState.RANGE_ATTACK.canTransitionTo(AttackState.IDLE));
        }

        @Test
        @DisplayName("SPECIAL_ATTACK -> SPECIAL_RECOVERY allowed")
        void specialToRecovery() {
            assertTrue(AttackState.SPECIAL_ATTACK.canTransitionTo(AttackState.SPECIAL_RECOVERY));
        }

        @Test
        @DisplayName("GUARD_START -> GUARDING allowed")
        void guardStartToGuarding() {
            assertTrue(AttackState.GUARD_START.canTransitionTo(AttackState.GUARDING));
        }

        @Test
        @DisplayName("GUARD_START -> GUARD_END allowed on input release")
        void guardStartToEnd() {
            assertTrue(AttackState.GUARD_START.canTransitionTo(AttackState.GUARD_END));
        }

        @Test
        @DisplayName("GUARDING -> GUARD_END allowed")
        void guardingToEnd() {
            assertTrue(AttackState.GUARDING.canTransitionTo(AttackState.GUARD_END));
        }

        @Test
        @DisplayName("GUARD_END -> IDLE allowed")
        void guardEndToIdle() {
            assertTrue(AttackState.GUARD_END.canTransitionTo(AttackState.IDLE));
        }

        @Test
        @DisplayName("GUARD_END -> anything else blocked")
        void guardEndLimited() {
            assertFalse(AttackState.GUARD_END.canTransitionTo(AttackState.MELEE_TRACKING));
            assertFalse(AttackState.GUARD_END.canTransitionTo(AttackState.RANGE_ATTACK));
        }

        @Test
        @DisplayName("HURT_FLINCH -> IDLE allowed")
        void hurtToIdle() {
            assertTrue(AttackState.HURT_FLINCH.canTransitionTo(AttackState.IDLE));
        }

        @Test
        @DisplayName("HURT_FLINCH -> KNOCKDOWN allowed")
        void hurtToKnockdown() {
            assertTrue(AttackState.HURT_FLINCH.canTransitionTo(AttackState.KNOCKDOWN));
        }

        @Test
        @DisplayName("FUNNEL_DEPLOY -> FUNNEL_READY allowed")
        void funnelDeployToReady() {
            assertTrue(AttackState.FUNNEL_DEPLOY.canTransitionTo(AttackState.FUNNEL_READY));
        }

        @Test
        @DisplayName("FUNNEL_DEPLOY -> FUNNEL_RECALL blocked (must go through READY)")
        void funnelDeployToRecallBlocked() {
            assertFalse(AttackState.FUNNEL_DEPLOY.canTransitionTo(AttackState.FUNNEL_RECALL));
        }

        @Test
        @DisplayName("FUNNEL_RECALL -> IDLE allowed")
        void funnelRecallToIdle() {
            assertTrue(AttackState.FUNNEL_RECALL.canTransitionTo(AttackState.IDLE));
        }
    }

    // =========================================================================
    // State properties
    // =========================================================================

    @Nested
    @DisplayName("State properties")
    class PropertyTests {

        @Test
        @DisplayName("IDLE is interruptible")
        void idleInterruptible() {
            assertTrue(AttackState.IDLE.isInterruptible());
        }

        @Test
        @DisplayName("MELEE_ATTACK is NOT interruptible")
        void meleeAttackNotInterruptible() {
            assertFalse(AttackState.MELEE_ATTACK.isInterruptible());
        }

        @Test
        @DisplayName("KNOCKDOWN has highest priority")
        void knockdownHighestPriority() {
            for (AttackState s : AttackState.values()) {
                assertTrue(AttackState.KNOCKDOWN.priority >= s.priority,
                        "KNOCKDOWN should have >= priority than " + s);
            }
        }
    }
}
