package dev.capsulearena.test;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import dev.capsulearena.CapsuleArena;

/**
 * Client run gate for original runtime scenarios.
 */
public final class ArenaRuntimeTests {
    public static final String ENABLED_PROP = "capsulearena.tests.enabled";
    public static final String FAIL_HARD_PROP = "capsulearena.tests.failHard";
    public static final String AUTO_EXIT_PROP = "capsulearena.tests.autoExit";
    public static final String AUTO_EXIT_ENV = "ARENA_TESTS_AUTO_EXIT";

    private static boolean ran;
    private static int primaryAttackHeldTicks = -1;
    private static boolean autoWorldRequested;
    private static boolean autoWorldReadyLogged;
    private static boolean asyncTransformStarted;
    private static boolean asyncActionCarrierStarted;
    private static boolean asyncSpecialStarted;
    private static boolean asyncSpecialTargetCameraStarted;
    private static boolean asyncCurrentCinematicsStarted;
    private static boolean asyncVfxLifecycleStarted;
    private static boolean asyncEffectClockStarted;
    private static boolean asyncEffectParentStarted;
    private static boolean asyncEffectOpacityStarted;
    private static boolean asyncParticleWarmupStarted;
    private static boolean asyncEffectDetachStarted;
    private static boolean asyncTexturedSwordLightStarted;
    private static boolean asyncSwordLightConstructionStarted;
    private static boolean asyncBoostVfxFramebufferStarted;
    private static boolean asyncMeshParticleStarted;
    private static boolean asyncHudRenderStarted;
    private static boolean asyncMeleeTrackingStarted;
    private static boolean asyncHitReactionStarted;
    private static boolean asyncBeamContinuityStarted;
    private static boolean asyncTerrainDecalStarted;
    private static boolean asyncHomingStarted;
    private static boolean asyncPhysicalProjectileStarted;
    private static boolean asyncAdvancedProjectileStarted;
    private static boolean asyncCombatControlStarted;
    private static boolean asyncWeaponStatusFeatureStarted;
    private static boolean asyncWeaponActionMotionStarted;
    private static boolean asyncCameraStarted;
    private static boolean asyncSniperMatrixStarted;
    private static boolean asyncMouseStarted;
    private static boolean asyncInputLifecycleStarted;
    private static boolean asyncGuardDepletionStarted;
    private static boolean asyncLockOnStarted;
    private static boolean asyncMovementStarted;
    private static boolean asyncFunnelStarted;
    private static boolean asyncRemoteMeleeStarted;
    private static boolean asyncServerRushStarted;
    static final String AUTO_WORLD_NAME = "arena_bare_metal_e2e_v3";

    private ArenaRuntimeTests() {
    }

