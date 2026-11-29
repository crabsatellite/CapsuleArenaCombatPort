package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceTerrainFlags;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Measures the actual arena camera and world-body displacement under physical movement keys. */
public final class ArenaFlightViewClientTest {
    public static final String SCENARIO = "runtime_input_flight_view";
    public static final String DESCENT = "runtime_input_flight_view_descent";
    private static final ResourceLocation REGION = ResourceLocation.fromNamespaceAndPath(
            CapsuleArena.MODID, "tests/flight_view");
    private static int stage, ticks, generation, runSamples, boostSamples;
    private static boolean region, mouse, forward, descending;
    private static Vec3 runStart, boostStart;
    private static double runMoveY, boostMoveY, runDeltaY, boostDeltaY, cameraY;

    private ArenaFlightViewClientTest() {}

    public static boolean handles(String scenario) {
        return SCENARIO.equals(scenario) || DESCENT.equals(scenario);
    }

    public static void resetForBatch(String scenario) {
        cleanup();
        descending = DESCENT.equals(scenario);
        stage = ticks = generation = runSamples = boostSamples = 0;
        runStart = boostStart = null;
        runMoveY = boostMoveY = runDeltaY = boostDeltaY = cameraY = 0;
    }

    public static void cleanup() {
        if (forward) forward(false);
        if (mouse) ArenaMouseInputController.endDeterministicTest();
        if (region) SourceTerrainFlags.unregisterSource(REGION);
        mouse = region = false;
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null || mc.screen != null
                || mc.getOverlay() != null) return null;
        if (++ticks > 180) return finish("timed out in phase " + stage);
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity candidate
                && candidate.getTestFixtureGeneration() == generation ? candidate : null;
        switch (stage) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload(
                        System.getProperty("capsulearena.tests.flightViewUnit", "10001"), "visual_boost_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 15) return null;
                var dimension = mc.level.dimension();
                SourceTerrainFlags.registerSource(REGION, (level, pos) -> level.dimension().equals(dimension)
                        ? SourceTerrainFlags.FLIGHT : 0);
                region = true;
                int id = unit.getId();
                double height = unit.getY() + 45;
                server.execute(() -> {
                    if (server.overworld().getEntity(id) instanceof UnitEntity owner
                            && owner.getControllingPassenger() instanceof ServerPlayer pilot) {
                        owner.setPos(owner.getX(), height, owner.getZ());
                        owner.setDeltaMovement(Vec3.ZERO);
                        pilot.connection.send(new ClientboundMoveVehiclePacket(owner));
                    }
                });
                advance();
            }
            case 2 -> {
                if (unit == null || unit.onGround() || ticks < 6) return null;
                if (!mouse) {
                    ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
                    mouse = true;
                }
                cameraY = ArenaCameraController.lastDirection().y;
                if ((descending ? -cameraY : cameraY) < .28) {
                    ((SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(
                            0, descending ? 24 : -24, 1.0 / 60.0);
                    return null;
                }
                ArenaEvidenceCapture.still(evidenceName("before-input"));
                forward(true);
                advance();
            }
            case 3 -> {
                if (unit == null) return finish("flight view lost its pilot");
                if (unit.getMovementFSM().getCurrentState() != MovementState.RUN) return null;
                if (runStart == null) runStart = unit.position();
                runSamples++;
                runMoveY += unit.getMovementFSM().getTickDisplacement().y;
                runDeltaY = unit.getY() - runStart.y;
                if (runSamples < 16) return null;
                if (unit.position().subtract(runStart).horizontalDistance() < 1) return finish("run had no displacement");
                ArenaEvidenceCapture.still(evidenceName("run"));
                forward(false);
                advance();
            }
            case 4 -> {
                if (ticks < 9) return null;
                forward(true);
                advance();
            }
            case 5 -> {
                if (ticks < 2) return null;
                forward(false);
                advance();
            }
            case 6 -> {
                if (ticks < 2) return null;
                forward(true);
                advance();
            }
            case 7 -> {
                if (unit == null) return finish("flight boost lost its pilot");
                if (unit.getMovementFSM().getCurrentState() != MovementState.BOOST_DASH) return null;
                if (boostStart == null) boostStart = unit.position();
                boostSamples++;
                boostMoveY += unit.getMovementFSM().getTickDisplacement().y;
                boostDeltaY = unit.getY() - boostStart.y;
                if (boostSamples < 16) return null;
                ArenaEvidenceCapture.still(evidenceName("boost"));
                CapsuleArena.LOGGER.info("[Arena flight view] cameraY={} runSamples={} runMoveY={} runWorldY={} boostSamples={} boostMoveY={} boostWorldY={}",
                        cameraY, runSamples, runMoveY, runDeltaY, boostSamples, boostMoveY, boostDeltaY);
                int sign = descending ? -1 : 1;
                if (runMoveY * sign < .15 || boostMoveY * sign < .15)
                    return finish("flight movement omitted camera Y for run or boost");
                if (runDeltaY * sign <= 0 || boostDeltaY * sign <= 0)
                    return finish("Move Y did not reach the world position");
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown flight view stage");
        }
        return null;
    }

    private static String evidenceName(String phase) {
        return "flight-view-" + (descending ? "down-" : "") + phase;
    }

    private static void advance() {
        stage++;
        ticks = 0;
    }

    private static void forward(boolean held) {
        forward = held;
        var input = Minecraft.getInstance().options.keyUp;
        ArenaKeyboardFixture.key(input.getKey().getValue(), held ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE);
    }

    private static int finish(String error) {
        cleanup();
        if (error == null) return 0;
        CapsuleArena.LOGGER.error("[Arena flight view] {}", error);
        return 1;
    }
}
