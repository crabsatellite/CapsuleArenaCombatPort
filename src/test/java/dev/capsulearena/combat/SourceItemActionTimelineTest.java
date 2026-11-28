package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;

class SourceItemActionTimelineTest {
    @Test void unit10001NativeRateAndMessageAreElevenFifteenNotFourteenTwenty() {
        var p=SourceItemActionTimeline.profiles().get("10001");
        assertEquals(1,p.initialRate());assertEquals(15,p.durationTicks20());assertEquals(List.of(11),p.releaseTicks20());
        var c=new SourceItemActionTimeline.Cursor(p);
        for(int i=1;i<11;i++)assertTrue(c.advance().isEmpty());
        assertEquals(23,c.advance().getFirst().frame());
        assertTrue(SourceItemActionTimeline.frameAtTicks(p,10)<23);
        assertTrue(SourceItemActionTimeline.frameAtTicks(p,11)>=23);
        assertEquals(p.frames()-1,SourceItemActionTimeline.frameAtTicks(p,15));
    }
    @Test void noMessageBodiesCannotBorrowASoundOrReleaseCandidate() {
        for(var u:List.of("15122","17034","24606","25011")) {
            var p=SourceItemActionTimeline.profiles().get(u);assertTrue(p.releaseTicks20().isEmpty());
            var c=new SourceItemActionTimeline.Cursor(p);
            for(int i=0;i<p.durationTicks20()+3;i++)assertTrue(c.advance().isEmpty());
            assertEquals(0,c.remainingTicks());
        }
    }
    @Test void dualMessageAndCancelledHandleRetainExactPointIdentity() {
        var p=SourceItemActionTimeline.profiles().get("25123");var c=new SourceItemActionTimeline.Cursor(p);
        var points=new ArrayList<SourceActionTiming.Message>();
        for(int i=0;i<p.durationTicks20();i++)points.addAll(c.advance());
        assertEquals(List.of(23,28),points.stream().map(SourceActionTiming.Message::frame).toList());
        var cancelled=new SourceItemActionTimeline.Cursor(p);cancelled.advance();cancelled.cancel();
        assertTrue(cancelled.advance().isEmpty());assertEquals(0,cancelled.remainingTicks());
    }
    @Test void nullHandleIsExplicitCompatibilityNotAStampedAniFrame() {
        var p=SourceItemActionTimeline.profiles().get("10040");assertTrue(p.nullHandle());assertNull(p.plan());
        var c=new SourceItemActionTimeline.Cursor(p);assertEquals(-1,c.advance().getFirst().frame());assertTrue(c.advance().isEmpty());
    }
    @Test void replicatedItemCountsRetainRateAndReleasePoints() throws Exception {
        var p=SourceItemActionTimeline.profiles().get("10001");
        assertTrue(SourceItemActionTimeline.frameAtSourceUpdates(p,30)<23);
        assertTrue(SourceItemActionTimeline.frameAtSourceUpdates(p,33)>=23);
        assertEquals(0,SourceItemActionTimeline.frameAtSourceUpdates(p,0));
        String r=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertFalse(r.contains("entity.level().getGameTime()-entity.getSourceCombatItemActionStartTick()"));
        assertTrue(r.contains("entity.getSourceCombatItemActionUpdates(),partialTick"));
    }
}
