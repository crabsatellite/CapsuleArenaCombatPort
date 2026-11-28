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
 * An airborne guard returns Jump to Ground. GuardEndInit holds Jump state 5 with
 * 0x6D4680(0,0), so +B5 is clear and GuardEnd's exit (0x6D46E0) queues Ground. Ground's
 * update 0x6D53F0 starts a new jump while the key is held, off the ground too, without the
 * second jump's gauge. Real Space and guard input; the test writes no movement state.
 */
public final class ArenaAttackJumpGroundReturnClientTest {
    public static final String SCENARIO = "runtime_input_attack_jump_ground_return";
    private static final String UNIT = "10001";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static int stage, ticks, generation, failures, sequenceBefore, framesAtRelease;
    private static float gaugeAtRelease;
    private static double yAtRelease;
    private static boolean done, holdObserved, groundReturned, newJumpRose;
    private static Path output;
    private static final List<JsonObject> TRACE = new java.util.ArrayList<>(), ARTIFACTS = new java.util.ArrayList<>();

    private ArenaAttackJumpGroundReturnClientTest() { }

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = failures = sequenceBefore = framesAtRelease = 0;
        gaugeAtRelease = 0;
        yAtRelease = 0;
        done = holdObserved = groundReturned = newJumpRose = false;
        TRACE.clear();
        ARTIFACTS.clear();
        output = root().resolve(("run/" + ContentIdentity.researchPrefix() + "tests/attack-jump-ground-return-") + UUID.randomUUID());
    }

    public static Integer tick() {
        if (done) return failures;
        var mc = Minecraft.getInstance();
        try {
            if (++ticks > 300) throw new IllegalStateException("ground return timeout stage=" + stage);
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
                sequenceBefore = owner.getCombatActionSequence();
                jump(true);
                next(2);
                return null;
            }
            if (stage == 2) {
                // Held Space reaches the jump's cap and hovers there; guard from it.
                if (owner.onGround() || owner.getClientSourceJumpFrames() < dev.capsulearena.movement.SourceJumpCurve.SOURCE_FRAME_COUNT) {
                    if (ticks > 60) throw new IllegalStateException("held Space never reached the jump's cap");
                    return null;
                }
                dev.capsulearena.client.ClientSetup.setExplicitGuardForTest(true);
                next(3);
                return null;
            }
            if (stage == 3) {
                if (owner.getSyncedAttackFsmState() != AttackState.GUARDING) {
                    if (ticks > 30) throw new IllegalStateException("the airborne guard never started: " + owner.getSyncedAttackFsmState());
                    return null;
                }
                if (ticks < 6) return null;
                dev.capsulearena.client.ClientSetup.setExplicitGuardForTest(false);
                next(4);
                return null;
            }
            if (stage == 4) {
                // GuardEnd holds Jump state 5 with 0x6D4680(0,0); its exit returns Jump to Ground.
                if (owner.isClientJumpStateHeld()) holdObserved = true;
                if (owner.getSyncedAttackFsmState() != AttackState.IDLE || owner.isClientJumpStateHeld()) {
                    if (ticks > 60) throw new IllegalStateException("the guard never ended");
                    return null;
                }
                if (!holdObserved) throw new IllegalStateException("GuardEnd never held Jump state 5");
                if (owner.onGround()) throw new IllegalStateException("the guard ended on the ground; nothing to judge");
                framesAtRelease = dev.capsulearena.movement.SourceJumpCurve.SOURCE_FRAME_COUNT;
                gaugeAtRelease = owner.getBoostGauge();
                yAtRelease = owner.getY();
                next(5);
                return null;
            }
            if (stage == 5) {
                // Space is still held: Ground starts a fresh jump off the ground at once.
                if (owner.isClientSourceJumpActive() && owner.getClientSourceJumpFrames() <= 9) groundReturned = true;
                if (groundReturned && owner.getY() > yAtRelease + .02) newJumpRose = true;
                if (!(groundReturned && newJumpRose)) {
                    if (ticks > 12) throw new IllegalStateException("no new jump started from Ground: frames "
                            + owner.getClientSourceJumpFrames() + ", y " + yAtRelease + " -> " + owner.getY());
                    return null;
                }
                // Held Space drains the gauge every tick; a second jump would also take its cost.
                if (gaugeAtRelease - owner.getBoostGauge() >= dev.capsulearena.entity.BoostSystem.DOUBLE_JUMP_COST)
                    throw new IllegalStateException("the start from Ground spent the second jump's gauge: "
                            + gaugeAtRelease + " -> " + owner.getBoostGauge());
                jump(false);
                next(6);
                return null;
            }
            if (stage == 6) {
                if (!owner.onGround()) {
                    if (ticks > 200) throw new IllegalStateException("the unit never landed");
                    return null;
                }
                return finish();
            }
            return null;
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena attack jump ground return] failed", e);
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
        row.addProperty("attackJumpHold", owner.getSourceAttackJumpHold());
        row.addProperty("clientJumpStateHeld", owner.isClientJumpStateHeld());
        row.addProperty("sourceStep", owner.getClientSourceVerticalStep());
        row.addProperty("sourceFrames", owner.getClientSourceJumpFrames());
        row.addProperty("sourceActive", owner.isClientSourceJumpActive());
        row.addProperty("boost", owner.getBoostGauge());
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
            receipt.addProperty("holdObserved", holdObserved);
            receipt.addProperty("groundReturned", groundReturned);
            receipt.addProperty("newJumpRose", newJumpRose);
            receipt.add("trace", GSON.toJsonTree(TRACE));
            receipt.addProperty("scope", "physical Space/guard input on 10001 at the jump's cap: GuardEnd's Ground return "
                    + "and the start from Ground; not reactions, rush or the free-START contact lane");
            var path = output.resolve("receipt.json");
            Files.writeString(path, GSON.toJson(receipt) + "\n");
            var artifact = new JsonObject();
            artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("sha256", hash(Files.readAllBytes(path)));
            artifact.addProperty("kind", "attack-jump-ground-return-trace");
            ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena attack jump ground return] passed={} hold={} groundReturned={} rose={}",
                    failures == 0, holdObserved, groundReturned, newJumpRose);
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("attack jump ground return evidence failed", e);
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
