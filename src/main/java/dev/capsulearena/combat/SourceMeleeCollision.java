package dev.capsulearena.combat;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.movement.ArenaMovementSpatialAdapter;

import java.util.ArrayList;
import java.util.List;

/**
 * Current-client immediate-contact sphere used by ordinary melee.
 *
 * <p>{@code PlayerMeleeUpdate} ({@code 0x006B71C0}) writes the world sphere at
 * {@code CUnitAttackFSM+0x980..+0x98C}. Weapon runtime fields
 * {@code +0x94/+0x98/+0x9C} supply forward offset, vertical offset, and radius.
 * When all three are zero, the source derives all three from unit
 * {@code +0x25B}. {@code 0x006B1CF0} then tests the sphere against each target
 * scene object. Minecraft keeps the literal sphere and adapts the target's
 * source scene collision object to its live AABB.</p>
 */
public final class SourceMeleeCollision {
    public static final float DEFAULT_SPEED_MULTIPLIER = 1.0f;
    public static final int SOURCE_SAMPLES_PER_MINECRAFT_TICK = 3;
    /** Maximum targets admitted in one melee pulse (0x006B2126). */
    public static final int MAX_TARGETS_PER_PULSE = SourceMeleeTrackingRuntime.MAX_TARGETS_PER_PULSE;
    /** Maximum {@code Unit+0x31E * Unit+0x25B / 40} in the 753-unit corpus. */
    public static final float MAX_CURRENT_TARGET_SPHERE_RADIUS_BLOCKS = 2.8f;
    private static final float FALLBACK_FORWARD_AND_HEIGHT_FACTOR = 10.0f;
    private static final float FALLBACK_RADIUS_FACTOR = 50.0f / 6.0f;

    private SourceMeleeCollision() {}

    public static Dimensions resolveDimensions(
            WeaponSourceProfile profile,
            float unitScaleRaw25B,
            float speedMultiplier,
            float radiusMultiplier) {
        float width = finiteOrZero(profile.collisionWidthRaw());
        float height = finiteOrZero(profile.collisionHeightRaw());
        float radius = finiteOrZero(profile.collisionRadiusRaw());
        float speed = Math.clamp(finiteOrDefault(
                speedMultiplier, DEFAULT_SPEED_MULTIPLIER), 0.7f, 1.7f);
        float radiusScale = Math.max(0.0f, finiteOrDefault(radiusMultiplier, 1.0f));
        boolean unitFallback = width == 0.0f && height == 0.0f && radius == 0.0f;
        float sourceUnitScale = Math.max(0.0f, finiteOrZero(unitScaleRaw25B));
        float forwardRaw = unitFallback
                ? sourceUnitScale * FALLBACK_FORWARD_AND_HEIGHT_FACTOR * speed
                : width * speed;
        float verticalRaw = unitFallback
                ? sourceUnitScale * FALLBACK_FORWARD_AND_HEIGHT_FACTOR
                : height;
        float radiusRaw = (unitFallback
                ? sourceUnitScale * FALLBACK_RADIUS_FACTOR * speed
                : radius * speed) * radiusScale;
        return new Dimensions(
                worldUnitsToBlocks(forwardRaw),
                worldUnitsToBlocks(verticalRaw),
                worldUnitsToBlocks(radiusRaw),
                unitFallback,
                forwardRaw, verticalRaw, radiusRaw);
    }

    /** Three 60 Hz samples over one Minecraft tick. */
    public static List<Sphere> sampleMinecraftTick(
            Vec3 previousBase,
            Vec3 currentBase,
            Vec3 previousForward,
            Vec3 currentForward,
            Dimensions dimensions) {
        List<Sphere> samples = new ArrayList<>(SOURCE_SAMPLES_PER_MINECRAFT_TICK);
        for (int sample = 1; sample <= SOURCE_SAMPLES_PER_MINECRAFT_TICK; sample++) {
            double partial = sample / (double) SOURCE_SAMPLES_PER_MINECRAFT_TICK;
            Vec3 base = previousBase.lerp(currentBase, partial);
            Vec3 forward = previousForward.lerp(currentForward, partial);
            if (forward.lengthSqr() < 1.0e-8) forward = currentForward;
            if (forward.lengthSqr() < 1.0e-8) forward = new Vec3(0.0, 0.0, 1.0);
            forward = forward.normalize();
            Vec3 center = base.add(forward.scale(dimensions.forwardOffsetBlocks()))
                    .add(0.0, dimensions.verticalOffsetBlocks(), 0.0);
            samples.add(new Sphere(center, dimensions.radiusBlocks()));
        }
        return List.copyOf(samples);
    }

