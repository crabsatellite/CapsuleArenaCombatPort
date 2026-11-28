package dev.capsulearena.movement;

import dev.capsulearena.combat.AttackState;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

final class SourceAirAttackJumpClockTest {
    private static final EnumSet<AttackState> LATCHING = EnumSet.of(AttackState.SNIPING,
            AttackState.GUARD_START, AttackState.FUNNEL_DEPLOY);

    @Test void theScopeGuardStartAndFunnelInitsLatchInTheAir() {
        for (var state : AttackState.values())
            assertEquals(LATCHING.contains(state), SourceAirAttackJumpClock.latches(state, false, false), state.name());
    }

    @Test void terrainOrObjectContactKeepsTheLatchClear() {
        for (var state : LATCHING) {
            assertFalse(SourceAirAttackJumpClock.latches(state, true, false), state.name());
            assertFalse(SourceAirAttackJumpClock.latches(state, false, true), state.name());
            assertFalse(SourceAirAttackJumpClock.latches(state, true, true), state.name());
        }
    }
}
