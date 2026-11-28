package dev.capsulearena.battle;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SourceTimeMatchSessionTest {
    private final UUID authority = UUID.randomUUID(), one = UUID.randomUUID(), two = UUID.randomUUID();
    private final SourceBattleLifeRuntime.UnitCarrier unit = new SourceBattleLifeRuntime.UnitCarrier(2, 65535, 3, 1001);
    private SourceTimeMatchSession match(int mode, int duration) {
        var m = new SourceTimeMatchSession(authority, mode, duration, 2);
        assertFalse(m.start(0)); assertTrue(m.join(one, 1, unit)); assertTrue(m.join(two, 2, unit));
        assertTrue(m.start(19)); return m;
    }
    @Test void unlimitedFullHpSortiesCreditRawStarsNotCostOrReserve() {
        var m = match(1, 100);
        for (int sequence = 1; sequence <= 10; sequence++) {
            assertTrue(m.death(authority, two, sequence));
            assertFalse(m.death(authority, two, sequence));
            assertNull(m.admitRespawn(UUID.randomUUID(), two, sequence));
            var life = m.admitRespawn(authority, two, sequence);
            assertEquals(new SourceBattleLifeRuntime.Allocation(0, 0, 1001), life);
            assertNull(m.admitRespawn(authority, two, sequence));
            m.tick(sequence * 20L);
            assertEquals(SourceBattleSession.Phase.RUNNING, m.phase());
        }
        assertEquals(30, m.teamStars(1)); assertEquals(0, m.teamStars(2));
        assertEquals(SourceBattleSession.Phase.RUNNING, m.phase());
    }
    @Test void wholeSecondDeadlineDrawWinnerAndCancelledAreDistinct() {
        var m = match(13, 2); assertEquals(40, m.deadlineTick());
        m.tick(59); assertNull(m.result()); m.tick(60);
        assertEquals(0, m.result().winningTeamRaw());
        assertEquals(SourceTimeMatchSession.EndReason.TIME_EXPIRED, m.result().reason());
        assertFalse(m.death(authority, one, 1)); assertNull(m.admitRespawn(authority, two, 1));
        var won = match(1, 2); assertTrue(won.death(authority, two, 1)); won.tick(60);
        assertEquals(1, won.result().winningTeamRaw());
        var cancelled = match(1, 2); assertTrue(cancelled.death(authority, two, 1)); cancelled.close();
        assertEquals(0, cancelled.result().winningTeamRaw());
        assertEquals(SourceTimeMatchSession.EndReason.CANCELLED, cancelled.result().reason());
    }
    @Test void formChangesUpdateNextDeathStarAndFullHpButNotAlreadyScoredDeaths() {
        var m = match(1, 100);
        var form = new SourceBattleLifeRuntime.UnitCarrier(1, 1500, 255, 9001);
        assertFalse(m.updateActiveUnit(UUID.randomUUID(), two, form));
        assertTrue(m.updateActiveUnit(authority, two, form)); assertTrue(m.death(authority, two, 1));
        assertEquals(255, m.teamStars(1)); assertFalse(m.updateActiveUnit(authority, two, unit));
        assertEquals(9001, m.admitRespawn(authority, two, 1).hpRaw());
        assertTrue(m.updateActiveUnit(authority, two, unit)); assertTrue(m.death(authority, two, 2));
        assertEquals(258, m.teamStars(1));
        assertEquals(1001, m.admitRespawn(authority, two, 2).hpRaw());
    }
    @Test void unsupportedModesAndRosterOrOldRoundCannotBorrowNormalRules() {
        for (int mode : new int[]{0,2,3,5,6,7,8,9,10,11,12,14,101})
            assertThrows(IllegalArgumentException.class, () -> new SourceTimeMatchSession(authority, mode, 10, 2));
        var m = new SourceTimeMatchSession(authority, 1, 1, 2);
        assertFalse(m.join(null,1,unit)); assertFalse(m.join(one,0,unit)); assertTrue(m.join(one,1,unit));
        assertTrue(m.join(two,1,unit)); assertFalse(m.start(0)); assertFalse(m.join(UUID.randomUUID(),2,unit));
        var next = new SourceTimeMatchSession(UUID.randomUUID(),1,10,2);
        assertTrue(next.join(one,1,unit)); assertTrue(next.join(two,2,unit)); assertTrue(next.start(0));
        assertFalse(next.death(authority,two,1)); assertFalse(next.enemies(one,UUID.randomUUID()));
        next.tick(1); assertThrows(IllegalArgumentException.class, () -> next.tick(0));
    }
}
