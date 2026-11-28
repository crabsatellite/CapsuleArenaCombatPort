package dev.capsulearena.movement;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Real Vec3/integrator, no Minecraft boot, device, or synthetic velocity. */
class SourceMovementStepTest {
    @Test void exhaustedBoostDemotesHeldForwardToRunningAfterGaugeRecovery() {
        var move = new MovementFSM();
        var heldForward = InputState.fromSourceDirection(1, false, true, false, false, false);
        move.tick(InputState.NEUTRAL, 100);
        move.boostInit(1);
        move.boostDashInit();
        move.tick(heldForward, 0);
        assertEquals(MovementState.BOOST_END, move.getCurrentState());

        for (int tick = 0; tick < 30; tick++) {
            move.tick(heldForward, 25);
            assertNotEquals(MovementState.BOOST_START, move.getCurrentState(),
                    "gauge recovery cannot restart the exhausted held input");
            assertNotEquals(MovementState.BOOST_DASH, move.getCurrentState());
        }
        assertEquals(MovementState.RUN, move.getCurrentState());
        move.tick(InputState.NEUTRAL, 25);
        move.tick(heldForward, 25);
        assertEquals(MovementState.BOOST_START, move.getCurrentState());
    }

    @Test void runSampleInTheSameDirectionKeepsAnAlreadyActiveBoost() {
        var move = new MovementFSM();
        move.tick(InputState.NEUTRAL, 100);
        move.boostInit(1);
        move.boostDashInit();
        var matchingRun = InputState.fromSourceDirection(1, false, false, false, false, false);
        move.tick(matchingRun, 100);
        assertEquals(MovementState.BOOST_DASH, move.getCurrentState());
        assertNull(move.getPendingSourceState());
        var differentDirection = InputState.fromSourceDirection(4, false, false, false, false, false);
        move.tick(differentDirection, 100);
        assertEquals(MovementState.BOOST_END, move.getCurrentState());
    }

    @Test void boostStillRequiresTheSourceTenUnitAdmissionThreshold(){
        for(float gauge:new float[]{0,9,9.999f}){
            var move=new MovementFSM();var debits=new ArrayList<Float>();
            move.setRuntimeBridge(new MovementFSM.RuntimeBridge(){
                @Override public void consumeBoostEnergy(float amount){debits.add(amount);}
            });
            move.tick(InputState.NEUTRAL,gauge);
            move.boostInit(1);
            assertEquals(MovementState.WAIT,move.getCurrentState());
            assertTrue(debits.isEmpty());
        }
    }
    @Test void boostThresholdTenIsNotAnAdditionalEntryDebit(){
        for(int direction=1;direction<=8;direction++){
            var move=new MovementFSM();var debits=new ArrayList<Float>();
            move.setRuntimeBridge(new MovementFSM.RuntimeBridge(){
                @Override public void consumeBoostEnergy(float amount){debits.add(amount);}
            });
            move.tick(InputState.NEUTRAL,10);
            move.boostInit(direction);
            assertEquals(MovementState.BOOST_START,move.getCurrentState());
            assertTrue(debits.isEmpty(),
                    "6DE3E0 checks >=10;6DA9A0 has no separate fixed10 entry debit: "+debits);
        }
    }
    @Test void explicitStepsMatchTheBatchedWrapperForEveryDirectionAndEnergyGate(){
        for(int first=0;first<=8;first++)for(int held=0;held<=8;held++)
            for(float gauge:new float[]{0,9,10,14,15,100}){
                var a=new MovementFSM();var b=new MovementFSM();
                var eventsA=new ArrayList<String>();var eventsB=new ArrayList<String>();
                a.setRuntimeBridge(observer(eventsA));b.setRuntimeBridge(observer(eventsB));
                a.setTerrainFriction(.912673f);b.setTerrainFriction(.912673f);
                for(int tick=0;tick<4;tick++){
                    var pressed=InputState.fromSourceDirection(first,false,tick==1,tick==2,false,false);
                    var sustained=InputState.fromSourceDirection(held,false,tick==1,false,false,false);
                    a.tick(pressed,sustained,gauge);
                    b.beginMinecraftTick(pressed,sustained,gauge);
                    for(int step=0;step<3;step++)b.advanceSourceStep(step);
                    b.endMinecraftTick();
                    assertEquals(a.getCurrentState(),b.getCurrentState());
                    assertEquals(a.getStateTimer(),b.getStateTimer());
                    assertEquals(a.getVelocity(),b.getVelocity());
                    assertEquals(a.getTickDisplacement(),b.getTickDisplacement());
                    assertEquals(a.getTerrainFriction(),b.getTerrainFriction());
                    assertEquals(eventsA,eventsB);
                }
            }
    }
    @Test void repeatedOrIncompleteStepsFailAndRestoreFriction(){
        var move=new MovementFSM();float friction=move.getTerrainFriction();
        assertThrows(IllegalStateException.class,()->move.advanceSourceStep(0));
        move.beginMinecraftTick(InputState.NEUTRAL,InputState.NEUTRAL,100);
        assertThrows(IllegalStateException.class,()->move.beginMinecraftTick(InputState.NEUTRAL,InputState.NEUTRAL,100));
        move.advanceSourceStep(0);
        assertThrows(IllegalStateException.class,()->move.advanceSourceStep(0));
        assertThrows(IllegalStateException.class,move::endMinecraftTick);
        assertEquals(friction,move.getTerrainFriction());
        move.beginMinecraftTick(InputState.NEUTRAL,InputState.NEUTRAL,100);
        assertThrows(IllegalStateException.class,move::endMinecraftTick);
        assertEquals(friction,move.getTerrainFriction());
        move.tick(InputState.NEUTRAL,100);
    }
    @Test void callbackFailureClosesTheWrapperWithoutASecondUpdate(){
        var move=new MovementFSM();float friction=move.getTerrainFriction();var steps=new ArrayList<Integer>();
        move.setRuntimeBridge(new MovementFSM.RuntimeBridge(){
            @Override public void afterSourceUpdate(int step,MovementState state){steps.add(step);throw new IllegalStateException("observer failure");}
        });
        assertThrows(IllegalStateException.class,()->move.tick(InputState.NEUTRAL,100));
        assertEquals(List.of(1),steps);assertEquals(friction,move.getTerrainFriction());
        move.setRuntimeBridge(null);move.tick(InputState.NEUTRAL,100);
    }
    private static MovementFSM.RuntimeBridge observer(List<String> events){
        return new MovementFSM.RuntimeBridge(){
            @Override public void playMovementAnimation(String action,boolean loop){events.add("ani:"+action+":"+loop);}
            @Override public void attachBoostTrail(String path,int direction){events.add("attach:"+path+":"+direction);}
            @Override public void detachBoostTrail(int direction){events.add("detach:"+direction);}
            @Override public void consumeBoostEnergy(float amount){events.add("cost:"+amount);}
            @Override public void afterSourceUpdate(int step,MovementState state){events.add("step:"+step+":"+state);}
        };
    }
}
