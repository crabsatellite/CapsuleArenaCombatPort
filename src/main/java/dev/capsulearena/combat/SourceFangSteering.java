package dev.capsulearena.combat;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.Map;

/** Hash-pinned current-client CFangFSM First/Find angular integrators. */
public final class SourceFangSteering {
    public static final double DEFAULT_FIND_ADD_ANGLE_DEGREES = 2.0;
    public static final double DEFAULT_FIND_MAX_ANGLE_DEGREES = 60.0;
    public static final double DEFAULT_MISS_ANGLE_DEGREES = 160.0;
    public static final double DEFAULT_HOMING_START_ANGLE_DEGREES = 10.0;
    public static final double DEFAULT_FIRST_ADD_ANGLE_DEGREES = 0.2;
    public static final double DEFAULT_FIRST_MAX_ANGLE_DEGREES = 5.0;
    public static final double DEFAULT_TURN_ADD_ANGLE_DEGREES = 35.0;
    public static final int MISS_ARM_DISTANCE_RAW = 500;
    public static final int DELAY_SECOND_DISTANCE_RAW = 100;
    public static final int TURN_WAYPOINT_HEIGHT_RAW = 200;
    public static final int FORWARD_WAYPOINT_DISTANCE_RAW = 400;
    public static final int TURN_DURATION_UPDATES = 60;
    public static final double FANG_INDEX_DELAY_YAW_DEGREES = 6.0;
    public static final double TURN_APPROACH_ADD_ANGLE_DEGREES = 5.0;
    public static final int TARGET_WAYPOINT_OFFSET_RAW = 10;

    private SourceFangSteering() {}

    public static Profile fromInitializerParameters(Map<String, Double> parameters) {
        Map<String, Double> source = parameters != null ? parameters : Map.of();
        return new Profile(
                radians(source.getOrDefault(
                        "SetFirstAddAngle", DEFAULT_FIRST_ADD_ANGLE_DEGREES)),
                radians(source.getOrDefault(
                        "SetFirstMaxAngle", DEFAULT_FIRST_MAX_ANGLE_DEGREES)),
                radians(source.getOrDefault(
                        "SetFindAddAngle", DEFAULT_FIND_ADD_ANGLE_DEGREES)),
                radians(source.getOrDefault(
                        "SetFindMaxAngle", DEFAULT_FIND_MAX_ANGLE_DEGREES)),
                radians(DEFAULT_MISS_ANGLE_DEGREES),
                radians(DEFAULT_HOMING_START_ANGLE_DEGREES),
                radians(source.getOrDefault(
                        "SetTurnAddAngle", DEFAULT_TURN_ADD_ANGLE_DEGREES)));
    }

    public static Step firstStep(Vec3 currentDirection, Vec3 targetDelta,
                                 double currentTurnRadians, Profile profile,
                                 boolean missArmed) {
        if (profile.firstAddAngleRadians() == 0.0)
            return new Step(currentDirection, currentTurnRadians, 0.0, false);
        return angularStep(currentDirection, targetDelta, currentTurnRadians,
                profile.firstAddAngleRadians(), profile.firstMaxAngleRadians(),
                profile.homingStartAngleRadians(), profile.missAngleRadians(),
                missArmed, true);
    }

    public static Step findStep(Vec3 currentDirection, Vec3 targetDelta,
                                double currentTurnRadians, Profile profile) {
        if (profile.findAddAngleRadians() == 0.0)
            return new Step(currentDirection, currentTurnRadians, 0.0, false);
        return angularStep(currentDirection, targetDelta, currentTurnRadians,
                profile.findAddAngleRadians(), profile.findMaxAngleRadians(),
                profile.homingStartAngleRadians(), profile.missAngleRadians(),
                false, false);
    }

