package dev.combatcontent.runtime;

import dev.combatcontent.protocol.Guidance;
import dev.combatcontent.kernel.Momentum.Vector;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GuidedFlightTest {
    private Guidance definition(String release){return new Guidance(3,new Guidance.Angles(.1,.2,2.8,0),new Guidance.Geometry(1e-12,1e-4,.999),10,new Guidance.Release(release,release.equals("fixed_range")?7:0),new Guidance.Target("nearest_visible_living",30));}
    @Test void oneOwnerRestoresWithoutReplayingAndReleasePolicyIsExplicit(){
        var flight=new GuidedFlight(definition("fixed_range"),40);flight.advance(new Vector(0,0,1),new Vector(8,0,0),0);var snapshot=flight.state();var restored=new GuidedFlight(definition("fixed_range"),snapshot);
        var a=flight.advance(new Vector(0,0,1),new Vector(8,0,0),2);assertEquals(a,restored.advance(new Vector(0,0,1),new Vector(8,0,0),2));assertTrue(a.releasedNow());assertEquals(9,a.state().rangeLimit());assertEquals(2,a.state().updates());
        var continued=flight.advance(a.direction(),new Vector(-8,0,0),3);assertEquals(a.direction(),continued.direction());assertTrue(continued.state().released());assertFalse(continued.releasedNow());assertEquals(9,continued.state().rangeLimit());
    }
    @Test void missingTargetAndReadOnlySnapshotsDoNotAcquireOrMoveAWorld(){
        var flight=new GuidedFlight(definition("keep_range"),40);var initial=flight.state();assertEquals(initial,flight.state());var moved=flight.advance(new Vector(0,0,1),null,0);assertEquals(new Vector(0,0,1),moved.direction());assertEquals(0,moved.state().turn());assertEquals(40,moved.state().rangeLimit());assertFalse(moved.state().armed());
        assertThrows(IllegalArgumentException.class,()->new GuidedFlight.State(Double.NaN,false,false,0,40));
    }
}
