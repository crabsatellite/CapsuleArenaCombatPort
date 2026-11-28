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
 * Jump state 5 during an airborne shot without MovingShot. RangeInit calls 0x6D4680(1,0):
 * the jump key no longer drives the jump (0x6D5670) and the vertical speed moves 0.06
 * toward zero after the 0.98 decay instead of taking gravity (0x6D4CC0), so the unit stops
 * rising and hovers while Space stays held. The Ranged exit (0x6D46E0) releases the hold and
 * the unit falls. Real slot, Space and primary input; the test writes no movement state.
 */
public final class ArenaAttackJumpHoldClientTest {
    public static final String SCENARIO = "runtime_input_attack_jump_hold";
    private static final String UNIT = "10055";
    /** 10055 slot 0: ordinary ranged weapon 45176, MovingShot 0. */
    private static final int STILL_SHOT_SLOT = 0;
    private static final int STILL_SHOT_WEAPON = 45176;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static int stage, ticks, generation, failures, sequenceBefore, heldTicks, jumpFramesAtHold;
    private static float previousStep;
    private static double floorY;
    private static boolean done, holdObserved, releasedAfterAttack;
    private static Path output;
    private static final List<JsonObject> TRACE = new java.util.ArrayList<>(), ARTIFACTS = new java.util.ArrayList<>();

    private ArenaAttackJumpHoldClientTest() { }

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = failures = sequenceBefore = heldTicks = jumpFramesAtHold = 0;
        previousStep = 0;
        floorY = 0;
        done = holdObserved = releasedAfterAttack = false;
        TRACE.clear();
        ARTIFACTS.clear();
        output = root().resolve(("run/" + ContentIdentity.researchPrefix() + "tests/attack-jump-hold-") + UUID.randomUUID());
    }

    public static Integer tick() {
        if (done) return failures;
        try {
            if (++ticks > 300) throw new IllegalStateException("attack jump hold timeout stage=" + stage);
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
                floorY = owner.getY();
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
                if (!firing) {
                    if (holdObserved) {
                        ArenaRuntimeTests.releasePrimaryAttack();
                        next(5);
                    } else if (owner.onGround() || owner.getClientSourceVerticalStep() <= 0) {
                        throw new IllegalStateException("the still shot was not admitted while rising");
                    } else if (ticks % 3 == 0) {
                        // The jump's start action refuses the press; press again once it ends.
                        ArenaRuntimeTests.pressPrimaryAttack(2);
                    }
                    return null;
                }
                if (!owner.isClientJumpStateHeld()) return null; // one entity-data boundary
                float step = owner.getClientSourceVerticalStep();
                if (!holdObserved) {
                    if (owner.getSourceAttackJumpHold() != 2)
                        throw new IllegalStateException("RangeInit's (1,0) hold was not damped: " + owner.getSourceAttackJumpHold());
                    holdObserved = true;
                    jumpFramesAtHold = owner.getClientSourceJumpFrames();
                } else {
                    if (!(step >= 0 && step <= previousStep) || (previousStep > 0 && step >= previousStep))
                        throw new IllegalStateException("held Space or gravity moved the damped speed: " + previousStep + " -> " + step);
                    if (owner.getClientSourceJumpFrames() != jumpFramesAtHold)
                        throw new IllegalStateException("the jump polynomial advanced during Jump state 5");
                }
                previousStep = step;
                heldTicks++;
                return null;
            }
            if (stage == 5) {
                if (owner.isClientJumpStateHeld() || owner.getSourceAttackJumpHold() != 0) {
                    if (ticks > 20) throw new IllegalStateException("the Ranged exit did not release Jump state 5");
                    return null;
                }
                releasedAfterAttack = true;
                jump(false);
                next(6);
                return null;
            }
            if (stage == 6) {
                if (!owner.onGround()) {
                    if (ticks > 160) throw new IllegalStateException("the unit never fell after the hold");
                    return null;
                }
                if (Math.abs(owner.getY() - floorY) > 1e-4)
                    throw new IllegalStateException("landing missed the fixture floor");
                if (heldTicks < 3) throw new IllegalStateException("the hold window was too short to judge: " + heldTicks);
                return finish();
            }
            return null;
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena attack jump hold] failed", e);
            return finish();
        }
    }

    private static JsonObject sample(UnitEntity owner) {
        var row = new JsonObject();
        row.addProperty("stage", stage);
        row.addProperty("stageTick", ticks);
        row.addProperty("gameTick", owner.level().getGameTime());
        row.addProperty("y", owner.getY());
        row.addProperty("grounded", owner.onGround());
        row.addProperty("space", Minecraft.getInstance().options.keyJump.isDown());
        row.addProperty("attackState", owner.getSyncedAttackFsmState().name());
        row.addProperty("attackJumpHold", owner.getSourceAttackJumpHold());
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
            receipt.addProperty("holdObserved", holdObserved);
            receipt.addProperty("heldTicks", heldTicks);
            receipt.addProperty("releasedAfterAttack", releasedAfterAttack);
            receipt.add("trace", GSON.toJsonTree(TRACE));
            receipt.addProperty("scope", "physical slot/Space/primary input on 10055's still shot: Jump state 5 hold, damping and release; "
                    + "not the Ground return of a hold without +B5, reactions or rush");
            var path = output.resolve("receipt.json");
            Files.writeString(path, GSON.toJson(receipt) + "\n");
            var artifact = new JsonObject();
            artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("sha256", hash(Files.readAllBytes(path)));
            artifact.addProperty("kind", "attack-jump-hold-trace");
            ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena attack jump hold] passed={} heldTicks={} released={}",
                    failures == 0, heldTicks, releasedAfterAttack);
        } catch (Throwable e) {
            failures++;
            CapsuleArena.LOGGER.error("attack jump hold evidence failed", e);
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
