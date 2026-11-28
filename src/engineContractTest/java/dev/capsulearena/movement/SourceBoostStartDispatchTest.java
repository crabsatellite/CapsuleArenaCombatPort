package dev.capsulearena.movement;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Actual source3 body and one shared pending slot. Request admission beyond
 * the established MC adapter, retained-model handles and native Jump are OPEN. */
class SourceBoostStartDispatchTest {
    private static final InputState BOOST=InputState.fromSourceDirection(1,false,true,false,false,false);
    private MovementFSM owner(List<String> actions,int terminal,float rate,float[] gauge){
        var owner=new MovementFSM();owner.setBoostDashSpeed(.4f);
        owner.setRuntimeBridge(new MovementFSM.RuntimeBridge(){
            @Override public int movementAnimationTerminalFrame(String action){return terminal;}
            @Override public float movementAnimationPlaybackRate(String action){return rate;}
            @Override public void playMovementAnimation(String action,boolean loop){actions.add(action);}
            @Override public float liveBoostEnergy(float buffered){return gauge[0];}
        });
        owner.tick(InputState.NEUTRAL,gauge[0]);return owner;
    }
    @Test void requestQueuesThreeAndEntryCannotAdvanceItsOwnNewAni(){
        var actions=new ArrayList<String>();var owner=owner(actions,20,1,new float[]{100});
        owner.beginMinecraftTick(BOOST,BOOST,100);
        try{
            owner.advanceSourceStep(0);
            assertEquals(MovementState.WAIT,owner.getCurrentState());
            assertEquals(MovementState.BOOST_START,owner.getPendingSourceState());assertTrue(actions.isEmpty());
            owner.advanceSourceStep(1);assertEquals(MovementState.BOOST_START,owner.getCurrentState());
            assertEquals(0,owner.getBoostAnimationFrame());assertEquals(List.of("boost_forward_01"),actions);
            owner.advanceSourceStep(2);assertEquals(.5,owner.getBoostAnimationFrame());owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
    }
    @Test void startRetainsVelocityAndNeverTranslatesAnyAxis(){
        var owner=owner(new ArrayList<>(),20,1,new float[]{100});owner.boostInit(1);
        var retained=new Vec3(.03,.2,.04);owner.setVelocity(retained);
        owner.beginMinecraftTick(BOOST,BOOST,100);
        try{for(int step=0;step<3;step++){
            owner.advanceSourceStep(step);assertEquals(MovementState.BOOST_START,owner.getCurrentState());
            assertEquals(retained,owner.getVelocity(),"6D98B0 and6D8220 do not integrate/damp this carrier");
            assertEquals(Vec3.ZERO,owner.getTickDisplacement(),"retained momentum is not a state3 translation");
        }owner.endMinecraftTick();}finally{owner.abortMinecraftTick();}
    }
    @Test void matchingAniQueuesFourThenItsBodyRunsOnTheNextMove(){
        var actions=new ArrayList<String>();var owner=owner(actions,1,2,new float[]{100});owner.boostInit(1);
        owner.beginMinecraftTick(BOOST,BOOST,100);
        try{
            owner.advanceSourceStep(0);assertEquals(MovementState.BOOST_START,owner.getCurrentState());
            assertEquals(MovementState.BOOST_DASH,owner.getPendingSourceState());
            assertEquals(List.of("boost_forward_01"),actions);assertEquals(Vec3.ZERO,owner.getTickDisplacement());
            owner.advanceSourceStep(1);assertEquals(MovementState.BOOST_DASH,owner.getCurrentState());
            assertEquals(List.of("boost_forward_01","boost_forward_02"),actions);
            assertTrue(owner.getTickDisplacement().z>0,"state4 update still runs on its entry dispatch");
            owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
    }
    @Test void admissionThresholdIsNotRecheckedAfterAnAcceptedRequest(){
        float[] gauge={10};var actions=new ArrayList<String>();var owner=owner(actions,20,1,gauge);
        owner.beginMinecraftTick(BOOST,BOOST,10);
        try{
            owner.advanceSourceStep(0);assertEquals(MovementState.BOOST_START,owner.getPendingSourceState());
            gauge[0]=0;owner.advanceSourceStep(1);assertEquals(MovementState.BOOST_START,owner.getCurrentState());
            assertEquals(List.of("boost_forward_01"),actions);assertEquals(0,owner.getBoostAnimationFrame());
            owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
    }
    @Test void newerHitOverwritesPendingStartWithoutReplayingItsAni(){
        var actions=new ArrayList<String>();var owner=owner(actions,20,1,new float[]{100});
        owner.beginMinecraftTick(BOOST,BOOST,100);
        try{
            owner.advanceSourceStep(0);assertEquals(MovementState.BOOST_START,owner.getPendingSourceState());
            owner.requestHitReaction(new Vec3(1,0,0),0,false);owner.advanceSourceStep(1);
            assertEquals(MovementState.HURT,owner.getCurrentState());assertFalse(actions.contains("boost_forward_01"));
            owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
    }
}
