package dev.capsulearena.data;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

class TransformRuntimeContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void framebufferEvidenceIsBoundToProductionWorldFrameRatherThanTickPolling() throws IOException {
        String hook=read("src/main/java/dev/capsulearena/mixin/GameRendererMixin.java");
        String renderer=read("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java");
        String client=read("src/main/java/dev/capsulearena/test/ArenaBareMetalTransformTest.java");
        assertTrue(hook.indexOf("beforeWorldFrame()")<hook.indexOf("renderer.renderLevel("));
        assertTrue(hook.indexOf("afterWorldFrame(camera,view,projection)")>hook.indexOf("renderer.renderLevel("));
        assertTrue(renderer.contains("observeProductionDraw(entity,def,modelLoc"));
        assertTrue(client.contains("pendingWorldFrame=null;worldFrameIndex++"));
        assertTrue(client.contains("missingProductionFrames++"));
        assertTrue(client.contains("bindingMatchesModel")||renderer.contains("MechVfx.bindingMatchesModel"));
        assertTrue(client.contains("visibleMeshNodes"));
        assertTrue(client.contains("attachedObsEffects"));
        assertFalse(client.contains("frame/4"), "full animation windows must not subsample every four frames");
        assertFalse(client.contains("observeTransformRender(observed)"), "tick screenshot cannot identify the current production world frame");
    }

    @Test
    void sourceGraphSeparatesOneWayAndBidirectionalForms() throws IOException {
        String sourceMap = read((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"combat-source-map.json"));
        String runtimeAudit = read((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"transform-runtime.json"));

        assertTrue(sourceMap.contains("\"directedEdgeCount\": 276"));
        assertTrue(sourceMap.contains("\"bidirectionalPairCount\": 129"));
        assertTrue(sourceMap.contains("\"oneWayEdgeCount\": 18"));
        assertTrue(sourceMap.contains("\"allEdgesChangeWeaponSet\": true"));
        assertTrue(sourceMap.contains("\"packagedMissingTargetCount\": 0"));
        assertTrue(sourceMap.contains("\"serverTransformationGraph"));
        assertTrue(sourceMap.contains("\"runtimeAudit"));
        assertTrue(runtimeAudit.contains(
                "\"earlyExitResult\": \"target-form-commit-not-rollback\""));
        assertTrue(runtimeAudit.contains("\"fixedRecoveryTicks\": 0"));
        assertTrue(runtimeAudit.contains("\"notPolledDuringTransformUpdate\": true"));
        assertTrue(runtimeAudit.contains("\"boost-dash-update\""));
        assertTrue(runtimeAudit.contains("\"thresholdSourceUpdates\": 25"));
        assertTrue(runtimeAudit.contains("\"readyAfterSourceUpdates\": 26"));
        assertTrue(runtimeAudit.contains("\"minecraftTicks20\": 9"));
        assertTrue(runtimeAudit.contains("normal-bank third weapon current ammo equals source max ammo"));
    }

    @Test
    void originalRKeyUsesServerAuthoritativeTransformRequest() throws IOException {
        String client = read("src/main/java/dev/capsulearena/client/ClientSetup.java");
        String network = read("src/main/java/dev/capsulearena/network/ArenaNetwork.java");
        String entity = read("src/main/java/dev/capsulearena/entity/UnitEntity.java");
        String bareMetal = read("src/main/java/dev/capsulearena/test/ArenaBareMetalTransformTest.java");

        assertTrue(client.contains("GLFW.GLFW_KEY_R"));
        assertTrue(client.contains("PacketDistributor.sendToServer(new TransformRequestPayload())"));
        assertTrue(client.contains("if (!machine.isSourceTransformInputReady())"));
        assertTrue(client.indexOf("if (!machine.isSourceTransformInputReady())")
                < client.indexOf("PacketDistributor.sendToServer(new TransformRequestPayload())"));
        assertTrue(bareMetal.contains("getRejectedLocalTransformInputs() <= resetEarlyRejectionsBefore"));
        assertTrue(network.contains("playToServer"));
        assertTrue(network.contains("machine.requestTransform()"));
        assertTrue(entity.contains("current.getTransformation().getTargetUnitId()"));
        assertTrue(entity.contains("boolean alternateBank = isSourceAlternateCombatMode()"));
        assertTrue(entity.contains("SourceTransformActionTimeline.get("));
        assertTrue(entity.contains("getUnitId(), alternateBank)"));
        assertTrue(entity.contains("String animationAction = alternateBank ? \"change_ms\" : \"change_ma\""));
        assertTrue(entity.contains("commitPendingTransform"));
        assertTrue(entity.contains("TRANSFORM_TARGET_UNIT_ID"));
        assertTrue(entity.contains("getTransformTargetUnitId"));
        assertTrue(entity.contains("target-form-commit-not-rollback"));
        assertTrue(entity.contains("getFixedRecoveryTicks() != 0"));
        assertTrue(entity.contains("repeated R has no effect"));
        assertTrue(entity.contains("getSourceTransformLocalReadyTicks()"));
        assertTrue(entity.contains("passesSourceTransformRequestCondition"));
        assertTrue(entity.contains("getTargetRequestConditionRaw()"));
        assertTrue(bareMetal.contains("KeyMapping.click(ClientSetup.TRANSFORM_KEY.getKey())"));
        assertTrue(bareMetal.contains("WAIT_BIDIRECTIONAL_RETURN"));
        assertTrue(bareMetal.contains("VERIFY_ONE_WAY_REJECTION"));
        assertFalse(entity.contains("transformProfile == null ? 1"));
        assertTrue(entity.contains("adapter-blocked unresolved null-handle completion"));
        assertTrue(entity.indexOf("if (transformProfile == null)")<entity.indexOf("pendingTransformUnitId = targetUnitId;"));
    }

    @Test
    void formCommitRebuildsWeaponsAndResetsClientAnimationBinding() throws IOException {
        String entity = read("src/main/java/dev/capsulearena/entity/UnitEntity.java");
        String renderer = read("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java");
        String weaponSlot = read("src/main/java/dev/capsulearena/combat/WeaponSlot.java");

        assertTrue(entity.contains("applyUnitStats(false)"));
        assertTrue(entity.contains("return WeaponSlot.disabled()"));
        assertTrue(weaponSlot.contains("public static WeaponSlot disabled()"));
        assertTrue(renderer.contains("resetForUnit(def.getUnitId(), parkedBankSwap)"));
        assertTrue(renderer.contains("restoreModelPlayback(playbackModel, model)"));
        assertTrue(renderer.contains("getTransformTargetUnitId()"));
        assertTrue(renderer.contains("latched target edge"));
        assertTrue(renderer.contains("ArenaEffectManager.getInstance().cleanup(entity.getId())"));
    }

    @Test
    void serverGameTestsCoverBothDirectionsAndOneWayRejection() throws IOException {
        String gameTests = read("src/main/java/dev/capsulearena/test/ArenaCombatGameTests.java");

        assertTrue(gameTests.contains("unit10082_bidirectional_transform_swaps_form_weapon_set"));
        assertTrue(gameTests.contains("unit10055_one_way_transform_cannot_reverse"));
        assertTrue(gameTests.contains("immediate-before-animation"));
        assertTrue(gameTests.contains("animation-complete-event"));
        assertTrue(gameTests.contains("empty transformed-form slot must be disabled"));
        assertTrue(gameTests.contains(
                "unit21006_unit21007_carrier_closes_last_transform_animation_join"));
        assertTrue(gameTests.contains(
                "transform_release_commits_target_on_early_hit_and_rejects_repeat_r"));
        assertTrue(gameTests.contains(
                "transform_target_condition_gates_consume_third_weapon_ammo"));
    }

    private static String read(String path) throws IOException {
        return Files.readString(ROOT.resolve(path));
    }
}
