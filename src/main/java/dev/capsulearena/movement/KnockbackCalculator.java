package dev.capsulearena.movement;

import net.minecraft.world.phys.Vec3;

/**
 * Static formulas for HURT and KNOCKDOWN velocity, ported from CUnitMoveFSM.
 *
 * <h2>Source functions</h2>
 * <ul>
 *   <li>{@code HurtInit} at 0x006DBD90 — flinch/knockback on receiving damage</li>
 *   <li>{@code KnockdownInit} at 0x006DC0E0 — full knockdown (3× force multiplier)</li>
 *   <li>{@code HurtUpdate} at 0x006D9D50 — per-tick friction + input cancel check</li>
 * </ul>
 *
 * <h2>Key constants (from §1.4, §1.5, §6)</h2>
 * <ul>
 *   <li>Velocity retain factor: {@code 0.6f} (both hurt and knockdown)</li>
 *   <li>Knockdown force multiplier: {@code 3.0f} (applied to kbSpeed before adding)</li>
 *   <li>Front/back dot threshold: {@code 0.3f} for animation selection</li>
 *   <li>Knockdown duration: {@code 0x7A = 122} original frames (~6.1 s at 20 TPS)</li>
 * </ul>
 *
 * <p>Reference: {@code MC-IMPLEMENTATION-REFERENCE.md} §1.4 (Hurt), §1.5 (Knockdown).
 */
public final class KnockbackCalculator {

    private KnockbackCalculator() {} // static utility class

    // =========================================================================
    // Constants (directly from decompiled CUnitMoveFSM)
    // =========================================================================

    /**
     * Fraction of current velocity retained when a hit lands.
     * Applied in both HURT and KNOCKDOWN.
     * <p>Decompiled ({@code HurtInit} 0x006DBD90):
     * {@code velX = velX * 0.6f + knockbackDirX * kbSpeed;}
     */
    public static final float VELOCITY_RETAIN = 0.6f;

    /**
     * Force multiplier applied exclusively during full knockdown.
     * Makes knockdown significantly more forceful than a standard flinch.
     * <p>Decompiled ({@code KnockdownInit} 0x006DC0E0):
     * {@code velX = velX * 0.6f + knockbackDirX * kbSpeed * 3.0f;}
     */
    public static final float KNOCKDOWN_FORCE_MULTIPLIER = 3.0f;

    /**
     * Dot-product threshold for determining hit direction (front vs. back).
     * <p>If {@code dot(unitFacing, knockbackDir) >= 0.3} the unit was hit from behind
     * and plays {@code knockdown_back}; otherwise it plays {@code knockdown}.
     * <p>Decompiled ({@code KnockdownInit} 0x006DC0E0):
     * {@code float dot = facingX * kbDirX + facingZ * kbDirZ; anim = (dot >= 0.3f) ? "knockdown_back" : "knockdown";}
     */
    public static final float HIT_FROM_BEHIND_DOT_THRESHOLD = 0.3f;

    /**
     * Nominal knockdown state duration in the original frames (0x7A = 122).
     * At ~60 FPS ≈ 2.0 s; converted to Minecraft ticks at 20 TPS ≈ 41 ticks (~2.0 s).
     * Conversion: 122 frames * (20 ticks / 60 frames) ≈ 41 ticks.
     */
    public static final int KNOCKDOWN_DURATION_TICKS = 41;

    // =========================================================================
    // Velocity formulas
    // =========================================================================

    /**
     * Calculates the post-hit velocity for the HURT (flinch) state.
     *
     * <p>Formula (from {@code HurtInit} at 0x006DBD90, CUnit field +0x1C8 = kbSpeed):
     * <pre>
     *   vel = currentVel * 0.6 + kbDir * kbSpeed
     * </pre>
     * The 0.6 factor preserves 60% of the unit's existing momentum, then the knockback
     * impulse is added. This means a moving unit is pushed further than a stationary one.
     *
     * @param currentVel current original velocity vector (NOT Minecraft's deltaMovement)
     * @param kbDir      normalized direction of the knockback impulse
     * @param kbSpeed    magnitude of the knockback impulse (from incoming damage data +0x1C8)
     * @return new velocity vector to assign to MovementFSM on entering HURT state
     */
    public static Vec3 calculateHurtVelocity(Vec3 currentVel, Vec3 kbDir, float kbSpeed) {
        return new Vec3(
                currentVel.x * VELOCITY_RETAIN + kbDir.x * kbSpeed,
                currentVel.y * VELOCITY_RETAIN + kbDir.y * kbSpeed,
                currentVel.z * VELOCITY_RETAIN + kbDir.z * kbSpeed
        );
    }

