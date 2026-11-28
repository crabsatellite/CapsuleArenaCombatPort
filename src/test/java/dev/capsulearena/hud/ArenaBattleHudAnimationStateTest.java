package dev.capsulearena.hud;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ArenaBattleHudAnimationStateTest {
    @Test
    void damageShakeAlternatesLiteralRandomOffsetAndBasePosition() {
        int[] random = {0x7fff, 0};
        AtomicInteger index = new AtomicInteger();
        ArenaBattleHudAnimationState animation = new ArenaBattleHudAnimationState(
                () -> random[index.getAndIncrement() % random.length]);

        var bound = animation.advanceValues(7, state(100.0f));
        assertEquals(0.0f, bound.playerInfoOffsetX());
        assertEquals(0.0f, bound.playerInfoOffsetY());
        assertEquals(ArenaBattleHudAnimationState.ShakeState.RANDOM_OFFSET_NEXT,
                bound.shakeState());

        var randomOffset = animation.advanceValues(7, state(100.0f));
        assertEquals(10.0f, randomOffset.playerInfoOffsetX(), 0.00001f);
        assertEquals(-10.0f, randomOffset.playerInfoOffsetY(), 0.00001f);
        assertEquals(ArenaBattleHudAnimationState.ShakeState.BASE_RESET_NEXT,
                randomOffset.shakeState());

        var reset = animation.advanceValues(7, state(100.0f));
        assertEquals(0.0f, reset.playerInfoOffsetX());
        assertEquals(0.0f, reset.playerInfoOffsetY());
        assertEquals(ArenaBattleHudAnimationState.ShakeState.RANDOM_OFFSET_NEXT,
                reset.shakeState());
    }

    @Test
    void sourceClockIsFrameRateIndependentAndRunsThreeUpdatesPerTick() {
        ArenaBattleHudAnimationState animation = new ArenaBattleHudAnimationState(
                () -> 0x4000);
        animation.advanceSourceClockValues(9, 0.0, state(100.0f));
        var oneTick = animation.advanceSourceClockValues(9, 50.0, state(50.0f));
        int expected = ArenaBattleHudAnimationState.sourceWeightedStep(50, 100);
        expected = ArenaBattleHudAnimationState.sourceWeightedStep(50, expected);
        expected = ArenaBattleHudAnimationState.sourceWeightedStep(50, expected);
        assertEquals(expected / 100.0f,
                oneTick.smoothedHealthFraction(), 0.00001f);

        var duplicateRender = animation.advanceSourceClockValues(
                9, 50.0, state(50.0f));
        assertEquals(oneTick, duplicateRender,
                "rendering the same source clock twice must not advance visual state");
        assertEquals(3, ArenaBattleHudAnimationState.SOURCE_UPDATES_PER_MINECRAFT_TICK);
        assertEquals(250, ArenaBattleHudAnimationState.DAMAGE_SHAKE_MILLISECONDS);
    }

    @Test
    void sourceRandomFloatUsesInclusiveMinusTenToTenRange() {
        assertEquals(-10.0f,
                ArenaBattleHudAnimationState.sourceRandomOffset(0), 0.0f);
        assertEquals(10.0f,
                ArenaBattleHudAnimationState.sourceRandomOffset(0x7fff), 0.0f);
        float middle = ArenaBattleHudAnimationState.sourceRandomOffset(0x4000);
        assertTrue(middle > -0.001f && middle < 0.001f);
    }

    private static ArenaBattleHudAnimationState.SourceValues state(float health) {
        return new ArenaBattleHudAnimationState.SourceValues(
                health, 100.0f, 1.0f, 0, 30_000);
    }
}
