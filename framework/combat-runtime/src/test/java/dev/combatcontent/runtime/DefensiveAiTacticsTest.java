package dev.combatcontent.runtime;

import org.junit.jupiter.api.Test;
import java.util.List;
import static dev.combatcontent.runtime.DefensiveAiTactics.*;
import static org.junit.jupiter.api.Assertions.*;

class DefensiveAiTacticsTest {
    private static final Vector ORIGIN=new Vector(0,0,0),FRONT=new Vector(0,0,1);
    @Test void crossfireReducesRearExposureBeforeWeightAndTurningCost(){
        var threats=List.of(new Threat(new Vector(0,0,500),1.8f),new Threat(new Vector(0,0,-500),.1f));
        var face=facing(ORIGIN,FRONT,threats);
        assertTrue(face.valid());assertEquals(0,face.rearExposure(),.00001);
        assertEquals(1,Math.abs(face.direction().x()),.00001);
        assertTrue(position(ORIGIN,FRONT,threats,240).relocate());
    }
    @Test void rearAndSideShieldsAreConditionalOnCurrentCoverageHealthAndIncomingType(){
        var threats=List.of(new Threat(new Vector(0,0,100),1.8f));var face=facing(ORIGIN,FRONT,threats);
        var rear=shieldFacing(ORIGIN,FRONT,face,threats,new Vector(0,0,100),new Shield(true,2,0),true,1);
        assertEquals(-1,rear.z(),.00001);
        var side=shieldFacing(ORIGIN,FRONT,face,threats,new Vector(0,0,100),new Shield(true,4,2),true,2);
        assertEquals(-1,side.x(),.00001);
        assertEquals(face.direction(),shieldFacing(ORIGIN,FRONT,face,threats,FRONT,new Shield(false,2,0),true,1));
        assertEquals(face.direction(),shieldFacing(ORIGIN,FRONT,face,threats,FRONT,new Shield(true,2,2),true,1));
    }
    @Test void sourceTurnsRemainBoundedAcrossSlowTicksAndInvalidClocks(){
        assertEquals(14.4f,turnDegrees(FRONT,new Vector(1,0,0),900,16),.00001);
        assertEquals(15,turnDegrees(FRONT,new Vector(1,0,0),900,5000));
        assertEquals(0,turnDegrees(FRONT,new Vector(1,0,0),900,Double.NaN));
    }
}
