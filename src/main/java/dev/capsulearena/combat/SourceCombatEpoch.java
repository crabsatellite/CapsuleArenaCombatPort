package dev.capsulearena.combat;
import java.util.Objects;
/** ChangeAni invocation identity. A SetAnimationRate update is not a new invocation. */
public final class SourceCombatEpoch {
    public record Command(String state,int combo,int slot,String token,String animation) {
        public Command {Objects.requireNonNull(state);Objects.requireNonNull(token);Objects.requireNonNull(animation);}
    }
    private SourceCombatEpoch(){}
    public static boolean changes(Command previous,Command current,boolean reactionReentered){
        return reactionReentered||!previous.equals(current);
    }
}
