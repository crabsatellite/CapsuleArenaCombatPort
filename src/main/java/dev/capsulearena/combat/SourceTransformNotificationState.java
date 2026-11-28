package dev.capsulearena.combat;

/**
 * CUnit6892A0 case1D/6D84B0 replay state, NOT an R-input state machine.
 * Native-POD witness: transform-notify-runs/e00a0877-de41-4422-adca-ee537da9115f.
 * The model clock and server bank are independently owned by the caller.
 */
public final class SourceTransformNotificationState {
    public enum Intent { NONE, DIRECT_SWAP, AUTOMATIC_MOVE, REPLAY_REQUEST }
    public record Message(int mode, boolean targetMatchesPair, boolean automatic, boolean replay) {
        public static Message network(String pairedTarget, String target, boolean automatic) {
            boolean matches = pairedTarget != null && pairedTarget.equals(target);
            return new Message(matches ? 1 : 2, matches, automatic, false);
        }
    }
    private int mode;
    private boolean deferred;
    public int mode() { return mode; }
    public boolean deferred() { return deferred; }
    public void clear() { mode = 0; deferred = false; }
    public void started() { mode = 3; }
    public void released() { mode = 0; }
    public void restore(int mode, boolean deferred) {
        if (mode < 0 || mode > 3) throw new IllegalArgumentException("invalid native transform mode");
        this.mode = mode;this.deferred = deferred;
    }
    public Intent receive(Message message, boolean hasAlternate, SourceUnitHurtState status) {
        if (message.mode() == 2) { mode = 2; return Intent.NONE; }
        if (!hasAlternate) return Intent.NONE;
        if (deferred) {
            if (!message.replay()) return Intent.NONE;
            mode = 1;deferred = false;
            return Intent.REPLAY_REQUEST;
        }
        if (message.targetMatchesPair()) mode = message.mode();
        if (!message.automatic()) return Intent.NONE;
        if (status == SourceUnitHurtState.RESPAWN) { mode = 0; return Intent.DIRECT_SWAP; }
        if (status == SourceUnitHurtState.SPECIAL || status == SourceUnitHurtState.SPECIAL_HURT) {
            deferred = true;return Intent.NONE;
        }
        return Intent.AUTOMATIC_MOVE;
    }
    /** Native NORMAL first constructs a zero-mode/zero-target/automatic0 replay.
     * It does not resend the last network target or silently bypass6D8B90. */
    public Intent normalTransition(boolean hasAlternate, SourceUnitHurtState previous) {
        if (!deferred || previous == SourceUnitHurtState.NORMAL) return Intent.NONE;
        return receive(new Message(0, false, false, true), hasAlternate, previous);
    }
}
