package dev.capsulearena.combat;

/** Active feature bit and the independently accumulated fatal-power field. */
public record SourceFatalAttackPower(boolean active, float accumulatedMultiplier) {
    public static final SourceFatalAttackPower NONE = new SourceFatalAttackPower(false, 0f);

    /** 6CB2B0 adds the signed field from each effect and caps the running result. */
    public SourceFatalAttackPower accumulate(boolean activatesFeature, int rawPower) {
        float next = (float) ((double) rawPower * 0.01f + accumulatedMultiplier);
        return new SourceFatalAttackPower(active || activatesFeature, Math.clamp(next, 0f, 1.75f));
    }

    public float multiplier() {
        return active ? accumulatedMultiplier : 1f;
    }

    public int effectivePercent() {
        return active ? Math.round(accumulatedMultiplier * 100f) : 0;
    }
}
