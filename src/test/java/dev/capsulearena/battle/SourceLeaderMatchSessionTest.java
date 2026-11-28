package dev.capsulearena.battle;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceLeaderMatchSessionTest {
    private final UUID owner = UUID.randomUUID(), a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID(), d = UUID.randomUUID();
    private final SourceBattleLifeRuntime.UnitCarrier unit = new SourceBattleLifeRuntime.UnitCarrier(3, 65535, 3, 1001);
    private SourceLeaderMatchSession match(int duration) {
        var m = new SourceLeaderMatchSession(owner, duration, 4, () -> 0);
        assertTrue(m.join(a, 1, unit)); assertTrue(m.join(b, 1, unit));
        assertTrue(m.join(c, 2, unit)); assertTrue(m.join(d, 2, unit)); assertTrue(m.start(19)); return m;
    }
    @Test void naturalThreeSecondOpeningAndOneSecondSuccessorHealTruncateAndDoNotResurrect() {
        var m = match(100); m.observeHp(owner, a, 100); m.observeHp(owner, c, 200);
        m.tick(59); assertNull(m.leader(1)); m.tick(60);
        assertEquals(a, m.leader(1)); assertEquals(c, m.leader(2));
        var changes = m.drainMarkChanges(); assertEquals(List.of(2,1), changes.stream().map(SourceLeaderMatchSession.MarkChange::team).toList());
        assertEquals(700, changes.getFirst().choice().hp()); assertEquals(600, changes.getLast().choice().hp());
        assertTrue(m.death(owner, c, 1, b, 61)); assertFalse(m.death(owner, c, 1, b, 61));
        assertEquals(15, m.teamStars(1)); m.tick(79); assertEquals(c, m.leader(2));
        m.tick(80); assertEquals(d, m.leader(2)); assertTrue(m.participant(c).destroyed());
        assertEquals(1001, m.admitRespawn(owner,c,1).hpRaw()); assertNull(m.admitRespawn(owner,c,1));
    }
    @Test void bothMarksAreFiveNotTwentyFiveAndEnvironmentUsesVictimMark() {
        var m = match(100); m.tick(60); m.drainMarkChanges();
        assertTrue(m.death(owner,c,1,a,61)); assertEquals(15,m.teamStars(1));
        assertTrue(m.death(owner,d,1,b,61)); assertEquals(18,m.teamStars(1));
        assertFalse(m.death(owner,b,1,a,61)); // allied creator cannot author a kill
        assertTrue(m.death(owner,a,1,null,61)); assertEquals(15,m.teamStars(2));
        assertNull(m.admitRespawn(UUID.randomUUID(),c,1)); assertFalse(m.death(UUID.randomUUID(),b,1,null,61));
    }
    @Test void timeOnlyFullSortiesNoEarlyBudgetExitAndOldRoundCancelled() {
        var m = match(10); m.tick(60); m.drainMarkChanges();
        for(int seq=1;seq<=4;seq++){assertTrue(m.death(owner,d,seq,b,60));assertEquals(1001,m.admitRespawn(owner,d,seq).hpRaw());}
        m.tick(219); assertNull(m.result()); m.tick(220); assertEquals(1,m.result().winningTeamRaw());
        assertEquals(SourceLeaderMatchSession.EndReason.TIME_EXPIRED,m.result().reason()); assertFalse(m.death(owner,c,1));
        var cancelled=match(1);cancelled.close();assertEquals(0,cancelled.result().winningTeamRaw());
        assertEquals(SourceLeaderMatchSession.EndReason.CANCELLED,cancelled.result().reason());
    }
    @Test void twoPilotsPreserveWholeProcedureEarlyReturnWithoutInventedSecondDraw() {
        var m=new SourceLeaderMatchSession(owner,100,2,()->{throw new AssertionError("single-member branch must not consume rand");});
        assertTrue(m.join(a,1,unit));assertTrue(m.join(c,2,unit));assertTrue(m.start(0));
        m.tick(60);assertEquals(c,m.leader(2));assertNull(m.leader(1));m.tick(61);assertEquals(a,m.leader(1));
    }
    @Test void itemTransferBelongsToRoundAndNeverBorrowsSandboxOrDeadMark() {
        var m=match(100);assertFalse(m.takeMark(owner,b));m.tick(60);m.drainMarkChanges();
        assertFalse(m.takeMark(UUID.randomUUID(),b));assertFalse(m.takeMark(owner,a));
        m.observeHp(owner,b,100);assertTrue(m.takeMark(owner,b));assertEquals(b,m.leader(1));
        assertEquals(600,m.drainMarkChanges().getFirst().choice().hp());m.tick(61);assertEquals(b,m.leader(1));
        assertTrue(m.death(owner,b,1,c,61));assertFalse(m.takeMark(owner,a));
    }
}
