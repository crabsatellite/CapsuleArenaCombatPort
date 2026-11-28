package dev.capsulearena.movement;

import dev.capsulearena.combat.AttackState;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static dev.capsulearena.movement.SourceJumpAttackGates.GroundPress.AIR_STATE;
import static dev.capsulearena.movement.SourceJumpAttackGates.GroundPress.NONE;
import static dev.capsulearena.movement.SourceJumpAttackGates.GroundPress.START;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class SourceJumpAttackGatesTest {
    private static final EnumSet<AttackState> REDUCED = EnumSet.of(AttackState.SNIPING, AttackState.SNIPER_ATTACK,
            AttackState.GUARD_START, AttackState.GUARDING, AttackState.GUARD_REACT);
    private static final EnumSet<AttackState> GROUND_REFUSING = EnumSet.of(AttackState.RANGE_ATTACK,
            AttackState.LOCK_ON, AttackState.MELEE_TRACKING, AttackState.MELEE_ATTACK,
            AttackState.SPECIAL_MELEE_ATTACK, AttackState.SPECIAL_MELEE_COMBO,
            AttackState.SPECIAL_RANGED_ATTACK, AttackState.SPECIAL_RANGED_COMBO,
            AttackState.SPECIAL_RUSH_ATTACK, AttackState.SPECIAL_RUSH_COMBO);

    @Test void theReducedAirBranchIsTheScopeAndTheGuardBeforeItsEnd() {
        for (var state : AttackState.values())
            assertEquals(REDUCED.contains(state), SourceJumpAttackGates.reducedAirBranch(state), state.name());
    }

    @Test void groundStartsFromWaitAndRunOnlyWhenAttackAllowsIt() {
        for (int move : new int[] {MovementState.WAIT.getStateId(), MovementState.RUN.getStateId(),
                MovementState.SUPER_BOOST.getStateId()})
            for (var state : AttackState.values()) {
                var expected = REDUCED.contains(state) || GROUND_REFUSING.contains(state) ? NONE : START;
                assertEquals(expected, SourceJumpAttackGates.groundPress(move, state), move + " " + state);
            }
    }

    @Test void boostDashEntersTheAirStateUnlessTheScopeOrGuardRefuses() {
        int dash = MovementState.BOOST_DASH.getStateId();
        assertEquals(AIR_STATE, SourceJumpAttackGates.groundPress(dash, AttackState.IDLE));
        // Ground checks the reduced branch's Attack states before Move.
        assertEquals(NONE, SourceJumpAttackGates.groundPress(dash, AttackState.GUARDING));
        // The BoostDash test comes before the ranged and melee refusals.
        assertEquals(AIR_STATE, SourceJumpAttackGates.groundPress(dash, AttackState.RANGE_ATTACK));
    }

    @Test void boostsThrustsTransformAndReactionsRefuseTheStart() {
        for (var move : new MovementState[] {MovementState.BOOST_START, MovementState.BOOST_END,
                MovementState.THRUST_START, MovementState.THRUST_DASH, MovementState.THRUST_END,
                MovementState.TRANSFORM, MovementState.HURT, MovementState.KNOCKDOWN, MovementState.KNOCK_UP})
            assertEquals(NONE, SourceJumpAttackGates.groundPress(move.getStateId(), AttackState.IDLE), move.name());
    }
}
