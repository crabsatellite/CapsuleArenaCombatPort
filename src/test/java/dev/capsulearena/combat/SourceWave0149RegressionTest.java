package dev.capsulearena.combat;

import dev.capsulearena.client.animation.PredictedCombatAnimation;
import dev.capsulearena.client.camera.SourceOrbitCamera;
import dev.capsulearena.data.AnimationSlot;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SourceWave0149RegressionTest {
    @Test
    void movementFsmAndUnitEntityWireAttackB38AndWeaponSelectionStates() throws Exception {
        String movement = Files.readString(Path.of("src/main/java/dev/capsulearena/movement/MovementFSM.java"));
        assertTrue(movement.contains("default int attackB38() { return -1; }"));
        assertTrue(movement.contains("runtimeBridge.attackB38() == 0"));

        String attack = Files.readString(Path.of("src/main/java/dev/capsulearena/combat/AttackFSM.java"));
        assertTrue(attack.contains("currentState == AttackState.LOCK_ON"));
        assertTrue(attack.contains("currentState == AttackState.HURT_FLINCH"));
        assertTrue(attack.contains("boolean charging = runtimeBridge.isSourceCharging(owner);"));

        String unit = Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertTrue(unit.contains("SOURCE_RANGE_MOVEMENT_OPEN = 1 << 6"));
        assertTrue(unit.contains("MELEE_SHEATH_OPEN = 1 << 7"));
        assertTrue(unit.contains("public boolean requestClientMcaRelease(int targetSlot)"));
    }

    @Test
    void chargeShotTapShotSwitchCleanupAndNonChargeClear() {
        SourceChargeShot chargeShot = new SourceChargeShot();
        chargeShot.sample(true);
        var release = chargeShot.sample(false);
        assertTrue(release.releaseCommand(), "sub-50ms press+release must fire Stage 0 release");

        var charge = new SourceChargeWeapons.Charge(28586, 3666121, List.of(
                new SourceChargeWeapons.Stage(3666121, 2, 0,
                        SourceChargeWeapons.Effect.NONE, SourceChargeWeapons.Effect.NONE, 3666122),
                new SourceChargeWeapons.Stage(3666122, 0, 3668391,
                        SourceChargeWeapons.Effect.NONE, SourceChargeWeapons.Effect.NONE, 0)
        ));
        for (int i = 0; i < SourceChargeShot.CHARGE_HELD_UPDATES + 2; i++) {
            var in = chargeShot.sample(true);
            chargeShot.charge(in.chargeHeld(), charge, true);
        }
        assertTrue(chargeShot.charging());
        chargeShot.resetOnWeaponChange();
        assertFalse(chargeShot.charging());
        assertEquals(0, chargeShot.stage());
        var afterSwitchRelease = chargeShot.sample(false);
        assertFalse(afterSwitchRelease.releaseCommand(),
                "switching away during charge must not fire a ghost release shot");
    }

    @Test
    void predictedCombatAnimationTracksExpectedStateFallbackAndRate() {
        PredictedCombatAnimation pred = new PredictedCombatAnimation();
        pred.request("attack_range", 10, 100, 15, AttackState.RANGE_ATTACK, AnimationSlot.ATK02_STAY, 1.35f);
        assertEquals(AttackState.RANGE_ATTACK, pred.expectedState());
        assertEquals(AnimationSlot.ATK02_STAY, pred.fallbackSlot());
        assertEquals(1.35f, pred.playbackRate(), 1.0E-6f);
        assertEquals(PredictedCombatAnimation.Result.PENDING, pred.reconcile(10, "", false, 102));
        assertEquals(PredictedCombatAnimation.Result.CONFIRMED,
                pred.reconcile(11, "attack_range", true, 103));
    }

    @Test
    void orbitCameraExplosionShakeFollowsNative30HzDecayAndDistanceClamp() {
        assertEquals(0.0f, SourceOrbitCamera.explosionShakeScale(3000.0f), 1.0E-6f);
        assertEquals(0.3f, SourceOrbitCamera.explosionShakeScale(1500.0f), 1.0E-6f);
        assertEquals(0.75f, SourceOrbitCamera.explosionShakeScale(200.0f), 1.0E-6f);
        assertEquals(1.0f, SourceOrbitCamera.explosionShakeScale(100.0f), 1.0E-6f);

        SourceOrbitCamera cam = new SourceOrbitCamera(new SourceOrbitCamera.Profile(80.0f, -200.0f, 50.0f), 1.0f);
        assertTrue(cam.triggerExplosionShake(150.0f));
        cam.update(false);
        assertTrue(cam.shakeActive());
        assertTrue(cam.shakeRightRaw() != 0.0f || cam.shakeYRaw() != 0.0f,
                "first shake step must produce non-zero offset");
        cam.update(false);
        assertEquals(0.0f, cam.shakeRightRaw(), 1.0E-6f, "even step zeroes shake offset (30Hz cadence)");
        for (int i = 2; i < SourceOrbitCamera.EXPLOSION_SHAKE_UPDATES + 2; i++) {
            cam.update(false);
        }
        assertFalse(cam.shakeActive(), "shake must end after decaying window");
    }
}
