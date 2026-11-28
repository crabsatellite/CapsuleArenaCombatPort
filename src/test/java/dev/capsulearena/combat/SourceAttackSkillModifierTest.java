package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SourceAttackSkillModifierTest {
    @Test
    void hpThresholdPlaybackUsesWeaponSlotAndOriginalCap() {
        SourceAttackSkillModifier inert = SourceAttackSkillModifier.inert(70036, 0, 0);
        SourceAttackSkillModifier skill70039 = modifier(
                70039, 2, 50, 3619007, 0.5f,
                new int[3], new int[3], new int[3], new int[3],
                new float[3], new float[3],
                new float[]{0.5f, 0.5f, 0.5f},
                new float[]{0.5f, 0.5f, 0.5f});

        SourceAttackSkillModifier.Resolved high = SourceAttackSkillModifier.resolve(
                List.of(inert, skill70039), 80.0f, 100.0f, false, 0);
        assertEquals(1, high.activeEffectCount());
        assertEquals(1.01f, high.globalPlaybackMultiplier(), 0.000001f);
        assertEquals(1.0f, high.slotPlaybackMultiplier(), 0.000001f);
        assertEquals(1.111f, high.effectiveOrdinaryPlaybackRate(1.1f), 0.00001f);
        assertEquals(1.16655f,
                high.effectiveOrdinaryPlaybackRate(1.1f, 1.05f), 0.00001f);

        SourceAttackSkillModifier.Resolved low = SourceAttackSkillModifier.resolve(
                List.of(inert, skill70039), 50.0f, 100.0f, false, 2);
        assertEquals(2, low.activeEffectCount());
        assertEquals(1.51f, low.globalPlaybackMultiplier(), 0.000001f);
        assertEquals(1.5f, low.slotPlaybackMultiplier(), 0.000001f);
        assertEquals(1.76f, low.effectiveOrdinaryPlaybackRate(1.1f), 0.00001f);
        assertEquals(8, ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(
                21, low.effectiveOrdinaryPlaybackRate(1.1f)));
        assertEquals(2, ArenaTimebase.animationEventFrameToMinecraftTicks(
                4, low.effectiveOrdinaryPlaybackRate(1.1f)));
    }

    @Test
    void damageRangeAndReloadSelectTheWeaponSlotNotMeleeComboStep() {
        SourceAttackSkillModifier modifier = modifier(
                70156, 2, 40, 3619026, 0.0f,
                new int[]{0, 0, 450}, new int[3],
                new int[]{0, 0, 300}, new int[3],
                new float[]{0.1f, 0.2f, 0.3f}, new float[3],
                new float[3], new float[3]);
        SourceAttackSkillModifier.Resolved thirdSlot = SourceAttackSkillModifier.resolve(
                List.of(modifier), 40.0f, 100.0f, false, 2);
        assertEquals(450, thirdSlot.damageAddRaw());
        assertEquals(18.0f, thirdSlot.minecraftDamageAdd(), 0.000001f);
        assertEquals(300, thirdSlot.rangeAddRaw());
        assertEquals(7.5f, thirdSlot.minecraftRangeAdd(), 0.000001f);
        assertEquals(0.3f, thirdSlot.reloadRateAdd(), 0.000001f);

        SourceAttackSkillModifier.Resolved alternate = SourceAttackSkillModifier.resolve(
                List.of(modifier), 40.0f, 100.0f, true, 2);
        assertEquals(0, alternate.damageAddRaw());
        assertEquals(0, alternate.rangeAddRaw());
        assertEquals(0.0f, alternate.reloadRateAdd(), 0.000001f);
    }

    @Test
    void activeEffectOrderRetainsPerEffectClamps() {
        SourceAttackSkillModifier negative = modifier(
                1, 0, 0, 1, -3.0f,
                new int[3], new int[3], new int[3], new int[3],
                new float[]{-20.0f, 0.0f, 0.0f}, new float[3],
                new float[]{-3.0f, 0.0f, 0.0f}, new float[3]);
        SourceAttackSkillModifier positive = modifier(
                2, 0, 0, 2, 0.5f,
                new int[3], new int[3], new int[3], new int[3],
                new float[]{0.5f, 0.0f, 0.0f}, new float[3],
                new float[]{0.5f, 0.0f, 0.0f}, new float[3]);
        SourceAttackSkillModifier.Resolved resolved = SourceAttackSkillModifier.resolve(
                List.of(negative, positive), 1.0f, 1.0f, false, 0);
        assertEquals(-0.5f, resolved.reloadRateAdd(), 0.000001f);
        assertEquals(0.51f, resolved.slotPlaybackMultiplier(), 0.000001f);
        assertEquals(1.51f, resolved.globalPlaybackMultiplier(), 0.000001f);
    }

    @Test
    void specialSlotCannotBorrowTheThirdNormalWeaponModifier() {
        assertThrows(IllegalArgumentException.class, () ->
                SourceAttackSkillModifier.resolve(List.of(), 1.0f, 1.0f, false, 3));
    }

    private static SourceAttackSkillModifier modifier(
            int skillId, int activationType, int activationValue, int profileId,
            float globalRate, int[] standardDamage, int[] alternateDamage,
            int[] standardRange, int[] alternateRange,
            float[] standardReload, float[] alternateReload,
            float[] standardPlayback, float[] alternatePlayback) {
        return new SourceAttackSkillModifier(
                skillId, activationType, activationValue, profileId, globalRate,
                standardDamage, alternateDamage, standardRange, alternateRange,
                standardReload, alternateReload, standardPlayback, alternatePlayback);
    }
}
