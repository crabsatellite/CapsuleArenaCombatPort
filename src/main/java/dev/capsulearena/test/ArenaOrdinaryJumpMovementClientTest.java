package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceJumpActionRuntime;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Samples the grounded Start and Landing members while the physical run key stays held. */
public final class ArenaOrdinaryJumpMovementClientTest {
    public static final String SCENARIO = "runtime_input_ordinary_jump_movement";
    private static int phase, ticks, generation, startSamples, landingSamples;
    private static boolean forward, jump;
    private static Vec3 before;
    private static double startRise, startTravel, landingFirstSpeed, landingLastSpeed;

    private ArenaOrdinaryJumpMovementClientTest() {}

    public static void resetForBatch() {
        cleanup();
        phase = ticks = generation = startSamples = landingSamples = 0;
        before = null;
        startRise = startTravel = landingFirstSpeed = landingLastSpeed = 0;
    }

    public static void cleanup() {
        var mc = Minecraft.getInstance();
        if (forward) key(mc.options.keyUp, false);
        if (jump) key(mc.options.keyJump, false);
        forward = jump = false;
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.getOverlay() != null) return null;
        UnitEntity owner = mc.player.getVehicle() instanceof UnitEntity unit
                && unit.getTestFixtureGeneration() == generation ? unit : null;
        if (++ticks > 180) {
            var state = owner == null ? null : owner.getPredictedSourceJumpActionSnapshot();
            return finish("timed out in phase " + phase + " (jump=" + state
                    + ", start samples=" + startSamples + ", landing samples=" + landingSamples + ")");
        }
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload(
                        System.getProperty("capsulearena.tests.ordinaryJumpMoveUnit", "10001"), "visual_boost_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (owner == null || !owner.onGround() || ticks < 18) return null;
                forward = true;
                key(mc.options.keyUp, true);
                advance();
            }
            case 2 -> {
                if (owner == null || owner.getMovementFSM().getCurrentState() != MovementState.RUN || ticks < 10) return null;
                before = owner.position();
                jump = true;
                key(mc.options.keyJump, true);
                advance();
            }
            case 3 -> {
                if (owner == null) return finish("ordinary jump lost the pilot");
                var snapshot = owner.getPredictedSourceJumpActionSnapshot();
                if (snapshot.current() == SourceJumpActionRuntime.START) {
                    if (startSamples++ == 0) ArenaEvidenceCapture.still("ordinary-jump-crouch");
                    var delta = owner.position().subtract(before);
                    startRise = Math.max(startRise, delta.y);
                    startTravel = Math.max(startTravel, delta.horizontalDistance());
                    return null;
                }
                if (snapshot.current() != SourceJumpActionRuntime.JUMP || startSamples == 0) return null;
                advance();
            }
            case 4 -> {
                if (owner == null || owner.onGround() || ticks < 8) return null;
                jump = false;
                key(mc.options.keyJump, false);
                advance();
            }
            case 5 -> {
                if (owner == null) return finish("ordinary landing lost the pilot");
                var snapshot = owner.getPredictedSourceJumpActionSnapshot();
                if (snapshot.current() == SourceJumpActionRuntime.LANDING) {
                    double speed = owner.getMovementFSM().getVelocity().horizontalDistance();
                    if (landingSamples++ == 0) {
                        landingFirstSpeed = speed;
                        ArenaEvidenceCapture.still("ordinary-jump-landing");
                    }
                    landingLastSpeed = speed;
                    return null;
                }
                if (landingSamples == 0 || snapshot.effectiveState() == SourceJumpActionRuntime.LANDING) return null;
                CapsuleArena.LOGGER.info("[Arena ordinary jump movement] startSamples={} rise={} drivenXZ={} landingSamples={} firstLandingSpeed={} lastLandingSpeed={}",
                        startSamples, startRise, startTravel, landingSamples, landingFirstSpeed, landingLastSpeed);
                if (startRise > .00001 || startTravel > .00001)
                    return finish("Jump START rose or kept driving before its terminal receipt");
                if (landingSamples < 2 || !(landingFirstSpeed > 0 && landingLastSpeed < landingFirstSpeed * .9))
                    return finish("Landing kept driving instead of coasting");
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown ordinary jump movement phase");
        }
        return null;
    }

    private static void advance() {
        phase++;
        ticks = 0;
    }

    private static void key(KeyMapping mapping, boolean held) {
        ArenaKeyboardFixture.key(mapping.getKey().getValue(), held ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE);
    }

    private static int finish(String reason) {
        cleanup();
        if (reason == null) return 0;
        CapsuleArena.LOGGER.error("[Arena ordinary jump movement] {}", reason);
        return 1;
    }
}
