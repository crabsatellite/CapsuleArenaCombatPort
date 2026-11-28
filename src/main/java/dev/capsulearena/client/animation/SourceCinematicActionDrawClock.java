package dev.capsulearena.client.animation;

import dev.capsulearena.combat.SourceActionTiming;
import dev.capsulearena.combat.SourceCinematicTimeline;
import dev.capsulearena.data.UnitDefinition;

/** Read-only projection of the ALREADY authoritative selected-action SCP
 * clock. No render-delta timer, script execution or physical motion dispatch.
 * In particular STOPDELAY belongs to this same compiled action plan, not to
 * the ordinary attack's unrelated raw-playback snapshot. */
public final class SourceCinematicActionDrawClock {
    private SourceCinematicActionDrawClock(){}
    public record Sample(SourceActionTiming.Profile profile,int actionIndex,double sourceUpdates,float frame,float rate){}
    private record Resolved(SourceActionTiming.Profile profile,int actionIndex,SourceActionTiming.Plan plan,int age){}
    /** Unheld projection at one partial tick (OBS root-control checks, partial tick 0). */
    public static Sample sample(UnitDefinition.CombatWeapon weapon,SourceCinematicTimeline.ClockSnapshot clock,
            String token,String model,String animation,int actualFrames,float partialTick){
        var resolved=resolve(weapon,clock,token,model,animation,actualFrames,partialTick);
        if(resolved==null)return null;
        return project(resolved.profile(),resolved.actionIndex(),resolved.plan(),resolved.age(),partialTick);
    }
    static Sample project(SourceActionTiming.Profile profile,int actionIndex,SourceActionTiming.Plan plan,
            int age,float partialTick){
        double updates=Math.min(plan.terminalSourceUpdate(),SourceActionTiming.clientDrawSourceUpdates(age,partialTick));
        return new Sample(profile,actionIndex,updates,plan.delayedFrameAtSourceUpdates(updates),plan.delayedRateAtSourceUpdates(updates));
    }
    /** The model draw. Same projection, held within one cinematic epoch and action: when the
     * client tick rolls over before the next replicated clock snapshot, the partial tick falls back
     * and the unheld age would rewind. The original draws no partial ticks; this only removes the
     * Minecraft artifact, like the single-action, reaction and ranged-preparation clocks. */
    public static Sample sampleHeld(SourceActionDrawClock hold,String form,UnitDefinition.CombatWeapon weapon,
            SourceCinematicTimeline.ClockSnapshot clock,String token,String model,String animation,
            int actualFrames,float partialTick){
        if(hold==null||form==null)return null;
        var resolved=resolve(weapon,clock,token,model,animation,actualFrames,partialTick);
        if(resolved==null)return null;
        return projectHeld(hold,form,clock.epoch(),animation,resolved.profile(),resolved.actionIndex(),
                resolved.plan(),resolved.age(),partialTick);
    }
    static Sample projectHeld(SourceActionDrawClock hold,String form,long clockEpoch,String animation,
            SourceActionTiming.Profile profile,int actionIndex,SourceActionTiming.Plan plan,int age,float partialTick){
        var drawn=hold.sample(new SourceActionDrawClock.Epoch(form+"@"+clockEpoch,actionIndex,animation),plan,age,partialTick);
        return new Sample(profile,actionIndex,drawn.sourceUpdates(),drawn.frame(),drawn.rate());
    }
    private static Resolved resolve(UnitDefinition.CombatWeapon weapon,SourceCinematicTimeline.ClockSnapshot clock,
            String token,String model,String animation,int actualFrames,float partialTick){
        if(weapon==null||clock==null||token==null||animation==null||actualFrames<=0
                ||!Float.isFinite(partialTick)||partialTick<0||partialTick>1)return null;
        var timeline=weapon.getSourceCinematicTimeline(clock.initialRemainingTicks20());
        if(timeline==null)return null;
        int index=timeline.actionIndexAt(clock.sourceUpdate());
        if(index<0||index>=timeline.gate().actions().size()
                ||!timeline.gate().actions().get(index).token().equals(token))return null;
        var profile=weapon.getSourceActionControls().get(token);
        int frames=weapon.getSourceAnimationFrames().getOrDefault(token,0);
        Float entryRate=weapon.getSourceAnimationPlaybackRates().get(token);
        if(profile==null||!profile.model().equals(model)||!profile.animation().equals(animation)
                ||frames!=actualFrames||entryRate==null)return null;
        var plan=SourceActionTiming.resolveSampled(profile,frames,entryRate,true);
        if(plan==null||plan.terminalSourceUpdate()!=timeline.actionSourceUpdates().get(index))return null;
        int start=-1;
        for(var action:timeline.actions())if(action.index()==index&&action.sourceUpdate()<=clock.sourceUpdate())start=action.sourceUpdate();
        if(start<0)return null;
        return new Resolved(profile,index,plan,clock.sourceUpdate()-start);
    }
}
