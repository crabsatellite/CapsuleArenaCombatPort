package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static dev.capsulearena.combat.SourceAttackMoveStop.Change.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SourceAttackMoveStopTest {
    private static SourceAttackMoveStop.Change change(AttackState previous, AttackState next) {
        return SourceAttackMoveStop.onTransition(previous, next, 0, false, false);
    }

    @Test void rangeInitStopsOnlyAWeaponWithoutMovingShotOutsideSuperBoost() {
        assertEquals(REQUEST, change(AttackState.IDLE, AttackState.RANGE_ATTACK));
        assertEquals(NONE, SourceAttackMoveStop.onTransition(AttackState.IDLE, AttackState.RANGE_ATTACK, 1, false, false));
        assertEquals(NONE, SourceAttackMoveStop.onTransition(AttackState.IDLE, AttackState.RANGE_ATTACK, 0, true, false));
        assertEquals(RELEASE, change(AttackState.RANGE_ATTACK, AttackState.IDLE));
        // Exit then init: the init's STOP overwrites the exit's Wait.
        assertEquals(REQUEST, change(AttackState.RANGE_ATTACK, AttackState.RANGE_ATTACK));
    }

    @Test void meleeHoldsStopFromTrackingThroughItsStages() {
        assertEquals(REQUEST, change(AttackState.IDLE, AttackState.LOCK_ON));
        assertEquals(NONE, change(AttackState.LOCK_ON, AttackState.MELEE_TRACKING));
        assertEquals(REQUEST, change(AttackState.IDLE, AttackState.MELEE_TRACKING));
        assertEquals(REQUEST, change(AttackState.MELEE_TRACKING, AttackState.MELEE_ATTACK));
        assertEquals(NONE, change(AttackState.MELEE_ATTACK, AttackState.MELEE_ATTACK));
        assertEquals(RELEASE, change(AttackState.MELEE_ATTACK, AttackState.IDLE));
        assertEquals(RELEASE, change(AttackState.LOCK_ON, AttackState.IDLE));
    }

    @Test void guardStopsAtEachInitAndReleasesAtGuardAndGuardEnd() {
        assertEquals(REQUEST, change(AttackState.IDLE, AttackState.GUARD_START));
        assertEquals(REQUEST_ZEROING_VELOCITY, change(AttackState.GUARD_START, AttackState.GUARDING));
        assertEquals(NONE, SourceAttackMoveStop.onTransition(AttackState.GUARD_START, AttackState.GUARDING, 0, false, true));
        assertEquals(NONE, change(AttackState.GUARDING, AttackState.GUARD_REACT));
        assertEquals(NONE, change(AttackState.GUARD_REACT, AttackState.GUARDING));
        assertEquals(REQUEST_ZEROING_VELOCITY, change(AttackState.GUARDING, AttackState.GUARD_END));
        assertEquals(RELEASE, change(AttackState.GUARD_END, AttackState.IDLE));
        assertEquals(RELEASE, change(AttackState.GUARDING, AttackState.HURT_FLINCH));
    }

    @Test void specialsStopUnconditionallyAndTheRangedAndMapOnesZeroVelocity() {
        assertEquals(REQUEST, change(AttackState.IDLE, AttackState.SPECIAL_MELEE_ATTACK));
        assertEquals(REQUEST, SourceAttackMoveStop.onTransition(AttackState.IDLE, AttackState.SPECIAL_RUSH_ATTACK, 0, true, false));
        assertEquals(REQUEST, change(AttackState.SPECIAL_MELEE_ATTACK, AttackState.SPECIAL_MELEE_COMBO));
        assertEquals(REQUEST_ZEROING_VELOCITY, change(AttackState.IDLE, AttackState.SPECIAL_RANGED_ATTACK));
        assertEquals(REQUEST_ZEROING_VELOCITY, change(AttackState.IDLE, AttackState.SPECIAL_MAP_WEAPON_ATTACK));
        assertEquals(RELEASE, change(AttackState.SPECIAL_MELEE_COMBO, AttackState.SPECIAL_RECOVERY));
        assertEquals(RELEASE, change(AttackState.SPECIAL_RANGED_ATTACK, AttackState.IDLE));
    }

    @Test void scopeAndScopedShotStopUnlessSuperBoost() {
        assertEquals(REQUEST, change(AttackState.IDLE, AttackState.SNIPING));
        assertEquals(REQUEST, change(AttackState.SNIPING, AttackState.SNIPER_ATTACK));
        assertEquals(REQUEST, change(AttackState.SNIPER_ATTACK, AttackState.SNIPING));
        assertEquals(RELEASE, change(AttackState.SNIPING, AttackState.IDLE));
        assertEquals(NONE, SourceAttackMoveStop.onTransition(AttackState.IDLE, AttackState.SNIPING, 0, true, false));
        assertEquals(NONE, change(AttackState.IDLE, AttackState.WEAPON_CHANGE));
    }

    @Test void itemsThrownThroughRangedAttackStopUnlessSuperBoost() {
        assertTrue(SourceAttackMoveStop.itemThrowStops(2, false));
        assertTrue(SourceAttackMoveStop.itemThrowStops(3, false));
        assertTrue(SourceAttackMoveStop.itemThrowStops(5, false));
        assertFalse(SourceAttackMoveStop.itemThrowStops(3, true));
        assertFalse(SourceAttackMoveStop.itemThrowStops(1, false));
        assertFalse(SourceAttackMoveStop.itemThrowStops(4, false));
    }
}
