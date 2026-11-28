package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceSpSystemTest {
    @Test void cinematicCompletionSettlesTheRemainingTiersAndRetainsLiteralHighBitExemption() {
        var sp=new SourceSpSystem();sp.restore(30000);assertTrue(sp.tryConsumePlayerSpecial());
        assertEquals(20000,sp.getCurrentSp());assertEquals(20000,sp.consumePlayerCinematicCompletion(false));
        assertEquals(0,sp.getCurrentSp());assertEquals(0,sp.consumePlayerCinematicCompletion(false));
        sp.restore(20000);assertEquals(0,sp.consumePlayerCinematicCompletion(true));assertEquals(20000,sp.getCurrentSp());
        sp.restore(500);assertEquals(500,sp.consumePlayerCinematicCompletion(false));assertEquals(0,sp.getCurrentSp());
    }
    @Test
    void ordinaryReportedDamageIsSummedBeforeSignedDivisionAndIgnoresVictimHpCap() {
        SourceSpSystem caster = new SourceSpSystem();
        assertEquals(11,caster.gainFromReportedOrdinaryDamage(5,5));
        assertEquals(11,caster.getCurrentSp());
        // The independently authenticated A2A producer shares this arithmetic,
        // not the ordinary packet's sender or mode3 admission.
        assertEquals(1100,caster.gainFromReportedDamage(1000));
        assertEquals(1111,caster.getCurrentSp());
        // IDIV, unlike the victim branch's unsigned DIV, truncates toward zero.
        assertEquals(-1,caster.gainFromReportedOrdinaryDamage(-1));
    }
    @Test
    void mapClearConsumesTheRemainingTwoTiersWithTheSignedClamp() {
        SourceSpSystem sp = new SourceSpSystem();
        sp.restore(30_000);
        assertTrue(sp.tryConsumePlayerSpecial());
        assertEquals(20_000,sp.getCurrentSp());
        assertEquals(20_000,sp.consumePlayerMapClear());
        assertEquals(0,sp.getCurrentSp());
        sp.restore(333);
        assertEquals(333,sp.consumePlayerMapClear());
        assertEquals(0,sp.getCurrentSp());
    }

    @Test
    void mapVictimSurvivalUsesModeOneAndDeathUsesFixedClassTableAward() {
        SourceSpSystem victim = new SourceSpSystem();
        assertEquals(80,victim.gainFromMapReceivedDamage(101,true,false));
        assertEquals(160,victim.gainFromMapReceivedDamage(101,true,true));
        assertEquals(6000,victim.gainFromMapReceivedDamage(1,false,true));
        assertEquals(6240,victim.getCurrentSp());
        assertEquals(0,victim.gainFromMapReceivedDamage(0,true,true));
    }
    @Test
    void actualHealthDamageUsesCurrentServerEightTenthsIntegerAward() {
        SourceSpSystem sp = new SourceSpSystem();

        assertEquals(80, sp.gainFromActualHpDamage(101, false));
        assertEquals(80, sp.getCurrentSp());
        assertEquals(101, sp.getLastActualHpDamageRaw());
        assertEquals(80, sp.getLastBaseGainRaw());
    }

    @Test
    void activeUnitSkill70011DoublesModeOneGain() {
        SourceSpSystem sp = new SourceSpSystem();

        assertEquals(160, sp.gainFromActualHpDamage(101, true));
        assertEquals(160, sp.getCurrentSp());
        assertTrue(sp.wasLastSkill70011Active());
    }

    @Test
    void playerSpecialRequiresFullThirtyThousandAndConsumesTenThousand() {
        SourceSpSystem sp = new SourceSpSystem();
        sp.restore(29_999);
        assertFalse(sp.tryConsumePlayerSpecial());
        assertEquals(29_999, sp.getCurrentSp());

        sp.restore(30_000);
        assertTrue(sp.tryConsumePlayerSpecial());
        assertEquals(20_000, sp.getCurrentSp());
        assertFalse(sp.tryConsumePlayerSpecial());
        assertEquals(20_000, sp.getCurrentSp());
    }

    @Test
    void addUnitSpClampsBothEnds() {
        SourceSpSystem sp = new SourceSpSystem();
        sp.addUnitSp(40_000);
        assertEquals(30_000, sp.getCurrentSp());
        sp.addUnitSp(-40_000);
        assertEquals(0, sp.getCurrentSp());
    }

    @Test
    void acceptedAttackUnitModeThreeAwardsTargetSkillPartField10() {
        SourceSpSystem sp = new SourceSpSystem();

        assertEquals(180, sp.gainFromAcceptedAttackUnit(180));
        assertEquals(180, sp.getCurrentSp());
        assertEquals(180, sp.getLastMode3BonusRaw());
        assertEquals(180, sp.getLastMode3AppliedRaw());

        sp.restore(29_950);
        assertEquals(50, sp.gainFromAcceptedAttackUnit(120));
        assertEquals(30_000, sp.getCurrentSp());
        assertEquals(50, sp.getLastMode3AppliedRaw());
    }

    @Test
    void finalHitRemainderCanBeQuantizedBeforeEnteringSourceIntegerSystem() {
        float minecraftHealthRemainder = 19.967987f;
        int sourceActualHp = Math.round(
                minecraftHealthRemainder / dev.capsulearena.data.ArenaStatAdapter.SOURCE_HP_DAMAGE_TO_MC);
        SourceSpSystem sp = new SourceSpSystem();

        assertEquals(499, sourceActualHp);
        assertEquals(399, sp.gainFromActualHpDamage(sourceActualHp, false));
    }
}
