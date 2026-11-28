package dev.capsulearena.combat;

import java.util.ArrayList;
import java.util.List;

/** One active raw OBS animation owns its frame, rate, messages and discrete
 * self-model position writes. Rendering does not move the entity; three source
 * updates per simulation tick consume this same live clock.
 *
 * <p>The plan-only constructor is retained for non-runtime callers. Production
 * combat uses the profile constructor so a control-1 same-ANI request can write
 * a new live rate without rebuilding the raw frame/event history.</p> */
public final class SourceOwnerAxisMotionCursor {
    /** A retained model may own the clock instead of this action-local
     * implementation. Reading its completed MODEL receipt must not advance a
     * second animation timer. */
    public interface RawClock {
        Receipt consumeModelReceipt();
        Snapshot snapshot();
        void writeExternalRate(float rate);
        void cancel();
        boolean finished();
    }
    private RawClock retainedRawClock;
    private dev.combatcontent.kernel.SampledActionClock<SourceActionTiming.Control> liveClock;
    public record Snapshot(
            int sourceUpdate,
            float frame,
            float rate,
            float cachedActionRate,
            int stopTarget,
            int stopCounter,
            int writerSerial) {
        public Snapshot {
            if (sourceUpdate < 0
                    || !Float.isFinite(frame) || frame < 0.0f
                    || !Float.isFinite(rate) || rate < 0.0f
                    || !Float.isFinite(cachedActionRate) || cachedActionRate <= 0.0f
                    || stopTarget < 0 || stopTarget > 0xffff
                    || stopCounter < 0 || stopCounter > 0xffff
                    || stopTarget == 0 && stopCounter != 0
                    || writerSerial < 0) {
                throw new IllegalArgumentException("invalid raw playback snapshot");
            }
        }

        public int packedStopState() {
            return (stopTarget << 16) | stopCounter;
        }

        public static Snapshot unpacked(
                int sourceUpdate,
                float frame,
                float rate,
                float cachedActionRate,
                int packedStopState,
                int writerSerial) {
            return new Snapshot(sourceUpdate, frame, rate, cachedActionRate,
                    packedStopState >>> 16, packedStopState & 0xffff, writerSerial);
        }
    }

    public record Projection(double sourceUpdates, float frame, float rate) {
        public Projection {
            if (!Double.isFinite(sourceUpdates) || sourceUpdates < 0.0
                    || !Float.isFinite(frame) || frame < 0.0f
                    || !Float.isFinite(rate) || rate < 0.0f) {
                throw new IllegalArgumentException("invalid raw playback projection");
            }
        }
    }

    public record Receipt(
            int sourceUpdate,
            float previousFrame,
            float frame,
            float rate,
            List<SourceActionTiming.Message> messages,
            List<SourceActionTiming.Motion> motions,
            boolean finished) {
        public Receipt {
            messages = List.copyOf(messages);
            motions = List.copyOf(motions);
        }
    }

    private final SourceActionTiming.Plan plan;
    private final SourceActionTiming.Profile profile;
    private final int inclusiveFrames;
    private int sourceUpdate, nextMessage, nextMotion;
    private int stopTarget, stopCounter, externalWriterSerial;
    private float frame, rate;
    /** C571F0 selected-action cache (+3DC/+408/+434), not C56020's
     * otherwise-unread live-rate snapshot at +464. */
    private float cachedActionRate;
    private boolean cancelled;

    public SourceOwnerAxisMotionCursor(SourceActionTiming.Plan plan) {
        if (plan == null) throw new IllegalArgumentException("missing owner-motion plan");
        this.plan = plan;
        this.profile = null;
        this.inclusiveFrames = plan.frameSourceUpdates().size();
        this.rate = plan.delayedRates().isEmpty() ? 1.0f : plan.delayedRates().getFirst();
        this.cachedActionRate = rate;
    }

    public SourceOwnerAxisMotionCursor(
            SourceActionTiming.Profile profile, int inclusiveFrames, float initialRate) {
        if (profile == null || inclusiveFrames <= 0
                || !Float.isFinite(initialRate) || initialRate <= 0.0f)
            throw new IllegalArgumentException("missing live owner-motion clock");
        this.profile = profile;
        this.inclusiveFrames = inclusiveFrames;
        this.rate = initialRate;
        this.cachedActionRate = initialRate;
        this.plan = null;
        this.liveClock=SourceActionClockAdapter.clock(profile,inclusiveFrames,initialRate);
    }

