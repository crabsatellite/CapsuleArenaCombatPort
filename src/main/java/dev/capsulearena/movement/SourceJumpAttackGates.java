package dev.capsulearena.movement;

import dev.capsulearena.combat.AttackState;

/**
 * How the Jump FSM's Ground update (0x6D53F0) and air-state update (0x6D6490) read the Move
 * and Attack FSMs. Attack slots (SyncState 0x690D20 and the requests that name them): Idle
 * +0x20, Ranged +0x34, MeleeTracking +0x48, MeleeAttack +0x5C, Sniping +0x70, SniperAttack
 * +0x84, special melee attack/combo +0x98/+0xAC, special ranged attack/combo +0xC0/+0xD4,
 * special map weapon attack/combo +0xE8/+0xFC, GuardStart/Guard/GuardEnd +0x110/+0x124/+0x138,
 * rush attack/combo +0x1D8/+0x1EC. The port's LOCK_ON is MeleeTracking's start phase and its
 * GUARD_REACT is part of Guard.
 */
public final class SourceJumpAttackGates {
    private SourceJumpAttackGates() {}

    /**
     * Attack's member offset for a port state, from the slot table above; null where a port
     * state has no single traced slot (recoveries, funnel and weapon-change phases, external
     * stun). HurtInit 0x6DBD90 and KnockdownInit 0x6DC0E0 queue Attack Idle (+0x20) unless
     * Attack is in GuardStart, Guard or GuardEnd, so the reaction states sit in Idle.
     */
    public static Integer attackMember(AttackState attack) {
        if (attack == null) return null;
        return switch (attack) {
            case IDLE, HURT_FLINCH, KNOCKDOWN, SPECIAL_HURT -> 0x20;
            case RANGE_ATTACK -> 0x34;
            case LOCK_ON, MELEE_TRACKING -> 0x48;
            case MELEE_ATTACK -> 0x5C;
            case SNIPING -> 0x70;
            case SNIPER_ATTACK -> 0x84;
            case SPECIAL_MELEE_ATTACK -> 0x98;
            case SPECIAL_MELEE_COMBO -> 0xAC;
            case SPECIAL_RANGED_ATTACK -> 0xC0;
            case SPECIAL_RANGED_COMBO -> 0xD4;
            case SPECIAL_MAP_WEAPON_ATTACK -> 0xE8;
            case SPECIAL_MAP_WEAPON_COMBO -> 0xFC;
            case GUARD_START -> 0x110;
            case GUARDING, GUARD_REACT -> 0x124;
            case GUARD_END -> 0x138;
            case SPECIAL_RUSH_ATTACK -> 0x1D8;
            case SPECIAL_RUSH_COMBO -> 0x1EC;
            default -> null;
        };
    }

    /** What Ground's update does on an update with the jump key held. */
    public enum GroundPress {
        /** Queue Start (+0x34): jump_01, then the air state. */
        START,
        /** Queue the air state (+0x48) directly: Move is in BoostDash (+0x5C). */
        AIR_STATE,
        /** Queue nothing. */
        NONE
    }

    /**
     * 6D6490's reduced branch while Attack is in Sniping, SniperAttack, GuardStart or Guard
     * (+0x70, +0x84, +0x110, +0x124): a held key still runs the ordinary curve (without the
     * 0x400 variant or the unit's jump scale +0xD0C), a released key falls, and no second jump
     * starts.
     */
    public static boolean reducedAirBranch(AttackState attack) {
        return switch (attack) {
            case SNIPING, SNIPER_ATTACK, GUARD_START, GUARDING, GUARD_REACT -> true;
            default -> false;
        };
    }

    /**
     * 0x6D53F0 with the key held: nothing while Attack is in the reduced branch's states; the
     * air state while Move is in BoostDash; nothing while Move is in BoostStart, BoostEnd, the
     * thrusts, Transform, Hurt, Knockdown or KnockUp (3, 5..8, 10..13), or Attack is in Ranged,
     * MeleeTracking or MeleeAttack, or in a state 0x68D2D0 reports (special melee and ranged
     * attacks and combos, rush attack and combo); otherwise Start.
     */
    public static GroundPress groundPress(int moveStateId, AttackState attack) {
        if (reducedAirBranch(attack)) return GroundPress.NONE;
        if (moveStateId == MovementState.BOOST_DASH.getStateId()) return GroundPress.AIR_STATE;
        if (groundBlockingMove(moveStateId) || groundBlockingAttack(attack)) return GroundPress.NONE;
        return GroundPress.START;
    }

    private static boolean groundBlockingMove(int id) {
        return id == 0x03 || id >= 0x05 && id <= 0x08 || id >= 0x0A && id <= 0x0D;
    }

    private static boolean groundBlockingAttack(AttackState attack) {
        return switch (attack) {
            case RANGE_ATTACK, LOCK_ON, MELEE_TRACKING, MELEE_ATTACK,
                 SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO, SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO,
                 SPECIAL_RUSH_ATTACK, SPECIAL_RUSH_COMBO -> true;
            default -> false;
        };
    }
}
