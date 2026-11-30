package dev.capsulearena.combat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Optional;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/** Source projectile shape dispatch: CMissile scene ray versus dynamic-target box; actor volumes are separate. */
public final class SourceProjectileCollision {
    private static final double CONTACT_EPSILON = 1.0E-7;
    private SourceProjectileCollision() {}

    /** 6504A0 uses BFA4C0/BFA900 rays for static OBB/mesh carriers, BF9640
     * sphere-vs-swept-box only for dynamic target spheres. Voxel blocks model
     * the static carrier; using the dynamic box here invents floor impacts. */
    public static HitResult getMissileHitResult(Level level,Entity projectile,Vec3 velocity,
            float sourceWidthRaw,float sourceHeightRaw,Predicate<Entity> filter) {
        return getMissileHitResult(level,projectile,velocity,sourceWidthRaw,sourceHeightRaw,filter,null);
    }

    public static HitResult getMissileHitResult(Level level,Entity projectile,Vec3 velocity,
            float sourceWidthRaw,float sourceHeightRaw,Predicate<Entity> filter,
            Function<Entity, SourceMeleeCollision.Sphere> targetSphereProvider) {
        Vec3 start=projectile.position(),end=start.add(velocity);
        HitResult block=getBlockHitResult(level,projectile,start,end,new CrossSection(0,0,0,0,0));
        Vec3 clipped=block.getType()==HitResult.Type.MISS?end:block.getLocation();
        EntityHitResult target=getEntityHitResult(level,projectile,start,clipped,velocity,sourceWidthRaw,sourceHeightRaw,filter,targetSphereProvider);
        return target!=null?target:block;
    }

    /**
     * Clips both block VoxelShapes and entity AABBs after a Minkowski expansion
     * by the source box cross-section. Simultaneous voxel-face entries retain a
     * combined edge/corner manifold normal instead of collapsing to one
     * Minecraft {@link Direction}. The original uses oriented source collision
     * shapes and arbitrary scene triangles; Minecraft VoxelShapes remain the
     * declared cross-engine carrier, so original-client absolute and non-voxel
     * slope tolerances remain differential metrics.
     */
    public static HitResult getHitResult(
            Level level, Entity projectile, Vec3 velocity,
            float sourceWidthRaw, float sourceHeightRaw,
            Predicate<Entity> filter) {
        return getHitResult(level, projectile, velocity,
                sourceWidthRaw, sourceHeightRaw, 0.0f, filter);
    }

    public static HitResult getHitResult(
            Level level, Entity projectile, Vec3 velocity,
            float sourceWidthRaw, float sourceHeightRaw,
            float sourceBlockRadiusRaw, Predicate<Entity> filter) {
        return getHitResult(level, projectile, velocity,
                sourceWidthRaw, sourceHeightRaw, sourceBlockRadiusRaw, filter, null);
    }

    public static HitResult getHitResult(
            Level level, Entity projectile, Vec3 velocity,
            float sourceWidthRaw, float sourceHeightRaw,
            float sourceBlockRadiusRaw, Predicate<Entity> filter,
            Function<Entity, SourceMeleeCollision.Sphere> targetSphereProvider) {
        Vec3 start = projectile.position();
        Vec3 unclippedEnd = start.add(velocity);
        CrossSection section = crossSection(
                velocity, sourceWidthRaw, sourceHeightRaw);
        CrossSection blockSection = sourceBlockRadiusRaw > 0.0f
                ? sphericalCrossSection(sourceBlockRadiusRaw) : section;
        HitResult blockHit = getBlockHitResult(
                level, projectile, start, unclippedEnd, blockSection);
        Vec3 end = blockHit.getType() == HitResult.Type.MISS
                ? unclippedEnd : blockHit.getLocation();
        EntityHitResult entityHit = getEntityHitResult(
                level, projectile, start, end, velocity,
                sourceWidthRaw, sourceHeightRaw, filter, targetSphereProvider);
        return entityHit != null ? entityHit : blockHit;
    }

