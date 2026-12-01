package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceJumpActionRuntime;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client before/after scenarios for Wave 1 (model normal smoothing, jump/boost feel parity). */
public final class ArenaWave0148ClientScenario {
    public static final String JUMP_BOOST_FEEL = "runtime_input_wave0148_jump_boost_feel";
    public static final String MODEL_SMOOTH = "runtime_input_wave0148_model_smooth_216";

    private static String scenario = "";
    private static int phase;
    private static int ticks;
    private static int generation;
    private static boolean afterCaptured;
    private static boolean jumpHeld;
    private static boolean upHeld;
    private static boolean diveHeld;
    private static boolean useHeld;
    private static boolean dropHeld;
    private static boolean attackHeld;

    private static boolean startSquatSawReleaseStayActive;
    private static boolean shortTapReturnedToGround;
    private static boolean groundMsIgnoredDive;
    private static boolean lockJumpEnteredStart;
    private static boolean airBoostSkippedEnd;
    private static boolean midBoostSideKeptDash;
    private static boolean lmbDemotedBoostToRun;
    private static float gaugeAtTapGround;

    private ArenaWave0148ClientScenario() {}

    public static boolean handles(String id) {
        return JUMP_BOOST_FEEL.equals(id) || MODEL_SMOOTH.equals(id);
    }

    public static void resetForBatch(String id) {
        cleanup();
        scenario = id;
        phase = 0;
        ticks = 0;
        generation = 0;
        afterCaptured = false;
        startSquatSawReleaseStayActive = false;
        shortTapReturnedToGround = false;
        groundMsIgnoredDive = false;
        lockJumpEnteredStart = false;
        airBoostSkippedEnd = false;
        midBoostSideKeptDash = false;
        lmbDemotedBoostToRun = false;
        gaugeAtTapGround = 0.0f;
    }

