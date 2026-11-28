package dev.capsulearena.battle;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SourceDeathMatchSessionTest {
    private final UUID round = UUID.randomUUID(), one = UUID.randomUUID(), two = UUID.randomUUID();
    private final SourceBattleLifeRuntime.UnitCarrier unit = new SourceBattleLifeRuntime.UnitCarrier(2, 334, 3, 1001);

    @Test void fullFinalAndPartialLivesPreserveIntegerHpStarsAndNativeUnderflow() {
        var first = SourceBattleLifeRuntime.initial(unit);
        assertEquals(new SourceBattleLifeRuntime.Allocation(666, 334, 1001), first);
        var second = SourceBattleLifeRuntime.respawn(unit, 666);
        assertEquals(new SourceBattleLifeRuntime.Allocation(332, 334, 1001), second);
        var last = SourceBattleLifeRuntime.respawn(unit, 332);
        assertEquals(new SourceBattleLifeRuntime.Allocation(0, 332, 995), last);
        assertEquals(2, SourceBattleLifeRuntime.deathStars(unit, 332));
        assertEquals(new SourceBattleLifeRuntime.Allocation(0, 334, 1001),
                SourceBattleLifeRuntime.respawn(unit, 334));
        assertThrows(IllegalStateException.class, () -> SourceBattleLifeRuntime.respawn(unit, 0));
        assertEquals(64535, SourceBattleLifeRuntime.initial(
                new SourceBattleLifeRuntime.UnitCarrier(2, 2001, 3, 1001)).remainingBudgetWordRaw());
        var overflowing = new SourceBattleLifeRuntime.UnitCarrier(2, 334, 3, 0xffff_ffffL);
        assertEquals(((332L * 0xffff_ffffL) & 0xffff_ffffL) / 334,
                SourceBattleLifeRuntime.respawn(overflowing, 332).hpRaw());
        var room = unit.respawnRoom(round, 12);
        assertEquals(9, SourceBattleRespawnRuntime.baseSeconds(room));
        assertEquals(8, SourceBattleRespawnRuntime.baseSeconds(unit.respawnRoom(round, 1)));
    }

    @Test void realBudgetLoopRejectsDuplicateForeignOldAndPostResultEvents() {
        var match = match(3, 100);
        assertTrue(match.start(19));
        for (int death = 1; death <= 3; death++) {
            assertFalse(match.death(UUID.randomUUID(), two, death));
            assertTrue(match.death(round, two, death));
            assertFalse(match.death(round, two, death));
            match.tick(20 + death);
            if (death < 3) {
                assertNull(match.admitRespawn(round, two, death - 1));
                assertNotNull(match.admitRespawn(round, two, death));
                assertNull(match.admitRespawn(round, two, death));
            }
        }
        assertEquals(SourceDeathMatchSession.Phase.RESULTS, match.phase());
        assertEquals(1, match.result().winningTeamRaw());
        assertEquals(8, match.result().team1Stars());
        assertEquals(0, match.result().team2BudgetRaw());
        assertNull(match.admitRespawn(round, two, 3));
        assertFalse(match.death(round, one, 1));
        assertEquals(1000, match.teamBudget(1));
        match.close();
        assertEquals(SourceDeathMatchSession.Phase.CLOSED, match.phase());
    }

    @Test void modeAndClockBoundariesAreExplicitAndSimultaneousDeathsDraw() {
        assertThrows(IllegalArgumentException.class, () -> new SourceDeathMatchSession(round, 6, 3, 2));
        var timed = match(14, 1);
        assertTrue(timed.start(19));
        assertEquals(20, timed.deadlineTick());
        timed.tick(39);
        assertEquals(SourceDeathMatchSession.Phase.RUNNING, timed.phase());
        timed.tick(40);
        assertEquals(SourceDeathMatchSession.EndReason.TIME_EXPIRED, timed.result().reason());
        assertEquals(0, timed.result().winningTeamRaw());
        var simultaneous = new SourceDeathMatchSession(round, 3, 100, 2);
        var single = new SourceBattleLifeRuntime.UnitCarrier(1, 1000, 2, 1001);
        assertTrue(simultaneous.join(one, 1, single));
        assertFalse(simultaneous.join(one, 2, single));
        assertTrue(simultaneous.join(two, 2, single));
        assertTrue(simultaneous.start(0));
        assertTrue(simultaneous.death(round, one, 1));
        assertTrue(simultaneous.death(round, two, 1));
        simultaneous.tick(1);
        assertEquals(0, simultaneous.result().winningTeamRaw());
        assertEquals(SourceDeathMatchSession.EndReason.BUDGET_EXHAUSTED, simultaneous.result().reason());
        assertFalse(simultaneous.join(UUID.randomUUID(), 1, single));
    }

    private SourceDeathMatchSession match(int raw, int duration) {
        var match = new SourceDeathMatchSession(round, raw, duration, 2);
        assertFalse(match.start(0));
        assertTrue(match.join(one, 1, unit));
        assertTrue(match.join(two, 2, unit));
        assertTrue(match.enemies(one, two));
        assertFalse(match.enemies(one, one));
        return match;
    }
}
