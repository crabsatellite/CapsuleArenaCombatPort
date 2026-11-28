package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SourceCustomMovementSkillRegistryTest {
    @Test
    void rawRangeDefinitionsPreserveDistinctNativeOverflowPaths() {
        var medium = new SourceCustomMovementSkillRegistry.RawOptionDefinition(
                3663014,
                SourceCustomMovementSkillRegistry.RawRuntimeKey
                        .MEDIUM_RANGE_ATTACK_RANGE_ADD_RAW,
                "CUnit+0xCA0", 0, 0, 0, -1000, 1000,
                "original client 0x0041187C", "signedInt32AddWrap", true);
        var longRange = new SourceCustomMovementSkillRegistry.RawOptionDefinition(
                3663015,
                SourceCustomMovementSkillRegistry.RawRuntimeKey
                        .LONG_RANGE_ATTACK_RANGE_ADD_RAW,
                "CUnit+0xCA4", 0, 0, 0, -1000, 1000,
                "original client 0x004118B9", "float32AddThenCvttss2si", true);
        assertEquals(-1000, medium.apply(Integer.MAX_VALUE, 1));
        assertEquals(-1000, longRange.apply(Integer.MAX_VALUE, 0));
    }

    @Test
    void bundledCurrentClientProfilesLoadWithLiteralOptionValues() {
        assertEquals(544, SourceCustomMovementSkillRegistry.getSkillIds().size());
        var mca = SourceCustomMovementSkillRegistry.getProfile(30187);
        assertNotNull(mca);
        assertEquals(3663053, mca.options().getFirst().optionId());
        assertEquals(90, mca.options().getFirst().rawValue());
        assertEquals(90.0f, mca.options().getFirst().dispatcherDelta(), 0.00001f);
        var stealth = SourceCustomMovementSkillRegistry.getProfile(30066);
        assertNotNull(stealth);
        assertEquals(3663063, stealth.options().getFirst().optionId());
        assertEquals(0, stealth.options().getFirst().auxiliaryValuesRaw().getFirst());
    }

    @Test
    void emptyAndExplicitLoadoutsApplySourceOrderAndPerOptionClamp() {
        var empty = SourceCustomMovementSkillRegistry.resolve(List.of());
        assertEquals(1.0f, empty.jumpScale(), 0.00001f);
        assertEquals(0.0f, empty.animationRateBonus(), 0.00001f);
        assertEquals(1.0f, empty.quickStepScale(), 0.00001f);
        assertEquals(1.0f, empty.gravityScale(), 0.00001f);
        assertEquals(1.0f, empty.diveAccelerationScale(), 0.00001f);
        assertEquals(1.0f, empty.meleeSphereRadiusMultiplier(), 0.00001f);
        assertEquals(0.0f, empty.sightRangeAdditionRaw(), 0.00001f);
        assertEquals(false, empty.stealthIdleEnabled());
        assertEquals(0, empty.stealthIdleThresholdSourceUpdates());
        assertEquals(1.0f, empty.closeRangePlaybackMultiplier(), 0.00001f);
        assertEquals(1.0f, empty.mediumRangePlaybackMultiplier(), 0.00001f);
        assertEquals(1.0f, empty.longRangePlaybackMultiplier(), 0.00001f);
        assertEquals(0, empty.mediumRangeProjectileSpeedAddRaw());
        assertEquals(0, empty.longRangeProjectileSpeedAddRaw());
        assertEquals(0, empty.mediumRangeAttackRangeAddRaw());
        assertEquals(0, empty.longRangeAttackRangeAddRaw());
        assertEquals(0, empty.targetRangeType3BonusRaw());
        assertEquals(0, empty.unitSpCase3BonusRaw());
        assertEquals(true, empty.shieldRoutingInputsResolved());
        assertEquals(true, empty.unitSpSourceConsumerResolved());
        assertEquals(true, empty.unitSpRuntimeConsumed());

        var mixed = SourceCustomMovementSkillRegistry.resolve(List.of(30187, 30413));
        assertEquals(1.06f, mixed.jumpScale(), 0.00001f);
        assertEquals(90.0f, mixed.animationRateBonus(), 0.00001f);
        assertEquals(1.06f, mixed.quickStepScale(), 0.00001f);
        assertEquals(1.0f, mixed.gravityScale(), 0.00001f);
        assertEquals(1.0f, mixed.diveAccelerationScale(), 0.00001f);
        assertEquals(-100, mixed.targetRangeType3BonusRaw());
        assertEquals(true, mixed.shieldRoutingInputsResolved());
        assertEquals(true, mixed.unitSpSourceConsumerResolved());

        var stealth = SourceCustomMovementSkillRegistry.resolve(List.of(30066));
        assertEquals(true, stealth.stealthIdleEnabled());
        assertEquals(0, stealth.stealthIdleThresholdSourceUpdates());

        var meleeVolume = SourceCustomMovementSkillRegistry.resolve(List.of(30206));
        assertEquals(1.035f, meleeVolume.meleeSphereRadiusMultiplier(), 0.00001f);
        assertEquals(3663030,
                SourceCustomMovementSkillRegistry.getProfile(30206)
                        .options().getFirst().optionId());

        var sight = SourceCustomMovementSkillRegistry.resolve(List.of(30475));
        assertEquals(400.0f, sight.sightRangeAdditionRaw(), 0.00001f);
        assertEquals(3663075,
                SourceCustomMovementSkillRegistry.getProfile(30475)
                        .options().getFirst().optionId());

        var dive = SourceCustomMovementSkillRegistry.resolve(List.of(30021));
        assertEquals(1.01f, dive.diveAccelerationScale(), 0.00001f);
        assertEquals(3663047,
                SourceCustomMovementSkillRegistry.getProfile(30021)
                        .options().getFirst().optionId());

        var combatOptions = SourceCustomMovementSkillRegistry.resolve(
                List.of(30393, 30439, 30463));
        assertEquals(240, combatOptions.targetRangeType3BonusRaw());
        assertEquals(400, combatOptions.unitSpCase3BonusRaw());
        assertEquals(true, combatOptions.unitSpSourceConsumerResolved());
        assertEquals(true, combatOptions.unitSpRuntimeConsumed());

        var customAttack = SourceCustomMovementSkillRegistry.resolve(
                List.of(30329, 30330, 30533, 30534));
        assertEquals(1.05f, customAttack.mediumRangePlaybackMultiplier(), 0.00001f);
        assertEquals(1.05f, customAttack.longRangePlaybackMultiplier(), 0.00001f);
        assertEquals(60, customAttack.mediumRangeProjectileSpeedAddRaw());
        assertEquals(60, customAttack.longRangeProjectileSpeedAddRaw());
        assertEquals(3663019,
                SourceCustomMovementSkillRegistry.getProfile(30329)
                        .projectileSpeedOptions().getFirst().optionId());
        assertEquals(3663017,
                SourceCustomMovementSkillRegistry.getProfile(30533)
                        .attackPlaybackOptions().getFirst().optionId());

        var customRange = SourceCustomMovementSkillRegistry.resolve(
                List.of(30370, 30455));
        assertEquals(60, customRange.mediumRangeAttackRangeAddRaw());
        assertEquals(740, customRange.longRangeAttackRangeAddRaw());
        assertEquals(List.of(3663014, 3663015),
                SourceCustomMovementSkillRegistry.getProfile(30370)
                        .attackRangeOptions().stream()
                        .map(SourceCustomMovementSkillRegistry.RawSkillOption::optionId)
                        .toList());

        var positiveThenNegative = SourceCustomMovementSkillRegistry.resolve(
                List.of(30454, 30470, 30486, 30502, 30304));
        var negativeThenPositive = SourceCustomMovementSkillRegistry.resolve(
                List.of(30304, 30454, 30470, 30486, 30502));
        assertEquals(940, positiveThenNegative.mediumRangeAttackRangeAddRaw());
        assertEquals(1000, negativeThenPositive.mediumRangeAttackRangeAddRaw());

        var clamped = SourceCustomMovementSkillRegistry.resolve(
                List.of(30397, 30405, 30413, 30426, 30429));
        assertEquals(1.3f, clamped.jumpScale(), 0.00001f);
    }

    @Test
    void serializedCarrierRejectsUnknownDuplicateAndBlankEntries() {
        assertEquals(List.of(30187, 30413),
                SourceCustomMovementSkillRegistry.parseLoadout("30187,30413"));
        assertEquals("30187,30413",
                SourceCustomMovementSkillRegistry.serialize(List.of(30187, 30413)));
        assertThrows(IllegalArgumentException.class,
                () -> SourceCustomMovementSkillRegistry.parseLoadout("30187,30187"));
        assertThrows(IllegalArgumentException.class,
                () -> SourceCustomMovementSkillRegistry.parseLoadout("999999"));
        assertThrows(IllegalArgumentException.class,
                () -> SourceCustomMovementSkillRegistry.parseLoadout("30187,"));
    }
}
