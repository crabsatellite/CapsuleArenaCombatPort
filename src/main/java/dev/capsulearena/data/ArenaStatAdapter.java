package dev.capsulearena.data;

/**
 * Explicit linear adapter for the shared original HP/damage unit.
 *
 * <p>Minecraft's built-in MAX_HEALTH attribute is capped at 1024. The largest
 * playable unit in the pinned client table has 21,100 source HP. Multiplying
 * both HP and weapon damage by 0.04 preserves every HP/damage ratio while
 * fitting the complete current-client roster below the engine cap (844 HP).
 * Attack and defense are dimensionless source formula inputs and are not scaled.</p>
 *
 * <p>This adapter is source-consumed but not yet runtime-verified against an
 * original-client damage trace; that differential remains a parity gate.</p>
 */
public final class ArenaStatAdapter {
    public static final float SOURCE_HP_DAMAGE_TO_MC = 0.04f;
    public static final float MINECRAFT_MAX_HEALTH = 1024.0f;
    public static final int CURRENT_CLIENT_MAX_SOURCE_HP = 21_100;

    private ArenaStatAdapter() {}

    public static float toMinecraftHealth(int sourceHp) {
        if (sourceHp <= 0) {
            throw new IllegalArgumentException("sourceHp must be positive");
        }
        float adapted = sourceHp * SOURCE_HP_DAMAGE_TO_MC;
        if (adapted > MINECRAFT_MAX_HEALTH) {
            throw new IllegalArgumentException("adapted HP exceeds Minecraft MAX_HEALTH: " + adapted);
        }
        return adapted;
    }

    public static float toMinecraftDamage(int sourceDamage) {
        if (sourceDamage < 0) {
            throw new IllegalArgumentException("sourceDamage must be non-negative");
        }
        return sourceDamage * SOURCE_HP_DAMAGE_TO_MC;
    }

    /** Recover an integer source packet value from this adapter's own output. */
    public static int toSourceDamage(float minecraftDamage) {
        if (!Float.isFinite(minecraftDamage) || minecraftDamage < 0.0f) {
            throw new IllegalArgumentException("minecraftDamage must be finite and non-negative");
        }
        int sourceDamage = Math.round(minecraftDamage / SOURCE_HP_DAMAGE_TO_MC);
        if (Math.abs(toMinecraftDamage(sourceDamage) - minecraftDamage) > 0.0001f) {
            throw new IllegalArgumentException(
                    "damage is not on the declared source adapter lattice: " + minecraftDamage);
        }
        return sourceDamage;
    }
}
