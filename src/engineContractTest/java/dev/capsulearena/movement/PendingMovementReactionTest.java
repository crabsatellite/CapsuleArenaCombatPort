package dev.capsulearena.movement;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.combat.SourceReactionTimeline;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Real Minecraft-typed MOVE FSM, no world, renderer or audio device.
 * Native boundary is CY retained source + CZ unchanged generic-core probe.
 * Explicit shared writes/callback fixtures do not assert producer admission. */
class PendingMovementReactionTest {
    private static class Observer implements MovementFSM.RuntimeBridge {
        final List<String> entries=new ArrayList<>();
        final List<MovementState> updates=new ArrayList<>();
        @Override public SourceReactionTimeline.Profile reactionAnimationProfile(String action){
            return SourceReactionTimeline.get("10001",action);
        }
        @Override public void beginReactionSourceClock(SourceReactionTimeline.Clock clock,String requestedAction,int sourceStep){entries.add(clock.profile().action());}
        @Override public void afterSourceUpdate(int index,MovementState state){updates.add(state);}
    }
    private static MovementFSM fsm(Observer observer){var fsm=new MovementFSM();fsm.setRuntimeBridge(observer);return fsm;}

    @Test void stateOnlyTerminalKnockdownRetainsPriorSharedInputsUntilMove(){
        var observer=new Observer();var move=fsm(observer);
        var slot=new dev.capsulearena.combat.WeaponSlot(dev.capsulearena.combat.WeaponType.RANGE,
                dev.capsulearena.combat.WeaponRank.C,1,20,10,30,1,java.util.Map.of("range_fire","2925"));
        var attack=new dev.capsulearena.combat.AttackFSM(null,slot,slot,slot,slot,100,0,0,0,0);
        attack.setRuntimeBridge(new dev.capsulearena.combat.AttackFSM.RuntimeBridge(){
            @Override public boolean deferredMovementReactionEntry(){return true;}
            @Override public void requestStateOnlyKnockdown(net.minecraft.world.entity.LivingEntity owner){move.requestStateOnlyKnockdown();}
        });
        attack.setKnockbackHandler(move::requestHitReaction);
        var retained=new Vec3(0,0,-1);move.writeReactionInput(retained,.2f,1);
        // The argument is a compatibility carrier, not a native command1C input writer.
        attack.applySourceNoDamageKnockdown(new Vec3(0,0,1));
        assertEquals(retained,move.getKnockbackDirection(),"terminal state2 must not replace the shared direction");
        assertEquals(.2f,move.getKnockbackSpeed(),"terminal state2 must not zero the shared speed");
        assertEquals(1,move.getReactionCommandTypeRaw());assertTrue(move.hasPendingReaction());
        assertEquals(MovementState.WAIT,move.getCurrentState());assertTrue(observer.entries.isEmpty());
        assertEquals(dev.capsulearena.combat.AttackState.IDLE,attack.getCurrentState(),"MOVE, not packet dispatch, owns entry");
        move.tick(InputState.NEUTRAL,100);
        assertEquals(List.of("knockdown"),observer.entries,"retained direction, not terminal heading, selects the down action");
        assertEquals(-.2*3*Math.pow(.9,3),move.getVelocity().z,1e-6,"6DC0E0 consumes retained speed exactly once");
        assertEquals(1,move.getEnteredReactionRequestVersion());
    }