    public SourceOwnerAxisMotionCursor(SourceActionTiming.Profile profile,int inclusiveFrames,
                                       float initialRate,RawClock retainedRawClock){
        if(profile==null||inclusiveFrames<=0||!Float.isFinite(initialRate)||initialRate<=0)throw new IllegalArgumentException("missing live owner-motion clock");
        this.profile=profile;this.inclusiveFrames=inclusiveFrames;this.rate=this.cachedActionRate=initialRate;this.plan=null;
        this.retainedRawClock=java.util.Objects.requireNonNull(retainedRawClock);
    }

    /** Resume a replicated raw slot without replaying already-consumed controls. */
    public SourceOwnerAxisMotionCursor(
            SourceActionTiming.Profile profile, int inclusiveFrames, Snapshot snapshot) {
        if (profile == null || inclusiveFrames <= 0 || snapshot == null
                || snapshot.frame() > inclusiveFrames - 1.0f) {
            throw new IllegalArgumentException("missing replicated owner-motion clock");
        }
        this.profile = profile;
        this.inclusiveFrames = inclusiveFrames;
        this.plan = null;
        this.liveClock=new dev.combatcontent.kernel.SampledActionClock<>(SourceActionClockAdapter.definition(profile,inclusiveFrames),SourceActionClockAdapter.state(snapshot));
    }

    public List<SourceActionTiming.Motion> advanceMinecraftTick() {
        var result = new ArrayList<SourceActionTiming.Motion>();
        for (var receipt : advanceMinecraftTickReceipts()) result.addAll(receipt.motions());
        return List.copyOf(result);
    }

    public List<Receipt> advanceMinecraftTickReceipts() {
        if (isCancelled()) return List.of();
        var receipts = new ArrayList<Receipt>(3);
        for (int i = 0; i < 3; i++) receipts.add(advanceSourceUpdateReceipt());
        return List.copyOf(receipts);
    }

    public Receipt advanceSourceUpdateReceipt() {
        if (liveClock!=null) return SourceActionClockAdapter.receipt(liveClock.advance());
        if (cancelled) return new Receipt(sourceUpdate, frame, frame, rate,
                List.of(), List.of(), finished());
        if(retainedRawClock!=null)return retainedRawClock.consumeModelReceipt();
        return advancePlannedSourceUpdate();
    }

    private Receipt advancePlannedSourceUpdate() {
        int previousUpdate = sourceUpdate;
        sourceUpdate = Math.min(plan.terminalSourceUpdate(), sourceUpdate + 1);
        var messages = new ArrayList<SourceActionTiming.Message>();
        while (nextMessage < plan.messages().size()
                && plan.messages().get(nextMessage).sourceUpdate() <= sourceUpdate) {
            var message = plan.messages().get(nextMessage++);
            if (message.sourceUpdate() > previousUpdate) messages.add(message);
        }
        var motions = new ArrayList<SourceActionTiming.Motion>();
        while (nextMotion < plan.motions().size()
                && plan.motions().get(nextMotion).sourceUpdate() <= sourceUpdate) {
            var motion = plan.motions().get(nextMotion++);
            if (motion.sourceUpdate() > previousUpdate) motions.add(motion);
        }
        float previous = frame;
        if (!plan.delayedFrames().isEmpty()) {
            frame = plan.delayedFrameAtSourceUpdates(sourceUpdate);
            rate = plan.delayedRateAtSourceUpdates(sourceUpdate);
        }
        return new Receipt(sourceUpdate, previous, frame, rate, messages, motions,
                sourceUpdate >= plan.terminalSourceUpdate());
    }

    /** Reconcile a newer authoritative snapshot without emitting historical
     * motion/messages. A locally-ahead cursor keeps its frame/update, but still
     * adopts a missed external rate writer. */
    public void reconcile(Snapshot snapshot) {
        if (profile == null || snapshot == null) return;
        if(liveClock!=null)liveClock.reconcile(SourceActionClockAdapter.state(snapshot));
    }

