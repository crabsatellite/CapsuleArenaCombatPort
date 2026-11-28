package dev.combatcontent.runtime;

import dev.combatcontent.protocol.Guidance;
import dev.combatcontent.bridge.GuidanceDocuments;
import dev.combatcontent.kernel.*;
import dev.combatcontent.kernel.Momentum.Vector;
import java.util.Objects;

/** One guided projectile's state. Host supplies a fresh target delta and resolves
 * world contact AFTER EACH advance; this owner never batches delayed hits. */
public final class GuidedFlight {
    public record State(double turn,boolean armed,boolean released,long updates,double rangeLimit){
        public State{if(!Double.isFinite(turn)||updates<0||updates>1_000_000||!Double.isFinite(rangeLimit)||rangeLimit<=0)throw new IllegalArgumentException("invalid guided-flight state");}
    }
    public record Advance(Vector direction,Vector secondaryAxis,boolean releasedNow,State state){}
    private final Guidance definition;
    private final AngularSteering.Angles angles;
    private final AngularSteering.Geometry geometry;
    private State state;
    public GuidedFlight(Guidance definition,double rangeLimit){this(definition,new State(0,false,false,0,rangeLimit));}
    public GuidedFlight(Guidance definition,State state){this.definition=Objects.requireNonNull(definition);angles=GuidanceDocuments.angles(definition);geometry=GuidanceDocuments.geometry(definition);this.state=Objects.requireNonNull(state);}
    public State state(){return state;}
    public Advance advance(Vector direction,Vector targetDelta,double travelled){
        Objects.requireNonNull(direction);if(!Double.isFinite(travelled)||travelled<0||state.updates()==1_000_000)throw new IllegalArgumentException("bounded flight history required");
        if(state.released()||targetDelta==null){state=new State(state.turn(),state.armed(),state.released(),state.updates()+1,state.rangeLimit());return new Advance(direction,null,false,state);}
        double distance=Math.sqrt(targetDelta.x()*targetDelta.x()+targetDelta.y()*targetDelta.y()+targetDelta.z()*targetDelta.z());boolean armed=state.armed()||distance<definition.armDistanceBlocks();
        var step=AngularSteering.step(direction,targetDelta,state.turn(),angles,geometry,armed);double limit=step.release()&&definition.release().mode().equals("fixed_range")?travelled+definition.release().remainingRangeBlocks():state.rangeLimit();
        state=new State(step.turn(),armed,step.release(),state.updates()+1,limit);return new Advance(step.direction(),step.secondaryAxis(),step.release(),state);
    }
}
