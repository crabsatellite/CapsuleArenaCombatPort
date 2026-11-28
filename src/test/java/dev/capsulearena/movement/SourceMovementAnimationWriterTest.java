package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;
import static dev.capsulearena.movement.SourceMovementAnimationWriter.Truth.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceMovementAnimationWriterTest {
    private SourceMovementAnimationWriter.Gates gate(int b38,SourceMovementAnimationWriter.Truth loop,int direction,int spec,int terrain,SourceMovementAnimationWriter.Truth contact){
        return new SourceMovementAnimationWriter.Gates(NO,NO,loop,NO,b38,YES,direction,spec,terrain,contact);
    }
    @Test void waitUsesIndependentTerrainContactAndShortCircuitsIrrelevantUnknowns(){
        var plain=gate(-1,UNKNOWN,-1,-1,0,UNKNOWN);
        var request=SourceMovementAnimationWriter.waitInit(plain).request();
        assertEquals("wait_01",request.action());assertEquals(1,request.command());assertEquals(1,request.entryRate());
        assertEquals("jump_02",SourceMovementAnimationWriter.waitInit(gate(-1,UNKNOWN,-1,-1,0x400,NO)).request().action());
        assertEquals("wait_01",SourceMovementAnimationWriter.waitInit(gate(-1,UNKNOWN,-1,-1,0x400,YES)).request().action());
        assertEquals(SourceMovementAnimationWriter.Disposition.UNRESOLVED,SourceMovementAnimationWriter.waitInit(gate(1,NO,1,1,0x400,UNKNOWN)).disposition());
    }
    @Test void waitControllerBlockerDoesNotTurnUnknownOtherFieldsIntoAWriter(){
        var g=new SourceMovementAnimationWriter.Gates(YES,UNKNOWN,UNKNOWN,UNKNOWN,-1,UNKNOWN,-1,-1,0,UNKNOWN);
        assertEquals(SourceMovementAnimationWriter.Disposition.NO_WRITE,SourceMovementAnimationWriter.waitInit(g).disposition());
        assertEquals(SourceMovementAnimationWriter.Disposition.UNRESOLVED,SourceMovementAnimationWriter.waitInit(SourceMovementAnimationWriter.Gates.unknown()).disposition());
    }
    @Test void twelveLogicalRunWritersPreserveCommandsRatesAndDirectionalGroups(){
        String[] names={null,"forward","backward","right","left","forward","backward","forward","backward"};
        for(int d=1;d<=8;d++){
            var normal=SourceMovementAnimationWriter.runUpdate(gate(1,NO,0,0,0,UNKNOWN),d,.1).request();
            assertEquals("run_"+names[d],normal.action());assertEquals(2,normal.command());
            assertEquals(SourceMovementAnimationRate.runRateFromMinecraftSpeed(.1),normal.entryRate());
            assertTrue(normal.retainSame());assertFalse(normal.forceFull());assertEquals(.1f,normal.blend());
            var locked=SourceMovementAnimationWriter.runUpdate(gate(0,NO,d,1,0,UNKNOWN),d==1?2:1,.1).request();
            assertEquals(normal,locked,"B38-zero branch must use Attack964, not input direction");
            var boost=SourceMovementAnimationWriter.runUpdate(gate(255,YES,0,0,0x400,NO),d,99).request();
            assertEquals("boost_"+names[d]+"_02",boost.action());assertEquals(1,boost.entryRate());assertEquals(2,boost.command());
        }
    }
    @Test void lowRateResetIsLiteralRatherThanClampingAllRatesBelowOne(){
        var below=SourceMovementAnimationWriter.runUpdate(gate(1,NO,0,0,0,UNKNOWN),1,.01).request();
        var middle=SourceMovementAnimationWriter.runUpdate(gate(1,NO,0,0,0,UNKNOWN),1,.1).request();
        assertEquals(1,below.entryRate());assertTrue(middle.entryRate()>=.25f&&middle.entryRate()<1);
        assertEquals(.25f,SourceMovementAnimationWriter.runUpdate(gate(1,NO,0,0,0,UNKNOWN),1,.075).request().entryRate());
    }
    @Test void unsupportedDirectionsAndNativeNoWriteBranchesAreNotGuessedForward(){
        assertEquals(SourceMovementAnimationWriter.Disposition.NO_WRITE,SourceMovementAnimationWriter.runUpdate(gate(1,NO,0,1,0,UNKNOWN),0,.1).disposition());
        assertEquals(SourceMovementAnimationWriter.Disposition.NO_WRITE,SourceMovementAnimationWriter.runUpdate(gate(0,NO,9,1,0,UNKNOWN),1,.1).disposition());
        assertEquals(SourceMovementAnimationWriter.Disposition.NO_WRITE,SourceMovementAnimationWriter.runUpdate(gate(0,NO,1,2,0,UNKNOWN),1,.1).disposition());
        assertEquals(SourceMovementAnimationWriter.Disposition.NO_WRITE,SourceMovementAnimationWriter.runUpdate(gate(1,YES,1,1,0,UNKNOWN),1,.1).disposition());
        assertEquals(SourceMovementAnimationWriter.Disposition.NO_WRITE,SourceMovementAnimationWriter.runUpdate(gate(1,YES,1,1,0x400,YES),1,.1).disposition());
    }
    @Test void unknownRequiredInputsRemainUnresolvedAndNeverAuthorizeARequest(){
        for(var g:new SourceMovementAnimationWriter.Gates[]{SourceMovementAnimationWriter.Gates.unknown(),
                gate(-1,NO,1,1,0,NO),gate(0,NO,1,-1,0,NO),gate(0,NO,-1,1,0,NO),
                gate(1,UNKNOWN,1,1,0,NO),gate(1,YES,1,1,0x400,UNKNOWN)}){
            var d=SourceMovementAnimationWriter.runUpdate(g,1,.1);
            assertEquals(SourceMovementAnimationWriter.Disposition.UNRESOLVED,d.disposition());assertNull(d.request());
        }
    }
    @Test void unknownTerrainIsNotFabricatedAsZeroAndIsIgnoredOnlyWhenTheBranchDoesNotReadIt(){
        var plain=new SourceMovementAnimationWriter.Gates(NO,NO,NO,NO,1,NO,-1,-1,null,UNKNOWN);
        assertEquals(SourceMovementAnimationWriter.Disposition.UNRESOLVED,SourceMovementAnimationWriter.waitInit(plain).disposition());
        assertEquals(SourceMovementAnimationWriter.Disposition.WRITE,SourceMovementAnimationWriter.runUpdate(plain,1,.1).disposition());
        var boost=new SourceMovementAnimationWriter.Gates(NO,NO,YES,NO,1,NO,-1,-1,null,NO);
        assertEquals(SourceMovementAnimationWriter.Disposition.UNRESOLVED,SourceMovementAnimationWriter.runUpdate(boost,1,.1).disposition());
    }
}
