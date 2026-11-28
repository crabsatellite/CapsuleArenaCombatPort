package dev.capsulearena.movement;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Actual Move4/5 bodies. Input admission and raw Jump/model/VFX ownership
 * are separate OPEN providers, not proven by this synthetic bridge. */
class SourceBoostEndDispatchTest {
    private static final InputState BOOST=InputState.fromSourceDirection(1,false,true,false,false,false);
    private static final InputState LEFT=InputState.fromSourceDirection(4,false,true,false,false,false);
    private MovementFSM dash(List<String> events,float[] gauge){
        var owner=new MovementFSM();owner.setBoostDashSpeed(.4f);
        owner.setRuntimeBridge(new MovementFSM.RuntimeBridge(){
            @Override public int movementAnimationTerminalFrame(String action){return 1;}
            @Override public float movementAnimationPlaybackRate(String action){return 2;}
            @Override public void playMovementAnimation(String action,boolean loop){events.add(action);}
            @Override public void detachBoostTrail(int direction){events.add("release:"+direction);}
            @Override public float liveBoostEnergy(float buffered){return gauge[0];}
            @Override public boolean boostDashUpdateGauge(int step){events.add("P1:"+step);return true;}
        });
        owner.tick(InputState.NEUTRAL,gauge[0]);owner.boostInit(1);owner.tick(BOOST,gauge[0]);
        assertEquals(MovementState.BOOST_DASH,owner.getCurrentState());events.clear();return owner;
    }
    @Test void releaseQueuesFiveAndStillFinishesFullActiveMovementBeforeNextDispatch(){
        var events=new ArrayList<String>();var owner=dash(events,new float[]{100});
        owner.setVelocity(new Vec3(.3,.6,.9));owner.beginMinecraftTick(InputState.NEUTRAL,InputState.NEUTRAL,100);
        try{
            owner.advanceSourceStep(0);
            assertEquals(MovementState.BOOST_DASH,owner.getCurrentState());
            assertEquals(MovementState.BOOST_END,owner.getPendingSourceState());
            assertEquals(List.of("P1:1"),events,"release and_03 cannot run while only queued");
            var v=new Vec3(.18,.36,.94);assertEquals(v.x,owner.getVelocity().x,1e-7);
            assertEquals(v.y,owner.getVelocity().y,1e-7);assertEquals(v.z,owner.getVelocity().z,1e-7);
            assertEquals(v.y/3,owner.getTickDisplacement().y,1e-7,"terminal4 still integrates XYZ");
            owner.advanceSourceStep(1);
            assertEquals(MovementState.BOOST_END,owner.getCurrentState());
            assertEquals(List.of("P1:1","release:1","boost_forward_03"),events);
            assertEquals(0,owner.getBoostAnimationFrame(),"entry cannot advance its own new ANI");
            assertEquals(v.y/3,owner.getTickDisplacement().y,1e-7,"5 must translate literalY+=0");
            owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
    }
    @Test void changedCommandDirectionQueuesEndButDoesNotRelatchTheOldBoost(){
        var events=new ArrayList<String>();var owner=dash(events,new float[]{100});
        owner.beginMinecraftTick(LEFT,LEFT,100);
        try{owner.advanceSourceStep(0);
            assertEquals(MovementState.BOOST_DASH,owner.getCurrentState());assertEquals(1,owner.getBoostDirection());
            assertEquals(MovementState.BOOST_END,owner.getPendingSourceState());
            owner.advanceSourceStep(1);owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
    }
    @Test void depletedLiveGaugeQueuesEndWithoutErasingThisActiveBody(){
        float[] gauge={100};var events=new ArrayList<String>();var owner=dash(events,gauge);gauge[0]=0;
        owner.beginMinecraftTick(BOOST,BOOST,100);
        try{owner.advanceSourceStep(0);
            assertEquals(MovementState.BOOST_DASH,owner.getCurrentState());
            assertEquals(MovementState.BOOST_END,owner.getPendingSourceState());assertTrue(owner.getTickDisplacement().z>0);
            assertEquals(List.of("P1:1"),events);
            owner.advanceSourceStep(1);owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
    }
    @Test void terminalEndQueuesWaitThenFinishesFrictionAndXzEvenWithHeldMovement(){
        var owner=dash(new ArrayList<>(),new float[]{100});owner.boostEndInit();
        var before=new Vec3(.3,.6,.9);owner.setVelocity(before);
        var walk=InputState.fromSourceDirection(4,false,false,false,false,false);
        owner.beginMinecraftTick(walk,walk,100);
        try{owner.advanceSourceStep(0);
            assertEquals(MovementState.BOOST_END,owner.getCurrentState());
            assertEquals(MovementState.WAIT,owner.getPendingSourceState(),"6D9910 never directly requests RUN");
            float friction=(float)Math.cbrt(.729f);var after=before.scale(friction);
            assertEquals(after,owner.getVelocity());
            assertEquals(after.x/3,owner.getTickDisplacement().x,1e-10);
            assertEquals(after.z/3,owner.getTickDisplacement().z,1e-10);assertEquals(0,owner.getTickDisplacement().y);
            owner.advanceSourceStep(1);assertEquals(MovementState.RUN,owner.getCurrentState(),"next WAIT body may admit RUN");
            owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
    }
    @Test void newerHitOverwritesQueuedEndAndReleasesDashOnceBeforeHurt(){
        var events=new ArrayList<String>();var owner=dash(events,new float[]{100});
        owner.beginMinecraftTick(InputState.NEUTRAL,InputState.NEUTRAL,100);
        try{owner.advanceSourceStep(0);owner.requestHitReaction(new Vec3(1,0,0),0,false);
            owner.advanceSourceStep(1);assertEquals(MovementState.HURT,owner.getCurrentState());
            assertEquals(List.of("P1:1","release:1","hurt_melee"),events);
            owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
    }
    @Test void explicitStopReplacesQueuedEndWithoutReplayingItAfterRelease(){
        var events=new ArrayList<String>();var owner=dash(events,new float[]{100});
        owner.beginMinecraftTick(InputState.NEUTRAL,InputState.NEUTRAL,100);
        try{owner.advanceSourceStep(0);owner.setSourceActionStop(true);
            assertEquals(MovementState.TRANSFORM_RECOVERY,owner.getCurrentState());assertNull(owner.getPendingSourceState());
            owner.advanceSourceStep(1);owner.advanceSourceStep(2);owner.endMinecraftTick();
            assertEquals(1,events.stream().filter(e->e.startsWith("release:")).count());
            assertFalse(events.contains("boost_forward_03"));
        }finally{owner.abortMinecraftTick();}
    }
    @Test void releaseCallbackMayOverwriteTheSinglePendingSlotBeforeItIsReread(){
        var events=new ArrayList<String>();var owner=dash(events,new float[]{100});
        owner.setRuntimeBridge(new MovementFSM.RuntimeBridge(){
            @Override public void detachBoostTrail(int direction){
                events.add("release:"+direction);owner.requestHitReaction(new Vec3(1,0,0),0,false);
            }
            @Override public void playMovementAnimation(String action,boolean loop){events.add(action);}
        });
        owner.beginMinecraftTick(InputState.NEUTRAL,InputState.NEUTRAL,100);
        try{owner.advanceSourceStep(0);assertEquals(MovementState.BOOST_END,owner.getPendingSourceState());
            owner.advanceSourceStep(1);assertEquals(MovementState.HURT,owner.getCurrentState());
            assertEquals(List.of("release:1","hurt_melee"),events);
            owner.advanceSourceStep(2);owner.endMinecraftTick();
        }finally{owner.abortMinecraftTick();}
    }
}
