package dev.capsulearena.movement;

/**
 * Immutable per-form movement/boost profile compiled from current-client
 * {@code 0237.gdt} (or explicitly versioned legacy {@code 0011.gdt}) and
 * type-1 level table {@code 0013.gdt}. Presence is required; the raw byte is
 * not a Boolean, a transformation direction, or a missing-field default.
 *
 * <p>The raw levels and coefficients are literal source facts. Minecraft
 * velocities use the declared 60 Hz/source-world to 20 TPS/block adapter and
 * remain fixed-input original-client differential-open.</p>
 */
public record SourceMovementProfile(
        int sourceTransformIndexRaw,
        int moveLevelRaw,
        int dashTypeRaw,
        int dashLevelRaw,
        int quickStepLevelRaw,
        int motivePowerRaw,
        int runCoefficientRaw,
        int boostCoefficientRaw,
        int quickStepCoefficientRaw,
        float motionRateRaw,
        int boosterIncreaseRaw,
        int boosterDecreaseRaw,
        int boostGaugeMaximumRaw,
        float unitScaleRaw25B,
        float unitExtentRaw31E,
        float unitCollisionCenterYRaw322,
        float leaderSpeedThresholdRawFb5,
        float fangDelayExtentRaw,
        float runSpeedBlocksPerTick,
        float boostSpeedBlocksPerTick,
        float quickStepSpeedBlocksPerTick,
        float boostGaugeMaximum,
        float boostIncreasePerSecond,
        float boostDecreasePerSecond,
        String spatialAdapterId,
        String claimStatus) {

    public SourceMovementProfile {
        if (sourceTransformIndexRaw < 0 || sourceTransformIndexRaw > 255) {
            throw new IllegalArgumentException("source UnitSpec+0x131 outside uint8");
        }
        if (moveLevelRaw < 1 || moveLevelRaw > 255
                || dashLevelRaw < 1 || dashLevelRaw > 255
                || quickStepLevelRaw < 1 || quickStepLevelRaw > 255
                || motivePowerRaw < 1 || motivePowerRaw > 255) {
            throw new IllegalArgumentException("source movement level outside 1..255");
        }
        if (runCoefficientRaw <= 0 || boostCoefficientRaw <= 0
                || quickStepCoefficientRaw <= 0) {
            throw new IllegalArgumentException("source movement coefficient must be positive");
        }
        if (!(runSpeedBlocksPerTick > 0.0f)
                || !(boostSpeedBlocksPerTick > 0.0f)
                || !(quickStepSpeedBlocksPerTick > 0.0f)) {
            throw new IllegalArgumentException("adapted movement speed must be positive");
        }
        if (boostGaugeMaximumRaw <= 0 || !(boostGaugeMaximum > 0.0f)
                || boostIncreasePerSecond < 0.0f
                || boostDecreasePerSecond < 0.0f) {
            throw new IllegalArgumentException("invalid source boost profile");
        }
        if (!(unitScaleRaw25B > 0.0f) || !(unitExtentRaw31E > 0.0f)
                || !(unitCollisionCenterYRaw322 > 0.0f)
                || !(leaderSpeedThresholdRawFb5 > 0.0f)
                || !(fangDelayExtentRaw > 20.0f)) {
            throw new IllegalArgumentException("invalid source unit geometry profile");
        }
        spatialAdapterId = spatialAdapterId == null ? "" : spatialAdapterId;
        claimStatus = claimStatus == null ? "" : claimStatus;
    }
}
