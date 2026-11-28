package dev.capsulearena.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Per-terrain friction model ported from CUnitMoveFSM's velocity damping system.
 *
 * <h2>original Original (60 FPS, per-frame)</h2>
 * <p>Applied in {@code FUN_006d9910} (AnimEventCallback_ApplyVelocityFriction at 0x006D9910):
 * <pre>
 *   velX *= friction;
 *   velY *= friction;
 *   velZ *= friction;
 *   posX += velX;
 *   posZ += velZ;  // Y is 0 — gravity handled separately
 * </pre>
 * Terrain type is queried at the unit's current world position via {@code FUN_004090d0}.
 * The terrain byte encodes surface properties as bitflags:
 * <ul>
 *   <li>Bit 2 (0x04) — low-friction surface (ice): friction = 0.97</li>
 *   <!-- Note: "Bit 2" = the bit with value 4 (0x04), i.e. bit index 2 -->
 *   <li>Bit 7 (0x80) — very-low-friction branch: friction = 0.99;
 *       no current TRN cell carries it</li>
 *   <li>Default (no relevant bits) — normal ground: friction = 0.9</li>
 * </ul>
 *
 * <h2>Minecraft Conversion (20 TPS)</h2>
 * <p>original runs at ~60 FPS. Minecraft runs at 20 TPS. To preserve equivalent deceleration
 * feel, we apply 3 frames of original friction per Minecraft tick:
 * <pre>
 *   mcFriction = sourceFriction^3
 *   0.90 → 0.729   (normal)
 *   0.97 → 0.912   (ice)
 *   0.99 → 0.970   (source low-byte 0x80 branch)
 * </pre>
 *
 * <p>Reference: {@code MC-IMPLEMENTATION-REFERENCE.md} §1.2, §6 (Minecraft Tick Conversion).
 */
public final class FrictionModel {

    private FrictionModel() {} // static utility class

    // =========================================================================
    // Terrain type enum
    // =========================================================================

    /**
     * Terrain surface types, each carrying the corresponding per-frame original friction value
     * and the pre-computed Minecraft-tick equivalent.
     *
     * <p>original terrain detection truncates the uint32 TRN cell to a byte;
     * bit 2 selects ice friction and bit 7 selects the currently carrierless
     * very-low-friction branch.
     */
    public enum TerrainType {

        /**
         * Default ground — 10% velocity loss per 60 FPS frame.
         * MC tick equivalent: {@code 0.9^3 = 0.729}.
         */
        NORMAL(0.9f),

        /**
         * Ice or low-friction surface (terrain bit 2 / 0x04 set) — 3% loss per frame.
         * MC blocks: {@link Blocks#ICE}, {@link Blocks#PACKED_ICE}, {@link Blocks#BLUE_ICE},
         * {@link Blocks#FROSTED_ICE}.
         * MC tick equivalent: {@code 0.97^3 ≈ 0.912}.
         */
        ICE(0.97f),

        /**
         * Source low-byte bit 7 / 0x80 branch — 1% loss per frame.
         * The complete current TRN corpus has no carrier, so normal runtime
         * terrain detection never selects it.
         * MC tick equivalent: {@code 0.99^3 ≈ 0.970}.
         */
        SOURCE_LOW_BYTE_80(0.99f);

        /** original per-frame friction value (applied at 60 FPS). */
        private final float sourceFriction;

        /** Minecraft per-tick friction (3 frames of original friction). */
        private final float mcFriction;

        TerrainType(float sourceFriction) {
            this.sourceFriction = sourceFriction;
            this.mcFriction = toMcFriction(sourceFriction);
        }

        /** original per-frame (60 FPS) friction value. */
        public float getSourceFriction() { return sourceFriction; }

        /** Pre-computed Minecraft per-tick friction factor. */
        public float getMcFriction() { return mcFriction; }
    }

    // =========================================================================
    // Core conversion
    // =========================================================================

    /**
     * Converts a original per-frame (60 FPS) friction value to a Minecraft per-tick (20 TPS)
     * equivalent by cubing the value ({@code sourceFriction^3}).
     *
     * <p>Derivation: Minecraft processes one tick per 50 ms. original processes ~3 frames per
     * 50 ms at 60 FPS. Applying friction 3 times gives the same deceleration curve:
     * <pre>
     *   0.9^3 = 0.729    (normal ground)
     *   0.97^3 ≈ 0.912   (ice)
     *   0.99^3 ≈ 0.970   (source low-byte 0x80 branch)
     * </pre>
     *
     * @param sourceFriction friction factor per frame at 60 FPS (typically 0.9–0.99)
     * @return equivalent friction factor per Minecraft tick at 20 TPS
     */
    public static float toMcFriction(float sourceFriction) {
        return (float) Math.pow(sourceFriction, 3.0);
    }

