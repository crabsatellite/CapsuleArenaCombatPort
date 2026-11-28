package dev.capsulearena.combat;

/**
 * Jump state 5 held by attack states. 0x6D4680(a, b): b zeroes the vertical speed (Jump
 * +0xAC), +0xB4 = a, +0xB5 = a while Jump is in its air state (+0x48), then queues state 5
 * (+0x70). While +0xB4 is set the vertical step 0x6D4CC0 moves the speed 0.06 toward zero
 * instead of applying gravity, so the unit hovers; state 5's update 0x6D5670 ignores the jump
 * key. 0x6D46E0, from state 5, queues the air state when +0xB5 is set, else Ground, and clears
 * +0xB4.
 *
 * <p>Callers, with the arguments pushed at each call site: RangeInit 0x694640 (1,0) wherever
 * it requests STOP (no MovingShot or an item, not SuperBoost); MeleeTrackingInit 0x697360
 * (0,0); the melee state's init 0x6A88D0 (MovingShot == 0, 0) unless SuperBoost; GuardEndInit
 * 0x699230 (0,0); the special melee, ranged and map weapon attack and combo inits (1,1); the
 * rush attack init 0x6C5DE0 (1,0) and the rush combo init 0x6C5FA0 (MovingShot == 0, 0).
 * FunnelShootingOut's (0,0) is the weapon selection's. 0x6D46E0 runs in the exits of Ranged
 * 0x68E680, MeleeTracking and the melee state 0x68E7D0, GuardEnd 0x68CF60, FunnelShootingOut
 * and every special and rush. SniperAttack's exit 0x68CF30 calls only 0x6D7010 and the camera
 * reset: neither scope state holds Jump.</p>
 */
public final class SourceAttackJumpHold {
    private SourceAttackJumpHold() {}

    /** The hold an init requests: {@code damping} is 0x6D4680's a (+0xB4), {@code zeroing} its b. */
    public record Request(boolean damping, boolean zeroing) {}

    public enum Kind { NONE, REQUEST, RELEASE }

    public record Change(Kind kind, Request request) {
        static final Change NONE = new Change(Kind.NONE, null);
        static final Change RELEASE = new Change(Kind.RELEASE, null);
        static Change request(boolean damping, boolean zeroing) {
            return new Change(Kind.REQUEST, new Request(damping, zeroing));
        }
    }

    /**
     * @param movingShot the entered weapon's +0x8F
     * @param superBoost Move is in SuperBoost when the init runs
     */
    public static Change onTransition(AttackState previous, AttackState next, int movingShot, boolean superBoost) {
        Change init = init(previous, next, movingShot, superBoost);
        if (init.kind() != Kind.NONE) return init;
        return exitReleases(previous, next) ? Change.RELEASE : Change.NONE;
    }

    private static Change init(AttackState previous, AttackState next, int movingShot, boolean superBoost) {
        return switch (next) {
            case RANGE_ATTACK -> movingShot == 0 && !superBoost ? Change.request(true, false) : Change.NONE;
            case LOCK_ON -> Change.request(false, false);
            // A direct loop entry is MeleeTrackingInit; the start phase's switch is not an init.
            case MELEE_TRACKING -> previous == AttackState.LOCK_ON ? Change.NONE : Change.request(false, false);
            // An in-place combo stage stays in the melee state.
            case MELEE_ATTACK -> previous == AttackState.MELEE_ATTACK || superBoost
                    ? Change.NONE : Change.request(movingShot == 0, false);
            case GUARD_END -> Change.request(false, false);
            case SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO, SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO,
                 SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_MAP_WEAPON_COMBO -> Change.request(true, true);
            case SPECIAL_RUSH_ATTACK -> Change.request(true, false);
            case SPECIAL_RUSH_COMBO -> Change.request(movingShot == 0, false);
            default -> Change.NONE;
        };
    }

    private static boolean exitReleases(AttackState previous, AttackState next) {
        return switch (previous) {
            case RANGE_ATTACK, MELEE_TRACKING, SNIPER_ATTACK, GUARD_END,
                 SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO, SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO,
                 SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_MAP_WEAPON_COMBO, SPECIAL_RUSH_ATTACK, SPECIAL_RUSH_COMBO -> true;
            case LOCK_ON -> next != AttackState.MELEE_TRACKING;
            case MELEE_ATTACK -> next != AttackState.MELEE_ATTACK;
            default -> false;
        };
    }

    /** Attack states that keep a hold their init requested until their exit releases it. */
    public static boolean holds(AttackState state) {
        return switch (state) {
            case RANGE_ATTACK, LOCK_ON, MELEE_TRACKING, MELEE_ATTACK, GUARD_END,
                 SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO, SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO,
                 SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_MAP_WEAPON_COMBO, SPECIAL_RUSH_ATTACK, SPECIAL_RUSH_COMBO -> true;
            default -> false;
        };
    }

    /** An item thrown through RangedAttack takes RangeInit's (1,0) with its STOP. */
    public static Request itemThrow() {
        return new Request(true, false);
    }

    /** 0x6D4680's +0xB5: the hold remembers the air state when the Jump FSM is (pending or) in it. */
    public static boolean returnsToAir(Request request, boolean jumpInAirState) {
        return request.damping() && jumpInAirState;
    }

    /**
     * The air state's init 0x6D68A0 with +0xB5 set: off terrain 0x1500 it writes 1 to both
     * +0xB6 (key released) and +0xB7 (second jump used), so held Space no longer drives the
     * jump and no second jump starts until Jump leaves the air state. On terrain 0x1500 it
     * clears both instead.
     */
    public static boolean locksJumpKeyOnAirReturn(int terrainFlags) {
        return (terrainFlags & 0x1500) == 0;
    }

}
