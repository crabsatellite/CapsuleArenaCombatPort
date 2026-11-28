package dev.capsulearena.combat;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Single timing table for {@link AttackFSM} state timers.
 *
 * <p>Weapon-backed attack states read their duration from the owning
 * {@link WeaponSlot#cooldownTicks}. Short transition/reaction states use this
 * table so AttackFSM does not carry scattered timer constants.
 */
public final class AttackTimingProfile {
    private static final EnumMap<AttackState, Integer> FIXED_TIMERS = new EnumMap<>(AttackState.class);

    static {
        FIXED_TIMERS.put(AttackState.LOCK_ON, 3);
        // Fifteen source updates are the minimum input-conditioned tracking
        // window, not an unconditional release. Runtime contact/RangeSize owns
        // the actual transition; this value remains diagnostic/fallback timing.
        FIXED_TIMERS.put(AttackState.MELEE_TRACKING, 5);
        FIXED_TIMERS.put(AttackState.MELEE_RECOVERY, 0);
        FIXED_TIMERS.put(AttackState.RANGE_RECOVERY, 0);
        FIXED_TIMERS.put(AttackState.SPECIAL_RECOVERY, 0);
        FIXED_TIMERS.put(AttackState.GUARD_START, 4);
        FIXED_TIMERS.put(AttackState.GUARD_END, 4);
        FIXED_TIMERS.put(AttackState.GUARD_REACT, 6);
        FIXED_TIMERS.put(AttackState.FUNNEL_RECALL, 10);
        // Selection actions receive literal carrier duration/rate from
        // SourceWeaponSelection; they have no universal fixed timer.
        // Movement owns the exact ANI/pause/get-up lifecycle. Packet 0x7A is
        // not a second animation clock; zero only asks the owner whether done.
        FIXED_TIMERS.put(AttackState.HURT_FLINCH, 0);
        FIXED_TIMERS.put(AttackState.KNOCKDOWN, 0);
        FIXED_TIMERS.put(AttackState.STUNNED, 30);
        // State 4 is owned by the attacking special session; the source final
        // ranged reply sends state 2. Message 0x19 is only a scene selector,
        // not evidence for an independent fixed-duration reaction timer.
        FIXED_TIMERS.put(AttackState.SPECIAL_HURT, 0);
    }

    private AttackTimingProfile() {}

    public static int timerFor(AttackState state, WeaponSlot[] weaponSlots, int activeSlot) {
        return timerFor(state, weaponSlots, activeSlot, null);
    }

    public static int timerFor(AttackState state, WeaponSlot[] weaponSlots,
                               int activeSlot, String animationToken) {
        if (state == null) {
            return 0;
        }
        return switch (state) {
            case MELEE_ATTACK, RANGE_ATTACK, SNIPER_ATTACK, SPECIAL_ATTACK,
                 SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO,
                 SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO,
                 SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_MAP_WEAPON_COMBO,
                 SPECIAL_RUSH_ATTACK, SPECIAL_RUSH_COMBO ->
                    slotActionDuration(weaponSlots, activeSlot, animationToken);
            default -> fixedTimer(state);
        };
    }

    /** Compatibility entry point for callers that do not yet carry the active slot. */
    public static int timerFor(AttackState state, WeaponSlot[] weaponSlots) {
        return timerFor(state, weaponSlots, switch (state) {
            case MELEE_ATTACK, SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO -> 0;
            case RANGE_ATTACK, SNIPER_ATTACK, SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO -> 1;
            case SPECIAL_ATTACK, SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_MAP_WEAPON_COMBO,
                 SPECIAL_RUSH_ATTACK, SPECIAL_RUSH_COMBO -> 2;
            default -> 0;
        });
    }

    public static int fixedTimer(AttackState state) {
        return FIXED_TIMERS.getOrDefault(state, 0);
    }

    public static Map<AttackState, Integer> fixedTimers() {
        return Collections.unmodifiableMap(FIXED_TIMERS);
    }

    private static int slotActionDuration(WeaponSlot[] weaponSlots, int slotIndex,
                                          String animationToken) {
        if (weaponSlots == null || slotIndex < 0 || slotIndex >= weaponSlots.length) {
            return 0;
        }
        WeaponSlot slot = weaponSlots[slotIndex];
        if (slot == null) return 0;
        int sourceAnimationTicks = slot.getSourceAnimationTicks(animationToken);
        return sourceAnimationTicks > 0 ? sourceAnimationTicks : slot.cooldownTicks;
    }
}
