package dev.capsulearena.combat;

import java.util.Objects;

/**
 * Raw CModel playback identity.  This is intentionally narrower than
 * {@link SourceCombatEpoch}: logical combo/token changes can occur while
 * BF27B0 control-1 retains the already-bound raw ANI, action name and clock.
 */
public final class SourceCombatPlaybackEpoch {
    public record Command(
            String state,
            int slot,
            String token,
            String animation,
            String sourceModel,
            String sourceAction,
            int inclusiveFrames) {
        public Command {
            Objects.requireNonNull(state);
            Objects.requireNonNull(token);
            Objects.requireNonNull(animation);
            Objects.requireNonNull(sourceModel);
            Objects.requireNonNull(sourceAction);
            if (inclusiveFrames < 0)
                throw new IllegalArgumentException("negative source playback frame domain");
        }
    }

    private SourceCombatPlaybackEpoch() {}

    public static boolean changes(Command previous, Command current,
                                  boolean reactionReentered) {
        return reactionReentered || previous == null || !previous.equals(current);
    }

    /** RangeInit's fresh control0 play is real even when an intermediate Idle
     * snapshot coalesces away. The existing generation excludes control1 rate
     * writes;foreign/unowned clocks must not manufacture a playback restart. */
    public static boolean freshOrdinaryRangePlay(AttackState state,boolean rawClockOwned,
                                                 int previousGeneration,int currentGeneration){
        return state==AttackState.RANGE_ATTACK&&rawClockOwned
                &&previousGeneration!=currentGeneration;
    }
}
