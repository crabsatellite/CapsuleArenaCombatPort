package dev.capsulearena.combat;

import dev.capsulearena.hud.ArenaBattleHudState;
import dev.capsulearena.movement.OrdinaryJumpDisplaySnapshot;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SourceWave0151RegressionTest {

    @Test
    void meleeHitScanContractPreservesThreeSubstepSamples() throws Exception {
        String collision = Files.readString(Path.of("src/main/java/dev/capsulearena/combat/SourceMeleeCollision.java"));
        assertTrue(collision.contains("new ArrayList<>(SOURCE_SAMPLES_PER_MINECRAFT_TICK)"));
        assertTrue(collision.contains("for (int sample = 1; sample <= SOURCE_SAMPLES_PER_MINECRAFT_TICK; sample++)"));
    }

    @Test
    void unavailableOrdinaryJumpDisplaySnapshotIsSingleton() {
        OrdinaryJumpDisplaySnapshot first = OrdinaryJumpDisplaySnapshot.unavailable();
        OrdinaryJumpDisplaySnapshot second = OrdinaryJumpDisplaySnapshot.unavailable();
        assertSame(first, second);
        assertFalse(first.available());
    }

    @Test
    void chargeShotPreservesStageAcrossPendingOrdinaryRangeRelease() {
        SourceChargeShot chargeShot = new SourceChargeShot();
        var charge = new SourceChargeWeapons.Charge(28586, 3666121, List.of(
                new SourceChargeWeapons.Stage(3666121, 2, 0,
                        SourceChargeWeapons.Effect.NONE, SourceChargeWeapons.Effect.NONE, 3666122),
                new SourceChargeWeapons.Stage(3666122, 0, 3668391,
                        SourceChargeWeapons.Effect.NONE, SourceChargeWeapons.Effect.NONE, 0)
        ));
        for (int i = 0; i < SourceChargeShot.CHARGE_HELD_UPDATES + 3; i++) {
            var in = chargeShot.sample(true);
            chargeShot.charge(in.chargeHeld(), charge, true);
        }
        assertEquals(1, chargeShot.stage());

        var release = chargeShot.sample(false);
        assertTrue(release.releaseCommand());
        chargeShot.setPendingRelease(true);

        var immediateRepress = chargeShot.sample(true);
        assertFalse(immediateRepress.chargeHeld());
        assertEquals(1, chargeShot.stage(), "pending ordinary range release must preserve charge stage across substeps");

        assertEquals(1, chargeShot.rangeInit(true));
        chargeShot.rangeExit();
        assertEquals(0, chargeShot.stage());
    }

    @Test
    void unitEntityMovementCollisionStepAndUnpilotedFallContracts() throws Exception {
        String unit = Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(unit.contains("SOURCE_STEP_HEIGHT_BLOCKS = 1.5"));
        assertTrue(unit.contains("sweepRushSceneBodies(before, movement)"));
        assertTrue(unit.contains("isServerUnpilotedFallActive()"));
        assertTrue(unit.contains("sourceWeaponBanks.size() <= 1"));
        assertTrue(unit.contains("isClientMovingShotWeapon()"));
        assertTrue(unit.contains("double dotNorm = outward.dot(horizDisp.normalize())"));

        String mechVfx = Files.readString(Path.of("src/main/java/dev/capsulearena/client/MechVfx.java"));
        assertTrue(mechVfx.contains("SOURCE_DIVE_EFFECT_ROTATION = new Vec3(90.0, 0.0, 0.0)"));
        assertTrue(mechVfx.contains("resolveRootNodeOrFallback("));
        assertTrue(mechVfx.contains("isLocallyPredictedObsAction("));
    }

    @Test
    void attackFsmAndHudRenderersPreserveComboPredictionAndAvoidGlGetStalls() throws Exception {
        String fsm = Files.readString(Path.of("src/main/java/dev/capsulearena/combat/AttackFSM.java"));
        assertTrue(fsm.contains("pendingMeleeComboCommandSlot == activeSlot"));
        assertTrue(fsm.contains("isMeleeComboCancelWindowOpen()"));

        String renderer = Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("predictLocalChargeRelease(UnitEntity entity, int slot)"));
        assertTrue(renderer.contains("syncedState == AttackState.MELEE_ATTACK"));
        assertTrue(renderer.contains("predictedExactAction ? animState.prediction.fallbackSlot().getId()"));
        assertTrue(renderer.contains("isLocallyPredictedObsAction(UnitEntity actor, String modelId, ObsAnimationData action)"));

        String[] hudFiles = {
                "src/main/java/dev/capsulearena/client/hud/ArenaBattleHudRenderer.java",
                "src/main/java/dev/capsulearena/client/hud/ArenaGridHudRenderer.java",
                "src/main/java/dev/capsulearena/client/hud/ArenaHitWordRenderer.java",
                "src/main/java/dev/capsulearena/client/hud/ArenaLeaderMarkerRenderer.java",
                "src/main/java/dev/capsulearena/client/hud/ArenaPersonaHudRenderer.java",
                "src/main/java/dev/capsulearena/client/hud/ArenaTagHudRenderer.java",
                "src/main/java/dev/capsulearena/client/hud/ArenaTargetReticleRenderer.java",
                "src/main/java/dev/capsulearena/client/hud/ArenaUnitHealthRenderer.java"
        };
        for (String hud : hudFiles) {
            String text = Files.readString(Path.of(hud));
            assertFalse(text.contains("glGet"), hud + " must not execute synchronous glGet readbacks");
            assertFalse(text.contains("glIsEnabled"), hud + " must not execute synchronous glIsEnabled readbacks");
        }
    }

    @Test
    void personaHudAmmoCopyIgnoresCombatItemSlotFour() throws Exception {
        String personaRenderer = Files.readString(Path.of("src/main/java/dev/capsulearena/client/hud/ArenaPersonaHudRenderer.java"));
        assertTrue(personaRenderer.contains("WeaponState.copyPrimarySlotAmmo("));

        int[] current = new int[4];
        int[] max = new int[4];
        ArenaBattleHudState.WeaponState.copyPrimarySlotAmmo(List.of(
                new ArenaBattleHudState.WeaponState(0, true, 101, "", "", 1, 1, 0, 0, 1.0f),
                new ArenaBattleHudState.WeaponState(1, true, 102, "", "", 7, 10, 0, 0, 0.7f),
                new ArenaBattleHudState.WeaponState(2, true, 103, "", "", 3, 6, 0, 0, 0.5f),
                new ArenaBattleHudState.WeaponState(3, true, 104, "", "", 1, 1, 0, 0, 1.0f),
                new ArenaBattleHudState.WeaponState(SourceCombatItemRegistry.ITEM_ACTION_SLOT, true, 999, "", "", 5000, 10000, 0, 0, 0.5f)
        ), current, max);
        assertArrayEquals(new int[]{1, 7, 3, 1}, current);
        assertArrayEquals(new int[]{1, 10, 6, 1}, max);
    }
}