    /**
     * Calculates the post-hit velocity for the KNOCKDOWN state.
     *
     * <p>Formula (from {@code KnockdownInit} at 0x006DC0E0, types 0 and 1):
     * <pre>
     *   fVar1 = speed * 3.0;
     *   vel = currentVel * 0.6 + kbDir * fVar1
     * </pre>
     * The {@link #KNOCKDOWN_FORCE_MULTIPLIER} (3.0x) makes full knockdown significantly
     * more forceful than a standard HURT flinch. The decompiled code applies the 3x
     * multiplier to all three axes (X, Y, Z) equally via the same {@code fVar1} scalar.
     *
     * @param currentVel current original velocity vector
     * @param kbDir      normalized knockback direction
     * @param kbSpeed    knockback speed magnitude
     * @return new velocity vector to assign to MovementFSM on entering KNOCKDOWN state
     */
    public static Vec3 calculateKnockdownVelocity(Vec3 currentVel, Vec3 kbDir, float kbSpeed) {
        // original: fVar1 = speed * 3.0; vel = vel * 0.6 + dir * fVar1 (all 3 axes)
        float knockbackSpeed = kbSpeed * KNOCKDOWN_FORCE_MULTIPLIER;
        return new Vec3(
                currentVel.x * VELOCITY_RETAIN + kbDir.x * knockbackSpeed,
                currentVel.y * VELOCITY_RETAIN + kbDir.y * knockbackSpeed,
                currentVel.z * VELOCITY_RETAIN + kbDir.z * knockbackSpeed
        );
    }

    // =========================================================================
    // Direction queries
    // =========================================================================

    /**
     * Determines whether a hit came from behind the unit, used to select the
     * knockdown animation ({@code knockdown_back} vs {@code knockdown}).
     *
     * <p>Formula (from {@code KnockdownInit} at 0x006DC0E0):
     * <pre>
     *   float dot = facingX * kbDirX + facingY * kbDirY + facingZ * kbDirZ;
     *   String anim = (dot {@literal >=} 0.3f) ? "knockdown_back" : "knockdown";
     * </pre>
     * A positive dot product means the knockback direction is roughly aligned with the
     * unit's facing — i.e., the attacker was behind the unit and pushed it forward.
     * The threshold of 0.3 (≈ cos(72.5°)) allows a fairly wide "behind" cone.
     *
     * @param facing the unit's current facing direction vector (must be normalized)
     * @param kbDir  the knockback impulse direction (must be normalized)
     * @return true if the hit came from behind and {@code knockdown_back} should play;
     *         false for a front hit using the {@code knockdown} animation
     */
    public static boolean isHitFromBehind(Vec3 facing, Vec3 kbDir) {
        // Full 3D dot product — original includes Y component (chunk_014.c lines 2430-2432:
        // forwardX*facingX + forwardY*facingY + forwardZ*facingZ)
        double dot = facing.x * kbDir.x + facing.y * kbDir.y + facing.z * kbDir.z;
        return dot >= HIT_FROM_BEHIND_DOT_THRESHOLD;
    }

    /**
     * Returns the correct knockdown animation name based on the hit direction.
     *
     * @param facing the unit's facing direction (normalized, horizontal)
     * @param kbDir  the knockback direction (normalized, horizontal)
     * @return {@code "knockdown_back"} if hit from behind, otherwise {@code "knockdown"}
     */
    public static String knockdownAnimationName(Vec3 facing, Vec3 kbDir) {
        return isHitFromBehind(facing, kbDir) ? "knockdown_back" : "knockdown";
    }

    // =========================================================================
    // Validation / sanity
    // =========================================================================

    /**
     * Returns a safely-normalized direction vector for use in knockback calculations.
     * If the input vector is near-zero (magnitude < 1e-5), preserves the zero vector
     * so the velocity formula retains existing momentum without inventing a world-space
     * impulse direction.
     *
     * @param raw the raw knockback direction (may be unnormalized or zero-length)
     * @return a unit-length direction vector safe for the knockback formulas
     */
    public static Vec3 safeNormalize(Vec3 raw) {
        double magnitudeSquared = raw.x * raw.x + raw.y * raw.y + raw.z * raw.z;
        if (magnitudeSquared < 1e-10) {
            return Vec3.ZERO;
        }
        return raw.normalize();
    }
}