    // =========================================================================
    // Terrain detection
    // =========================================================================

    /**
     * Detects the {@link TerrainType} beneath the entity's feet at the given block position.
     *
     * <p>Replicates the original terrain query from {@code FUN_004090d0} which checks terrain
     * bitflags at the unit's world position. The Minecraft equivalent checks the block
     * directly beneath the entity:
     * <ul>
     *   <li>Ice/packed ice/blue ice/frosted ice → {@link TerrainType#ICE}</li>
     *   <li>The current TRN corpus has zero low-byte {@code 0x80} cells, so
     *       its {@code 0x400} space/flight tag does not alter friction.</li>
     *   <li>Everything else → {@link TerrainType#NORMAL}</li>
     * </ul>
     *
     * @param level the current level/world
     * @param pos   the block position at or just below the entity's feet
     * @return the detected terrain type
     */
    public static TerrainType getTerrainType(Level level, BlockPos pos) {
        // The capsulearena:low_friction_terrain tag (ice blocks by default) declares bit 0x04.
        return SourceTerrainFlags.has(SourceTerrainFlags.at(level, pos), SourceTerrainFlags.LOW_FRICTION)
                ? TerrainType.ICE : TerrainType.NORMAL;
    }

    // =========================================================================
    // Velocity application
    // =========================================================================

    /**
     * Applies one Minecraft tick of friction (equivalent to 3 original frames at 60 FPS)
     * to the given velocity vector.
     *
     * <p>original applies friction to all three axes (X, Y, Z) in the same callback that
     * advances the unit's position. In Minecraft we dampen the full Vec3 including Y
     * to match the original, but callers handling gravity separately should only use
     * the horizontal components.
     *
     * <p>From {@code FUN_006d9910} (0x006D9910):
     * <pre>
     *   *(velX) = friction * *(velX);
     *   *(velY) = *(velY) * friction;
     *   *(velZ) = friction * *(velZ);
     * </pre>
     *
     * @param velocity current original velocity vector (explicit, NOT Minecraft's deltaMovement)
     * @param terrain  the terrain type at the unit's current position
     * @return the dampened velocity after one tick of friction
     */
    public static Vec3 applyFriction(Vec3 velocity, TerrainType terrain) {
        double frictionFactor = terrain.getMcFriction();
        return new Vec3(
                velocity.x * frictionFactor,
                velocity.y * frictionFactor,
                velocity.z * frictionFactor
        );
    }

    /**
     * Convenience overload: detects terrain from the level and applies friction.
     *
     * @param velocity current original velocity vector
     * @param level    the current level/world
     * @param pos      block position at entity's feet
     * @return the dampened velocity after one tick of friction
     */
    public static Vec3 applyFriction(Vec3 velocity, Level level, BlockPos pos) {
        return applyFriction(velocity, getTerrainType(level, pos));
    }

    /**
     * Applies friction using a raw per-tick multiplier (no terrain lookup).
     *
     * <p>Multiplies each velocity component by the given friction factor.
     * This is used by state handlers that have their own friction constants
     * (e.g., HURT_FRICTION, KNOCKDOWN_FRICTION) rather than terrain-based friction.
     *
     * @param velocity current original velocity vector
     * @param friction per-tick friction multiplier (0.0 = full stop, 1.0 = no friction)
     * @return the dampened velocity after one tick of friction
     */
    public static Vec3 applyFriction(Vec3 velocity, float friction) {
        return new Vec3(
                velocity.x * friction,
                velocity.y * friction,
                velocity.z * friction
        );
    }

    /**
     * Checks whether the velocity magnitude exceeds the original's sanity-check threshold of 1000
     * units. A return value of true means the velocity vector is likely corrupted or desync'd.
     *
     * <p>From the decompiled boost deceleration code in FUN_006d9f40:
     * <pre>
     *   if (velX >= 1000.0f || velZ >= 1000.0f) LOGGER.warn("Velocity overflow...");
     * </pre>
     */
    public static boolean isVelocityOverflow(Vec3 velocity) {
        return velocity.x >= 1000.0 || velocity.z >= 1000.0;
    }
}
