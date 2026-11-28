package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * A special's victim hovers until the special's knockdown. HurtInit 0x6DBD90 holds Jump with
 * 0x6D4680(1,1) for hurt type 3: the vertical speed is zeroed and damped, and the jump key no
 * longer drives the jump. The completed special's SyncUnitHurtState mode 2 queues Knockdown,
 * whose init 0x6DC0E0 replaces the hold with (0,0): the victim falls, and KnockdownRecovery
 * returns Jump to Ground. Real Space input; the capture and its finish are server fixtures on
 * the rider's own unit.
 */
public final class ArenaSpecialHurtHoverClientTest {
    public static final String SCENARIO = "runtime_input_special_hurt_hover";
    private static final String UNIT = "10001";
    private static final int HOVER_JUDGE_TICKS = 20;
    private static final double HOVER_TOLERANCE = 0.05;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static int stage, ticks, generation, failures, framesAtCapture;
    private static double yAtCapture;
    private static boolean done, hovered, fellAfterKnockdown;
    private static Path output;
    private static final List<JsonObject> TRACE = new java.util.ArrayList<>(), ARTIFACTS = new java.util.ArrayList<>();

    private ArenaSpecialHurtHoverClientTest() { }

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = failures = framesAtCapture = 0;
        yAtCapture = 0;
        done = hovered = fellAfterKnockdown = false;
        TRACE.clear();
        ARTIFACTS.clear();
        output = root().resolve(("run/" + ContentIdentity.researchPrefix() + "tests/special-hurt-hover-") + UUID.randomUUID());
    }

    public static Integer tick() {
        if (done) return failures;
        try {
            if (++ticks > 400) throw new IllegalStateException("special hurt hover timeout stage=" + stage);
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
                if (ticks < 16 || !owner.onGround() || UnitMeshRenderer.lastActionDraw(owner) == null
                        || owner.getSyncedAttackFsmState() != AttackState.IDLE) return null;
                jump(true);
                next(2);
                return null;
            }
            if (stage == 2) {
                // Rising with frames left on the curve, Space held.
                if (owner.onGround() || owner.getClientSourceJumpFrames() < 12) {
                    if (ticks > 40) throw new IllegalStateException("held Space never lifted the unit");
                    return null;
                }
                PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(UNIT, "special_hurt_capture"));
                next(3);
                return null;
            }
            if (stage == 3) {
                if (owner.getSyncedAttackFsmState() != AttackState.SPECIAL_HURT || !owner.isClientJumpStateHeld()) {
                    if (ticks > 20) throw new IllegalStateException(owner.getSyncedAttackFsmState() != AttackState.SPECIAL_HURT
                            ? "the capture never reached the rider's unit: " + owner.getSyncedAttackFsmState()
                            : "the victim's Jump was not held during the special hurt");
                    return null;
                }
                yAtCapture = owner.getY();
                framesAtCapture = owner.getClientSourceJumpFrames();
                next(4);
                return null;
            }
            if (stage == 4) {
                // Space is still held: the hold ignores it and the zeroed speed stays at zero.
                if (owner.getSyncedAttackFsmState() != AttackState.SPECIAL_HURT)
                    throw new IllegalStateException("the special hurt ended early: " + owner.getSyncedAttackFsmState());
                if (!owner.isClientJumpStateHeld()) throw new IllegalStateException("the victim's Jump was not held");
                if (Math.abs(owner.getY() - yAtCapture) > HOVER_TOLERANCE)
                    throw new IllegalStateException("the victim did not hover: y " + yAtCapture + " -> " + owner.getY());
                if (owner.getClientSourceJumpFrames() != framesAtCapture)
                    throw new IllegalStateException("held Space drove the jump curve during the hold: frames "
                            + framesAtCapture + " -> " + owner.getClientSourceJumpFrames());
                if (ticks < HOVER_JUDGE_TICKS) return null;
                hovered = true;
                jump(false);
                PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(UNIT, "special_hurt_finish"));
                next(5);
                return null;
            }
            if (stage == 5) {
                if (owner.getY() < yAtCapture - 0.5) {
                    if (!owner.isSourceReactionKnockdown())
                        throw new IllegalStateException("the victim fell without the knockdown");
                    fellAfterKnockdown = true;
                    next(6);
                    return null;
                }
                if (ticks > 80) throw new IllegalStateException("the victim never fell after the knockdown: "
                        + owner.getSyncedAttackFsmState() + " y " + owner.getY());
                return null;
            }
            if (stage == 6) {
                if (!owner.onGround() || owner.isSourceReactionMovementLocked()) {
                    if (ticks > 300) throw new IllegalStateException("the victim never recovered on the ground");
                    return null;
                }
                return finish();
            }
            return null;
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena special hurt hover] failed", e);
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
        row.addProperty("attackState", owner.getSyncedAttackFsmState().name());
        row.addProperty("reactionKnockdown", owner.isSourceReactionKnockdown());
        row.addProperty("clientJumpStateHeld", owner.isClientJumpStateHeld());
        row.addProperty("sourceStep", owner.getClientSourceVerticalStep());
        row.addProperty("sourceFrames", owner.getClientSourceJumpFrames());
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
            receipt.addProperty("hovered", hovered);
            receipt.addProperty("fellAfterKnockdown", fellAfterKnockdown);
            receipt.add("trace", GSON.toJsonTree(TRACE));
            receipt.addProperty("scope", "physical Space on 10001 captured mid-jump by the special-hurt fixture: the "
                    + "victim's (1,1) hover and the knockdown's release; not a caster's cinematic, anchors or rush");
            var path = output.resolve("receipt.json");
            Files.writeString(path, GSON.toJson(receipt) + "\n");
            var artifact = new JsonObject();
            artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("sha256", hash(Files.readAllBytes(path)));
            artifact.addProperty("kind", "special-hurt-hover-trace");
            ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena special hurt hover] passed={} hovered={} fell={}",
                    failures == 0, hovered, fellAfterKnockdown);
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("special hurt hover evidence failed", e);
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
