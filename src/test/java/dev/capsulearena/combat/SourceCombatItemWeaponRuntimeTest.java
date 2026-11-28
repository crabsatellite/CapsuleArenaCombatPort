package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceCombatItemWeaponRuntimeTest {
    @Test
    void weapon48017PressureUsesLiteralRangeDamageAndDefersVictimPromotion() {
        var weapon = SourceCombatItemRegistry.getUseWeapon(48017);
        assertEquals(10.0f, SourceCombatItemWeaponRuntime.rangeBlocks(weapon), 0.00001f);

        var ordinary = SourceCombatItemWeaponRuntime.resolvePacketDamage(
                weapon, 41, false);
        assertEquals(900, ordinary.packetDamageAfter());
        assertEquals(0x3F667AE6,
                Float.floatToRawIntBits(ordinary.appliedScalar()));
        assertFalse(ordinary.maximized());

        var maximized = SourceCombatItemWeaponRuntime.resolvePacketDamage(
                weapon, 41, true);
        assertEquals(1_149, maximized.packetDamageAfter());
        assertEquals(0x3F933333,
                Float.floatToRawIntBits(maximized.appliedScalar()));
        assertTrue(maximized.maximized());

        SourceHitReactionProfile reaction =
                SourceCombatItemWeaponRuntime.freshTargetReaction(weapon, "");
        assertEquals(48017, reaction.sourceWeaponId());
        assertEquals(WeaponHitType.SPECIAL_OR_STATUS, reaction.hitType());
        assertEquals(2_000, reaction.stunAppliedRaw());
        assertEquals(SourceUnitHurtState.NORMAL, reaction.unitHurtState(),
                "the item request carries stun; shared server admission owns state-2 promotion");
        assertTrue(reaction.sourceFinalCombo());
    }
}
