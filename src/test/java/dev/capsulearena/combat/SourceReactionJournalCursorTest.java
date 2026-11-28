package dev.capsulearena.combat;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.capsulearena.combat.SourceReactionModelJournal.*;
import static dev.capsulearena.combat.SourceReactionWireEnvelope.*;
import static dev.capsulearena.combat.SourceReactionJournalCursor.*;

/** Adapter ordering tests, not a real OBS consumer or gameplay acceptance. */
class SourceReactionJournalCursorTest {
    private static final UUID ACTOR=UUID.randomUUID(),STREAM=UUID.randomUUID();
    private static final Header HEADER=new Header(1,7,ACTOR,STREAM,1);
    private static final ProfileId PROFILE=new ProfileId("0209","hurt_melee","0658",200);
    private static FinalState state(long generation,int updates){
        return new FinalState(true,generation,"10001",PROFILE,
                new SourceReactionTimeline.Sample(SourceReactionTimeline.Stage.HURT,updates,updates*.5f,1,0,-1,-1,0),1,11);
    }
    private static Window window(long generation,int update,int step){
        return new Window(generation,update,step,"10001",PROFILE,(int)generation,null,
                Float.floatToRawIntBits((update-1)*.5f),Float.floatToRawIntBits(update*.5f),Float.floatToRawIntBits(199),Float.floatToRawIntBits(1),false,
                List.of(),HostAnchor.of(-0d,2,3,-0f,0,.15f));
    }
    private static Live live(long serial,FinalState state,Window... windows){
        return new Live(HEADER,new Batch(ACTOR,STREAM,serial,20+serial,30+(int)serial,true,Fault.NONE,List.of(windows),List.of(),state));
    }
    private static SourceReactionJournalCursor cursor(){return new SourceReactionJournalCursor(new Baseline(HEADER,0,Health.HEALTHY,0,state(1,0)));}
    private static SourceReactionJournalCursor beforeEntry(){return new SourceReactionJournalCursor(new Baseline(HEADER,0,Health.HEALTHY,0,
            new FinalState(false,0,"10001",null,null,null,1)));}
    private static EntryIntent entry(long generation,int after,int step){return new EntryIntent(after,step,generation,"10001","hurt_melee",PROFILE,(int)generation,null,false,HostAnchor.of(0,0,0,0,0,1));}
    private static ClearIntent clear(long generation,int after,int step){return new ClearIntent(after,step,generation,"10001",PROFILE,(int)generation,null,ClearReason.MC_CINEMATIC_REPLACEMENT,HostAnchor.of(0,0,0,0,0,1));}
    private static FinalState absent(long generation){return new FinalState(false,generation,"10001",null,null,null,1);}
    @Test void entryAndClearWithoutModelBothRequireOrderedCompleteCallbacks(){
        var cursor=beforeEntry();var e=entry(1,0,1);var c=clear(1,0,1);
        var live=new Live(HEADER,new Batch(ACTOR,STREAM,1,1,1,true,Fault.NONE,List.of(),List.of(e,c),absent(1)));
        assertEquals(Result.ACCEPTED,cursor.accept(live));assertEquals(1,cursor.snapshot().pendingEntries());assertEquals(1,cursor.snapshot().pendingClears());
        var seen=new ArrayList<TimelineItem>();assertEquals(1,cursor.drainTimeline(item->{if(item instanceof ClearIntent)return WindowOutcome.WAITING_FOR_FULL_CONTEXT;seen.add(item);return WindowOutcome.COMPLETE;}));
        assertEquals(List.of(e),seen);assertEquals(c,cursor.firstPendingItem().item());assertNull(cursor.firstPending());
        assertEquals(0,cursor.drain(w->{fail("clear is not a MODEL callback");return WindowOutcome.COMPLETE;}));
        assertEquals(0,cursor.snapshot().committedFinal().generation());
        assertEquals(1,cursor.drainTimeline(item->{assertSame(c,item);return WindowOutcome.COMPLETE;}));
        assertEquals(absent(1),cursor.snapshot().committedFinal());assertEquals(0,cursor.snapshot().pendingClears());
        assertEquals(Result.DUPLICATE,cursor.accept(live));assertEquals(0,cursor.drainTimeline(item->{fail("command replay");return WindowOutcome.COMPLETE;}));
    }
    @Test void clearIdentityBindsToEarlierPublicationEntryAndModel(){
        for(int mutation=0;mutation<4;mutation++){
            var cursor=beforeEntry();var e=entry(1,0,1);var w=window(1,1,2);
            cursor.accept(new Live(HEADER,new Batch(ACTOR,STREAM,1,1,1,true,Fault.NONE,List.of(w),List.of(e),state(1,1))));
            var c=clear(1,0,0);
            var contact=mutation==3?new OrdinaryContactKey(new OrdinaryShotKey(UUID.randomUUID(),UUID.randomUUID(),1,1,0,OrdinaryShotKey.Origin.MELEE),1,ACTOR):null;
            var changed=new ClearIntent(0,0,1,mutation==1?"10002":"10001",PROFILE,mutation==2?2:1,contact,c.reason(),c.hostAnchor());
            var live=new Live(HEADER,new Batch(ACTOR,STREAM,2,2,2,true,Fault.NONE,List.of(),List.of(changed),absent(1)));
            if(mutation==0){
                assertEquals(Result.ACCEPTED,cursor.accept(live));var seen=new ArrayList<TimelineItem>();
                assertEquals(3,cursor.drainTimeline(item->{seen.add(item);return WindowOutcome.COMPLETE;}));assertEquals(List.of(e,w,changed),seen);
            }else{
                assertEquals(Result.INVALID_LINEAGE,cursor.accept(live));assertEquals(0,cursor.snapshot().pendingClears());assertEquals(0,cursor.snapshot().pendingEntries());
                assertTrue(cursor.pendingWindows().isEmpty());
            }
        }
    }
    @Test void clockAbsentBaselineAndActualClearBothForbidLaterOldWindows(){
        for(boolean actualClear:new boolean[]{true,false}){
            var cursor=actualClear?cursor():new SourceReactionJournalCursor(new Baseline(HEADER,1,Health.HEALTHY,0,absent(1)));
            if(actualClear)assertEquals(Result.ACCEPTED,cursor.accept(new Live(HEADER,new Batch(ACTOR,STREAM,1,1,1,true,Fault.NONE,List.of(),List.of(clear(1,0,0)),absent(1)))));
            assertEquals(Result.INVALID_LINEAGE,cursor.accept(live(2,absent(1),window(1,1,1))));
            assertEquals(0,cursor.snapshot().pendingClears());assertEquals(0,cursor.snapshot().pendingWindows());
        }
    }
    @Test void gapConflictIncompleteAndStreamFaultDropPendingClearsToo(){
        for(int mode=0;mode<4;mode++){
            var cursor=cursor();var live=new Live(HEADER,new Batch(ACTOR,STREAM,1,1,1,true,Fault.NONE,List.of(),List.of(clear(1,0,0)),absent(1)));
            assertEquals(Result.ACCEPTED,cursor.accept(live));assertEquals(1,cursor.pendingClears().size());
            if(mode==0)assertEquals(Result.GAP,cursor.accept(live(3,absent(1))));
            if(mode==1){var c=clear(1,0,0);assertEquals(Result.CONFLICT,cursor.accept(new Live(HEADER,new Batch(ACTOR,STREAM,1,1,1,true,Fault.NONE,List.of(),
                    List.of(new ClearIntent(0,0,1,"10001",PROFILE,1,null,ClearReason.MC_RESPAWN,c.hostAnchor())),absent(1)))));}
            if(mode==2)assertEquals(Result.SCALAR_ONLY,cursor.accept(new Live(HEADER,new Batch(ACTOR,STREAM,2,2,2,false,Fault.INCOMPLETE_TICK,List.of(),List.of(),absent(1)))));
            if(mode==3)cursor.accept(new StreamFault(HEADER,1,2,2,StreamFailure.UNPUBLISHABLE_MODEL));
            assertTrue(cursor.pendingClears().isEmpty());assertEquals(0,cursor.snapshot().pendingClears());
            assertEquals(0,cursor.drainTimeline(item->{fail("cleared pending suffix replay");return WindowOutcome.COMPLETE;}));
        }
    }
    @Test void finalOnlyEntryRequiresItsOwnCommitAndWindowOnlyConsumerCannotSkipIt(){
        var cursor=beforeEntry();var e=entry(1,0,3);var finalState=state(1,0);
        var live=new Live(HEADER,new Batch(ACTOR,STREAM,1,1,1,true,Fault.NONE,List.of(),List.of(e),finalState));
        assertEquals(Result.ACCEPTED,cursor.accept(live));assertNull(cursor.firstPending());assertEquals(e,cursor.firstPendingItem().item());
        assertEquals(0,cursor.drain(w->{fail("no synthetic frame-zero window");return WindowOutcome.COMPLETE;}));
        assertEquals(0,cursor.snapshot().committedFinal().generation());assertEquals(1,cursor.snapshot().pendingEntries());
        assertEquals(0,cursor.drainTimeline(item->WindowOutcome.WAITING_FOR_FULL_CONTEXT));
        assertEquals(1,cursor.drainTimeline(item->{assertSame(e,item);return WindowOutcome.COMPLETE;}));
        assertEquals(finalState,cursor.snapshot().committedFinal());assertEquals(0,cursor.snapshot().pendingEntries());
        assertEquals(Result.DUPLICATE,cursor.accept(live));assertEquals(0,cursor.drainTimeline(item->{fail("entry replay");return WindowOutcome.COMPLETE;}));
    }
    @Test void timelineDrainsBeforeInstallingFinalOnlyReplacementAndFaultNeverReplaysPrefix(){
        for(boolean fault:new boolean[]{false,true}){
            var cursor=beforeEntry();var a=window(1,1,2);var b=window(2,1,3);
            var e=List.of(entry(1,0,1),entry(2,1,2),entry(3,2,3));var batch=new Batch(ACTOR,STREAM,1,1,1,true,Fault.NONE,List.of(a,b),e,state(3,0));
            assertEquals(Result.ACCEPTED,cursor.accept(new Live(HEADER,batch)));assertEquals(3,cursor.snapshot().pendingEntries());
            var seen=new ArrayList<TimelineItem>();int[] count={0};
            int completed=cursor.drainTimeline(item->{if(fault&&++count[0]==3)return WindowOutcome.FAULT;seen.add(item);return WindowOutcome.COMPLETE;});
            if(fault){assertEquals(2,completed);assertEquals(Result.CONSUMER_FAULT,cursor.snapshot().lastResult());}
            else{assertEquals(5,completed);assertEquals(batch.timeline(),seen);assertEquals(3,cursor.snapshot().committedFinal().generation());}
            assertEquals(0,cursor.snapshot().pendingEntries());assertEquals(0,cursor.snapshot().pendingWindows());
            assertEquals(0,cursor.drainTimeline(item->{fail("completed prefix replay");return WindowOutcome.COMPLETE;}));
        }
    }
    @Test void entryIdentityBindsItsFirstWindowEvenAcrossPublications(){
        for(int mutation=0;mutation<4;mutation++){
            var cursor=beforeEntry();var e=entry(1,0,3);
            assertEquals(Result.ACCEPTED,cursor.accept(new Live(HEADER,new Batch(ACTOR,STREAM,1,1,1,true,Fault.NONE,List.of(),List.of(e),state(1,0)))));
            var w=window(1,1,1);
            var contact=mutation==3?new OrdinaryContactKey(new OrdinaryShotKey(UUID.randomUUID(),UUID.randomUUID(),1,1,0,OrdinaryShotKey.Origin.MELEE),1,ACTOR):null;
            var next=new Window(w.generation(),w.modelUpdate(),w.sourceStep(),mutation==1?"10002":w.unitAtAdmission(),w.profile(),mutation==2?2:w.presentationSequence(),contact,
                    w.previousFrameBits(),w.frameBits(),w.terminalBits(),w.rateBits(),w.finished(),w.crossedControls(),w.hostAnchor());
            if(mutation==0){
                assertEquals(Result.ACCEPTED,cursor.accept(live(2,state(1,1),next)));
                var seen=new ArrayList<TimelineItem>();assertEquals(2,cursor.drainTimeline(item->{seen.add(item);return WindowOutcome.COMPLETE;}));
                assertEquals(List.of(e,next),seen);
            }else{
                assertEquals(Result.INVALID_LINEAGE,cursor.accept(live(2,state(1,1),next)));
                assertEquals(0,cursor.snapshot().pendingEntries());assertEquals(0,cursor.snapshot().pendingWindows());
                assertEquals(0,cursor.drainTimeline(item->{fail("invalid owner prefix replay");return WindowOutcome.COMPLETE;}));
            }
        }
    }
    @Test void lateTrackingBaselineAndStreamBarrierDoNotReplayEntryHistory(){
        var cursor=new SourceReactionJournalCursor(new Baseline(HEADER,10,Health.HEALTHY,0,state(1,0)));
        var old=new Live(HEADER,new Batch(ACTOR,STREAM,10,1,1,true,Fault.NONE,List.of(),List.of(entry(1,0,1)),state(1,0)));
        assertEquals(Result.STALE,cursor.accept(old));assertTrue(cursor.pendingEntries().isEmpty());
        var next=new Live(HEADER,new Batch(ACTOR,STREAM,11,2,2,true,Fault.NONE,List.of(),List.of(entry(2,0,2)),state(2,0)));
        assertEquals(Result.ACCEPTED,cursor.accept(next));assertEquals(1,cursor.snapshot().pendingEntries());
        cursor.accept(new StreamFault(HEADER,11,2,2,StreamFailure.UNPUBLISHABLE_MODEL));
        assertTrue(cursor.pendingEntries().isEmpty());assertEquals(0,cursor.drainTimeline(item->WindowOutcome.COMPLETE));
    }
    @Test void headBindsItsOwnPublicationNotNewestIngressAndReadDoesNotCommit(){
        var cursor=cursor();var a=window(1,1,1);var b=window(1,2,1);
        cursor.accept(live(1,state(1,1),a));cursor.accept(live(2,state(1,2),b));
        assertEquals(2,cursor.snapshot().lastSerial());
        assertEquals(new Head(HEADER,1,21,31,a),cursor.firstPending());
        assertEquals(0,cursor.snapshot().committedFinal().sample().updates());
        int[] seen={0};assertEquals(1,cursor.drain(w->++seen[0]==1?WindowOutcome.COMPLETE:WindowOutcome.WAITING_FOR_FULL_CONTEXT));
        assertEquals(new Head(HEADER,2,22,32,b),cursor.firstPending());
        cursor.drain(w->WindowOutcome.COMPLETE);assertNull(cursor.firstPending());
    }
    @Test void orderedABWindowsCommitFinalOnlyCAfterCompleteDrain(){
        var cursor=cursor();var a=window(1,1,1);var b=window(2,1,2);var end=state(3,0);
        assertEquals(Result.ACCEPTED,cursor.accept(live(1,end,a,b)));
        assertEquals(1,cursor.snapshot().committedFinal().generation());
        var seen=new ArrayList<Window>();assertEquals(2,cursor.drain(w->{seen.add(w);return WindowOutcome.COMPLETE;}));
        assertEquals(List.of(a,b),seen);assertEquals(end,cursor.snapshot().committedFinal());assertEquals(0,cursor.snapshot().pendingWindows());
        assertEquals(0,cursor.drain(w->{fail("replay");return WindowOutcome.COMPLETE;}));
        assertEquals(Result.ACCEPTED,cursor.accept(live(2,state(3,1),window(3,1,1))));
    }
    @Test void duplicateAndStaleNeverReplayAndForeignLeavesHighWater(){
        var cursor=cursor();var first=live(1,state(1,1),window(1,1,1));cursor.accept(first);cursor.drain(w->WindowOutcome.COMPLETE);
        assertEquals(Result.DUPLICATE,cursor.accept(first));
        var second=live(2,state(1,2),window(1,2,1));cursor.accept(second);
        assertEquals(Result.STALE,cursor.accept(first));
        var foreign=new Live(new Header(1,7,ACTOR,STREAM,2),second.batch());
        assertEquals(Result.FOREIGN,cursor.accept(foreign));assertEquals(2,cursor.snapshot().lastSerial());assertEquals(1,cursor.snapshot().pendingWindows());
    }
    @Test void conflictedDuplicateClearsUndeliveredAndSuppressesWholeGeneration(){
        var cursor=cursor();cursor.accept(live(1,state(1,1),window(1,1,1)));
        assertEquals(Result.CONFLICT,cursor.accept(live(1,state(1,2),window(1,2,1))));assertTrue(cursor.pendingWindows().isEmpty());
        assertEquals(Result.SCALAR_ONLY,cursor.accept(live(2,state(1,3),window(1,3,1))));
        assertEquals(Result.ACCEPTED,cursor.accept(live(3,state(2,1),window(2,1,1))));
    }
    @Test void gapSuppressesCurrentGenerationAndOnlyNewUpdateOneRecovers(){
        var cursor=cursor();assertEquals(Result.GAP,cursor.accept(live(2,state(1,2),window(1,2,1))));
        assertEquals(Result.SCALAR_ONLY,cursor.accept(live(3,state(1,3),window(1,3,1))));
        assertEquals(Result.INVALID_LINEAGE,cursor.accept(live(4,state(2,2),window(2,2,1))));
        assertEquals(Result.ACCEPTED,cursor.accept(live(5,state(3,1),window(3,1,1))));
    }
    @Test void incompleteBatchIsScalarOnlyWithoutReplay(){
        var cursor=cursor();cursor.accept(live(1,state(1,1),window(1,1,1)));
        var f=state(1,2);var fault=new Live(HEADER,new Batch(ACTOR,STREAM,2,40,50,false,Fault.INCOMPLETE_TICK,List.of(),List.of(),f));
        assertEquals(Result.SCALAR_ONLY,cursor.accept(fault));assertEquals(f,cursor.snapshot().committedFinal());
        assertEquals(0,cursor.drain(w->{fail("incomplete prefix replay");return WindowOutcome.COMPLETE;}));
        assertEquals(Result.ACCEPTED,cursor.accept(live(3,state(2,1),window(2,1,1))));
    }
    @Test void streamBarrierCannotRecoverInSameStream(){
        var cursor=cursor();cursor.accept(live(1,state(1,1),window(1,1,1)));
        assertEquals(Result.STREAM_FAULTED,cursor.accept(new StreamFault(HEADER,1,9,10,StreamFailure.UNPUBLISHABLE_MODEL)));
        assertEquals(Result.STREAM_FAULTED,cursor.accept(live(2,state(2,1),window(2,1,1))));
        assertTrue(cursor.snapshot().streamFaulted());assertEquals(0,cursor.drain(w->WindowOutcome.COMPLETE));
    }
    @Test void missingFullContextRetainsWindowAndDoesNotCommitFinal(){
        var cursor=cursor();cursor.accept(live(1,state(1,2),window(1,1,1),window(1,2,2)));
        assertEquals(0,cursor.drain(w->WindowOutcome.WAITING_FOR_FULL_CONTEXT));assertEquals(0,cursor.snapshot().committedFinal().sample().updates());
        int[] count={0};assertEquals(1,cursor.drain(w->++count[0]==1?WindowOutcome.COMPLETE:WindowOutcome.WAITING_FOR_FULL_CONTEXT));
        assertEquals(1,cursor.snapshot().pendingWindows());assertEquals(0,cursor.snapshot().committedFinal().sample().updates());
        var seen=new ArrayList<Window>();assertEquals(1,cursor.drain(w->{seen.add(w);return WindowOutcome.COMPLETE;}));
        assertEquals(2,seen.getFirst().modelUpdate());assertEquals(2,cursor.snapshot().committedFinal().sample().updates());
    }
    @Test void consumerFaultDoesNotReplayCompletedPrefix(){
        for(boolean throwsException:new boolean[]{false,true}){
            var cursor=cursor();cursor.accept(live(1,state(1,2),window(1,1,1),window(1,2,2)));int[] count={0};
            assertEquals(1,cursor.drain(w->{if(++count[0]==1)return WindowOutcome.COMPLETE;if(throwsException)throw new IllegalStateException("fixture");return WindowOutcome.FAULT;}));
            assertEquals(Result.CONSUMER_FAULT,cursor.snapshot().lastResult());assertTrue(cursor.pendingWindows().isEmpty());
            assertEquals(0,cursor.drain(w->{fail("completed prefix replay");return WindowOutcome.COMPLETE;}));
        }
    }
    @Test void lateJoinHighWaterAndExistingUpdatesNeverReplayHistory(){
        var cursor=new SourceReactionJournalCursor(new Baseline(HEADER,10,Health.HEALTHY,0,state(1,9)));
        assertEquals(Result.STALE,cursor.accept(live(10,state(1,9),window(1,9,1))));
        assertEquals(Result.SCALAR_ONLY,cursor.accept(live(11,state(1,10),window(1,10,1))));
        assertEquals(0,cursor.drain(w->{fail("late join history");return WindowOutcome.COMPLETE;}));
        assertEquals(Result.ACCEPTED,cursor.accept(live(12,state(2,1),window(2,1,1))));
    }
    @Test void queueOverflowDropsAllUndeliveredNotOldestPrefix(){
        var cursor=cursor();for(int i=1;i<=MAX_BATCHES;i++)assertEquals(Result.ACCEPTED,cursor.accept(live(i,state(1,i),window(1,i,1))));
        assertEquals(MAX_BATCHES,cursor.snapshot().pendingBatches());
        assertEquals(Result.OVERFLOW,cursor.accept(live(33,state(1,33),window(1,33,1))));assertEquals(0,cursor.snapshot().pendingWindows());
        assertEquals(0,cursor.drain(w->{fail("overflow suffix");return WindowOutcome.COMPLETE;}));
        assertEquals(Result.ACCEPTED,cursor.accept(live(34,state(2,1),window(2,1,1))));
    }
    @Test void sameGenerationCannotChangeImmutableWindowIdentity(){
        var cursor=cursor();cursor.accept(live(1,state(1,1),window(1,1,1)));var next=window(1,2,1);
        var relabelled=new Window(next.generation(),next.modelUpdate(),next.sourceStep(),"10002",next.profile(),next.presentationSequence(),null,
                next.previousFrameBits(),next.frameBits(),next.terminalBits(),next.rateBits(),next.finished(),next.crossedControls(),next.hostAnchor());
        assertEquals(Result.INVALID_LINEAGE,cursor.accept(live(2,state(1,2),relabelled)));assertTrue(cursor.pendingWindows().isEmpty());
    }
    @Test void repeatedZeroWindowsAreDistinctRealUpdates(){
        var cursor=cursor();var p=new ProfileId("0209","hurt_melee","0658",1);
        var zero=new FinalState(true,1,"10001",p,new SourceReactionTimeline.Sample(SourceReactionTimeline.Stage.HURT,0,0,0,0,-1,-1,0),1,11);
        cursor=new SourceReactionJournalCursor(new Baseline(HEADER,0,Health.HEALTHY,0,zero));
        var windows=new ArrayList<Window>();for(int i=1;i<=3;i++)windows.add(new Window(1,i,i,"10001",p,1,null,0,0,0,0,true,List.of(),HostAnchor.of(0,0,0,0,0,1)));
        var end=new FinalState(true,1,"10001",p,new SourceReactionTimeline.Sample(SourceReactionTimeline.Stage.HURT,3,0,0,0,-1,-1,0),1,11);
        cursor.accept(live(1,end,windows.toArray(Window[]::new)));assertEquals(3,cursor.drain(w->WindowOutcome.COMPLETE));
    }
    @Test void finalScalarCannotHideMissingModelWindowInSameBatch(){
        var cursor=cursor();assertEquals(Result.INVALID_LINEAGE,cursor.accept(live(1,state(1,2),window(1,1,1))));
        assertTrue(cursor.pendingWindows().isEmpty(),"W1 must not play before the hidden W2 gap is detected");
    }
    @Test void finalOnlyNewGenerationMustHaveNoCompletedModelUpdates(){
        var cursor=cursor();assertEquals(Result.INVALID_LINEAGE,cursor.accept(live(1,state(2,2),window(1,1,1))));
        assertTrue(cursor.pendingWindows().isEmpty(),"earlier generation cannot play when final generation hid its MODEL prefix");
    }
    @Test void sameGenerationFinalCannotRewindAfterClockRetired(){
        var cursor=cursor();cursor.accept(live(1,new FinalState(false,1,"10001",null,null,1,1),window(1,1,1)));cursor.drain(w->WindowOutcome.COMPLETE);
        assertEquals(Result.INVALID_LINEAGE,cursor.accept(live(2,state(1,2),window(1,2,1))));
    }
    @Test void actualTailDetachedAndDoneClocksHaveLegitimateScalarOnlyUpdates(){
        for(var stage:List.of(SourceReactionTimeline.Stage.TAIL,SourceReactionTimeline.Stage.DETACHED,SourceReactionTimeline.Stage.DONE)){
            var p=new Producer(ACTOR,STREAM);var clock=new SourceReactionTimeline.Clock(new SourceReactionTimeline.Profile("0209","hurt_melee","0658",40,List.of(),true),stage==SourceReactionTimeline.Stage.TAIL);
            p.activate(clock,"10001",1,null);
            var baseline=new Baseline(HEADER,0,Health.HEALTHY,0,p.finalState(clock,"10001",1,11));var cursor=new SourceReactionJournalCursor(baseline);
            p.begin(1,1);p.append(1,clock.advanceModelPhase(),HostAnchor.of(0,0,0,0,0,1));
            if(stage==SourceReactionTimeline.Stage.TAIL){clock.enterGetup();clock.exitMovementOwner();}
            else if(stage==SourceReactionTimeline.Stage.DETACHED)clock.exitMovementOwner();else clock.completeMovementOwner();
            assertNull(clock.advanceModelPhase());assertNull(clock.advanceModelPhase());assertEquals(stage,clock.sample().stage());
            var batch=p.finish(p.finalState(clock,"10001",1,1));assertEquals(Result.ACCEPTED,cursor.accept(new Live(HEADER,batch)));assertEquals(1,cursor.drain(w->WindowOutcome.COMPLETE));
            p.begin(2,2);assertNull(clock.advanceModelPhase());var second=p.finish(p.finalState(clock,"10001",1,1));
            if(stage==SourceReactionTimeline.Stage.DONE)assertNull(second);else{assertNotNull(second);assertTrue(second.windows().isEmpty());assertEquals(Result.SCALAR_ONLY,cursor.accept(new Live(HEADER,second)));}
        }
    }
    @Test void gapConflictAndIncompleteCannotRollCurrentScalarBack(){
        for(int fault=0;fault<3;fault++){
            var current=state(5,10);var cursor=new SourceReactionJournalCursor(new Baseline(HEADER,10,Health.HEALTHY,0,current));
            if(fault==1)cursor.accept(live(11,state(5,11),window(5,11,1)));
            var bad= fault==2?new Live(HEADER,new Batch(ACTOR,STREAM,11,1,1,false,Fault.INCOMPLETE_TICK,List.of(),List.of(),state(4,1))):live(fault==0?12:11,state(4,1),window(4,1,1));
            assertEquals(fault==0?Result.GAP:fault==1?Result.CONFLICT:Result.SCALAR_ONLY,cursor.accept(bad));
            assertEquals(5,cursor.snapshot().committedFinal().generation());assertEquals(fault==1?11:10,cursor.snapshot().committedFinal().sample().updates());
            assertTrue(cursor.snapshot().suppressedThroughGeneration()>=5);assertTrue(cursor.pendingWindows().isEmpty());
        }
    }
}
