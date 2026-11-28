package dev.capsulearena.combat;

import java.util.*;
import dev.capsulearena.client.animation.SourceAnimationWrapperState;
import dev.capsulearena.client.animation.SourceModelAnimationPartition;
import dev.capsulearena.client.animation.SourceModelSlotPlayback;
import dev.capsulearena.animation.obs.SourceObsFrameQuery;

/** Retained animation-clock owner for an explicitly NEW MC ranged model.
 * Uses the existing raw-slot/wrapper kernels, not an action-local delay guess.
 * This is MC_NEW_MODEL_GENERATION, not an observed original startup history,
 * a complete C59700 resource update, or permission to reset an adopted model.
 * Until their actual writers are connected, foreign actions invalidate this
 * bounded owner rather than silently restoring a constructor snapshot. */
public final class SourceRetainedRangeClock {
    public record Trace(long modelStep,int actionUpdate,String action,float previous,float frame,
                        float rate,float cachedRate,int stopTarget,int stopCounter,
                        int mainHandle,int overlayHandle,List<SourceActionTiming.Message> messages){
        public Trace{messages=List.copyOf(messages);}
    }
    private final SourceModelActionCatalog catalog;
    private final String form;
    private final SourceAnimationWrapperState wrapper;
    private final ArrayDeque<Trace> trace=new ArrayDeque<>();
    private boolean known=true;
    private String invalidation="";
    private long modelStep;
    private Selection selected;
    private SourceRetainedRangedPose retainedPose;
    private String retainedPoseFailure="";
    /** MeleeTracking's start handle (+0x224 while +0x210 is 0) and its loop action. */
    private int trackingStartHandle;
    private String trackingLoopAction="";
    private boolean trackingStartFinished;
    private boolean traceEnabled=Boolean.getBoolean("capsulearena.tests.enabled");
    public void enableTrace(){traceEnabled=true;}

