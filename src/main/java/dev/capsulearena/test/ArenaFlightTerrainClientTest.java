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
import dev.capsulearena.entity.BoostSystem;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.SourceTerrainFlags;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Flight terrain keeps Jump in its air state. On terrain 0x400 without a scene object below,
 * Ground's update 0x6D53F0 queues the air state; a released key's contact does not land there
 * (0x6D44B0), so the unit stands in the air state, its first unheld update sets +B6, and each
 * Space press is a second jump (25 to admit, 15 spent) whose +B7 terrain 0x1500 clears again,
 * so it repeats. Falling speed integrates at 0.2 there (0x6D5240). Jump writes no model action
 * on terrain 0x400 (0x6D5BB0 is closed there, a second jump writes none), so a unit standing
 * there keeps Move's wait_01 through its hops. Real Space input; the end stone floor is a
 * fixture.
 */
public final class ArenaFlightTerrainClientTest {
    public static final String SCENARIO = "runtime_input_flight_terrain";
    private static final String UNIT = "10001";
    private static final int TAP_TICKS = 4;
    /** A restarted curve has run at most one Minecraft tick's source updates. */
    private static final int RESTARTED_CURVE_FRAMES = dev.capsulearena.movement.SourceJumpCurve.SOURCE_STEPS_PER_MINECRAFT_TICK;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static int stage, ticks, generation, failures, secondJumps;
    private static double floorY;
    private static float gaugeAtPress;
    private static boolean done, floorPlaced, airStateOnGround, repeatedSecondJump, curveRestarted;
    private static String standingAnimation = "";
    private static Path output;
    private static final List<JsonObject> TRACE = new java.util.ArrayList<>(), ARTIFACTS = new java.util.ArrayList<>();

