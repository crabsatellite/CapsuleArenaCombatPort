package dev.capsulearena.combat;

import dev.capsulearena.data.SourceSwordLightProfile;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic constructor primitives; packaged attachment is tested separately. */
class SourceSwordLightSlotsTest {
    private static final String HASH = "a".repeat(64);
    private static final SourceSwordLightProfile PROFILE = new SourceSwordLightProfile(45,10,-1,-1,"",.85f,0);
    private static void construct(SourceSwordLightSlots bank, String form, List<String> nodes, boolean full) {
        bank.reconstruct(form, "model-"+form, HASH, PROFILE, nodes, n -> !n.equals("missing"), full);
    }
    @Test void freshObjectsAreStoppedAndLiteralOccurrencesAreNotDeduplicated() {
        var bank = new SourceSwordLightSlots();
        assertEquals(SourceSwordLightSlots.EMPTY, bank.snapshot());
        construct(bank,"A",List.of("saber","saber"),true);
        assertEquals(2,bank.snapshot().slots().size());
        assertFalse(bank.snapshot().anyPlaying());
        assertNotEquals(bank.snapshot().slots().get(0).generation(),bank.snapshot().slots().get(1).generation());
        bank.control(true,2);assertEquals(0,bank.snapshot().slots().get(0).controls().commandSerial());
        bank.control(true,3);bank.control(true,3);bank.control(false,0);
        for(var slot:bank.snapshot().slots())assertEquals(new SourceSwordLightPlayback.Snapshot(3,2,false),slot.controls());
    }
    @Test void shorterTransformReconstructsOnlyVisitedPrefixAndKeepsOldModelParents() {
        var bank=new SourceSwordLightSlots();construct(bank,"A",List.of("a","b","c"),true);bank.control(true,3);
        var old=bank.snapshot();construct(bank,"B",List.of("b"),false);
        var slots=bank.snapshot().slots();assertEquals(3,slots.size());
        assertEquals("B",slots.get(0).form());assertFalse(slots.get(0).controls().playing());
        assertTrue(slots.get(0).generation()>old.slots().get(2).generation());
        assertEquals(old.slots().get(1),slots.get(1));assertEquals(old.slots().get(2),slots.get(2));
        bank.control(false,0);assertFalse(bank.snapshot().anyPlaying());
        assertEquals(2,bank.snapshot().slots().get(1).controls().commandSerial(),"controls visit inactive-parent survivors too");
    }
    @Test void disabledWidthAndEmptyListsLeaveAllObjectGenerationsUntouched() {
        var bank=new SourceSwordLightSlots();construct(bank,"A",List.of("a","b"),true);bank.control(true,3);
        var old=bank.snapshot().slots();
        bank.reconstruct("B","B",HASH,SourceSwordLightProfile.NONE,List.of("a"),n->true,false);
        assertEquals(old,bank.snapshot().slots());construct(bank,"C",List.of(),false);
        assertEquals(old,bank.snapshot().slots());assertEquals("C",bank.snapshot().activeForm());
    }
    @Test void attachFailureDeletesOldVisitedObjectButNotUnvisitedHigherSlots() {
        var bank=new SourceSwordLightSlots();construct(bank,"A",List.of("a","b"),true);
        var higher=bank.snapshot().slots().get(1);construct(bank,"B",List.of("missing"),false);
        assertEquals(List.of(higher),bank.snapshot().slots());
    }
    @Test void fullDeckReplacementEvenSameFormDestroysAllTen() {
        var bank=new SourceSwordLightSlots();construct(bank,"A",List.of("a","b"),true);bank.control(true,3);
        long old=bank.snapshot().slots().get(1).generation();construct(bank,"A",List.of("a"),true);
        assertEquals(1,bank.snapshot().slots().size());assertTrue(bank.snapshot().slots().get(0).generation()>old);
        assertFalse(bank.snapshot().anyPlaying());
        bank.reconstruct("C","C",HASH,SourceSwordLightProfile.NONE,List.of(),n->true,true);
        assertTrue(bank.snapshot().slots().isEmpty());
    }
    @Test void atomicWireRoundTripPreservesInactiveSlotsAndControlOccurrences() {
        var bank=new SourceSwordLightSlots();construct(bank,"A",List.of("node with space","b"),true);
        bank.control(true,3);bank.control(false,0);construct(bank,"B",List.of("b"),false);
        assertEquals(bank.snapshot(),SourceSwordLightSlots.View.decode(bank.encoded()));
        assertEquals(SourceSwordLightSlots.EMPTY,SourceSwordLightSlots.View.decode(""));
        assertSame(bank.encoded(),bank.encoded(),"unchanged banks reuse the encoded snapshot");
        assertThrows(RuntimeException.class,()->SourceSwordLightSlots.View.decode("{\"revision\":-1,\"activeForm\":\"A\",\"slots\":[]}"));
        assertThrows(IllegalArgumentException.class,()->new SourceSwordLightSlots.View(1,"A",List.of(
                bank.snapshot().slots().get(1),bank.snapshot().slots().get(0))));
    }
    @Test void timelineCursorForwardsEveryControlToPersistentOwnerWithoutTakingItsLifetime() {
        var bank=new SourceSwordLightSlots();construct(bank,"A",List.of("a"),true);
        var timeline=new SourceSwordLightTimeline(List.of(
                new SourceSwordLightTimeline.Event(true,SourceSwordLightTimeline.Timing.ACTION_ENTRY,1,0,0,1,2,"atk")),0,0,"fixture");
        var cursor=new SourceSwordLightPlayback();cursor.start(timeline);
        cursor.enterAction(0,p->bank.control(p,3));assertFalse(bank.snapshot().anyPlaying());
        cursor.enterAction(1,p->bank.control(p,3));assertTrue(bank.snapshot().anyPlaying());
        cursor.start(SourceSwordLightTimeline.NONE);assertTrue(bank.snapshot().anyPlaying());
        var replacement=new SourceSwordLightPlayback();replacement.start(timeline);
        replacement.enterAction(0,p->bank.control(p,3));assertEquals(1,bank.snapshot().slots().get(0).controls().commandSerial());
        replacement.enterAction(1,p->bank.control(p,3));assertEquals(2,bank.snapshot().slots().get(0).controls().lastPlaySerial());
    }
}
