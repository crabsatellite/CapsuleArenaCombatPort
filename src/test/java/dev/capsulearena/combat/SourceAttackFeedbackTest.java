package dev.capsulearena.combat;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceAttackFeedbackTest {
    @Test void oppositeFirstTwoCrtScalarsStayOwnedByTheirOwnRecipient() {
        var rng=new SourceAttackRandom(1);var a=rng.nextAttackScalar();var b=rng.nextAttackScalar();
        var first=new SourceAttackFeedback(a.rawValue(),a.scalar());var second=new SourceAttackFeedback(b.rawValue(),b.scalar());
        assertEquals(41,first.randomRaw());assertEquals(18467,second.randomRaw());
        assertEquals(110001,first.word(0,false,1));assertEquals(110002,second.word(0,false,1));
        assertEquals(110012,first.word(0,false,.7f));assertEquals(110013,second.word(0,false,.7f));
        rng.nextAttackScalar();assertEquals(110001,first.word(0,false,1));
    }
    @Test void actualAppliedEquipmentScalarIsNotRecomputedFromRawRandom() {
        var maximized=new SourceAttackFeedback(41,1.15f);
        assertEquals(110002,maximized.word(0,false,1));
        assertEquals(110007,maximized.word(0,true,1));
    }
}
