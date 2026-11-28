package dev.capsulearena.vfx;

/** Mutable CEffect-controlled emitter +208/+209/+20A/+20C/+210/+214.
 * Common descriptors remain immutable; Reset and ForcedRestore restore them. */
public final class SourceEmitterControlState {
    private final boolean initialDestroy, initialReset, initialRespawn;
    private final float initialMinimum, initialMaximum;
    private boolean autoDestroy, autoReset, respawn, timeDecay;
    private float minimum, maximum;
    public SourceEmitterControlState(boolean destroy, boolean reset, boolean respawn, float minimum, float maximum) {
        initialDestroy = destroy; initialReset = reset; initialRespawn = respawn;
        initialMinimum = minimum; initialMaximum = maximum; reset();
    }
    public void setForcedEnd() { timeDecay = true; }
    public void forcedEnd() { autoDestroy = true; autoReset = false; respawn = false; timeDecay = false; }
    /** C3CA70 does not clear +214; automatic Reset preserves pending time decay. */
    public void reset() {
        autoDestroy = initialDestroy; autoReset = initialReset; respawn = initialRespawn;
        minimum = initialMinimum; maximum = initialMaximum;
    }
    public void forcedRestore() { timeDecay = false; reset(); }
    public void advance(float dt) {
        if (!timeDecay) return;
        minimum = decay(minimum, dt); maximum = decay(maximum, dt);
    }
    public static float decay(float value, float dt) {
        if (value > 0) value = (float) ((double) value - 2.0 * dt);
        return value < 0 ? 0 : value;
    }
    public boolean autoDestroy() { return autoDestroy; }
    public boolean autoReset() { return autoReset; }
    public boolean respawn() { return respawn; }
    public boolean timeDecay() { return timeDecay; }
    public float minimum() { return minimum; }
    public float maximum() { return maximum; }
}
