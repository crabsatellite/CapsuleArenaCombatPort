package dev.capsulearena.battle;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceTagMatchSessionTest {
    private final UUID authority = UUID.randomUUID(), one = UUID.randomUUID(), two = UUID.randomUUID();
    private SourceBattleLifeRuntime.UnitCarrier bank(int star, long hp) { return new SourceBattleLifeRuntime.UnitCarrier(2,65535,star,hp); }
    private SourceTagMatchSession match(List<SourceBattleLifeRuntime.UnitCarrier> banks, int active, int preferred, int duration) {
        var m = new SourceTagMatchSession(authority,duration,2);
        assertTrue(m.prepareBanks(one,List.of(bank(90,1001)),0,0)); assertTrue(m.join(one,1,bank(90,1001)));
        assertTrue(m.prepareBanks(two,banks,active,preferred)); assertTrue(m.join(two,2,banks.get(active)));
        assertTrue(m.start(19)); return m;
    }
    @Test void preferredLivingIndexThenFirstLivingInSourceOrderNeverRefillsKilledBank() {
        var banks = List.of(bank(3,1001),bank(5,2001),bank(7,3001),bank(11,4001));
        var m = match(banks,1,2,100);
        assertEquals(26,m.teamRemainingStars(2));
        int[] died = {1,2,0,3}, next = {2,0,3};
        for (int seq=1;seq<=4;seq++) {
            assertEquals(died[seq-1],m.stock(two).activeBankRaw());
            assertTrue(m.death(authority,two,seq)); assertFalse(m.death(authority,two,seq));
            assertEquals(0,m.stock(two).banks().get(died[seq-1]).hpRaw());
            assertEquals(4-seq,m.stock(two).remainingCountByteRaw());
            assertNull(m.admitRespawn(UUID.randomUUID(),two,seq));
            var life = m.admitRespawn(authority,two,seq);
            if(seq==4) assertNull(life);
            else {
                assertEquals(next[seq-1],m.stock(two).activeBankRaw());
                assertEquals(banks.get(next[seq-1]).fullHpRaw(),life.hpRaw());
                assertEquals(0,life.remainingBudgetWordRaw()); assertEquals(0,life.currentLifeCostWordRaw());
                assertNull(m.admitRespawn(authority,two,seq));
            }
        }
        m.tick(20);
        assertEquals(26,m.result().team1CreditedStars()); assertEquals(0,m.result().team2RemainingStars());
        assertEquals(1,m.result().winningTeamRaw()); assertEquals(SourceTagMatchSession.EndReason.STARS_EXHAUSTED,m.result().reason());
    }
    @Test void duplicateBanksByteSumWrapAndActiveFormDoNotRecalculateInitialStock() {
        var a=bank(130,1001); var m=match(List.of(a,a),0,0,100);
        assertEquals(2,m.stock(two).banks().size()); assertEquals(4,m.teamRemainingStars(2));
        assertTrue(m.observeActiveHp(authority,two,111));
        assertEquals(111,m.stock(two).banks().get(0).hpRaw()); assertEquals(1001,m.stock(two).banks().get(1).hpRaw());
        assertFalse(m.observeActiveHp(authority,two,1002)); assertFalse(m.observeActiveHp(UUID.randomUUID(),two,1));
        var form=bank(7,3001); assertTrue(m.updateActiveUnit(authority,two,form));
        assertEquals(4,m.teamRemainingStars(2)); assertTrue(m.death(authority,two,1));
        assertEquals(0,m.teamRemainingStars(2)); assertEquals(253,m.stock(two).remainingStarsByteRaw());
        assertEquals(7,m.teamCreditedStars(1));
        // The second identical root is still its own untouched stock, not a form union.
        assertEquals(1001,m.admitRespawn(authority,two,1).hpRaw()); assertEquals(a,m.participant(two).unit());
        m.tick(20); assertEquals(1,m.result().winningTeamRaw());
    }
    @Test void allDeathsCollectBeforeDrawAndTimeTakesPrecedenceOverExhaustion() {
        var m=new SourceTagMatchSession(authority,2,2); var u=bank(3,1001);
        for(var id:List.of(one,two)){assertTrue(m.prepareBanks(id,List.of(u),0,0));assertTrue(m.join(id,id.equals(one)?1:2,u));}
        assertTrue(m.start(19)); m.tick(59); assertNull(m.result());
        assertTrue(m.death(authority,one,1)); assertTrue(m.death(authority,two,1));m.tick(60);
        assertEquals(0,m.result().winningTeamRaw()); assertEquals(SourceTagMatchSession.EndReason.TIME_EXPIRED,m.result().reason());
        assertNull(m.admitRespawn(authority,one,1)); assertFalse(m.updateActiveUnit(authority,one,u));
        var cancelled=match(List.of(u),0,0,100);assertTrue(cancelled.death(authority,two,1));cancelled.close();
        assertEquals(0,cancelled.result().winningTeamRaw());assertEquals(SourceTagMatchSession.EndReason.CANCELLED,cancelled.result().reason());
    }
    @Test void explicitOrderedPreparationAdmissionAndRoundAuthorityFailClosed() {
        var m=new SourceTagMatchSession(authority,100,2); var u=bank(3,1001);
        assertFalse(m.join(one,1,u)); assertFalse(m.prepareBanks(one,List.of(),0,0));
        assertFalse(m.prepareBanks(one,List.of(u,u,u,u,u),0,0));
        assertFalse(m.prepareBanks(one,List.of(u),1,0)); assertFalse(m.prepareBanks(one,List.of(u),0,4));
        assertTrue(m.prepareBanks(one,List.of(u),0,0));assertFalse(m.prepareBanks(one,List.of(u),0,0));
        assertFalse(m.join(one,1,bank(4,1001)));m.abandonPreparation(one);assertTrue(m.prepareBanks(one,List.of(u),0,0));
        assertTrue(m.join(one,1,u));assertFalse(m.start(0));
        assertTrue(m.prepareBanks(two,List.of(u),0,0));assertTrue(m.join(two,2,u));assertTrue(m.start(0));
        assertEquals(7,m.roomModeRaw());assertFalse(m.enemies(one,UUID.randomUUID()));assertFalse(m.death(UUID.randomUUID(),two,1));
        m.tick(1);assertThrows(IllegalArgumentException.class,()->m.tick(0));
        m.close();assertFalse(m.prepareBanks(UUID.randomUUID(),List.of(u),0,0));
    }
}
