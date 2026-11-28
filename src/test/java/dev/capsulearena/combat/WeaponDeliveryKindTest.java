package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeaponDeliveryKindTest {
    @Test
    void parsesGeneratedDeliveryProfilesWithoutGenericRangeFallback() {
        assertEquals(WeaponDeliveryKind.BEAM, WeaponDeliveryKind.fromId("beam"));
        assertEquals(WeaponDeliveryKind.RAPID_BALLISTIC, WeaponDeliveryKind.fromId("RAPID_BALLISTIC"));
        assertEquals(WeaponDeliveryKind.LINEAR_UNGUIDED_PROJECTILE,
                WeaponDeliveryKind.fromId("linear_unguided_projectile"));
        assertEquals(WeaponDeliveryKind.FUNNEL, WeaponDeliveryKind.fromId("funnel"));
        assertEquals(WeaponDeliveryKind.SPECIAL_MAP_WEAPON,
                WeaponDeliveryKind.fromId("special_map_weapon"));
        assertEquals(WeaponDeliveryKind.HOMING_MISSILE,
                WeaponDeliveryKind.fromId("homing_missile"));
        assertEquals(WeaponDeliveryKind.SCRIPTED_MISSILE,
                WeaponDeliveryKind.fromId("scripted_missile"));
        assertEquals(WeaponDeliveryKind.SPLIT_MISSILE,
                WeaponDeliveryKind.fromId("split_missile"));
        assertEquals(WeaponDeliveryKind.WEAPON_STATUS_FEATURE,
                WeaponDeliveryKind.fromId("weapon_status_feature"));
        assertEquals(WeaponDeliveryKind.WEAPON_ACTION_MOTION,
                WeaponDeliveryKind.fromId("weapon_action_motion"));
        assertEquals(WeaponDeliveryKind.UNRESOLVED, WeaponDeliveryKind.fromId("unknown-family"));
        assertTrue(WeaponDeliveryKind.HOMING_MISSILE.seeksTarget());
        assertFalse(WeaponDeliveryKind.LINEAR_UNGUIDED_PROJECTILE.seeksTarget());
        assertTrue(WeaponDeliveryKind.BOOMERANG_HOMING.seeksTarget());
        assertTrue(WeaponDeliveryKind.CHAIN_ARM.seeksTarget());
        assertFalse(WeaponDeliveryKind.BOOMERANG_HOMING.returnsToOwner());
        assertFalse(WeaponDeliveryKind.CHAIN_ARM.returnsToOwner());
        assertFalse(WeaponDeliveryKind.REMOTE_MELEE.returnsToOwner());
        assertFalse(WeaponDeliveryKind.HOMING_MISSILE.returnsToOwner());
    }
}
