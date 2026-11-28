package dev.capsulearena.combat;

/**
 * Move STOP held by attack states. Attack inits call 0x6D6FB0(p), which clears Move's
 * input, zeroes its velocity when p is set and, unless Move is dying, queues STOP; their
 * exits call 0x6D7010, which queues Wait while Move is STOP. A transition runs the old
 * state's exit before the new state's init (0xBE38A0) and a later request overwrites the
 * pending one (0xBE3920), so an init's STOP wins over the exit's Wait.
 *
 * <p>Inits: RangeInit 0x694640 S(0) for a weapon without MovingShot (+0x8F) unless Move is
 * in SuperBoost; MeleeTrackingInit 0x697360 S(0); the melee state's init 0x6A88D0 S(0)
 * unless SuperBoost; SnipingInit 0x698B90 and SniperAttackInit 0x698D40 S(0) unless
 * SuperBoost; GuardStartInit 0x698E50 S(0) unless SuperBoost; GuardInit 0x699030 S(1)
 * unless Move is in Hurt, Knockdown or KnockUp; GuardEndInit 0x699230 S(1). Exits with
 * 0x6D7010: Ranged 0x68E680, MeleeTracking and melee 0x68E7D0, Sniping 0x68CEE0,
 * SniperAttack 0x68CF30, Guard 0x692C80 and GuardEnd 0x68CF60; GuardStart has none.
 * The port's GUARD_REACT is part of the native Guard state.</p>
 *
 * <p>Specials, unconditionally: the special melee attack and combo inits (0x6C0A50,
 * 0x6C0620) and the rush attack and combo inits (0x6C5DE0, 0x6C5FA0) S(0); the special
 * ranged attack and combo inits (0x6C0FB0, 0x6C1160) and the map weapon attack and combo
 * inits (0x6C1C90, 0x6C2160) S(1). Each special's exit (0x6BC460, 0x6BC6D0, 0x6BCF90,
 * 0x6BCFF0, 0x6BDB90, 0x6BDC00, 0x6BDE50, 0x6BDEA0) calls 0x6D7010.</p>
 *
 * <p>An item whose use weapon routes to RangedAttack enters RangeInit's item branch
 * (+0x240 == 4), which requests S(0) unless SuperBoost whatever the weapon's MovingShot.
 * FunnelShootingOut's STOP (0x6B1A70 S(0) unless SuperBoost, exit 0x6B1CB0) is the weapon
 * selection's ({@link SourceWeaponSelection#takesMovementControl}).</p>
 */
public final class SourceAttackMoveStop {
    private SourceAttackMoveStop() {}

    public enum Change { NONE, REQUEST, REQUEST_ZEROING_VELOCITY, RELEASE }

    /**
     * @param movingShot   the entered ranged weapon's +0x8F
     * @param superBoost   Move is in SuperBoost when the init runs
     * @param moveReacting Move is (pending or) in Hurt, Knockdown or KnockUp
     */
    public static Change onTransition(AttackState previous, AttackState next, int movingShot,
                                      boolean superBoost, boolean moveReacting) {
        Change init = init(previous, next, movingShot, superBoost, moveReacting);
        if (init != Change.NONE) return init;
        return exitReleases(previous, next) ? Change.RELEASE : Change.NONE;
    }

    private static Change init(AttackState previous, AttackState next, int movingShot,
                               boolean superBoost, boolean moveReacting) {
        return switch (next) {
            case RANGE_ATTACK -> movingShot == 0 && !superBoost ? Change.REQUEST : Change.NONE;
            case LOCK_ON -> Change.REQUEST;
            // A direct loop entry is MeleeTrackingInit; the start phase's switch is not an init.
            case MELEE_TRACKING -> previous == AttackState.LOCK_ON ? Change.NONE : Change.REQUEST;
            // An in-place combo stage stays in the melee state.
            case MELEE_ATTACK -> previous == AttackState.MELEE_ATTACK || superBoost ? Change.NONE : Change.REQUEST;
            case SNIPING, SNIPER_ATTACK, GUARD_START -> superBoost ? Change.NONE : Change.REQUEST;
            case GUARDING -> previous == AttackState.GUARD_START && !moveReacting
                    ? Change.REQUEST_ZEROING_VELOCITY : Change.NONE;
            case GUARD_END -> Change.REQUEST_ZEROING_VELOCITY;
            case SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO, SPECIAL_RUSH_ATTACK, SPECIAL_RUSH_COMBO -> Change.REQUEST;
            case SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO, SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_MAP_WEAPON_COMBO ->
                    Change.REQUEST_ZEROING_VELOCITY;
            default -> Change.NONE;
        };
    }

    private static boolean exitReleases(AttackState previous, AttackState next) {
        return switch (previous) {
            case RANGE_ATTACK, SNIPING, SNIPER_ATTACK, GUARD_END,
                 SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO, SPECIAL_RUSH_ATTACK, SPECIAL_RUSH_COMBO,
                 SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO, SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_MAP_WEAPON_COMBO -> true;
            case LOCK_ON -> next != AttackState.MELEE_TRACKING;
            case MELEE_TRACKING -> true;
            case MELEE_ATTACK -> next != AttackState.MELEE_ATTACK;
            case GUARDING, GUARD_REACT -> next != AttackState.GUARDING && next != AttackState.GUARD_REACT;
            default -> false;
        };
    }

    /**
     * Whether an admitted item's action holds Move in STOP: the attack branch sends a use
     * weapon of range type 2 or 5 to 0x6925E0 and type 3 to 0x692730, which queue RangedAttack
     * (+0x34); RangeInit's item branch then requests STOP unless Move is in SuperBoost.
     */
    public static boolean itemThrowStops(int useWeaponRangeType, boolean superBoost) {
        boolean ranged = useWeaponRangeType == 2 || useWeaponRangeType == 3 || useWeaponRangeType == 5;
        return ranged && !superBoost;
    }

    /** Attack states whose native counterpart holds Move in STOP once its init requested it. */
    public static boolean holds(AttackState state) {
        return switch (state) {
            case RANGE_ATTACK, LOCK_ON, MELEE_TRACKING, MELEE_ATTACK, SNIPING, SNIPER_ATTACK,
                 GUARD_START, GUARDING, GUARD_REACT, GUARD_END,
                 SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO, SPECIAL_RUSH_ATTACK, SPECIAL_RUSH_COMBO,
                 SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO, SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_MAP_WEAPON_COMBO -> true;
            default -> false;
        };
    }
}
