package dev.capsulearena.hud;

import java.util.List;

/** Hash-pinned target-reticle strips plus an explicit Minecraft world-scale adapter. */
public final class ArenaTargetReticlePlan {
    /** Engine resource role of the reticle atlas ({@code runtime/engine_resources.json}). */
    public static final String ATLAS_ROLE = "targetReticleAtlas";
    public static final float SOURCE_WORLD_UNITS_PER_BLOCK = 40.0f;
    public static final float ENTRY_SCALE = 3.0f;
    public static final float SOURCE_SCALE_STEP = 0.28f;
    public static final float SOURCE_UPDATES_PER_MINECRAFT_TICK = 3.0f;
    public static final float SOURCE_PIVOT_SCALE_DIVISOR = 6.0f;
    public static final float SOURCE_PIVOT_HEIGHT_FACTOR = 45.0f;

    public static final Strip ACQUIRED_LEFT = new Strip(
            "target-reticle-mode2-left", 794, 54, 27, 76, 76);
    public static final Strip ACQUIRED_RIGHT = new Strip(
            "target-reticle-mode2-right", 965, 54, 27, 76, 76);
    public static final Strip TRACKED_LEFT = new Strip(
            "target-reticle-mode1-left", 807, 153, 17, 82, 82);
    // ABF640 update differs from C07E80 initialization: y0=157, y1=235,
    // but the world quad is still 82 source units high.
    public static final Strip TRACKED_RIGHT = new Strip(
            "target-reticle-mode1-right", 962, 157, 17, 82, 78);

    private ArenaTargetReticlePlan() {}

    /** FUN_00ABF640: world Y + (scene uniform scale / 6) * 45. */
    public static float sourceUnitPivotOffsetBlocks(float unitScaleRaw25B) {
        if (!(unitScaleRaw25B > 0.0f) || !Float.isFinite(unitScaleRaw25B)) {
            throw new IllegalArgumentException("target reticle requires source unit scale");
        }
        return (unitScaleRaw25B / SOURCE_PIVOT_SCALE_DIVISOR)
                * SOURCE_PIVOT_HEIGHT_FACTOR / SOURCE_WORLD_UNITS_PER_BLOCK;
    }

    /** ABF640's IsKindOf(2) branch reads BEC750 returned+0C: common MAX X.
     * This is independent of the always scale/6*45 world-Y anchor. */
    public static float sourceHorizontalExtentBlocks(boolean modelScene,
            float sceneScaleRaw, float commonMaximumXRaw) {
        if (!modelScene) return sourceUnitPivotOffsetBlocks(sceneScaleRaw);
        if (!(sceneScaleRaw > 0) || !Float.isFinite(sceneScaleRaw)
                || !Float.isFinite(commonMaximumXRaw))
            throw new IllegalArgumentException("target reticle requires literal model bounds/scale");
        return commonMaximumXRaw * sceneScaleRaw / SOURCE_WORLD_UNITS_PER_BLOCK;
    }

    /** ABF640 uses a double .28 subtraction and stores each result as float. */
    public static float scaleAfterUpdates(int updates) {
        float scale = ENTRY_SCALE;
        for (int i = 0; i < Math.min(8, Math.max(0, updates)); i++) {
            scale = (float) (scale - 0.28);
            scale = Math.clamp(scale, 1.0f, ENTRY_SCALE);
        }
        return scale;
    }

    /** Mode is weapon-query state, never LivingEntity/non-LivingEntity type. */
    public static Plan compile(
            int targetEntityId, float scale, Mode mode, float extentBlocks) {
        if (targetEntityId < 0) {
            throw new IllegalArgumentException("target reticle requires a live entity id");
        }
        if (mode == null || !Float.isFinite(scale) || scale < 1 || scale > 3
                || !Float.isFinite(extentBlocks)) {
            throw new IllegalArgumentException("invalid source reticle geometry");
        }
        List<Strip> strips = mode == Mode.ACQUIRED
                ? List.of(ACQUIRED_LEFT, ACQUIRED_RIGHT)
                : List.of(TRACKED_LEFT, TRACKED_RIGHT);
        float sourceWidth = strips.getFirst().width();
        float sourceHeight = strips.getFirst().height();
        float width = sourceWidth * scale / SOURCE_WORLD_UNITS_PER_BLOCK;
        float height = sourceHeight * scale / SOURCE_WORLD_UNITS_PER_BLOCK;
        // C07840: dimensions scale, the supplied pivot does NOT. Both native
        // strip calls pass the same pivot; no invented mirrored/right offset.
        float pivotX = extentBlocks
                + (mode == Mode.ACQUIRED ? 21.0f : 8.5f) / SOURCE_WORLD_UNITS_PER_BLOCK;
        float pivotY = 35.0f / SOURCE_WORLD_UNITS_PER_BLOCK;
        return new Plan(targetEntityId, scale, width, height, mode, strips,
                new Quad(-pivotX, width - pivotX, pivotY, pivotY - height),
                "source-1536-mode-query-literal-quad-minecraft-scale-v2");
    }

    public record Strip(String id, int x, int y, int width, int height, int uvHeight) {
        public float u0() { return x / (float) atlas().width(); }
        public float u1() { return (x + width) / (float) atlas().width(); }
        public float v0() { return y / (float) atlas().height(); }
        public float v1() { return (y + uvHeight) / (float) atlas().height(); }

        private static dev.capsulearena.content.SourceEngineResources.Size atlas() {
            return dev.capsulearena.content.SourceEngineResources.get().textureSize(ATLAS_ROLE);
        }
    }

    public enum Mode { TRACKED, ACQUIRED }
    public record Quad(float left, float right, float top, float bottom) {}

    public record Plan(
            int targetEntityId,
            float scale,
            float widthBlocks,
            float heightBlocks,
            Mode mode,
            List<Strip> strips,
            Quad quad,
            String adapterId
    ) {}
}