    public static BlockHitResult getBlockHitResult(
            Level level, Entity projectile, Vec3 start, Vec3 end,
            CrossSection section) {
        AABB broadPhase = new AABB(start, end).inflate(
                section.xExtent(), section.yExtent(), section.zExtent());
        CollisionContext context = CollisionContext.of(projectile);
        double nearestT = Double.POSITIVE_INFINITY;
        int nearestNormalUnion = 0;
        int nearestNormalIntersection = 0;
        BlockPos nearestBlock = null;

        int minX = Mth.floor(broadPhase.minX);
        int minY = Mth.floor(broadPhase.minY);
        int minZ = Mth.floor(broadPhase.minZ);
        int maxX = Mth.floor(broadPhase.maxX);
        int maxY = Mth.floor(broadPhase.maxY);
        int maxZ = Mth.floor(broadPhase.maxZ);
        Vec3 movement = end.subtract(start);
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos blockPos = new BlockPos(x, y, z);
                    VoxelShape shape = level.getBlockState(blockPos)
                            .getCollisionShape(level, blockPos, context);
                    if (shape.isEmpty()) continue;
                    for (AABB localBox : shape.toAabbs()) {
                        AABB expanded = localBox.move(blockPos).inflate(
                                section.xExtent(), section.yExtent(),
                                section.zExtent());
                        SlabContact contact = clipExpandedBox(
                                start, movement, expanded,section.xExtent()==0 && section.yExtent()==0 && section.zExtent()==0);
                        if (contact == null) continue;
                        if (contact.time() + CONTACT_EPSILON < nearestT) {
                            nearestT = contact.time();
                            nearestNormalUnion = contact.normalMask();
                            nearestNormalIntersection = contact.normalMask();
                            nearestBlock = blockPos;
                        } else if (Math.abs(contact.time() - nearestT)
                                <= CONTACT_EPSILON) {
                            nearestNormalUnion |= contact.normalMask();
                            nearestNormalIntersection &= contact.normalMask();
                        }
                    }
                }
            }
        }
        if (nearestBlock == null || !Double.isFinite(nearestT)) {
            Direction missDirection = Direction.getNearest(
                    movement.lengthSqr() > 1.0E-12
                            ? movement.scale(-1.0) : new Vec3(0.0, 1.0, 0.0));
            return BlockHitResult.miss(end, missDirection, BlockPos.containing(end));
        }
        int nearestNormalMask = nearestNormalIntersection != 0
                ? nearestNormalIntersection : nearestNormalUnion;
        Vec3 normal = normalForMask(nearestNormalMask);
        Direction primary = Direction.getNearest(normal);
        Vec3 location = start.add(movement.scale(
                Math.clamp(nearestT, 0.0, 1.0)));
        return new SourceBlockHitResult(
                location, primary, nearestBlock, nearestT <= 0.0,
                normal, Integer.bitCount(nearestNormalMask));
    }

    public static EntityHitResult getEntityHitResult(
            Level level, Entity projectile, Vec3 start, Vec3 end, Vec3 velocity,
            float sourceWidthRaw, float sourceHeightRaw,
            Predicate<Entity> filter) {
        return getEntityHitResult(level, projectile, start, end, velocity,
                sourceWidthRaw, sourceHeightRaw, filter, null);
    }

    public static EntityHitResult getEntityHitResult(
            Level level, Entity projectile, Vec3 start, Vec3 end, Vec3 velocity,
            float sourceWidthRaw, float sourceHeightRaw,
            Predicate<Entity> filter,
            Function<Entity, SourceMeleeCollision.Sphere> targetSphereProvider) {
        CrossSection section = crossSection(
                velocity, sourceWidthRaw, sourceHeightRaw);
        double spherePad = targetSphereProvider != null
                ? SourceMeleeCollision.MAX_CURRENT_TARGET_SPHERE_RADIUS_BLOCKS : 0.0;
        AABB broadPhase = new AABB(start, end).inflate(
                section.xExtent() + spherePad,
                section.yExtent() + spherePad,
                section.zExtent() + spherePad);
        double nearest = Double.MAX_VALUE;
        Entity nearestEntity = null;
        Vec3 nearestPoint = null;
        for (Entity candidate : level.getEntities(projectile, broadPhase, filter)) {
            AABB expanded = candidate.getBoundingBox().inflate(
                    section.xExtent(), section.yExtent(), section.zExtent());
            Optional<Vec3> boxHit = expanded.clip(start, end);
            Vec3 point = boxHit.isPresent() ? boxHit.get()
                    : (expanded.contains(start) ? start : null);
            if (targetSphereProvider != null) {
                SourceMeleeCollision.Sphere sphere = targetSphereProvider.apply(candidate);
                if (sphere != null && sphere.radiusBlocks() > 0.0f) {
                    Optional<Vec3> sphereHit = clipSweptCrossSectionAgainstSphere(
                            start, end, velocity, sourceWidthRaw, sourceHeightRaw, sphere);
                    if (sphereHit.isPresent()) {
                        Vec3 sPoint = sphereHit.get();
                        if (point == null || start.distanceToSqr(sPoint) < start.distanceToSqr(point)) {
                            point = sPoint;
                        }
                    }
                }
            }
            if (point == null) continue;
            double distance = start.distanceToSqr(point);
            if (distance < nearest) {
                nearest = distance;
                nearestEntity = candidate;
                nearestPoint = point;
            }
        }
        return nearestEntity != null
                ? new EntityHitResult(nearestEntity, nearestPoint) : null;
    }

    /** Clips a swept projectile cross-section against a target unit's scene sphere (0x00BF9640). */
    public static Optional<Vec3> clipSweptCrossSectionAgainstSphere(
            Vec3 start, Vec3 end, Vec3 velocity,
            float sourceWidthRaw, float sourceHeightRaw,
            SourceMeleeCollision.Sphere sphere) {
        if (sphere == null || sphere.radiusBlocks() <= 0.0f) return Optional.empty();
        CrossSection section = crossSection(velocity, sourceWidthRaw, sourceHeightRaw);
        SourceRangedAimRuntime.Vec3 hit = SourceRangedAimRuntime.clipSweptCrossSectionAgainstSphere(
                new SourceRangedAimRuntime.Vec3(start.x, start.y, start.z),
                new SourceRangedAimRuntime.Vec3(end.x, end.y, end.z),
                velocity == null ? null : new SourceRangedAimRuntime.Vec3(velocity.x, velocity.y, velocity.z),
                section.halfWidth(), section.halfHeight(),
                new SourceRangedAimRuntime.Vec3(sphere.center().x, sphere.center().y, sphere.center().z),
                sphere.radiusBlocks());
        return hit == null ? Optional.empty() : Optional.of(new Vec3(hit.x(), hit.y(), hit.z()));
    }

    public static CrossSection crossSection(
            Vec3 direction, float sourceWidthRaw, float sourceHeightRaw) {
        double halfWidth = ArenaCombatSpatialAdapter
                .toMinecraftProjectileCollisionHalfExtent(sourceWidthRaw);
        double halfHeight = ArenaCombatSpatialAdapter
                .toMinecraftProjectileCollisionHalfExtent(sourceHeightRaw);
        Vec3 forward = direction != null && direction.lengthSqr() > 1.0E-12
                ? direction.normalize() : new Vec3(0.0, 0.0, 1.0);
        Vec3 referenceUp = Math.abs(forward.y) < 0.999
                ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
        Vec3 right = referenceUp.cross(forward).normalize();
        Vec3 up = forward.cross(right).normalize();
        return new CrossSection(
                Math.abs(right.x) * halfWidth + Math.abs(up.x) * halfHeight,
                Math.abs(right.y) * halfWidth + Math.abs(up.y) * halfHeight,
                Math.abs(right.z) * halfWidth + Math.abs(up.z) * halfHeight,
                halfWidth, halfHeight);
    }

    /** CFang scene contact uses the actor collision sphere rather than its OBB. */
    public static CrossSection sphericalCrossSection(float sourceRadiusRaw) {
        double radius = sourceRadiusRaw
                * ArenaCombatSpatialAdapter.SOURCE_RANGE_RAW_TO_BLOCKS;
        return new CrossSection(radius, radius, radius, radius, radius);
    }

    public record CrossSection(double xExtent, double yExtent, double zExtent,
                               double halfWidth, double halfHeight) {}

    /**
     * Explicit Minecraft initial-penetration adapter. A source actor may start
     * with its sphere slightly below a voxel floor. Separate from the union of
     * expanded shapes before sweeping; internal tile seams are not new impacts.
     * This changes neither source sphere size nor real contact/attack budgets.
     */
    public static Vec3 separateInitialBlockOverlap(Level level, Entity projectile,
                                                   Vec3 start, CrossSection section) {
        AABB search = new AABB(start, start).inflate(
                section.xExtent(), section.yExtent(), section.zExtent());
        List<AABB> boxes = new ArrayList<>();
        CollisionContext context = CollisionContext.of(projectile);
        for (BlockPos pos : BlockPos.betweenClosed(Mth.floor(search.minX), Mth.floor(search.minY),
                Mth.floor(search.minZ), Mth.floor(search.maxX), Mth.floor(search.maxY), Mth.floor(search.maxZ))) {
            for (AABB box : level.getBlockState(pos).getCollisionShape(level, pos, context).toAabbs()) {
                boxes.add(box.move(pos).inflate(section.xExtent(), section.yExtent(), section.zExtent()));
            }
        }
        Vec3 separated = separateInitialOverlap(start, boxes);
        // Only repair local overlap, not teleport through an enclosing solid.
        double limit = Math.max(section.xExtent(), Math.max(section.yExtent(), section.zExtent())) + 1.0;
        return separated.distanceToSqr(start) <= limit * limit ? separated : start;
    }

    public static Vec3 separateInitialOverlap(Vec3 start, List<AABB> boxes) {
        if (boxes.stream().noneMatch(box -> strictlyInside(start, box))) return start;
        double[] origin = {start.x, start.y, start.z};
        double bestDistance = Double.POSITIVE_INFINITY;
        int bestAxis = -1;
        double bestSign = 0.0;
        for (int axis = 0; axis < 3; axis++) {
            double low = origin[axis], high = origin[axis];
            boolean extended;
            do {
                extended = false;
                for (AABB box : boxes) {
                    double[] minimum = {box.minX, box.minY, box.minZ};
                    double[] maximum = {box.maxX, box.maxY, box.maxZ};
                    boolean onRay = true;
                    for (int other = 0; other < 3; other++) {
                        if (other != axis && (origin[other] <= minimum[other] + CONTACT_EPSILON
                                || origin[other] >= maximum[other] - CONTACT_EPSILON)) onRay = false;
                    }
                    if (!onRay || maximum[axis] < low - CONTACT_EPSILON
                            || minimum[axis] > high + CONTACT_EPSILON) continue;
                    double nextLow = Math.min(low, minimum[axis]);
                    double nextHigh = Math.max(high, maximum[axis]);
                    extended |= nextLow < low || nextHigh > high;
                    low = nextLow;
                    high = nextHigh;
                }
            } while (extended);
            double negative = origin[axis] - low, positive = high - origin[axis];
            double distance = Math.min(negative, positive);
            if (distance < bestDistance) {
                bestDistance = distance;
                bestAxis = axis;
                bestSign = negative < positive ? -1.0 : 1.0;
            }
        }
        if (bestAxis < 0 || !Double.isFinite(bestDistance)) return start;
        double[] resolved = origin.clone();
        resolved[bestAxis] += bestSign * (bestDistance + CONTACT_EPSILON * 4);
        return new Vec3(resolved[0], resolved[1], resolved[2]);
    }

    private static boolean strictlyInside(Vec3 point, AABB box) {
        return point.x > box.minX + CONTACT_EPSILON && point.x < box.maxX - CONTACT_EPSILON
                && point.y > box.minY + CONTACT_EPSILON && point.y < box.maxY - CONTACT_EPSILON
                && point.z > box.minZ + CONTACT_EPSILON && point.z < box.maxZ - CONTACT_EPSILON;
    }

    private static SlabContact clipExpandedBox(
            Vec3 start, Vec3 movement, AABB box,boolean rayExit) {
        double[] origin = {start.x, start.y, start.z};
        double[] delta = {movement.x, movement.y, movement.z};
        double[] minimum = {box.minX, box.minY, box.minZ};
        double[] maximum = {box.maxX, box.maxY, box.maxZ};
        Direction[] negative = {Direction.WEST, Direction.DOWN, Direction.NORTH};
        Direction[] positive = {Direction.EAST, Direction.UP, Direction.SOUTH};
        double[] near = new double[3];
        double[] far = {Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY};
        double enter = Double.NEGATIVE_INFINITY;
        double exit = Double.POSITIVE_INFINITY;
        int[] nearMasks = new int[3];
        int[] farMasks = new int[3];
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(delta[axis]) <= 1.0E-12) {
                if (origin[axis] < minimum[axis]
                        || origin[axis] > maximum[axis]) return null;
                near[axis] = Double.NEGATIVE_INFINITY;
                continue;
            }
            double nearValue;
            double farValue;
            Direction nearDirection;
            if (delta[axis] > 0.0) {
                nearValue = (minimum[axis] - origin[axis]) / delta[axis];
                farValue = (maximum[axis] - origin[axis]) / delta[axis];
                nearDirection = negative[axis];
            } else {
                nearValue = (maximum[axis] - origin[axis]) / delta[axis];
                farValue = (minimum[axis] - origin[axis]) / delta[axis];
                nearDirection = positive[axis];
            }
            near[axis] = nearValue;
            far[axis] = farValue;
            nearMasks[axis] = 1 << nearDirection.ordinal();
            farMasks[axis] = 1 << nearDirection.getOpposite().ordinal();
            enter = Math.max(enter, nearValue);
            exit = Math.min(exit, farValue);
        }
        if (enter - CONTACT_EPSILON > exit
                || exit < -CONTACT_EPSILON
                || enter > 1.0 + CONTACT_EPSILON) return null;
        if (enter < 0.0) {
            if(rayExit) {
                // BFA4C0 chooses the positive exit when the ray begins inside.
                if(exit>1.0+CONTACT_EPSILON)return null;
                int mask=0;for(int axis=0;axis<3;axis++)if(Math.abs(far[axis]-exit)<=CONTACT_EPSILON)mask|=farMasks[axis];
                return mask!=0?new SlabContact(Math.max(0,exit),mask):null;
            }
            Direction outward = Direction.getNearest(
                    movement.lengthSqr() > 1.0E-12
                            ? movement.scale(-1.0) : new Vec3(0.0, 1.0, 0.0));
            return new SlabContact(0.0, 1 << outward.ordinal());
        }
        int mask = 0;
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(near[axis] - enter) <= CONTACT_EPSILON) {
                mask |= nearMasks[axis];
            }
        }
        return mask != 0 ? new SlabContact(enter, mask) : null;
    }

    private static Vec3 normalForMask(int mask) {
        Vec3 sum = Vec3.ZERO;
        for (Direction direction : Direction.values()) {
            if ((mask & (1 << direction.ordinal())) == 0) continue;
            sum = sum.add(
                    direction.getStepX(), direction.getStepY(), direction.getStepZ());
        }
        return sum.lengthSqr() > 1.0E-12
                ? sum.normalize() : new Vec3(0.0, 1.0, 0.0);
    }

    private record SlabContact(double time, int normalMask) {}
}
