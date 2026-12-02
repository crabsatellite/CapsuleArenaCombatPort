package dev.capsulearena.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

final class SourcePhaseEvadeRuntimeTest {
    private static boolean hasContentIdentity() {
        try {
            dev.capsulearena.content.ContentIdentity.get();
            return true;
        } catch (IllegalStateException ignored) {
            return false;
        }
    }
    @Test
    void triggerRequiresFeature40AliveUnphasedNonSpecialAndIdleOrNonAttacking() {
        assertTrue(SourcePhaseEvadeRuntime.canTriggerOnIncomingHit(
                true, true, false, false, AttackState.IDLE, false));
        assertTrue(SourcePhaseEvadeRuntime.canTriggerOnIncomingHit(
                true, true, false, false, AttackState.GUARDING, false));

        assertFalse(SourcePhaseEvadeRuntime.canTriggerOnIncomingHit(
                false, true, false, false, AttackState.IDLE, false));
        assertFalse(SourcePhaseEvadeRuntime.canTriggerOnIncomingHit(
                true, false, false, false, AttackState.IDLE, false));
        assertFalse(SourcePhaseEvadeRuntime.canTriggerOnIncomingHit(
                true, true, true, false, AttackState.IDLE, false));
        assertFalse(SourcePhaseEvadeRuntime.canTriggerOnIncomingHit(
                true, true, false, true, AttackState.IDLE, false));
        assertFalse(SourcePhaseEvadeRuntime.canTriggerOnIncomingHit(
                true, true, false, false, AttackState.MELEE_ATTACK, false));
        assertFalse(SourcePhaseEvadeRuntime.canTriggerOnIncomingHit(
                true, true, false, false, AttackState.RANGE_ATTACK, false));
        assertFalse(SourcePhaseEvadeRuntime.canTriggerOnIncomingHit(
                true, true, false, false, AttackState.SNIPER_ATTACK, false));
        assertFalse(SourcePhaseEvadeRuntime.canTriggerOnIncomingHit(
                true, true, false, false, AttackState.IDLE, true));
    }

    @Test
    void nativeConstantsAndViewerOpacitiesMatchSpec() {
        assertEquals(40, SourcePhaseEvadeRuntime.FEATURE_PHASE_EVADE);
        assertEquals(30, SourcePhaseEvadeRuntime.DURATION_TICKS_20);
        assertEquals(7_000, SourcePhaseEvadeRuntime.EXPIRY_SP_COST_RAW);
        assertEquals(0.10f, SourcePhaseEvadeRuntime.viewerOpacity(true));
        assertEquals(0.0f, SourcePhaseEvadeRuntime.viewerOpacity(false));
        assertEquals("1951.zfx", SourcePhaseEvadeRuntime.START_EFFECT_ZFX);
        assertEquals("1953.zfx", SourcePhaseEvadeRuntime.END_EFFECT_ZFX);
    }

    @Test
    void skill70116ActivatesAtThirtyFivePercentAndDeactivatesWhenSpDropsBelowSlotThreshold() {
        Assumptions.assumeTrue(hasContentIdentity(), "Requires content-identity.json");
        var activation = new SourceUnitSkillActivation();
        var refs = java.util.List.of(70101, 70116);
        assertFalse(activation.update("fixture", refs, false, 20_000, 36.0f, 100.0f).contains(70116));
        assertFalse(activation.update("fixture", refs, false, 19_999, 35.0f, 100.0f).contains(70116));
        assertTrue(activation.update("fixture", refs, false, 20_000, 35.0f, 100.0f).contains(70116));

        int afterExpirySp = 22_000 - SourcePhaseEvadeRuntime.EXPIRY_SP_COST_RAW;
        assertFalse(activation.update("fixture", refs, false, afterExpirySp, 35.0f, 100.0f).contains(70116));
    }

    @Test
    void customActiveSkillFallbackCoversSkillsOutsideAmmoFeaturesTable() throws Exception {
        String entity = java.nio.file.Files.readString(
                java.nio.file.Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(entity.contains("SourceUnitSkillStats.profile(id)"),
                "getSourceAdmittedActiveFeatureMask must fall back to SourceUnitSkillStats");

        Assumptions.assumeTrue(hasContentIdentity(), "Requires content-identity.json");
        var custom79002 = SourceUnitSkillStats.profile(79002);
        assertTrue(custom79002 != null && custom79002.feature() > 0,
                "SourceUnitSkillStats must provide feature type for custom skill 79002");
    }
}
