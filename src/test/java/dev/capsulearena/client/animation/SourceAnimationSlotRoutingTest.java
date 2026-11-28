package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceAnimationSlotRoutingTest {
    @Test void everyFullNativeWrapperObservationMatchesRoutingAndDependentHandlePolicy()throws Exception {
        int rows=0;
        for(String line:Files.readAllLines(Path.of(("build/native/"+ContentIdentity.researchPrefix()+"animation-slot.stdout.csv")))){
            if(!line.startsWith("slot,"))continue;var r=line.split(",");
            int type=Integer.parseInt(r[1]),move=Integer.parseInt(r[2]),overlay=Integer.parseInt(r[3]);
            boolean force=r[4].equals("1"),same=r[5].equals("1");int handle=Integer.parseInt(r[6]);
            var expected=SourceAnimationSlotRouting.resolve(type,move!=0,overlay!=0,force,same);
            assertEquals(Integer.parseInt(r[10]),expected.modelPart());
            assertEquals(Integer.parseInt(r[12])!=0,expected.compareOverlayName());
            int[] handles={37,move,overlay};if(expected.clearMovement())handles[1]=0;if(expected.clearOverlay())handles[2]=0;handles[expected.wrapperSlot()]=handle;
            for(int i=0;i<3;i++)assertEquals(Integer.parseInt(r[14+i]),handles[i]);rows++;
        }
        assertEquals(1152,rows);
    }
    @Test void distinctMovementDoesNotDestroyTheAttackOverlay(){
        var result=SourceAnimationSlotRouting.resolve(2,true,true,false,false);
        assertFalse(result.clearOverlay());assertEquals(2,result.modelPart());
        assertTrue(SourceAnimationSlotRouting.resolve(2,true,true,false,true).clearOverlay());
        assertEquals(0,SourceAnimationSlotRouting.resolve(3,false,true,false,false).modelPart());
        assertEquals(3,SourceAnimationSlotRouting.resolve(4,true,true,false,false).modelPart());
        assertEquals(3,SourceAnimationSlotRouting.resolve(4,false,false,false,false).modelPart());
    }
}
