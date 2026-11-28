package dev.capsulearena.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ArenaSundryBoostAnimationStateTest {
    @Test
    void sourceFullHoldFadeOutDrainFadeInAndLiveClipRemainIndependent() {
        ArenaSundryBoostAnimationState state =
                new ArenaSundryBoostAnimationState();

        var bound = state.advanceSourceUpdates(
                7, 1, 100.0f, 100.0f, 0.0f, 0.0f, 0.0f);
        assertEquals(ArenaSundryBoostAnimationState.Phase.FULL_HOLD,
                bound.phase());
        assertEquals(255, bound.alpha());

        var atDeadline = state.advanceSourceUpdates(
                7, 60, 100.0f, 100.0f, 0.0f, 0.0f, 0.0f);
        assertEquals(ArenaSundryBoostAnimationState.Phase.FULL_HOLD,
                atDeadline.phase());
        var fadeStarted = state.advanceSourceUpdates(
                7, 1, 100.0f, 100.0f, 0.0f, 0.0f, 0.0f);
        assertEquals(ArenaSundryBoostAnimationState.Phase.FADING_OUT,
                fadeStarted.phase());
        assertEquals(255, fadeStarted.alpha());

        var hidden = state.advanceSourceUpdates(
                7, 128, 100.0f, 100.0f, 0.0f, 0.0f, 0.0f);
        assertEquals(ArenaSundryBoostAnimationState.Phase.HIDDEN,
                hidden.phase());
        assertEquals(0, hidden.alpha());

        var drained = state.advanceSourceUpdates(
                7, 1, 50.0f, 100.0f, 0.0f, 0.0f, 0.0f);
        assertEquals(ArenaSundryBoostAnimationState.Phase.FADING_IN,
                drained.phase());
        assertEquals(12, drained.alpha());
        assertEquals(0.5f, drained.liveFraction(), 0.00001f);
        assertTrue(drained.smoothedFraction() > drained.liveFraction(),
                "CSundryInfo caches 0.8/0.2 smooth state but clips from live Boost");

        var visible = state.advanceSourceUpdates(
                7, 21, 50.0f, 100.0f, 0.0f, 0.0f, 0.0f);
        assertEquals(ArenaSundryBoostAnimationState.Phase.VISIBLE,
                visible.phase());
        assertEquals(255, visible.alpha());
    }

    @Test
    void positiveDrainHasPriorityThenNegativeThenDefault() {
        assertEquals(ArenaBattleHudLayout.SundryBoostFill.DRAIN_DISCOUNT,
                ArenaSundryBoostAnimationState.selectFill(-1.0f, 0.0f, 0.1f));
        assertEquals(ArenaBattleHudLayout.SundryBoostFill.DRAIN_PENALTY,
                ArenaSundryBoostAnimationState.selectFill(-0.1f, 0.0f, 0.0f));
        assertEquals(ArenaBattleHudLayout.SundryBoostFill.DEFAULT,
                ArenaSundryBoostAnimationState.selectFill(0.0f, 0.0f, 0.0f));
    }

    @Test
    void sourceTimebaseAndWeightsAreLiteral() {
        ArenaSundryBoostAnimationState state =
                new ArenaSundryBoostAnimationState();
        // The first call binds and executes one source update.
        state.advanceSourceUpdates(9, 1,
                100.0f, 100.0f, 0.0f, 0.0f, 0.0f);
        assertEquals(3,
                ArenaSundryBoostAnimationState.SOURCE_UPDATES_PER_MINECRAFT_TICK);
        assertEquals(0.8f, ArenaSundryBoostAnimationState.PREVIOUS_WEIGHT, 0.0f);
        assertEquals(0.2f, ArenaSundryBoostAnimationState.CURRENT_WEIGHT, 0.0f);
    }
}
