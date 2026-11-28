package dev.capsulearena.movement;

/**
 * Explicit spatial adapter between the original's 60 Hz world domain and Minecraft.
 *
 * <p>The source coefficients and the {@code velocity = velocity * 0.6 + input}
 * recurrence remain literal.  Only the world-unit-to-block scale is an engine
 * adaptation. Version 2 uses 40 source world units per block on every axis.
 * Velocity/input carriers use blocks per MC tick, but the runtime executes
 * three native recurrence steps and sums their displacement. The former
 * 20-update direct-move oracle did not validate actual ridden travel.</p>
 */
public final class ArenaMovementSpatialAdapter {
    public static final String ID =
            "source-world-60hz-to-minecraft-20tps-play-scale-v2";
    public static final float SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK = 40.0f;
    public static final float SOURCE_UPDATES_PER_SECOND = 60.0f;
    public static final float MINECRAFT_TICKS_PER_SECOND = 20.0f;
    public static final float SOURCE_UPDATES_PER_MINECRAFT_TICK =
            SOURCE_UPDATES_PER_SECOND / MINECRAFT_TICKS_PER_SECOND;

    private ArenaMovementSpatialAdapter() {}

    /** Convert one source-frame directional input to the 20 TPS integrator. */
    public static float inputPerMinecraftTick(float sourceUnitsPerFrame) {
        return sourceUnitsPerFrame * SOURCE_UPDATES_PER_MINECRAFT_TICK
                / SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    }

    /** Recover the source-frame magnitude used by movement animation playback. */
    public static float sourceUnitsPerFrame(double minecraftBlocksPerTick) {
        return (float) minecraftBlocksPerTick
                * SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK
                / SOURCE_UPDATES_PER_MINECRAFT_TICK;
    }
}
