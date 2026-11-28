package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceSlotUpdateTest {
    @Test
    void onlyTheUpdatesThatCall6B6570UpdateTheSlots() {
        // Callers of 0x6B6570: Idle, Ranged, MeleeTracking, Melee, Sniping, weapon change.
        for (var state : new AttackState[]{AttackState.IDLE, AttackState.RANGE_ATTACK,
                AttackState.MELEE_TRACKING, AttackState.MELEE_ATTACK, AttackState.SNIPING, AttackState.WEAPON_CHANGE})
            assertTrue(SourceSlotUpdate.runs(state), state.name());
        // Guard, SniperAttack, specials, rushes, FunnelShootingOut and FunnelReady never call it.
        for (var state : new AttackState[]{AttackState.GUARD_START, AttackState.GUARDING, AttackState.GUARD_END,
                AttackState.SNIPER_ATTACK, AttackState.SPECIAL_MELEE_ATTACK, AttackState.SPECIAL_RANGED_COMBO,
                AttackState.SPECIAL_MAP_WEAPON_ATTACK, AttackState.SPECIAL_RUSH_COMBO,
                AttackState.FUNNEL_DEPLOY, AttackState.FUNNEL_READY})
            assertFalse(SourceSlotUpdate.runs(state), state.name());
    }
}