    /**
     * Minecraft waypoint adapter for the source Turn state.
     *
     * <p>The source accumulation rate is exact.  Selection of a voxel-world
     * waypoint remains separately declared because the original target mesh
     * and Minecraft collision volumes are not isomorphic.</p>
     */
    public static Vec3 turnWaypointStep(
            Vec3 currentDirection, Vec3 waypointDelta, Profile profile) {
        return rotateToward(currentDirection, waypointDelta,
                profile.turnAddAngleRadians());
    }

    public static Vec3 turnApproachStep(Vec3 currentDirection, Vec3 waypointDelta) {
        return rotateToward(currentDirection, waypointDelta,
                radians(TURN_APPROACH_ADD_ANGLE_DEGREES));
    }

    public static Vec3 turnOrbitStep(
            Vec3 currentDirection, Vec3 waypointDelta, double orbitRadians) {
        return rotateToward(currentDirection, waypointDelta, Math.max(0.0, orbitRadians));
    }

    /** 486Bxx rotates by accumulated +F98, not min(angle-to-waypoint,+F98).
     * Below +F8C it subtracts +F9C and does not call BF51D0. Above the
     * threshold the reflected secondary is minus cross(current,desired). */
    public static Approach turnApproach(Vec3 currentDirection, Vec3 waypointDelta,
                                         double accumulatedRadians, Profile profile) {
        var c=new SourceRangedAimRuntime.Vec3(currentDirection.x,currentDirection.y,currentDirection.z);
        var d=waypointDelta==null?null:new SourceRangedAimRuntime.Vec3(waypointDelta.x,waypointDelta.y,waypointDelta.z);
        var result=SourceFangOrientation.approach(c,d,accumulatedRadians,profile.homingStartAngleRadians(),radians(TURN_APPROACH_ADD_ANGLE_DEGREES));
        var f=result.forward();var u=result.secondary();
        return new Approach(new Vec3(f.x(),f.y(),f.z()),u==null?null:new Vec3(u.x(),u.y(),u.z()),result.accumulatedRadians());
    }

    public static Vec3 rotateYawPerSourceUpdate(Vec3 direction, int fangIndex) {
        // 00486560 +FB5: clear Y before normalization even for FangID zero.
        Vec3 input=direction==null?Vec3.ZERO:direction;
        var f=SourceFangOrientation.delay(new SourceRangedAimRuntime.Vec3(input.x,input.y,input.z),fangIndex).forward();
        return new Vec3(f.x(),f.y(),f.z());
    }

    /** 004867A0 tests +FB0 before decrementing it; a zero timer still owns the transition update. */
    public static boolean turnTransitionDue(int remainingUpdates) {return remainingUpdates<=0;}

    private static Vec3 rotateToward(
            Vec3 currentDirection, Vec3 targetDelta, double angleRadians) {
        Vec3 current = normalizedOr(currentDirection, new Vec3(0.0, 0.0, 1.0));
        if (targetDelta == null || targetDelta.lengthSqr() <= 1.0E-12
                || angleRadians <= 0.0) return current;
        Vec3 desired = targetDelta.normalize();
        double dot = Mth.clamp(current.dot(desired), -1.0, 1.0);
        double targetAngle = Math.acos(dot);
        if (targetAngle <= angleRadians) return desired;
        Vec3 axis = current.cross(desired);
        if (axis.lengthSqr() <= 1.0E-12) {
            Vec3 reference = Math.abs(current.y) < 0.999
                    ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
            axis = reference.subtract(current.scale(reference.dot(current)));
        }
        Vec3 unitAxis = axis.normalize();
        double cos = Math.cos(angleRadians);
        double sin = Math.sin(angleRadians);
        return normalizedOr(current.scale(cos)
                .add(unitAxis.cross(current).scale(sin))
                .add(unitAxis.scale(unitAxis.dot(current) * (1.0 - cos))), current);
    }

