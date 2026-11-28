package dev.capsulearena.combat;

/**
 * Explicit source RangeSize-to-Minecraft spatial adapter.
 *
 * <p>Native rays add normalized direction * RangeSize to the same world-space
 * muzzle positions used by models/camera. Radius and SpeedRate consumers use
 * that same coordinate system. Keep their scale equal to model/movement world
 * conversion; the former independent 160-unit combat compression broke those
 * ratios. Forty remains an explicit Minecraft scene-size choice, not a claim
 * that one original unit is a real-world metre.</p>
 */
public final class ArenaCombatSpatialAdapter {
    public static final int SOURCE_UPDATES_PER_SECOND = 60;
    public static final int MINECRAFT_TICKS_PER_SECOND = 20;
    public static final int SOURCE_UPDATES_PER_MINECRAFT_TICK =
            SOURCE_UPDATES_PER_SECOND / MINECRAFT_TICKS_PER_SECOND;
    public static final float SOURCE_RANGE_UNITS_PER_BLOCK =
            dev.capsulearena.movement.ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    public static final float SOURCE_RANGE_RAW_TO_BLOCKS =
            1.0f / SOURCE_RANGE_UNITS_PER_BLOCK;

    private ArenaCombatSpatialAdapter() {}

    /** Dimensionless CScene model multiplier is applied to source vertices,
     * then converted through the same world boundary as body/camera/collision. */
    public static float toMinecraftModelScale(float rawScale) {
        if(!Float.isFinite(rawScale))throw new IllegalArgumentException("nonfinite source model scale");
        return rawScale / SOURCE_RANGE_UNITS_PER_BLOCK;
    }

    public static float toMinecraftRange(int sourceRangeRaw) {
        if (sourceRangeRaw < 0) {
            throw new IllegalArgumentException("sourceRangeRaw must be non-negative");
        }
        return sourceRangeRaw * SOURCE_RANGE_RAW_TO_BLOCKS;
    }

    /**
     * Half extent used by the source missile's swept collision box.
     *
     * <p>{@code CMissile::BattleUpdate} reads the full width/height floats at
     * weapon {@code +0x94/+0x98}, halves them, and uses the result as the
     * cross-section around the missile's center line. Collision dimensions use
     * the same source-world unit system as {@code RangeSize}.</p>
     */
    public static float toMinecraftProjectileCollisionHalfExtent(float sourceFullExtentRaw) {
        if (!Float.isFinite(sourceFullExtentRaw) || sourceFullExtentRaw < 0.0f) {
            throw new IllegalArgumentException(
                    "source projectile collision extent must be finite and non-negative");
        }
        return sourceFullExtentRaw * 0.5f * SOURCE_RANGE_RAW_TO_BLOCKS;
    }

    /** CMissile moves by SpeedRate source units every 60 Hz source update. */
    public static float toMinecraftProjectileSpeed(int sourceSpeedRateRaw) {
        if (sourceSpeedRateRaw <= 0) {
            throw new IllegalArgumentException("sourceSpeedRateRaw must be positive");
        }
        return sourceSpeedRateRaw * SOURCE_UPDATES_PER_MINECRAFT_TICK
                * SOURCE_RANGE_RAW_TO_BLOCKS;
    }

    /**
     * Current-client CMissile speed after the signed custom RangeType addition.
     * The literal base must identify a moving source weapon; the post-add value
     * is intentionally allowed to be zero or negative because 0x006504A0 does
     * not clamp it before applying direction*speed.
     */
    public static float toMinecraftProjectileSpeedWithAddition(
            int sourceSpeedRateRaw, int sourceSpeedAddRaw) {
        if (sourceSpeedRateRaw <= 0) {
            throw new IllegalArgumentException("sourceSpeedRateRaw must be positive");
        }
        return (sourceSpeedRateRaw + sourceSpeedAddRaw)
                * SOURCE_UPDATES_PER_MINECRAFT_TICK
                * SOURCE_RANGE_RAW_TO_BLOCKS;
    }

    /** Number of 20 TPS ticks required to consume the literal source range. */
    public static int projectileTravelTicks(int sourceRangeRaw, int sourceSpeedRateRaw) {
        if (sourceRangeRaw <= 0 || sourceSpeedRateRaw <= 0) {
            throw new IllegalArgumentException("source range and speed must be positive");
        }
        int sourceDistancePerMinecraftTick =
                sourceSpeedRateRaw * SOURCE_UPDATES_PER_MINECRAFT_TICK;
        return (sourceRangeRaw + sourceDistancePerMinecraftTick - 1)
                / sourceDistancePerMinecraftTick;
    }

    /**
     * Exact 20 TPS envelope for already-adapted CMissile range and speed.
     * Source movement overshoots the final partial step and is destroyed on the
     * next lifetime check, so ceiling is required and no safety-tail ticks are
     * appended.
     */
    public static int projectileTravelTicks(float minecraftRange,
                                            float minecraftSpeedPerTick) {
        if (!Float.isFinite(minecraftRange) || minecraftRange <= 0.0f
                || !Float.isFinite(minecraftSpeedPerTick)
                || minecraftSpeedPerTick <= 0.0f) {
            throw new IllegalArgumentException(
                    "adapted projectile range and speed must be finite and positive");
        }
        return Math.max(1, (int) Math.ceil(minecraftRange / minecraftSpeedPerTick));
    }
}