    /** Caller must be creating a new, not-yet-added MC entity/model. */
    public static SourceRetainedRangeClock newMcModel(String unit,String model){
        var catalog=SourceModelActionCatalog.packagedUnitModel(model);
        // A Global root message/delay/rate writer requires its ordered startup
        // integration. Never replace that missing history with cold defaults.
        return catalog.globalRootClockNeutral()?new SourceRetainedRangeClock(unit,catalog):null;
    }
    private SourceRetainedRangeClock(String unit,SourceModelActionCatalog catalog){
        this.form=unit;
        this.catalog=catalog;
        var partition=SourceModelAnimationPartition.definitionForUnit(unit);
        boolean split=partition.enabled()&&partition.roots().stream().allMatch(catalog::hasSourceNodeExact);
        var single=new SourceModelSlotPlayback.Slot(-1,0,1,1,0,0,0,0,"");
        var primary=new SourceModelSlotPlayback.Slot(-1,0,1,1,0,0,0,1,"");
        var secondary=new SourceModelSlotPlayback.Slot(-1,0,1,1,0,0,0,2,"");
        var empty=new SourceAnimationWrapperState.Cache(0,"",-1,0,1,.1f);
        wrapper=new SourceAnimationWrapperState(new SourceAnimationWrapperState.State(
                new SourceModelSlotPlayback.Model(split,0,single,primary,secondary),empty,empty,empty,
                new SourceModelSlotPlayback.Lists(List.of(),List.of()),
                new SourceAnimationWrapperState.StopDelay(false,0,0,0)));
        // Explicit MC setup: successful packaged load/partition, Add's PARTIAL
        // reset, then this adapter's actual initial idle presentation request.
        // No original D8C/Jump callback chronology is inferred from onGround.
        wrapper.reset();
        adapterIdle();
    }
    public String provenance(){return "MC_NEW_MODEL_GENERATION";}
    public boolean known(){return known;}
    public String invalidation(){return invalidation;}
    public List<Trace> trace(){return List.copyOf(trace);}
    public SourceAnimationWrapperState.State snapshot(){return wrapper.snapshot();}
    /** Attach before the first update, while serialized model node state is still the current pose. */
    public void enableRetainedPose(){
        if(modelStep!=0)throw new IllegalStateException("Cannot reconstruct a live model's earlier pose history");
        if(retainedPose==null && retainedPoseFailure.isEmpty()) {
            try { retainedPose=new SourceRetainedRangedPose(form,catalog); }
            catch(RuntimeException failure){ retainedPoseFailure=failure.getMessage()==null?failure.toString():failure.getMessage(); }
        }
    }
    public SourceOrdinaryRangedPose.Sample sampleRetainedRelease(SourceActionTiming.Profile profile,
            SourceActionTiming.Message message,int weapon,int slot,List<String> nodes,int entity,int ammo,float scale,float yaw,float floor){
        return known && retainedPose!=null?retainedPose.release(profile,message,weapon,slot,nodes,entity,ammo,scale,yaw,floor):null;
    }
    public String retainedPoseFailure(){
        return !known?invalidation:retainedPoseFailure;
    }
    public SourceRangedAimRuntime.Vec3 sampleCurrentNode(String node,float scale,float yaw,float floor) {
        return known && retainedPose!=null?retainedPose.currentNode(node,scale,yaw,floor):null;
    }
    /** LRU eviction can create a second immutable catalog object. Join exact
     * MODEL/ANI bytes and raw index, never an action-name or filename alias. */
    public SourceModelActionCatalog.Binding canonicalBinding(SourceModelActionCatalog.Binding candidate){
        if(candidate==null||!candidate.ownsProfile(candidate.profile())
                ||!candidate.modelSha256().equals(catalog.modelSha256()))return null;
        var binding=catalog.action(candidate.action());
        return binding!=null&&binding.rawIndex()==candidate.rawIndex()
                &&binding.inclusiveFrames()==candidate.inclusiveFrames()
                &&binding.animationSha256().equals(candidate.animationSha256())
                &&binding.profile().equals(candidate.profile())?binding:null;
    }
    public void invalidate(String writer){known=false;invalidation=Objects.requireNonNull(writer);wrapper.invalidate();}
    public void adapterIdle(){
        if(!known)return;
        play("wait_01",1,1,.1f,1,true);
    }
    /** A delayed action this clock selected is still running. */
    public boolean selectionLive(){return selected!=null&&!selected.cancelled;}
    public void adapterSwap(){if(known)play("swap01",0,3,.1f,4,true);}
    private SourceAnimationWrapperState.Step play(String action,int loop,float rate,float blend,int command,boolean retain){
        return play(action,loop,rate,blend,command,retain,false);
    }
    private SourceAnimationWrapperState.Step play(String action,int loop,float rate,float blend,int command,boolean retain,
                                                  boolean force){
        // Any later writer ends MeleeTracking's start phase watch.
        trackingStartHandle=0;trackingStartFinished=false;
        var binding=catalog.action(action);
        return wrapper.play(new SourceAnimationWrapperState.Request(action,binding==null?-1:binding.rawIndex(),
                loop,rate,blend,command,retain,force));
    }
    /** Preflight is read-only. A distinct live overlay cannot be erased to
     * manufacture full ownership; its exact terminal must retire it first. */
    public boolean canAdmit(SourceModelActionCatalog.Binding binding,int command){
        return known&&binding!=null&&binding.belongsTo(catalog)&&binding.ownsProfile(binding.profile())
                &&command==2&&wrapper.snapshot().overlay().handle()==0
                &&(selected==null||selected.cancelled);
    }
    public void admit(SourceModelActionCatalog.Binding binding,int command,float rate){
        if(!canAdmit(binding,command))throw new IllegalStateException("retained model cannot authorize selected delayed action");
        var step=play(binding.action(),0,rate,.01f,command,false);
        var proof=step.selectedFullRawAction();
        if(proof==null||!proof.isCurrent()||proof.animationIndex()!=binding.rawIndex()
                ||step.returnedHandle()!=wrapper.snapshot().main().handle())
            throw new IllegalStateException("actual wrapper request did not acquire its full raw slots");
        selected=new Selection(binding,step.returnedHandle(),rate);
    }
    /** RangeInit 0x694640's request for an ordinary action this clock does not
     * select: loop 0, the attack rate, blend 0.01 (0xE2EE80), command 2 or 3, no
     * retain or force (its only rate-1.0 sites are item_throw). A live selected
     * action is not replaced here: its own cursor has to retire it first. */
    public void representRangeInit(SourceModelActionCatalog.Binding binding,int command,float rate){
        if(!known)return;
        if(binding==null||command!=2&&command!=3||selected!=null&&!selected.cancelled||!Float.isFinite(rate)||rate<=0){
            invalidate("unrepresented-ordinary-action:"+(binding==null?"":binding.action()));return;
        }
        play(binding.action(),0,rate,.01f,command,false);
    }
    /** Another controller's literal C571F0 request (force 0), e.g. a Move WAIT/RUN
     * or boost writer. A live selected action is not replaced here: its own
     * cursor has to retire it first, so such a write leaves this owner unknown. */
    public void represent(String writer,String action,int loop,float rate,float blend,int command,boolean retain){
        if(!known)return;
        if(selected!=null&&!selected.cancelled||!Float.isFinite(rate)||rate<=0||command<1||command>3){
            invalidate("unrepresented-writer-over-selected-action:"+writer);return;
        }
        play(action,loop,rate,blend,command,retain);
    }
    /** SnipingInit 0x698B90 plays the weapon record's +0x391 action and SniperAttackInit
     * 0x698D40 its +0x3F5 action: loop 0, rate 1, blend 0.1, command 2, retain. */
    public void representSniperInit(String action,boolean sniperAttack){
        represent(sniperAttack?"Attack-SniperAttack":"Attack-Sniping",action,0,1f,.1f,2,true);
    }
    /** KnockdownInit 0x6DC0E0: knockdown_back (from behind), then knockdown when that
     * returned no handle; loop 0, rate 1, blend 0.1, command 2, no retain, forced. */
    public void representKnockdown(boolean fromBehind){
        if(!known)return;
        if(selected!=null&&!selected.cancelled){invalidate("unrepresented-writer-over-selected-action:Knockdown");return;}
        if(fromBehind&&play("knockdown_back",0,1,.1f,2,false,true).returnedHandle()!=0)return;
        play("knockdown",0,1,.1f,2,false,true);
    }
    /** MeleeTrackingInit 0x697360: the start action (+0x19C, loop 0) or, from a forward
     * BoostDash, the loop (+0x200, loop 1) at once; rate 1, blend 0.1, command 2, retain. */
    public void representMeleeTrackingInit(String startAction,String loopAction,boolean startsInLoop){
        if(!known)return;
        if(selected!=null&&!selected.cancelled){invalidate("unrepresented-writer-over-selected-action:MeleeTrackingInit");return;}
        if(startsInLoop){play(loopAction,1,1,.1f,2,true);return;}
        var step=play(startAction,0,1,.1f,2,true);
        trackingStartHandle=step.returnedHandle();trackingLoopAction=loopAction;
    }
    /** MeleeTrackingUpdate 0x697600: the start handle's finished receipt plays the
     * loop (+0x200: loop 1, rate 1, blend 0.1, command 2, retain) and sets +0x210. */
    public void followMeleeTracking(){
        if(!known||trackingStartHandle==0||!trackingStartFinished)return;
        play(trackingLoopAction,1,1,.1f,2,true);
    }
    public boolean owns(SourceModelActionCatalog.Binding binding,float rate){
        return known&&selected!=null&&!selected.cancelled&&selected.binding==binding
                &&Float.floatToRawIntBits(selected.entryRate)==Float.floatToRawIntBits(rate)
                &&wrapper.snapshot().main().handle()==selected.handle;
    }
    public SourceOwnerAxisMotionCursor cursor(SourceModelActionCatalog.Binding binding,float rate){
        if(!owns(binding,rate))throw new IllegalStateException("selected raw clock lost its actual binding/cache owner");
        return new SourceOwnerAxisMotionCursor(binding.profile(),binding.inclusiveFrames(),rate,selected);
    }
    /** Exactly one existing MODEL phase advances both raw slots. The action
     * cursor below only consumes this completed receipt; it has no second tick. */
    public void advanceModel(){
        if(!known)return;
        modelStep++;
        var messages=new ArrayList<SourceActionTiming.Message>();
        var motions=new ArrayList<SourceActionTiming.Motion>();
        SourceModelSlotPlayback.Receipt[] selectedReceipt={null};
        wrapper.advance(1f/60,index->{
            var binding=catalog.rawIndex(index);
            if(binding==null)throw new IllegalStateException("live raw slot has no exact loaded ANI");
            return binding.inclusiveFrames()-1;
        },new SourceAnimationWrapperState.UpdatePhases(this::advanceRetainedPose,(owner,all)->{},(owner,receipt)->{
            if(trackingStartHandle!=0&&receipt.handle()==trackingStartHandle&&receipt.terminal())trackingStartFinished=true;
            var binding=catalog.action(receipt.action());
            if(binding==null||binding.profile()==null)throw new IllegalStateException("live receipt has no canonical controls");
            boolean active=selected!=null&&!selected.cancelled&&receipt.handle()==selected.handle
                    &&binding==selected.binding;
            int update=active?selected.consumed.sourceUpdate()+1:0;
            for(var control:binding.profile().controls()){
                if(!SourceObsFrameQuery.includes(control.frame(),receipt.previousFrame(),receipt.frame(),receipt.terminalFrame()))continue;
                if(control.type()==17)owner.writeRawRate(control.value(),false);
                else if(control.type()==18)owner.setStopDelay(((int)control.value())&0xffff);
                else if(active&&control.type()==12)messages.add(new SourceActionTiming.Message(update,control.frame(),control.ordinal(),control.message()));
                else if(active&&(control.type()==15||control.type()==16||control.type()==27))
                    motions.add(new SourceActionTiming.Motion(update,control.frame(),control.ordinal(),control.type(),control.value()));
            }
            if(active){
                if(selectedReceipt[0]!=null)throw new IllegalStateException("selected raw receipt published twice");
                selectedReceipt[0]=receipt;
            }
        }));
        if(selected!=null&&!selected.cancelled){
            var receipt=selectedReceipt[0];
            if(receipt==null)throw new IllegalStateException("actual selected raw owner produced no MODEL receipt");
            var state=wrapper.snapshot();var raw=state.raw().split()?state.raw().secondary():state.raw().single();
            if(raw.handle()!=selected.handle||raw.animation()!=selected.binding.rawIndex()
                    ||state.main().handle()!=selected.handle)throw new IllegalStateException("untracked writer replaced the active raw owner");
            var delay=state.stopDelay();int update=selected.consumed.sourceUpdate()+1;
            selected.pending=new SourceOwnerAxisMotionCursor.Receipt(update,receipt.previousFrame(),receipt.frame(),
                    raw.rate(),messages,motions,receipt.terminal());
            selected.pendingSnapshot=new SourceOwnerAxisMotionCursor.Snapshot(update,receipt.frame(),raw.rate(),
                    state.main().entryRate(),delay.target(),delay.counter(),selected.rateWriters);
            selected.pendingModelStep=modelStep;
            if(traceEnabled){
                while(trace.size()>=256)trace.removeFirst();
                trace.addLast(new Trace(modelStep,update,bindingAction(),receipt.previousFrame(),receipt.frame(),raw.rate(),
                        state.main().entryRate(),delay.target(),delay.counter(),state.main().handle(),state.overlay().handle(),messages));
            }
        }
    }
    private void advanceRetainedPose(SourceAnimationWrapperState state) {
        if(retainedPose==null)return;
        try { retainedPose.advance(state.snapshot()); }
        catch(RuntimeException failure){
            retainedPoseFailure=failure.getMessage()==null?failure.toString():failure.getMessage();
            retainedPose=null;
        }
    }
    private String bindingAction(){return selected.binding.action();}
    private final class Selection implements SourceOwnerAxisMotionCursor.RawClock{
        final SourceModelActionCatalog.Binding binding;final int handle;final float entryRate;
        boolean cancelled;int rateWriters;long pendingModelStep,consumedModelStep;
        SourceOwnerAxisMotionCursor.Snapshot consumed,pendingSnapshot;
        SourceOwnerAxisMotionCursor.Receipt pending;
        Selection(SourceModelActionCatalog.Binding binding,int handle,float rate){
            this.binding=binding;this.handle=handle;entryRate=rate;
            consumed=new SourceOwnerAxisMotionCursor.Snapshot(0,0,rate,rate,0,0,0);
        }
        @Override public SourceOwnerAxisMotionCursor.Receipt consumeModelReceipt(){
            if(cancelled||!known||pending==null||pendingModelStep==consumedModelStep)
                throw new IllegalStateException("selected clock requires one unconsumed actual MODEL receipt");
            consumedModelStep=pendingModelStep;consumed=pendingSnapshot;return pending;
        }
        @Override public SourceOwnerAxisMotionCursor.Snapshot snapshot(){return consumed;}
        @Override public void writeExternalRate(float rate){
            if(cancelled||!known)throw new IllegalStateException("retained rate writer lost model owner");
            play(binding.action(),0,rate,.01f,2,true);rateWriters++;
        }
        @Override public void cancel(){cancelled=true;}
        @Override public boolean finished(){return consumed.frame()>=binding.inclusiveFrames()-1;}
    }
}
