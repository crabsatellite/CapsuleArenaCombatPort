package dev.capsulearena.battle;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceGridMatchSessionTest {
    private final UUID round=UUID.randomUUID(),one=UUID.randomUUID(),two=UUID.randomUUID();
    private SourceBattleLifeRuntime.UnitCarrier bank(int stars,long hp) {return new SourceBattleLifeRuntime.UnitCarrier(2,334,stars,hp);}
    private SourceGridMatchSession match(List<SourceBattleLifeRuntime.UnitCarrier> banks,int active,int duration) {
        var m=new SourceGridMatchSession(round,duration,2);var opponent=bank(3,1001);
        assertTrue(m.prepareBanks(one,List.of(opponent),0));assertTrue(m.join(one,1,opponent));
        assertTrue(m.prepareBanks(two,banks,active));assertTrue(m.join(two,2,banks.get(active)));
        assertTrue(m.start(19));return m;
    }
    @Test void occupiedCountNotRoomCapacityUsesLiteralOddAndNonmonotonicBudgets() {
        assertArrayEquals(new int[]{80,80,80,80,60,60,80,80,120,120,160},
                java.util.stream.IntStream.rangeClosed(2,12).map(SourceGridMatchSession::initialTeamStock).toArray());
        assertThrows(IllegalArgumentException.class,()->SourceGridMatchSession.initialTeamStock(1));
        assertThrows(IllegalArgumentException.class,()->SourceGridMatchSession.initialTeamStock(13));
    }
    @Test void contactCyclesForeverRefillsOnlyOutgoingNotSelectedAndDoesNotConsumeBanks() {
        var a=bank(3,1001);var b=bank(5,2001);var m=match(List.of(a,b,a),1,100);
        assertTrue(m.observeActiveHp(round,two,111));
        // Differing HP carriers distinguish OUTGOING refill from next-bank HP.
        assertTrue(m.death(round,two,1,SourceGridMatchSession.DeathOrigin.SOURCE_CONTACT));
        assertEquals(1,m.stock(two).activeBankRaw()); // dead outgoing remains1 before admission
        assertEquals(1001,m.admitRespawn(round,two,1).hpRaw());assertEquals(2,m.stock(two).activeBankRaw());
        assertEquals(2001,m.stock(two).banks().get(1).hpRaw());
        assertTrue(m.observeActiveHp(round,two,222));
        for(int seq=2;seq<=7;seq++) {
            int outgoing=m.stock(two).activeBankRaw();
            assertTrue(m.death(round,two,seq,SourceGridMatchSession.DeathOrigin.SOURCE_CONTACT));
            assertFalse(m.death(round,two,seq,SourceGridMatchSession.DeathOrigin.ENVIRONMENT));
            var life=m.admitRespawn(round,two,seq);
            assertEquals((outgoing+1)%3,m.stock(two).activeBankRaw());
            assertEquals(m.stock(two).banks().get(outgoing).root().fullHpRaw(),m.stock(two).banks().get(outgoing).hpRaw());
            assertNotNull(life);assertEquals(3,m.stock(two).countByteRaw());assertEquals(11,m.stock(two).starsByteRaw());
        }
        assertEquals(3,m.stock(two).banks().size());assertEquals(80,m.teamRemainingStock(1));
        assertEquals(80-m.teamCreditedStars(1),m.teamRemainingStock(2));
    }
    @Test void environmentRetainsFlagDecrementsByteCountAndCanEliminateWhileTeamStockPositive() {
        var a=bank(3,1001);var b=bank(5,2001);var m=match(List.of(a,b),1,100);
        assertTrue(m.stock(two).resetFlag());assertTrue(m.death(round,two,1));
        assertTrue(m.stock(two).resetFlag());assertEquals(1,m.stock(two).countByteRaw());assertEquals(3,m.stock(two).starsByteRaw());
        assertEquals(1001,m.admitRespawn(round,two,1).hpRaw());assertEquals(0,m.stock(two).activeBankRaw());
        assertEquals(2001,m.stock(two).banks().get(1).hpRaw());
        assertTrue(m.death(round,two,2));assertEquals(0,m.stock(two).countByteRaw());assertNull(m.admitRespawn(round,two,2));
        m.tick(20);assertNull(m.result());assertEquals(72,m.teamRemainingStock(2));
    }
    @Test void alternateFormCannotReplaceRootRefillAndForeignCallbacksDoNotConsumeState() {
        var root=bank(3,1001);var alt=bank(7,2001);var m=match(List.of(root,root),0,100);
        assertFalse(m.death(UUID.randomUUID(),two,1));assertFalse(m.observeActiveHp(round,two,1002));
        assertTrue(m.updateActiveUnit(round,two,alt));assertEquals(root,m.stock(two).banks().get(0).root());
        assertTrue(m.death(round,two,1,SourceGridMatchSession.DeathOrigin.SOURCE_CONTACT));
        assertNull(m.admitRespawn(UUID.randomUUID(),two,1));assertNull(m.admitRespawn(round,two,0));
        assertNotNull(m.admitRespawn(round,two,1));assertEquals(1001,m.stock(two).banks().get(0).hpRaw());
        assertEquals(root,m.participant(two).unit());assertEquals(7,m.teamCreditedStars(1));
    }
    @Test void wholeSecondDeadlinePrecedesExhaustionAndRemainingNotCreditedDecidesWinner() {
        var m=match(List.of(bank(90,1001)),0,2);
        m.tick(59);assertNull(m.result());assertTrue(m.death(round,two,1,SourceGridMatchSession.DeathOrigin.SOURCE_CONTACT));m.tick(60);
        assertEquals(SourceGridMatchSession.EndReason.TIME_EXPIRED,m.result().reason());assertEquals(1,m.result().winningTeamRaw());
        assertEquals(0,m.result().team2Remaining());assertEquals(90,m.result().team1Credited());assertNull(m.admitRespawn(round,two,1));
        var draw=new SourceGridMatchSession(UUID.randomUUID(),100,2);var u=bank(90,1001);
        assertTrue(draw.prepareBanks(one,List.of(u),0));assertTrue(draw.join(one,1,u));
        assertTrue(draw.prepareBanks(two,List.of(u),0));assertTrue(draw.join(two,2,u));assertTrue(draw.start(0));
        assertTrue(draw.death(draw.authorityId(),one,1));assertTrue(draw.death(draw.authorityId(),two,1));draw.tick(1);
        assertEquals(0,draw.result().winningTeamRaw());assertEquals(SourceGridMatchSession.EndReason.STOCK_EXHAUSTED,draw.result().reason());
    }
    @Test void deadSelectionRevivesChosenNotAutomaticBankRetainsCountAndRejectsOldSequence(){
        var a=bank(3,1001);var b=bank(5,2001);
        var m=new SourceGridMatchSession(round,100,2);
        assertTrue(m.prepareBanks(one,List.of(a),0));assertTrue(m.join(one,1,a));
        assertTrue(m.prepareBanks(two,List.of(a,b,a),0));assertTrue(m.join(two,2,a));
        assertTrue(m.prepareSelectionCarrier(two,new SourceGridSelectionRuntime.Carrier(3,0)));assertTrue(m.start(19));
        assertNull(m.selectDeadBank(round,two,0,0,2,20));
        assertTrue(m.death(round,two,1,SourceGridMatchSession.DeathOrigin.SOURCE_CONTACT,39));
        assertEquals(0x8b0,m.selectionRejection(round,two,1,0,2,59));
        assertEquals(0x8af,m.selectionRejection(round,two,1,0,0,60));
        assertEquals(1001,m.selectDeadBank(round,two,1,0,2,60).hpRaw());
        assertEquals(2,m.stock(two).activeBankRaw());assertTrue(m.stock(two).resetFlag());
        assertEquals(3,m.selectionCarrier(two).countByteRaw());assertEquals(77,m.teamRemainingStock(2));
        assertEquals(1001,m.stock(two).banks().get(0).hpRaw());assertNull(m.admitRespawn(round,two,1));
        assertTrue(m.death(round,two,2,SourceGridMatchSession.DeathOrigin.SOURCE_CONTACT,80));
        assertNull(m.selectDeadBank(round,two,1,2,1,120));
        assertEquals(2001,m.selectDeadBank(round,two,2,2,1,120).hpRaw());
        assertEquals(3,m.selectionCarrier(two).countByteRaw());
        assertTrue(m.death(round,two,3,SourceGridMatchSession.DeathOrigin.ENVIRONMENT,140));
        assertEquals(0x8af,m.selectionRejection(round,two,3,1,0,180));
        assertNotNull(m.admitRespawn(round,two,3)); // rejected choice does not break natural respawn
    }
    @Test void orderedPreparationRoundCancellationAndClockAreFailClosed() {
        var m=new SourceGridMatchSession(round,100,2);var u=bank(3,1001);
        assertFalse(m.join(one,1,u));assertFalse(m.prepareBanks(one,List.of(),0));assertFalse(m.prepareBanks(one,List.of(u),1));
        assertTrue(m.prepareBanks(one,List.of(u),0));assertFalse(m.join(one,1,bank(7,1001)));
        m.abandonPreparation(one);assertTrue(m.prepareBanks(one,List.of(u),0));assertTrue(m.join(one,1,u));assertFalse(m.start(0));
        assertTrue(m.prepareBanks(two,List.of(u),0));assertTrue(m.join(two,2,u));assertTrue(m.start(0));
        m.tick(1);assertThrows(IllegalArgumentException.class,()->m.tick(0));m.close();
        assertEquals(SourceGridMatchSession.EndReason.CANCELLED,m.result().reason());assertEquals(0,m.result().winningTeamRaw());
        assertFalse(m.prepareBanks(UUID.randomUUID(),List.of(u),0));
    }
}
