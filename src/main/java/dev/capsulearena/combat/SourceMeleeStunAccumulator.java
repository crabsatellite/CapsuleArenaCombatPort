package dev.capsulearena.combat;

/**
 * Target-side stun accumulator used by the current server's common damage
 * route (the same strict {@code >999} promotion used by recovered function
 * {@code 0x0047C240}). The retained class/NBT name is historical compatibility:
 * the native route is shared by ordinary unit weapons, actor damage, and
 * equipped-item weapon contacts, not only melee. An attacker combo window is
 * unrelated; this value belongs to the victim and survives across producers
 * until it reaches knockdown or the unit is explicitly reset.
 */
public final class SourceMeleeStunAccumulator {
    public static final int KNOCKDOWN_THRESHOLD_RAW = 1_000;

    private SourceMeleeStunAccumulator() {}

    public static Resolution apply(int accumulatedRaw, int resolvedStunRaw) {
        var result = dev.combatcontent.kernel.ThresholdAccumulator.apply(
                accumulatedRaw, resolvedStunRaw, KNOCKDOWN_THRESHOLD_RAW);
        return new Resolution(result.previous(), result.applied(), result.next(), result.crossed());
    }

    public record Resolution(int previousRaw, int appliedRaw, int nextRaw,
                             boolean knockdown) {}
}
