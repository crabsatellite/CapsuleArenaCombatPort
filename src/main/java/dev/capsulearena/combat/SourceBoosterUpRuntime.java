package dev.capsulearena.combat;

import dev.capsulearena.movement.MovementState;

/**
 * Legacy attack-labelled approximation, NOT a gameplay gauge gate.
 * Its controller roles were misidentified: at {@code original client 0x00671D40},
 * unit+9C8 is Move and unit+9D4 is Jump, not Attack and Move. The third flag
 * means Jump continuous. This API is disconnected from the live entity and
 * retained only for compatibility until the source Move/Jump consumer lands.
 *
 * <p>The item does not simply make every attack free. When Feature 6 is
 * active, the source function still charges the ordinary boost formula for a
 * small, explicit cross-product of attack and movement FSM states, and always
 * charges calls carrying the special-attack flag.</p>
 */
@Deprecated(forRemoval = true)
public final class SourceBoosterUpRuntime {
    private SourceBoosterUpRuntime() {}

    /** Exact source AttackFSM ID represented by the Minecraft state. */
    public static int sourceAttackStateId(AttackState state) {
        if (state == null) return 0;
        return switch (state) {
            case IDLE -> 0;
            case LOCK_ON -> 1;
            case RANGE_ATTACK -> 2;
            case MELEE_TRACKING -> 3;
            case MELEE_ATTACK, MELEE_RECOVERY -> 4;
            case SNIPING -> 5;
            case SNIPER_ATTACK -> 6;
            case SPECIAL_MELEE_ATTACK -> 7;
            case SPECIAL_MELEE_COMBO -> 8;
            case SPECIAL_RANGED_ATTACK -> 9;
            case SPECIAL_RANGED_COMBO -> 10;
            case SPECIAL_MAP_WEAPON_ATTACK -> 11;
            case SPECIAL_MAP_WEAPON_COMBO -> 12;
            case SPECIAL_RUSH_ATTACK -> 13;
            case SPECIAL_RUSH_COMBO -> 14;
            case GUARD_START -> 15;
            case GUARDING -> 16;
            case GUARD_END -> 17;
            case FUNNEL_DEPLOY -> 20;
            case FUNNEL_READY -> 21;
            case FUNNEL_RECALL -> 22;
            case WEAPON_CHANGE -> 23;
            // These runtime reactions do not participate in an accepted
            // attack request and therefore have no boost-cost call carrier.
            case GUARD_REACT, HURT_FLINCH, KNOCKDOWN, STUNNED, SPECIAL_HURT -> 0;
            case SPECIAL_ATTACK, SPECIAL_RECOVERY -> 0;
            case RANGE_RECOVERY -> 2;
        };
    }

    /** Exact CUnitMoveFSM enum ID; the shared enum already preserves it. */
    public static int sourceMovementStateId(MovementState state) {
        return state != null ? state.getStateId() : 0;
    }

    /**
     * Whether the original function reaches its cost calculation.
     *
     * @param boosterUpActive result of {@code CUnit::HasFeature(6)}
     * @param attackStateId current source AttackFSM state ID
     * @param movementStateId current source CUnitMoveFSM state ID
     * @param specialAttackFlag literal third argument to ConsumeBoostGauge
     */
    public static boolean consumesAttackBoost(
            boolean boosterUpActive,
            int attackStateId,
            int movementStateId,
            boolean specialAttackFlag) {
        if (!boosterUpActive || specialAttackFlag) return true;
        if (attackStateId == 7 || attackStateId == 6 || attackStateId == 8) {
            return true;
        }
        if (movementStateId == 3
                && (attackStateId == 2 || attackStateId == 1)) {
            return true;
        }
        if (attackStateId == 9 && movementStateId == 5) {
            return true;
        }
        return attackStateId == 1
                && (movementStateId == 3 || movementStateId == 1);
    }

    public static boolean consumesAttackBoost(
            boolean boosterUpActive,
            AttackState attackState,
            MovementState movementState) {
        boolean specialAttackFlag = attackState != null
                && (attackState.getCategory() == AttackState.Category.SPECIAL
                || attackState.getCategory() == AttackState.Category.FUNNEL);
        return consumesAttackBoost(
                boosterUpActive,
                sourceAttackStateId(attackState),
                sourceMovementStateId(movementState),
                specialAttackFlag);
    }
}