    /** Exact draw-only projection from a completed server source update.
     * Controls are dispatched after each whole advance, matching C59700; the
     * remaining fractional interval interpolates between two completed raw
     * frames and never dispatches a partial control early. */
    public static Projection project(
            SourceActionTiming.Profile profile,
            int inclusiveFrames,
            Snapshot snapshot,
            double additionalSourceUpdates) {
        if (profile == null || inclusiveFrames <= 0 || snapshot == null
                || snapshot.frame() > inclusiveFrames - 1.0f
                || !Double.isFinite(additionalSourceUpdates)
                || additionalSourceUpdates < 0.0) {
            throw new IllegalArgumentException("invalid raw playback projection input");
        }
        var projected=dev.combatcontent.kernel.SampledActionClock.project(SourceActionClockAdapter.definition(profile,inclusiveFrames),SourceActionClockAdapter.state(snapshot),additionalSourceUpdates);
        return new Projection(projected.steps(),projected.frame(),projected.rate());
    }

    /** C571F0 first lets BF2980/BF27B0 write the retained raw-slot rate, then
     * writes the same requested rate into the selected action-entry cache.
     * If STOPDELAY remains armed, C59700 later restores this cache. */
    public void writeExternalRate(float nextRate) {
        if (!Float.isFinite(nextRate) || nextRate <= 0.0f)
            throw new IllegalArgumentException("invalid retained raw playback rate");
        if(retainedRawClock!=null){retainedRawClock.writeExternalRate(nextRate);return;}
        if(liveClock!=null){liveClock.writeRate(nextRate);return;}
        rate = nextRate;
        cachedActionRate = nextRate;
        externalWriterSerial++;
    }

    private boolean isCancelled(){return liveClock!=null?liveClock.cancelled():cancelled;}
    public void cancel() { if(liveClock!=null)liveClock.cancel();else cancelled=true;if(retainedRawClock!=null)retainedRawClock.cancel(); }
    public boolean retainedModelOwnsClock(){return retainedRawClock!=null;}
    /** Both live action-local and retained MODEL owners publish authoritative
     * event receipts. Only the explicit historical plan-playback mode does not. */
    public boolean receiptOwnsMessages(){return liveClock!=null||retainedRawClock!=null;}
    public int sourceUpdate() { return retainedRawClock!=null?retainedRawClock.snapshot().sourceUpdate():liveClock!=null?liveClock.snapshot().step():sourceUpdate; }
    public float frame() { return retainedRawClock!=null?retainedRawClock.snapshot().frame():liveClock!=null?liveClock.snapshot().frame():frame; }
    public float rate() { return retainedRawClock!=null?retainedRawClock.snapshot().rate():liveClock!=null?liveClock.snapshot().rate():rate; }
    public float cachedActionRate() { return retainedRawClock!=null?retainedRawClock.snapshot().cachedActionRate():liveClock!=null?liveClock.snapshot().resumeRate():cachedActionRate; }
    public int packedStopState() { if(liveClock!=null){var s=liveClock.snapshot();return(s.gateTarget()<<16)|s.gateCounter();}return retainedRawClock!=null?retainedRawClock.snapshot().packedStopState():(stopTarget << 16) | stopCounter; }
    public int externalWriterSerial() { return retainedRawClock!=null?retainedRawClock.snapshot().writerSerial():liveClock!=null?liveClock.snapshot().writerRevision():externalWriterSerial; }
    public Snapshot snapshot() {
        if(retainedRawClock!=null)return retainedRawClock.snapshot();
        if(liveClock!=null)return SourceActionClockAdapter.snapshot(liveClock.snapshot());
        return new Snapshot(sourceUpdate, frame, rate, cachedActionRate,
                stopTarget, stopCounter, externalWriterSerial);
    }
    public boolean finished() {
        if(retainedRawClock!=null)return retainedRawClock.finished();
        if(liveClock!=null)return liveClock.terminal();
        return profile == null
                ? sourceUpdate >= plan.terminalSourceUpdate()
                : frame >= inclusiveFrames - 1.0f;
    }
}
