package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceReleasedJumpMotionTest {
    private static SourceJumpCurve.ReleasedContext context(int unit,int form,int movement,boolean dive,int terrain) {
        return new SourceJumpCurve.ReleasedContext(unit,form,movement,false,false,false,false,dive,1,1,terrain);
    }
    @Test void threeDifferentLiveMovementContextsAreNotTheTickEndState() {
        var contexts=List.of(context(10001,0,1,false,0),context(10001,0,4,false,0),context(10001,0,1,false,0));
        var actual=SourceReleasedJumpMotion.resolve(0,contexts);float step=0;double raw=0;
        for(var c:contexts){step=SourceJumpCurve.sourceReleasedVerticalStep(step,c);raw+=step;}
        assertEquals(step,actual.finalSourceStep(),0);assertEquals(raw/40,actual.minecraftDelta(),0);
        assertNotEquals(SourceReleasedJumpMotion.resolve(0,List.of(contexts.getLast(),contexts.getLast(),contexts.getLast())).finalSourceStep(),actual.finalSourceStep());
        assertEquals(List.of(1,4,1),actual.steps().stream().map(s->s.context().movementState()).toList());
    }
    @Test void liveFormAndExceptionBranchesDoNotBorrowBaseGravity() {
        var base=context(10001,0,4,false,0);var transformed=context(20020,1,4,false,0);var exception=context(17040,1,1,false,0);
        assertEquals(0,SourceReleasedJumpMotion.resolve(0,List.of(transformed,transformed,transformed)).finalSourceStep(),0);
        assertTrue(SourceReleasedJumpMotion.resolve(0,List.of(exception,exception,exception)).finalSourceStep()
                >SourceReleasedJumpMotion.resolve(0,List.of(base,base,base)).finalSourceStep());
        var mixed=SourceReleasedJumpMotion.resolve(0,List.of(base,transformed,exception));
        assertEquals(List.of(0,1,1),mixed.steps().stream().map(s->s.context().formIndex()).toList());
    }
    @Test void diveBypassesOrdinaryTerrainProjectionUnlikeStopIntegration() {
        var dive=context(10001,0,1,true,0x400);var contexts=List.of(dive,dive,dive);
        var tick=SourceReleasedJumpMotion.resolve(-2,contexts);
        assertTrue(tick.minecraftDelta()<SourceJumpCurve.minecraftStoppedTick(-2,dive).minecraftDelta());
        for(var step:tick.steps())assertEquals(step.sourceStep(),step.requestedDisplacementRaw(),0);
        var regular=context(10001,0,1,false,0x400);
        for(var step:SourceReleasedJumpMotion.resolve(-2,List.of(regular,regular,regular)).steps())
            assertEquals(step.sourceStep()*.2f,step.requestedDisplacementRaw(),0);
    }
    @Test void tagWaitKeepsTheAccelerationReceiptButSkipsPositionWrite() {
        var c=context(10001,0,16,false,0);var tick=SourceReleasedJumpMotion.resolve(0,List.of(c,c,c));
        assertTrue(tick.finalSourceStep()<0);assertEquals(0,tick.minecraftDelta(),0);
    }
    @Test void unknownCarrierAndMalformedSamplesCannotBecomeSilentDefaults() {
        var c=context(10001,0,1,false,0);
        assertThrows(IllegalArgumentException.class,()->SourceReleasedJumpMotion.resolve(0,List.of(c)));
        assertThrows(IllegalArgumentException.class,()->SourceReleasedJumpMotion.resolve(Float.NaN,List.of(c,c,c)));
        var list=new ArrayList<>(List.of(c,c,c));var tick=SourceReleasedJumpMotion.resolve(0,list);list.clear();assertEquals(3,tick.steps().size());
    }
    @Test void waterScalesAFallingStepOnlyWhileWhollySubmergedAndNotDiving() {
        // 6D5BB0: inside water a falling step moves 0.2 of itself while the sphere is under the surface.
        var dry=context(10001,0,1,false,0);
        var shallow=new SourceJumpCurve.ReleasedContext(10001,0,1,true,false,false,false,false,1,1,0);
        var under=new SourceJumpCurve.ReleasedContext(10001,0,1,true,true,false,false,false,1,1,0);
        var diving=new SourceJumpCurve.ReleasedContext(10001,0,1,true,true,false,false,true,1,1,0);
        var dryTick=SourceReleasedJumpMotion.resolve(-1,List.of(dry,dry,dry));
        var surfaceTick=SourceReleasedJumpMotion.resolve(-1,List.of(shallow,shallow,shallow));
        var underTick=SourceReleasedJumpMotion.resolve(-1,List.of(under,under,under));
        assertTrue(surfaceTick.finalSourceStep()>dryTick.finalSourceStep(),"water halves the gravity");
        assertEquals(surfaceTick.finalSourceStep(),underTick.finalSourceStep(),0f,"submersion scales the move, not the speed");
        assertEquals(surfaceTick.minecraftDelta()*.2,underTick.minecraftDelta(),1e-6);
        var divingTick=SourceReleasedJumpMotion.resolve(-1,List.of(diving,diving,diving));
        for(var step:divingTick.steps())assertEquals(step.sourceStep(),step.requestedDisplacementRaw(),0f);
    }
}
