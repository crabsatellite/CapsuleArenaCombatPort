package dev.capsulearena.combat;

import com.google.gson.JsonParser;
import dev.capsulearena.movement.SourceMovementProfile;
import dev.capsulearena.vfx.SourceWeaponVisibility;
import dev.capsulearena.vfx.SourceWeaponVisibilityState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SourceCombatMechanicsTest {

    private static final String SAMPLE_JSON = """
            {
              "schemaVersion": 1,
              "beamMantles": [
                {
                  "groupId": "mantle-group-a",
                  "unitIds": ["90001", "90002"],
                  "maxPoolRaw": 5000,
                  "cloakNodes": ["Cloak_L1", "Cloak_R1", "Cloak_C"]
                }
              ],
              "hpFormLocks": [
                {
                  "normalFormUnitId": "90010",
                  "lowHpFormUnitId": "90011",
                  "returnFormUnitId": "90010",
                  "thresholdPercent": 30
                }
              ],
              "skillWeaponScales": [
                {
                  "unitId": "90021",
                  "skillId": 99001,
                  "slotIndex": 1,
                  "weaponId": 88001,
                  "minHpPercent": 0,
                  "bonusDamageRaw": 180,
                  "bonusAmmo": 1
                }
              ]
            }
            """;

    @Test
    void parsesValidTableAndRejectsOverlappingMantles() {
        var table = SourceCombatMechanics.parse(JsonParser.parseString(SAMPLE_JSON).getAsJsonObject());
        var mantleA = table.beamMantlesByUnit().get("90001");
        var mantleB = table.beamMantlesByUnit().get("90002");
        assertNotNull(mantleA);
        assertSame(mantleA, mantleB);
        assertEquals(200.0f, mantleA.maxPoolMc(), 0.001f);

        String duplicateJson = """
                {
                  "schemaVersion": 1,
                  "beamMantles": [
                    { "groupId": "g1", "unitIds": ["90001"], "maxPoolRaw": 1000, "cloakNodes": ["N1"] },
                    { "groupId": "g2", "unitIds": ["90001"], "maxPoolRaw": 1000, "cloakNodes": ["N2"] }
                  ]
                }
                """;
        assertThrows(IllegalStateException.class,
                () -> SourceCombatMechanics.parse(JsonParser.parseString(duplicateJson).getAsJsonObject()));
    }

    @Test
    void beamMantleAbsorbsBeamRangeTypesTwoThreeFourAndBypassesPhysical() {
        assertTrue(SourceCombatMechanics.isBeamAttack(WeaponHitType.BEAM_ENERGY, 2));
        assertTrue(SourceCombatMechanics.isBeamAttack(WeaponHitType.BEAM_ENERGY, 3));
        assertTrue(SourceCombatMechanics.isBeamAttack(WeaponHitType.BEAM_ENERGY, 4));
        assertFalse(SourceCombatMechanics.isBeamAttack(WeaponHitType.BEAM_ENERGY, 1));
        assertFalse(SourceCombatMechanics.isBeamAttack(WeaponHitType.PROJECTILE_PHYSICAL, 2));
        assertFalse(SourceCombatMechanics.isBeamAttack(WeaponHitType.MELEE_PHYSICAL, 2));

        // Physical bypasses mantle completely
        var physical = SourceCombatMechanics.absorbBeamDamage(200.0f, 30.0f, WeaponHitType.PROJECTILE_PHYSICAL, 2);
        assertEquals(200.0f, physical.poolRemainingMc(), 0.001f);
        assertEquals(30.0f, physical.overflowDamageMc(), 0.001f);
        assertFalse(physical.depleted());

        // Partial beam absorb (150 MC out of 200 MC)
        var step1 = SourceCombatMechanics.absorbBeamDamage(200.0f, 150.0f, WeaponHitType.BEAM_ENERGY, 2);
        assertEquals(50.0f, step1.poolRemainingMc(), 0.001f);
        assertEquals(0.0f, step1.overflowDamageMc(), 0.001f);
        assertEquals(150.0f, step1.absorbedMc(), 0.001f);
        assertFalse(step1.depleted());

        // Deplete remaining 50 MC with 80 MC incoming beam -> 30 MC overflow
        var step2 = SourceCombatMechanics.absorbBeamDamage(step1.poolRemainingMc(), 80.0f, WeaponHitType.BEAM_ENERGY, 3);
        assertEquals(0.0f, step2.poolRemainingMc(), 0.001f);
        assertEquals(30.0f, step2.overflowDamageMc(), 0.001f);
        assertEquals(50.0f, step2.absorbedMc(), 0.001f);
        assertTrue(step2.depleted());
    }

    @Test
    void visibilityStateKeepsBeamCloakNodesHiddenAcrossSlotSwitchesAndRestores() {
        var nodes = List.of(
                new SourceWeaponVisibility.Node("Root", -1),
                new SourceWeaponVisibility.Node("Cloak_L1", 0),
                new SourceWeaponVisibility.Node("Cloak_R1", 0),
                new SourceWeaponVisibility.Node("Cloak_C", 0));
        var state = new SourceWeaponVisibilityState(nodes);
        List<String> cloaks = List.of("Cloak_L1", "Cloak_R1", "Cloak_C");

        assertTrue(state.updateBeamMantle(cloaks, true));
        assertFalse(state.snapshot().nodeVisible(1));
        assertFalse(state.snapshot().nodeVisible(2));
        assertFalse(state.snapshot().nodeVisible(3));

        // Slot update should keep cloak nodes hidden while depleted
        var mask = state.update("90001", 1, 5, 5, List.of(), false);
        assertFalse(mask.nodeVisible(1));
        assertFalse(mask.nodeVisible(2));
        assertFalse(mask.nodeVisible(3));

        // Respawn restore reveals cloak nodes
        assertTrue(state.updateBeamMantle(cloaks, false));
        assertTrue(state.snapshot().nodeVisible(1));
        assertTrue(state.snapshot().nodeVisible(2));
        assertTrue(state.snapshot().nodeVisible(3));
    }

    @Test
    void hpFormLockLatchesStaysLockedAfterHealBlocksEntryAndReturnsToNormal() {
        var rule = SourceCombatMechanics.parse(JsonParser.parseString(SAMPLE_JSON).getAsJsonObject())
                .hpFormLocksByUnit().get("90010");
        assertNotNull(rule);

        assertFalse(SourceCombatMechanics.shouldLatch(false, 301, 1000, rule.thresholdPercent()));
        assertTrue(SourceCombatMechanics.shouldLatch(false, 300, 1000, rule.thresholdPercent()));
        // Healing back above 30% in same life remains latched
        assertTrue(SourceCombatMechanics.shouldLatch(true, 950, 1000, rule.thresholdPercent()));

        assertTrue(SourceCombatMechanics.blocksTransitionTo(rule, true, "90011"));
        assertFalse(SourceCombatMechanics.blocksTransitionTo(rule, false, "90011"));
        assertEquals("90010", SourceCombatMechanics.desiredAutoReturnTarget(rule, true, "90011"));
        assertNull(SourceCombatMechanics.desiredAutoReturnTarget(rule, true, "90010"));
        assertNull(SourceCombatMechanics.desiredAutoReturnTarget(rule, false, "90011"));
    }

    @Test
    void skillWeaponScaleActiveAndDynamicAmmoPreservesExpendedAndEmptyReload() {
        var table = SourceCombatMechanics.parse(JsonParser.parseString(SAMPLE_JSON).getAsJsonObject());
        var rule = table.skillWeaponScalesByKey().get(new SourceCombatMechanics.ScaleKey("90021", 1, 88001));
        assertNotNull(rule);
        assertTrue(SourceCombatMechanics.isSkillWeaponScaleActive(rule, "90021", Set.of(99001), 500, 1000));
        assertFalse(SourceCombatMechanics.isSkillWeaponScaleActive(rule, "90021", Set.of(), 500, 1000));

        // Full 4/4 -> 5/5 -> revert 4/4
        WeaponSlot slot = new WeaponSlot(WeaponType.RANGE, WeaponRank.A, 48.0f, 30.0f,
                4, 10, 1, Map.of("range_fire", "0300"), null, null, null, 30);
        assertTrue(slot.applyDynamicBonusAmmo(1));
        assertEquals(5, slot.getAmmoMax());
        assertEquals(5, slot.getAmmoCurrent());

        // Consume 2 rounds -> 3/5 -> revert -> 2/4
        slot.consumeAmmo();
        slot.consumeAmmo();
        assertEquals(3, slot.getAmmoCurrent());
        assertTrue(slot.applyDynamicBonusAmmo(0));
        assertEquals(4, slot.getAmmoMax());
        assertEquals(2, slot.getAmmoCurrent());

        // Re-apply +1 on 2/4 -> 3/5
        assertTrue(slot.applyDynamicBonusAmmo(1));
        assertEquals(3, slot.getAmmoCurrent());

        // Drain to 0/5 and tick reload slightly (without EMPTY_MAGAZINE override; verify count stays 0 on default PER_ROUND at threshold edge)
        slot.consumeAmmo();
        slot.consumeAmmo();
        slot.consumeAmmo();
        assertEquals(0, slot.getAmmoCurrent());
        slot.applyDynamicBonusAmmo(0);
        assertEquals(0, slot.getAmmoCurrent());
    }

    @Test
    void movementProfileAcceptsUint8RawLevelsAboveTableDomainAndRejectsZeroOrOverflow() {
        var profile104 = new SourceMovementProfile(
                1, 14, 1, 104, 46, 73,
                250, 340, 310, 1.0f,
                200, 150, 1000,
                1.0f, 100.0f, 50.0f, 10.0f, 120.0f,
                0.2f, 0.4f, 0.3f,
                1000.0f, 200.0f, 150.0f,
                "adapter-v2", "test");
        assertEquals(104, profile104.dashLevelRaw());

        var profile255 = new SourceMovementProfile(
                1, 255, 1, 255, 255, 255,
                250, 340, 310, 1.0f,
                200, 150, 1000,
                1.0f, 100.0f, 50.0f, 10.0f, 120.0f,
                0.2f, 0.4f, 0.3f,
                1000.0f, 200.0f, 150.0f,
                "adapter-v2", "test");
        assertEquals(255, profile255.dashLevelRaw());

        assertThrows(IllegalArgumentException.class, () -> new SourceMovementProfile(
                1, 14, 1, 0, 46, 73,
                250, 340, 310, 1.0f,
                200, 150, 1000,
                1.0f, 100.0f, 50.0f, 10.0f, 120.0f,
                0.2f, 0.4f, 0.3f,
                1000.0f, 200.0f, 150.0f,
                "adapter-v2", "test"));
        assertThrows(IllegalArgumentException.class, () -> new SourceMovementProfile(
                1, 14, 1, 256, 46, 73,
                250, 340, 310, 1.0f,
                200, 150, 1000,
                1.0f, 100.0f, 50.0f, 10.0f, 120.0f,
                0.2f, 0.4f, 0.3f,
                1000.0f, 200.0f, 150.0f,
                "adapter-v2", "test"));
    }

    @Test
    void routedTimingParsesWithoutChangeMaAndWithoutChangeMsSymmetrically() {
        var maOnly = SourceTransformActionTimeline.parseRoutedJsonForTest("""
                {
                  "schemaVersion": 1,
                  "profiles": [],
                  "withoutChangeMa": [
                    { "source": "90001", "target": "90002", "model": "model_b" }
                  ]
                }
                """);
        assertTrue(SourceTransformActionTimeline.matchesMissingAction(
                maOnly, "90001", "90002", 0, "change_ma", "model_b", Map.of()));
        assertFalse(SourceTransformActionTimeline.matchesMissingAction(
                maOnly, "90002", "90001", 1, "change_ms", "model_b", Map.of()));

        var both = SourceTransformActionTimeline.parseRoutedJsonForTest("""
                {
                  "schemaVersion": 1,
                  "profiles": [],
                  "withoutChangeMa": [
                    { "source": "90001", "target": "90002", "model": "model_b" }
                  ],
                  "withoutChangeMs": [
                    { "source": "90002", "target": "90001", "model": "model_b" }
                  ]
                }
                """);
        assertTrue(SourceTransformActionTimeline.matchesMissingAction(
                both, "90002", "90001", 1, "change_ms", "model_b", Map.of("change_ma", "x")));
        assertFalse(SourceTransformActionTimeline.matchesMissingAction(
                both, "90002", "90001", 1, "change_ms", "model_b", Map.of("change_ms", "anim_ms")));
        assertFalse(SourceTransformActionTimeline.matchesMissingAction(
                both, "90002", "90001", 1, "change_ms", "other_model", Map.of()));

        String conflictingMs = """
                {
                  "schemaVersion": 1,
                  "profiles": [
                    {
                      "source": "90002",
                      "target": "90001",
                      "bank": 1,
                      "carrier": "90002",
                      "model": "model_b",
                      "action": "change_ms",
                      "animation": "anim_ms",
                      "frames": 10,
                      "commitBeforeAnimation": false,
                      "controls": []
                    }
                  ],
                  "withoutChangeMs": [
                    { "source": "90002", "target": "90001", "model": "model_b" }
                  ]
                }
                """;
        assertThrows(IllegalStateException.class,
                () -> SourceTransformActionTimeline.parseRoutedJsonForTest(conflictingMs));
    }

    @Test
    void unitEntityEntityDataAccessorsLeaveHeadroomForMultiModPacks() throws Exception {
        String source = java.nio.file.Files.readString(
                java.nio.file.Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        var matcher = java.util.regex.Pattern.compile("SynchedEntityData\\.defineId\\(UnitEntity\\.class")
                .matcher(source);
        long accessorCount = 0;
        while (matcher.find()) {
            accessorCount++;
        }
        assertTrue(accessorCount > 0 && accessorCount <= 205,
                "UnitEntity EntityDataAccessor count must leave multi-mod headroom under 254: " + accessorCount);
    }
}