    public static void runClientTick() {
        if (ran || !isEnabled()) {
            return;
        }
        UnattendedClientTestMode.verifyWindow();
        if (primaryAttackHeldTicks >= 0) {
            Minecraft.getInstance().options.keyAttack.setDown(primaryAttackHeldTicks > 0);
            primaryAttackHeldTicks--;
        }
        if (ArenaMultiplayerPvpClientTest.requested()) {
            // A dedicated server's world: the topology runner connects this client.
            Integer failures = ArenaMultiplayerPvpClientTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (autoLoadRequested() && !liveWorldReady()) {
            requestAutoWorld();
            return;
        }
        if (autoLoadRequested() && !autoWorldReadyLogged) {
            autoWorldReadyLogged = true;
            CapsuleArena.LOGGER.info("[ArenaRuntimeTests] bare-metal E2E world ready with integrated server and local player");
        }
        if (ArenaBareMetalBatchSession.requested()) {
            if (!asyncInputLifecycleStarted) {
                asyncInputLifecycleStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
            }
            Integer failures = ArenaBareMetalBatchSession.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (ArenaTagClientTest.SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))) {
            Integer failures=ArenaTagClientTest.tick();if(failures==null)return;ran=true;complete(failures);return;
        }
        if (ArenaBareMetalFakeFunnelAudioTest.SCENARIO.equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))) {
            if (!asyncSpecialStarted) {
                asyncSpecialStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}",
                        ArenaBareMetalFakeFunnelAudioTest.SCENARIO);
            }
            Integer failures = ArenaBareMetalFakeFunnelAudioTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncMovementOnlyRequested()) {
            if (!asyncMovementStarted) {
                asyncMovementStarted = true;
                ArenaBareMetalMovementTest.resetForScenario(
                        System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""));
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info(
                        "[ArenaRuntimeTests] async scenario={}", System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""));
            }
            Integer failures = ArenaBareMetalMovementTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncFunnelOnlyRequested()) {
            if (!asyncFunnelStarted) {
                asyncFunnelStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario=runtime_input_funnel");
            }
            Integer failures = ArenaBareMetalFunnelTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (ArenaBareMetalWeaponNodesTest.SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))) {
            if (!asyncSpecialStarted) {
                asyncSpecialStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}", ArenaBareMetalWeaponNodesTest.SCENARIO);
            }
            Integer failures = ArenaBareMetalWeaponNodesTest.tick();
            if (failures == null) return;
            ran = true; complete(failures); return;
        }
        if (asyncRemoteMeleeOnlyRequested()) {
            if (!asyncRemoteMeleeStarted) {
                asyncRemoteMeleeStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario=runtime_input_remote_melee");
            }
            Integer failures = ArenaBareMetalRemoteMeleeTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncServerRushOnlyRequested()) {
            if (!asyncServerRushStarted) {
                asyncServerRushStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario=runtime_input_server_rush");
            }
            Integer failures = ArenaBareMetalServerRushTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncTransformOnlyRequested()) {
            if (!asyncTransformStarted) {
                asyncTransformStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario=runtime_input_transform");
            }
            Integer failures = ArenaBareMetalTransformTest.tick();
            if (failures == null) {
                return;
            }
            ran = true;
            complete(failures);
            return;
        }
        if (asyncActionCarrierOnlyRequested()) {
            if (!asyncActionCarrierStarted) {
                asyncActionCarrierStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info(
                        "[ArenaRuntimeTests] async scenario=runtime_input_action_carriers");
            }
            Integer failures = ArenaBareMetalActionCarrierTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncSpecialOnlyRequested()) {
            if (!asyncSpecialStarted) {
                asyncSpecialStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}",System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));
            }
            Integer failures = ArenaBareMetalSpecialTest.tick();
            if (failures == null) {
                return;
            }
            ran = true;
            complete(failures);
            return;
        }
        if (asyncSpecialTargetCameraOnlyRequested()) {
            if(!asyncSpecialTargetCameraStarted){asyncSpecialTargetCameraStarted=true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}",ArenaBareMetalSpecialTargetCameraTest.SCENARIO);}
            Integer failures=ArenaBareMetalSpecialTargetCameraTest.tick();if(failures==null)return;ran=true;complete(failures);return;
        }
        if(ArenaBareMetalCurrentCinematicsTest.SCENARIO.equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))){
            if(!asyncCurrentCinematicsStarted){
                asyncCurrentCinematicsStarted=true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}",ArenaBareMetalCurrentCinematicsTest.SCENARIO);
            }
            Integer failures=ArenaBareMetalCurrentCinematicsTest.tick();
            if(failures==null)return;ran=true;complete(failures);return;
        }
        if (ArenaBareMetalEffectOpacityTest.SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))) {
            if(!asyncEffectOpacityStarted){asyncEffectOpacityStarted=true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}",ArenaBareMetalEffectOpacityTest.SCENARIO);}
            Integer failures=ArenaBareMetalEffectOpacityTest.tick();if(failures==null)return;ran=true;complete(failures);return;
        }
        if(ArenaBareMetalParticleWarmupTest.SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))){
            if(!asyncParticleWarmupStarted){asyncParticleWarmupStarted=true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}",ArenaBareMetalParticleWarmupTest.SCENARIO);}
            Integer failures=ArenaBareMetalParticleWarmupTest.tick();if(failures==null)return;ran=true;complete(failures);return;
        }
        if(ArenaBareMetalEffectDetachTest.SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))){
            if(!asyncEffectDetachStarted){asyncEffectDetachStarted=true;CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}",ArenaBareMetalEffectDetachTest.SCENARIO);}
            Integer failures=ArenaBareMetalEffectDetachTest.tick();if(failures==null)return;ran=true;complete(failures);return;
        }
        if (ArenaBareMetalEffectClockTest.SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))) {
            if(!asyncEffectClockStarted){
                asyncEffectClockStarted=true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}",ArenaBareMetalEffectClockTest.SCENARIO);
            }
            Integer failures=ArenaBareMetalEffectClockTest.tick();
            if(failures==null)return;
            ran=true;complete(failures);return;
        }
        if (ArenaBareMetalEffectParentTest.SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))) {
            if(!asyncEffectParentStarted){
                asyncEffectParentStarted=true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}",ArenaBareMetalEffectParentTest.SCENARIO);
            }
            Integer failures=ArenaBareMetalEffectParentTest.tick();if(failures==null)return;ran=true;complete(failures);return;
        }
        if (asyncVfxLifecycleOnlyRequested()) {
            if (!asyncVfxLifecycleStarted) {
                asyncVfxLifecycleStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario=runtime_render_particle_lifecycle");
            }
            Integer failures = ArenaBareMetalVfxLifecycleTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncTexturedSwordLightOnlyRequested()) {
            if (!asyncTexturedSwordLightStarted) {
                asyncTexturedSwordLightStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}",
                        ArenaBareMetalTexturedSwordLightTest.SCENARIO);
            }
            Integer failures = ArenaBareMetalTexturedSwordLightTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (ArenaBareMetalSwordLightConstructionTest.SCENARIO.equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim())) {
            if (!asyncSwordLightConstructionStarted) {
                asyncSwordLightConstructionStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}", ArenaBareMetalSwordLightConstructionTest.SCENARIO);
            }
            Integer failures = ArenaBareMetalSwordLightConstructionTest.tick();
            if (failures == null) return;
            ran = true; complete(failures); return;
        }
        if (asyncBoostVfxFramebufferOnlyRequested()) {
            if (!asyncBoostVfxFramebufferStarted) {
                asyncBoostVfxFramebufferStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}",
                        ArenaBareMetalBoostVfxFramebufferTest.SCENARIO);
            }
            Integer failures = ArenaBareMetalBoostVfxFramebufferTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncHudRenderOnlyRequested()) {
            if (!asyncHudRenderStarted) {
                asyncHudRenderStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info(
                        "[ArenaRuntimeTests] async scenario=runtime_render_battle_hud");
            }
            Integer failures = ArenaBareMetalHudRenderTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncMeshParticleOnlyRequested()) {
            if (!asyncMeshParticleStarted) {
                asyncMeshParticleStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info(
                        "[ArenaRuntimeTests] async scenario={}",
                        System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
            }
            Integer failures = ArenaBareMetalMeshParticleTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncMeleeTrackingOnlyRequested()) {
            if (!asyncMeleeTrackingStarted) {
                asyncMeleeTrackingStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario=runtime_input_melee_tracking");
            }
            Integer failures = ArenaBareMetalMeleeTrackingTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncHitReactionOnlyRequested()) {
            if (!asyncHitReactionStarted) {
                asyncHitReactionStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info(
                        "[ArenaRuntimeTests] async scenario=runtime_input_hit_reaction");
            }
            Integer failures = ArenaBareMetalHitReactionTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncBeamContinuityOnlyRequested()) {
            if (!asyncBeamContinuityStarted) {
                asyncBeamContinuityStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario=runtime_render_unit10001_beam_no_flicker");
            }
            Integer failures = ArenaBareMetalBeamContinuityTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncHomingOnlyRequested()) {
            if (!asyncHomingStarted) {
                asyncHomingStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario=runtime_input_homing_missile");
            }
            Integer failures = ArenaBareMetalHomingMissileTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncPhysicalProjectileOnlyRequested()) {
            if (!asyncPhysicalProjectileStarted) {
                asyncPhysicalProjectileStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info(
                        "[ArenaRuntimeTests] async scenario=runtime_input_physical_projectile");
            }
            Integer failures = ArenaBareMetalPhysicalProjectileTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncCustomAttackOnlyRequested()) {
            if (!asyncPhysicalProjectileStarted) {
                asyncPhysicalProjectileStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info(
                        "[ArenaRuntimeTests] async scenario=runtime_input_custom_attack");
            }
            Integer failures = ArenaBareMetalPhysicalProjectileTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncAdvancedProjectileOnlyRequested()) {
            if (!asyncAdvancedProjectileStarted) {
                asyncAdvancedProjectileStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info(
                        "[ArenaRuntimeTests] async scenario=runtime_input_advanced_projectiles");
            }
            Integer failures = ArenaBareMetalAdvancedProjectileTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (ArenaBareMetalSniperMatrixTest.SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios", ""))) {
            if(!asyncSniperMatrixStarted){asyncSniperMatrixStarted=true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario=runtime_input_sniper_matrix");}
            Integer failures=ArenaBareMetalSniperMatrixTest.tick();if(failures==null)return;
            ran=true;complete(failures);return;
        }
        if ("runtime_input_camera".equals(System.getProperty("capsulearena.tests.scenarios", ""))) {
            if (!asyncCameraStarted) {
                asyncCameraStarted=true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario=runtime_input_camera");
            }
            Integer failures=ArenaBareMetalCameraTest.tick();
            if (failures==null) return;
            ran=true;complete(failures);return;
        }
        if (asyncCombatControlOnlyRequested()) {
            if (!asyncCombatControlStarted) {
                asyncCombatControlStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info(
                        "[ArenaRuntimeTests] async scenario=runtime_input_combat_controls");
            }
            Integer failures = ArenaBareMetalCombatControlTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (ArenaBareMetalWeaponStatusFeatureTest.SCENARIO.equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim())) {
            if (!asyncWeaponStatusFeatureStarted) {
                asyncWeaponStatusFeatureStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}",
                        ArenaBareMetalWeaponStatusFeatureTest.SCENARIO);
            }
            Integer failures = ArenaBareMetalWeaponStatusFeatureTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (ArenaBareMetalWeaponActionMotionTest.handles(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim())) {
            if (!asyncWeaponActionMotionStarted) {
                asyncWeaponActionMotionStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}",
                        ArenaBareMetalWeaponActionMotionTest.SCENARIO);
            }
            Integer failures = ArenaBareMetalWeaponActionMotionTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if ("runtime_input_mouse".equals(System.getProperty("capsulearena.tests.scenarios", ""))) {
            if (!asyncMouseStarted) {
                asyncMouseStarted=true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario=runtime_input_mouse");
            }
            Integer failures=ArenaBareMetalMouseTest.tick();
            if(failures==null)return;
            ran=true;complete(failures);return;
        }
        if ("runtime_input_input_lifecycle".equals(System.getProperty("capsulearena.tests.scenarios", ""))) {
            if(!asyncInputLifecycleStarted) {
                asyncInputLifecycleStarted=true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario=runtime_input_input_lifecycle");
            }
            Integer failures=ArenaBareMetalInputLifecycleTest.tick();
            if(failures==null)return;ran=true;complete(failures);return;
        }
        if (asyncGuardDepletionOnlyRequested()) {
            if (!asyncGuardDepletionStarted) {
                asyncGuardDepletionStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info(
                        "[ArenaRuntimeTests] async scenario=runtime_input_guard_depletion");
            }
            Integer failures = ArenaBareMetalGuardDepletionTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        if (asyncLockOnOnlyRequested()) {
            if (!asyncLockOnStarted) {
                asyncLockOnStarted = true;
                CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
                CapsuleArena.LOGGER.info(
                        "[ArenaRuntimeTests] async scenario=runtime_input_lock_on");
            }
            Integer failures = ArenaBareMetalLockOnTest.tick();
            if (failures == null) return;
            ran = true;
            complete(failures);
            return;
        }
        ran = true;
        runAll();
    }

    public static int runAll() {
        CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === Starting arena runtime checks ===");
        int totalFailures = ArenaScenarioTests.runAll();

        complete(totalFailures);
        return totalFailures;
    }

    /** Real mouse-down/up pulse; a click queue alone does not drive held-fire input. */
    static void pressPrimaryAttack() {
        pressPrimaryAttack(4);
    }

    static void pressPrimaryAttack(int clientTicks) {
        if (clientTicks < 1) throw new IllegalArgumentException("attack pulse must contain a client tick");
        primaryAttackHeldTicks = clientTicks - 1;
        Minecraft.getInstance().options.keyAttack.setDown(true);
        net.minecraft.client.KeyMapping.click(Minecraft.getInstance().options.keyAttack.getKey());
    }

    static void releasePrimaryAttack() {
        primaryAttackHeldTicks = -1;
        Minecraft.getInstance().options.keyAttack.setDown(false);
    }

    /** Between scenarios: release the key and drop attack clicks the previous unit never consumed,
     * so a click queued by one scenario cannot fire the next scenario's new unit. */
    static void clearPrimaryAttackInput() {
        releasePrimaryAttack();
        while (Minecraft.getInstance().options.keyAttack.consumeClick()) { }
    }

    private static void complete(int totalFailures) {
        releasePrimaryAttack();
        ExternalPrivateContentProbe.client();
        UnattendedClientTestMode.finish();
        if (totalFailures == 0) {
            CapsuleArena.LOGGER.info("[ArenaRuntimeTests] === All checks PASSED ===");
        } else {
            String msg = "ArenaRuntimeTests detected " + totalFailures + " validation failure(s)";
            CapsuleArena.LOGGER.error("[ArenaRuntimeTests] === {} ===", msg);
            if (Boolean.getBoolean(FAIL_HARD_PROP)) {
                throw new IllegalStateException(msg);
            }
        }

        if (autoExitRequested()) {
            int code = totalFailures == 0 ? 0 : 1;
            CapsuleArena.LOGGER.info("[ArenaRuntimeTests] autoExit requested; stopping Minecraft after result code {}", code);
            ArenaEvidenceCapture.awaitWrites();
            System.out.flush();
            System.err.flush();
            Minecraft.getInstance().stop();
        }
    }

    private static boolean asyncTransformOnlyRequested() {
        return "runtime_input_transform".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncActionCarrierOnlyRequested() {
        return "runtime_input_action_carriers".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncMovementOnlyRequested() {
        return "runtime_input_cardinal".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim())
                || ArenaBareMetalMovementTest.ITEM_SPLIT_SCENARIO.equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim())
                || ArenaBareMetalMovementTest.ITEM_SHORTCUT_SCENARIO.equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim())
                || ArenaBareMetalMovementTest.STEERING_SCENARIO.equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncFunnelOnlyRequested() {
        return "runtime_input_funnel".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncRemoteMeleeOnlyRequested() {
        return "runtime_input_remote_melee".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncServerRushOnlyRequested() {
        return "runtime_input_server_rush".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncSpecialOnlyRequested() {
        return "runtime_input_specials".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim())
                ||ArenaBareMetalSpecialTest.FLIGHT_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));
    }

    private static boolean asyncSpecialTargetCameraOnlyRequested() {
        return ArenaBareMetalSpecialTargetCameraTest.SCENARIO.equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncVfxLifecycleOnlyRequested() {
        return "runtime_render_particle_lifecycle".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncTexturedSwordLightOnlyRequested() {
        return ArenaBareMetalTexturedSwordLightTest.SCENARIO.equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncBoostVfxFramebufferOnlyRequested() {
        return ArenaBareMetalBoostVfxFramebufferTest.SCENARIO.equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncHudRenderOnlyRequested() {
        return ArenaBareMetalHudRenderTest.handles(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncMeshParticleOnlyRequested() {
        String scenario = System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim();
        return "runtime_render_mesh_particle".equals(scenario)
                || "runtime_render_recovered_mesh_particle".equals(scenario)
                || ArenaBareMetalMeshParticleTest.CORPUS_SCENARIO.equals(scenario)
                || ArenaBareMetalMeshParticleTest.HEADER_SCENARIO.equals(scenario);
    }

    private static boolean asyncMeleeTrackingOnlyRequested() {
        return "runtime_input_melee_tracking".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncHitReactionOnlyRequested() {
        return "runtime_input_hit_reaction".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncBeamContinuityOnlyRequested() {
        return "runtime_render_unit10001_beam_no_flicker".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }


    private static boolean asyncHomingOnlyRequested() {
        return "runtime_input_homing_missile".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncPhysicalProjectileOnlyRequested() {
        return "runtime_input_physical_projectile".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncCustomAttackOnlyRequested() {
        return "runtime_input_custom_attack".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncAdvancedProjectileOnlyRequested() {
        return "runtime_input_advanced_projectiles".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncCombatControlOnlyRequested() {
        return "runtime_input_combat_controls".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncGuardDepletionOnlyRequested() {
        return "runtime_input_guard_depletion".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean asyncLockOnOnlyRequested() {
        return "runtime_input_lock_on".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean isEnabled() {
        return Boolean.getBoolean(ENABLED_PROP)
                || Boolean.getBoolean(AUTO_EXIT_PROP)
                || System.getProperty(ArenaScenarioTests.SCENARIOS_PROP) != null;
    }

    private static boolean autoExitRequested() {
        String env = System.getenv(AUTO_EXIT_ENV);
        return Boolean.getBoolean(AUTO_EXIT_PROP)
                || "1".equals(env)
                || "true".equalsIgnoreCase(env);
    }

    private static boolean autoLoadRequested() {
        return Boolean.parseBoolean(System.getProperty(ArenaScenarioTests.AUTO_LOAD_FLAT_PROP, "false"));
    }

    private static boolean liveWorldReady() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.level != null && minecraft.player != null && minecraft.getSingleplayerServer() != null
                && (autoWorldReadyLogged || (minecraft.screen==null && minecraft.getOverlay()==null));
    }

    private static void requestAutoWorld() {
        if (autoWorldRequested) {
            return;
        }
        autoWorldRequested = true;
        Minecraft minecraft = Minecraft.getInstance();
        CapsuleArena.LOGGER.info("[ArenaRuntimeTests] requesting bare-metal E2E world '{}'", AUTO_WORLD_NAME);
        if (minecraft.getLevelSource().levelExists(AUTO_WORLD_NAME)) {
            minecraft.createWorldOpenFlows().openWorld(AUTO_WORLD_NAME, () -> {
                autoWorldRequested = false;
                CapsuleArena.LOGGER.error("[ArenaRuntimeTests] failed to open bare-metal E2E world '{}'; retry enabled",
                        AUTO_WORLD_NAME);
            });
            return;
        }

        GameRules rules = new GameRules();
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
        LevelSettings settings = new LevelSettings(
                "Craft Bare Metal E2E",
                GameType.CREATIVE,
                false,
                Difficulty.PEACEFUL,
                true,
                rules,
                WorldDataConfiguration.DEFAULT);
        minecraft.createWorldOpenFlows().createFreshLevel(
                AUTO_WORLD_NAME,
                settings,
                new WorldOptions(0x5344474fL, false, false),
                registry -> registry.registryOrThrow(Registries.WORLD_PRESET)
                        .getHolderOrThrow(WorldPresets.FLAT)
                        .value()
                        .createWorldDimensions(),
                minecraft.screen);
    }
}
