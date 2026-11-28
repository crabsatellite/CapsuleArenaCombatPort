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
 * Ground refuses the jump key while guarding. Jump's Ground update 0x6D53F0 starts nothing
 * while Attack is in GuardStart or Guard (+0x110, +0x124); it reads the held key on every
 * update, so Space held through the guard starts the jump once GuardEnd returns Jump to Ground.
 * Real guard and Space input; the test writes no movement state.
 */
public final class ArenaGroundPressGateClientTest {
    public static final String SCENARIO = "runtime_input_ground_press_gate";
    private static final String UNIT = "10001";
    private static final int REFUSED_JUDGE_TICKS = 10;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static int stage, ticks, generation, failures;
    private static double floorY;
    private static boolean done, refusedWhileGuarding, startedAfterGuard;
    private static Path output;
    private static final List<JsonObject> TRACE = new java.util.ArrayList<>(), ARTIFACTS = new java.util.ArrayList<>();

    private ArenaGroundPressGateClientTest() { }

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = failures = 0;
        floorY = 0;
        done = refusedWhileGuarding = startedAfterGuard = false;
        TRACE.clear();
        ARTIFACTS.clear();
        output = root().resolve(("run/" + ContentIdentity.researchPrefix() + "tests/ground-press-gate-") + UUID.randomUUID());
    }

    public static Integer tick() {
        if (done) return failures;
        var mc = Minecraft.getInstance();
        try {
            if (++ticks > 300) throw new IllegalStateException("ground press gate timeout stage=" + stage);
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
                floorY = owner.getY();
                dev.capsulearena.client.ClientSetup.setExplicitGuardForTest(true);
                next(2);
                return null;
            }
            if (stage == 2) {
                if (owner.getSyncedAttackFsmState() != AttackState.GUARDING) {
                    if (ticks > 30) throw new IllegalStateException("the guard never started: " + owner.getSyncedAttackFsmState());
                    return null;
                }
                jump(true);
                next(3);
                return null;
            }
            if (stage == 3) {
                if (owner.getSyncedAttackFsmState() != AttackState.GUARDING)
                    throw new IllegalStateException("the guard ended early: " + owner.getSyncedAttackFsmState());
                if (owner.isClientSourceJumpActive() || !owner.onGround() || owner.getY() > floorY + 1e-4)
                    throw new IllegalStateException("Space started a jump while guarding: y " + floorY + " -> " + owner.getY());
                if (ticks < REFUSED_JUDGE_TICKS) return null;
                refusedWhileGuarding = true;
                // Space stays held: the start waits for Ground.
                dev.capsulearena.client.ClientSetup.setExplicitGuardForTest(false);
                next(4);
                return null;
            }
            if (stage == 4) {
                if (owner.isClientSourceJumpActive() && owner.getY() > floorY + .02) {
                    startedAfterGuard = true;
                    jump(false);
                    next(5);
                    return null;
                }
                if (ticks > 60) throw new IllegalStateException("held Space started no jump after the guard: "
                        + owner.getSyncedAttackFsmState() + " y " + owner.getY());
                return null;
            }
            if (stage == 5) {
                if (!owner.onGround()) {
                    if (ticks > 200) throw new IllegalStateException("the unit never landed");
                    return null;
                }
                return finish();
            }
            return null;
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena ground press gate] failed", e);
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
            receipt.addProperty("refusedWhileGuarding", refusedWhileGuarding);
            receipt.addProperty("startedAfterGuard", startedAfterGuard);
            receipt.add("trace", GSON.toJsonTree(TRACE));
            receipt.addProperty("scope", "physical guard/Space input on 10001 on the ground: Ground refuses the key while "
                    + "guarding and starts the held key after the guard; not the boost dash's air entry or the scope");
            var path = output.resolve("receipt.json");
            Files.writeString(path, GSON.toJson(receipt) + "\n");
            var artifact = new JsonObject();
            artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("sha256", hash(Files.readAllBytes(path)));
            artifact.addProperty("kind", "ground-press-gate-trace");
            ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena ground press gate] passed={} refused={} started={}",
                    failures == 0, refusedWhileGuarding, startedAfterGuard);
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("ground press gate evidence failed", e);
        }
        return failures;
    }

    public static void cleanup() {
        if (Minecraft.getInstance().player != null) jump(false);
        dev.capsulearena.client.ClientSetup.setExplicitGuardForTest(false);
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
