package dev.capsulearena.battle;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourcePersonalMatchSessionTest {
    private final UUID authority=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID();
    private final SourceBattleLifeRuntime.UnitCarrier unit=new SourceBattleLifeRuntime.UnitCarrier(2,334,3,12000);
    private SourcePersonalMatchSession match() {
        var m=new SourcePersonalMatchSession(authority,10,3);
        assertTrue(m.join(a,0,unit));assertTrue(m.join(b,0,unit));assertTrue(m.join(c,0,unit));assertTrue(m.start(7));return m;
    }
    @Test void personalHasIndependentEnemiesAndCreatorCreditNotTeamScore() {
        var m=match();assertEquals(1,m.roomModeRaw());assertEquals(1,m.roomTypeRaw());
        assertTrue(m.enemies(a,b));assertTrue(m.enemies(a,c));assertFalse(m.enemies(a,a));assertFalse(m.enemies(a,UUID.randomUUID()));
        assertTrue(m.death(authority,b,1,a));assertEquals(new SourcePersonalRankRuntime.Score(3,1,0),m.score(a));
        assertEquals(new SourcePersonalRankRuntime.Score(0,0,1),m.score(b));assertEquals(new SourcePersonalRankRuntime.Score(0,0,0),m.score(c));
        assertFalse(m.death(authority,b,1,c));assertFalse(m.death(UUID.randomUUID(),c,1,a));
        assertFalse(m.death(authority,c,1,UUID.randomUUID()));assertFalse(m.death(authority,c,1,c));
    }
    @Test void unlimitedFullSortiesAndEnvironmentNeverReusePreviousCreator() {
        var m=match();assertTrue(m.death(authority,b,1,a));
        assertNull(m.admitRespawn(authority,b,0));assertEquals(12000,m.admitRespawn(authority,b,1).hpRaw());
        assertTrue(m.death(authority,b,2));assertEquals(3,m.score(a).starsRaw());assertEquals(2,m.score(b).deathsRaw());
        assertEquals(12000,m.admitRespawn(authority,b,2).hpRaw());
        var form=new SourceBattleLifeRuntime.UnitCarrier(1,900,7,24000);
        assertTrue(m.updateActiveUnit(authority,b,form));assertTrue(m.death(authority,b,3,c));
        assertEquals(7,m.score(c).starsRaw());assertEquals(24000,m.admitRespawn(authority,b,3).hpRaw());
        assertEquals(SourceBattleSession.Phase.RUNNING,m.phase());
    }
    @Test void strictTimeDeadlineRankAndCancelledRoundHaveDifferentOutcomes() {
        var m=match();m.death(authority,b,1,a);m.tick(219);assertNull(m.result());m.tick(220);
        assertEquals(SourcePersonalMatchSession.EndReason.TIME_EXPIRED,m.result().reason());
        assertEquals(List.of(a,c,b),m.result().placements().stream().map(SourcePersonalRankRuntime.Placement::pilot).toList());
        assertEquals(List.of(1,2,3),m.result().placements().stream().map(SourcePersonalRankRuntime.Placement::rank).toList());
        assertFalse(m.death(authority,c,1,a));assertNull(m.admitRespawn(authority,b,1));
        var cancelled=match();cancelled.close();assertEquals(SourcePersonalMatchSession.EndReason.CANCELLED,cancelled.result().reason());
        assertTrue(cancelled.result().placements().isEmpty());assertEquals(SourceBattleSession.Phase.CLOSED,cancelled.phase());
    }
    @Test void admissionAndClockFailClosedWithoutTeamRequirements() {
        var m=new SourcePersonalMatchSession(authority,10,2);assertFalse(m.join(a,1,unit));assertFalse(m.start(0));
        assertTrue(m.join(a,0,unit));assertFalse(m.join(a,0,unit));assertTrue(m.join(b,0,unit));assertFalse(m.join(c,0,unit));
        assertTrue(m.start(0));m.tick(2);assertThrows(IllegalArgumentException.class,()->m.tick(1));
        assertThrows(IllegalArgumentException.class,()->new SourcePersonalMatchSession(authority,0,2));
        assertThrows(IllegalArgumentException.class,()->new SourcePersonalMatchSession(authority,1,13));
    }
    @Test void literalRankKeepsStableExactTiesUnsignedSortAndSignedRankConsumer() {
        var zero=new SourcePersonalRankRuntime.Score(0,0,0);
        var tied=SourcePersonalRankRuntime.rank(List.of(new SourcePersonalRankRuntime.Entry(a,zero),new SourcePersonalRankRuntime.Entry(b,zero),new SourcePersonalRankRuntime.Entry(c,new SourcePersonalRankRuntime.Score(0,0,1))));
        assertEquals(List.of(a,b,c),tied.stream().map(SourcePersonalRankRuntime.Placement::pilot).toList());
        assertEquals(List.of(1,1,2),tied.stream().map(SourcePersonalRankRuntime.Placement::rank).toList());
        var wrapped=SourcePersonalRankRuntime.rank(List.of(new SourcePersonalRankRuntime.Entry(a,new SourcePersonalRankRuntime.Score(1,0,0)),new SourcePersonalRankRuntime.Entry(b,new SourcePersonalRankRuntime.Score(-1,0,0))));
        assertEquals(b,wrapped.getFirst().pilot());assertEquals(1,wrapped.getLast().rank()); // signed-compare quirk is literal
        assertEquals(new SourcePersonalRankRuntime.Score(Integer.MIN_VALUE,0,0),new SourcePersonalRankRuntime.Score(Integer.MAX_VALUE,-1,0).credited(1));
        assertThrows(IllegalArgumentException.class,()->SourcePersonalRankRuntime.rank(List.of(new SourcePersonalRankRuntime.Entry(a,zero),new SourcePersonalRankRuntime.Entry(a,zero))));
    }
}
