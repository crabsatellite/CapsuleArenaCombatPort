package dev.capsulearena.test;

import dev.capsulearena.combat.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Finite kernel interval only; real scene input/guard/profile gates are client work. */
class NaturalKoSpBudgetTest {
    private NaturalKoSpBudget.Packet packet(float base,int attack,int defense){
        return new NaturalKoSpBudget.Packet(base,attack,defense,1,SourceUnitSkillModifier.resolveSelected(java.util.List.of()),3,2,0,0);
    }
    @Test void allCrtBoundsPreserveBothThresholdInequalities(){
        var incoming=packet(575,125,135);
        var outgoing=new NaturalKoSpBudget.Packet(450,135,120,1,SourceUnitSkillModifier.resolveSelected(java.util.List.of()),2,2,0,2);
        var result=NaturalKoSpBudget.resolve(incoming,outgoing,10000);
        assertEquals(new NaturalKoSpBudget.Bounds(465,594),result.incoming());
        assertEquals(new NaturalKoSpBudget.Bounds(930,1189),result.outgoing());
        assertEquals(9049,result.initialSp());
        assertTrue(result.initialSp()>=0);assertEquals(9999,result.maximumAfterTwoHits());
        assertTrue(result.minimumAfterDelayedContact()>=10000);
        assertTrue(result.incoming().minimumPacket()<=result.incoming().maximumPacket());
    }
    @Test void impossibleWindowFailsRatherThanInventingAGain(){
        assertThrows(IllegalArgumentException.class,()->NaturalKoSpBudget.resolve(packet(9000,185,0),packet(10,0,185),10000));
    }
    @Test void invalidThresholdDoesNotProduceASetupBudget(){
        assertThrows(IllegalArgumentException.class,()->NaturalKoSpBudget.resolve(packet(575,125,135),packet(450,135,120),0));
        assertThrows(IllegalArgumentException.class,()->NaturalKoSpBudget.resolve(packet(575,125,135),packet(450,135,120),30001));
    }
}
