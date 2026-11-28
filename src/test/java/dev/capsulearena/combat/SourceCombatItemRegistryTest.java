package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceCombatItemRegistryTest {
    @Test
    void splitChildHasItsOwnAuthenticatedMaterialInsteadOfBorrowingParentOrUnit() {
        var parent = SourceCombatItemRegistry.getUseWeapon(48019);
        var child = SourceCombatItemRegistry.getUseWeapon(48020);
        assertNotNull(parent);
        assertNotNull(child);
        assertEquals(48020, parent.projectileSubWeapon().weaponId());
        assertEquals(2, child.rangeTypeRaw());
        assertEquals(2, child.hitTypeRaw());
        assertEquals(0, child.pierce());
        assertEquals(10_000, child.damageRaw());
        assertEquals(WeaponDeliveryKind.HOMING_MISSILE, child.clientProjectile().deliveryKind());
    }

    @Test
    void currentClientRegistryPreservesAllFortyThreeItems() {
        assertEquals(43, SourceCombatItemRegistry.ids().size());
        var item = SourceCombatItemRegistry.get(51024);
        assertNotNull(item);
        assertEquals(10_000, item.spDeltaRaw());
        assertEquals(0, item.featureRaw());
        assertEquals(48024, item.useWeaponId());
        assertEquals("sdrs\\0198.zsd", item.soundPath());
        assertEquals("Fxrs\\0305.zfx", item.appliedEffectPath());
        assertTrue(item.sourceSpDeltaConsumed());
        var feature24Sp = SourceCombatItemRegistry.get(51012);
        assertNotNull(feature24Sp);
        assertEquals(24, feature24Sp.featureRaw());
        assertEquals(0, feature24Sp.durationSourceUpdates());
        assertEquals(30_000, feature24Sp.spDeltaRaw());
        assertTrue(feature24Sp.sourceSpDeltaConsumed());
        var timedDiagnostic = SourceCombatItemRegistry.get(51042);
        assertNotNull(timedDiagnostic);
        assertTrue(!timedDiagnostic.sourceSpDeltaConsumed());
        assertTrue(timedDiagnostic.sourceScalarStatusConsumed());
        var reloadAll = SourceCombatItemRegistry.get(51016);
        assertNotNull(reloadAll);
        assertTrue(reloadAll.sourceReloadSupplyConsumed());
        assertTrue(reloadAll.runtimeConsumed());
        var boosterDown = SourceCombatItemRegistry.get(51003);
        assertNotNull(boosterDown);
        assertTrue(boosterDown.sourceBoostZeroConsumed());
        assertEquals(40, boosterDown.durationTicks20());
        var boosterUp = SourceCombatItemRegistry.get(51027);
        assertNotNull(boosterUp);
        assertTrue(boosterUp.sourceBoosterUpConsumed());
        assertEquals(400, boosterUp.durationTicks20());
        assertEquals(1.5f, boosterUp.boostIncreaseRateRaw(), 0.00001f);
        var forceWarp = SourceCombatItemRegistry.get(51001);
        assertNotNull(forceWarp);
        assertTrue(forceWarp.sourceForceWarpConsumed());
        assertEquals(3, forceWarp.useTargetRaw());
        var selfTeleport = SourceCombatItemRegistry.get(51002);
        assertNotNull(selfTeleport);
        assertTrue(selfTeleport.sourceForceWarpConsumed());
        assertEquals(0, selfTeleport.useTargetRaw());
        var guard2 = SourceCombatItemRegistry.get(51017);
        assertNotNull(guard2);
        assertTrue(guard2.sourceNoEffectConsumed());
        assertTrue(guard2.runtimeConsumed());
        assertEquals(0, guard2.durationSourceUpdates());
        assertTrue(guard2.soundPath().isBlank());
        assertTrue(guard2.appliedEffectPath().isBlank());
        var pressureWeapon = SourceCombatItemRegistry.getUseWeapon(48017);
        assertNotNull(pressureWeapon);
        assertEquals(1_000, pressureWeapon.damageRaw());
        assertEquals(400, pressureWeapon.rangeRaw());
        assertEquals(0, pressureWeapon.hitTypeRaw());
        assertEquals(1, pressureWeapon.pierce());
        assertEquals(2_000, pressureWeapon.stunBaseRaw());
        var splitWeapon = SourceCombatItemRegistry.getUseWeapon(48019);
        assertNotNull(splitWeapon);
        assertEquals(10_000, splitWeapon.damageRaw());
        assertEquals(3_500, splitWeapon.rangeRaw());
        assertEquals(40, splitWeapon.speedRateRaw());
        assertEquals(51_025, splitWeapon.specialFeature());
        assertEquals(WeaponDeliveryKind.SPLIT_MISSILE,
                splitWeapon.clientProjectile().deliveryKind());
        assertEquals("mdrs\\2258.mod",
                splitWeapon.clientProjectile().projectileModelPath());
        assertEquals(48_020, splitWeapon.projectileSubWeapon().weaponId());
        assertEquals(WeaponDeliveryKind.HOMING_MISSILE,
                splitWeapon.projectileSubWeapon().deliveryKind());
        assertEquals("txrs\\2953.txr",
                splitWeapon.projectileSubWeapon().projectileTrailTexturePath());
        assertEquals(8, splitWeapon.splitDeployment().launches().size());
        assertEquals(4, splitWeapon.splitDeployment().terminalFallbackLaunchCount());
        assertEquals(100, splitWeapon.splitDeployment().terminalSourceUpdate());
        var scaleUp = SourceCombatItemRegistry.get(51021);
        assertNotNull(scaleUp);
        assertTrue(scaleUp.sourceScalarStatusConsumed());
        assertEquals(30, scaleUp.boostPowerRaw());
        assertEquals(30, scaleUp.defenseRaw());
        assertEquals(1.7f, scaleUp.scaleRaw(), 0.00001f);
        var hiding = SourceCombatItemRegistry.get(51005);
        assertNotNull(hiding);
        assertTrue(hiding.sourceActiveStealthConsumed());
        assertEquals(100, hiding.durationTicks20());
        var flash = SourceCombatItemRegistry.get(51006);
        assertNotNull(flash);
        assertTrue(flash.sourceFlashConsumed());
        assertTrue(flash.runtimeConsumed());
        assertEquals(60, flash.durationTicks20());
        assertEquals("mdrs\\1788.mod", flash.deliveryModelPath());
        assertEquals("sprs\\5650.spr", flash.primaryRoomSpritePath());
        assertEquals("sprs\\5656.spr", flash.secondaryRoomSpritePath());
        assertEquals(48, SourceCombatItemRegistry.statusProfileIds().size());
        var boosterAmplifier = SourceCombatItemRegistry.getStatusProfile(59036);
        assertNotNull(boosterAmplifier);
        assertEquals(420, boosterAmplifier.durationSourceUpdates());
        assertEquals(140, boosterAmplifier.durationTicks20());
        assertEquals(34, boosterAmplifier.featureRaw());
        assertEquals(10, boosterAmplifier.moveLevelDelta());
        assertEquals(2.0f, boosterAmplifier.boostIncreaseRateRaw(), 0.00001f);
        assertTrue(boosterAmplifier.sourceWeaponSpecialFeatureConsumed());
        var hidingUmbrella = SourceCombatItemRegistry.getStatusProfile(59039);
        assertNotNull(hidingUmbrella);
        assertEquals(19, hidingUmbrella.featureRaw());
        assertEquals(10, hidingUmbrella.attackRaw());
        assertEquals(-20, hidingUmbrella.defenseRaw());
        assertTrue(hidingUmbrella.sourceWeaponSpecialFeatureConsumed());
    }

    @Test
    void sourceActionsAndTimebaseStaySeparateFromWeapons() {
        assertEquals(4, SourceCombatItemRegistry.ITEM_ACTION_SLOT);
        assertEquals(18, SourceCombatItemRegistry.PHYSICAL_ITEM_SELECT_ACTION);
        assertEquals(8, SourceCombatItemRegistry.PHYSICAL_ITEM_SHORTCUT_ACTION);
        assertEquals(40, SourceCombatItemRegistry.get(51003).durationTicks20());
        assertTrue(!SourceCombatItemRegistry.get(51001).sourceSpDeltaConsumed());
    }

    @Test void projectileOwnerStealthIsNotZeroRangeUtilityOrVictimStatus() {
        int[] ids={59010,59014,59018,59023};
        int[] updates={360,420,360,420};
        for(int i=0;i<ids.length;i++) {
            var profile=SourceCombatItemRegistry.getStatusProfile(ids[i]);
            assertTrue(profile.sourceProjectileOwnerStealthConsumed());
            assertTrue(profile.sourceActiveStealthConsumed());
            assertFalse(profile.sourceWeaponSpecialFeatureConsumed());
            assertEquals(0,profile.useTargetRaw());
            assertEquals(updates[i],profile.durationSourceUpdates());
            assertEquals(updates[i]/3,profile.durationTicks20());
            assertEquals(0,SourceWeaponContactStatus.admittedVictimStatus(45041,ids[i]));
        }
        assertFalse(SourceCombatItemRegistry.getStatusProfile(59039).sourceProjectileOwnerStealthConsumed());
        assertFalse(SourceCombatItemRegistry.get(51005).sourceProjectileOwnerStealthConsumed());
    }
}
