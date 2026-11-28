package dev.capsulearena.movement;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** MC60Hz adapter's ordered scene-root owner. This scheduler is not a native
 * collision provider or a replacement for the raw controller descriptors.
 * Every reached controller writes the same root; host travel consumes one
 * complete three-step delta. Partial histories cannot be committed/retried. */
public final class SourceUnitStepTransaction {
    public enum Phase { MODEL,MOVE,ATTACK,SHIP,JUMP,CONTACT,TERRAIN }
    public record Trace(long sourceUpdate,int sourceStep,Phase phase,SourceJumpStartRoot.Position before,
                        SourceJumpStartRoot.Position after) {}
    public record Commit(long minecraftTick,SourceJumpStartRoot.Position initial,
                         SourceJumpStartRoot.Position terminal,double dx,double dy,double dz,
                         List<Trace> trace) {
        public Commit {trace=List.copyOf(trace);}
    }
    private final List<Trace> trace=new ArrayList<>(21);
    private SourceJumpStartRoot.Root root;
    private SourceJumpStartRoot.Position initial;
    private long tick,lastTick=Long.MIN_VALUE,sourceUpdate,expectedRootRevision;
    private int step,nextPhase;
    private boolean active,inCallback,failed;

    public void begin(long minecraftTick,SourceJumpStartRoot.Position observedRoot){
        if(active||failed||lastTick!=Long.MIN_VALUE&&minecraftTick!=lastTick+1)
            throw poison("source root epoch skipped, repeated or incomplete");
        initial=Objects.requireNonNull(observedRoot);root=new SourceJumpStartRoot.Root(initial);
        tick=minecraftTick;lastTick=minecraftTick;step=1;nextPhase=0;expectedRootRevision=root.revision();trace.clear();active=true;
    }
    public void run(int sourceStep,Phase phase,Consumer<SourceJumpStartRoot.Root> body){
        if(!active||failed||inCallback||sourceStep!=step||nextPhase>=Phase.values().length
                ||phase!=Phase.values()[nextPhase])throw poison("source root phase missing, repeated or out of order");
        if(root.revision()!=expectedRootRevision)throw poison("source root was written outside its controller phase");
        if(phase==Phase.MODEL)sourceUpdate=Math.incrementExact(sourceUpdate);
        var before=root.position();inCallback=true;
        try{
            Objects.requireNonNull(body).accept(root);
            if(failed)throw new IllegalStateException("root callback concealed an incomplete source history");
            expectedRootRevision=root.revision();
            trace.add(new Trace(sourceUpdate,step,phase,before,root.position()));nextPhase++;
            if(nextPhase==Phase.values().length){nextPhase=0;step++;}
        }catch(RuntimeException|Error error){failed=true;throw error;}
        finally{inCallback=false;}
    }
    public Commit commit(){
        if(!active||failed||inCallback||step!=4||nextPhase!=0)throw poison("cannot commit partial source root");
        if(root.revision()!=expectedRootRevision)throw poison("source root was written after its last phase");
        var end=root.position();active=false;
        return new Commit(tick,initial,end,((double)end.x()-initial.x())/40.0,
                ((double)end.y()-initial.y())/40.0,((double)end.z()-initial.z())/40.0,trace);
    }
    public boolean valid(){return !failed;}
    /** Monotonic across MC ticks, unlike the local1..3 sourceStep. */
    public long sourceUpdate(){
        if(!active||!inCallback||failed)throw poison("source update identity read outside an active phase");
        return sourceUpdate;
    }
    public List<Trace> trace(){return List.copyOf(trace);}
    private IllegalStateException poison(String why){failed=true;return new IllegalStateException(why);}
}
