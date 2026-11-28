package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceReactionModelJournalTest {
    private static final SourceReactionModelJournal.HostAnchor ANCHOR=SourceReactionModelJournal.HostAnchor.of(1,2,3,45,0,.15f);
    private static SourceReactionTimeline.Clock clock(String action,int frames){
        return new SourceReactionTimeline.Clock(new SourceReactionTimeline.Profile("0209",action,"0658",frames,List.of(),true),false);
    }
    private static SourceReactionModelJournal.FinalState end(SourceReactionModelJournal.Producer p,SourceReactionTimeline.Clock clock){return p.finalState(clock,"10001",null,11);}
    @Test void actualClearAfterFinalOnlyEntryRetainsOrderWithoutChangingItsClockOrModel(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",40);p.begin(1,1);
        p.activateInTick(a,"10001",1,null,"hurt_melee",1,ANCHOR);var before=a.sample();
        p.clear(a,1,SourceReactionModelJournal.ClearReason.MC_CINEMATIC_REPLACEMENT,ANCHOR);
        var batch=p.finish(end(p,null));assertEquals(before,a.sample(),"host clear observation is not native Stop or clock advancement");
        assertEquals(2,batch.commands().size());assertEquals(1,batch.entries().size());assertEquals(1,batch.clears().size());
        assertEquals(List.of(batch.entries().getFirst(),batch.clears().getFirst()),batch.timeline());assertTrue(batch.windows().isEmpty());
        assertFalse(batch.finalState().clockPresent());assertEquals(1,batch.finalState().generation());
        assertThrows(IllegalArgumentException.class,()->p.activate(a,"10001",1,null),"cleared clock cannot be reactivated");
    }
    @Test void standaloneClearPublishesNowNotAsHistoryInTheNextTick(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",40);p.activate(a,"10001",1,null);
        assertThrows(IllegalStateException.class,()->p.clear(a,0,SourceReactionModelJournal.ClearReason.MC_RESPAWN,ANCHOR));
        p.begin(10,20);p.clear(a,0,SourceReactionModelJournal.ClearReason.MC_RESPAWN,ANCHOR);var batch=p.finish(end(p,null));
        assertEquals(10,batch.gameTick());assertEquals(20,batch.entityTick());assertEquals(0,batch.clears().getFirst().sourceStep());
        assertEquals(1,batch.timeline().size());assertTrue(batch.windows().isEmpty());
        p.begin(11,21);assertNull(p.finish(end(p,null)),"clear must not be deferred/repeated in the next tick");
    }
    @Test void clearBeforeAndAfterModelKeepTheirActualCallbackPositions(){
        for(boolean beforeModel:new boolean[]{true,false}){
            var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",40);var b=clock("hurt_special",40);
            p.activate(a,"10001",1,null);p.begin(1,1);if(!beforeModel)p.append(1,a.advanceModelPhase(),ANCHOR);
            p.clear(a,1,SourceReactionModelJournal.ClearReason.MC_CINEMATIC_REPLACEMENT,ANCHOR);
            p.activateInTick(b,"10001",2,null,"hurt_special",1,ANCHOR);p.append(2,b.advanceModelPhase(),ANCHOR);
            var batch=p.finish(end(p,b));assertEquals(beforeModel?0:1,batch.clears().getFirst().afterWindows());
            var timeline=batch.timeline();assertEquals(batch.clears().getFirst(),timeline.get(beforeModel?0:1));
            assertEquals(batch.entries().getFirst(),timeline.get(beforeModel?1:2));assertEquals(batch.windows().getLast(),timeline.getLast());
        }
    }
    @Test void clearWrongOwnerAndAbortNeverPublishAPartialCommandPrefix(){
        for(boolean abort:new boolean[]{true,false}){
            var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",40);p.begin(1,1);
            p.activateInTick(a,"10001",1,null,"hurt_melee",1,ANCHOR);p.append(2,a.advanceModelPhase(),ANCHOR);
            SourceReactionModelJournal.Batch batch;
            if(abort){p.clear(a,2,SourceReactionModelJournal.ClearReason.MC_RESPAWN,ANCHOR);batch=p.abort(end(p,null));}
            else{p.clear(clock("hurt_melee",40),2,SourceReactionModelJournal.ClearReason.MC_RESPAWN,ANCHOR);batch=p.finish(end(p,a));}
            assertFalse(batch.complete());assertTrue(batch.commands().isEmpty());assertTrue(batch.windows().isEmpty());
        }
    }
    @Test void largestGenuineEntryClearAlternationFitsTheBound(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",40);p.activate(a,"10001",1,null);p.begin(1,1);
        p.clear(a,1,SourceReactionModelJournal.ClearReason.MC_CINEMATIC_REPLACEMENT,ANCHOR);
        for(int step=1;step<=3;step++){
            var b=clock("hurt_melee",40);p.activateInTick(b,"10001",step+1,null,"hurt_melee",step,ANCHOR);
            p.clear(b,step,SourceReactionModelJournal.ClearReason.MC_CINEMATIC_REPLACEMENT,ANCHOR);
        }
        var batch=p.finish(end(p,null));assertTrue(batch.complete());assertEquals(SourceReactionModelJournal.MAX_COMMANDS,batch.commands().size());
        assertEquals(3,batch.entries().size());assertEquals(4,batch.clears().size());assertEquals(4,batch.finalState().generation());
    }
    @Test void clearedClockCannotPublishALaterModelWindow(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",40);p.activate(a,"10001",1,null);p.begin(1,1);
        p.clear(a,1,SourceReactionModelJournal.ClearReason.MC_CINEMATIC_REPLACEMENT,ANCHOR);p.append(2,a.advanceModelPhase(),ANCHOR);
        var batch=p.finish(end(p,null));assertFalse(batch.complete());assertTrue(batch.commands().isEmpty());assertTrue(batch.windows().isEmpty());
    }
    @Test void batchRejectsClearReorderingRepetitionContradictionAndStepZeroMixedWithSourceTick(){
        var actor=UUID.randomUUID();var stream=UUID.randomUUID();var profile=new SourceReactionModelJournal.ProfileId("0209","hurt_melee","0658",40);
        var entry=new SourceReactionModelJournal.EntryIntent(0,1,1,"10001","hurt_melee",profile,1,null,false,ANCHOR);
        var clear=new SourceReactionModelJournal.ClearIntent(0,1,1,"10001",profile,1,null,SourceReactionModelJournal.ClearReason.MC_RESPAWN,ANCHOR);
        var absent=new SourceReactionModelJournal.FinalState(false,1,"10001",null,null,null,1);
        for(var commands:List.of(List.of(clear,entry),List.of(entry,clear,clear),List.of(entry,
                new SourceReactionModelJournal.ClearIntent(0,0,1,"10001",profile,1,null,SourceReactionModelJournal.ClearReason.MC_RESPAWN,ANCHOR))))
            assertThrows(IllegalArgumentException.class,()->new SourceReactionModelJournal.Batch(actor,stream,1,1,1,true,SourceReactionModelJournal.Fault.NONE,List.of(),commands,absent));
        var present=new SourceReactionModelJournal.FinalState(true,1,"10001",profile,clock("hurt_melee",40).sample(),null,11);
        assertThrows(IllegalArgumentException.class,()->new SourceReactionModelJournal.Batch(actor,stream,1,1,1,true,SourceReactionModelJournal.Fault.NONE,List.of(),List.of(entry,clear),present));
    }
    @Test void actualEntriesKeepAWindowBWindowAndFinalOnlyCInOneCallbackOrder(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",40);var b=clock("hurt_special",40);var c=clock("hurt_melee",40);
        p.begin(10,20);p.activateInTick(a,"10001",1,null,"hurt_melee",1,ANCHOR);p.append(2,a.advanceModelPhase(),ANCHOR);
        p.activateInTick(b,"10001",2,null,"hurt_special",2,ANCHOR);p.append(3,b.advanceModelPhase(),ANCHOR);
        p.activateInTick(c,"10001",3,null,"hurt_melee",3,ANCHOR);var batch=p.finish(end(p,c));
        assertEquals(List.of(0,1,2),batch.entries().stream().map(SourceReactionModelJournal.EntryIntent::afterWindows).toList());
        assertEquals(List.of(1,2,3),batch.entries().stream().map(SourceReactionModelJournal.EntryIntent::sourceStep).toList());
        assertEquals(List.of(batch.entries().get(0),batch.windows().get(0),batch.entries().get(1),batch.windows().get(1),batch.entries().get(2)),batch.timeline());
        assertEquals(0,batch.finalState().sample().updates());assertEquals(2,batch.windows().size());
        assertThrows(UnsupportedOperationException.class,()->batch.entries().clear());
    }
    @Test void firstAndOutOfTickBindingsAreNotInventedAsLiveEntryHistory(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",40);
        assertThrows(IllegalStateException.class,()->p.activateInTick(a,"10001",1,null,"hurt_melee",1,ANCHOR));
        p.activate(a,"10001",1,null);p.begin(1,1);p.append(1,a.advanceModelPhase(),ANCHOR);
        assertTrue(p.finish(end(p,a)).entries().isEmpty(),"an extant clock binding is not a live MOVE callback");
    }
    @Test void requestAndResolvedKnockdownFallbackStayDifferentWithoutClaimingRawSuccess(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=new SourceReactionTimeline.Clock(
                new SourceReactionTimeline.Profile("0209","knockdown","0658",40,List.of(),true),true);
        p.begin(1,1);p.activateInTick(a,"10001",1,null,"knockdown_back",3,ANCHOR);var batch=p.finish(end(p,a));
        var e=batch.entries().getFirst();assertEquals("knockdown_back",e.requestedAction());assertEquals("knockdown",e.profile().action());assertTrue(e.knockdown());
        assertEquals(1,batch.timeline().size());assertTrue(batch.windows().isEmpty());
    }
    @Test void invalidEntryOrAbortDropsBothHistoriesWithoutPublishingAPartialPrefix(){
        for(boolean aborted:new boolean[]{true,false}){
            var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",40);p.begin(1,1);
            p.activateInTick(a,"10001",1,null,"hurt_melee",1,ANCHOR);p.append(2,a.advanceModelPhase(),ANCHOR);
            SourceReactionModelJournal.Batch batch;
            if(aborted)batch=p.abort(end(p,a));else{var b=clock("hurt_special",40);p.activateInTick(b,"10001",2,null,"hurt_special",1,ANCHOR);batch=p.finish(end(p,b));}
            assertFalse(batch.complete());assertTrue(batch.windows().isEmpty());assertTrue(batch.entries().isEmpty());
        }
    }
    @Test void entryKindsAndModelBeforeMoveBoundaryAreStrict(){
        var profile=new SourceReactionModelJournal.ProfileId("0209","hurt_melee","0658",40);
        assertThrows(IllegalArgumentException.class,()->new SourceReactionModelJournal.EntryIntent(0,1,1,"10001","knockdown",profile,1,null,false,ANCHOR));
        assertThrows(IllegalArgumentException.class,()->new SourceReactionModelJournal.EntryIntent(0,1,1,"10001","other",profile,1,null,false,ANCHOR));
        assertThrows(IllegalArgumentException.class,()->new SourceReactionModelJournal.EntryIntent(0,1,1,"10001","knockdown_splash",
                new SourceReactionModelJournal.ProfileId("0209","knockdown_splash","0658",40),1,null,true,ANCHOR),
                "an existing animation/profile is not an admitted live MOVE-entry producer");
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",40);p.begin(1,1);
        p.activateInTick(a,"10001",1,null,"hurt_melee",1,ANCHOR);p.append(1,a.advanceModelPhase(),ANCHOR);
        assertThrows(IllegalStateException.class,()->p.finish(end(p,a)),"same-step MODEL cannot follow MOVE entry");
    }
    @Test void realAAndBWindowsRemainDistinctFromFinalOnlyC(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",40);var b=clock("hurt_ranged",40);var c=clock("hurt_special",40);
        p.activate(a,"10001",1,null);p.begin(10,20);p.append(1,a.advanceModelPhase(),ANCHOR);
        p.activate(b,"10001",2,null);p.append(2,b.advanceModelPhase(),ANCHOR);
        p.activate(c,"10001",3,null);var batch=p.finish(end(p,c));
        assertTrue(batch.complete());assertEquals(List.of(1L,2L),batch.windows().stream().map(SourceReactionModelJournal.Window::generation).toList());
        assertEquals(3,batch.finalState().generation());assertEquals("hurt_special",batch.finalState().profile().action());
        assertEquals(0,batch.finalState().sample().updates());assertEquals(0,batch.finalState().sample().frame());
        assertTrue(batch.windows().stream().noneMatch(w->w.generation()==3));
    }
    @Test void repeatedRealZeroFrameUpdatesAreNotCollapsed(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",1);p.activate(a,"10001",1,null);p.begin(0,0);
        p.append(1,a.advanceModelPhase(),ANCHOR);p.append(2,a.advanceModelPhase(),ANCHOR);var batch=p.finish(end(p,a));
        assertEquals(2,batch.windows().size());assertEquals(List.of(1,2),batch.windows().stream().map(SourceReactionModelJournal.Window::modelUpdate).toList());
        for(var w:batch.windows()){assertEquals(0,w.frameBits());assertEquals(0,w.previousFrameBits());assertTrue(w.finished());}
    }
    @Test void firstEntryFinalStateDoesNotInventModelOpportunity(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",30);p.begin(1,1);p.activate(a,"10001",1,null);
        var batch=p.finish(end(p,a));assertTrue(batch.complete());assertTrue(batch.windows().isEmpty());assertEquals(0,batch.finalState().sample().updates());
        p.begin(2,2);assertNull(p.finish(end(p,a)),"identical scalar with no MODEL does not repeat a publication");
    }
    @Test void inactiveEntityCreatesNoEmptyHistory(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());p.begin(0,0);assertNull(p.finish(p.finalState(null,"10001",0,1)));assertNull(p.lastBatch());
    }
    @Test void wrongOwnerInvalidatesWholeBatchNotJustSuffix(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",30);var b=clock("hurt_ranged",30);
        p.activate(a,"10001",1,null);p.begin(1,1);p.append(1,a.advanceModelPhase(),ANCHOR);p.append(2,b.advanceModelPhase(),ANCHOR);
        var batch=p.finish(end(p,a));assertFalse(batch.complete());assertEquals(SourceReactionModelJournal.Fault.OWNER_MISMATCH,batch.fault());assertTrue(batch.windows().isEmpty());
    }
    @Test void duplicateActualReceiptAndReorderedStepFailClosed(){
        for(boolean duplicateReceipt:new boolean[]{true,false}){
            var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",30);p.activate(a,"10001",1,null);p.begin(1,1);
            var receipt=a.advanceModelPhase();p.append(2,receipt,ANCHOR);p.append(duplicateReceipt?3:1,duplicateReceipt?receipt:a.advanceModelPhase(),ANCHOR);
            var batch=p.finish(end(p,a));assertFalse(batch.complete());assertEquals(SourceReactionModelJournal.Fault.OUT_OF_ORDER,batch.fault());assertTrue(batch.windows().isEmpty());
        }
    }
    @Test void receiptHighWaterSurvivesPublicationBoundary(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",30);p.activate(a,"10001",1,null);
        var receipt=a.advanceModelPhase();p.begin(1,1);p.append(1,receipt,ANCHOR);assertTrue(p.finish(end(p,a)).complete());
        p.begin(2,2);p.append(1,receipt,ANCHOR);assertFalse(p.finish(end(p,a)).complete());
    }
    @Test void abortedTickCannotDisappearOrMergeItsPartialEvents(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",30);p.activate(a,"10001",1,null);p.begin(1,1);p.append(1,a.advanceModelPhase(),ANCHOR);var fault=p.abort(end(p,a));
        assertFalse(fault.complete());assertEquals(SourceReactionModelJournal.Fault.INCOMPLETE_TICK,fault.fault());assertTrue(fault.windows().isEmpty());
        assertEquals(1,fault.gameTick());assertEquals(1,fault.entityTick());assertFalse(p.open());
        p.begin(2,2);p.append(1,a.advanceModelPhase(),ANCHOR);var next=p.finish(end(p,a));
        assertTrue(next.complete());assertEquals(2,next.gameTick());assertEquals(2,next.publicationSerial());
        var b=clock("hurt_ranged",30);p.activate(b,"10001",2,null);p.begin(3,3);p.append(1,b.advanceModelPhase(),ANCHOR);
        assertTrue(p.finish(end(p,b)).complete());
    }
    @Test void moreThanThreeStepsNeverReturnsPartialReplay(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",30);p.activate(a,"10001",1,null);p.begin(1,1);
        for(int step=1;step<=4;step++)p.append(step,a.advanceModelPhase(),ANCHOR);
        var batch=p.finish(end(p,a));assertFalse(batch.complete());assertTrue(batch.windows().isEmpty());
    }
    @Test void crossedControlsAreBoundedAndRawSignedZeroIsPreserved(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",30);p.activate(a,"10001",1,null);p.begin(1,1);
        var controls=new ArrayList<SourceActionTiming.Control>();controls.add(new SourceActionTiming.Control(0,0,12,-0f));
        var actual=a.advanceModelPhase();var receipt=new SourceReactionTimeline.ModelReceipt(a,actual.update(),0,.5f,29,1,false,controls);
        var anchor=SourceReactionModelJournal.HostAnchor.of(-0d,2,3,-0f,0,.15f);p.append(1,receipt,anchor);controls.clear();var batch=p.finish(end(p,a));
        assertEquals(Integer.MIN_VALUE,batch.windows().getFirst().crossedControls().getFirst().valueBits());
        assertEquals(Long.MIN_VALUE,batch.windows().getFirst().hostAnchor().xBits());assertEquals(Integer.MIN_VALUE,batch.windows().getFirst().hostAnchor().yawBits());
        assertThrows(UnsupportedOperationException.class,()->batch.windows().clear());
        assertThrows(UnsupportedOperationException.class,()->batch.windows().getFirst().crossedControls().clear());
    }
    @Test void controlOverflowInvalidatesRatherThanTruncates(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",30);p.activate(a,"10001",1,null);p.begin(1,1);
        var controls=new ArrayList<SourceActionTiming.Control>();for(int i=0;i<17;i++)controls.add(new SourceActionTiming.Control(0,i,12,0));
        p.append(1,new SourceReactionTimeline.ModelReceipt(a,1,0,.5f,29,1,false,controls),ANCHOR);
        var batch=p.finish(end(p,a));assertEquals(SourceReactionModelJournal.Fault.INVALID_WINDOW,batch.fault());assertTrue(batch.windows().isEmpty());
    }
    @Test void retiredClockCannotBeRelabelledAsAnotherGeneration(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",30);var b=clock("hurt_ranged",30);
        p.activate(a,"10001",1,null);p.activate(a,"10001",1,null);p.activate(b,"10001",2,null);
        assertThrows(IllegalArgumentException.class,()->p.activate(a,"10001",3,null));
        assertThrows(IllegalArgumentException.class,()->p.activate(b,"10002",2,null));
        assertThrows(IllegalArgumentException.class,()->p.finalState(a,"10001",0,11));
    }
    @Test void hostAnchorDoesNotAllowNonfiniteMadeUpValues(){
        assertThrows(IllegalArgumentException.class,()->SourceReactionModelJournal.HostAnchor.of(Double.NaN,0,0,0,0,1));
        assertThrows(IllegalArgumentException.class,()->SourceReactionModelJournal.HostAnchor.of(0,0,0,Float.POSITIVE_INFINITY,0,1));
    }
    @Test void identifiersUseBoundedValidUtf8NotUtf16CharacterCount(){
        assertThrows(IllegalArgumentException.class,()->new SourceReactionModelJournal.ProfileId("x".repeat(129),"a","b",1));
        assertThrows(IllegalArgumentException.class,()->new SourceReactionModelJournal.ProfileId("高".repeat(43),"a","b",1));
        assertThrows(IllegalArgumentException.class,()->new SourceReactionModelJournal.ProfileId("\uD800","a","b",1));
        assertDoesNotThrow(()->new SourceReactionModelJournal.ProfileId("高".repeat(42),"a","b",1));
    }
    @Test void wrongContactRecipientCannotBecomeReactionIdentity(){
        var actor=UUID.randomUUID();var p=new SourceReactionModelJournal.Producer(actor);var a=clock("hurt_melee",30);
        var shot=new OrdinaryShotKey(UUID.randomUUID(),UUID.randomUUID(),1,41001,-1,OrdinaryShotKey.Origin.MELEE);
        assertThrows(IllegalArgumentException.class,()->p.activate(a,"10001",1,new OrdinaryContactKey(shot,1,UUID.randomUUID())));
        var contact=new OrdinaryContactKey(shot,1,actor);p.activate(a,"10001",1,contact);p.begin(1,1);p.append(1,a.advanceModelPhase(),ANCHOR);
        assertEquals(contact,p.finish(end(p,a)).windows().getFirst().contact());
    }
    @Test void absentFinalClockKeepsRetiredWindowsWithoutInventingNewOne(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",30);p.activate(a,"10001",1,null);p.begin(1,1);p.append(1,a.advanceModelPhase(),ANCHOR);
        var batch=p.finish(p.finalState(null,"10002",0,1));assertEquals(1,batch.windows().size());assertFalse(batch.finalState().clockPresent());assertNull(batch.finalState().profile());
    }
    @Test void missingFirstOrLaterModelHookIsExplicitlyIncomplete(){
        for(boolean first:new boolean[]{true,false}){
            var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",30);p.activate(a,"10001",1,null);p.begin(1,1);
            if(!first)p.append(1,a.advanceModelPhase(),ANCHOR);
            a.advanceModelPhase();p.append(2,a.advanceModelPhase(),ANCHOR);var batch=p.finish(end(p,a));
            assertFalse(batch.complete());assertEquals(SourceReactionModelJournal.Fault.MISSING_MODEL_UPDATE,batch.fault());assertTrue(batch.windows().isEmpty());
        }
    }
    @Test void invalidFinalSnapshotRetainsOriginalFailureAndNeverExposesPartialBatch(){
        var actor=UUID.randomUUID();var p=new SourceReactionModelJournal.Producer(actor);var a=clock("hurt_melee",30);p.activate(a,"10001",1,null);p.begin(7,8);p.append(1,a.advanceModelPhase(),ANCHOR);
        var predates=new SourceReactionModelJournal.FinalState(false,0,"10001",null,null,null,1);
        assertThrows(IllegalStateException.class,()->p.finish(predates));assertNull(p.lastBatch());assertFalse(p.open());
        var failure=p.firstUnpublishableFailure();assertEquals(actor,failure.actorUuid());assertEquals(7,failure.gameTick());assertEquals(8,failure.entityTick());
        assertEquals(SourceReactionModelJournal.Fault.INVALID_FINAL_STATE,failure.fault());
    }
    @Test void hostSnapshotFailureIsRetainedWithoutRelabellingItAsNextTick(){
        var p=new SourceReactionModelJournal.Producer(UUID.randomUUID());var a=clock("hurt_melee",30);p.activate(a,"10001",1,null);p.begin(10,11);p.append(1,a.advanceModelPhase(),ANCHOR);
        p.rejectUnpublishable(new IllegalArgumentException("snapshot owner unavailable"));
        assertFalse(p.open());assertNull(p.lastBatch());assertEquals(10,p.firstUnpublishableFailure().gameTick());assertEquals(11,p.firstUnpublishableFailure().entityTick());
        p.begin(12,13);p.append(1,a.advanceModelPhase(),ANCHOR);p.finish(end(p,a));
        assertEquals(10,p.firstUnpublishableFailure().gameTick(),"host failure record is not silently reset by a later publication");
    }
}
