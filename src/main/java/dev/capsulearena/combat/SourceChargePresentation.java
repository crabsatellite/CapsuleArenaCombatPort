package dev.capsulearena.combat;

import java.util.ArrayList;
import java.util.List;

/**
 * The charge's attached start effect and its status: the Attack FSM's effect
 * list (+0xC84) and applied status (+0xC6C).
 *
 * <p>0x6B6340 attaches a stage's start effect only when the stage names one and
 * none is attached; it then plays the start sound and applies the stage's
 * status (0x693BD0). 0x6B5560 removes an attached effect together with its
 * status (0x6B4690, 0x691690). 0x6B6470 plays a reached stage's one-time effect
 * and sound when the stage names both an effect and its nodes. Each accepted
 * start or reached call is queued as a {@link Cue} for the unit to show.
 */
public final class SourceChargePresentation implements SourceChargeShot.Presentation {
    public enum Kind { START, REACHED }

    public record Cue(Kind kind, SourceChargeWeapons.Stage stage) { }

    private SourceChargeWeapons.Stage attached;
    private final List<Cue> cues = new ArrayList<>();

    @Override public void start(SourceChargeWeapons.Stage stage) {
        if (stage.start().path().isEmpty() || attached != null) return;
        attached = stage;
        cues.add(new Cue(Kind.START, stage));
    }

    @Override public void reached(SourceChargeWeapons.Stage stage) {
        if (stage.reached().path().isEmpty() || stage.reached().nodes().isEmpty()) return;
        cues.add(new Cue(Kind.REACHED, stage));
    }

    /** 0x6B5560, also run by a transform request (0x6D8B90) and Transform's init (0x6DBB90). */
    @Override public void stop() { attached = null; }

    /** The stage whose start effect and status are attached, or null. */
    public SourceChargeWeapons.Stage attached() { return attached; }

    /** The cues queued since the last drain, in call order. */
    public List<Cue> drainCues() {
        var drained = List.copyOf(cues);
        cues.clear();
        return drained;
    }
}
