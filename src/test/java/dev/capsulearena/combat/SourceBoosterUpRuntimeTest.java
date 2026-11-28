package dev.capsulearena.combat;

import dev.capsulearena.movement.MovementState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceBoosterUpRuntimeTest {
    @Test
    void inactiveFeatureAlwaysKeepsTheOrdinaryCostPath() {
        for (int attack = 0; attack <= 23; attack++) {
            for (int movement = 0; movement <= 19; movement++) {
                assertTrue(SourceBoosterUpRuntime.consumesAttackBoost(
                        false, attack, movement, false));
            }
        }
    }

    @Test
    void activeFeatureUsesTheLiteralStateCrossProduct() {
        assertTrue(SourceBoosterUpRuntime.consumesAttackBoost(
                true, 1, 1, false));
        assertTrue(SourceBoosterUpRuntime.consumesAttackBoost(
                true, 1, 3, false));
        assertTrue(SourceBoosterUpRuntime.consumesAttackBoost(
                true, 2, 3, false));
        assertTrue(SourceBoosterUpRuntime.consumesAttackBoost(
                true, 6, 2, false));
        assertTrue(SourceBoosterUpRuntime.consumesAttackBoost(
                true, 7, 2, false));
        assertTrue(SourceBoosterUpRuntime.consumesAttackBoost(
                true, 8, 2, false));
        assertTrue(SourceBoosterUpRuntime.consumesAttackBoost(
                true, 9, 5, false));
        assertFalse(SourceBoosterUpRuntime.consumesAttackBoost(
                true, 2, 1, false));
        assertFalse(SourceBoosterUpRuntime.consumesAttackBoost(
                true, 1, 2, false));
        assertFalse(SourceBoosterUpRuntime.consumesAttackBoost(
                true, 9, 4, false));
        assertTrue(SourceBoosterUpRuntime.consumesAttackBoost(
                true, 2, 1, true));
    }

    @Test
    void enumAdaptersKeepTheSourceIdsUsedByThePredicate() {
        assertTrue(SourceBoosterUpRuntime.sourceAttackStateId(
                AttackState.RANGE_ATTACK) == 2);
        assertTrue(SourceBoosterUpRuntime.sourceAttackStateId(
                AttackState.SNIPER_ATTACK) == 6);
        assertTrue(SourceBoosterUpRuntime.sourceAttackStateId(
                AttackState.SPECIAL_MELEE_ATTACK) == 7);
        assertTrue(SourceBoosterUpRuntime.sourceMovementStateId(
                MovementState.WAIT) == 1);
        assertTrue(SourceBoosterUpRuntime.sourceMovementStateId(
                MovementState.BOOST_START) == 3);
        assertTrue(SourceBoosterUpRuntime.sourceMovementStateId(
                MovementState.BOOST_END) == 5);
    }
}
