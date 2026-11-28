package dev.capsulearena.combat;

import net.minecraft.world.phys.Vec3;

/**
 * One-shot ranged trace effect constructed by
 * {@code original client:0x006958E0..0x00695B28}.
 *
 * <p>The current client creates a type-3 ZFX from the weapon record's
 * {@code +0xA0} string (the function receives the record payload at +4 and
 * reads {@code +0xA4}). It normalizes forward, then keeps two raw cross axes
 * and applies local scale {@code (1, 1, sourceDistance / 215)}.  The ZFX owns
 * its own lifetime; there is no separately timed persistent ray object.</p>
 */
public record SourceRangedTracePlan(
        boolean active,
        String effectPath,
        Vec3 start,
        Vec3 end,
        Vec3 right,
        Vec3 up,
        Vec3 forward,
        Vec3 sourceScale) {

    /** Explicit MC presentation policy: use native highest supported setting.
     * 485A90 reads global +2B4; 4B8920 clamps that setting to 2..5.
     * This is not a native runtime observation or a second quality field. */
    public static final int CURRENT_EFFECT_LEVEL = 5;
    public static final int MINIMUM_EFFECT_LEVEL_EXCLUSIVE = 1;
    public static final double SOURCE_BASE_LENGTH_RAW = 215.0;
    private static final double EPSILON = 1.0E-12;

    public static SourceRangedTracePlan compile(
            String effectPath, Vec3 start, Vec3 end) {
        return compile(effectPath, start, end, CURRENT_EFFECT_LEVEL);
    }

    public static SourceRangedTracePlan compile(
            String effectPath, Vec3 start, Vec3 end, int effectLevel) {
        String path = effectPath != null ? effectPath.trim() : "";
        if (path.isBlank() || start == null || end == null
                || effectLevel <= MINIMUM_EFFECT_LEVEL_EXCLUSIVE) {
            return inactive(path, start, end);
        }
        Vec3 delta = end.subtract(start);
        double distanceBlocks = delta.length();
        if (!(distanceBlocks > EPSILON) || !Double.isFinite(distanceBlocks)) {
            return inactive(path, start, end);
        }

        Vec3 forward = delta.scale(1.0 / distanceBlocks);
        Vec3 referenceUp = new Vec3(0.0, 1.0, 0.0);
        Vec3 right = referenceUp.cross(forward);
        Vec3 correctedUp = forward.cross(right);
        double sourceDistance = distanceBlocks
                * ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
        Vec3 sourceScale = new Vec3(
                1.0, 1.0, sourceDistance / SOURCE_BASE_LENGTH_RAW);
        return new SourceRangedTracePlan(
                true, path, start, end, right, correctedUp, forward, sourceScale);
    }

    private static SourceRangedTracePlan inactive(
            String path, Vec3 start, Vec3 end) {
        Vec3 safeStart = start != null ? start : Vec3.ZERO;
        Vec3 safeEnd = end != null ? end : safeStart;
        return new SourceRangedTracePlan(
                false, path, safeStart, safeEnd,
                new Vec3(1.0, 0.0, 0.0),
                new Vec3(0.0, 1.0, 0.0),
                new Vec3(0.0, 0.0, 1.0),
                new Vec3(1.0, 1.0, 1.0));
    }
}
