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
 * Walking off a ledge keeps Jump in Ground. Ground's update 0x6D53F0 integrates 0x6D5240
 * with the air state's gravity, and a key press starts a new jump there without the second
 * jump's gauge. Real Space, forward and camera input; the ledge is a test fixture.
 */
public final class ArenaGroundFallClientTest {
    public static final String SCENARIO = "runtime_input_ground_fall_jump";
    private static final String UNIT = "10001";
    private static final double LEDGE_TOP = 4.0;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static int stage, ticks, generation, failures, fallTicks;
    private static double startY, startZ;
    private static float gaugeAtPress;
    private static boolean done, ledgePlaced, sourceGravityFall, freshStart, rose;
    private static Path output;
    private static final List<JsonObject> TRACE = new java.util.ArrayList<>(), ARTIFACTS = new java.util.ArrayList<>();

    private ArenaGroundFallClientTest() { }

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = failures = fallTicks = 0;
        startY = startZ = 0;
        gaugeAtPress = 0;
        done = ledgePlaced = sourceGravityFall = freshStart = rose = false;
        TRACE.clear();
        ARTIFACTS.clear();
        output = root().resolve(("run/" + ContentIdentity.researchPrefix() + "tests/ground-fall-") + UUID.randomUUID());
    }

    public static Integer tick() {
        if (done) return failures;
        var mc = Minecraft.getInstance();
        try {
            if (++ticks > 400) throw new IllegalStateException("ground fall timeout stage=" + stage);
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
                startY = owner.getY();
                startZ = owner.getZ();
                if (mc.player != null) mc.player.setYRot(0.0f);
                PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(UNIT, "ground_fall_ledge"));
                ledgePlaced = true;
                next(2);
                return null;
            }
            if (stage == 2) {
                if (ticks < 3) return null;
                jump(true);
                next(3);
                return null;
            }
            if (stage == 3) {
                // Rise above the ledge, then move over it.
                if (owner.getY() < startY + LEDGE_TOP + 1.0) {
                    if (ticks > 60) throw new IllegalStateException("held Space never cleared the ledge");
                    return null;
                }
                mc.options.keyUp.setDown(true);
                next(4);
                return null;
            }
            if (stage == 4) {
                if (owner.getZ() < startZ + 5.0) {
                    if (ticks > 80) throw new IllegalStateException("forward never carried the unit over the ledge");
                    return null;
                }
                // Over the ledge's middle: stop and drop onto it.
                mc.options.keyUp.setDown(false);
                jump(false);
                next(5);
                return null;
            }
            if (stage == 5) {
                // Land on the ledge, then walk off its far edge.
                if (owner.onGround() && Math.abs(owner.getY() - (startY + LEDGE_TOP)) < 0.1) {
                    mc.options.keyUp.setDown(true);
                    next(6);
                    return null;
                }
                if (ticks > 120) throw new IllegalStateException("the unit never landed on the ledge");
                return null;
            }
            if (stage == 6) {
                if (owner.onGround() || owner.getY() > startY + LEDGE_TOP - 0.5) {
                    if (ticks > 120) throw new IllegalStateException("the unit never walked off the ledge");
                    return null;
                }
                // Falling without a jump: Ground integrates the source gravity, not Minecraft's.
                sourceGravityFall = owner.isNoGravity() && !owner.isClientSourceJumpActive();
                if (!sourceGravityFall) throw new IllegalStateException("the fall off the ledge used Minecraft gravity");
                mc.options.keyUp.setDown(false);
                gaugeAtPress = owner.getBoostGauge();
                jump(true);
                next(7);
                return null;
            }
            if (stage == 7) {
                if (owner.isClientSourceJumpActive() && owner.getClientSourceJumpFrames() <= 9) freshStart = true;
                if (freshStart && owner.getClientSourceVerticalStep() > 0) rose = true;
                if (!(freshStart && rose)) {
                    if (ticks > 10) throw new IllegalStateException("Space started no jump from the fall: frames "
                            + owner.getClientSourceJumpFrames() + " step " + owner.getClientSourceVerticalStep());
                    return null;
                }
                jump(false);
                next(8);
                return null;
            }
            if (stage == 8) {
                // The server's gauge reaches the client a few ticks later. The fall's Ground
                // start is free; a second jump's cost would show as one step down by it
                // (the per-tick drain and refill are small).
                float gauge = owner.getBoostGauge();
                if (ticks <= 8 && gaugeAtPress - gauge > dev.capsulearena.entity.BoostSystem.DOUBLE_JUMP_COST - 2.0f)
                    throw new IllegalStateException("the start from Ground spent the second jump's gauge: "
                            + gaugeAtPress + " -> " + gauge);
                gaugeAtPress = Math.max(gaugeAtPress, gauge);
                if (!owner.onGround()) {
                    if (ticks > 200) throw new IllegalStateException("the unit never landed");
                    return null;
                }
                return finish();
            }
            return null;
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena ground fall jump] failed", e);
            return finish();
        }
    }

    private static JsonObject sample(UnitEntity owner) {
        var row = new JsonObject();
        row.addProperty("stage", stage);
        row.addProperty("stageTick", ticks);
        row.addProperty("y", owner.getY());
        row.addProperty("z", owner.getZ());
        row.addProperty("grounded", owner.onGround());
        row.addProperty("noGravity", owner.isNoGravity());
        row.addProperty("space", Minecraft.getInstance().options.keyJump.isDown());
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
            receipt.addProperty("sourceGravityFall", sourceGravityFall);
            receipt.addProperty("freshStart", freshStart);
            receipt.addProperty("rose", rose);
            receipt.add("trace", GSON.toJsonTree(TRACE));
            receipt.addProperty("scope", "physical Space/forward input on 10001 walking off a fixture ledge: the Ground fall "
                    + "and the start from Ground; not terrain 0x100/0x400, carriers or the free-START contact lane");
            var path = output.resolve("receipt.json");
            Files.writeString(path, GSON.toJson(receipt) + "\n");
            var artifact = new JsonObject();
            artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("sha256", hash(Files.readAllBytes(path)));
            artifact.addProperty("kind", "ground-fall-trace");
            ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena ground fall jump] passed={} sourceGravity={} freshStart={} rose={}",
                    failures == 0, sourceGravityFall, freshStart, rose);
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("ground fall evidence failed", e);
        }
        return failures;
    }

    public static void cleanup() {
        var mc = Minecraft.getInstance();
        if (mc.player != null) jump(false);
        mc.options.keyUp.setDown(false);
        if (ledgePlaced && mc.getConnection() != null) {
            PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(UNIT, "ground_fall_ledge_clear"));
            ledgePlaced = false;
        }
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
