package dev.capsulearena.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class ArenaCombatItemFlashStateTest {
    @Test
    void feature22UsesLiteralWhiteIntegerFadeInAndFadeOut() {
        ArenaCombatItemFlashState state = new ArenaCombatItemFlashState();

        var first = state.advanceSourceUpdates(7, 1, true);
        assertEquals(10, first.alpha());
        assertEquals(0x00FFFFFF, first.colorRgb());
        assertEquals(ArenaCombatItemFlashState.Phase.FADING_IN, first.phase());

        var almostSolid = state.advanceSourceUpdates(7, 24, true);
        assertEquals(250, almostSolid.alpha());
        var solid = state.advanceSourceUpdates(7, 1, true);
        assertEquals(255, solid.alpha());
        assertEquals(ArenaCombatItemFlashState.Phase.SOLID, solid.phase());
        assertEquals(0xFFFFFFFF, solid.argb());

        var firstFadeOut = state.advanceSourceUpdates(7, 1, false);
        assertEquals(254, firstFadeOut.alpha());
        assertEquals(ArenaCombatItemFlashState.Phase.FADING_OUT,
                firstFadeOut.phase());
        var clear = state.advanceSourceUpdates(7, 254, false);
        assertEquals(0, clear.alpha());
        assertEquals(ArenaCombatItemFlashState.Phase.CLEAR, clear.phase());
    }

    @Test
    void aSecondFlashRestartsAtZeroLikeTheSourceSetter() {
        ArenaCombatItemFlashState state = new ArenaCombatItemFlashState();
        state.advanceSourceUpdates(9, 26, true);
        state.advanceSourceUpdates(9, 30, false);
        var restarted = state.advanceSourceUpdates(9, 1, true);
        assertEquals(10, restarted.alpha());
        assertEquals(ArenaCombatItemFlashState.Phase.FADING_IN,
                restarted.phase());
    }
}
