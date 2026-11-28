package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import dev.capsulearena.movement.SourceMovementProfile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceEquipmentSkillRegistryTest {
    @Test
    void bundledCurrentClientEquipmentSkillsAllHaveAuditedRuntimeDisposition() {
        assertEquals(14, SourceEquipmentSkillRegistry.getKnownSkillIds().size());
        var skill75004 = SourceEquipmentSkillRegistry.getModifier(75004);
        var skill75006 = SourceEquipmentSkillRegistry.getModifier(75006);
        assertNotNull(skill75004);
        assertNotNull(skill75006);
        assertEquals(0.3f, skill75004.projectileHitReduction(), 0.00001f);
        assertEquals(0.5f, skill75006.beamHitReduction(), 0.00001f);
        assertTrue(!SourceEquipmentSkillRegistry.isKnownButUnsupported(75001));
        assertTrue(!SourceEquipmentSkillRegistry.isKnownButUnsupported(75013));
        assertTrue(SourceEquipmentSkillRegistry.getKnownSkillIds().stream()
                .noneMatch(SourceEquipmentSkillRegistry::isKnownButUnsupported));
        assertNull(SourceEquipmentSkillRegistry.getModifier(75001));
        assertNull(SourceEquipmentSkillRegistry.getModifier(999999));
    }

    @Test
    void hpThresholdEquipment75002UsesClamped0013LevelsAndBoostFields() {
        var profile = SourceEquipmentSkillRegistry.getProfile(75002);
        assertNotNull(profile);
        assertTrue(profile.runtimeSupported());
        assertTrue(profile.hasMovementAndBoost());
        SourceMovementProfile unit10001 = new SourceMovementProfile(
                0,
                12, 0, 60, 46, 60,
                269, 645, 725, 2.6400001f,
                33, 20, 100,
                6.0f, 7.0f, 9.0f, 300.0f, 62.0f,
                0.13449999f, 0.32249997f, 0.36249997f,
                100.0f, 33.0f, 20.0f, "test", "test");
        var inactive = SourceEquipmentSkillRegistry.resolveMovement(
                75002, unit10001, 1.0f, 41.0f, 100.0f);
        assertEquals(0.13449999f, inactive.runSpeedBlocksPerTick(), 0.00001f);
        assertEquals(100.0f, inactive.boostGaugeMaximum(), 0.00001f);

        var active = SourceEquipmentSkillRegistry.resolveMovement(
                75002, unit10001, 1.0f, 40.999f, 100.0f);
        assertEquals(303.0f * (0.13449999f / 269.0f),
                active.runSpeedBlocksPerTick(), 0.00001f);
        assertEquals(675.0f * (0.32249997f / 645.0f),
                active.boostSpeedBlocksPerTick(), 0.00001f);
        assertEquals(725.0f * (0.36249997f / 725.0f),
                active.quickStepSpeedBlocksPerTick(), 0.00001f);
        assertEquals(2.84f, active.motionRateRaw(), 0.00001f);
        assertEquals(150.0f, active.boostGaugeMaximum(), 0.00001f);
        assertEquals(66.0f, active.boostIncreasePerSecond(), 0.00001f);
        assertEquals(20.0f, active.boostDecreasePerSecond(), 0.00001f);
    }

    @Test
    void fightingTechniqueCriticalUsesSourceIntegerOrderAndTwentyPercentGate() {
        var profile = SourceEquipmentSkillRegistry.getProfile(75003);
        assertNotNull(profile);
        assertTrue(profile.runtimeSupported());
        assertEquals(20, profile.activeRateRaw());
        assertEquals(25, profile.activeResultRaw());

        var critical = SourceEquipmentSkillRegistry.resolveAttackPacketDamage(
                75003, 100, 100, 43, 19);
        assertTrue(critical.critical());
        assertEquals(53, critical.packetDamageAfter());
        var miss = SourceEquipmentSkillRegistry.resolveAttackPacketDamage(
                75003, 100, 100, 43, 20);
        assertEquals(43, miss.packetDamageAfter());
        assertTrue(!miss.critical());
        var unsupported = SourceEquipmentSkillRegistry.resolveAttackPacketDamage(
                75001, 100, 100, 43, 0);
        assertEquals(43, unsupported.packetDamageAfter());
        assertTrue(!unsupported.critical());
    }

    @Test
    void vVaccineUsesLiteralType13StatusFlagTaxonomy() {
        assertEquals(4, SourceEquipmentSkillRegistry.getVaccineRemovableEffectIds().size());
        assertTrue(SourceEquipmentSkillRegistry.getVaccineRemovableEffectIds()
                .containsAll(java.util.Set.of(3220036, 3220037, 3220039, 3220041)));
        var effect3220036 = SourceEquipmentSkillRegistry.getVaccineRemovableEffect(3220036);
        assertNotNull(effect3220036);
        assertEquals("0108.gdt", effect3220036.sourceTable());
        assertEquals(-60, effect3220036.defenseDelta());
        assertNull(effect3220036.resistanceModifier());
        var effect3220039 = SourceEquipmentSkillRegistry.getVaccineRemovableEffect(3220039);
        assertNotNull(effect3220039);
        assertNotNull(effect3220039.resistanceModifier());
        assertEquals(-0.8f, effect3220039.resistanceModifier().beamHitReduction(), 0.00001f);
        assertTrue(SourceEquipmentSkillRegistry.isVaccineActive(75001, 100, 100));
        assertTrue(SourceEquipmentSkillRegistry.isVaccineActive(75009, 100, 100));
        assertTrue(!SourceEquipmentSkillRegistry.isVaccineActive(75003, 100, 100));
    }

    @Test
    void latentPotentialUsesFloat115AndX87PacketTruncationAtHalfHealth() {
        var profile = SourceEquipmentSkillRegistry.getProfile(75007);
        assertNotNull(profile);
        assertTrue(profile.runtimeSupported());
        assertEquals(2, profile.activationTypeRaw());
        assertEquals(50, profile.activationValueRaw());
        assertEquals(300, profile.spIncreaseRate());

        var inactive = SourceEquipmentSkillRegistry.resolveAttackBasePacketDamage(
                75007, 51, 100, 1100, 41);
        assertTrue(!inactive.maximized());
        assertEquals(990, inactive.packetDamageAfter());
        assertEquals(inactive.ordinaryScalar(),inactive.appliedScalar());
        assertEquals(0x3F667AE6, Float.floatToRawIntBits(inactive.ordinaryScalar()));

        var active = SourceEquipmentSkillRegistry.resolveAttackBasePacketDamage(
                75007, 50, 100, 1100, 41);
        assertTrue(active.maximized());
        assertEquals(0x3F933333, Float.floatToRawIntBits(active.appliedScalar()));
        assertEquals(1264, active.packetDamageAfter());
    }

    @Test
    void fatalAwakeningMultipliesOnlyFatalPacketsAtItsExactHpThreshold() {
        var lowThreshold = SourceEquipmentSkillRegistry.getProfile(75005);
        var highThreshold = SourceEquipmentSkillRegistry.getProfile(75012);
        assertNotNull(lowThreshold);
        assertNotNull(highThreshold);
        assertTrue(lowThreshold.runtimeSupported());
        assertTrue(highThreshold.runtimeSupported());
        assertEquals(35, lowThreshold.activationValueRaw());
        assertEquals(45, highThreshold.activationValueRaw());
        assertEquals(150, lowThreshold.fatalAttackPowerRaw());
        assertEquals(150, highThreshold.fatalAttackPowerRaw());

        var ordinary = SourceEquipmentSkillRegistry.resolveFatalAttackPacketDamage(
                75005, 35, 100, 5501, SpecialAttackFamily.NONE);
        assertTrue(!ordinary.awakened());
        assertEquals(5501, ordinary.packetDamageAfter());

        var inactive = SourceEquipmentSkillRegistry.resolveFatalAttackPacketDamage(
                75005, 36, 100, 5501, SpecialAttackFamily.SPECIAL_MELEE);
        assertTrue(!inactive.awakened());
        assertEquals(5501, inactive.packetDamageAfter());

        var active = SourceEquipmentSkillRegistry.resolveFatalAttackPacketDamage(
                75005, 35, 100, 5501, SpecialAttackFamily.SPECIAL_MELEE);
        assertTrue(active.awakened());
        assertEquals(150, active.fatalAttackPowerRaw());
        assertEquals(0x3FC00000, Float.floatToRawIntBits(active.multiplier()));
        assertEquals(8251, active.packetDamageAfter());

        var ranged = SourceEquipmentSkillRegistry.resolveFatalAttackPacketDamage(
                75012, 45, 100, 5500, SpecialAttackFamily.SPECIAL_RANGED);
        assertTrue(ranged.awakened());
        assertEquals(8250, ranged.packetDamageAfter());
    }

    @Test
    void emergencyRepairReducesPairedServerRespawnDeadlineByTwoSeconds() {
        var profile = SourceEquipmentSkillRegistry.getProfile(75008);
        assertNotNull(profile);
        assertTrue(profile.runtimeSupported());
        assertEquals(6, profile.activationTypeRaw());
        assertEquals(17, profile.featureRaw());
        assertEquals(2, profile.activeResultRaw());

        var active = SourceEquipmentSkillRegistry.resolveRespawnCountdown(
                75008, 100, 100, 7, true);
        assertTrue(active.reductionApplied());
        assertEquals(7, active.baseSeconds());
        assertEquals(2, active.reductionSeconds());
        assertEquals(5, active.effectiveSeconds());
        assertEquals(100, active.minecraftTicks());

        var excludedMode = SourceEquipmentSkillRegistry.resolveRespawnCountdown(
                75008, 100, 100, 7, false);
        assertTrue(!excludedMode.reductionApplied());
        assertEquals(140, excludedMode.minecraftTicks());

        var versionUnmatched = SourceEquipmentSkillRegistry.resolveRespawnCountdown(
                75013, 100, 100, 7, true);
        assertTrue(!versionUnmatched.reductionApplied());
        assertEquals(140, versionUnmatched.minecraftTicks());
    }

    @Test
    void sniperManualUsesExactDirectionModesAndScopedReloadRates() {
        var profile = SourceEquipmentSkillRegistry.getProfile(75014);
        assertNotNull(profile);
        assertTrue(profile.runtimeSupported());
        assertEquals(6, profile.activationTypeRaw());
        assertEquals(1, profile.featureRaw());

        var ordinaryFront = SourceEquipmentSkillRegistry.resolveSniperManualPacketDamage(
                0, 100, 100, 2000, false, true, SourceShieldHitResolver.CLASS_1);
        assertEquals(0, ordinaryFront.modeRaw());
        assertEquals(2000, ordinaryFront.packetDamageAfter());

        var ordinaryBack = SourceEquipmentSkillRegistry.resolveSniperManualPacketDamage(
                0, 100, 100, 2000, false, true, SourceShieldHitResolver.CLASS_2);
        assertEquals(2, ordinaryBack.modeRaw());
        assertEquals(2.0f, ordinaryBack.multiplier());
        assertEquals(4000, ordinaryBack.packetDamageAfter());

        var manualFront = SourceEquipmentSkillRegistry.resolveSniperManualPacketDamage(
                75014, 100, 100, 2000, true, true, SourceShieldHitResolver.CLASS_1);
        assertTrue(manualFront.featureActive());
        assertEquals(1, manualFront.modeRaw());
        assertEquals(1.5f, manualFront.multiplier());
        assertEquals(3000, manualFront.packetDamageAfter());

        var manualBack = SourceEquipmentSkillRegistry.resolveSniperManualPacketDamage(
                75014, 100, 100, 2000, true, true, SourceShieldHitResolver.CLASS_2);
        assertEquals(3, manualBack.modeRaw());
        assertEquals(2.5f, manualBack.multiplier());
        assertEquals(5000, manualBack.packetDamageAfter());

        var vanillaAdaptation = SourceEquipmentSkillRegistry.resolveSniperManualPacketDamage(
                75014, 100, 100, 2000, true, false, 0);
        assertEquals(1, vanillaAdaptation.modeRaw());
        assertEquals(3000, vanillaAdaptation.packetDamageAfter());

        assertEquals(1.0f, SourceEquipmentSkillRegistry.resolveSniperReloadRate(
                75014, 100, 100, false, true, true).multiplier());
        assertEquals(1.1f, SourceEquipmentSkillRegistry.resolveSniperReloadRate(
                0, 100, 100, true, true, true).multiplier());
        var featureReload = SourceEquipmentSkillRegistry.resolveSniperReloadRate(
                75014, 100, 100, true, true, true);
        assertTrue(featureReload.featureActive());
        assertEquals(1.2f, featureReload.multiplier());
    }
}
