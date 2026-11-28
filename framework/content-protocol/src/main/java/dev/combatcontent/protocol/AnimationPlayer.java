package dev.combatcontent.protocol;

import java.util.*;

/** One explicit action instance. Rendering may sample it; it never owns gameplay time. */
public final class AnimationPlayer {
    public record Event(long epoch,long cycle,int ordinal,ContentId event){}
    public record Snapshot(long epoch,ContentId action,ContentId animation,double tick,boolean finished){}
    private AnimationDocument clip;
    private ContentId action;
    private boolean loop;
    private double elapsed,rate;
    private long epoch;

    public List<Event> start(ContentId nextAction,AnimationDocument next,boolean looping,double speed,boolean retain){
        Objects.requireNonNull(nextAction);Objects.requireNonNull(next);validateRate(speed);
        if(retain){
            if(clip==null||!action.equals(nextAction)||!clip.equals(next)||loop!=looping)
                throw ProtocolJson.bad("retain requires the same admitted action, clip and loop mode");
            rate=speed;return List.of();
        }
        if(epoch==Long.MAX_VALUE)throw new IllegalStateException("action epoch exhausted");
        epoch++;clip=next;action=nextAction;loop=looping;elapsed=0;rate=speed;
        var result=new ArrayList<Event>();
        for(int i=0;i<clip.markers().size();i++)if(clip.markers().get(i).tick()==0)result.add(new Event(epoch,0,i,clip.markers().get(i).event()));
        return List.copyOf(result);
    }
    public List<Event> advanceSeconds(double seconds){
        requireActive();return advanceTicks(seconds*clip.ticksPerSecond());
    }
    public List<Event> advanceTicks(double ticks){
        requireActive();
        if(!Double.isFinite(ticks)||ticks<0)throw ProtocolJson.bad("nonnegative finite delta required");
        double next=elapsed+ticks*rate;
        if(!Double.isFinite(next))throw ProtocolJson.bad("animation elapsed overflow");
        if(!loop)next=Math.min(next,clip.sampleDuration());
        long first=loop?(long)Math.floor(elapsed/clip.sampleDuration()):0,last=loop?(long)Math.floor(next/clip.sampleDuration()):0;
        if(last==Long.MAX_VALUE||last-first>1024)throw ProtocolJson.bad("animation loop-step budget");
        var result=new ArrayList<Event>();
        for(long cycle=first;cycle<=last;cycle++)for(int i=0;i<clip.markers().size();i++){
            var marker=clip.markers().get(i);double absolute=cycle*(double)clip.sampleDuration()+marker.tick();
            if(absolute>elapsed&&absolute<=next){
                if(result.size()>=4096)throw ProtocolJson.bad("animation event-step budget");
                result.add(new Event(epoch,cycle,i,marker.event()));
            }
        }
        elapsed=next;return List.copyOf(result);
    }
    public Snapshot snapshot(){
        requireActive();return new Snapshot(epoch,action,clip.id(),loop?elapsed%clip.sampleDuration():elapsed,!loop&&elapsed>=clip.sampleDuration());
    }
    public void stop(){clip=null;action=null;elapsed=0;rate=0;}
    public boolean active(){return clip!=null;}
    private static void validateRate(double rate){if(!Double.isFinite(rate)||rate<0)throw ProtocolJson.bad("finite nonnegative rate required");}
    private void requireActive(){if(clip==null)throw new IllegalStateException("no admitted animation action");}
}
