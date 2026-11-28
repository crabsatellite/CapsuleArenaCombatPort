package dev.capsulearena.combat;

import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * Literal current-client target-link consumer for actor-type-4 CFunnel.
 *
 * <p>{@code original client 0x00646850} installs the normal-funnel link gate at
 * {@code CFunnel+0x9FC}. While that gate is active, {@code 0x00649080} measures
 * the actor scene position against the target combat origin returned by
 * {@code 0x006703D0}; a strict distance below 550 source units writes one to
 * {@code CUnit+0x2F75}, otherwise it writes zero. Mission completion
 * ({@code 0x00646070}) and funnel deletion ({@code 0x0063F1C0}) clear it.</p>
 *
 * <p>The field is not an inferred cosmetic bit. {@code 0x0068EFB0} consumes it
 * by replacing the geometric shield direction with raw class 2 before the
 * per-slot direction and hit-type gates run.</p>
 */
public final class SourceFunnelLinkedTargetRuntime {
    public static final int LINK_ACTOR_TYPE_RAW = 4;
    public static final int LINK_DISTANCE_RAW = 550;
    public static final int LINKED_DIRECTION_CLASS_RAW = SourceShieldHitResolver.CLASS_2;
    public static final float LINKED_BEAM_RADIUS_MULTIPLIER = 4.0f;
    public static final float LINKED_BEAM_BOOST_START_RADIUS_MULTIPLIER = 2.0f;

    private SourceFunnelLinkedTargetRuntime() {}

    /** Strict source comparison: distance must be less than 550, not equal. */
    public static boolean isLinked(
            double actorX, double actorY, double actorZ,
            double targetX, double targetY, double targetZ,
            double sourceUnitsPerBlock) {
        if (!(sourceUnitsPerBlock > 0.0)) {
            return false;
        }
        double threshold = LINK_DISTANCE_RAW / sourceUnitsPerBlock;
        double dx = actorX - targetX;
        double dy = actorY - targetY;
        double dz = actorZ - targetZ;
        return dx * dx + dy * dy + dz * dz < threshold * threshold;
    }

    public static double sourceDistanceRaw(
            double actorX, double actorY, double actorZ,
            double targetX, double targetY, double targetZ,
            double sourceUnitsPerBlock) {
        if (!(sourceUnitsPerBlock > 0.0)) return Double.POSITIVE_INFINITY;
        double dx = actorX - targetX;
        double dy = actorY - targetY;
        double dz = actorZ - targetZ;
        return Math.sqrt(dx * dx + dy * dy + dz * dz) * sourceUnitsPerBlock;
    }

    /** {@code CUnit+0x2F75 != 0} substitutes raw direction class 2. */
    public static int resolveDirectionClass(
            int geometricDirectionClassRaw, boolean linkedTarget) {
        return linkedTarget
                ? LINKED_DIRECTION_CLASS_RAW : geometricDirectionClassRaw;
    }

    /**
     * {@code 0x006A9B00}/{@code 0x006AD680}: a linked CUnit hit by raw
     * HitType 3 multiplies each source scene-sphere radius by four, except while
     * its CUnitMoveFSM state object {@code +0x5C} (BoostStart) is active, when
     * the multiplier is two.
     */
    public static float linkedBeamCollisionRadiusMultiplier(boolean boostStart) {
        return boostStart
                ? LINKED_BEAM_BOOST_START_RADIUS_MULTIPLIER
                : LINKED_BEAM_RADIUS_MULTIPLIER;
    }

    /** Segment/sphere form of the source {@code FUN_00409160} collision call. */
    public static Optional<Vec3> clipLinkedBeam(
            Vec3 start, Vec3 end, Vec3 center,
            double sourceSphereRadiusBlocks, boolean boostStart) {
        if (start == null || end == null || center == null
                || !Double.isFinite(sourceSphereRadiusBlocks)
                || sourceSphereRadiusBlocks < 0.0) {
            return Optional.empty();
        }
        double radius = sourceSphereRadiusBlocks
                * linkedBeamCollisionRadiusMultiplier(boostStart);
        Vec3 delta = end.subtract(start);
        double a = delta.lengthSqr();
        if (a <= 1.0E-12) return Optional.empty();
        double length = Math.sqrt(a);
        Vec3 direction = delta.scale(1.0/length);
        double distance = SourceRangedAimRuntime.sphereHitDistance(
                new SourceRangedAimRuntime.Vec3(start.x, start.y, start.z),
                new SourceRangedAimRuntime.Vec3(direction.x, direction.y, direction.z),
                new SourceRangedAimRuntime.Vec3(center.x, center.y, center.z), radius);
        if (!Double.isFinite(distance) || distance < 0 || distance > length) return Optional.empty();
        return Optional.of(start.add(direction.scale(distance)));
    }
}
