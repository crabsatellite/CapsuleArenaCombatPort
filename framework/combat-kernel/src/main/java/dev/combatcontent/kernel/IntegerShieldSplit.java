package dev.combatcontent.kernel;

/**
 * Pure target-owned shield/health split result. It has no source-game IDs,
 * clocks or Minecraft state; adapters supply the already resolved integer
 * shares and own the surrounding admission transaction.
 */
public final class IntegerShieldSplit {
    public record Result(int incomingDamage, int requestedShieldDamage,
                         int absorbedShieldDamage, int healthDamage,
                         int remainingShield, boolean shieldDepleted,
                         int effectiveRatePercent) {}

    private IntegerShieldSplit() {}

    public static Result resolve(int incomingDamage, int currentShield,
                                 int requestedShieldDamage, int healthShare,
                                 int effectiveRatePercent) {
        requireNonNegative(incomingDamage, "incomingDamage");
        requireNonNegative(currentShield, "currentShield");
        requireNonNegative(requestedShieldDamage, "requestedShieldDamage");
        requireNonNegative(healthShare, "healthShare");
        if (effectiveRatePercent < 0 || effectiveRatePercent > 100) {
            throw new IllegalArgumentException("effectiveRatePercent outside 0..100");
        }
        if (currentShield > requestedShieldDamage) {
            return new Result(incomingDamage, requestedShieldDamage,
                    requestedShieldDamage, healthShare,
                    currentShield - requestedShieldDamage, false,
                    effectiveRatePercent);
        }
        int absorbed = currentShield;
        int health = requestedShieldDamage - currentShield + healthShare;
        return new Result(incomingDamage, requestedShieldDamage, absorbed,
                health, 0, currentShield > 0 && requestedShieldDamage > 0,
                effectiveRatePercent);
    }

    private static void requireNonNegative(int value, String name) {
        if (value < 0) throw new IllegalArgumentException(name + " must be non-negative");
    }
}
