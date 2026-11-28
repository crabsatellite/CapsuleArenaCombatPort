package dev.capsulearena.battle;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SourceAiMatchSessionTest {
    @Test void raw11NeverFallsBackToNormalFactoryAndRetainsTimeOnlyFullSorties() {
        var owner=UUID.randomUUID();var a=UUID.randomUUID();var b=UUID.randomUUID();
        var unit=new SourceBattleLifeRuntime.UnitCarrier(2,334,3,12000);
        assertThrows(IllegalArgumentException.class,()->new SourceTimeMatchSession(owner,11,10,2));
        var m=new SourceAiMatchSession(owner,100,2);assertEquals(11,m.roomModeRaw());
        assertTrue(m.join(a,1,unit));assertTrue(m.join(b,2,unit));assertTrue(m.start(19));
        for(int seq=1;seq<=12;seq++) {
            assertTrue(m.death(owner,b,seq));assertFalse(m.death(owner,b,seq));
            assertNull(m.admitRespawn(UUID.randomUUID(),b,seq));
            assertEquals(12000,m.admitRespawn(owner,b,seq).hpRaw());
            m.tick(seq*20);assertEquals(SourceBattleSession.Phase.RUNNING,m.phase());
        }
        assertEquals(36,m.teamStars(1));m.tick(m.deadlineTick()+19);assertNull(m.result());
        m.tick(m.deadlineTick()+20);assertEquals(1,m.result().winningTeamRaw());
        assertFalse(m.death(owner,b,13));assertNull(m.admitRespawn(owner,b,12));
    }
    @Test void botAndHumanAreOrdinaryDistinctDeclaredSeatsNotForeignTargets() {
        var m=new SourceAiMatchSession(UUID.randomUUID(),1,2);var a=UUID.randomUUID();var b=UUID.randomUUID();
        var unit=new SourceBattleLifeRuntime.UnitCarrier(1,65535,255,9001);
        assertTrue(m.join(a,1,unit));assertFalse(m.join(a,2,unit));assertFalse(m.join(null,2,unit));
        assertTrue(m.join(b,2,unit));assertTrue(m.start(0));assertTrue(m.enemies(a,b));
        assertFalse(m.enemies(a,UUID.randomUUID()));m.close();assertEquals(0,m.result().winningTeamRaw());
    }
}
