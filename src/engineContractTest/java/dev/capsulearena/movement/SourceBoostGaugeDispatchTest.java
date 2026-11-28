package dev.capsulearena.movement;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Actual state4 and its live store. Source4's other dispatch/gates are not
 * qualified by this site test. No original process or Minecraft world boots. */
class SourceBoostGaugeDispatchTest {
    private static final InputState BOOST=InputState.fromSourceDirection(1,false,true,false,false,false);
    private MovementFSM owner(float[] gauge,List<Integer> calls,boolean nativeHandled){
        var owner=new MovementFSM();owner.setBoostDashSpeed(.4f);
        owner.setRuntimeBridge(new MovementFSM.RuntimeBridge(){
            @Override public int movementAnimationTerminalFrame(String action){return 1;}
            @Override public float movementAnimationPlaybackRate(String action){return 2;}
            @Override public float liveBoostEnergy(float buffered){return gauge[0];}
            // Deliberately compiles before the new callback is installed: the
            // RED must be missing execution, not a missing-symbol compile error.
            public boolean boostDashUpdateGauge(int step){
                assertEquals(MovementState.BOOST_DASH,owner.getCurrentState());
                calls.add(step);if(nativeHandled)gauge[0]-=.5f;return nativeHandled;
            }
        });
        owner.tick(InputState.NEUTRAL,gauge[0]);owner.boostInit(1);
        return owner;
    }
    @Test void p1IsCalledByActualDashBodyAndBeforeItsMotion(){
        float[] gauge={100};var calls=new ArrayList<Integer>();var owner=owner(gauge,calls,true);
        owner.beginMinecraftTick(BOOST,BOOST,100);
        try{
            owner.advanceSourceStep(0); // Start completion queues4; it does not enter4
            owner.advanceSourceStep(1);
            assertEquals(List.of(2),calls,"actual state4 body must invoke its typed P1 site");
            assertEquals(99.5f,gauge[0]);
            owner.advanceSourceStep(2);owner.endMinecraftTick();
            assertEquals(List.of(2,3),calls);
        }finally{owner.abortMinecraftTick();}
    }
    @Test void postP1DepletionReadsTheLiveStoreInTheSameBody(){
        float[] gauge={100};var calls=new ArrayList<Integer>();var owner=owner(gauge,calls,true);
        owner.tick(BOOST,100);calls.clear();gauge[0]=.25f;
        owner.beginMinecraftTick(BOOST,BOOST,.25f);
        try{
            owner.advanceSourceStep(0);
            assertEquals(List.of(1),calls);
            assertTrue(gauge[0]<0,"native subtraction is not lower clamped");
            assertEquals(MovementState.BOOST_DASH,owner.getCurrentState(),"queueing5 retains this executing4 body");
            assertEquals(MovementState.BOOST_END,owner.getPendingSourceState(),
                    "the depletion decision must use the live post-P1 value and queue5");
            owner.advanceSourceStep(1);owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
    }
    @Test void startHasNoP1AndTheSharedSuperBodyCannotInheritP1() throws ReflectiveOperationException{
        float[] gauge={100};var calls=new ArrayList<Integer>();var owner=owner(gauge,calls,true);
        owner.beginMinecraftTick(BOOST,BOOST,100);
        try{owner.advanceSourceStep(0);assertTrue(calls.isEmpty());
            owner.advanceSourceStep(1);owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
        // Explicit state-body fixture only: SUPER's admission is not migrated.
        // Do not add a production force-state API merely for this control.
        calls.clear();var field=MovementFSM.class.getDeclaredField("currentState");
        field.setAccessible(true);field.set(owner,MovementState.SUPER_BOOST);
        owner.tick(BOOST,gauge[0]);assertTrue(calls.isEmpty(),"6D8860 has no P1");
    }
}
