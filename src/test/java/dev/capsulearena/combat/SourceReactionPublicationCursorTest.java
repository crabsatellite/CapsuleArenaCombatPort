package dev.capsulearena.combat;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.capsulearena.combat.SourceReactionModelJournal.*;
import static dev.capsulearena.combat.SourceReactionWireEnvelope.*;
import static dev.capsulearena.combat.SourceReactionPublicationCursor.*;

class SourceReactionPublicationCursorTest {
    private static final UUID ACTOR=UUID.randomUUID(),STREAM=UUID.randomUUID();
    private static final Header HEADER=new Header(1,7,ACTOR,STREAM,1);
    private static final FinalState SCALAR=new FinalState(false,3,"10001",null,null,1,1);
    private static Batch batch(long serial,boolean complete){return new Batch(ACTOR,STREAM,serial,19,20,complete,complete?Fault.NONE:Fault.INCOMPLETE_TICK,List.of(),List.of(),SCALAR);}
    @Test void actualReturnAdvancesWithoutRecipientsAndBaselineHasNoWindows(){
        var c=new SourceReactionPublicationCursor(ACTOR,STREAM);assertEquals(Result.NONE,c.handoff(null,null));assertEquals(0,c.highWater());
        assertEquals(Result.LIVE,c.handoff(batch(1,true),null));assertEquals(1,c.highWater());var b=c.baseline(HEADER,SCALAR);assertEquals(1,b.highWaterSerial());assertEquals(Health.HEALTHY,b.health());assertEquals(SCALAR,b.current());
    }
    @Test void stickyFailureIsInspectedBeforeContiguousSuffixOrBaseline(){
        var c=new SourceReactionPublicationCursor(ACTOR,STREAM);c.handoff(batch(1,true),null);
        var f=new Failure(ACTOR,STREAM,8,9,Fault.INVALID_FINAL_STATE,"local diagnostic, not a wire enum");
        assertEquals(Result.STREAM_FAULT,c.handoff(batch(2,true),f));assertEquals(1,c.highWater());
        assertEquals(StreamFailure.UNPUBLISHABLE_MODEL,c.barrier(HEADER).failure());assertEquals(8,c.barrier(HEADER).failureGameTick());
        assertEquals(Health.STREAM_FAULTED,c.baseline(HEADER,SCALAR).health());assertEquals(Result.STREAM_FAULT,c.handoff(batch(2,true),null));
    }
    @Test void duplicateMissingOrForeignHandoffQuarantinesStream(){
        for(int mode=0;mode<3;mode++){
            var c=new SourceReactionPublicationCursor(ACTOR,STREAM);c.handoff(batch(1,true),null);
            var next=mode==0?batch(1,true):mode==1?batch(3,true):new Batch(UUID.randomUUID(),STREAM,2,10,11,true,Fault.NONE,List.of(),List.of(),SCALAR);
            assertEquals(Result.STREAM_FAULT,c.handoff(next,null));assertEquals(StreamFailure.HANDOFF_DISCONTIGUOUS,c.barrier(HEADER).failure());assertEquals(1,c.highWater());
        }
    }
    @Test void serialledFaultSuppressesGenerationWithoutQuarantiningStream(){
        var c=new SourceReactionPublicationCursor(ACTOR,STREAM);assertEquals(Result.LIVE,c.handoff(batch(1,false),null));assertFalse(c.faulted());
        var b=c.baseline(HEADER,SCALAR);assertEquals(Health.GENERATION_SUPPRESSED,b.health());assertEquals(3,b.suppressedThroughGeneration());
        var next=new FinalState(false,4,"10002",null,null,1,1);assertEquals(3,c.baseline(HEADER,next).suppressedThroughGeneration());
    }
    @Test void realProducerUnpublishableFailureCannotDisappearBehindLaterSuccessfulReturn(){
        var p=new Producer(ACTOR,STREAM);var c=new SourceReactionPublicationCursor(ACTOR,STREAM);
        p.begin(1,2);p.rejectUnpublishable(new IllegalArgumentException("fixture missing scalar"));
        var clock=new SourceReactionTimeline.Clock(new SourceReactionTimeline.Profile("0209","hurt_melee","0658",40,List.of(),true),false);p.activate(clock,"10001",1,null);
        p.begin(3,4);p.append(1,clock.advanceModelPhase(),HostAnchor.of(0,0,0,0,0,1));var returned=p.finish(p.finalState(clock,"10001",1,11));
        assertEquals(1,returned.publicationSerial());assertEquals(Result.STREAM_FAULT,c.handoff(returned,p.firstUnpublishableFailure()));assertEquals(0,c.highWater());assertEquals(1,c.barrier(HEADER).failureGameTick());
    }
}