    public static void cleanup() {
        var mc = Minecraft.getInstance();
        if (mc != null && mc.options != null) {
            if (jumpHeld) { ArenaKeyboardFixture.key(mc.options.keyJump.getKey().getValue(), org.lwjgl.glfw.GLFW.GLFW_RELEASE); jumpHeld = false; }
            if (upHeld) { ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(), org.lwjgl.glfw.GLFW.GLFW_RELEASE); upHeld = false; }
            if (diveHeld) { ArenaKeyboardFixture.key(dev.capsulearena.client.ClientSetup.DIVE_KEY.getKey().getValue(), org.lwjgl.glfw.GLFW.GLFW_RELEASE); diveHeld = false; }
            if (dropHeld) { ArenaKeyboardFixture.key(mc.options.keyDrop.getKey().getValue(), org.lwjgl.glfw.GLFW.GLFW_RELEASE); dropHeld = false; }
            if (useHeld) { mc.options.keyUse.setDown(false); useHeld = false; }
            if (attackHeld) { ArenaRuntimeTests.releasePrimaryAttack(); attackHeld = false; }
        }
        ArenaMouseInputController.endDeterministicTest();
        dev.capsulearena.client.render.ArenaVertexEmitter.forceFlatTriangleNormalsForTest = false;
    }

    public static Integer tick() {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null
                || mc.screen != null || mc.getOverlay() != null) {
            return null;
        }
        if (++ticks > 360) {
            return finish("timed out in " + scenario + " phase " + phase);
        }
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity carrier
                && carrier.getTestFixtureGeneration() == generation ? carrier : null;
        return switch (scenario) {
            case JUMP_BOOST_FEEL -> tickJumpBoostFeel(mc, unit);
            case MODEL_SMOOTH -> tickModelSmooth(mc, unit);
            default -> finish("unknown scenario " + scenario);
        };
    }

    private static Integer tickModelSmooth(Minecraft mc, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                dev.capsulearena.client.render.ArenaVertexEmitter.forceFlatTriangleNormalsForTest = true;
                var fixture = new BareMetalCombatFixturePayload("10001", "visual_melee_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || !unit.onGround()
                        || dev.capsulearena.client.renderer.UnitMeshRenderer.lastActionDraw(unit) == null
                        || ticks < 20) {
                    return null;
                }
                mc.player.setYRot(0.0f);
                mc.player.setXRot(8.0f);
                unit.setYRot(0.0f);
                ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
                advance();
            }
            case 2 -> {
                if (unit == null || dev.capsulearena.client.renderer.UnitMeshRenderer.lastActionDraw(unit) == null
                        || ticks < 6) {
                    return null;
                }
                ArenaEvidenceCapture.still("wave0148-216-model-before");
                dev.capsulearena.client.render.ArenaVertexEmitter.forceFlatTriangleNormalsForTest = false;
                advance();
            }
            case 3 -> {
                if (ticks < 8) return null;
                ArenaEvidenceCapture.still("wave0148-216-model-after");
                return finish(null);
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickJumpBoostFeel(Minecraft mc, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10001", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || !unit.onGround() || ticks < 16) return null;
                mc.player.setYRot(0.0f);
                mc.player.setXRot(8.0f);
                unit.setYRot(0.0f);
                ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(1);
                advance();
            }
            case 2 -> {
                // Short Space tap released during START squat: hold 1 tick then release
                if (unit == null || unit.getWeaponSlot() != 1 || ticks < 6) return null;
                ArenaEvidenceCapture.still("wave0148-feel-before");
                pressKey(mc.options.keyJump.getKey().getValue(), true);
                jumpHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null) return null;
                if (ticks == 1 && jumpHeld) {
                    pressKey(mc.options.keyJump.getKey().getValue(), false);
                    jumpHeld = false;
                }
                if (ticks <= 3 && unit.isClientSourceJumpActive()) {
                    startSquatSawReleaseStayActive = true;
                }
                var snap = unit.getPredictedSourceJumpActionSnapshot();
                if (!snap.available() || snap.effectiveState() == SourceJumpActionRuntime.GROUND) {
                    if (ticks >= 4) {
                        shortTapReturnedToGround = unit.onGround();
                        gaugeAtTapGround = unit.getBoostGauge();
                        advance();
                    }
                } else if (ticks > 40) {
                    return finish("short Space tap stayed stuck in jump state=" + snap.effectiveState());
                }
            }
            case 4 -> {
                // N4: hold V on ground MS 10001 + press Space -> Space still jumps, zero 0108.zfx
                if (unit == null) return null;
                if (ticks == 1) {
                    pressKey(dev.capsulearena.client.ClientSetup.DIVE_KEY.getKey().getValue(), true);
                    diveHeld = true;
                    pressKey(mc.options.keyJump.getKey().getValue(), true);
                    jumpHeld = true;
                }
                if (ticks == 4) {
                    groundMsIgnoredDive = dev.capsulearena.client.MechVfx.activeDiveEffectCount(unit.getId()) == 0
                            && unit.isClientSourceJumpActive();
                    pressKey(mc.options.keyJump.getKey().getValue(), false);
                    jumpHeld = false;
                    pressKey(dev.capsulearena.client.ClientSetup.DIVE_KEY.getKey().getValue(), false);
                    diveHeld = false;
                }
                if (ticks >= 18 && unit.onGround() && !unit.getPredictedSourceJumpActionSnapshot().available()) {
                    // N4: right-click lock held + Space -> START squat still executes
                    mc.options.keyUse.setDown(true);
                    useHeld = true;
                    advance();
                }
            }
            case 5 -> {
                if (unit == null) return null;
                if (ticks == 2) {
                    pressKey(mc.options.keyJump.getKey().getValue(), true);
                    jumpHeld = true;
                }
                if (unit.getPredictedSourceJumpActionSnapshot().effectiveState() == SourceJumpActionRuntime.START) {
                    lockJumpEnteredStart = true;
                }
                if (ticks >= 8 && jumpHeld) {
                    pressKey(mc.options.keyJump.getKey().getValue(), false);
                    jumpHeld = false;
                    mc.options.keyUse.setDown(false);
                    useHeld = false;
                }
                if (ticks >= 22 && unit.onGround() && !unit.isClientSourceJumpActive()) {
                    advance();
                }
            }
            case 6 -> {
                // Double-tap W -> BOOST_DASH, test Q mid-boost, then Space + release W
                if (unit == null) return null;
                if (ticks == 1) { pressKey(mc.options.keyUp.getKey().getValue(), true); upHeld = true; }
                if (ticks == 3) { pressKey(mc.options.keyUp.getKey().getValue(), false); upHeld = false; }
                if (ticks == 5) { pressKey(mc.options.keyUp.getKey().getValue(), true); upHeld = true; }
                if (ticks == 10 && unit.getMovementFSM().getCurrentState() == MovementState.BOOST_DASH) {
                    pressKey(mc.options.keyDrop.getKey().getValue(), true);
                    dropHeld = true;
                }
                if (ticks == 12) {
                    if (dropHeld) { pressKey(mc.options.keyDrop.getKey().getValue(), false); dropHeld = false; }
                    midBoostSideKeptDash = unit.getMovementFSM().getCurrentState() == MovementState.BOOST_DASH;
                    pressKey(mc.options.keyJump.getKey().getValue(), true);
                    jumpHeld = true;
                }
                if (ticks == 15) {
                    pressKey(mc.options.keyUp.getKey().getValue(), false);
                    upHeld = false;
                }
                if (ticks == 17) {
                    airBoostSkippedEnd = unit.getMovementFSM().getCurrentState() == MovementState.WAIT
                            || unit.getMovementFSM().getCurrentState() == MovementState.RUN;
                    if (!afterCaptured) {
                        afterCaptured = true;
                        ArenaEvidenceCapture.still("wave0148-feel-after");
                    }
                    pressKey(mc.options.keyJump.getKey().getValue(), false);
                    jumpHeld = false;
                    advance();
                }
            }
            case 7 -> {
                // N6: W+W boost -> LMB press while keeping W held -> must demote to RUN (not re-boost after attack)
                if (unit == null) return null;
                if (!unit.onGround() && ticks < 25) return null;
                if (ticks == 26) { pressKey(mc.options.keyUp.getKey().getValue(), true); upHeld = true; }
                if (ticks == 28) { pressKey(mc.options.keyUp.getKey().getValue(), false); upHeld = false; }
                if (ticks == 30) { pressKey(mc.options.keyUp.getKey().getValue(), true); upHeld = true; }
                if (ticks == 36) {
                    ArenaRuntimeTests.pressPrimaryAttack(2);
                    attackHeld = true;
                }
                if (ticks == 38 && attackHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    attackHeld = false;
                }
                if (ticks == 39) {
                    lmbDemotedBoostToRun = !unit.getClientDirectionalInputSample().boosting();
                }
                if (ticks >= 48) {
                    boolean boostingAfter = unit.getClientDirectionalInputSample().boosting();
                    lmbDemotedBoostToRun = lmbDemotedBoostToRun && !boostingAfter;
                    pressKey(mc.options.keyUp.getKey().getValue(), false);
                    upHeld = false;
                    CapsuleArena.LOGGER.info(
                            "[Arena wave0148] squatActive={} shortTapGround={} gauge={} diveNoop={} lockStart={} midQ={} airSkipEnd={} lmbDemote={} boostingAfter={} moveState={}",
                            startSquatSawReleaseStayActive, shortTapReturnedToGround, gaugeAtTapGround,
                            groundMsIgnoredDive, lockJumpEnteredStart, midBoostSideKeptDash,
                            airBoostSkippedEnd, lmbDemotedBoostToRun, boostingAfter, unit.getMovementFSM().getCurrentState());
                    if (!startSquatSawReleaseStayActive || !shortTapReturnedToGround || !groundMsIgnoredDive
                            || !lockJumpEnteredStart || !midBoostSideKeptDash || !airBoostSkippedEnd
                            || !lmbDemotedBoostToRun) {
                        return finish("wave0148 parity assertion failed: squat=" + startSquatSawReleaseStayActive
                                + " tapGround=" + shortTapReturnedToGround
                                + " diveNoop=" + groundMsIgnoredDive
                                + " lockStart=" + lockJumpEnteredStart
                                + " midQ=" + midBoostSideKeptDash
                                + " airSkipEnd=" + airBoostSkippedEnd
                                + " lmbDemote=" + lmbDemotedBoostToRun);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static void pressKey(int keyCode, boolean pressed) {
        ArenaKeyboardFixture.key(keyCode, pressed ? org.lwjgl.glfw.GLFW.GLFW_PRESS : org.lwjgl.glfw.GLFW.GLFW_RELEASE);
    }

    private static void advance() {
        phase++;
        ticks = 0;
    }

    private static Integer finish(String failure) {
        cleanup();
        if (failure == null) return 0;
        CapsuleArena.LOGGER.error("[Arena wave0148] {}", failure);
        return 1;
    }
}
