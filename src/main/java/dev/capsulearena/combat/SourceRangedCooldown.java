package dev.capsulearena.combat;

import java.util.List;

/**
 * The ordinary weapon slot's cooldown ({@code CUnitAttackFSM} slot {@code +8}).
 * <ul>
 * <li>Armed only when the Ranged state is released (0x6B5D30 calls 0x68E680):
 *     for a slot other than the combat item, the cooldown becomes the weapon's
 *     {@code +0x82}, minus the unit's {@code +0xCF4} for range type 2 or
 *     {@code +0xCF6} for range type 3. Admission arms nothing, and the melee
 *     path (0x692880 with 0x6904F0) neither checks nor arms it.</li>
 * <li>The two reductions are signed 16-bit sums of the custom options
 *     {@link #TYPE2_REDUCTION_OPTION} and {@link #TYPE3_REDUCTION_OPTION}: the
 *     custom-option dispatcher 0x4116A0 adds each option's value and clamps the
 *     sum to that option's minimum and maximum, in option order.</li>
 * <li>Counted down by 0x6B6570 once per update, and once more while unit
 *     feature 9, 10 or 11 holds for standard slot 0, 1 or 2.</li>
 * </ul>
 * Values are in source updates; {@link ArenaTimebase#sourceTicksToMinecraftTicks}
 * converts an armed value to the port's Minecraft-tick counter.
 */
public final class SourceRangedCooldown {
    /** Custom option 3663026 (0x4116A0 case 24): unit {@code +0xCF4}. */
    public static final int TYPE2_REDUCTION_OPTION = 3663026;
    /** Custom option 3663027 (0x4116A0 case 25): unit {@code +0xCF6}. */
    public static final int TYPE3_REDUCTION_OPTION = 3663027;
    /** 0x6B6570: features 9, 10, 11 count standard slots 0, 1, 2 down twice. */
    public static final int FIRST_DOUBLE_COUNTDOWN_FEATURE = 9;

    private SourceRangedCooldown() { }

    /** One custom option as 0x4116A0 applies it: its value and its definition's bounds. */
    public record Option(int optionId, int value, int minimum, int maximum) { }

    /**
     * The unit's reduction for one option id: start at 0, then for each matching
     * option add its value as a 16-bit word and clamp to its minimum and maximum
     * (compared as signed 16-bit values).
     */
    public static short reduction(List<Option> options, int optionId) {
        short sum = 0;
        for (var option : options) {
            if (option.optionId() != optionId) continue;
            sum = (short) (sum + option.value());
            short minimum = (short) option.minimum();
            short maximum = (short) option.maximum();
            if (sum < minimum) sum = minimum;
            else if (sum > maximum) sum = maximum;
        }
        return sum;
    }

    /**
     * 0x68E680: the slot cooldown armed at Ranged's release, in source updates
     * (a signed 16-bit value; anything below 1 is ready).
     */
    public static short armed(int cooldownRaw, int rangeTypeRaw, short type2Reduction, short type3Reduction) {
        short cooldown = (short) cooldownRaw;
        if (rangeTypeRaw == 2) cooldown = (short) (cooldown - type2Reduction);
        else if (rangeTypeRaw == 3) cooldown = (short) (cooldown - type3Reduction);
        return cooldown;
    }

    /** The armed value on the port's Minecraft-tick counter. */
    public static int armedTicks(short armedSourceUpdates) {
        return ArenaTimebase.sourceTicksToMinecraftTicks(armedSourceUpdates);
    }

    /** Remaining source updates shown on the Minecraft-tick counter, rounded up. */
    public static int remainingTicks(int remainingSourceUpdates) {
        return armedTicks((short) Math.max(0, Math.min(Short.MAX_VALUE, remainingSourceUpdates)));
    }

    /** A content cooldown authored in Minecraft ticks, counted in source updates. */
    public static int contentCooldownUpdates(int cooldownTicks) {
        return Math.max(0, cooldownTicks) * SourceWeaponReload.UPDATES_PER_TICK;
    }

    /** The unit feature that doubles a standard slot's countdown (0x6B6570), or 0 for none. */
    public static int doubleCountdownFeature(int slotIndex, boolean alternateBank) {
        return !alternateBank && slotIndex >= 0 && slotIndex <= 2 ? FIRST_DOUBLE_COUNTDOWN_FEATURE + slotIndex : 0;
    }
}
