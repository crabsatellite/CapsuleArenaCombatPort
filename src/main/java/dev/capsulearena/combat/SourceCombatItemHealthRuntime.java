package dev.capsulearena.combat;

import dev.capsulearena.data.ArenaStatAdapter;

/** Current BattleServer 0x004BFC30 combat-item HP recovery arithmetic. */
public final class SourceCombatItemHealthRuntime {
    public static final int MAX_SERVER_PARTICIPANTS = 12;

    private SourceCombatItemHealthRuntime() {}

    public static Recovery resolve(float minecraftMaximumHealth,
                                   int recoveryPercentRaw) {
        if (!Float.isFinite(minecraftMaximumHealth)
                || minecraftMaximumHealth <= 0.0f
                || recoveryPercentRaw < 0) {
            throw new IllegalArgumentException("invalid item recovery input");
        }
        int sourceMaximum = Math.max(1, Math.round(
                minecraftMaximumHealth / ArenaStatAdapter.SOURCE_HP_DAMAGE_TO_MC));
        int sourceRecovery = (int) Math.rint(
                (double) recoveryPercentRaw * sourceMaximum * 0.01d);
        return new Recovery(
                sourceMaximum, recoveryPercentRaw, sourceRecovery,
                ArenaStatAdapter.toMinecraftDamage(sourceRecovery));
    }

    public record Recovery(int sourceMaximumHealth,
                           int recoveryPercentRaw,
                           int sourceRecovery,
                           float minecraftRecovery) {}
}
