package dev.capsulearena.combat;

import dev.capsulearena.movement.ArenaMovementSpatialAdapter;
import net.minecraft.world.phys.Vec3;

/**
 * Feature 33 (0x21) victim status: the struck unit is dragged toward its
 * attacker. 0x6CD800 computes the command at 0x6CDDCC before it records the
 * timed status, and posts it to the victim as message 0x1E. The victim's
 * MoveFSM then runs SuperBoost (init 0x6DD010, update 0x6D8860), re-aiming at
 * the attacker each update, while jump state 7 (0x6D4980) carries the
 * vertical part.
 */
public final class SourceStatusPull {
    public static final int FEATURE = 33;
    /** Distance kept from the attacker, in source units. */
    static final double STOP_DISTANCE_RAW = 50.0;
    static final double STEP_RAW = 30.0;
    /** A victim whose scene sphere radius reaches this moves in half steps for a fixed 50 units. */
    static final double LARGE_RADIUS_RAW = 54.0;
    static final double LARGE_STEP_RAW = 15.0;
    static final double LARGE_REMAINING_RAW = 50.0;

    private SourceStatusPull() {}

    /** Message 0x1E: step and remaining count in source units/updates, the
     * unit direction toward the attacker, and the attacker and weapon ids. */
    public record Command(double stepRaw, double count, Vec3 direction, int attackerId, int delay, int weaponId) {}

    public static Command compute(Vec3 attacker, Vec3 victim, double victimSphereRadiusRaw,
                                  int attackerId, int weaponId) {
        Vec3 delta = attacker.subtract(victim);
        double distanceRaw = delta.length() * ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        double remaining = Math.max(distanceRaw - STOP_DISTANCE_RAW, 0.0);
        double step = STEP_RAW;
        if (victimSphereRadiusRaw >= LARGE_RADIUS_RAW) {
            step = LARGE_STEP_RAW;
            remaining = LARGE_REMAINING_RAW;
        }
        return new Command(step, remaining / step, direction(attacker, victim), attackerId, 0, weaponId);
    }

    /** 0xCA3268 normalise; a coincident attacker gives no direction. */
    public static Vec3 direction(Vec3 attacker, Vec3 victim) {
        Vec3 delta = attacker.subtract(victim);
        double length = delta.length();
        return length > 1.0e-9 ? delta.scale(1.0 / length) : Vec3.ZERO;
    }

    /** One source update's displacement in blocks for a source step. */
    public static Vec3 stepBlocks(Vec3 direction, double stepRaw) {
        return direction.scale(stepRaw / ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK);
    }
}
