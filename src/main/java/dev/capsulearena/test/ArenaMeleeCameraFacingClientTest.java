package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/** Observes the rendered camera through a normal, off-axis melee attack. */
public final class ArenaMeleeCameraFacingClientTest {
    public static final String SCENARIO = "runtime_input_melee_camera_facing";
    private static int stage, ticks, generation, idleTicks;
    private static float startYaw, strongestBodyTurn, strongestCameraTurn;
    private static boolean capturedTurn;

    private ArenaMeleeCameraFacingClientTest() {}

    public static void resetForBatch() {
        stage = ticks = generation = idleTicks = 0;
        startYaw = strongestBodyTurn = strongestCameraTurn = 0;
        capturedTurn = false;
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null || mc.screen != null)
            return null;
        if (++ticks > 200) return fail("timed out at phase " + stage);
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity vehicle
                && vehicle.getTestFixtureGeneration() == generation ? vehicle : null;
        switch (stage) {
            case 0 -> {
                if (ticks < 20) return null;
                var request = new BareMetalCombatFixturePayload("10001", "normal_melee_side");
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 18) return null;
                mc.player.setYRot(0);
                mc.player.yRotO = 0;
                unit.setYRot(0);
                unit.yRotO = 0;
                ArenaKeyboardFixture.tapSlot(0);
                advance();
            }
            case 2 -> {
                if (unit == null || ticks < 15 || unit.getWeaponSlot() != 0) return null;
                var view = ArenaCameraController.lastViewObservation();
                if (view == null || !unit.getStringUUID().equals(view.ownerUuid())) return null;
                startYaw = (float) Math.toDegrees(view.sourceYaw());
                ArenaEvidenceCapture.still("side-lunge-before-input");
                ArenaRuntimeTests.pressPrimaryAttack();
                advance();
            }
            case 3 -> {
                if (unit == null) return null;
                if (ticks == 3) ArenaRuntimeTests.releasePrimaryAttack();
                var view = ArenaCameraController.lastViewObservation();
                if (view == null || !unit.getStringUUID().equals(view.ownerUuid())) return null;
                float bodyTurn = turnFromStart(unit.getYRot());
                float cameraTurn = turnFromStart((float) Math.toDegrees(view.sourceYaw()));
                strongestBodyTurn = Math.max(strongestBodyTurn, bodyTurn);
                strongestCameraTurn = Math.max(strongestCameraTurn, cameraTurn);
                if (bodyTurn >= 15 && !capturedTurn) {
                    ArenaEvidenceCapture.still("side-lunge-body-turn");
                    capturedTurn = true;
                }
                if (strongestBodyTurn < 45 || unit.getSyncedAttackFsmState() != AttackState.IDLE) {
                    idleTicks = 0;
                    return null;
                }
                if (++idleTicks < 12) return null;
                ArenaEvidenceCapture.still("side-lunge-after-idle");
                CapsuleArena.LOGGER.info("[Arena melee camera facing] start={} largestBodyTurn={} largestCameraTurn={} settledBodyTurn={} settledCameraTurn={}",
                        startYaw, strongestBodyTurn, strongestCameraTurn, bodyTurn, cameraTurn);
                if (bodyTurn < 45 || cameraTurn < 45 || Math.abs(bodyTurn - cameraTurn) > 2)
                    return fail("the side lunge lost the new heading at the end of the attack");
                return 0;
            }
            default -> throw new IllegalStateException("unknown melee camera scenario phase");
        }
        return null;
    }

    private static float turnFromStart(float yaw) {
        return Math.abs(Mth.wrapDegrees(yaw - startYaw));
    }

    private static void advance() {
        stage++;
        ticks = 0;
    }

    private static int fail(String reason) {
        ArenaRuntimeTests.releasePrimaryAttack();
        CapsuleArena.LOGGER.error("[Arena melee camera facing] {}", reason);
        return 1;
    }
}
