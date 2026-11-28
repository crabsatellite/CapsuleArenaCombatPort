package dev.combatcontent.runtime;

import java.util.function.Supplier;

/** Actor-life state shared by the two stock attack queries. */
public final class ScriptActorAttackProbe {
    public enum Kind { RANGED, MELEE }
    public enum Observation { TARGET_MISSING, BLOCKED, CLEAR }

    private static final int POSITIVE_RECHECK_MS = 2_000;
    private final int[] lastProbe = new int[Kind.values().length];
    private final boolean[] sampled = new boolean[lastProbe.length];
    private boolean clear;

    public boolean check(Kind kind, int target, int now, boolean attackOwnsState,
                         Supplier<Observation> observe) {
        if (target == 0) {
            clear = false;
            return false;
        }
        int channel=kind.ordinal();
        if (attackOwnsState || clear && sampled[channel]
                && Integer.compareUnsigned(now-lastProbe[channel],POSITIVE_RECHECK_MS)<0) {
            return clear;
        }
        Observation result=observe.get();
        if (result!=Observation.TARGET_MISSING) {
            lastProbe[channel]=now;
            sampled[channel]=true;
        }
        clear=result==Observation.CLEAR;
        return clear;
    }
}
