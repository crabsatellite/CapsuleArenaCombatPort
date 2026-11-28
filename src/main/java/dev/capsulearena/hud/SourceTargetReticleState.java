package dev.capsulearena.hud;

/** ABFF00 mode edges and ABF640 target/scale lifecycle on the 60 Hz source clock. */
public final class SourceTargetReticleState {
    private int carrier = Integer.MIN_VALUE;
    private int target = -1;
    private long sourceStep = Long.MIN_VALUE;
    private int updates;
    private ArenaTargetReticlePlan.Mode mode = ArenaTargetReticlePlan.Mode.TRACKED;

    public Snapshot advance(int ownerId, int targetId, boolean acquired, double milliseconds) {
        if (!Double.isFinite(milliseconds)) throw new IllegalArgumentException("nonfinite clock");
        long step = (long) Math.floor(milliseconds * .06 + 1e-7);
        if (carrier != ownerId || step < sourceStep) {
            clear();
            carrier = ownerId;
        }
        var next = acquired ? ArenaTargetReticlePlan.Mode.ACQUIRED
                : ArenaTargetReticlePlan.Mode.TRACKED;
        boolean cue = next != mode && next == ArenaTargetReticlePlan.Mode.ACQUIRED;
        boolean reset = next != mode || (targetId >= 0 && targetId != target);
        if (reset) updates = 0;
        // The native renderer decrements before its first draw. Repeated frames
        // within one source step do not accelerate the animation or replay sound.
        long elapsed = sourceStep == Long.MIN_VALUE ? 1 : Math.max(0, step - sourceStep);
        updates = Math.min(8, updates + (int) Math.min(8, reset ? 1 : elapsed));
        sourceStep = step;
        target = targetId;
        mode = next;
        return new Snapshot(target, mode, ArenaTargetReticlePlan.scaleAfterUpdates(updates), cue);
    }

    public void clear() {
        carrier = Integer.MIN_VALUE;
        target = -1;
        sourceStep = Long.MIN_VALUE;
        updates = 0;
        mode = ArenaTargetReticlePlan.Mode.TRACKED;
    }

    public record Snapshot(int targetId, ArenaTargetReticlePlan.Mode mode, float scale,
                           boolean playAcquiredSound) {}
}
