package dev.capsulearena.battle;

/** Explicit Minecraft survival policy, not a native original repair/economy rule. */
public final class WorldMechRules {
    public static final float REPAIR_FRACTION = 0.1f;
    public static float repairedHealth(float health, float maximum) {
        if (!Float.isFinite(health) || !Float.isFinite(maximum) || maximum <= 0
                || health <= 0 || health >= maximum) return health;
        return Math.min(maximum, health + maximum * REPAIR_FRACTION);
    }
    private WorldMechRules() {}
}
