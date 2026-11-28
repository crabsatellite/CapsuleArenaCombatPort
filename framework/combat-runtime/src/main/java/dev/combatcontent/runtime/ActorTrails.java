package dev.combatcontent.runtime;

import dev.combatcontent.kernel.*;
import dev.combatcontent.protocol.*;
import java.util.*;

/** Server control owner only. Geometry/poses are never fabricated or serialized by this object. */
public final class ActorTrails {
    public record Resource(String key,String form,int slot,TrailBinding binding,TrailDocument document){
        public RibbonTrail.Profile profile(){return new RibbonTrail.Profile(document.interpolationDistance(),document.decayPerUpdate(),document.centerColor(),document.edgeColor(),document.texture()!=null,document.capacityPairs(),document.compactDeadVertices());}
    }
    public record Control(long epoch,PlaybackLatch.State playback){public Control{Objects.requireNonNull(playback);if(epoch<0||(epoch==0)!=(playback.commandSerial()==0))throw new IllegalArgumentException("ribbon action/control identity differs");}}
    private final ActorProgram program;
    private Map<String,Control> state;
    static Map<String,Resource> resources(ActorProgram program){
        var result=new LinkedHashMap<String,Resource>();program.forms().forEach((form,assembly)->{for(int slot=0;slot<assembly.document().weapons().size();slot++)for(var binding:assembly.document().weapons().get(slot).trailBindings()){String key=form+"|"+slot+"|"+binding.id();if(result.putIfAbsent(key,new Resource(key,form,slot,binding,assembly.pack().trails().get(binding.trail())))!=null)throw new IllegalArgumentException("duplicate actor ribbon instance");}});
        if(result.size()>128)throw new IllegalArgumentException("actor ribbon resource budget exceeded");return Collections.unmodifiableMap(result);
    }
    ActorTrails(ActorProgram program){this.program=program;var initial=new TreeMap<String,Control>();program.trailResources().keySet().forEach(key->initial.put(key,new Control(0,PlaybackLatch.State.initial())));state=Collections.unmodifiableMap(initial);}
    Map<String,Control> snapshot(){return state;}
    void signal(String form,int slot,long epoch,ContentId signal){
        var candidate=new TreeMap<>(state);boolean changed=false;
        for(var r:program.trailResources().values())if(r.form().equals(form)&&r.slot()==slot){Boolean play=signal.equals(r.binding().playSignal())?Boolean.TRUE:signal.equals(r.binding().stopSignal())?Boolean.FALSE:null;if(play!=null){var previous=candidate.get(r.key());candidate.put(r.key(),new Control(epoch,previous.playback().command(play)));changed=true;}}
        if(changed)state=Collections.unmodifiableMap(candidate);
    }
    void stopAction(String form,int slot,long epoch){stopMatching(r->r.form().equals(form)&&r.slot()==slot&&state.get(r.key()).epoch()==epoch);}
    void stopAll(){stopMatching(r->true);}
    private void stopMatching(java.util.function.Predicate<Resource> predicate){var candidate=new TreeMap<>(state);boolean changed=false;for(var r:program.trailResources().values()){var prior=candidate.get(r.key());if(predicate.test(r)&&prior.playback().playing()){candidate.put(r.key(),new Control(prior.epoch(),prior.playback().command(false)));changed=true;}}if(changed)state=Collections.unmodifiableMap(candidate);}
    Map<String,Control> prepareRestore(ActorExecution.View view){
        if(view.trails()==null||!view.trails().keySet().equals(program.trailResources().keySet()))throw new IllegalArgumentException("actor ribbon snapshot domain differs");var candidate=new TreeMap<String,Control>();String form=view.forms()==null?program.initialForm():view.forms().form();
        for(var r:program.trailResources().values()){
            var value=Objects.requireNonNull(view.trails().get(r.key()));if(value.epoch()>view.actionEpoch())throw new IllegalArgumentException("ribbon action epoch is ahead of actor");boolean current=r.form().equals(form)&&view.actionWeapon()==r.slot()&&view.action()!=null&&!view.stopped();boolean expected=false;
            if(current&&view.action().step()>0)for(var control:program.form(form).pack().actions().get(program.form(form).document().weapons().get(r.slot()).action()).controls())if(control.frame()<=view.action().frame()&&control instanceof ActionDocument.Signal signal){if(signal.event().equals(r.binding().playSignal()))expected=true;else if(signal.event().equals(r.binding().stopSignal()))expected=false;}
            if(value.playback().playing()&&(!current||value.epoch()!=view.actionEpoch())||current&&(value.playback().playing()!=expected||expected&&value.epoch()!=view.actionEpoch()))throw new IllegalArgumentException("ribbon playback has another action owner/cursor");candidate.put(r.key(),value);
        }
        return Collections.unmodifiableMap(candidate);
    }
    void adopt(Map<String,Control> prepared){state=prepared;}
}
