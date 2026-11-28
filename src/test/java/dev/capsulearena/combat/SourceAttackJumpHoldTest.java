package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SourceAttackJumpHoldTest {
    private static SourceAttackJumpHold.Change change(AttackState previous, AttackState next, int movingShot, boolean superBoost) {
        return SourceAttackJumpHold.onTransition(previous, next, movingShot, superBoost);
    }

    private static void assertRequest(SourceAttackJumpHold.Change change, boolean damping, boolean zeroing) {
        assertEquals(SourceAttackJumpHold.Kind.REQUEST, change.kind());
        assertEquals(new SourceAttackJumpHold.Request(damping, zeroing), change.request());
    }

    @Test void rangeInitHoldsAndDampsExactlyWhereItStops() {
        assertRequest(change(AttackState.IDLE, AttackState.RANGE_ATTACK, 0, false), true, false);
        assertEquals(SourceAttackJumpHold.Kind.NONE, change(AttackState.IDLE, AttackState.RANGE_ATTACK, 1, false).kind());
        assertEquals(SourceAttackJumpHold.Kind.NONE, change(AttackState.IDLE, AttackState.RANGE_ATTACK, 0, true).kind());
        assertEquals(SourceAttackJumpHold.Kind.RELEASE, change(AttackState.RANGE_ATTACK, AttackState.IDLE, 0, false).kind());
    }

    @Test void theMeleeChainHoldsWithoutDampingUntilTheMeleeExit() {
        assertRequest(change(AttackState.IDLE, AttackState.LOCK_ON, 0, false), false, false);
        assertEquals(SourceAttackJumpHold.Kind.NONE, change(AttackState.LOCK_ON, AttackState.MELEE_TRACKING, 0, false).kind());
        assertRequest(change(AttackState.IDLE, AttackState.MELEE_TRACKING, 0, false), false, false);
        // 0x6A88D0 pushes (MovingShot == 0, 0) unless SuperBoost.
        assertRequest(change(AttackState.MELEE_TRACKING, AttackState.MELEE_ATTACK, 0, false), true, false);
        assertRequest(change(AttackState.MELEE_TRACKING, AttackState.MELEE_ATTACK, 1, false), false, false);
        assertEquals(SourceAttackJumpHold.Kind.NONE, change(AttackState.MELEE_ATTACK, AttackState.MELEE_ATTACK, 0, false).kind());
        assertEquals(SourceAttackJumpHold.Kind.RELEASE, change(AttackState.MELEE_ATTACK, AttackState.MELEE_RECOVERY, 0, false).kind());
        assertEquals(SourceAttackJumpHold.Kind.RELEASE, change(AttackState.LOCK_ON, AttackState.IDLE, 0, false).kind());
    }

    @Test void specialsZeroTheVerticalSpeedAndRushesDoNot() {
        for (var special : new AttackState[] {AttackState.SPECIAL_MELEE_ATTACK, AttackState.SPECIAL_MELEE_COMBO,
                AttackState.SPECIAL_RANGED_ATTACK, AttackState.SPECIAL_RANGED_COMBO,
                AttackState.SPECIAL_MAP_WEAPON_ATTACK, AttackState.SPECIAL_MAP_WEAPON_COMBO}) {
            assertRequest(change(AttackState.IDLE, special, 1, true), true, true);
            assertEquals(SourceAttackJumpHold.Kind.RELEASE, change(special, AttackState.SPECIAL_RECOVERY, 0, false).kind());
        }
        assertRequest(change(AttackState.IDLE, AttackState.SPECIAL_RUSH_ATTACK, 1, false), true, false);
        assertRequest(change(AttackState.SPECIAL_RUSH_ATTACK, AttackState.SPECIAL_RUSH_COMBO, 0, false), true, false);
        assertRequest(change(AttackState.SPECIAL_RUSH_ATTACK, AttackState.SPECIAL_RUSH_COMBO, 1, false), false, false);
    }

    @Test void guardEndAndTheScopedShotOnlyReleaseWhatTheyDidNotRequest() {
        assertRequest(change(AttackState.GUARDING, AttackState.GUARD_END, 0, false), false, false);
        assertEquals(SourceAttackJumpHold.Kind.RELEASE, change(AttackState.GUARD_END, AttackState.IDLE, 0, false).kind());
        assertEquals(SourceAttackJumpHold.Kind.NONE, change(AttackState.SNIPING, AttackState.SNIPER_ATTACK, 0, false).kind());
        assertEquals(SourceAttackJumpHold.Kind.RELEASE, change(AttackState.SNIPER_ATTACK, AttackState.IDLE, 0, false).kind());
        assertEquals(SourceAttackJumpHold.Kind.NONE, change(AttackState.IDLE, AttackState.GUARD_START, 0, false).kind());
    }

    @Test void anAirReturnLocksTheJumpKeyOffTerrain1500() {
        assertTrue(SourceAttackJumpHold.locksJumpKeyOnAirReturn(0));
        assertTrue(SourceAttackJumpHold.locksJumpKeyOnAirReturn(0x0004));
        assertTrue(SourceAttackJumpHold.locksJumpKeyOnAirReturn(0x0800));
        assertFalse(SourceAttackJumpHold.locksJumpKeyOnAirReturn(0x0100));
        assertFalse(SourceAttackJumpHold.locksJumpKeyOnAirReturn(0x0400));
        assertFalse(SourceAttackJumpHold.locksJumpKeyOnAirReturn(0x1000));
    }

    @Test void onlyADampedHoldTakenInTheAirReturnsToTheAir() {
        assertTrue(SourceAttackJumpHold.returnsToAir(new SourceAttackJumpHold.Request(true, false), true));
        assertFalse(SourceAttackJumpHold.returnsToAir(new SourceAttackJumpHold.Request(false, false), true));
        assertFalse(SourceAttackJumpHold.returnsToAir(new SourceAttackJumpHold.Request(true, true), false));
    }
}
