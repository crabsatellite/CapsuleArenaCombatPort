package dev.capsulearena.combat;

import dev.capsulearena.movement.SourceMovementProfile;

/**
 * Current-client ordinary-melee lock and tracking math.
 *
 * <p>The authenticated call chain is:
 * {@code CUnitAttackFSM::MeleeTrackingInit 0x00697360},
 * {@code MeleeTrackingUpdate 0x00697600}, and the movement-state update
 * {@code 0x006D9280}.  The attack FSM turns toward the selected target by at
 * most 15 degrees per 60 Hz update, substitutes {@code 0.95} when weapon
 * {@code +0x228} is zero, and writes
 * {@code quickStepCoefficient / 60 / 2.5000002 * factor} to the movement FSM.
 * The movement FSM then applies {@code velocity = velocity * 0.6 + forward * input}
 * in its next update. Every helper here is one source update; the server runs one
 * per update, and the client predicts three per Minecraft tick.</p>
 */
public final class SourceMeleeTrackingRuntime {
    /** Normal hostile CUnit 0068D610: body-forward dot >=0, not a guessed cone. */
    public static boolean admitsForwardTarget(double forwardX,double forwardY,double forwardZ,
                                              double deltaX,double deltaY,double deltaZ) {
        double dot=forwardX*deltaX+forwardY*deltaY+forwardZ*deltaZ;
        return Double.isFinite(dot) && dot>=0;
    }
    public static final int SOURCE_UPDATES_PER_MINECRAFT_TICK = 3;
    public static final double SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK = 40.0;
    public static final double COMBAT_RANGE_SOURCE_UNITS_PER_MINECRAFT_BLOCK =
            ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
    public static final double SOURCE_MOVEMENT_DIVISOR = 2.5000002;
    public static final double ACTIVE_VELOCITY_RETAINED = 0.6;
    public static final double COAST_VELOCITY_RETAINED = 0.9;
    public static final float DEFAULT_TRACKING_FACTOR = 0.95f;
    public static final float MAX_TRACKING_FACTOR = 0.95f;
    public static final float MAX_TURN_DEGREES_PER_SOURCE_UPDATE = 15.0f;
    public static final int MINIMUM_TRACKING_SOURCE_UPDATES = 15;
    /** Maximum targets admitted in one melee pulse (0x006B2126). */
    public static final int MAX_TARGETS_PER_PULSE = 12;
    /** 0x00691268 initializes best camera dot at -100.0 (0x00E2F340). */
    public static final double SOURCE_LOCK_INITIAL_MIN_DOT = -100.0;

    private SourceMeleeTrackingRuntime() {}

    /** Weapon+0x7A value 1 takes the direct-melee branch at 0x00692953. */
    public static boolean usesTracking(WeaponSourceProfile profile) {
        return profile != null
                && usesTracking(profile.rangeTypeRaw(), profile.extraAttackTypeRaw());
    }

    public static boolean usesTracking(int rangeTypeRaw, int extraAttackTypeRaw) {
        return rangeTypeRaw == 1 && extraAttackTypeRaw != 1;
    }

    /** The per-update coast for a terrain coast type; normal ground keeps exactly 0.9. */
    public static double coastFactor(dev.capsulearena.movement.FrictionModel.TerrainType coast) {
        return coast == dev.capsulearena.movement.FrictionModel.TerrainType.NORMAL
                ? COAST_VELOCITY_RETAINED : coast.getSourceFriction();
    }

    /** Weapon+0x228: zero means 0.95, otherwise clamp to [0, 0.95]. */
    public static float resolveTrackingFactor(float raw) {
        if (raw == 0.0f) return DEFAULT_TRACKING_FACTOR;
        if (!Float.isFinite(raw)) return 0.0f;
        return Math.clamp(raw, 0.0f, MAX_TRACKING_FACTOR);
    }

    /** CUnit+0xB48 multiplied by the weapon tracking factor. */
    public static double sourceInputPerUpdate(SourceMovementProfile movement,
                                              WeaponSourceProfile weapon) {
        if (movement == null || weapon == null) return 0.0;
        return sourceInputPerUpdate(
                movement.quickStepCoefficientRaw(), weapon.meleeTrackingFactorRaw());
    }

    public static double sourceInputPerUpdate(int quickStepCoefficientRaw,
                                              float trackingFactorRaw) {
        return Math.max(0, quickStepCoefficientRaw)
                / 60.0
                / SOURCE_MOVEMENT_DIVISOR
                * resolveTrackingFactor(trackingFactorRaw);
    }

