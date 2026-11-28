package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AttackTimingProfileTest {

    @Test
    void fixedTransitionTimersComeFromProfileTable() {
        assertEquals(3, AttackTimingProfile.fixedTimer(AttackState.LOCK_ON));
        assertEquals(5, AttackTimingProfile.fixedTimer(AttackState.MELEE_TRACKING));
        assertEquals(0, AttackTimingProfile.fixedTimer(AttackState.MELEE_RECOVERY));
        assertEquals(0, AttackTimingProfile.fixedTimer(AttackState.RANGE_RECOVERY));
        assertEquals(0, AttackTimingProfile.fixedTimer(AttackState.SPECIAL_RECOVERY));
        assertEquals(4, AttackTimingProfile.fixedTimer(AttackState.GUARD_START));
        assertEquals(4, AttackTimingProfile.fixedTimer(AttackState.GUARD_END));
        assertEquals(6, AttackTimingProfile.fixedTimer(AttackState.GUARD_REACT));
        assertEquals(0, AttackTimingProfile.fixedTimer(AttackState.FUNNEL_DEPLOY));
        assertEquals(0, AttackTimingProfile.fixedTimer(AttackState.WEAPON_CHANGE));
        assertEquals(0, AttackTimingProfile.fixedTimer(AttackState.HURT_FLINCH));
        assertEquals(0, AttackTimingProfile.fixedTimer(AttackState.KNOCKDOWN));
        assertEquals(30, AttackTimingProfile.fixedTimer(AttackState.STUNNED));
        assertEquals(0, AttackTimingProfile.fixedTimer(AttackState.SPECIAL_HURT));
        assertEquals(0, AttackTimingProfile.fixedTimer(AttackState.IDLE));
        assertEquals(0, AttackTimingProfile.fixedTimer(AttackState.GUARDING));
    }

    @Test
    void weaponBackedAttackTimersUseCooldownWhenSourceAniDurationIsAbsent() {
        WeaponSlot melee = slot(WeaponType.MELEE, 11);
        WeaponSlot range = slot(WeaponType.RANGE, 17);
        WeaponSlot heavy = slot(WeaponType.RUSH, 23);
        WeaponSlot[] slots = {melee, range, heavy};

        assertEquals(11, AttackTimingProfile.timerFor(AttackState.MELEE_ATTACK, slots));
        assertEquals(11, AttackTimingProfile.timerFor(AttackState.SPECIAL_MELEE_ATTACK, slots));
        assertEquals(17, AttackTimingProfile.timerFor(AttackState.RANGE_ATTACK, slots));
        assertEquals(17, AttackTimingProfile.timerFor(AttackState.SNIPER_ATTACK, slots));
        assertEquals(23, AttackTimingProfile.timerFor(AttackState.SPECIAL_ATTACK, slots));
        assertEquals(23, AttackTimingProfile.timerFor(AttackState.SPECIAL_RUSH_ATTACK, slots));

        assertEquals(23, AttackTimingProfile.timerFor(AttackState.RANGE_ATTACK, slots, 2));
        assertEquals(11, AttackTimingProfile.timerFor(AttackState.SPECIAL_RUSH_ATTACK, slots, 0));
    }

    @Test
    void sourceAniDurationIsDistinctFromWeaponReuseCooldown() {
        WeaponSlot range = slot(WeaponType.RANGE, 17)
                .withSourceAnimationTicks(Map.of("range_fire", 7));
        WeaponSlot[] slots = {slot(WeaponType.MELEE, 11), range};

        assertEquals(7, AttackTimingProfile.timerFor(
                AttackState.RANGE_ATTACK, slots, 1, "range_fire"));
        assertEquals(17, range.cooldownTicks);
        assertEquals(17, AttackTimingProfile.timerFor(
                AttackState.RANGE_ATTACK, slots, 1, "missing"));
    }

    private static WeaponSlot slot(WeaponType type, int cooldownTicks) {
        return new WeaponSlot(type, WeaponRank.B, 10.0f, 4.0f, 0, cooldownTicks, 1, Map.of());
    }
}
