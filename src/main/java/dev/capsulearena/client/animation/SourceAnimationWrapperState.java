package dev.capsulearena.client.animation;

import java.util.List;
import java.util.Objects;
import java.util.ArrayList;
import java.util.function.IntToDoubleFunction;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** C571F0 wrapper/cache ownership composed with the recovered BF2980 raw-slot
 * primitive. This is a value-state transition, not a fabricated observation of
 * a live CModel. A live caller must supply/maintain its actual model state and
 * every writer; an empty state must never stand in for an unknown history. */
public final class SourceAnimationWrapperState {
    private State state;
    private long writerSerial;
    private boolean known=true;
    private boolean updating;
    /** initial is a caller-supplied observed/recovered state, never an implicit
     * reset. A production owner must keep one ledger per retained CModel. */
    public SourceAnimationWrapperState(State initial) {
        state=Objects.requireNonNull(initial);
    }
    public State snapshot() { return state; }
    /** Opaque writers end the known domain; another ordinary command cannot
     * recover the lost history. No production caller is wired to this yet. */
    public void invalidate() { known=false;writerSerial++; }

    public record Cache(int handle, String action, int animation, int loop,
                        float entryRate, float blend) {
        public Cache { Objects.requireNonNull(action); }
        private Cache withHandle(int value) {
            return new Cache(value, action, animation, loop, entryRate, blend);
        }
    }
    public record State(SourceModelSlotPlayback.Model raw,
                        Cache locomotion, Cache main, Cache overlay,
                        SourceModelSlotPlayback.Lists lists, StopDelay stopDelay) {
        /** Legacy supplied-state boundary did not observe these extra fields.
         * It may play/reset, but cannot authorize model advance from nulls. */
        public State(SourceModelSlotPlayback.Model raw,Cache locomotion,Cache main,Cache overlay) {
            this(raw,locomotion,main,overlay,null,null);
        }
        public State {
            Objects.requireNonNull(raw);Objects.requireNonNull(locomotion);
            Objects.requireNonNull(main);Objects.requireNonNull(overlay);
        }
    }
    public record StopDelay(boolean active,int target,int counter,float savedLiveRate) {
        public StopDelay {
            if(target<0||target>0xffff||counter<0||counter>0xffff||!Float.isFinite(savedLiveRate))
                throw new IllegalArgumentException("observed uint16 delay fields and finite saved rate required");
        }
    }
    public record AdvanceStep(State state,boolean wrapperHandleGate,
                              List<SourceModelSlotPlayback.Receipt> dispatchedReceipts,
                              List<TerminalStep> terminalRestores) {
        public AdvanceStep { dispatchedReceipts=List.copyOf(dispatchedReceipts);terminalRestores=List.copyOf(terminalRestores); }
    }
    /** Hooks for the live owner's non-clock phases. Explicitly provided, not
     * inferred from the first receipt (which may not exist at all). */
    public record UpdatePhases(Consumer<SourceAnimationWrapperState> afterRawUpdate,
            BiConsumer<SourceAnimationWrapperState,List<SourceModelSlotPlayback.Receipt>> beforeEvents,
            BiConsumer<SourceAnimationWrapperState,SourceModelSlotPlayback.Receipt> dispatchReceipt) {
        public UpdatePhases {
            Objects.requireNonNull(afterRawUpdate);Objects.requireNonNull(beforeEvents);Objects.requireNonNull(dispatchReceipt);
        }
    }
    public record Request(String action, int animation, int loop, float rate,
                          float blend, int command, boolean retainSame, boolean forceFull) {
        public Request {
            Objects.requireNonNull(action);
            if(command<1||command>4)throw new IllegalArgumentException("wrapper command must be1..4");
        }
    }
    public record Step(State state, SourceAnimationSlotRouting.Result route,
                       int returnedHandle, List<Integer> endedHandles,
                       RawFullAction selectedFullRawAction) {
        public Step { endedHandles=List.copyOf(endedHandles); }
    }
    public record TerminalStep(State state, boolean matched, int restoredWrapperSlot,
                               int returnedHandle, List<Integer> endedHandles) {
        public TerminalStep { endedHandles=List.copyOf(endedHandles); }
    }

