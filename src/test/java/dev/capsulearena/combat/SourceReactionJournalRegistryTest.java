package dev.capsulearena.combat;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.capsulearena.combat.SourceReactionModelJournal.*;
import static dev.capsulearena.combat.SourceReactionWireEnvelope.*;
import static dev.capsulearena.combat.SourceReactionJournalRegistry.*;

class SourceReactionJournalRegistryTest {
    private static final UUID ACTOR=UUID.randomUUID(),STREAM=UUID.randomUUID();
    private static Baseline baseline(int id,UUID actor,UUID stream,long epoch){return new Baseline(new Header(1,id,actor,stream,epoch),0,Health.HEALTHY,0,new FinalState(false,0,"10001",null,null,1,1));}
    private static Live live(Baseline b,long serial){return new Live(b.header(),new Batch(b.header().actorUuid(),b.header().streamId(),serial,1,1,true,Fault.NONE,List.of(),List.of(),b.current()));}
    @Test void liveNeverCreatesBaselineAndPendingDoesNotDispatch(){
        var r=new SourceReactionJournalRegistry();var b=baseline(7,ACTOR,STREAM,1);
        assertEquals(Admission.MISSING_BASELINE,r.accept(live(b,1),Presence.ABSENT));assertEquals(0,r.size());
        assertEquals(Admission.BASELINE,r.accept(b,Presence.ABSENT));assertEquals(1,r.pendingBaselines());
        assertEquals(Admission.LIVE,r.accept(live(b,1),Presence.ABSENT));assertNotNull(r.cursor(ACTOR));r.entityJoined(7,ACTOR);assertEquals(0,r.pendingBaselines());
    }
    @Test void stopRetrackDoesNotLetOldBaselineReestablishRemovedEpoch(){
        var r=new SourceReactionJournalRegistry();var old=baseline(7,ACTOR,STREAM,1);r.accept(old,Presence.MATCH);r.entityLeft(7,ACTOR);
        assertNull(r.cursor(ACTOR));assertEquals(1,r.baselineEpochFloor());assertEquals(Admission.STALE_BASELINE,r.accept(old,Presence.MATCH));
        var current=baseline(7,ACTOR,STREAM,2);assertEquals(Admission.BASELINE,r.accept(current,Presence.MATCH));
        assertEquals(Admission.FOREIGN,r.accept(live(old,1),Presence.MATCH));assertEquals(Admission.STALE_BASELINE,r.accept(old,Presence.MATCH));assertEquals(current,r.cursor(ACTOR).baseline());
    }
    @Test void streamReplacementRequiresFreshSendEpochAndDoesNotSwitchBack(){
        var r=new SourceReactionJournalRegistry();var old=baseline(7,ACTOR,STREAM,1);r.accept(old,Presence.MATCH);
        var next=baseline(7,ACTOR,UUID.randomUUID(),2);r.accept(next,Presence.MATCH);assertEquals(Admission.STALE_BASELINE,r.accept(old,Presence.MATCH));
        assertEquals(Admission.CONFLICT,r.accept(baseline(7,ACTOR,STREAM,2),Presence.MATCH));assertEquals(next,r.cursor(ACTOR).baseline());
    }
    @Test void duplicateBaselineNeverResetsLiveSerialOrQueuedState(){
        var r=new SourceReactionJournalRegistry();var b=baseline(7,ACTOR,STREAM,1);r.accept(b,Presence.MATCH);r.accept(live(b,1),Presence.MATCH);
        assertEquals(Admission.DUPLICATE_BASELINE,r.accept(b,Presence.MATCH));assertEquals(1,r.cursor(ACTOR).snapshot().lastSerial());
    }
    @Test void globalEpochFloorRejectsDelayedOtherActorWithoutTombstones(){
        var r=new SourceReactionJournalRegistry();var old=baseline(7,ACTOR,STREAM,1);var other=baseline(8,UUID.randomUUID(),UUID.randomUUID(),2);
        r.accept(old,Presence.MATCH);r.accept(other,Presence.MATCH);r.entityLeft(7,ACTOR);r.entityLeft(8,other.header().actorUuid());
        assertEquals(0,r.size());assertEquals(2,r.baselineEpochFloor());assertEquals(Admission.STALE_BASELINE,r.accept(old,Presence.MATCH));
        assertEquals(Admission.BASELINE,r.accept(baseline(9,UUID.randomUUID(),UUID.randomUUID(),3),Presence.ABSENT));
    }
    @Test void reusedEntityIdCannotAttachPendingActorAndWrongLeaveCannotRemoveNewOwner(){
        var r=new SourceReactionJournalRegistry();var old=baseline(7,ACTOR,STREAM,1);r.accept(old,Presence.ABSENT);
        var next=UUID.randomUUID();r.entityJoined(7,next);assertNull(r.cursor(ACTOR));
        var current=baseline(7,next,UUID.randomUUID(),2);r.accept(current,Presence.MATCH);r.entityLeft(7,ACTOR);assertNotNull(r.cursor(next));
        assertEquals(Admission.FOREIGN,r.accept(baseline(7,ACTOR,STREAM,3),Presence.ID_REUSED));assertNull(r.cursor(ACTOR));
    }
    @Test void pendingCapacityIsBoundedAndRejectedEpochStillCannotReturn(){
        var r=new SourceReactionJournalRegistry();for(int i=1;i<=MAX_PENDING_BASELINES;i++)r.accept(baseline(i,UUID.randomUUID(),UUID.randomUUID(),i),Presence.ABSENT);
        var overflow=baseline(999,ACTOR,STREAM,257);assertEquals(Admission.CAPACITY,r.accept(overflow,Presence.ABSENT));assertEquals(256,r.size());assertEquals(257,r.baselineEpochFloor());
        assertEquals(Admission.STALE_BASELINE,r.accept(overflow,Presence.ABSENT));r.close();assertEquals(0,r.size());assertEquals(0,r.baselineEpochFloor());
    }
}
