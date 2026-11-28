package dev.combatcontent.kernel;

import dev.combatcontent.kernel.Momentum.Vector;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AngularSteeringTest {
    private final AngularSteering.Geometry geometry=new AngularSteering.Geometry(1e-12,1e-4,.999);
    private final AngularSteering.Angles angles=new AngularSteering.Angles(.01,.1,2.8,.15);
    @Test void deadbandDecaysWithoutRotatingAndReleaseRequiresArmedSaturation(){
        var aligned=AngularSteering.step(new Vector(0,0,1),new Vector(0,0,10),0,angles,geometry,false);assertEquals(-.01,aligned.turn());assertEquals(new Vector(0,0,1),aligned.direction());assertNull(aligned.secondaryAxis());
        var turning=AngularSteering.step(new Vector(0,0,1),new Vector(1,0,0),.1,angles,geometry,true);assertTrue(turning.release());assertEquals(.1,turning.turn());assertTrue(turning.direction().x()>0);assertNotNull(turning.secondaryAxis());
        assertFalse(AngularSteering.step(new Vector(0,0,1),new Vector(1,0,0),.1,angles,geometry,false).release());
        assertFalse(AngularSteering.step(new Vector(0,0,1),new Vector(1,0,0),.1,new AngularSteering.Angles(.01,.1,0,.15),geometry,true).release());
    }
    @Test void explicitNormalizationFloorAndAntiparallelReferenceAreNotHiddenHostDefaults(){
        var tiny=AngularSteering.step(new Vector(1e-5,0,0),new Vector(0,0,1),0,angles,geometry,false);assertEquals(new Vector(0,0,0),tiny.direction());
        var step=AngularSteering.step(new Vector(0,0,1),new Vector(0,0,-1),0,angles,geometry,false);assertTrue(Math.abs(step.direction().x())>0);assertNotNull(step.secondaryAxis());
        assertEquals(new Vector(0,0,1),AngularSteering.step(null,null,-2,angles,geometry,false).direction());assertThrows(IllegalArgumentException.class,()->new AngularSteering.Geometry(-1,0,.9));assertThrows(IllegalArgumentException.class,()->new AngularSteering.Angles(-1,1,1,1));
    }
}
