package dev.capsulearena.combat;

import dev.combatcontent.kernel.AngularSteering;
import dev.combatcontent.kernel.Momentum;
import net.minecraft.world.phys.Vec3;

import java.util.Map;

/**
 * Current-client {@code CHomingMissile} angular integrator.
 *
 * <p>The constructor at {@code original client:0x00651EA0} installs the four
 * defaults below. Lua setters {@code 0x0064D940..0x0064D9A0} convert degrees
 * to radians. Each 60 Hz call through {@code 0x0064E3D0} accelerates or
 * decelerates the current turn angle. Rotation occurs only above
 * {@code SetHomingStartAngle}. Once the missile has come within 500 source
 * units, a saturated turn below {@code SetMissAngle} invokes vtable +0x3C,
 * clears the tracked target, and resets remaining range from one CRT rand.</p>
 */
public final class SourceHomingSteering {
    public static final double DEFAULT_ADD_ANGLE_DEGREES = 0.2;
    public static final double DEFAULT_MAX_ANGLE_DEGREES = 5.0;
    public static final double DEFAULT_MISS_ANGLE_DEGREES = 160.0;
    public static final double DEFAULT_HOMING_START_ANGLE_DEGREES = 10.0;
    public static final int MISS_ARM_DISTANCE_RAW = 500;
    // Explicit MC adapter tolerances, not recovered native constants. Vec3's
    // normalization floor is verified against the installed21.1.219sources.
    private static final AngularSteering.Geometry GEOMETRY=new AngularSteering.Geometry(1.0E-12,1.0E-4,.999);

    private SourceHomingSteering() {}

    public static Profile fromInitializerParameters(Map<String, Double> parameters) {
        Map<String, Double> source = parameters != null ? parameters : Map.of();
        return new Profile(
                radians(source.getOrDefault("SetAddAngle", DEFAULT_ADD_ANGLE_DEGREES)),
                radians(source.getOrDefault("SetMaxAngle", DEFAULT_MAX_ANGLE_DEGREES)),
                radians(source.getOrDefault("SetMissAngle", DEFAULT_MISS_ANGLE_DEGREES)),
                radians(source.getOrDefault(
                        "SetHomingStartAngle", DEFAULT_HOMING_START_ANGLE_DEGREES)));
    }

    public static Step step(Vec3 currentDirection, Vec3 targetDelta,
                            double currentTurnRadians, Profile profile) {
        return step(currentDirection, targetDelta, currentTurnRadians, profile, false);
    }

    public static Step step(Vec3 currentDirection, Vec3 targetDelta,
                            double currentTurnRadians, Profile profile,
                            boolean missArmed) {
        if (profile == null) throw new IllegalArgumentException("profile is required");
        var result=AngularSteering.step(vector(currentDirection),vector(targetDelta),currentTurnRadians,profile.definition(),GEOMETRY,missArmed);
        return new Step(minecraft(result.direction()),result.turn(),result.targetAngle(),result.release(),minecraft(result.secondaryAxis()));
    }

    public static float minecraftMissArmDistance() {
        return ArenaCombatSpatialAdapter.toMinecraftRange(MISS_ARM_DISTANCE_RAW);
    }

    private static Momentum.Vector vector(Vec3 value){return value==null?null:new Momentum.Vector(value.x,value.y,value.z);}
    private static Vec3 minecraft(Momentum.Vector value){return value==null?null:new Vec3(value.x(),value.y(),value.z());}

    private static double radians(double degrees) {
        if (!Double.isFinite(degrees) || degrees < 0.0) {
            throw new IllegalArgumentException(
                    "source homing angle must be finite and non-negative");
        }
        return degrees * (Math.PI / 180.0);
    }

    public record Profile(double addAngleRadians, double maxAngleRadians,
                          double missAngleRadians,
                          double homingStartAngleRadians) {
        public AngularSteering.Angles definition(){return new AngularSteering.Angles(addAngleRadians,maxAngleRadians,missAngleRadians,homingStartAngleRadians);}
        public Profile {
            if (!Double.isFinite(addAngleRadians) || addAngleRadians < 0.0
                    || !Double.isFinite(maxAngleRadians) || maxAngleRadians < 0.0
                    || !Double.isFinite(missAngleRadians) || missAngleRadians < 0.0
                    || !Double.isFinite(homingStartAngleRadians)
                    || homingStartAngleRadians < 0.0) {
                throw new IllegalArgumentException(
                        "source homing profile angles must be finite and non-negative");
            }
        }
    }

    public record Step(Vec3 direction, double turnRadians,
                       double targetAngleRadians, boolean detachHoming,Vec3 secondaryAxis) {
        public Step(Vec3 direction,double turnRadians,double targetAngleRadians,boolean detachHoming) {
            this(direction,turnRadians,targetAngleRadians,detachHoming,null);
        }
        public Step(Vec3 direction, double turnRadians, double targetAngleRadians) {
            this(direction, turnRadians, targetAngleRadians, false);
        }
    }
}
