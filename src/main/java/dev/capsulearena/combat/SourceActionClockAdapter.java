package dev.capsulearena.combat;

import dev.combatcontent.kernel.SampledActionClock;
import dev.combatcontent.protocol.*;
import dev.combatcontent.bridge.ActionClockDocuments;
import java.util.*;

/** Private OBS/MC adapter. Original opcodes, cadence and packed snapshots never enter the shared kernel. */
final class SourceActionClockAdapter {
    static final SampledActionClock.Timing TIMING=new SampledActionClock.Timing(1f/ArenaTimebase.SOURCE_UPDATES_PER_SECOND,30.0,0x10000);
    private record Key(SourceActionTiming.Profile profile,int frames){}
    private static final Map<Key,ActionDocument> DOCUMENTS=new LinkedHashMap<>(256,.75f,true);
    static void clearDocuments(){synchronized(DOCUMENTS){DOCUMENTS.clear();}}
    private SourceActionClockAdapter(){}
    static SampledActionClock.Definition<SourceActionTiming.Control> definition(SourceActionTiming.Profile profile,int inclusiveFrames){
        return ActionClockDocuments.definition(document(profile,inclusiveFrames),SourceActionClockAdapter::control);
    }
    static ActionDocument document(SourceActionTiming.Profile profile,int inclusiveFrames){
        var key=new Key(profile,inclusiveFrames);synchronized(DOCUMENTS){var found=DOCUMENTS.get(key);if(found!=null)return found;}
        var controls=new ArrayList<ActionDocument.Control>();
        for(var c:profile.controls()){
            if(c.type()==17)controls.add(new ActionDocument.Rate(c.frame(),c.ordinal(),c.value()));
            else if(c.type()==18){int count=((int)c.value())&0xffff;controls.add(new ActionDocument.Gate(c.frame(),c.ordinal(),count,count!=0));}
            else controls.add(new ActionDocument.Signal(c.frame(),c.ordinal(),new ContentId(switch(c.type()){
                case 12->"compat:message";case 15->"compat:move/forward";case 16->"compat:move/right";case 27->"compat:move/up";default->throw new IllegalArgumentException("unsupported private control");
            }),Map.of(c.type()==12?"value":"amount",c.value())));
        }
        // Private opaque content identity; original names/ABI remain in the source
        // profile/provenance, never required by the independent document/runtime.
        var id=new ContentId("compat:action/"+FolderPack.sha256((profile.toString()+"/"+inclusiveFrames).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        var document=new ActionDocument(id,inclusiveFrames-1,new ActionDocument.Timing(TIMING.secondsPerStep(),TIMING.framesPerSecond(),TIMING.counterPeriod()),controls);
        synchronized(DOCUMENTS){var found=DOCUMENTS.get(key);if(found!=null)return found;DOCUMENTS.put(key,document);while(DOCUMENTS.size()>256)DOCUMENTS.remove(DOCUMENTS.keySet().iterator().next());}
        return document;
    }
    private static SourceActionTiming.Control control(ActionDocument.Control c){
        if(c instanceof ActionDocument.Rate r)return new SourceActionTiming.Control(c.frame(),c.ordinal(),17,r.value());
        if(c instanceof ActionDocument.Gate g)return new SourceActionTiming.Control(c.frame(),c.ordinal(),18,g.steps());
        var s=(ActionDocument.Signal)c;int type=switch(s.event().value()){
            case "compat:message"->12;case "compat:move/forward"->15;case "compat:move/right"->16;case "compat:move/up"->27;default->throw new IllegalArgumentException("unsupported private signal ABI");
        };
        String parameter=type==12?"value":"amount";
        if(!s.parameters().keySet().equals(Set.of(parameter)))throw new IllegalArgumentException("private signal parameters differ");
        return new SourceActionTiming.Control(c.frame(),c.ordinal(),type,s.parameters().get(parameter));
    }
    static SampledActionClock<SourceActionTiming.Control> clock(SourceActionTiming.Profile profile,int frames,float rate){
        return new SampledActionClock<>(definition(profile,frames),rate);
    }
    static SampledActionClock.State state(SourceOwnerAxisMotionCursor.Snapshot s){
        return new SampledActionClock.State(s.sourceUpdate(),s.frame(),s.rate(),s.cachedActionRate(),s.stopTarget(),s.stopCounter(),s.writerSerial());
    }
    static SourceOwnerAxisMotionCursor.Snapshot snapshot(SampledActionClock.State s){
        return new SourceOwnerAxisMotionCursor.Snapshot(s.step(),s.frame(),s.rate(),s.resumeRate(),s.gateTarget(),s.gateCounter(),s.writerRevision());
    }
    static SourceOwnerAxisMotionCursor.Receipt receipt(SampledActionClock.Outcome<SourceActionTiming.Control> step){
        var messages=new ArrayList<SourceActionTiming.Message>();var motions=new ArrayList<SourceActionTiming.Motion>();
        for(var entry:step.applied()){
            var c=entry.payload();
            if(c.type()==12)messages.add(new SourceActionTiming.Message(step.step(),c.frame(),c.ordinal(),c.message()));
            else if(c.type()==15||c.type()==16||c.type()==27)motions.add(new SourceActionTiming.Motion(step.step(),c.frame(),c.ordinal(),c.type(),c.value()));
        }
        return new SourceOwnerAxisMotionCursor.Receipt(step.step(),step.previousFrame(),step.frame(),step.rate(),messages,motions,step.terminal());
    }
}
