package dev.combatcontent.kernel;

import java.util.Objects;

/**
 * Pure neutral shield capacity owner. Preview does not mutate; commit adopts
 * only a bounded result, leaving host HP/admission ownership outside the
 * kernel. The kernel has no wall clock or renderer side effects.
 */
public final class ShieldState {
    public record Profile(int capacity, int absorptionRatePercent,
                          int recoveryPerStep) {
        public Profile {
            if (capacity < 0 || absorptionRatePercent < 0
                    || absorptionRatePercent > 100 || recoveryPerStep < 0
                    || capacity == 0 && recoveryPerStep != 0) {
                throw new IllegalArgumentException("invalid neutral shield profile");
            }
        }
    }

    private final Profile profile;
    private int remaining;

    public ShieldState(Profile profile) {
        this.profile = Objects.requireNonNull(profile);
        remaining = profile.capacity();
    }

    public Profile profile() { return profile; }
    public int remaining() { return remaining; }

    public IntegerShieldSplit.Result preview(int incomingDamage) {
        if (incomingDamage < 0) throw new IllegalArgumentException("incoming damage must be non-negative");
        int requested = (int)(((long)incomingDamage * profile.absorptionRatePercent()) / 100L);
        int healthShare = incomingDamage - requested;
        return IntegerShieldSplit.resolve(incomingDamage, remaining, requested,
                healthShare, profile.absorptionRatePercent());
    }

    public void commit(IntegerShieldSplit.Result result) {
        Objects.requireNonNull(result);
        if (result.remainingShield() < 0 || result.remainingShield() > profile.capacity()
                || result.effectiveRatePercent() != profile.absorptionRatePercent()) {
            throw new IllegalArgumentException("shield result does not belong to this profile");
        }
        remaining = result.remainingShield();
    }

    public void recoverOneStep() {
        remaining = Math.min(profile.capacity(), remaining + profile.recoveryPerStep());
    }
}