    /** A NEW frame-zero command2 main cache owning every active raw slot in
     * the supplied state, with no overlay. This is only raw-index ownership,
     * NOT a binding to an ANI filename, canonical OBS Profile, live model or
     * delay-clock authorization. The native action->raw-index/ANI resolver
     * and complete live writer ledger must be recovered before such admission. */
    public static final class RawFullAction {
        private final SourceAnimationWrapperState owner;
        private final long serial;
        private final State admittedState;
        private RawFullAction(SourceAnimationWrapperState owner) {
            this.owner=owner;serial=owner.writerSerial;admittedState=owner.state;
        }
        public boolean isCurrent() {
            return owner.known&&owner.writerSerial==serial&&owner.state==admittedState;
        }
        public int animationIndex() { return admittedState.main().animation(); }
        public int handle() { return admittedState.main().handle(); }
        public State admittedState() { return admittedState; }
    }

    /** Explicit C55FF0 -> BEAC90 only. The allocator, raw status fields and
     * wrapper metadata are NOT reset by those bodies. Never call this on
     * Idle/Release or returning to a parked form. It discovers no live state. */
    public static State reset(State before) {
        var raw=before.raw();
        return new State(new SourceModelSlotPlayback.Model(raw.split(),raw.nextHandle(),
                reset(raw.single()),reset(raw.primary()),reset(raw.secondary())),
                before.locomotion().withHandle(0),before.main().withHandle(0),before.overlay().withHandle(0),
                before.lists(),before.stopDelay());
    }
    private static SourceModelSlotPlayback.Slot reset(SourceModelSlotPlayback.Slot slot) {
        return new SourceModelSlotPlayback.Slot(-1,0,1,1,0,0,0,slot.status(),slot.action());
    }