    public static boolean intersectsAny(List<Sphere> samples, AABB target) {
        for (Sphere sphere : samples) {
            if (sphere.intersects(target)) return true;
        }
        return false;
    }

    public static boolean intersectsAny(List<Sphere> samples, Sphere target) {
        for (Sphere sphere : samples) {
            if (sphere.intersects(target)) return true;
        }
        return false;
    }

    /**
     * Current-client CUnit target scene sphere.
     *
     * <p>{@code 0x0067EC60} creates one sphere at local
     * {@code (0, Unit+0x322, 0)} with radius {@code Unit+0x31E}. The model
     * scene object initially has uniform scale {@code Unit+0x25B}; ZOA
     * {@code sphere::Transform} consumes the live scene scale, not a fresh
     * lookup of the active form's baseline. In particular {@code 0x006798F0}
     * keeps the activated model's local sphere but {@code BF5540} copies the
     * outgoing model's scale into it. This block-domain uniform adapter does
     * not model the native cached world-sphere publication epoch.</p>
     */
    public static Sphere resolveTargetUnitSphere(
            Vec3 basePosition,
            float liveSceneScaleRaw,
            float unitExtentRaw31E,
            float unitCollisionCenterYRaw322) {
        float scale = Math.max(0.0f, finiteOrZero(liveSceneScaleRaw));
        float centerYRaw = Math.max(0.0f, finiteOrZero(unitCollisionCenterYRaw322));
        float radiusRaw = Math.max(0.0f, finiteOrZero(unitExtentRaw31E));
        return new Sphere(
                basePosition.add(0.0, worldUnitsToBlocks(centerYRaw * scale), 0.0),
                worldUnitsToBlocks(radiusRaw * scale));
    }

    public static AABB searchBounds(List<Sphere> samples) {
        if (samples.isEmpty()) return new AABB(0, 0, 0, 0, 0, 0);
        AABB bounds = samples.getFirst().bounds();
        for (int index = 1; index < samples.size(); index++) {
            bounds = bounds.minmax(samples.get(index).bounds());
        }
        return bounds.inflate(0.001);
    }

    private static float worldUnitsToBlocks(float raw) {
        return raw / ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    }

    private static float finiteOrZero(float value) {
        return Float.isFinite(value) ? value : 0.0f;
    }

    private static float finiteOrDefault(float value, float fallback) {
        return Float.isFinite(value) ? value : fallback;
    }

    public record Dimensions(
            float forwardOffsetBlocks,
            float verticalOffsetBlocks,
            float radiusBlocks,
            boolean unitFallback,
            float forwardOffsetRaw,
            float verticalOffsetRaw,
            float radiusRaw) {}

    public record Sphere(Vec3 center, float radiusBlocks) {
        public Sphere {
            radiusBlocks = Math.max(0.0f, radiusBlocks);
        }

        public boolean intersects(AABB box) {
            double dx = axisDistance(center.x, box.minX, box.maxX);
            double dy = axisDistance(center.y, box.minY, box.maxY);
            double dz = axisDistance(center.z, box.minZ, box.maxZ);
            return dx * dx + dy * dy + dz * dz
                    <= (double) radiusBlocks * radiusBlocks;
        }

        public boolean intersects(Sphere other) {
            double radius = radiusBlocks + other.radiusBlocks;
            return center.distanceToSqr(other.center) <= radius * radius;
        }

        public AABB bounds() {
            return new AABB(center, center).inflate(radiusBlocks);
        }

        private static double axisDistance(double value, double minimum, double maximum) {
            if (value < minimum) return minimum - value;
            if (value > maximum) return value - maximum;
            return 0.0;
        }
    }
}
