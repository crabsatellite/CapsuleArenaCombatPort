package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceUnitSkillModifierTest {
    @Test
    void typeZeroAndProducerOwnedTypeSixAreActiveAndTypesOneTwoUseHpPercent() {
        var always = modifier(70035, 0, 0, 0.1f);
        var producerOwned = modifier(3220039, 6, 0, 0.1f);
        var threshold = modifier(70053, 2, 80, 0.1f);
        assertTrue(always.isActive(100.0f, 100.0f));
        assertTrue(producerOwned.isActive(100.0f, 100.0f));
        assertFalse(threshold.isActive(81.0f, 100.0f));
        assertTrue(threshold.isActive(80.999f, 100.0f));
    }

    @Test
    void reducerUsesSourceOrderAndEachTargetFieldsOwnClamp() {
        var modifiers = List.of(
                new SourceUnitSkillModifier(1, 0, 0,
                        0.6f, 0.6f, 0.6f, 0.6f, 0.6f, 0.3f, 0.6f),
                new SourceUnitSkillModifier(2, 0, 0,
                        0.6f, 0.6f, 0.6f, 0.6f, 0.6f, 0.3f, 0.6f));
        var resolved = SourceUnitSkillModifier.resolve(modifiers, 100.0f, 100.0f);
        assertEquals(0.2f, resolved.beamHitMultiplier(), 0.00001f);
        assertEquals(0.6f, resolved.globalDamageMultiplier(), 0.00001f);
        assertEquals(0.2f, resolved.stunMultiplier(), 0.00001f);
    }

    @Test
    void unsupportedActivationTypeFailsClosed() {
        assertThrows(IllegalArgumentException.class,
                () -> modifier(1, 5, 0, 0.1f));
    }

    @Test
    void negativeSourceModifierIncreasesMultiplierBeforeClamp() {
        var buff = new SourceUnitSkillModifier(
                3220039, 6, 0, -0.8f, 0, 0, 0, 0, 0, 0);
        assertEquals(1.8f,
                SourceUnitSkillModifier.resolve(List.of(buff), 100, 100)
                        .beamHitMultiplier(),
                0.00001f);
    }

    @Test
    void negativeAndPositiveEffectsRemainOrderSensitiveAcrossPerEffectClamp() {
        var reduction = new SourceUnitSkillModifier(
                1, 0, 0, 1.0f, 0, 0, 0, 0, 0, 0);
        var buff = new SourceUnitSkillModifier(
                3220039, 6, 0, -0.8f, 0, 0, 0, 0, 0, 0);
        assertEquals(1.0f,
                SourceUnitSkillModifier.resolve(List.of(reduction, buff), 100, 100)
                        .beamHitMultiplier(),
                0.00001f);
        assertEquals(0.8f,
                SourceUnitSkillModifier.resolve(List.of(buff, reduction), 100, 100)
                        .beamHitMultiplier(),
                0.00001f);
    }

    private static SourceUnitSkillModifier modifier(
            int id, int activation, int threshold, float stun) {
        return new SourceUnitSkillModifier(
                id, activation, threshold, 0, 0, 0, 0, 0, 0, stun);
    }
}
