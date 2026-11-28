package dev.capsulearena.client.render;

/** One MC primary-action adapter for the current model's original absolute
 * BEAD70 writer. Source external animation entry and OBS PLAYRATE are ordered
 * writers, not two multiplicative factors. Whole native slot/caller clocks
 * remain separately qualified; server combat timing is not changed here. */
public final class SourceModelPlaybackState {
    private float rate = 1, externalRate = Float.NaN;
    private long actionEpoch = Long.MIN_VALUE, commands;
    private boolean obsOverride;
    public record Snapshot(float rate,float externalRate,long actionEpoch,long commands,boolean obsOverride) { }
    public Snapshot snapshot() { return new Snapshot(rate, externalRate, actionEpoch, commands, obsOverride); }
    public void restore(Snapshot value) {
        if(value==null)throw new IllegalArgumentException("live model rate state required");
        rate=value.rate();externalRate=value.externalRate();actionEpoch=value.actionEpoch();
        commands=value.commands();obsOverride=value.obsOverride();
    }
    /** A new control1 call writes rate even when the value equals the last
     * external command. It does not create another animation/OBS epoch. */
    public void reenterExternal(float value) {
        externalRate=value;rate=value;obsOverride=false;
    }
    public float rate() { return rate; }
    /** A primary native action clock supplies its currently effective rate;
     * this sample is not another OBS command or a multiplicative speed. */
    public void sampleClockRate(float value) { rate=value; }
    /** An unchanged external value is not a new writer every render frame. */
    public void enterOrUpdateExternal(long epoch, float value) {
        if (actionEpoch != epoch || Float.floatToRawIntBits(externalRate) != Float.floatToRawIntBits(value)) {
            actionEpoch = epoch;
            externalRate = value;
            rate = value;
            obsOverride = false;
        }
    }
    /** BEAD70 is a literal scalar store, including signed zero/NaN payloads.
     * The source corpus is positive; no extra clamp or weapon-rate product. */
    public void program(float value) {
        rate = value;
        obsOverride = true;
        commands++;
    }
}
