package dev.capsulearena.combat;

import dev.capsulearena.movement.MovementFSM;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceJumpActionRuntime;

/** The movement checks at the head of the attack input (0x6B8DE0). */
public final class SourceAttackInputGate {
    private SourceAttackInputGate() {}

    /** 0x6B8E85 and 0x6B8E9B reject Move +FC/+110, including the
     * legacy host entry that runs the same get-up body as +110. */
    public static boolean knockdownBlocksAttack(MovementState state) {
        return state == MovementState.KNOCKDOWN || state == MovementState.KNOCK_UP
                || state == MovementState.KNOCKDOWN_RECOVERY;
    }

    /**
     * 0x6B8E21..0x6B90AD, for the local unit (vcall +4 with 9 or 10): the
     * attack input returns before AttackBranch, and so before the arm. Move is
     * {@code CUnit+0x9C8}, whose state k sits at {@code +0x20 + 0x14*(k-1)}
     * (0x6D6E40), and Jump is {@code CUnit+0x9D4}: its Start ({@code +0x34}) and
     * landing ({@code +0x5C}) states refuse the listed range types.
     */
    public static boolean returnsBeforeAttackBranch(MovementFSM move, int jumpState,
                                                    int attackStyleRaw, int rangeTypeRaw) {
        if (move == null) return false;
        if (move.isEffectiveState(MovementState.APPEAR) || move.isEffectiveState(MovementState.BURROW)
                || move.isEffectiveState(MovementState.HIDE)) return true;
        if (move.isEffectiveState(MovementState.HURT) && attackStyleRaw != 2) return true;
        var pending = move.getPendingSourceState();
        if (knockdownBlocksAttack(pending == null ? move.getCurrentState() : pending)
                || move.isEffectiveState(MovementState.TRANSFORM)) return true;
        // +0x6A 2/3, and (0x6B5EA0) a remote type 4/6/7 or +0x6A 5, add the same list.
        boolean listed = rangeTypeRaw == 2 || rangeTypeRaw == 3 || rangeTypeRaw == 4
                || rangeTypeRaw == 5 || rangeTypeRaw == 6 || rangeTypeRaw == 7;
        return listed && (move.isEffectiveState(MovementState.THRUST_DASH)
                || move.isEffectiveState(MovementState.THRUST_START)
                || move.isEffectiveState(MovementState.THRUST_END)
                || move.isEffectiveState(MovementState.BOOST_START)
                || move.isEffectiveState(MovementState.BOOST_END)
                || jumpState == SourceJumpActionRuntime.START
                || jumpState == SourceJumpActionRuntime.LANDING);
    }
}
