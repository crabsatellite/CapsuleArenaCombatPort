package dev.capsulearena.movement;

/** Current-client movement animation play-rate formulas. */
public final class SourceMovementAnimationRate {
    private SourceMovementAnimationRate() {}

    /** RunUpdate: source horizontal speed magnitude * 0.25, with the literal low-rate reset. */
    public static float runRateFromMinecraftSpeed(double minecraftBlocksPerTick) {
        float sourceUnitsPerFrame = ArenaMovementSpatialAdapter.sourceUnitsPerFrame(
                minecraftBlocksPerTick);
        float rate = sourceUnitsPerFrame * 0.25f;
        return rate < 0.25f ? 1.0f : rate;
    }

    /**
     * Boost/jump play rate. Phase is 1=start, 2=loop, 3=end. Forward/back loop
     * is fixed 1; the dedicated side-thrust loop/end uses 5x/6x motive rate.
     */
    public static float boostRate(float motiveRate, float additiveBonus,
                                  int phase, boolean sideThrust) {
        if (phase == 2) return sideThrust ? motiveRate * 5.0f + additiveBonus : 1.0f;
        if (phase == 3 && sideThrust) return motiveRate * 6.0f + additiveBonus;
        return motiveRate + additiveBonus;
    }

    public static float jumpOrTransformRate(float motiveRate, float additiveBonus) {
        return motiveRate + additiveBonus;
    }
}
