package dev.capsulearena.combat;

import dev.capsulearena.movement.MovementState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SourceStealthRuntimeTest {
    @Test void resolvedFeatureUsesTheSameIdleStealthRuleForImportedSkills() {
        var idle = SourceStealthRuntime.resolveActiveFeatures(true, 25, 100, true, false, 0, 0);
        assertEquals(SourceStealthRuntime.Producer.FEATURE_35_UNIT_SKILL, idle.producer());
        assertTrue(idle.blocksAutoLock());
        var moving = SourceStealthRuntime.resolveActiveFeatures(false, 25, 100, true, false, 0, 0);
        assertFalse(moving.active());
        var withdrawn = SourceStealthRuntime.resolveActiveFeatures(true, 25, 100, false, false, 0, 0);
        assertFalse(withdrawn.active());
    }

    /** Fresh CSkill admission for the threshold-only cases below. */
    private static SourceStealthRuntime.State resolve(boolean idle,float hp,float max,
            boolean jammer,boolean mirage,boolean custom,int threshold,int updates) {
        var refs=new java.util.ArrayList<Integer>();
        if(jammer)refs.add(SourceStealthRuntime.SUPER_JAMMER_ECM_SKILL);
        if(mirage)refs.add(SourceStealthRuntime.MIRAGE_COLLOID_SKILL);
        var active=new SourceUnitSkillActivation().update("fixture",refs,false,20000,hp,max);
        return SourceStealthRuntime.resolveSelectedSkills(idle,hp,max,active,custom,threshold,updates);
    }

    @Test void selectedSkillConsumesSpAdmissionAndRetainsItsLatchAfterHealing() {
        for(int skill:new int[]{70084,70282}) {
            var activation=new SourceUnitSkillActivation();
            var refs=java.util.List.of(70031,skill);
            var active=activation.update("fixture",refs,false,19999,10,100);
            assertFalse(SourceStealthRuntime.resolveSelectedSkills(true,10,100,active,false,0,0).active());
            active=activation.update("fixture",refs,false,20000,10,100);
            assertTrue(SourceStealthRuntime.resolveSelectedSkills(true,10,100,active,false,0,0).active());
            active=activation.update("fixture",refs,false,20000,100,100);
            assertTrue(SourceStealthRuntime.resolveSelectedSkills(true,100,100,active,false,0,0).active());
            assertFalse(SourceStealthRuntime.resolveSelectedSkills(false,100,100,active,false,0,0).active());
            active=activation.update("fixture",refs,false,19999,100,100);
            assertFalse(SourceStealthRuntime.resolveSelectedSkills(true,100,100,active,false,0,0).active());
            active=activation.update("fixture",refs,false,20000,100,100);
            assertFalse(SourceStealthRuntime.resolveSelectedSkills(true,100,100,active,false,0,0).active());
        }
    }

    @Test
    void feature35HonorsLiteralHpThresholdAndIdleGate() {
        var active = resolve(
                true, 45.99f, 100.0f, true, false,
                false, 0, 0);
        assertTrue(active.active());
        assertEquals(45, active.truncatedHealthPercent());
        assertEquals(SourceStealthRuntime.Producer.FEATURE_35_UNIT_SKILL,
                active.producer());

        assertFalse(resolve(
                true, 46.0f, 100.0f, true, false,
                false, 0, 0).active());
        assertFalse(resolve(
                false, 10.0f, 100.0f, true, false,
                false, 0, 0).active());
    }

    @Test
    void mirageColloidUsesThirtyFivePercent() {
        assertTrue(resolve(
                true, 35.9f, 100.0f, false, true,
                false, 0, 0).active());
        assertFalse(resolve(
                true, 36.0f, 100.0f, false, true,
                false, 0, 0).active());
    }

    @Test
    void customFeature18UsesSourceUpdateThreshold() {
        assertFalse(resolve(
                true, 100.0f, 100.0f, false, false,
                true, 7, 6).active());
        var active = resolve(
                true, 100.0f, 100.0f, false, false,
                true, 7, 7);
        assertTrue(active.active());
        assertTrue(active.alternateRadarMarker());
        assertTrue(active.blocksAutoLock());
        assertEquals(3,
                SourceStealthRuntime.minecraftTicksForSourceThreshold(7));
    }

    @Test
    void visualTargetsPreserveSourceAudienceAndProducerDifference() {
        var feature35 = resolve(
                true, 45.0f, 100.0f, true, false,
                false, 0, 0);
        assertEquals(0.2f, SourceStealthVisualRuntime.targetAlpha(
                feature35, SourceStealthVisualRuntime.Audience.OWNER_OR_ALLY));
        assertEquals(0.1f, SourceStealthVisualRuntime.targetAlpha(
                feature35, SourceStealthVisualRuntime.Audience.ENEMY));

        var custom = resolve(
                true, 100.0f, 100.0f, false, false,
                true, 0, 0);
        assertEquals(0.2f, SourceStealthVisualRuntime.targetAlpha(
                custom, SourceStealthVisualRuntime.Audience.OWNER_OR_ALLY));
        assertEquals(0.0f, SourceStealthVisualRuntime.targetAlpha(
                custom, SourceStealthVisualRuntime.Audience.ENEMY));
    }

    @Test
    void visualAlphaAdvancesAtLiteralSixtyHertzWithoutRenderFpsDrift() {
        assertEquals(0.8f, SourceStealthVisualRuntime.advanceAlpha(
                1.0f, 0.8f, 10), 0.000001f);
        assertEquals(0.1f, SourceStealthVisualRuntime.advanceAlpha(
                1.0f, 0.1f, 45), 0.000001f);
        assertEquals(0.0f, SourceStealthVisualRuntime.advanceAlpha(
                1.0f, 0.0f, 50), 0.000001f);
        assertEquals(1.0f, SourceStealthVisualRuntime.advanceAlpha(
                0.0f, 1.0f, 50), 0.000001f);
        assertEquals(60L, SourceStealthVisualRuntime.sourceUpdateIndex(20, 0.0f));
    }

    @Test
    void activeCombatItemStealthUsesItsSeparateSourceTargets() {
        var stealth = SourceStealthRuntime.resolveCombatItem(21);
        assertTrue(stealth.active());
        assertTrue(stealth.blocksAutoLock());
        assertEquals(SourceStealthRuntime.Producer.ITEM_FEATURE_21,
                stealth.producer());
        assertEquals(0.2f, SourceStealthVisualRuntime.targetAlpha(
                stealth, SourceStealthVisualRuntime.Audience.OWNER_OR_ALLY));
        assertEquals(0.0f, SourceStealthVisualRuntime.targetAlpha(
                stealth, SourceStealthVisualRuntime.Audience.ENEMY));
        assertFalse(SourceStealthRuntime.resolveCombatItem(18).active());
    }

    @Test void detectionChecksWaitForFeature19AndForFeature21CombinedWith35() {
        long feature19 = SourceAmmoConsumption.featureBit(19);
        long feature21 = SourceAmmoConsumption.featureBit(21);
        long feature35 = SourceAmmoConsumption.featureBit(35);
        assertFalse(SourceStealthVisualRuntime.detectionAdmitsTarget(0, MovementState.RUN));
        assertFalse(SourceStealthVisualRuntime.detectionAdmitsTarget(feature35, MovementState.RUN));
        assertFalse(SourceStealthVisualRuntime.detectionAdmitsTarget(feature19, MovementState.WAIT));
        assertTrue(SourceStealthVisualRuntime.detectionAdmitsTarget(feature19, MovementState.RUN));
        assertTrue(SourceStealthVisualRuntime.detectionAdmitsTarget(feature21, MovementState.WAIT));
        assertFalse(SourceStealthVisualRuntime.detectionAdmitsTarget(feature21 | feature35, MovementState.WAIT));
        assertTrue(SourceStealthVisualRuntime.detectionAdmitsTarget(feature21 | feature35, MovementState.RUN));
        assertFalse(SourceStealthVisualRuntime.detectionAdmitsTarget(feature19 | feature21, MovementState.WAIT));
    }

    @Test void detectionClockChecksModuloAfterTheUnsignedSceneCounterWraps() {
        assertEquals(0, SourceStealthVisualRuntime.lastDetectionUpdate(17));
        assertEquals(18, SourceStealthVisualRuntime.lastDetectionUpdate(18));
        assertEquals(65_520, SourceStealthVisualRuntime.lastDetectionUpdate(65_535));
        assertEquals(65_536, SourceStealthVisualRuntime.lastDetectionUpdate(65_536));
        assertEquals(65_536, SourceStealthVisualRuntime.lastDetectionUpdate(65_553));
        assertEquals(65_554, SourceStealthVisualRuntime.lastDetectionUpdate(65_554));
    }

    @Test
    void leaderJammingUsesThePacketControlledStealthFlag() {
        var jamming = SourceStealthRuntime.resolveCombatItem(37);
        assertTrue(jamming.active());
        assertTrue(jamming.blocksAutoLock());
        assertEquals(
                SourceStealthRuntime.Producer.ITEM_FEATURE_37_LEADER_JAMMING,
                jamming.producer());
        assertEquals(1.0f, SourceStealthVisualRuntime.targetAlpha(
                jamming, SourceStealthVisualRuntime.Audience.ENEMY));
    }
    @Test void itemReactionUsesLiteralFeatureAudienceSceneStatusAndOwnerPhaseNotAllStealth(){
        for(int feature:new int[]{19,21}){
            var item=SourceStealthRuntime.resolveCombatItem(feature);
            assertTrue(SourceStealthVisualRuntime.itemReactionAdmitted(item,SourceStealthVisualRuntime.Audience.ENEMY,true,false,1));
            assertFalse(SourceStealthVisualRuntime.itemReactionAdmitted(item,SourceStealthVisualRuntime.Audience.ENEMY,true,false,4));
            assertTrue(SourceStealthVisualRuntime.itemReactionAdmitted(item,SourceStealthVisualRuntime.Audience.ENEMY,true,true,4));
            assertFalse(SourceStealthVisualRuntime.itemReactionAdmitted(item,SourceStealthVisualRuntime.Audience.OWNER_OR_ALLY,true,true,2));
            assertFalse(SourceStealthVisualRuntime.itemReactionAdmitted(item,SourceStealthVisualRuntime.Audience.ENEMY,false,true,2));
        }
        for(var stage:SourceReactionTimeline.Stage.values())
            assertEquals(stage==SourceReactionTimeline.Stage.HURT||stage==SourceReactionTimeline.Stage.FALLING||stage==SourceReactionTimeline.Stage.HELD,
                    SourceStealthVisualRuntime.itemReactionRevealing(stage));
        assertFalse(SourceStealthVisualRuntime.itemReactionAdmitted(SourceStealthRuntime.resolveCombatItem(37),SourceStealthVisualRuntime.Audience.ENEMY,true,true,2));
        var skill=resolve(true,10,100,true,false,false,0,0);
        assertFalse(SourceStealthVisualRuntime.itemReactionAdmitted(skill,SourceStealthVisualRuntime.Audience.ENEMY,true,false,1));
    }
}
