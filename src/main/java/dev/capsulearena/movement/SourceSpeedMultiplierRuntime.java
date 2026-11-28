package dev.capsulearena.movement;

/**
 * Current-client {@code CUnit::SetSpeedMultiplier} contract.
 *
 * <p>{@code OBJ_MSG_SET_LEADER(R)} selects 1.7 when the current unit's
 * {@code 0011.gdt +0xFB5} value is below 450, otherwise 1.2. Clearing the
 * leader state restores 1.0. The setter clamps every producer to [0.7, 1.7]
 * and publishes the same value to movement and {@code CUnitAttackFSM+0x990}.
 * Timed item Scale writes this SAME carrier, not a second model multiplier.
 * A non-neutral item admission overwrites it; removal resets to one even if
 * another scale item or leader flag is still active.</p>
 */
public final class SourceSpeedMultiplierRuntime {
    public static final float MINIMUM = 0.7f;
    public static final float MAXIMUM = 1.7f;
    public static final float DEFAULT = 1.0f;
    public static final float LEADER_THRESHOLD_RAW = 450.0f;
    public static final float SMALL_UNIT_LEADER_MULTIPLIER = 1.7f;
    public static final float LARGE_UNIT_LEADER_MULTIPLIER = 1.2f;

    private SourceSpeedMultiplierRuntime() {}

    public static float clamp(float value) {
        return Math.clamp(Float.isFinite(value) ? value : DEFAULT, MINIMUM, MAXIMUM);
    }

    public static float leaderMultiplier(float thresholdMetricRaw) {
        if (!Float.isFinite(thresholdMetricRaw)) return DEFAULT;
        return thresholdMetricRaw < LEADER_THRESHOLD_RAW
                ? SMALL_UNIT_LEADER_MULTIPLIER
                : LARGE_UNIT_LEADER_MULTIPLIER;
    }

    public static float resolve(boolean leader, float thresholdMetricRaw) {
        return leader ? leaderMultiplier(thresholdMetricRaw) : DEFAULT;
    }

    /** 6CB2B0 active record+20, joined from 6CD800 Type12 grid+89. */
    public static float itemEvent(float current, float itemScale, boolean admitted) {
        return itemScale == DEFAULT ? clamp(current)
                : clamp(admitted ? itemScale : DEFAULT);
    }
}
