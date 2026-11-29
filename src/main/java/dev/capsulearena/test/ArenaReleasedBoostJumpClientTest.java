package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceJumpCurve;
import dev.capsulearena.movement.SourceTerrainFlags;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Exercises the held-entry, released boost and low-gravity dive through physical input. */
public final class ArenaReleasedBoostJumpClientTest {
    public static final String SCENARIO = "runtime_input_released_boost_jump";
    private static final ResourceLocation DIVING_TERRAIN = ResourceLocation.fromNamespaceAndPath(
            CapsuleArena.MODID, "tests/released_jump_dive");
    private static int phase, age, generation, airEntryFrames, secondEntryFrames, releases;
    private static boolean forward, space, dive, terrain, diveReceipt;
    private static float previousStep, maximumReleaseError;

    private ArenaReleasedBoostJumpClientTest() {}

    public static void resetForBatch() {
        cleanup();
        phase = age = generation = airEntryFrames = secondEntryFrames = releases = 0;
        previousStep = maximumReleaseError = 0;
        diveReceipt = false;
    }

    public static void cleanup() {
        var mc = Minecraft.getInstance();
        if (forward) key(mc.options.keyUp, false);
        if (space) key(mc.options.keyJump, false);
        if (dive) key(ClientSetup.DIVE_KEY, false);
        if (terrain) SourceTerrainFlags.unregisterSource(DIVING_TERRAIN);
        forward = space = dive = terrain = false;
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.getOverlay() != null) return null;
        if (++age > 180) return finish("timed out in phase " + phase);
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity candidate
                && candidate.getTestFixtureGeneration() == generation ? candidate : null;
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload(
                        System.getProperty("capsulearena.tests.releasedBoostUnit", "10001"), "visual_boost_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                next();
            }
            case 1 -> {
                if (unit == null || !unit.onGround() || age < 17) return null;
                forward(true);
                next();
            }
            case 2 -> {
                if (age < 2) return null;
                forward(false);
                next();
            }
            case 3 -> {
                if (age < 2) return null;
                forward(true);
                next();
            }
            case 4 -> {
                if (unit == null || unit.getMovementFSM().getCurrentState() != MovementState.BOOST_DASH) return null;
                space(true);
                next();
            }
            case 5 -> {
                if (unit == null || unit.getClientSourceJumpFrames() == 0) return null;
                if (airEntryFrames == 0) {
                    airEntryFrames = unit.getClientSourceJumpFrames();
                    ArenaEvidenceCapture.still("boosted-jump-first-curve-tick");
                }
                previousStep = unit.getClientSourceVerticalStep();
                if (age < 12) return null;
                space(false);
                next();
            }
            case 6 -> {
                if (unit == null || unit.getClientSourcePhysicalJumpHeld()) return null;
                if (unit.getMovementFSM().getCurrentState() != MovementState.BOOST_DASH)
                    return finish("release fixture left BoostDash");
                var context = new SourceJumpCurve.ReleasedContext(Integer.parseInt(unit.getUnitId()),
                        unit.getSourceTransformIndexRaw(), MovementState.BOOST_DASH.getStateId(),
                        false, false, false, false, false,
                        unit.getSourceGravityScale(), unit.getSourceDiveAccelerationScale(), 0);
                float expected = previousStep;
                for (int step = 0; step < 3; step++) expected = SourceJumpCurve.sourceReleasedVerticalStep(expected, context);
                float observed = unit.getClientSourceVerticalStep();
                maximumReleaseError = Math.max(maximumReleaseError, Math.abs(expected - observed));
                previousStep = observed;
                if (++releases < 5) return null;
                ArenaEvidenceCapture.still("boosted-jump-released-gravity");
                space(true);
                next();
            }
            case 7 -> {
                if (unit == null || !unit.getClientSourcePhysicalJumpHeld()) return null;
                if (secondEntryFrames == 0 && unit.getClientSourceJumpFrames() < 4)
                    secondEntryFrames = unit.getClientSourceJumpFrames();
                if (age < 8 || secondEntryFrames == 0) return null;
                var dimension = mc.level.dimension();
                SourceTerrainFlags.registerSource(DIVING_TERRAIN, (level, pos) -> level.dimension().equals(dimension)
                        ? SourceTerrainFlags.LOW_GRAVITY : 0);
                terrain = true;
                forward(false);
                space(false);
                key(ClientSetup.DIVE_KEY, true);
                dive = true;
                next();
            }
            case 8 -> {
                if (unit == null || !unit.getClientSourceDiveLatched() || age < 8) return null;
                var receipt = unit.getClientReleasedGravityReceipt();
                if (receipt != null && receipt.minecraftDelta() < -.02) {
                    diveReceipt = receipt.steps().stream().allMatch(step -> step.context().diveLatched()
                            && step.context().terrainFlags() == SourceTerrainFlags.LOW_GRAVITY
                            && step.requestedDisplacementRaw() == step.sourceStep());
                }
                if (!diveReceipt && age < 22) return null;
                ArenaEvidenceCapture.still("low-gravity-dive");
                CapsuleArena.LOGGER.info("[Arena released boost jump] entryFrames={} secondFrames={} releasedSamples={} releaseError={} fullDive={}",
                        airEntryFrames, secondEntryFrames, releases, maximumReleaseError, diveReceipt);
                if (maximumReleaseError > .0001f) return finish("boosted release used simplified gravity");
                if (airEntryFrames != 2 || secondEntryFrames != 2) return finish("jump entry consumed a curve update too early");
                if (!diveReceipt) return finish("low-gravity dive did not apply the unscaled source step");
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown released jump fixture phase");
        }
        return null;
    }

    private static void next() {
        phase++;
        age = 0;
    }

    private static void forward(boolean held) {
        forward = held;
        key(Minecraft.getInstance().options.keyUp, held);
    }

    private static void space(boolean held) {
        space = held;
        key(Minecraft.getInstance().options.keyJump, held);
    }

    private static void key(KeyMapping mapping, boolean pressed) {
        ArenaKeyboardFixture.key(mapping.getKey().getValue(), pressed ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE);
    }

    private static Integer finish(String error) {
        cleanup();
        if (error == null) return 0;
        CapsuleArena.LOGGER.error("[Arena released boost jump] {}", error);
        return 1;
    }
}