    /** Literal source sight carrier adapted through the existing combat-range scale. */
    public static double acquisitionRangeBlocks(int sightRaw) {
        return acquisitionRangeBlocks(sightRaw, 0.0f);
    }

    /** CUnit protected Sight plus the source-ordered CUnit+0xD54 addition. */
    public static double acquisitionRangeBlocks(int sightRaw, float sightAdditionRaw) {
        if (!Float.isFinite(sightAdditionRaw)) return 0.0;
        return Math.max(0.0, sightRaw + sightAdditionRaw)
                / COMBAT_RANGE_SOURCE_UNITS_PER_MINECRAFT_BLOCK;
    }

    /** Normalize an angle difference to [-180, 180). */
    public static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360.0f;
        if (wrapped >= 180.0f) wrapped -= 360.0f;
        if (wrapped < -180.0f) wrapped += 360.0f;
        return wrapped;
    }

    /** Apply the source 15-degree turn clamp for the requested 60 Hz samples. */
    public static float turnToward(float currentYaw, float targetYaw, int sourceUpdates) {
        float result = currentYaw;
        for (int sample = 0; sample < Math.max(0, sourceUpdates); sample++) {
            float delta = wrapDegrees(targetYaw - result);
            result += Math.clamp(delta,
                    -MAX_TURN_DEGREES_PER_SOURCE_UPDATE,
                    MAX_TURN_DEGREES_PER_SOURCE_UPDATE);
        }
        return wrapDegrees(result);
    }

    public static float yawToward(Horizontal horizontalOffset) {
        if (horizontalOffset == null || horizontalOffset.lengthSquared() < 1.0E-12) {
            return 0.0f;
        }
        return (float) Math.toDegrees(Math.atan2(-horizontalOffset.x(), horizontalOffset.z()));
    }

    /**
     * Move's tracking update 0x006D9280 for one source update: with a written input
     * (+0x1F0 above zero) {@code velocity * 0.6 + forward * input}, otherwise the coast.
     * Velocity is in source world-units per source update.
     */
    public static Horizontal stepVelocity(Horizontal sourceVelocity, Horizontal forward,
                                          double sourceInput) {
        return stepVelocity(sourceVelocity, forward, sourceInput, COAST_VELOCITY_RETAINED);
    }

    /** {@link #stepVelocity(Horizontal, Horizontal, double)} with the coast 0x6D79F0 takes
     * on the unit's terrain ({@link dev.capsulearena.movement.SourceTerrainCoast}). */
    public static Horizontal stepVelocity(Horizontal sourceVelocity, Horizontal forward,
                                          double sourceInput, double coast) {
        Horizontal velocity = sourceVelocity != null ? sourceVelocity : Horizontal.ZERO;
        if (!(sourceInput > 0.0)) return velocity.scale(coast);
        Horizontal direction = forward != null ? forward : Horizontal.ZERO;
        if (direction.lengthSquared() > 1.0E-12) direction = direction.normalize();
        return velocity.scale(ACTIVE_VELOCITY_RETAINED).add(direction.scale(sourceInput));
    }

    /** One source update's displacement, in Minecraft blocks. */
    public static Horizontal displacementBlocks(Horizontal sourceVelocity) {
        return sourceVelocity.scale(1.0 / SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK);
    }

    /** Convert a Minecraft blocks/tick carrier into a per-source-update velocity. */
    public static Horizontal sourceVelocityFromMinecraft(double velocityX, double velocityZ) {
        return new Horizontal(velocityX, velocityZ)
                .scale(SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK
                        / SOURCE_UPDATES_PER_MINECRAFT_TICK);
    }

    /** MeleeTrackingUpdate's loop height step for one source update: the height
     * difference (+0x960) divided by 20, clamped to 10 source units, in blocks. */
    public static double verticalStepBlocks(double currentY, double targetY) {
        return verticalStepBlocksForDifference(targetY - currentY);
    }

    public static double verticalStepBlocksForDifference(double heightDifference) {
        double sourceDifference = heightDifference * SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        return Math.clamp(sourceDifference / 20.0, -10.0, 10.0)
                / SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    }

    public record Horizontal(double x, double z) {
        public static final Horizontal ZERO = new Horizontal(0.0, 0.0);

        public Horizontal add(Horizontal other) {
            return new Horizontal(x + other.x, z + other.z);
        }

        public Horizontal scale(double scalar) {
            return new Horizontal(x * scalar, z * scalar);
        }

        public double lengthSquared() {
            return x * x + z * z;
        }

        public double length() {
            return Math.sqrt(lengthSquared());
        }

        public Horizontal normalize() {
            double length = length();
            return length > 1.0E-12 ? scale(1.0 / length) : ZERO;
        }
    }

}
