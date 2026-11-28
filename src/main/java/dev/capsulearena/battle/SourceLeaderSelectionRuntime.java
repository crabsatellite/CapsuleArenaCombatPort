package dev.capsulearena.battle;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.IntSupplier;

/** Current BattleServer 4A0FB0, not fair/uniform team selection. Native sums and
 * prefixes wrap WORD; prefix >= rand % sum is intentional (not >).
 * Explicit source slot, bank index and weight keep dead/invalid-bank fallbacks
 * distinct. Initial weights are 1000 at 4A0E90. Live weight redistribution is
 * NOT inferred from the presently unbound 4A2100 procedure. */
public final class SourceLeaderSelectionRuntime {
    public record Candidate(int slot, UUID pilot, int team, int activeBank, int weight,
                            long hp, long fullHp) {
        public Candidate {
            if (slot < 0 || slot >= 12 || pilot == null || team < 1 || team > 2
                    || activeBank < 0 || activeBank > 255 || weight < 0 || weight > 65535
                    || hp < 0 || hp > 0xffff_ffffL || fullHp <= 0 || fullHp > 0xffff_ffffL)
                throw new IllegalArgumentException("explicit source leader candidate required");
        }
        boolean liveBank() { return activeBank < 4 && hp > 0; }
    }
    public record Choice(UUID pilot, long hp, boolean healed, boolean usedDeadFallback) {}
    private SourceLeaderSelectionRuntime() {}

    public static Choice select(List<Candidate> rows, int team, int countByte, UUID outgoing,
                                IntSupplier sourceRand) {
        if (rows == null || sourceRand == null || team < 1 || team > 2 || countByte < 0 || countByte > 255
                || rows.stream().map(Candidate::slot).distinct().count() != rows.size()
                || rows.stream().map(Candidate::pilot).distinct().count() != rows.size())
            throw new IllegalArgumentException("invalid native selection domain");
        if (countByte == 0) return null;
        var ordered = rows.stream().sorted(Comparator.comparingInt(Candidate::slot))
                .filter(c -> c.team() == team).toList();
        // Single-member branch does not exclude outgoing, and may select a dead
        // valid bank; it never heals/resurrects that dead bank.
        if (countByte == 1) return ordered.stream().filter(c -> c.activeBank() < 4)
                .findFirst().map(c -> choice(c, false)).orElse(null);
        ordered = ordered.stream().filter(c -> !c.pilot().equals(outgoing)).toList();
        int alive = 0, all = 0;
        for (var c : ordered) {
            all = (all + c.weight()) & 65535;
            if (c.liveBank()) alive = (alive + c.weight()) & 65535;
        }
        boolean fallback = alive == 0;
        int sum = fallback ? all : alive;
        int threshold = 0;
        if (sum > 0) {
            int raw = sourceRand.getAsInt();
            if (raw < 0 || raw > 32767) throw new IllegalArgumentException("not VC rand uint15");
            threshold = raw % sum;
        }
        int prefix = 0;
        for (var c : ordered) {
            if (!fallback && !c.liveBank()) continue;
            // In the fallback loop even invalid banks contribute to prefix
            // BEFORE their index is rejected. Do not pre-filter those rows.
            prefix = (prefix + c.weight()) & 65535;
            if (prefix >= threshold && c.activeBank() < 4) return choice(c, fallback);
        }
        return null; // native retains old ID when no candidate commits
    }
    private static Choice choice(Candidate c, boolean fallback) {
        boolean heal = c.hp() > 0;
        // x87 uint32 fullHP * double .5 -> trunc; uint32 add then unsigned clamp.
        long hp = heal ? Math.min(c.fullHp(), (c.hp() + c.fullHp() / 2) & 0xffff_ffffL) : c.hp();
        return new Choice(c.pilot(), hp, heal, fallback);
    }
}