    private ArenaFlightTerrainClientTest() { }

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = failures = secondJumps = 0;
        floorY = 0;
        gaugeAtPress = 0;
        done = floorPlaced = airStateOnGround = repeatedSecondJump = curveRestarted = false;
        standingAnimation = "";
        TRACE.clear();
        ARTIFACTS.clear();
        output = root().resolve(("run/" + ContentIdentity.researchPrefix() + "tests/flight-terrain-") + UUID.randomUUID());
    }

    public static Integer tick() {
        if (done) return failures;
        try {
            if (++ticks > 400) throw new IllegalStateException("flight terrain timeout stage=" + stage);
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
                PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(UNIT, "flight_terrain_floor"));
                floorPlaced = true;
                next(2);
                return null;
            }
            if (stage == 2) {
                // Standing on flight terrain: Ground queued the air state, which stays on the ground.
                boolean flight = SourceTerrainFlags.has(SourceTerrainFlags.at(owner.level(), owner.blockPosition()),
                        SourceTerrainFlags.FLIGHT);
                if (!flight || !owner.isClientSourceJumpActive()) {
                    if (ticks > 20) throw new IllegalStateException("flight terrain did not put Jump in its air state: flight="
                            + flight + " active=" + owner.isClientSourceJumpActive());
                    return null;
                }
                if (ticks < 8) return null;
                if (!owner.onGround() || Math.abs(owner.getY() - floorY) > 1e-3)
                    throw new IllegalStateException("the unit left the flight floor without a press: y " + owner.getY());
                // 0x6D5BB0's jump_02 writer is closed on terrain 0x400: Move's wait_01 stays drawn.
                standingAnimation = drawnAnimation(owner);
                var definition = dev.capsulearena.data.UnitRegistry.getUnit(owner.getUnitId());
                String wait = stem(definition.getAnimationLocation(dev.capsulearena.data.AnimationSlot.WAIT_01));
                if (!standingAnimation.equals(wait))
                    throw new IllegalStateException("standing in the air state on flight terrain drew " + standingAnimation
                            + ", not wait_01 " + wait + " (jump_02 is "
                            + stem(definition.getAnimationLocation(dev.capsulearena.data.AnimationSlot.JUMP_02)) + ")");
                airStateOnGround = true;
                gaugeAtPress = owner.getBoostGauge();
                if (gaugeAtPress < 25.0f + BoostSystem.DOUBLE_JUMP_COST)
                    throw new IllegalStateException("the gauge cannot judge two second jumps: " + gaugeAtPress);
                jump(true);
                next(3);
                return null;
            }
            if (stage >= 3 && stage <= 5 && !drawnAnimation(owner).equals(standingAnimation))
                throw new IllegalStateException("a hop on flight terrain changed the model from " + standingAnimation
                        + " to " + drawnAnimation(owner));
            if (stage == 3 || stage == 5) {
                // Each tap is a second jump: the curve restarts and the gauge drops by 15 (held
                // Space drains about one per tick on top).
                if (ticks == TAP_TICKS) jump(false);
                if (owner.getClientSourceJumpFrames() <= RESTARTED_CURVE_FRAMES) curveRestarted = true;
                float spent = gaugeAtPress - owner.getBoostGauge();
                boolean billed = spent >= BoostSystem.DOUBLE_JUMP_COST - 2.0f;
                if (curveRestarted && billed && ticks >= TAP_TICKS) {
                    secondJumps++;
                    curveRestarted = false;
                    next(stage + 1);
                    return null;
                }
                if (ticks > 12) throw new IllegalStateException("tap " + (secondJumps + 1) + " was not a second jump: restarted "
                        + curveRestarted + " spent " + spent);
                return null;
            }
            if (stage == 4) {
                // Released: the climb decays under flight gravity before the next tap.
                if (ticks < 12) return null;
                if (owner.onGround()) throw new IllegalStateException("the unit came down before the second tap");
                gaugeAtPress = owner.getBoostGauge();
                if (gaugeAtPress < 25.0f) throw new IllegalStateException("the gauge cannot judge the second tap: " + gaugeAtPress);
                jump(true);
                next(5);
                return null;
            }
            if (stage == 6) {
                repeatedSecondJump = secondJumps == 2;
                PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(UNIT, "flight_terrain_floor_clear"));
                floorPlaced = false;
                next(7);
                return null;
            }
            if (stage == 7) {
                // Ordinary terrain again: the unit falls and lands. No Start ran since the floor
                // went in, and a second jump writes no action (0x6D6490): jump_01 must not appear.
                String start = stem(dev.capsulearena.data.UnitRegistry.getUnit(owner.getUnitId())
                        .getAnimationLocation(dev.capsulearena.data.AnimationSlot.JUMP_01));
                if (drawnAnimation(owner).equals(start))
                    throw new IllegalStateException("the fall after the hops drew jump_01 " + start);
                if (!owner.onGround()) {
                    if (ticks > 300) throw new IllegalStateException("the unit never landed after the floor was cleared");
                    return null;
                }
                return finish();
            }
            return null;
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena flight terrain] failed", e);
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
        row.addProperty("terrainFlags", SourceTerrainFlags.at(owner.level(), owner.blockPosition()));
        row.addProperty("sourceActive", owner.isClientSourceJumpActive());
        row.addProperty("sourceStep", owner.getClientSourceVerticalStep());
        row.addProperty("sourceFrames", owner.getClientSourceJumpFrames());
        row.addProperty("boost", owner.getBoostGauge());
        row.addProperty("animation", drawnAnimation(owner));
        return row;
    }

    /** The drawn model animation's file stem, or "" before a draw. */
    private static String drawnAnimation(UnitEntity owner) {
        var draw = UnitMeshRenderer.lastActionDraw(owner);
        return draw == null ? "" : stem(draw.animation());
    }

    private static String stem(net.minecraft.resources.ResourceLocation location) {
        if (location == null) return "";
        String path = location.getPath();
        String stem = path.substring(path.lastIndexOf('/') + 1);
        int dot = stem.indexOf('.');
        return dot < 0 ? stem : stem.substring(0, dot);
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
            receipt.addProperty("airStateOnGround", airStateOnGround);
            receipt.addProperty("secondJumps", secondJumps);
            receipt.addProperty("repeatedSecondJump", repeatedSecondJump);
            receipt.addProperty("standingAnimation", standingAnimation);
            receipt.add("trace", GSON.toJsonTree(TRACE));
            receipt.addProperty("scope", "physical Space on 10001 over a fixture end stone floor (terrain 0x400, no scene "
                    + "object): the air state on the ground, repeated second jumps and the model action kept through "
                    + "them; not running there, objects, regions or low gravity");
            var path = output.resolve("receipt.json");
            Files.writeString(path, GSON.toJson(receipt) + "\n");
            var artifact = new JsonObject();
            artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("sha256", hash(Files.readAllBytes(path)));
            artifact.addProperty("kind", "flight-terrain-trace");
            ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena flight terrain] passed={} airStateOnGround={} secondJumps={} standingAnimation={}",
                    failures == 0, airStateOnGround, secondJumps, standingAnimation);
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("flight terrain evidence failed", e);
        }
        return failures;
    }

    public static void cleanup() {
        var mc = Minecraft.getInstance();
        if (mc.player != null) jump(false);
        if (floorPlaced && mc.getConnection() != null) {
            PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(UNIT, "flight_terrain_floor_clear"));
            floorPlaced = false;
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
