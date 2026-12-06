package dev.capsulearena.combat;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceUnitSkillActivationTest {
    @Test void optionalHpRecheckUsesTheOriginalIntegerThreshold() {
        var rechecked = new SourceUnitSkillActivation.Profile(1, 2, 65, true, false, true);
        var latched = new SourceUnitSkillActivation.Profile(2, 2, 65, true, false);
        assertTrue(rechecked.admits(659, 1000));
        assertTrue(rechecked.retains(659, 1000, false));
        assertFalse(rechecked.retains(660, 1000, false));
        assertFalse(latched.admits(660, 1000));
        assertTrue(latched.retains(660, 1000, false));
    }

    @Test void hpRecheckCannotChangeBattleOrUnknownAdmission() {
        var battle = new SourceUnitSkillActivation.Profile(1, 4, 0, false, true);
        assertTrue(battle.retains(1000, 1000, true));
        assertFalse(battle.retains(1, 1000, false));
        assertThrows(IllegalArgumentException.class,
                () -> new SourceUnitSkillActivation.Profile(1, 4, 50, false, true, true));
        assertThrows(IllegalArgumentException.class,
                () -> new SourceUnitSkillActivation.Profile(1, 2, 65, false, false, true));
    }

    @Test void notifyAdmissionsArePerSlotDescendingOnceAndNbtDoesNotReplay(){
        var c=new SourceUnitSkillActivation();c.update("10028",List.of(70121,70121),true,20000,100,100);
        assertEquals(List.of(new SourceUnitSkillActivation.Admission(1,70121),new SourceUnitSkillActivation.Admission(0,70121)),c.drainAdmissions());
        c.update("10028",List.of(70121,70121),true,20000,100,100);assertTrue(c.drainAdmissions().isEmpty());
        c.restoreSlotPairs("10028",List.of(70121,70121),true,20000,100,100,new int[]{0,70121,1,70121});assertTrue(c.drainAdmissions().isEmpty());
    }
    @Test void pairedRPreservesSameNativeSlotLatchesEvenAfterHealing(){
        var c=new SourceUnitSkillActivation();var ids=List.of(70005,70135);
        assertTrue(c.update("24006",ids,true,20000,30,100).contains(70135));
        assertTrue(c.update("24007",ids,true,20000,100,100).contains(70135));
        assertTrue(c.update("24006",ids,true,20000,100,100).contains(70135));
        assertFalse(c.update("24006",ids,true,19999,100,100).contains(70135));
        c.clear();assertFalse(c.update("24007",ids,true,20000,100,100).contains(70135));
    }
    @Test void slotsRequireSpEvenForUnconditionalSkills() {
        var c=new SourceUnitSkillActivation();var ids=List.of(70004,70047);
        assertTrue(c.update("10001",ids,true,9999,480,480).isEmpty());
        assertEquals(List.of(70004),c.update("10001",ids,true,10000,480,480));
        assertEquals(List.of(70004),c.update("10001",ids,true,20000,480,480));
        assertEquals(List.of(70004,70072),c.update("10001",ids,true,30000,480,480));
    }
    @Test void hpAdmissionLatchesUntilSourceReleaseConditionRatherThanHealing() {
        var c=new SourceUnitSkillActivation();var ids=List.of(70004,70047);
        assertEquals(List.of(70004),c.update("10001",ids,true,20000,480,480));
        assertEquals(List.of(70004,70047),c.update("10001",ids,true,20000,240,480));
        assertEquals(List.of(70004,70047),c.update("10001",ids,true,20000,480,480));
        assertEquals(List.of(70004),c.update("10001",ids,true,19999,480,480));
        assertEquals(List.of(70004),c.update("10001",ids,true,20000,480,480));
        assertTrue(c.update("10001",ids,true,30000,0,480).isEmpty());
    }
    @Test void simultaneousAdmissionUsesNativeDescendingVisitOrderAndFormRebuildClears() {
        var c=new SourceUnitSkillActivation();var ids=List.of(70004,70047);
        assertEquals(List.of(70072,70047,70004),c.update("10001",ids,true,30000,120,480));
        assertEquals(List.of(70004),c.update("other-form",ids,true,30000,480,480).stream().filter(i->i!=70072).toList());
    }
    @Test void nbtRestoresOnlyKnownCurrentSlotLatchesWithSufficientSp() {
        var c=new SourceUnitSkillActivation();var ids=List.of(70004,70047);
        assertEquals(List.of(70047,70004),c.restore("10001",ids,true,20000,480,480,
                List.of(69998,75001,70047,70072,70004,70047)));
        assertEquals(List.of(70004),c.restore("10001",ids,true,19999,480,480,List.of(70047,70004)));
    }
    @Test void alreadySelectedResistanceAndPlaybackAreNotHpFilteredAgain() {
        var r=new SourceUnitSkillModifier(70047,2,50,.1f,0,0,0,0,0,.1f);
        assertEquals(1,SourceUnitSkillModifier.resolve(List.of(r),480,480).beamHitMultiplier());
        assertEquals(.9f,SourceUnitSkillModifier.resolveSelected(List.of(r)).beamHitMultiplier(),1e-6);
        var a=new SourceAttackSkillModifier(70047,2,50,0,.5f,new int[]{0,0,0},new int[]{0,0,0},
                new int[]{0,0,0},new int[]{0,0,0},new float[3],new float[3],new float[3],new float[3]);
        assertEquals(1,SourceAttackSkillModifier.resolve(List.of(a),480,480,false,1).globalPlaybackMultiplier());
        assertEquals(1.5f,SourceAttackSkillModifier.resolveSelected(List.of(a),false,1).globalPlaybackMultiplier());
    }
    @Test void repeatedDummyIdsKeepIndependentSpStagesAndPersistLiteralSlots() {
        var c=new SourceUnitSkillActivation();var refs=List.of(70121,70121);
        c.update("10028",refs,true,10000,480,480);assertEquals(1,c.mask());
        c.update("10028",refs,true,20000,480,480);assertEquals(3,c.mask());
        var pairs=c.snapshotSlotPairs();
        c.restoreSlotPairs("10028",refs,true,20000,480,480,pairs);assertEquals(3,c.mask());
        c.update("10028",refs,true,19999,480,480);assertEquals(1,c.mask());
        c.restoreSlotPairs("10001",List.of(70004,70047),true,20000,480,480,pairs);
        assertEquals(List.of(70004),c.activeIds());
    }
}
