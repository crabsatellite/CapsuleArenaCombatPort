package dev.capsulearena.combat;

/** One target's CUnitAttackFSM+99C value at its693F00 ->6952F0/6958E0
 * feedback boundary. A later target's RNG must not overwrite this carrier. */
public record SourceAttackFeedback(int randomRaw,float appliedScalar) {
    public SourceAttackFeedback {
        if(randomRaw<0||randomRaw>SourceAttackRandom.RAND_MAX||!Float.isFinite(appliedScalar)||appliedScalar<0)
            throw new IllegalArgumentException("invalid per-target attack feedback carrier");
    }
    public int word(int mode,boolean guard,float targetMultiplier) {
        return SourceHitWord.select(mode,false,guard,false,appliedScalar,targetMultiplier);
    }
}
