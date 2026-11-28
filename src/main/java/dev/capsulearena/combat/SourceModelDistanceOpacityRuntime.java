package dev.capsulearena.combat;

/**
 * Current-client CModel+0xEC camera-depth opacity.
 *
 * <p>The source uses signed projected camera depth, not Euclidean distance.
 * The standard scene profile is installed as 20,000..25,000 source units;
 * Capsule Arena's established spatial adapter is 40 source units per block.</p>
 */
public final class SourceModelDistanceOpacityRuntime {
    public static final float SOURCE_UNITS_PER_MINECRAFT_BLOCK = 40.0f;
    public static final Profile STANDARD_SCENE_PROFILE = new Profile(
            20_000.0f, 5_000.0f,
            20_000.0f, 5_000.0f,
            20_000.0f, 5_000.0f,
            0.0f, 0.0f);

    public record Profile(float farStart0, float farRange0,
                          float farStart1, float farRange1,
                          float farStart2, float farRange2,
                          float nearStart, float nearRange) {
        public float farStart(int mode) {
            return mode == 1 ? farStart1 : mode == 2 ? farStart2 : farStart0;
        }

        public float farRange(int mode) {
            return mode == 1 ? farRange1 : mode == 2 ? farRange2 : farRange0;
        }
    }

    public record Sample(float projectedDepthRaw, float factorEC,
                         boolean nearBranch) {}

    private SourceModelDistanceOpacityRuntime() {}

    /** Literal FUN_00C05070 branch order, including the source's unclamped far tail. */
    public static Sample evaluate(float projectedDepthRaw, int farMode,
                                  boolean nearFadeEnabled, boolean forceUnity,
                                  Profile profile) {
        if (forceUnity) return new Sample(projectedDepthRaw, 1.0f, false);
        Profile active = profile == null ? STANDARD_SCENE_PROFILE : profile;
        if (nearFadeEnabled && projectedDepthRaw <= active.nearStart()) {
            float multiplier = active.nearStart() > 300.0f ? 4.0f : 1.0f;
            float factor = 1.0f - ((active.nearStart() - projectedDepthRaw)
                    * multiplier) / active.nearRange();
            if (factor < 0.2f) factor = 0.2f;
            return new Sample(projectedDepthRaw, factor, true);
        }
        float delta = projectedDepthRaw - active.farStart(farMode);
        if (delta <= 0.0f) return new Sample(projectedDepthRaw, 1.0f, false);
        return new Sample(projectedDepthRaw,
                1.0f - delta / active.farRange(farMode), false);
    }

    /**
     * The standard near profile is 0..0, so exact depth zero produces native
     * IEEE NaN. Both downstream source comparisons (model {@code >0.01} and
     * effect {@code >0}) reject NaN. Zero is the explicit queue-equivalent
     * carrier used at the Minecraft submission boundary; telemetry retains the
     * raw factor separately.
     */
    public static float queueEquivalentFactor(float factorEC) {
        return Float.isFinite(factorEC) ? factorEC : 0.0f;
    }

    /** Minecraft world-space delta and camera forward mapped to source projected depth. */
    public static float projectedDepthRaw(double deltaXBlocks, double deltaYBlocks,
                                          double deltaZBlocks,
                                          double forwardX, double forwardY,
                                          double forwardZ) {
        return (float) ((deltaXBlocks * forwardX + deltaYBlocks * forwardY
                + deltaZBlocks * forwardZ) * SOURCE_UNITS_PER_MINECRAFT_BLOCK);
    }
}
