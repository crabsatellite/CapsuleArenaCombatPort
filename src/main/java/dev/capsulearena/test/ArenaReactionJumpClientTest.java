package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * A hit taken mid-jump with Space held. HurtInit 0x6DBD90 leaves an ordinary flinch's Jump
 * alone, so the jump keeps running and held Space still drives it (the key sampler 0x672E40
 * writes the key during Hurt); Knockdown's init 0x6DC0E0 holds Jump with 0x6D4680(0,0), so
 * the jump curve stops and gravity continues until KnockdownRecovery returns Jump to Ground.
 * Real Space input and a server-side hit on the rider's own unit.
 */
public final class ArenaReactionJumpClientTest {
    public static final String SCENARIO = "runtime_input_reaction_keeps_jump";
    private static final String UNIT = "10001";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static int stage, ticks, generation, failures, framesBefore, reactionTicks;
    private static String reaction = "";
    private static boolean done;
    private static Path output;
    private static final List<JsonObject> TRACE = new java.util.ArrayList<>(), ARTIFACTS = new java.util.ArrayList<>();

    private ArenaReactionJumpClientTest() { }

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = failures = framesBefore = reactionTicks = 0;
        reaction = "";
        done = false;
        TRACE.clear();
        ARTIFACTS.clear();
        output = root().resolve(("run/" + ContentIdentity.researchPrefix() + "tests/reaction-jump-") + UUID.randomUUID());
    }

    public static Integer tick() {
        if (done) return failures;
        try {
            if (++ticks > 300) throw new IllegalStateException("reaction jump timeout stage=" + stage);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload(UNIT, "visual_melee_no_target");
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                next(1);
                return null;
            }
            var owner = current();
            if (owner == null || owner.getTestFixtureGeneration() != generation || !owner.hasAppliedUnitDefinition()) return null;
            if (stage >= 2) TRACE.add(sample(owner));
            if (stage == 1) {
                if (ticks < 16 || !owner.onGround() || UnitMeshRenderer.lastActionDraw(owner) == null) return null;
                jump(true);
                next(2);
                return null;
            }
            if (stage == 2) {
                // Rising past the jump's start, with frames left on the curve.
                if (owner.onGround() || owner.getClientSourceJumpFrames() < 12) {
                    if (ticks > 40) throw new IllegalStateException("held Space never lifted the unit");
                    return null;
                }
                PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(UNIT, "guard_integer_hit"));
                next(3);
                return null;
            }
            if (stage == 3) {
                if (!owner.isSourceReactionMovementLocked()) {
                    if (ticks > 20) throw new IllegalStateException("the hit never started a reaction");
                    framesBefore = owner.getClientSourceJumpFrames();
                    return null;
                }
                reaction = owner.isSourceReactionKnockdown() ? "knockdown" : "flinch";
                reactionTicks++;
                int frames = owner.getClientSourceJumpFrames();
                if (reaction.equals("flinch")) {
                    if (!owner.isClientSourceJumpActive())
                        throw new IllegalStateException("the flinch dropped the jump");
                    if (framesBefore < dev.capsulearena.movement.SourceJumpCurve.SOURCE_FRAME_COUNT && frames <= framesBefore)
                        throw new IllegalStateException("held Space stopped driving the jump during the flinch: "
                                + framesBefore + " -> " + frames);
                } else {
                    if (!owner.isClientJumpStateHeld())
                        throw new IllegalStateException("the knockdown did not hold Jump state 5");
                    if (reactionTicks > 1 && frames != framesBefore)
                        throw new IllegalStateException("the jump curve ran during the knockdown hold: " + framesBefore + " -> " + frames);
                }
                framesBefore = frames;
                if (reactionTicks < 3) return null;
                jump(false);
                next(4);
                return null;
            }
            if (stage == 4) {
                if (owner.isSourceReactionMovementLocked() || !owner.onGround()) {
                    if (ticks > 200) throw new IllegalStateException("the unit never recovered on the ground");
                    return null;
                }
                return finish();
            }
            return null;
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena reaction jump] failed", e);
            return finish();
        }
    }

    private static JsonObject sample(UnitEntity owner) {
        var row = new JsonObject();
        row.addProperty("stage", stage);
        row.addProperty("stageTick", ticks);
        row.addProperty("y", owner.getY());
        row.addProperty("grounded", owner.onGround());
        row.addProperty("space", Minecraft.getInstance().options.keyJump.isDown());
        row.addProperty("reactionLocked", owner.isSourceReactionMovementLocked());
        row.addProperty("reactionKnockdown", owner.isSourceReactionKnockdown());
        row.addProperty("clientJumpStateHeld", owner.isClientJumpStateHeld());
        row.addProperty("sourceStep", owner.getClientSourceVerticalStep());
        row.addProperty("sourceFrames", owner.getClientSourceJumpFrames());
        row.addProperty("sourceActive", owner.isClientSourceJumpActive());
        return row;
    }

    private static Integer finish() {
        done = true;
        cleanup();
        try {
            Files.createDirectories(output);
            var receipt = new JsonObject();
            receipt.addProperty("scenario", SCENARIO);
            receipt.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("passed", failures == 0);
            receipt.addProperty("reaction", reaction);
            receipt.add("trace", GSON.toJsonTree(TRACE));
            receipt.addProperty("scope", "physical Space and a server-side hit on 10001 mid-jump: the flinch keeps the jump, "
                    + "a knockdown holds it; not hurt type 3, rush or the free-START contact lane");
            var path = output.resolve("receipt.json");
            Files.writeString(path, GSON.toJson(receipt) + "\n");
            var artifact = new JsonObject();
            artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("sha256", hash(Files.readAllBytes(path)));
            artifact.addProperty("kind", "reaction-jump-trace");
            ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena reaction jump] passed={} reaction={}", failures == 0, reaction);
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("reaction jump evidence failed", e);
        }
        return failures;
    }

    public static void cleanup() {
        if (Minecraft.getInstance().player != null) jump(false);
    }

    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }

    private static void jump(boolean down) {
        ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyJump.getKey().getValue(),
                down ? org.lwjgl.glfw.GLFW.GLFW_PRESS : org.lwjgl.glfw.GLFW.GLFW_RELEASE);
    }

    private static void next(int value) { stage = value; ticks = 0; }

    private static UnitEntity current() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity unit ? unit : null;
    }

    private static Path root() {
        return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath().normalize();
    }

    private static String hash(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