    /** animation is the resolved raw ANI index, not its filename's integer.
     * A failed lookup is represented by -1 and still executes wrapper writes. */
    public Step play(Request request) {
        if(!known)throw new IllegalStateException("animation wrapper history has an untracked writer");
        Objects.requireNonNull(request);
        var before=state;
        var route=SourceAnimationSlotRouting.resolve(request.command(),before.main().handle()!=0,
                before.overlay().handle()!=0,request.forceFull(),before.overlay().action().equals(request.action()));
        var played=SourceModelSlotPlayback.play(before.raw(),request.animation(),request.action(),request.loop(),request.rate(),
                request.blend(),request.retainSame(),route.modelPart());
        Cache[] caches={before.locomotion(),before.main(),before.overlay()};
        if(route.clearMovement())caches[1]=caches[1].withHandle(0);
        if(route.clearOverlay())caches[2]=caches[2].withHandle(0);
        int index=route.wrapperSlot(),handle=played.returnedHandle();
        // C57339: a zero result writes the handle but leaves old metadata.
        caches[index]=handle==0?caches[index].withHandle(0):new Cache(handle,request.action(),request.animation(),
                request.loop()&255,request.rate(),request.blend());
        var after=new State(played.model(),caches[0],caches[1],caches[2],
                appendEnded(before.lists(),played.endedHandles()),before.stopDelay());
        boolean selected=request.command()==2&&!request.retainSame()&&(request.loop()&255)==0&&route.modelPart()==0
                &&handle!=0&&after.overlay().handle()==0&&request.animation()>=0
                &&ownsAtFrameZero(after.raw(),request.animation(),handle,request.rate());
        state=after;writerSerial++;
        var rawSelection=selected?new RawFullAction(this):null;
        return new Step(after,route,handle,played.endedHandles(),rawSelection);
    }
    public void reset() {
        if(!known)throw new IllegalStateException("reset cannot invent the missing raw allocator/status fields");
        state=reset(state);writerSerial++;
    }
    private static SourceModelSlotPlayback.Lists appendEnded(SourceModelSlotPlayback.Lists lists,List<Integer> ended) {
        return lists==null?null:lists.appendReplacement(ended);
    }
    private static State withRaw(State before,SourceModelSlotPlayback.Model raw,StopDelay delay) {
        return new State(raw,before.locomotion(),before.main(),before.overlay(),before.lists(),delay);
    }
    /** ThisEvent type17 / BEAD70. This is NOT a retained wrapper command:
     * cached entry rates and frames are deliberately not rewritten. */
    public void writeRawRate(float rate,boolean primaryOnly) {
        requireKnown();state=withRaw(state,SourceModelSlotPlayback.writeRate(state.raw(),rate,primaryOnly),state.stopDelay());writerSerial++;
    }
    /** C56020. A zero target disables without restoring or replacing +464. */
    public void setStopDelay(int target) {
        requireComplete();
        if(target<0||target>0xffff)throw new IllegalArgumentException("literal uint16 delay target required");
        var old=state.stopDelay();
        state=target==0?withRaw(state,state.raw(),new StopDelay(false,0,0,old.savedLiveRate()))
                :withRaw(state,SourceModelSlotPlayback.writeRate(state.raw(),0,false),
                        new StopDelay(true,target,0,SourceModelSlotPlayback.liveRate(state.raw())));
        writerSerial++;
    }
    private void requireKnown() {
        if(!known)throw new IllegalStateException("animation wrapper history has an untracked writer");
    }
    private void requireComplete() {
        requireKnown();
        if(state.lists()==null||state.stopDelay()==null)
            throw new IllegalStateException("model receipt lists and delay history were not observed");
    }
    private void expireStopDelay() {
        var old=state.stopDelay();if(!old.active())return;
        int counter=(old.counter()+1)&0xffff;
        if(counter<old.target()) {
            state=withRaw(state,state.raw(),new StopDelay(true,old.target(),counter,old.savedLiveRate()));return;
        }
        var raw=state.raw();
        if(state.main().handle()!=0) {
            raw=SourceModelSlotPlayback.writeRate(raw,state.main().entryRate(),false);
            if(state.overlay().handle()!=0)raw=SourceModelSlotPlayback.writeRate(raw,state.overlay().entryRate(),true);
        } else raw=SourceModelSlotPlayback.writeRate(raw,
                state.overlay().handle()!=0?state.overlay().entryRate():state.locomotion().entryRate(),false);
        // +464 was a diagnostic live snapshot, NOT the restoration source.
        state=withRaw(state,raw,new StopDelay(false,0,0,1));
    }
    /** Explicit component-only convenience. It does not update attachments,
     * fade or resources and must not be presented as a complete C59700 call. */
    public AdvanceStep advanceRootClock(float seconds,IntToDoubleFunction lastFrame,
            BiConsumer<SourceAnimationWrapperState,SourceModelSlotPlayback.Receipt> dispatcher) {
        return advance(seconds,lastFrame,new UpdatePhases(w->{},(w,all)->{},dispatcher));
    }
    /** C59700 phase boundary, NOT whole native model admission. The resolver
     * is read-only; afterRawUpdate owns attachments/position before the handle
     * gate. beforeEvents owns fade then whole-list resource reconciliation and
     * is called even for an empty normal queue. Every receipt event must finish
     * before any overlay terminal restoration. Dispatch uses SourceObsFrameQuery
     * on each receipt's floats, not an attack-local integer-frame dedup. */
    public AdvanceStep advance(float seconds,IntToDoubleFunction lastFrame,UpdatePhases phases) {
        requireComplete();Objects.requireNonNull(phases);
        if(updating)throw new IllegalStateException("recursive update of the same retained model");
        updating=true;
        try {
            var before=state;long serial=writerSerial;
            SourceModelSlotPlayback.Advance advanced;
            try {
                advanced=SourceModelSlotPlayback.advance(before.raw(),before.lists(),seconds,lastFrame);
            } catch(RuntimeException|Error failure) {
                if(state!=before||writerSerial!=serial)invalidate();
                throw failure;
            }
            if(state!=before||writerSerial!=serial) {
                invalidate();throw new IllegalStateException("ANI terminal lookup changed the model writer history");
            }
            state=new State(advanced.model(),state.locomotion(),state.main(),state.overlay(),advanced.lists(),state.stopDelay());
            writerSerial++;
            try {
                phases.afterRawUpdate().accept(this);requireComplete();
                boolean gate=state.locomotion().handle()!=0||state.main().handle()!=0||state.overlay().handle()!=0;
                if(!gate)return new AdvanceStep(state,false,List.of(),List.of());
                expireStopDelay();
                // +304 is a fixed traversal; direct restoration only appends +310.
                var receipts=state.lists().normal();
                phases.beforeEvents().accept(this,receipts);requireComplete();
                for(var receipt:receipts){phases.dispatchReceipt().accept(this,receipt);requireComplete();}
                var restored=new ArrayList<TerminalStep>();
                for(var receipt:receipts){
                    var step=consumeTerminal(receipt.handle(),receipt.terminal()?1:0);
                    if(step.matched())restored.add(step);
                }
                return new AdvanceStep(state,true,receipts,restored);
            } catch(RuntimeException|Error failure) {
                // Preserve a partial state for diagnosis, never resume it as a
                // known completed source update after a missed event/phase.
                invalidate();throw failure;
            }
        } finally {updating=false;}
    }
    private static boolean ownsAtFrameZero(SourceModelSlotPlayback.Model raw,int animation,int handle,float rate) {
        return raw.split()?ownsAtFrameZero(raw.primary(),animation,handle,rate)
                &&ownsAtFrameZero(raw.secondary(),animation,handle,rate)
                :ownsAtFrameZero(raw.single(),animation,handle,rate);
    }
    private static boolean ownsAtFrameZero(SourceModelSlotPlayback.Slot slot,int animation,int handle,float rate) {
        return slot.animation()==animation&&slot.handle()==handle&&slot.frame()==0
                &&Float.floatToRawIntBits(slot.rate())==Float.floatToRawIntBits(rate);
    }

