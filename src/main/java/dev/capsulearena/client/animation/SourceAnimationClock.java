package dev.capsulearena.client.animation;
/** Minecraft presentation-clock adapter. A stalled frame must not erase elapsed action time. */
public final class SourceAnimationClock {
    private SourceAnimationClock() {}
    public static float elapsedTicks(float previous,float current) {
        if(!Float.isFinite(previous)||!Float.isFinite(current))throw new IllegalArgumentException("nonfinite animation clock");
        if(previous<0)return 0;
        return Math.max(0,current-previous);
    }

    /** BF27B0 control1 preserves time on a same ANI even if its loop byte changes. */
    public static boolean requiresRestart(boolean explicitActionStart, boolean sameClip,
                                          boolean currentLooping, boolean nextLooping) {
        return SourceModelSlotPlayback.restartRequired(explicitActionStart, sameClip);
    }

    /** AttackFSM recovery is not a second HurtInit while movement owns the
     * same reaction pose. A new hit sequence must still restart frame zero. */
    public static boolean preservesReactionTail(boolean previousHitReaction,
                                                boolean currentIdle,
                                                int previousHitSequence,
                                                int currentHitSequence,
                                                boolean sameReactionPose) {
        return previousHitReaction && currentIdle && sameReactionPose
                && previousHitSequence >= 0 && previousHitSequence == currentHitSequence;
    }
}
