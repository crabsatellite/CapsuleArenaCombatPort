package dev.capsulearena.client.animation;

import dev.capsulearena.animation.obs.SourceObsFrameQuery;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Supplied known states, not a claimed observation of original startup. */
class SourceWrapperAdvanceTest {
    private static SourceModelSlotPlayback.Slot slot(int index,float rate,int handle,String name){
        return new SourceModelSlotPlayback.Slot(index,0,rate,0,0,.1f,handle,1,name);
    }
    private static SourceModelSlotPlayback.Slot empty(){return slot(-1,1,0,"");}
    private static SourceAnimationWrapperState.Cache cache(int h,String action,int index,float rate,int loop){
        return new SourceAnimationWrapperState.Cache(h,action,index,loop,rate,.1f);
    }
    private static SourceAnimationWrapperState.State full(int main,int overlay){
        return new SourceAnimationWrapperState.State(new SourceModelSlotPlayback.Model(true,100,empty(),slot(10,1,7,"p"),slot(20,2,7,"s")),
                cache(3,"loco",40,.7f,1),cache(main,"main",30,1.7f,1),cache(overlay,"overlay",10,3,0),
                new SourceModelSlotPlayback.Lists(List.of(),List.of()),new SourceAnimationWrapperState.StopDelay(false,0,0,0));
    }
    private static final java.util.function.BiConsumer<SourceAnimationWrapperState,SourceModelSlotPlayback.Receipt> NOOP=(w,r)->{};
    @Test void partialStatesCannotInventQueuesDelayOrRawStrings(){
        var f=full(11,7);var w=new SourceAnimationWrapperState(new SourceAnimationWrapperState.State(f.raw(),f.locomotion(),f.main(),f.overlay()));
        assertThrows(IllegalStateException.class,()->w.advanceRootClock(0,i->10,NOOP));assertThrows(IllegalStateException.class,()->w.setStopDelay(1));
    }
    @Test void bothSlotsAdvanceBeforeAnyControlAndEveryEventPhasePrecedesOverlayRetirement(){
        var w=new SourceAnimationWrapperState(full(11,7));var seen=new ArrayList<String>();
        var result=w.advanceRootClock(1f/60f,i->100,(owner,r)->{
            seen.add(r.action());assertEquals(7,owner.snapshot().overlay().handle());
            if(r.action().equals("p"))owner.writeRawRate(0,false);
            else assertEquals(1,r.frame(),1e-6,"primary event cannot change secondary's already completed advance");
        });
        assertEquals(List.of("p","s"),seen);assertEquals(.5f,result.state().raw().primary().frame(),1e-6);
        assertEquals(1,result.state().raw().secondary().frame(),1e-6);assertEquals(0,result.state().raw().secondary().rate());
    }
    @Test void sameNonzeroHandleTerminalMatrixRestoresAtMostOnceAndOnlyAfterAllEvents(){
        for(boolean p:new boolean[]{false,true})for(boolean s:new boolean[]{false,true}){
            var initial=full(11,7);var w=new SourceAnimationWrapperState(initial);var seen=new ArrayList<Integer>();
            var result=w.advanceRootClock(0,i->i==10?(p?0:100):(s?0:100),(owner,r)->seen.add(owner.snapshot().overlay().handle()));
            assertEquals(List.of(7,7),seen);assertEquals(p||s?1:0,result.terminalRestores().size());
            assertEquals(initial.main(),result.state().main(),"direct raw restore cannot rewrite cached handle/metadata");
            if(p||s){assertEquals(0,result.state().overlay().handle());assertEquals(List.of(7,7),result.state().lists().replacementEnded());
                assertEquals(30,result.state().raw().primary().animation());assertEquals("main",result.state().raw().primary().action());}
        }
    }
    @Test void rawStatusIsNotTerminalAndReplacementChannelCannotRetireAnOverlay(){
        var f=full(11,7);var raw=new SourceModelSlotPlayback.Model(true,100,empty(),empty(),empty());
        var prior=new SourceModelSlotPlayback.Lists(List.of(),List.of(7));
        var w=new SourceAnimationWrapperState(new SourceAnimationWrapperState.State(raw,f.locomotion(),f.main(),f.overlay(),prior,f.stopDelay()));
        var result=w.advanceRootClock(0,i->{fail("inactive raw lookup");return 0;},NOOP);
        assertTrue(result.terminalRestores().isEmpty());assertEquals(7,result.state().overlay().handle());assertSame(prior,result.state().lists());
    }
    @Test void zeroHandleNativePredicateIsNotSilentlyHardenedAndStaleNormalQueueIsRetained(){
        var f=full(11,0);var raw=new SourceModelSlotPlayback.Model(true,100,empty(),empty(),empty());
        var prior=new SourceModelSlotPlayback.Lists(List.of(new SourceModelSlotPlayback.Receipt(0,"old",true,0,1,1)),List.of(9));
        var w=new SourceAnimationWrapperState(new SourceAnimationWrapperState.State(raw,f.locomotion(),f.main(),f.overlay(),prior,f.stopDelay()));
        var result=w.advanceRootClock(0,i->{fail("inactive raw lookup");return 0;},NOOP);
        assertEquals(1,result.terminalRestores().size());assertEquals(30,result.state().raw().primary().animation());
        assertEquals(prior.normal(),result.state().lists().normal());assertEquals(List.of(9),result.state().lists().replacementEnded());
    }
    @Test void allWrapperHandlesZeroReturnsAfterRawAdvanceWithoutTickingDelayOrDispatching(){
        var f=full(0,0);var delay=new SourceAnimationWrapperState.StopDelay(true,1,0,2);
        var w=new SourceAnimationWrapperState(new SourceAnimationWrapperState.State(f.raw(),cache(0,"",-1,1,1),f.main(),f.overlay(),f.lists(),delay));
        var result=w.advanceRootClock(1f/60f,i->100,(owner,r)->fail("zero wrapper gate cannot query events"));
        assertFalse(result.wrapperHandleGate());assertSame(delay,result.state().stopDelay());assertEquals(.5f,result.state().raw().primary().frame(),1e-6);
        assertEquals(2,result.state().lists().normal().size());
    }
    @Test void delaySnapshotsSecondaryButExpiresFromCurrentCacheAfterThePausedAdvance(){
        var w=new SourceAnimationWrapperState(full(11,0));w.setStopDelay(2);
        assertEquals(2,w.snapshot().stopDelay().savedLiveRate());assertEquals(0,w.snapshot().raw().primary().rate());
        var first=w.advanceRootClock(1f/60f,i->100,NOOP);assertEquals(0,first.state().raw().secondary().frame());assertEquals(1,first.state().stopDelay().counter());
        var second=w.advanceRootClock(1f/60f,i->100,NOOP);assertEquals(0,second.state().raw().secondary().frame());assertEquals(1.7f,second.state().raw().secondary().rate());
        assertEquals(new SourceAnimationWrapperState.StopDelay(false,0,0,1),second.state().stopDelay());
        var third=w.advanceRootClock(1f/60f,i->100,NOOP);assertEquals(.85f,third.state().raw().secondary().frame(),1e-6);
    }
    @Test void delayRestoreCachePrecedenceHandlesMainOverlayAndLocomotionIndependently(){
        for(int main:new int[]{0,11})for(int overlay:new int[]{0,7}){
            var w=new SourceAnimationWrapperState(full(main,overlay));w.setStopDelay(1);
            var after=w.advanceRootClock(0,i->100,NOOP).state();
            assertEquals(overlay!=0?3:main!=0?1.7f:.7f,after.raw().primary().rate());
            assertEquals(main!=0?1.7f:overlay!=0?3:.7f,after.raw().secondary().rate());
        }
    }
    @Test void wrapperCommandDuringDelayChangesTheRestorationCacheButPlayrateDoesNot(){
        var w=new SourceAnimationWrapperState(full(11,0));w.setStopDelay(1);
        w.play(new SourceAnimationWrapperState.Request("new-main",30,0,2.3f,.01f,2,false,true));
        w.writeRawRate(.4f,false);
        var result=w.advanceRootClock(1f/60f,i->100,NOOP);
        assertEquals(.2f,result.state().raw().primary().frame(),1e-6);assertEquals(2.3f,result.state().raw().primary().rate());
        assertEquals(2.3f,result.state().main().entryRate());
    }
    @Test void zeroDisablesWithoutRestoreAndUint16CounterWrapIsNotAnUnboundedInteger(){
        var w=new SourceAnimationWrapperState(full(11,0));w.setStopDelay(10);w.setStopDelay(0);
        assertEquals(0,w.snapshot().raw().secondary().rate());assertEquals(2,w.snapshot().stopDelay().savedLiveRate());
        var f=full(11,0);var wrap=new SourceAnimationWrapperState(new SourceAnimationWrapperState.State(f.raw(),f.locomotion(),f.main(),f.overlay(),f.lists(),
                new SourceAnimationWrapperState.StopDelay(true,65535,65535,2)));
        assertEquals(new SourceAnimationWrapperState.StopDelay(true,65535,0,2),wrap.advanceRootClock(0,i->100,NOOP).state().stopDelay());
    }
    @Test void expiryPrecedesAllReceiptEventsAndLastAbsoluteRateWriteWins(){
        var w=new SourceAnimationWrapperState(full(11,0));w.setStopDelay(1);var seen=new ArrayList<Float>();
        var result=w.advanceRootClock(1f/60f,i->100,(owner,r)->{
            seen.add(owner.snapshot().raw().primary().rate());owner.writeRawRate(r.action().equals("p")?.3f:.6f,false);
        });
        assertEquals(List.of(1.7f,.3f),seen);assertEquals(.6f,result.state().raw().primary().rate());
        assertEquals(0,result.state().raw().primary().frame());assertEquals(1.7f,result.state().main().entryRate());
    }
    @Test void stopEventArmsAfterBothAdvancesAndPausedZeroOriginQueriesAreNotDeduplicated(){
        var w=new SourceAnimationWrapperState(full(11,0));var current=w.advanceRootClock(1f/60f,i->100,(owner,r)->{if(r.action().equals("p"))owner.setStopDelay(2);});
        assertEquals(.5f,current.state().raw().primary().frame(),1e-6);assertEquals(1,current.state().raw().secondary().frame(),1e-6);
        assertEquals(0,current.state().stopDelay().counter());assertEquals(0,current.state().raw().secondary().rate());
        var f=full(11,0);var frozen=SourceModelSlotPlayback.writeRate(f.raw(),0,false);
        var origin=new SourceAnimationWrapperState(new SourceAnimationWrapperState.State(frozen,f.locomotion(),f.main(),f.overlay(),f.lists(),f.stopDelay()));
        int[] events={0};for(int i=0;i<3;i++)origin.advanceRootClock(0,index->100,(owner,r)->{
            if(SourceObsFrameQuery.includes(0,r.previousFrame(),r.frame(),r.terminalFrame()))events[0]++;
        });
        assertEquals(6,events[0],"each receipt's native float window is queried again; no attack-local dedup");
    }
    @Test void explicitResetPreservesObservedQueuesDelayAndRawStringsAndOpaqueWriterInvalidates(){
        var w=new SourceAnimationWrapperState(full(11,7));w.setStopDelay(4);var before=w.snapshot();w.reset();var after=w.snapshot();
        assertSame(before.lists(),after.lists());assertSame(before.stopDelay(),after.stopDelay());
        assertEquals("p",after.raw().primary().action());assertEquals(-1,after.raw().primary().animation());
        w.invalidate();assertThrows(IllegalStateException.class,()->w.advanceRootClock(0,i->100,NOOP));
        assertThrows(IllegalStateException.class,()->w.writeRawRate(1,false));
    }
    @Test void failedEventPassCannotBeRetriedAsACompleteKnownModelUpdate(){
        var w=new SourceAnimationWrapperState(full(11,7));
        assertThrows(IllegalArgumentException.class,()->w.advanceRootClock(1f/60f,i->100,(owner,r)->{
            owner.writeRawRate(.4f,false);throw new IllegalArgumentException("unresolved producer");
        }));
        assertEquals(.5f,w.snapshot().raw().primary().frame(),1e-6,"retain partial state for diagnosis, not rollback fiction");
        assertEquals(.4f,w.snapshot().raw().secondary().rate());
        assertThrows(IllegalStateException.class,()->w.advanceRootClock(0,i->100,NOOP));
        assertThrows(IllegalStateException.class,w::reset);
    }
    @Test void livePhasesRunAttachmentsBeforeGateAndWholeQueueReconciliationBeforeAnyEvents(){
        var w=new SourceAnimationWrapperState(full(11,7));var order=new ArrayList<String>();
        w.setStopDelay(1);
        var phases=new SourceAnimationWrapperState.UpdatePhases(owner->{
            order.add("attachments");assertTrue(owner.snapshot().stopDelay().active());
        },(owner,all)->{
            assertFalse(owner.snapshot().stopDelay().active(),"expiry precedes fade/reconciliation");
            order.add("fade");for(var receipt:all)order.add("reconcile-"+receipt.action());
        },(owner,r)->{assertEquals(7,owner.snapshot().overlay().handle());order.add("event-"+r.action());});
        var result=w.advance(0,i->0,phases);
        assertEquals(List.of("attachments","fade","reconcile-p","reconcile-s","event-p","event-s"),order);
        assertEquals(1,result.terminalRestores().size());
    }
    @Test void fadeRunsForEmptyQueueButNotForZeroHandleGateWhileAttachmentsAlwaysRun(){
        for(boolean gate:new boolean[]{false,true}){
            var f=full(gate?11:0,0);var order=new ArrayList<String>();
            var w=new SourceAnimationWrapperState(new SourceAnimationWrapperState.State(
                    new SourceModelSlotPlayback.Model(true,100,empty(),empty(),empty()),
                    cache(0,"",-1,1,1),f.main(),f.overlay(),f.lists(),f.stopDelay()));
            w.advance(0,i->100,new SourceAnimationWrapperState.UpdatePhases(owner->order.add("attachments"),
                    (owner,all)->{assertTrue(all.isEmpty());order.add("fade");},(owner,r)->fail("empty queue")));
            assertEquals(gate?List.of("attachments","fade"):List.of("attachments"),order);
        }
    }
    @Test void mutableResolverAndRecursiveSameModelUpdateCannotSignACompletedHistory(){
        var w=new SourceAnimationWrapperState(full(11,7));
        assertThrows(IllegalStateException.class,()->w.advanceRootClock(0,i->{w.writeRawRate(.4f,false);return 100;},NOOP));
        assertThrows(IllegalStateException.class,()->w.play(new SourceAnimationWrapperState.Request("a",10,0,1,.1f,2,false,false)));
        var recursive=new SourceAnimationWrapperState(full(11,7));
        assertThrows(IllegalStateException.class,()->recursive.advanceRootClock(0,i->100,(owner,r)->owner.advanceRootClock(0,i->100,NOOP)));
        assertThrows(IllegalStateException.class,recursive::reset);
    }
    @Test void mutableResolverThrowInvalidatesRatherThanHidingItsWriterBehindTheLookupFailure(){
        var w=new SourceAnimationWrapperState(full(11,7));
        var failure=assertThrows(IllegalArgumentException.class,()->w.advanceRootClock(0,i->{
            w.writeRawRate(.4f,false);throw new IllegalArgumentException("lookup");
        },NOOP));
        assertEquals("lookup",failure.getMessage());
        assertEquals(.4f,w.snapshot().raw().primary().rate(),"retain the actual partial writer for diagnosis");
        assertThrows(IllegalStateException.class,()->w.advanceRootClock(0,i->100,NOOP));
        assertThrows(IllegalStateException.class,w::reset);
    }
    @Test void readOnlyResolverFailureLeavesTheUncommittedStateRetryable(){
        var initial=full(11,7);var w=new SourceAnimationWrapperState(initial);
        assertThrows(IllegalArgumentException.class,()->w.advanceRootClock(0,i->{
            throw new IllegalArgumentException("lookup");
        },NOOP));
        assertSame(initial,w.snapshot(),"a pure lookup failure committed no model update");
        assertTrue(w.advanceRootClock(1f/60f,i->100,NOOP).wrapperHandleGate());
        assertEquals(.5f,w.snapshot().raw().primary().frame(),1e-6);
    }
}
