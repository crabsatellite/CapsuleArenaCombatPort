package dev.capsulearena.combat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** MC host journal of actual reaction MODEL opportunities, not contacts or
 * interpolated render frames. This producer does not dispatch OBS or change
 * gameplay. Network transport and the complete world-owned OBS consumer are
 * separate required integrations; these records must not be replayed from NBT
 * or entity spawn data. No historical CNode pose or native packet is implied. */
public final class SourceReactionModelJournal {
    public static final int MAX_WINDOWS=3, MAX_ENTRIES=3, MAX_COMMANDS=2*MAX_ENTRIES+1, MAX_CONTROLS=16, MAX_TEXT_BYTES=128;
    private SourceReactionModelJournal(){}
    private static String text(String value){
        if(value==null||value.isBlank()||!StandardCharsets.UTF_8.newEncoder().canEncode(value)
                ||value.getBytes(StandardCharsets.UTF_8).length>MAX_TEXT_BYTES)
            throw new IllegalArgumentException("bounded nonempty source identity required");
        return value;
    }
    private static void finiteFloat(int bits){if(!Float.isFinite(Float.intBitsToFloat(bits)))throw new IllegalArgumentException("nonfinite source float");}
    private static void finiteDouble(long bits){if(!Double.isFinite(Double.longBitsToDouble(bits)))throw new IllegalArgumentException("nonfinite host position");}
    public record ProfileId(String model,String action,String animation,int frames){
        public ProfileId {text(model);text(action);text(animation);if(frames<1)throw new IllegalArgumentException("empty ANI");}
        public static ProfileId of(SourceReactionTimeline.Profile profile){
            Objects.requireNonNull(profile);return new ProfileId(profile.model(),profile.action(),profile.animation(),profile.frames());
        }
    }
    public record ControlBits(int frame,int ordinal,int type,int valueBits){
        public ControlBits {new SourceActionTiming.Control(frame,ordinal,type,Float.intBitsToFloat(valueBits));}
        static ControlBits of(SourceActionTiming.Control control){return new ControlBits(control.frame(),control.ordinal(),control.type(),Float.floatToRawIntBits(control.value()));}
    }
    /** Literal host values at the callback. These are NOT a composed native
     * world matrix, parent pointer, bone pose, or an authenticated timer+14. */
    public record HostAnchor(long xBits,long yBits,long zBits,int yawBits,int pitchBits,int scaleBits){
        public HostAnchor {finiteDouble(xBits);finiteDouble(yBits);finiteDouble(zBits);finiteFloat(yawBits);finiteFloat(pitchBits);finiteFloat(scaleBits);}
        public static HostAnchor of(double x,double y,double z,float yaw,float pitch,float scale){
            return new HostAnchor(Double.doubleToRawLongBits(x),Double.doubleToRawLongBits(y),Double.doubleToRawLongBits(z),
                    Float.floatToRawIntBits(yaw),Float.floatToRawIntBits(pitch),Float.floatToRawIntBits(scale));
        }
    }
    public sealed interface TimelineItem permits Window,Command {}
    /** List position is the within-step ordinal; afterWindows orders commands
     * around actual MODEL callbacks. No native command/handle is implied. */
    public sealed interface Command extends TimelineItem permits EntryIntent,ClearIntent {
        int afterWindows(); int sourceStep(); long generation(); String unitAtAdmission();
        ProfileId profile(); int presentationSequence(); OrdinaryContactKey contact(); HostAnchor hostAnchor();
    }
    public enum ClearReason { MC_RESPAWN, MC_CINEMATIC_REPLACEMENT }
    /** An actual host clock clear, NOT CModel destruction or native Stop.
     * Step zero is a standalone lifecycle publication, never deferred into a
     * later source tick. The remaining fields identify the clock being cleared. */
    public record ClearIntent(int afterWindows,int sourceStep,long generation,String unitAtAdmission,
            ProfileId profile,int presentationSequence,OrdinaryContactKey contact,ClearReason reason,
            HostAnchor hostAnchor) implements Command {
        public ClearIntent {
            if(afterWindows<0||afterWindows>MAX_WINDOWS||sourceStep<0||sourceStep>3
                    ||generation<=0||presentationSequence<=0)throw new IllegalArgumentException("invalid actual clear identity");
            text(unitAtAdmission);Objects.requireNonNull(profile);Objects.requireNonNull(reason);Objects.requireNonNull(hostAnchor);
        }
    }
    /** Actual MC MOVE-entry intent, not a successful C571F0/raw-slot result,
     * handle, resource snapshot, or complete native command stream. The host
     * currently exposes the resolved reaction profile, not all native failed
     * knockdown_back attempts. afterWindows preserves its exact callback order
     * even when the new action gets no MODEL opportunity in this publication. */
    public record EntryIntent(int afterWindows,int sourceStep,long generation,String unitAtAdmission,
            String requestedAction,ProfileId profile,int presentationSequence,OrdinaryContactKey contact,boolean knockdown,
            HostAnchor hostAnchor) implements Command {
        public EntryIntent {
            if(afterWindows<0||afterWindows>MAX_WINDOWS||sourceStep<1||sourceStep>3
                    ||generation<=0||presentationSequence<=0)throw new IllegalArgumentException("invalid actual entry identity");
            text(unitAtAdmission);text(requestedAction);Objects.requireNonNull(profile);Objects.requireNonNull(hostAnchor);
            boolean supported=knockdown?List.of("knockdown","knockdown_back").contains(requestedAction)
                    :List.of("hurt_melee","hurt_special").contains(requestedAction);
            if(!supported||!profile.action().equals(requestedAction)
                    &&!(knockdown&&requestedAction.equals("knockdown_back")&&profile.action().equals("knockdown")))
                throw new IllegalArgumentException("unknown/contradictory reaction entry intent");
        }
    }
    public record Window(long generation,int modelUpdate,int sourceStep,String unitAtAdmission,
            ProfileId profile,int presentationSequence,OrdinaryContactKey contact,
            int previousFrameBits,int frameBits,int terminalBits,int rateBits,boolean finished,
            List<ControlBits> crossedControls,HostAnchor hostAnchor) implements TimelineItem {
        public Window {
            if(generation<=0||modelUpdate<=0||sourceStep<1||sourceStep>3||presentationSequence<=0)
                throw new IllegalArgumentException("invalid MODEL opportunity identity");
            text(unitAtAdmission);Objects.requireNonNull(profile);Objects.requireNonNull(hostAnchor);
            finiteFloat(previousFrameBits);finiteFloat(frameBits);finiteFloat(terminalBits);finiteFloat(rateBits);
            float previousFrame=Float.intBitsToFloat(previousFrameBits),frame=Float.intBitsToFloat(frameBits),terminal=Float.intBitsToFloat(terminalBits);
            if(previousFrame<0||frame<0||frame>terminal||previousFrame>terminal||terminal!=profile.frames()-1f
                    ||Float.intBitsToFloat(rateBits)<0||finished!=(frame>=terminal))throw new IllegalArgumentException("invalid literal model frame domain");
            crossedControls=List.copyOf(crossedControls);
            if(crossedControls.size()>MAX_CONTROLS)throw new IllegalArgumentException("control overflow");
            int previous=-1,ordinal=-1;
            for(var c:crossedControls){
                if(c.frame()<previous||c.frame()==previous&&c.ordinal()<=ordinal)throw new IllegalArgumentException("control order differs");
                previous=c.frame();ordinal=c.ordinal();
            }
        }
    }
    /** Reconciliation only. An entered frame-zero action is not a MODEL window. */
    public record FinalState(boolean clockPresent,long generation,String unit,ProfileId profile,
            SourceReactionTimeline.Sample sample,Integer unitStatusRaw,int movementStateRaw){
        public FinalState {
            if(generation<0)throw new IllegalArgumentException("negative generation");text(unit);
            if(clockPresent){if(generation<=0)throw new IllegalArgumentException("unbound final clock");Objects.requireNonNull(profile);Objects.requireNonNull(sample);
                if(!Float.isFinite(sample.frame())||!Float.isFinite(sample.rate()))throw new IllegalArgumentException("nonfinite final state");}
            else if(profile!=null||sample!=null)throw new IllegalArgumentException("absent final clock has no profile/sample");
        }
    }
    public enum Fault { NONE, OWNER_MISMATCH, OUT_OF_ORDER, MISSING_MODEL_UPDATE, WINDOW_OVERFLOW, INVALID_WINDOW, INVALID_FINAL_STATE, INCOMPLETE_TICK, ENTRY_OVERFLOW, INVALID_ENTRY, COMMAND_OVERFLOW, INVALID_COMMAND }
    /** Encoding/validation can make even an incomplete scalar envelope unsafe.
     * Retain that rejected tick explicitly; it is never replayable history. */
    public record Failure(UUID actorUuid,UUID streamId,long gameTick,int entityTick,Fault fault,String reason){}
    public record Batch(UUID actorUuid,UUID streamId,long publicationSerial,long gameTick,int entityTick,
            boolean complete,Fault fault,List<Window> windows,List<? extends Command> commands,FinalState finalState){
        public Batch {
            Objects.requireNonNull(actorUuid);Objects.requireNonNull(streamId);Objects.requireNonNull(fault);Objects.requireNonNull(finalState);
            if(publicationSerial<=0||entityTick<0)throw new IllegalArgumentException("invalid publication identity");
            windows=List.copyOf(windows);commands=List.copyOf(commands);
            var entries=commands.stream().filter(EntryIntent.class::isInstance).map(EntryIntent.class::cast).toList();
            if(windows.size()>MAX_WINDOWS||commands.size()>MAX_COMMANDS||entries.size()>MAX_ENTRIES||complete!=(fault==Fault.NONE)
                    ||!complete&&(!windows.isEmpty()||!commands.isEmpty()))
                throw new IllegalArgumentException("partial/fault MODEL history is not replayable");
            long generation=0;int update=0,step=0;
            for(var w:windows){
                if(w.sourceStep()<=step||w.generation()<generation||w.generation()==generation&&w.modelUpdate()<=update)
                    throw new IllegalArgumentException("MODEL history order differs");
                generation=w.generation();update=w.modelUpdate();step=w.sourceStep();
            }
            if(generation>finalState.generation())throw new IllegalArgumentException("final generation predates a real window");
            if(!windows.isEmpty()&&finalState.clockPresent()&&generation==finalState.generation()
                    &&(finalState.sample().updates()<update||!finalState.profile().equals(windows.getLast().profile())))
                throw new IllegalArgumentException("final model clock contradicts its actual window");
            long entered=0;int entryStep=0,position=0;
            for(var entry:entries){
                if(entry.generation()<=entered||entry.sourceStep()<=entryStep||entry.afterWindows()<position
                        ||entry.afterWindows()>windows.size()
                        ||entry.afterWindows()>0&&windows.get(entry.afterWindows()-1).sourceStep()>entry.sourceStep()
                        ||entry.afterWindows()<windows.size()&&windows.get(entry.afterWindows()).sourceStep()<=entry.sourceStep()
                        ||entry.generation()>finalState.generation())throw new IllegalArgumentException("entry/MODEL order differs");
                for(int i=0;i<windows.size();i++){
                    var w=windows.get(i);
                    if(i<entry.afterWindows()&&w.generation()>=entry.generation()
                            ||i>=entry.afterWindows()&&w.generation()<entry.generation())
                        throw new IllegalArgumentException("window crossed its actual entry boundary");
                    if(w.generation()==entry.generation()&&(!w.unitAtAdmission().equals(entry.unitAtAdmission())
                            ||!w.profile().equals(entry.profile())||w.presentationSequence()!=entry.presentationSequence()
                            ||!Objects.equals(w.contact(),entry.contact())))throw new IllegalArgumentException("entry owner differs from window");
                }
                if(finalState.clockPresent()&&finalState.generation()==entry.generation()
                        &&!finalState.profile().equals(entry.profile()))throw new IllegalArgumentException("final entry profile differs");
                entered=entry.generation();entryStep=entry.sourceStep();position=entry.afterWindows();
            }
            int commandStep=0;position=0;
            for(var command:commands){
                if(command.afterWindows()<position||command.afterWindows()>windows.size()||command.sourceStep()<commandStep
                        ||command.afterWindows()>0&&windows.get(command.afterWindows()-1).sourceStep()>command.sourceStep()
                        ||command.afterWindows()<windows.size()&&windows.get(command.afterWindows()).sourceStep()<command.sourceStep()
                        ||command.generation()>finalState.generation()
                        ||command.sourceStep()==0&&(commands.size()!=1||!windows.isEmpty()||!(command instanceof ClearIntent)))
                    throw new IllegalArgumentException("command/MODEL callback order differs");
                commandStep=command.sourceStep();position=command.afterWindows();
            }
            long active=0;boolean cleared=false;Object identity=null;
            for(var item:ordered(windows,commands)){
                long current=item instanceof Window w?w.generation():((Command)item).generation();
                if(current<active||item instanceof EntryIntent&&current<=active||current==active&&cleared)
                    throw new IllegalArgumentException("cleared/replaced host clock reused in timeline");
                if(current>active){active=current;identity=null;cleared=false;}
                Object nextIdentity=ownerIdentity(item);
                if(identity!=null&&!identity.equals(nextIdentity))throw new IllegalArgumentException("command/window owner differs");
                identity=nextIdentity;if(item instanceof ClearIntent)cleared=true;
            }
            if(cleared&&finalState.clockPresent()&&finalState.generation()==active)
                throw new IllegalArgumentException("cleared clock remains present in final");
        }
        public List<EntryIntent> entries(){return commands.stream().filter(EntryIntent.class::isInstance).map(EntryIntent.class::cast).toList();}
        public List<ClearIntent> clears(){return commands.stream().filter(ClearIntent.class::isInstance).map(ClearIntent.class::cast).toList();}
        public List<TimelineItem> timeline(){
            return ordered(windows,commands);
        }
    }
    private record OwnerIdentity(String unit,ProfileId profile,int sequence,OrdinaryContactKey contact){}
    private static OwnerIdentity ownerIdentity(TimelineItem item){
        return item instanceof Window w?new OwnerIdentity(w.unitAtAdmission(),w.profile(),w.presentationSequence(),w.contact())
                :new OwnerIdentity(((Command)item).unitAtAdmission(),((Command)item).profile(),((Command)item).presentationSequence(),((Command)item).contact());
    }
    private static List<TimelineItem> ordered(List<Window> windows,List<? extends Command> commands){
        var ordered=new ArrayList<TimelineItem>(windows.size()+commands.size());int command=0;
        for(int window=0;window<=windows.size();window++){
            while(command<commands.size()&&commands.get(command).afterWindows()==window)ordered.add(commands.get(command++));
            if(window<windows.size())ordered.add(windows.get(window));
        }
        return List.copyOf(ordered);
    }
    private record Binding(SourceReactionTimeline.Clock clock,long generation,String unit,
            ProfileId profile,int presentationSequence,OrdinaryContactKey contact){}
    /** One producer per live server entity. The only bounded retained history
     * is the current three-substep publication and its last immutable batch. */
    public static final class Producer {
        private final UUID actorUuid,streamId;
        private final ArrayList<Window> windows=new ArrayList<>(MAX_WINDOWS);
        private final ArrayList<Command> commands=new ArrayList<>(MAX_COMMANDS);
        private Binding binding;
        private final java.util.WeakHashMap<SourceReactionTimeline.Clock,Long> boundOwners=new java.util.WeakHashMap<>();
        private long generation,serial,gameTick;
        private int entityTick,lastStep,lastUpdate;
        private SourceReactionTimeline.Clock lastReceiptOwner;
        private boolean open;
        private Fault fault=Fault.NONE;
        private FinalState lastFinal;
        private Batch lastBatch;
        private Failure firstUnpublishableFailure;
        public Producer(UUID actorUuid){this(actorUuid,UUID.randomUUID());}
        public Producer(UUID actorUuid,UUID streamId){this.actorUuid=Objects.requireNonNull(actorUuid);this.streamId=Objects.requireNonNull(streamId);}
        public UUID streamId(){return streamId;}
        public Batch lastBatch(){return lastBatch;}
        public Failure firstUnpublishableFailure(){return firstUnpublishableFailure;}
        public boolean open(){return open;}
        /** The host could not even construct a valid reconciliation snapshot.
         * Preserve the original publication identity and close admission; a
         * future transport must inspect this failure, never replay a suffix. */
        public void rejectUnpublishable(Throwable rejected){
            if(!open)return;
            if(firstUnpublishableFailure==null)firstUnpublishableFailure=new Failure(actorUuid,streamId,gameTick,entityTick,
                    Fault.INVALID_FINAL_STATE,rejected.getClass().getSimpleName()+": "+rejected.getMessage());
            windows.clear();commands.clear();open=false;fault=Fault.NONE;
        }
        public void activate(SourceReactionTimeline.Clock clock,String unit,int presentationSequence,OrdinaryContactKey contact){
            Objects.requireNonNull(clock);text(unit);
            if(presentationSequence<=0||contact!=null&&!actorUuid.equals(contact.targetUuid()))throw new IllegalArgumentException("reaction owner attribution differs");
            if(binding!=null&&binding.clock()==clock){
                if(!binding.unit().equals(unit)||binding.presentationSequence()!=presentationSequence||!Objects.equals(binding.contact(),contact))
                    throw new IllegalArgumentException("live reaction owner was relabelled");
                return;
            }
            if(boundOwners.containsKey(clock))throw new IllegalArgumentException("retired reaction owner cannot become a fresh generation");
            binding=new Binding(clock,Math.incrementExact(generation),unit,ProfileId.of(clock.profile()),presentationSequence,contact);
            generation=binding.generation();
            boundOwners.put(clock,generation);
        }
        /** Live owned-tick hook only. Binding an existing/out-of-tick clock is
         * still reconciliation-only and must not invent a past entry command. */
        public void activateInTick(SourceReactionTimeline.Clock clock,String unit,int presentationSequence,
                OrdinaryContactKey contact,String requestedAction,int sourceStep,HostAnchor anchor){
            if(!open)throw new IllegalStateException("actual entry outside the owned publication");
            long prior=generation;activate(clock,unit,presentationSequence,contact);
            if(generation==prior||fault!=Fault.NONE)return;
            var entries=commands.stream().filter(EntryIntent.class::isInstance).map(EntryIntent.class::cast).toList();
            if(entries.size()==MAX_ENTRIES){fail(Fault.ENTRY_OVERFLOW);return;}
            if(commands.size()==MAX_COMMANDS){fail(Fault.COMMAND_OVERFLOW);return;}
            if(!entries.isEmpty()&&sourceStep<=entries.getLast().sourceStep()){fail(Fault.OUT_OF_ORDER);return;}
            var sample=clock.sample();
            if(sample.updates()!=0||sample.frame()!=0||sample.rate()!=1
                    ||sample.stage()!=(clock.knockdown()?SourceReactionTimeline.Stage.FALLING:SourceReactionTimeline.Stage.HURT)){
                fail(Fault.INVALID_ENTRY);return;
            }
            try{commands.add(new EntryIntent(windows.size(),sourceStep,generation,unit,requestedAction,binding.profile(),
                    presentationSequence,contact,clock.knockdown(),anchor));}
            catch(IllegalArgumentException|NullPointerException invalid){fail(Fault.INVALID_ENTRY);}
        }
        public void clear(SourceReactionTimeline.Clock clock,int sourceStep,ClearReason reason,HostAnchor anchor){
            if(!open)throw new IllegalStateException("actual clear outside its observed publication");
            if(binding==null||binding.clock()!=clock){fail(Fault.OWNER_MISMATCH);return;}
            var old=binding;binding=null;
            if(fault!=Fault.NONE)return;
            if(commands.size()==MAX_COMMANDS){fail(Fault.COMMAND_OVERFLOW);return;}
            try{commands.add(new ClearIntent(windows.size(),sourceStep,old.generation(),old.unit(),old.profile(),
                    old.presentationSequence(),old.contact(),reason,anchor));}
            catch(IllegalArgumentException|NullPointerException invalid){fail(Fault.INVALID_COMMAND);}
        }
        public void begin(long gameTick,int entityTick){
            if(open||!windows.isEmpty()||!commands.isEmpty())throw new IllegalStateException("MODEL publication still open");
            if(entityTick<0)throw new IllegalArgumentException("negative entity tick");
            this.gameTick=gameTick;this.entityTick=entityTick;lastStep=0;open=true;
        }
        private void fail(Fault value){if(fault==Fault.NONE)fault=value;windows.clear();commands.clear();}
        public void append(int sourceStep,SourceReactionTimeline.ModelReceipt receipt,HostAnchor hostAnchor){
            if(!open)throw new IllegalStateException("MODEL opportunity outside an owned tick");
            Objects.requireNonNull(receipt);
            if(fault!=Fault.NONE)return;
            if(binding==null||binding.clock()!=receipt.owner()){fail(Fault.OWNER_MISMATCH);return;}
            if(sourceStep<1||sourceStep>3||sourceStep<=lastStep
                    ||lastReceiptOwner==receipt.owner()&&receipt.update()<=lastUpdate){fail(Fault.OUT_OF_ORDER);return;}
            if(receipt.update()!=(lastReceiptOwner==receipt.owner()?lastUpdate+1:1)){fail(Fault.MISSING_MODEL_UPDATE);return;}
            if(windows.size()==MAX_WINDOWS){fail(Fault.WINDOW_OVERFLOW);return;}
            try{
                windows.add(new Window(binding.generation(),receipt.update(),sourceStep,binding.unit(),binding.profile(),
                        binding.presentationSequence(),binding.contact(),Float.floatToRawIntBits(receipt.previousFrame()),
                        Float.floatToRawIntBits(receipt.frame()),Float.floatToRawIntBits(receipt.terminal()),Float.floatToRawIntBits(receipt.rate()),
                        receipt.finished(),receipt.crossedControls().stream().map(ControlBits::of).toList(),hostAnchor));
                lastStep=sourceStep;lastReceiptOwner=receipt.owner();lastUpdate=receipt.update();
            }catch(IllegalArgumentException|NullPointerException invalid){fail(Fault.INVALID_WINDOW);}
        }
        public FinalState finalState(SourceReactionTimeline.Clock clock,String unit,Integer unitStatusRaw,int movementStateRaw){
            if(clock==null)return new FinalState(false,generation,unit,null,null,unitStatusRaw,movementStateRaw);
            if(binding==null||binding.clock()!=clock)throw new IllegalArgumentException("final clock is not the activated owner");
            return new FinalState(true,binding.generation(),unit,binding.profile(),clock.sample(),unitStatusRaw,movementStateRaw);
        }
        /** A final-only entry has no synthetic MODEL window, and no partial
         * history is delayed into a later publication.
         * A null return means no reaction publication, not an empty event. */
        public Batch finish(FinalState finalState){
            if(!open)throw new IllegalStateException("MODEL publication is not open");
            try{
                Objects.requireNonNull(finalState);
                boolean reactionRelevant=!windows.isEmpty()||!commands.isEmpty()||fault!=Fault.NONE||binding!=null&&(
                        finalState.clockPresent()&&finalState.sample().stage()!=SourceReactionTimeline.Stage.DONE
                        ||lastFinal==null||lastFinal.clockPresent()&&lastFinal.sample().stage()!=SourceReactionTimeline.Stage.DONE
                        ||finalState.generation()!=lastFinal.generation());
                boolean publish=fault!=Fault.NONE||!windows.isEmpty()||!commands.isEmpty()||reactionRelevant&&!finalState.equals(lastFinal);
                if(!publish)return null;
                lastBatch=new Batch(actorUuid,streamId,Math.incrementExact(serial),gameTick,entityTick,fault==Fault.NONE,fault,
                        fault==Fault.NONE?windows:List.of(),fault==Fault.NONE?commands:List.of(),finalState);
                serial=lastBatch.publicationSerial();lastFinal=finalState;return lastBatch;
            }catch(RuntimeException rejected){
                rejectUnpublishable(rejected);
                throw new IllegalStateException("MODEL publication rejected; original tick retained in producer failure",rejected);
            }finally{windows.clear();commands.clear();open=false;fault=Fault.NONE;}
        }
        /** A failed scheduler cannot leave events to merge into a later tick. */
        public Batch abort(FinalState observedFinal){if(!open)return null;fail(Fault.INCOMPLETE_TICK);return finish(observedFinal);}
    }
}
