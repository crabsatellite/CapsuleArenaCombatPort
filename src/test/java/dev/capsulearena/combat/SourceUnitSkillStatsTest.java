package dev.capsulearena.combat;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceUnitSkillStatsTest {
    @Test void sourcePayloadsAreSignedLevelsNotArbitraryMultipliers() {
        var skill70039=SourceUnitSkillStats.resolve(List.of(70039));
        assertEquals(2,skill70039.move());assertEquals(12,skill70039.dash());assertEquals(9,skill70039.motive());
        var skill70047=SourceUnitSkillStats.resolve(List.of(70047));
        assertEquals(24,skill70047.dash());assertEquals(1,skill70047.regenAdd());assertEquals(50,skill70047.boost());
        assertEquals(-8,SourceUnitSkillStats.profile(70013).dash());assertEquals(-30,SourceUnitSkillStats.profile(70013).quick());
        assertEquals(-10,SourceUnitSkillStats.profile(70098).defense());
        assertEquals(SourceUnitSkillStats.Sum.ZERO,SourceUnitSkillStats.resolve(List.of()));
    }
    @Test void duplicated70121IsNotInertButItsEffectCannotStackTwice() {
        var once=SourceUnitSkillStats.resolve(List.of(70121));
        assertEquals(2,once.move());assertEquals(8,once.dash());assertEquals(15,once.motive());
        assertEquals(once,SourceUnitSkillStats.resolve(List.of(70121,70121)));
    }
    @Test void sourcePerEffectClampsAndShortWrapKeepObservableOrder() {
        var plus=new SourceUnitSkillStats.Modifier(1,32767,0,0,0,10,500,32767,0,7000,0,0,0,null,null,null);
        var minus=new SourceUnitSkillStats.Modifier(2,1,0,0,0,-1,-20,1,0,-1000,0,0,0,null,null,null);
        var forward=SourceUnitSkillStats.resolveModifiers(List.of(plus,minus));
        assertEquals(-32768,forward.move());assertEquals(-32768,forward.attack());
        assertEquals(.5f,forward.regenAdd());assertEquals(80,forward.boost());assertEquals(5000,forward.radar());
        var reverse=SourceUnitSkillStats.resolveModifiers(List.of(minus,plus));
        assertEquals(1.5f,reverse.regenAdd());assertEquals(100,reverse.boost());assertEquals(6000,reverse.radar());
    }
}
