package dev.capsulearena.combat;

import net.minecraft.world.phys.Vec3;

/** Pure CFunnelFSM waypoint and six-berth geometry helpers. */
public final class SourceFunnelMotion {
    private SourceFunnelMotion() {}

    /**
     * 0064165E loads float32 +31E/+25B, multiplies/adds in x87, then stores
     * float32 CFunnel+9EC once at setup. Do not truncate the decompiler's
     * incorrectly inferred int or round the product before adding +9F0=100.
     */
    public static float orbitRadiusRaw(float targetExtentRaw, float targetScaleRaw) {
        return (float) ((double) targetExtentRaw * targetScaleRaw + 100.0);
    }

    /** 0x0063F800: signed horizontal components and nonnegative world-Y, normalized. */
    public static Vec3 randomDirection(int xRoll, int yRoll, int zRoll) {
        return new Vec3((1000 - xRoll % 2000) / 1000.0,
                (yRoll % 1000) / 1000.0,
                (1000 - zRoll % 2000) / 1000.0).normalize();
    }

    public static Vec3 planWaypoint(Vec3 current, Vec3 target, int waypointCount,
                                    double unitsPerBlock, double radiusRaw,
                                    Vec3 randomDirection) {
        return planWaypoint(current, target, waypointCount, unitsPerBlock)
                .add(randomDirection.scale(radiusRaw / unitsPerBlock));
    }

    /** 0x00648000 flag +262==1 excludes the target-centred +9EC sphere. */
    public static Vec3 outsideTargetSphere(Vec3 proposed, Vec3 target, double radiusBlocks) {
        Vec3 offset = proposed.subtract(target);
        double distance = offset.length();
        if (distance >= radiusBlocks || distance <= 1.0E-9) return proposed;
        return target.add(offset.scale(radiusBlocks / distance));
    }

    /**
     * Source {@code 0x0063F800}: distances above 300 are split into a half first
     * leg, then {@code distance/(4-waypointCount)} for later legs.
     */
    public static Vec3 planWaypoint(
            Vec3 current, Vec3 target, int waypointCount, double unitsPerBlock) {
        Vec3 delta = target.subtract(current);
        double distanceBlocks = delta.length();
        if (distanceBlocks <= 1.0E-9) return target;
        double distanceRaw = distanceBlocks * unitsPerBlock;
        double segmentRaw = distanceRaw;
        if (distanceRaw > SourceFunnelActorProfile.WAYPOINT_SPLIT_DISTANCE_RAW) {
            int divisor = 4 - waypointCount;
            if (divisor > 0) {
                segmentRaw = waypointCount == 0
                        ? distanceRaw * 0.5 : distanceRaw / divisor;
            }
        }
        return current.add(delta.normalize().scale(segmentRaw / unitsPerBlock));
    }

    /**
     * Source Ready state {@code 0x006486E0} six-ID berth geometry.
     *
     * <p>The function gets the bound actor scene object through
     * {@code 0x00C6AD80}, reads one basis vector at {@code +0x54/+0x58/+0x5C},
     * and uses that same vector for every ID. IDs 0/1 use +/-150; 2/3 use
     * +/-125 plus 30 on world Y; 4/5 use +/-100 plus 20 on world Y. The former
     * Minecraft split between owner-right and owner-forward axes was not in
     * the source.</p>
     */
    public static Vec3 readyBerth(
            Vec3 parentPosition, Vec3 actorSceneAxis,
            int funnelId, double unitsPerBlock) {
        Vec3 axis;
        if (actorSceneAxis.lengthSqr() <= 1.0E-9) {
            axis = new Vec3(0.0, 0.0, 1.0);
        } else {
            // ZOA scene bases are unit vectors. Normalize the Minecraft carrier
            // once so accumulated entity-motion error cannot change berth size.
            axis = actorSceneAxis.normalize();
        }
        return switch (Math.floorMod(funnelId, 6)) {
            case 0 -> parentPosition.add(axis.scale(150.0 / unitsPerBlock));
            case 1 -> parentPosition.add(axis.scale(-150.0 / unitsPerBlock));
            case 2 -> parentPosition.add(axis.scale(125.0 / unitsPerBlock))
                    .add(0.0, 30.0 / unitsPerBlock, 0.0);
            case 3 -> parentPosition.add(axis.scale(-125.0 / unitsPerBlock))
                    .add(0.0, 30.0 / unitsPerBlock, 0.0);
            case 4 -> parentPosition.add(axis.scale(100.0 / unitsPerBlock))
                    .add(0.0, 20.0 / unitsPerBlock, 0.0);
            default -> parentPosition.add(axis.scale(-100.0 / unitsPerBlock))
                    .add(0.0, 20.0 / unitsPerBlock, 0.0);
        };
    }
}
