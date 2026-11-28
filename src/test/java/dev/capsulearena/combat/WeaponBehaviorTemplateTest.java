package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WeaponBehaviorTemplateTest {
    @Test
    void unknownSecondaryTypeStaysFailClosed() {
        WeaponBehaviorTemplate template = WeaponBehaviorTemplate.unresolved(99);
        assertFalse(template.mayShipAsParity());
    }

    @Test
    void attackBranchWeaponTypesMapToSharedFamiliesWithoutClaimingRuntimeParity() {
        for (int raw = 1; raw <= 8; raw++) {
            WeaponBehaviorTemplate template = WeaponBehaviorTemplate.fromSourceWeaponType(raw);
            assertNotEquals(WeaponBehaviorKind.UNRESOLVED, template.kind());
            assertFalse(template.mayShipAsParity());
        }
    }

    @Test
    void runtimeVerifiedTemplateRequiresEveryEvidenceConsumer() {
        assertThrows(IllegalArgumentException.class, () -> new WeaponBehaviorTemplate(
                3,
                WeaponBehaviorKind.BEAM_SHOT,
                "0012.gdt:107 + CUnitAttackFSM",
                "unit10001-beam",
                "",
                "runtime_combat_unit10001_beam_rifle",
                CombatEvidenceStatus.RUNTIME_VERIFIED));
    }
}