    /** The exact C59700 overlay terminal predicate. A main terminal, a loop
     * receipt or an arbitrary action end is NOT overlay retirement. Restoring
     * the cached ANI is BF2980 directly, not another wrapper/cache write. */
    public static TerminalStep consumeTerminal(State before,int handle,int status) {
        if(handle!=before.overlay().handle()||status!=1)return new TerminalStep(before,false,-1,0,List.of());
        var overlay=before.overlay().withHandle(0);
        Cache restore=before.main().handle()!=0?before.main():before.locomotion();
        if(restore.handle()==0)return new TerminalStep(
                new State(before.raw(),before.locomotion(),before.main(),overlay,before.lists(),before.stopDelay()),true,-1,0,List.of());
        var played=SourceModelSlotPlayback.play(before.raw(),restore.animation(),restore.action(),restore.loop(),restore.entryRate(),
                restore.blend(),true,0);
        return new TerminalStep(new State(played.model(),before.locomotion(),before.main(),overlay,
                appendEnded(before.lists(),played.endedHandles()),before.stopDelay()),true,
                before.main().handle()!=0?1:0,played.returnedHandle(),played.endedHandles());
    }
    public TerminalStep consumeTerminal(int handle,int status) {
        if(!known)throw new IllegalStateException("terminal cannot recover unknown wrapper history");
        var after=consumeTerminal(state,handle,status);
        if(after.matched()){state=after.state();writerSerial++;}
        return after;
    }
}