    private static Step angularStep(
            Vec3 currentDirection, Vec3 targetDelta, double currentTurnRadians,
            double addAngleRadians, double maxAngleRadians,
            double homingStartAngleRadians, double missAngleRadians,
            boolean missArmed, boolean allowMissDetach) {
        if (targetDelta == null || targetDelta.lengthSqr() <= 1.0E-12) {
            return new Step(normalizedOr(currentDirection,
                    new Vec3(0.0, 0.0, 1.0)), currentTurnRadians, 0.0, false);
        }
        Vec3 current = normalizedOr(currentDirection, new Vec3(0.0, 0.0, 1.0));
        Vec3 desired = targetDelta.normalize();
        double dot = Mth.clamp(current.dot(desired), -1.0, 1.0);
        double targetAngle = Math.acos(dot);
        if (targetAngle <= homingStartAngleRadians) {
            // 0x004870CA / 0x004872A0: subtract only; no clamp or rotation.
            return new Step(current, currentTurnRadians - addAngleRadians,
                    targetAngle, false);
        }
        double nextTurn = Math.max(0.0,
                Math.min(maxAngleRadians, currentTurnRadians + addAngleRadians));
        boolean detach = allowMissDetach && missArmed && missAngleRadians != 0.0
                && targetAngle < missAngleRadians && nextTurn == maxAngleRadians;
        if (nextTurn <= 0.0) {
            return new Step(current, nextTurn, targetAngle, detach, true);
        }
        Vec3 axis = current.cross(desired);
        if (axis.lengthSqr() <= 1.0E-12) {
            if (dot >= 0.0) return new Step(current, nextTurn, targetAngle, detach, true);
            Vec3 reference = Math.abs(current.y) < 0.999
                    ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
            axis = reference.subtract(current.scale(reference.dot(current)));
        }
        Vec3 unitAxis = axis.normalize();
        double cos = Math.cos(nextTurn);
        double sin = Math.sin(nextTurn);
        Vec3 rotated = current.scale(cos)
                .add(unitAxis.cross(current).scale(sin))
                .add(unitAxis.scale(unitAxis.dot(current) * (1.0 - cos)));
        return new Step(normalizedOr(rotated, current), nextTurn, targetAngle, detach, true);
    }

    public static float minecraftMissArmDistance() {
        return ArenaCombatSpatialAdapter.toMinecraftRange(MISS_ARM_DISTANCE_RAW);
    }

    private static Vec3 normalizedOr(Vec3 value, Vec3 fallback) {
        return value != null && value.lengthSqr() > 1.0E-12
                ? value.normalize() : fallback;
    }

    private static double radians(double degrees) {
        if (!Double.isFinite(degrees) || degrees < 0.0) {
            throw new IllegalArgumentException("source fang angle must be finite and non-negative");
        }
        return degrees * (Math.PI / 180.0);
    }

    public record Profile(
            double firstAddAngleRadians,
            double firstMaxAngleRadians,
            double findAddAngleRadians,
            double findMaxAngleRadians,
            double missAngleRadians,
            double homingStartAngleRadians,
            double turnAddAngleRadians) {}

    public record Step(Vec3 direction, double turnRadians,
                       double targetAngleRadians, boolean detachTarget, boolean writesBasis) {
        public Step(Vec3 direction, double turnRadians, double targetAngleRadians, boolean detachTarget) {
            this(direction, turnRadians, targetAngleRadians, detachTarget, false);
        }
    }
    public record Approach(Vec3 direction, Vec3 secondary, double accumulatedRadians) {}

    public enum State {
        FIRST(0),
        FORWARD(1),
        DELAY(2),
        TURN(3),
        FIND(4),
        TERMINAL_NOOP(5);

        private final int sourceIndex;

        State(int sourceIndex) {
            this.sourceIndex = sourceIndex;
        }

        public int sourceIndex() {
            return sourceIndex;
        }

        public static State fromSourceIndex(int sourceIndex) {
            for (State value : values()) {
                if (value.sourceIndex == sourceIndex) return value;
            }
            return FIRST;
        }
    }
}
