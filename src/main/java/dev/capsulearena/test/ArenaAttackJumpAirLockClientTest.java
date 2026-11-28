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
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * An airborne still shot returns Jump to its air state with the key locked. RangeInit's
 * (1,0) hold taken in the air sets +B5, so the Ranged exit (0x6D46E0) queues the air state
 * and its init 0x6D68A0 writes 1 to +B6 and +B7: held Space no longer drives the jump
 * (0x6D6490 falls through to gravity) and a new press starts no second jump until landing.
 * Real slot, Space and primary input; the test writes no movement state.
 */
public final class ArenaAttackJumpAirLockClientTest {
    public static final String SCENARIO = "runtime_input_attack_jump_air_lock";
    private static final String UNIT = "10055";
    /** 10055 slot 0: ordinary ranged weapon 45176, MovingShot 0. */
    private static final int STILL_SHOT_SLOT = 0;
    private static final int STILL_SHOT_WEAPON = 45176;
    private static final int HELD_JUDGE_TICKS = 8;
    private static final int PRESS_JUDGE_TICKS = 8;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static int stage, ticks, generation, failures, sequenceBefore, framesAtReturn;
    private static float previousStep, gaugeAtPress;
    private static boolean done, holdObserved, fellWithSpaceHeld, pressRefused;
    private static Path output;
    private static final List<JsonObject> TRACE = new java.util.ArrayList<>(), ARTIFACTS = new java.util.ArrayList<>();