    @Test void twoRequestsBeforeMoveOnlyEnterLastAndInputIsShared(){
        var observer=new Observer();var fsm=fsm(observer);
        fsm.requestHitReaction(new Vec3(1,0,0),.1f,false);
        fsm.requestHitReaction(new Vec3(0,0,1),.2f,false);
        // A later admitted input write is not another queued action/payload.
        fsm.writeReactionInput(new Vec3(0,0,-1),.3f);
        assertEquals(MovementState.WAIT,fsm.getCurrentState());
        assertTrue(fsm.isEffectiveState(MovementState.HURT));assertFalse(fsm.isEffectiveState(MovementState.WAIT));
        assertTrue(observer.entries.isEmpty());
        fsm.tick(InputState.NEUTRAL,100);
        assertEquals(List.of("hurt_melee"),observer.entries);
        assertFalse(fsm.hasPendingReaction());
        assertEquals(new Vec3(0,0,-1),fsm.getKnockbackDirection());
        assertEquals(0,fsm.getVelocity().x,1e-7);
        assertEquals(-.3*Math.pow(.9,3),fsm.getVelocity().z,1e-6,
                "installed state updates immediately, then twice more; no per-request impulse");
    }
    @Test void lastRequestWinsInBothDirectionsWithoutKnockdownPriority(){
        var first=new Observer();var a=fsm(first);
        a.requestHitReaction(new Vec3(0,0,1),.1f,true);
        a.requestHitReaction(new Vec3(0,0,1),.1f,false);
        a.tick(InputState.NEUTRAL,100);
        assertEquals(List.of("hurt_melee"),first.entries);
        var second=new Observer();var b=fsm(second);
        b.requestHitReaction(new Vec3(0,0,1),.1f,false);
        b.requestHitReaction(new Vec3(0,0,1),.1f,true);
        b.tick(InputState.NEUTRAL,100);
        assertEquals(1,second.entries.size());assertTrue(second.entries.getFirst().startsWith("knockdown"));
    }
    @Test void requestOfCurrentStateStillReentersExactlyOnce(){
        var observer=new Observer();var fsm=fsm(observer);
        fsm.requestHitReaction(new Vec3(0,0,1),0,false);fsm.tick(InputState.NEUTRAL,100);
        fsm.requestHitReaction(new Vec3(0,0,1),0,false);fsm.tick(InputState.NEUTRAL,100);
        assertEquals(List.of("hurt_melee","hurt_melee"),observer.entries);
        assertEquals(2,fsm.getEnteredReactionRequestVersion());
    }
    @Test void oldExitCanReplacePendingBeforeSelection(){
        var fsm=new MovementFSM();
        var observer=new Observer(){boolean redirected;
            @Override public void publishReactionSample(SourceReactionTimeline.Sample sample){
                if(sample.stage()==SourceReactionTimeline.Stage.DETACHED&&!redirected){
                    redirected=true;fsm.requestHitReaction(new Vec3(0,0,1),0,true);
                }
            }
        };
        fsm.setRuntimeBridge(observer);
        fsm.requestHitReaction(new Vec3(0,0,1),0,false);fsm.tick(InputState.NEUTRAL,100);
        fsm.requestHitReaction(new Vec3(1,0,0),0,false);fsm.tick(InputState.NEUTRAL,100);
        assertEquals(2,observer.entries.size());assertTrue(observer.entries.getLast().startsWith("knockdown"));
        assertEquals(3,fsm.getEnteredReactionRequestVersion());
    }
    @Test void enterRequestWaitsForNextSourceConsumeAndDoesNotSkipCurrentUpdate(){
        var fsm=new MovementFSM();
        var observer=new Observer(){boolean requested;
            @Override public void beginReactionSourceClock(SourceReactionTimeline.Clock clock,String requestedAction,int sourceStep){
                super.beginReactionSourceClock(clock,requestedAction,sourceStep);
                if(!requested){requested=true;fsm.requestHitReaction(new Vec3(0,0,1),0,true);}
            }
        };
        fsm.setRuntimeBridge(observer);fsm.requestHitReaction(new Vec3(0,0,1),0,false);
        fsm.tick(InputState.NEUTRAL,100);
        assertEquals(2,observer.entries.size());assertEquals("hurt_melee",observer.entries.getFirst());
        assertEquals(List.of(MovementState.HURT,MovementState.KNOCKDOWN,MovementState.KNOCKDOWN),observer.updates);
        assertFalse(fsm.hasPendingReaction());
    }
    @Test void entryDoesNotAdvanceItsNewModelClockInThatSameUpdate(){
        var fsm=new MovementFSM();var observed=new ArrayList<Integer>();
        fsm.setRuntimeBridge(new Observer(){
            @Override public void afterSourceUpdate(int index,MovementState state){observed.add(fsm.getReactionClock().sample().updates());}
        });
        fsm.requestHitReaction(new Vec3(0,0,1),0,false);fsm.tick(InputState.NEUTRAL,100);
        assertEquals(List.of(0,1,2),observed,
                "entry is after that source model opportunity; complete model/global scheduler remains separate");
    }
    @Test void authoredCommandByteIsSharedNotWeaponMetadata(){
        var observer=new Observer();var fsm=fsm(observer);
        fsm.requestHitReaction(new Vec3(0,0,1),0,false);
        fsm.writeReactionInput(new Vec3(0,0,1),0,3);
        fsm.tick(InputState.NEUTRAL,100);
        assertEquals(List.of("hurt_special"),observer.entries,
                "only literal MOVE+1C4==3 selects this action; no raw3 gameplay/lifetime claim");
    }
    @Test void explicitMinecraftLifecycleResetDoesNotReplayPendingAfterRespawn(){
        var observer=new Observer();var fsm=fsm(observer);
        fsm.requestHitReaction(new Vec3(0,0,1),0,true);
        fsm.clearReactionClock(dev.capsulearena.combat.SourceReactionModelJournal.ClearReason.MC_RESPAWN);fsm.waitInit();fsm.tick(InputState.NEUTRAL,100);
        assertFalse(fsm.hasPendingReaction());assertTrue(observer.entries.isEmpty());
    }
    @Test void explicitClearKeepsOldActionIdentityButResetsSharedUnitStatus(){
        var fsm=new MovementFSM();var seen=new ArrayList<SourceReactionTimeline.Clock>();
        fsm.setRuntimeBridge(new Observer(){
            @Override public void reactionSourceClockCleared(SourceReactionTimeline.Clock old,dev.capsulearena.combat.SourceReactionModelJournal.ClearReason reason){
                assertNull(fsm.getReactionClock());assertFalse(fsm.hasPendingReaction());
                assertEquals(dev.capsulearena.combat.SourceReactionModelJournal.ClearReason.MC_CINEMATIC_REPLACEMENT,reason);seen.add(old);
            }
        });
        fsm.requestHitReaction(Vec3.ZERO,0,false);fsm.tick(InputState.NEUTRAL,100);var old=fsm.getReactionClock();var sample=old.sample();
        fsm.clearReactionClock(dev.capsulearena.combat.SourceReactionModelJournal.ClearReason.MC_CINEMATIC_REPLACEMENT);
        assertEquals(List.of(old),seen);var after=old.sample();
        assertEquals(sample.stage(),after.stage());assertEquals(sample.updates(),after.updates());
        assertEquals(sample.frame(),after.frame());assertEquals(sample.rate(),after.rate());
        assertEquals(sample.holdUpdates(),after.holdUpdates());assertEquals(sample.resumeUpdate(),after.resumeUpdate());
        assertTrue(sample.opacityCounter()>0,"real MOVE advanced the shared unit-status counter");
        assertEquals(0,after.opacityCounter(),"existing explicit lifecycle reset clears the SHARED status owner, not the ANI clock");
        assertEquals(-1,after.tailUpdates());
        fsm.clearReactionClock(dev.capsulearena.combat.SourceReactionModelJournal.ClearReason.MC_RESPAWN);assertEquals(1,seen.size(),"no clear command for no clock");
    }
    @Test void previousModelOpportunityMustPrecedeTheNextActualReactionEntry(){
        var fsm=new MovementFSM();var clocks=new ArrayList<SourceReactionTimeline.Clock>();
        fsm.setRuntimeBridge(new Observer(){
            @Override public void beginReactionSourceClock(SourceReactionTimeline.Clock clock,String requestedAction,int sourceStep){
                if(!clocks.isEmpty())assertEquals(1,clocks.getFirst().sample().updates(),
                        "native normal path updates model A before MOVE can enter replacement B");
                clocks.add(clock);super.beginReactionSourceClock(clock,requestedAction,sourceStep);
            }
            @Override public void afterSourceUpdate(int index,MovementState state){
                if(index==1)fsm.requestHitReaction(new Vec3(0,0,1),0,false);
            }
        });
        fsm.requestHitReaction(new Vec3(0,0,1),0,false);fsm.tick(InputState.NEUTRAL,100);
        assertEquals(2,clocks.size());
        assertEquals(.5f,clocks.getFirst().sample().frame(),"the retired action had its real first model opportunity");
        assertEquals(1,clocks.getLast().sample().updates(),"entry B does not advance in its own MOVE consume");
    }
    @Test void modelWindowIsPublishedBeforeExitAndReplacementEntry(){
        var fsm=new MovementFSM();var order=new ArrayList<String>();
        fsm.setRuntimeBridge(new Observer(){
            @Override public void publishReactionModelWindow(int step,SourceReactionTimeline.ModelReceipt receipt){
                order.add("model:"+receipt.update());
                assertTrue(receipt.owner().sample().movementLocked(),"not an inferred post-release window");
                if(step==2)assertEquals(1,entries.size());
            }
            @Override public void publishReactionSample(SourceReactionTimeline.Sample sample){
                if(sample.stage()==SourceReactionTimeline.Stage.DETACHED)order.add("exit");
            }
            @Override public void beginReactionSourceClock(SourceReactionTimeline.Clock clock,String requestedAction,int sourceStep){
                order.add("enter");super.beginReactionSourceClock(clock,requestedAction,sourceStep);
            }
            @Override public void afterSourceUpdate(int step,MovementState state){
                if(step==1)fsm.requestHitReaction(Vec3.ZERO,0,false);
            }
        });
        fsm.requestHitReaction(Vec3.ZERO,0,false);fsm.tick(InputState.NEUTRAL,100);
        assertEquals(List.of("enter","model:1","exit","enter","model:1"),order);
    }
    @Test void sharedCommandRawThreeSuppressesTerminalUntilASeparateProducerChangesIt(){
        var observer=new Observer();var fsm=fsm(observer);
        fsm.requestHitReaction(Vec3.ZERO,0,false);fsm.writeReactionInput(Vec3.ZERO,0,3);
        for(int i=0;i<300;i++)fsm.tick(InputState.NEUTRAL,100);
        var clock=fsm.getReactionClock();
        assertEquals("hurt_special",clock.profile().action());
        assertEquals(clock.profile().frames()-1,clock.sample().frame());
        assertTrue(clock.sample().movementLocked());assertFalse(fsm.hasPendingReaction());
        // This is an explicit shared command write, not a guessed raw3 timer.
        fsm.writeReactionInput(Vec3.ZERO,0,0);fsm.tick(InputState.NEUTRAL,100);
        assertFalse(clock.sample().movementLocked());assertEquals(MovementState.WAIT,fsm.getCurrentState());
    }
    @Test void acceptedImmediateTransformSupersedesAnOlderPendingWait(){
        var fsm=fsm(new Observer());fsm.hurtInit(Vec3.ZERO,0);
        for(int i=0;i<9;i++)fsm.tick(InputState.NEUTRAL,100);
        assertTrue(fsm.hasPendingReaction()&&fsm.isEffectiveState(MovementState.WAIT),"literal unit 10001 terminal queues WAIT at update27");
        var retired=fsm.getReactionClock();
        fsm.transformInit(true,100,false);
        fsm.tick(InputState.NEUTRAL,100);
        assertEquals(MovementState.TRANSFORM,fsm.getCurrentState(),"older reaction completion cannot undo the later accepted transform");
        assertFalse(retired.sample().movementLocked());assertFalse(fsm.hasPendingReaction());
    }
    @Test void acceptedImmediateTransformSupersedesPendingGetupWithoutResurrectingOldKo(){
        var fsm=fsm(new Observer());fsm.knockdownInit(Vec3.ZERO,0,false);
        for(int i=0;i<6;i++)fsm.tick(InputState.NEUTRAL,100);
        var held=new InputState(1,0,false,false,false,false,1,false);
        fsm.beginMinecraftTick(held,held,100);
        try{
            fsm.advanceSourceStep(0);fsm.advanceSourceStep(1);
            assertTrue(fsm.isEffectiveState(MovementState.KNOCK_UP),"marker input queues getup at update20");
            var retired=fsm.getReactionClock();fsm.transformInit(true,100,false);
            fsm.advanceSourceStep(2);fsm.endMinecraftTick();
            assertEquals(MovementState.TRANSFORM,fsm.getCurrentState(),"old pending getup must not reclaim transform");
            assertEquals(SourceReactionTimeline.Stage.DETACHED,retired.sample().stage());
        }finally{fsm.abortMinecraftTick();}
    }
    @Test void laterHitStillSupersedesTheAcceptedImmediateTransform(){
        var observer=new Observer();var fsm=fsm(observer);fsm.transformInit(true,100,false);
        fsm.requestHitReaction(Vec3.ZERO,0,false);fsm.tick(InputState.NEUTRAL,100);
        assertEquals(MovementState.HURT,fsm.getCurrentState());assertEquals(List.of("hurt_melee"),observer.entries);
    }
}
