package dev.capsulearena.combat;

import com.google.gson.Gson;

/** Atomic MC model-start receipt, not an original packet or a second form commit.
 * The native TransformInit ChangeAni/control0 parameters are latched before the
 * server can clear its transient progress envelope. A late-join snapshot is a
 * baseline, never a new command. All identities resolve against the shipped
 * source profile; no opposite-bank or same-filename substitution is permitted. */
public record SourceFormPresentationCommand(int schemaVersion, long sequence,
        long sourceStart, String source, String target, String carrier,
        String action, String model, String animation, float initialRate,
        int visualSlot, int attackSequence, int itemSequence, boolean automatic) {
    private static final Gson JSON = new Gson();

    public SourceFormPresentationCommand {
        var profile = SourceTransformActionTimeline.get(source, target, action);
        if (schemaVersion != 1 || sequence <= 0 || sourceStart < 0 || profile == null
                || !profile.target().equals(target) || !profile.carrier().equals(carrier)
                || !profile.model().equals(model) || !profile.animation().equals(animation)
                || !Float.isFinite(initialRate) || initialRate <= 0
                || visualSlot < 0 || visualSlot > 3)
            throw new IllegalArgumentException("invalid exact form presentation command");
    }

    public static SourceFormPresentationCommand create(long sequence, long sourceStart,
            SourceTransformActionTimeline.Profile profile, float rate, int slot,
            int attackSequence, int itemSequence, boolean automatic) {
        return new SourceFormPresentationCommand(1, sequence, sourceStart, profile.source(),
                profile.target(), profile.carrier(), profile.action(), profile.model(),
                profile.animation(), rate, slot, attackSequence, itemSequence, automatic);
    }

    public String encode() { return JSON.toJson(this); }
    public static SourceFormPresentationCommand decode(String encoded) {
        return encoded == null || encoded.isBlank() ? null
                : JSON.fromJson(encoded, SourceFormPresentationCommand.class);
    }
    public SourceAutoFormPresentation.Envelope envelope() {
        return new SourceAutoFormPresentation.Envelope(sequence, sourceStart,
                SourceTransformActionTimeline.get(source, target, action), initialRate);
    }
    /** Manual R starts from IDLE. A later admitted attack/item may replace it;
     * an old attack's return to IDLE is not a new model owner. Automatic
     * interruption retains its existing, separately audited lifecycle policy. */
    public boolean replacedBy(int currentAttackSequence, int currentItemSequence, boolean activeAttack) {
        return !automatic && (activeAttack && attackSequence != currentAttackSequence
                || itemSequence != currentItemSequence);
    }
}