    private ArenaAttackJumpAirLockClientTest() { }

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = failures = sequenceBefore = framesAtReturn = 0;
        previousStep = gaugeAtPress = 0;
        done = holdObserved = fellWithSpaceHeld = pressRefused = false;
        TRACE.clear();
        ARTIFACTS.clear();
        output = root().resolve(("run/" + ContentIdentity.researchPrefix() + "tests/attack-jump-air-lock-") + UUID.randomUUID());
    }

    public static Integer tick() {
        if (done) return failures;
        try {
            if (++ticks > 300) throw new IllegalStateException("attack jump air lock timeout stage=" + stage);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload(UNIT, "visual_melee_no_target");
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                next(1);
                return null;
            }
            var owner = current();
            if (owner == null || owner.getTestFixtureGeneration() != generation || !owner.hasAppliedUnitDefinition()) return null;
            if (stage >= 3) TRACE.add(sample(owner));
            if (stage == 1) {
                if (ticks < 16 || !owner.onGround() || UnitMeshRenderer.lastActionDraw(owner) == null) return null;
                ArenaKeyboardFixture.tapSlot(STILL_SHOT_SLOT);
                next(2);
                return null;
            }
            if (stage == 2) {
                if (owner.getWeaponSlot() != STILL_SHOT_SLOT || owner.getSyncedAttackFsmState() != AttackState.IDLE
                        || !owner.onGround()) return null;
                var weapon = owner.getUnitDefinition().getCombatWeapon(STILL_SHOT_SLOT);
                if (weapon == null || weapon.getSourceWeaponId() != STILL_SHOT_WEAPON)
                    throw new IllegalStateException("10055 slot 0 is no longer weapon " + STILL_SHOT_WEAPON);
                sequenceBefore = owner.getCombatActionSequence();
                jump(true);
                next(3);
                return null;
            }
            if (stage == 3) {
                // Fire while still rising with Space held.
                if (owner.onGround() || owner.getClientSourceVerticalStep() <= 2) {
                    if (ticks > 40) throw new IllegalStateException("held Space never lifted the unit");
                    return null;
                }
                ArenaRuntimeTests.pressPrimaryAttack(2);
                next(4);
                return null;
            }
            if (stage == 4) {
                boolean firing = owner.getSyncedAttackFsmState() == AttackState.RANGE_ATTACK
                        && owner.getCombatActionSequence() > sequenceBefore;
                if (firing && owner.isClientJumpStateHeld()) holdObserved = true;
                if (!holdObserved) {
                    if (owner.onGround()) throw new IllegalStateException("the still shot was not admitted while rising");
                    if (ticks % 3 == 0) ArenaRuntimeTests.pressPrimaryAttack(2);
                    return null;
                }
                ArenaRuntimeTests.releasePrimaryAttack();
                if (owner.isClientJumpStateHeld() || owner.getSourceAttackJumpHold() != 0) {
                    if (ticks > 80) throw new IllegalStateException("the Ranged exit did not release Jump state 5");
                    return null;
                }
                if (owner.onGround()) throw new IllegalStateException("the hold ended on the ground; nothing to judge");
                // Space is still held: the air state's init locked the key.
                framesAtReturn = owner.getClientSourceJumpFrames();
                previousStep = owner.getClientSourceVerticalStep();
                next(5);
                return null;
            }
            if (stage == 5) {
                if (owner.onGround()) throw new IllegalStateException("the unit landed before the held key could be judged");
                if (owner.getClientSourceJumpFrames() != framesAtReturn)
                    throw new IllegalStateException("held Space drove the jump curve after the air return: frames "
                            + framesAtReturn + " -> " + owner.getClientSourceJumpFrames());
                float step = owner.getClientSourceVerticalStep();
                if (step >= previousStep)
                    throw new IllegalStateException("the unit did not fall with Space held: step " + previousStep + " -> " + step);
                previousStep = step;
                if (ticks < HELD_JUDGE_TICKS) return null;
                fellWithSpaceHeld = true;
                jump(false);
                next(6);
                return null;
            }
            if (stage == 6) {
                // One tick with the key up, then a fresh press in the air.
                if (owner.onGround()) throw new IllegalStateException("the unit landed before the press could be judged");
                gaugeAtPress = owner.getBoostGauge();
                if (gaugeAtPress < 25.0f)
                    throw new IllegalStateException("the gauge is below the second jump's 25; nothing to judge: " + gaugeAtPress);
                framesAtReturn = owner.getClientSourceJumpFrames();
                previousStep = owner.getClientSourceVerticalStep();
                jump(true);
                next(7);
                return null;
            }
            if (stage == 7) {
                if (owner.onGround()) throw new IllegalStateException("the unit landed before the press could be judged");
                if (owner.getClientSourceJumpFrames() != framesAtReturn)
                    throw new IllegalStateException("a press started a second jump after the air return: frames "
                            + framesAtReturn + " -> " + owner.getClientSourceJumpFrames());
                float step = owner.getClientSourceVerticalStep();
                if (step >= previousStep)
                    throw new IllegalStateException("the press lifted the unit: step " + previousStep + " -> " + step);
                previousStep = step;
                // The server's gauge reaches the client a few ticks later; a second jump's cost
                // would show as one step down by it.
                float gauge = owner.getBoostGauge();
                if (gaugeAtPress - gauge > BoostSystem.DOUBLE_JUMP_COST - 2.0f)
                    throw new IllegalStateException("the refused press spent the second jump's gauge: " + gaugeAtPress + " -> " + gauge);
                if (ticks < PRESS_JUDGE_TICKS) return null;
                pressRefused = true;
                jump(false);
                next(8);
                return null;
            }
            if (stage == 8) {
                if (!owner.onGround()) {
                    if (ticks > 200) throw new IllegalStateException("the unit never landed");
                    return null;
                }
                return finish();
            }
            return null;
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena attack jump air lock] failed", e);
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
            receipt.addProperty("fellWithSpaceHeld", fellWithSpaceHeld);
            receipt.addProperty("pressRefused", pressRefused);
            receipt.add("trace", GSON.toJsonTree(TRACE));
            receipt.addProperty("scope", "physical slot/Space/primary input on 10055's still shot taken in the air: the air "
                    + "return's key lock (held Space and a new press); not terrain 0x1500, rush or specials");
            var path = output.resolve("receipt.json");
            Files.writeString(path, GSON.toJson(receipt) + "\n");
            var artifact = new JsonObject();
            artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("sha256", hash(Files.readAllBytes(path)));
            artifact.addProperty("kind", "attack-jump-air-lock-trace");
            ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena attack jump air lock] passed={} fell={} refused={}",
                    failures == 0, fellWithSpaceHeld, pressRefused);
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("attack jump air lock evidence failed", e);
        }
        return failures;
    }

    public static void cleanup() {
        if (Minecraft.getInstance().player != null) jump(false);
        ArenaRuntimeTests.releasePrimaryAttack();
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
