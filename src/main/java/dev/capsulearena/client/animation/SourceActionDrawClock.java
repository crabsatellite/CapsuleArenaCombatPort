package dev.capsulearena.client.animation;

import java.util.Objects;
import dev.capsulearena.combat.SourceActionTiming;
import dev.capsulearena.combat.SourceOwnerAxisMotionCursor;

/** MC draw adapter for an already admitted, replicated single-action clock.
 * It does not advance movement or reconstruct native raw model slots/SQT.
 * Delayed first draws consume the source age; partial rollover in one epoch
 * cannot rewind it. A new action/form/ANI has its own epoch. */
public final class SourceActionDrawClock {
    public record Epoch(String form, int sequence, String animation) {
        public Epoch {
            Objects.requireNonNull(form);
            Objects.requireNonNull(animation);
        }
    }
    public record Sample(double sourceUpdates, float frame, float rate) { }
    private Epoch epoch;
    private double updates;
    private float frame;
    private float rate = 1.0f;
    private double rateUpdates;
    private int writerSerial;

    public Sample sample(Epoch next, SourceActionTiming.Plan plan, int replicatedUpdates, float partialTick) {
        Objects.requireNonNull(next);
        Objects.requireNonNull(plan);
        if (replicatedUpdates < 0 || !Float.isFinite(partialTick) || partialTick < 0 || partialTick > 1)
            throw new IllegalArgumentException("invalid replicated single-action draw clock");
        if (!next.equals(epoch)) {
            epoch = next;
            updates = 0;
        }
        updates = Math.max(updates, Math.min(plan.terminalSourceUpdate(),
                SourceActionTiming.clientDrawSourceUpdates(replicatedUpdates, partialTick)));
        return new Sample(updates, plan.delayedFrameAtSourceUpdates(updates), plan.delayedRateAtSourceUpdates(updates));
    }

    /** Draw from the authoritative raw-slot snapshot. Reconstructing a plan
     * from source update zero would retime all history after a control-1
     * same-ANI rate write. The writer serial is retained as command evidence;
     * it deliberately does not create a new frame epoch. */
    public Sample sampleAuthoritative(
            Epoch next,
            SourceActionTiming.Profile profile,
            int inclusiveFrames,
            SourceOwnerAxisMotionCursor.Snapshot snapshot,
            float partialTick) {
        Objects.requireNonNull(next);
        Objects.requireNonNull(profile);
        Objects.requireNonNull(snapshot);
        if (inclusiveFrames <= 0 || !Float.isFinite(partialTick)
                || partialTick < 0.0f || partialTick > 1.0f) {
            throw new IllegalArgumentException("invalid authoritative raw playback snapshot");
        }
        if (!next.equals(epoch)) {
            epoch = next;
            updates = snapshot.sourceUpdate();
            frame = snapshot.frame();
            rate = snapshot.rate();
            rateUpdates = snapshot.sourceUpdate();
            writerSerial = snapshot.writerSerial();
        }
        var projection = SourceOwnerAxisMotionCursor.project(profile, inclusiveFrames,
                snapshot, partialTick * 3.0);
        updates = Math.max(updates, projection.sourceUpdates());
        frame = Math.max(frame, projection.frame());
        if (projection.sourceUpdates() >= rateUpdates
                && snapshot.writerSerial() >= writerSerial) {
            rate = projection.rate();
            rateUpdates = projection.sourceUpdates();
        }
        writerSerial = Math.max(writerSerial, snapshot.writerSerial());
        return new Sample(updates, frame, rate);
    }

    public int writerSerial() { return writerSerial; }
    public void clear() {
        epoch = null;
        updates = 0;
        frame = 0;
        rate = 1.0f;
        rateUpdates = 0;
        writerSerial = 0;
    }
    /** Confirmed MC local prediction may be ahead of its first server snapshot.
     * This preserves presentation continuity only; it is not native prediction. */
    public static float presentationFrame(float current, float sampled, boolean preservePrediction) {
        if (!Float.isFinite(current) || !Float.isFinite(sampled) || current < 0 || sampled < 0)
            throw new IllegalArgumentException("invalid source/predicted frame");
        return preservePrediction ? Math.max(current, sampled) : sampled;
    }
}
