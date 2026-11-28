package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static dev.capsulearena.combat.SourceAttackRefusal.Kind.COOLING;
import static dev.capsulearena.combat.SourceAttackRefusal.Kind.EMPTY;
import static dev.capsulearena.combat.SourceAttackRefusal.Kind.NONE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceAttackRefusalTest {
    @Test
    void rangedAdmissionRefusesEmptyBeforeCooling() {
        // 0x6903B0: ammo above 0 and cooldown below 1 admit; empty is checked first.
        for (int rangeType = 2; rangeType <= 7; rangeType++) {
            assertEquals(NONE, SourceAttackRefusal.decide(0, rangeType, true, 3, false, false));
            assertEquals(COOLING, SourceAttackRefusal.decide(0, rangeType, true, 3, true, false));
            assertEquals(EMPTY, SourceAttackRefusal.decide(0, rangeType, true, 0, true, false));
            assertEquals(EMPTY, SourceAttackRefusal.decide(0, rangeType, true, 0, false, false));
        }
    }

    @Test
    void typeOneRefusesOnlyAnEmptyMagazineOutsideTheItemSlot() {
        // 0x6904F0 has no cooldown check and exempts slot 4.
        assertEquals(NONE, SourceAttackRefusal.decide(0, 1, true, 2, true, false));
        assertEquals(EMPTY, SourceAttackRefusal.decide(0, 1, true, 0, false, false));
        assertEquals(NONE, SourceAttackRefusal.decide(0, 1, false, 0, false, false));
        assertEquals(NONE, SourceAttackRefusal.decide(0, 1, true, 0, true, true));
    }

    @Test
    void specialWeaponsAndUnknownTypesHaveNoOrdinaryRefusal() {
        assertEquals(NONE, SourceAttackRefusal.decide(2, 2, true, 0, true, false));
        assertEquals(NONE, SourceAttackRefusal.decide(0, 0, true, 0, true, false));
        assertEquals(NONE, SourceAttackRefusal.decide(0, 8, true, 0, true, false));
    }

    @Test
    void hitTypeTwoTakesAFreshSample() {
        assertTrue(SourceAttackRefusal.freshSample(2));
        assertFalse(SourceAttackRefusal.freshSample(1));
        assertFalse(SourceAttackRefusal.freshSample(3));
        assertEquals(1.0f, SourceAttackRefusal.EMPTY_GAIN);
        assertEquals(0.3f, SourceAttackRefusal.COOLING_GAIN);
    }

    @Test
    void onlyIdlesPressOrHitTypeTwoHeldKeyIssuesALocalCommand() {
        // 0x6BA6D0 (Idle's update): +0xDCD press, or +0xDCE held with weapon +0x6B == 2.
        for (int hitType = 0; hitType <= 3; hitType++) {
            assertTrue(SourceAttackRefusal.localCommand(AttackState.IDLE, true, hitType));
            assertEquals(hitType == 2, SourceAttackRefusal.localCommand(AttackState.IDLE, false, hitType));
        }
        for (var state : new AttackState[]{AttackState.RANGE_ATTACK, AttackState.MELEE_ATTACK,
                AttackState.GUARDING, AttackState.SNIPING, AttackState.SPECIAL_RANGED_ATTACK}) {
            assertFalse(SourceAttackRefusal.localCommand(state, true, 2));
            assertFalse(SourceAttackRefusal.localCommand(state, false, 2));
        }
    }

    @Test
    void rangedPlaysCoolingAtEveryPressOnly() {
        // 0x6B6F00: +0xDCD in the Ranged state plays +0xBB0; a held key alone does not.
        assertTrue(SourceAttackRefusal.rangedPressPlaysCooling(AttackState.RANGE_ATTACK, true));
        assertFalse(SourceAttackRefusal.rangedPressPlaysCooling(AttackState.RANGE_ATTACK, false));
        assertFalse(SourceAttackRefusal.rangedPressPlaysCooling(AttackState.IDLE, true));
        assertFalse(SourceAttackRefusal.rangedPressPlaysCooling(AttackState.SNIPER_ATTACK, true));
    }
}
