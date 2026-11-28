package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SourceRangedCooldownTest {
    private static final int TYPE2 = SourceRangedCooldown.TYPE2_REDUCTION_OPTION;
    private static final int TYPE3 = SourceRangedCooldown.TYPE3_REDUCTION_OPTION;

    @Test
    void reductionAddsEachOptionThenClampsToThatOptionsBounds() {
        // 0x4116A0 cases 24/25: add +0x10, clamp to +0x1C..+0x20, in option order.
        var options = List.of(
                new SourceRangedCooldown.Option(TYPE2, 8, 0, 10),
                new SourceRangedCooldown.Option(TYPE3, 50, 0, 60),
                new SourceRangedCooldown.Option(TYPE2, 8, 0, 10));
        assertEquals(10, SourceRangedCooldown.reduction(options, TYPE2));
        assertEquals(50, SourceRangedCooldown.reduction(options, TYPE3));
        assertEquals(0, SourceRangedCooldown.reduction(List.of(), TYPE2));
        var negative = List.of(new SourceRangedCooldown.Option(TYPE2, -20, -5, 30));
        assertEquals(-5, SourceRangedCooldown.reduction(negative, TYPE2));
    }

    @Test
    void releaseArmsTheWeaponCooldownLessItsRangeTypesReduction() {
        // 0x68E680: +8 = weapon +0x82; type 2 subtracts +0xCF4, type 3 subtracts +0xCF6.
        assertEquals(30, SourceRangedCooldown.armed(30, 1, (short) 4, (short) 6));
        assertEquals(26, SourceRangedCooldown.armed(30, 2, (short) 4, (short) 6));
        assertEquals(24, SourceRangedCooldown.armed(30, 3, (short) 4, (short) 6));
        assertEquals(-2, SourceRangedCooldown.armed(4, 3, (short) 0, (short) 6));
    }

    @Test
    void armedSourceUpdatesUseTheSharedTickConversion() {
        assertEquals(10, SourceRangedCooldown.armedTicks((short) 30));
        assertEquals(2, SourceRangedCooldown.armedTicks((short) 5));
        assertEquals(0, SourceRangedCooldown.armedTicks((short) 0));
        assertEquals(0, SourceRangedCooldown.armedTicks((short) -2));
    }

    @Test
    void featuresNineToElevenDoubleOnlyTheStandardSlotsCountdown() {
        // 0x6B6570: features 9, 10, 11 for standard slots 0, 1, 2; the alternate bank has none.
        assertEquals(9, SourceRangedCooldown.doubleCountdownFeature(0, false));
        assertEquals(10, SourceRangedCooldown.doubleCountdownFeature(1, false));
        assertEquals(11, SourceRangedCooldown.doubleCountdownFeature(2, false));
        assertEquals(0, SourceRangedCooldown.doubleCountdownFeature(3, false));
        assertEquals(0, SourceRangedCooldown.doubleCountdownFeature(1, true));
    }
}
