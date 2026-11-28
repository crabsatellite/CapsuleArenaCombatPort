package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Native Hurt/KO animation with a separate unit-status/opacity owner.
 * 6D9F40 pauses the existing handle at MESSAGE(4); 6D7FF0 resumes that handle
 * at rate one. Raw movement state 13 is get-up, not an aerial launch. */
public final class SourceReactionTimeline {
    public static final int HOLD_UPDATES = 120, TAIL_UPDATES = 60;
    public enum Stage { HURT, FALLING, HELD, GETUP, TAIL, DETACHED, DONE }
    public enum MoveRequest { NONE, WAIT, GETUP }
    /** A real update of this adapter's installed action, not a contact or an
     * enter notification. Identity prevents B consuming A's terminal/messages.
     * This is not yet a transported CModel/pose/ordinary-OBS journal. */
    public record ModelReceipt(Clock owner, int update, float previousFrame, float frame,
                               float terminal, float rate, boolean finished,
                               List<SourceActionTiming.Control> crossedControls) {
        public ModelReceipt { crossedControls = List.copyOf(crossedControls); }
    }
    public record Profile(String model, String action, String animation, int frames,
                          List<List<JsonElement>> controls, boolean supportedClock) {
        public SourceActionTiming.Profile sourceControls() {
            return new SourceActionTiming.Profile(model, action, animation, controls.stream().map(c ->
                    new SourceActionTiming.Control(c.get(0).getAsInt(), c.get(1).getAsInt(),
                            c.get(2).getAsInt(), c.get(3).getAsFloat())).toList());
        }
    }
    public record Sample(Stage stage, int updates, float frame, float rate, int holdUpdates,
                         int resumeUpdate, int tailUpdates, int opacityCounter) {
        public boolean movementLocked() { return ownsMovement(stage); }
        public float opacity368(boolean blinkingStatus) {
            return !blinkingStatus ? 1 : SourceModelRootOpacityRuntime.factorForCounter(opacityCounter);
        }
    }
    public static boolean ownsMovement(Stage stage) {
        return stage == Stage.HURT || stage == Stage.FALLING || stage == Stage.HELD || stage == Stage.GETUP;
    }
    /** Move+1E0/+1E4/+21B. 6D7210 runs before Move; 6D8220 also runs
     * during Transform. Leaving Hurt/Knockdown does NOT arm the get-up tail. */
    public static final class StatusClock {
        private final dev.combatcontent.kernel.ReactionTimeline.StatusClock delegate =
                new dev.combatcontent.kernel.ReactionTimeline.StatusClock(TAIL_UPDATES);
        public int counter() { return delegate.counter(); }
        public int tailUpdates() { return delegate.tailUpdates(); }
        public boolean normalRequested() { return delegate.normalRequested(); }
        public void beginGetupTail() { delegate.beginTail(); }
        /** KnockdownInit resets these fields, not a fresh status allocation. */
        public void knockdownInit() { delegate.knockdownInit(); }
        public void reset() { delegate.reset(); }
        public void acceptNormal() { delegate.acceptNormal(); }
        public void beforeMove(boolean blinkingStatus) { delegate.beforeMove(blinkingStatus); }
        public void afterMove(boolean blinkingStatus) { delegate.afterMove(blinkingStatus); }
    }
    public static final class Clock {
        private final Profile profile;
        private final boolean knockdown;
        private final StatusClock status;
        private final dev.combatcontent.kernel.ReactionTimeline.Clock<SourceActionTiming.Control> delegate;
        public Clock(Profile profile, boolean knockdown) {
            this(profile, knockdown, new StatusClock());
        }
        public Clock(Profile profile, boolean knockdown, StatusClock status) {
            this.profile = Objects.requireNonNull(profile);
            if (!profile.supportedClock() || profile.frames() < 1)
                throw new IllegalArgumentException("reaction has an unresolved native clock");
            this.knockdown = knockdown;
            this.status = Objects.requireNonNull(status);
            delegate = new dev.combatcontent.kernel.ReactionTimeline.Clock<>(
                    SourceReactionClockAdapter.definition(profile), knockdown, status.delegate);
        }
        public Profile profile() { return profile; }
        public boolean knockdown() { return knockdown; }
        public Sample sample() { return SourceReactionClockAdapter.sample(delegate.sample()); }
        public StatusClock statusClock() { return status; }
        /** 6D84B0 NORMAL retires only the independent tail/latch. It does not
         * queue WAIT or cancel a replacement Transform's animation. */
        public Sample acceptNormalStatus() {
            return SourceReactionClockAdapter.sample(delegate.acceptNormalStatus());
        }
        /** Dispatcher old.exit, not NORMAL: retire the old ANI/lock immediately.
         * GetupRelease alone arms 60. An interrupted falling/held KO has no
         * known final NORMAL producer here, so it must not gain a guessed timer. */
        public Sample exitMovementOwner() {
            return SourceReactionClockAdapter.sample(delegate.exitMovementOwner());
        }
        /** C59700 precedes BE38A0. Only the previously installed action gets a
         * model opportunity; PLAYRATE executes here, MESSAGE4 pauses in MOVE. */
        public ModelReceipt advanceModelPhase() {
            var receipt = delegate.advanceModelPhase();
            return receipt == null ? null : new ModelReceipt(this, receipt.update(),
                    receipt.previousFrame(), receipt.frame(), receipt.terminal(), receipt.rate(),
                    receipt.finished(), receipt.events().stream().map(dev.combatcontent.kernel.ReactionTimeline.Event::payload).toList());
        }
        /** Requests made by the installed MOVE callback wait for the NEXT
         * dispatcher. A replacement still updates, but cannot consume A data. */
        public MoveRequest advanceMovePhase(ModelReceipt receipt, boolean recoveryInput) {
            return advanceMovePhase(receipt, recoveryInput, 0);
        }
        public MoveRequest advanceMovePhase(ModelReceipt receipt, boolean recoveryInput, int commandTypeRaw) {
            var shared = receipt == null || receipt.owner() != this ? null :
                    new dev.combatcontent.kernel.ReactionTimeline.ModelReceipt<>(delegate,
                            receipt.update(), receipt.previousFrame(), receipt.frame(), receipt.terminal(),
                            receipt.rate(), receipt.finished(), receipt.crossedControls().stream().map(c ->
                            new dev.combatcontent.kernel.ReactionTimeline.Event<>(c, SourceReactionClockAdapter.pause(c))).toList());
            return SourceReactionClockAdapter.request(delegate.advanceMovePhase(shared, recoveryInput, commandTypeRaw == 3));
        }
        /** 6D7FF0 runs only when state13 actually enters, after that update's
         * model phase. It resumes the same action, never a second getup ANI. */
        public void enterGetup() {
            delegate.enterGetup();
        }
        public void completeMovementOwner() {
            delegate.completeMovementOwner();
        }
        public void finishStatusPhase() {
            delegate.finishStatusPhase();
        }
        /** Standalone/replay driver of the same four phases. The real unit's
         * MOVE dispatcher owns pending transitions and its shared status clock. */
        public Sample advance(boolean recoveryInput) {
            return advance(recoveryInput, knockdown);
        }
        public Sample advance(boolean recoveryInput, boolean blinkingStatus) {
            return SourceReactionClockAdapter.sample(delegate.advance(recoveryInput, blinkingStatus));
        }
    }
    private record Library(int schemaVersion, String sourceExeSha256,
                           Map<String, Map<String, String>> units, Map<String, Profile> profiles) {}
    private static final Library LIBRARY = load();
    private SourceReactionTimeline() {}
    public static Profile get(String unit, String action) {
        var bank = LIBRARY.units().get(unit);
        String key = bank == null ? null : bank.get(action);
        return key == null ? null : LIBRARY.profiles().get(key);
    }
    public static Map<String, Profile> profiles() { return LIBRARY.profiles(); }
    /** Independent epoch replay: offscreen render gaps cannot extend a hold.
     * The server's actual recovery input update is latched once, not inferred
     * from render-time keyboard state. */
    public static Sample atTicks(Profile profile, boolean knockdown, double ticks, int resumeUpdate) {
        if (!Double.isFinite(ticks)) throw new IllegalArgumentException("nonfinite reaction epoch");
        return atSourceUpdates(profile, knockdown, Math.max(0,ticks)*3, resumeUpdate);
    }
    public static Sample atSourceUpdates(Profile profile, boolean knockdown, double updates, int resumeUpdate) {
        if (!Double.isFinite(updates)) throw new IllegalArgumentException("nonfinite reaction source updates");
        var clock = new Clock(profile, knockdown);
        int whole = (int) Math.min(1_000_000, Math.floor(Math.max(0, updates)));
        for (int update = 1; update <= whole && clock.sample().stage() != Stage.DONE; update++)
            clock.advance(update == resumeUpdate - 1);
        return clock.sample();
    }
    public static float frameAtTicks(Profile profile, boolean knockdown, double ticks, int resumeUpdate) {
        return frameAtSourceUpdates(profile,knockdown,Math.max(0,ticks)*3,resumeUpdate);
    }
    public static float frameAtSourceUpdates(Profile profile, boolean knockdown, double updates, int resumeUpdate) {
        updates=Math.max(0,updates);
        var current = atSourceUpdates(profile, knockdown, Math.floor(updates), resumeUpdate);
        if (!current.movementLocked()) return current.frame();
        float next = Math.min(profile.frames() - 1, SourceActionTiming.advanceFrame(current.frame(), current.rate()));
        return (float) (current.frame() + (next - current.frame()) * (updates - Math.floor(updates)));
    }
    private static Library load() {
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(
                ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/reaction_timing.json"))) {
            if (stream == null) throw new IllegalStateException("missing literal reaction carriers");
            var library = new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), Library.class);
            if (library.schemaVersion() != 1 || library.units().size() != dev.capsulearena.data.SourceUnitCount.declared()
                    || !dev.capsulearena.content.RuntimeTableIdentity.wellFormed(library.sourceExeSha256()))
                throw new IllegalStateException("reaction carrier domain drift");
            return library;
        } catch (Exception error) { throw new IllegalStateException("reaction source library unavailable", error); }
    }
}
