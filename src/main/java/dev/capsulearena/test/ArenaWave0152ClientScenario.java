package dev.capsulearena.test;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.client.audio.SourceUnitAudio;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.input.SourcePilotKeyTransitions;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.data.AnimationSlot;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.SourceJumpActionRuntime;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Bare-metal scenario verifying forward-boost melee prediction, second-jump/landing audio, and combined boost drain. */
public final class ArenaWave0152ClientScenario {
    public static final String SCENARIO = "runtime_input_wave0152_melee_jump_audio_boost";

    private static boolean active;
    private static int phase, ticks, generation;
    private static boolean upHeld, jumpHeld, attackHeld, useHeld;
    private static double arenaX, arenaY, arenaZ;
    private static UUID targetDummyUuid;

    private static int doubleTapState, doubleTapStartTick;
    private static boolean predictedDash02, meleeAttacked, meleeConfirmed;
    private static int meleeTriggerTick = -1;

    private static int customAirTicks, customSecondJumpThrusterTicks, customSilentAirTicks;
    private static boolean customSecondJumpCaptured, customLandingObserved, customLandingSilent;
    private static boolean customLandingCaptured;
    private static int customLandedTick = -1;
    private static String expectedDash02Anim = "";

    private static boolean boostDashJumpAdmitted;
    private static float fallServerGaugeStart = -1f, fallServerGaugeEnd = -1f;
    private static int fallSampleTicks, boostDashFallSilentTicks;
    private static boolean releasedFallZeroDrain, boostDashFallThruster;
    private static boolean unit10001LandingObserved, unit10001LandingSilent;
    private static int unit10001LandedTick = -1;

    private static float subTickGaugeBefore, subTickServerAfterMax = -1f, subTickServerAfterMin = 999f;
    private static boolean subTickInjected, subTickServerBilled, subTickNoSnapBack;
    private static int subTickInjectTick = -1;

    private static int combinedBothActiveTicks, combinedSilentTicks;
    private static float combinedServerStart = -1f, combinedServerEnd = -1f, combinedMaxDrift = 0f;
    private static float prevCombinedClientGauge = Float.NaN;
    private static float combinedClientStepMin = 999f, combinedClientStepMax = -1f;
    private static boolean combinedDrainActive, combinedCaptured;
    private static JsonArray traceRows = new JsonArray();

    private ArenaWave0152ClientScenario() {}

    public static boolean handles(String id) {
        return SCENARIO.equals(id);
    }

    public static void resetForBatch(String id) {
        cleanup();
        active = SCENARIO.equals(id);
        phase = 0;
        ticks = 0;
        generation = 0;
        doubleTapState = 0;
        doubleTapStartTick = -1;
        predictedDash02 = false;
        meleeAttacked = false;
        meleeConfirmed = false;
        meleeTriggerTick = -1;
        customAirTicks = 0;
        customSecondJumpThrusterTicks = 0;
        customSilentAirTicks = 0;
        customSecondJumpCaptured = false;
        customLandingObserved = false;
        customLandingSilent = false;
        customLandingCaptured = false;
        customLandedTick = -1;
        expectedDash02Anim = "";
        boostDashJumpAdmitted = false;
        fallServerGaugeStart = -1f;
        fallServerGaugeEnd = -1f;
        fallSampleTicks = 0;
        boostDashFallSilentTicks = 0;
        releasedFallZeroDrain = false;
        boostDashFallThruster = false;
        unit10001LandingObserved = false;
        unit10001LandingSilent = false;
        unit10001LandedTick = -1;
        subTickGaugeBefore = 0f;
        subTickServerAfterMax = -1f;
        subTickServerAfterMin = 999f;
        subTickInjected = false;
        subTickServerBilled = false;
        subTickNoSnapBack = false;
        subTickInjectTick = -1;
        combinedBothActiveTicks = 0;
        combinedSilentTicks = 0;
        combinedServerStart = -1f;
        combinedServerEnd = -1f;
        combinedMaxDrift = 0f;
        prevCombinedClientGauge = Float.NaN;
        combinedClientStepMin = 999f;
        combinedClientStepMax = -1f;
        combinedDrainActive = false;
        combinedCaptured = false;
        traceRows = new JsonArray();
    }

    public static void cleanup() {
        active = false;
        var mc = Minecraft.getInstance();
        if (mc != null && mc.options != null) {
            setUp(mc, false);
            setJump(mc, false);
            setUse(mc, false);
            if (attackHeld) {
                ArenaRuntimeTests.releasePrimaryAttack();
                attackHeld = false;
            }
        }
        var server = mc == null ? null : mc.getSingleplayerServer();
        if (server != null && targetDummyUuid != null) {
            var tu = targetDummyUuid;
            targetDummyUuid = null;
            server.execute(() -> {
                for (var lvl : server.getAllLevels()) {
                    var e = lvl.getEntity(tu);
                    if (e != null) e.discard();
                }
            });
        } else {
            targetDummyUuid = null;
        }
        ArenaMouseInputController.endDeterministicTest();
    }

    public static Integer tick() {
        if (!active) return null;
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null
                || mc.screen != null || mc.getOverlay() != null) {
            return null;
        }
        if (++ticks > 240) {
            return finish("timed out in wave0152 phase " + phase);
        }
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity carrier
                && carrier.getTestFixtureGeneration() == generation ? carrier : null;

        return switch (phase) {
            case 0 -> {
                String unitId = UnitRegistry.getUnit("90004") != null ? "90004" : "10001";
                var fixture = new BareMetalCombatFixturePayload(unitId, "visual_melee_no_target");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
                yield null;
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition()
                        || UnitMeshRenderer.lastActionDraw(unit) == null || ticks < 14) {
                    yield null;
                }
                ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
                mc.player.setYRot(0.0f);
                mc.player.setXRot(4.0f);
                arenaX = unit.getX();
                arenaY = unit.getY();
                arenaZ = unit.getZ();
                ArenaKeyboardFixture.tapSlot(0);
                var suUuid = unit.getUUID();
                server.execute(() -> {
                    for (var lvl : server.getAllLevels()) {
                        if (lvl.getEntity(suUuid) instanceof UnitEntity su) {
                            su.setYRot(0.0f);
                            su.teleportTo(arenaX, arenaY, arenaZ);
                            su.getBoostSystem().setBoostGauge(su.getBoostSystem().getMaxBoost());
                            su.setBoostGauge(su.getBoostSystem().getMaxBoost());
                            var dummy = new UnitEntity(ModEntities.UNIT_ENTITY.get(), lvl);
                            dummy.setUnitId("10001");
                            dummy.moveTo(arenaX, arenaY, arenaZ + 12.0, 180.0f, 0.0f);
                            dummy.setNoAi(true);
                            lvl.addFreshEntity(dummy);
                            targetDummyUuid = dummy.getUUID();
                        }
                    }
                });
                advance();
                yield null;
            }
            case 2 -> {
                // Phase 2: Forward BOOST_DASH + LMB melee prediction & execution without Renderer exception
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0152-overview-clip");
                recordTrace("custom_boost_melee", unit);
                if (expectedDash02Anim.isEmpty() && unit.getAttackFSM() != null) {
                    var ws = unit.getAttackFSM().getWeaponSlot(0);
                    if (ws != null) {
                        String dashAnim = ws.getAnimationId("dash02");
                        if (dashAnim != null) expectedDash02Anim = dashAnim;
                    }
                }
                if (!meleeAttacked) {
                    stepDoubleTapW(mc, 2);
                }
                if ((unit.getLocalMeleeStart() != null && "dash02".equals(unit.getLocalMeleeStart().token()))
                        || (meleeAttacked && (UnitMeshRenderer.lastRenderedAnimationSlot(unit.getId()) == AnimationSlot.ATK01_DASH02
                        || (!expectedDash02Anim.isEmpty() && (String.valueOf(UnitMeshRenderer.lastRenderedAnimation(unit.getId())).contains(expectedDash02Anim)
                        || expectedDash02Anim.equals(unit.getCombatAnimationId())))
                        || "dash02".equals(unit.getCombatPlaybackToken())))) {
                    predictedDash02 = true;
                }
                var fsm = unit.getMovementFSM().getCurrentState();
                var dir = unit.getMovementFSM().getBoostDirection();
                if (!meleeAttacked && fsm == MovementState.BOOST_DASH && dir == 1
                        && (unit.getServerSyncedMovementFsmState() == MovementState.BOOST_DASH || ticks >= 24)
                        && unit.getZ() >= arenaZ + 1.5) {
                    meleeAttacked = true;
                    meleeTriggerTick = ticks;
                    setUse(mc, true);
                    ArenaRuntimeTests.pressPrimaryAttack(4);
                    attackHeld = true;
                }
                if (meleeAttacked && attackHeld && ticks >= meleeTriggerTick + 4) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    attackHeld = false;
                }
                var atk = unit.getSyncedAttackFsmState();
                if (meleeAttacked && (atk == AttackState.LOCK_ON || atk == AttackState.MELEE_TRACKING || atk == AttackState.MELEE_ATTACK)) {
                    meleeConfirmed = true;
                }
                if (meleeAttacked && ticks == meleeTriggerTick + 3) {
                    ArenaEvidenceCapture.still("wave0152-241-boost-melee");
                }
                if (meleeAttacked && ticks >= meleeTriggerTick + 14 && (atk == AttackState.IDLE || ticks >= meleeTriggerTick + 26)) {
                    setUp(mc, false);
                    setUse(mc, false);
                    if (attackHeld) { ArenaRuntimeTests.releasePrimaryAttack(); attackHeld = false; }
                    discardDummy(server);
                    teleportAndRefill(unit, server, arenaX, arenaY, arenaZ);
                    mc.player.setYRot(0.0f);
                    mc.player.setXRot(6.0f);
                    advance();
                }
                yield null;
            }
            case 3 -> {
                // Phase 3: Airborne jump -> fall -> 2nd jump sound & W-held landing on test unit
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0152-overview-clip");
                recordTrace("custom_doublejump_landing", unit);
                if (ticks == 3) setJump(mc, true);
                if (ticks == 10) setJump(mc, false);
                if (ticks == 15) setJump(mc, true); // 2nd jump in air
                if (ticks == 23) setUp(mc, true);   // hold W into landing
                if (ticks == 25) setJump(mc, false);
                String mode = SourceUnitAudio.activeMovementMode(unit.getUUID());
                if (ticks >= 5 && ticks <= 24 && !unit.onGround()) {
                    customAirTicks++;
                    if (!"THRUSTER".equals(mode)) {
                        customSilentAirTicks++;
                    }
                    if (ticks >= 16 && "THRUSTER".equals(mode)) {
                        customSecondJumpThrusterTicks++;
                    }
                }
                if (!customSecondJumpCaptured && ticks == 19) {
                    customSecondJumpCaptured = true;
                    ArenaEvidenceCapture.still("wave0152-242-custom-doublejump-audio");
                }
                if (ticks >= 27 && unit.onGround()) {
                    if (customLandedTick < 0) customLandedTick = ticks;
                    if (unit.getMovementState() == UnitEntity.STATE_LANDING) {
                        customLandingObserved = true;
                        if (!customLandingCaptured) {
                            customLandingCaptured = true;
                            ArenaEvidenceCapture.still("wave0152-242-custom-landing-audio");
                        }
                    }
                    if (!"THRUSTER".equals(mode)) {
                        customLandingSilent = true;
                    }
                    if (ticks >= customLandedTick + 5) {
                        setUp(mc, false);
                        setJump(mc, false);
                        var fixture = new BareMetalCombatFixturePayload("10001", "beam_rifle");
                        generation = fixture.generation();
                        PacketDistributor.sendToServer(fixture);
                        advance();
                    }
                }
                yield null;
            }
            case 4 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || !"10001".equals(unit.getUnitId())
                        || UnitMeshRenderer.lastActionDraw(unit) == null || ticks < 14) {
                    yield null;
                }
                mc.player.setYRot(0.0f);
                mc.player.setXRot(6.0f);
                arenaX = unit.getX();
                arenaY = unit.getY();
                arenaZ = unit.getZ();
                teleportAndRefill(unit, server, arenaX, arenaY, arenaZ);
                advance();
                yield null;
            }
            case 5 -> {
                // Phase 5: 10001 BoostDash -> Space air entry, released fall 0 drain & continuous thruster, W-held landing jump_03
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0152-overview-clip");
                recordTrace("unit10001_boostdash_jump_fall_land", unit);
                if (ticks <= 18) stepDoubleTapW(mc, 2);
                var move = unit.getMovementFSM().getCurrentState();
                if (ticks >= 8 && ticks <= 14 && move == MovementState.BOOST_DASH && !jumpHeld) {
                    setJump(mc, true);
                }
                var jumpSnap = unit.getPredictedSourceJumpActionSnapshot();
                if (jumpSnap.available() && jumpSnap.effectiveState() == SourceJumpActionRuntime.JUMP) {
                    boostDashJumpAdmitted = true;
                }
                if (ticks == 18) {
                    setUp(mc, false);
                    setJump(mc, false);
                }
                String mode = SourceUnitAudio.activeMovementMode(unit.getUUID());
                if (ticks >= 23 && !unit.onGround() && move == MovementState.WAIT && !unit.isClientJumpStateHeld()) {
                    fallSampleTicks++;
                    if (fallServerGaugeStart < 0f) {
                        fallServerGaugeStart = unit.getServerSyncedBoostGauge();
                    }
                    fallServerGaugeEnd = unit.getServerSyncedBoostGauge();
                    if (!"THRUSTER".equals(mode)) {
                        boostDashFallSilentTicks++;
                    }
                    if (fallSampleTicks >= 6 && !upHeld) {
                        setUp(mc, true); // hold W into landing
                    }
                }
                if (ticks >= 26 && unit.onGround() && fallSampleTicks >= 4) {
                    if (unit10001LandedTick < 0) unit10001LandedTick = ticks;
                    if (unit.getMovementState() == UnitEntity.STATE_LANDING) {
                        unit10001LandingObserved = true;
                    }
                    if (!"THRUSTER".equals(mode)) {
                        unit10001LandingSilent = true;
                    }
                    if (ticks >= unit10001LandedTick + 5) {
                        releasedFallZeroDrain = fallServerGaugeStart > 0f
                                && fallServerGaugeEnd >= fallServerGaugeStart - 0.05f;
                        boostDashFallThruster = fallSampleTicks >= 5 && boostDashFallSilentTicks == 0;
                        setUp(mc, false);
                        setJump(mc, false);
                        teleportAndRefill(unit, server, arenaX, arenaY, arenaZ);
                        advance();
                    }
                }
                yield null;
            }
            case 6 -> {
                // Phase 6: Wait settled at 100 boost on 10001 before sub-tick 2nd jump + forward BoostDash
                if (unit == null) yield null;
                if (ticks >= 4 && unit.onGround() && unit.getServerSyncedBoostGauge() >= 99.0f) {
                    advance();
                }
                yield null;
            }
            case 7 -> {
                // Phase 7: Sub-50ms release+repress 2nd jump -> immediate double-tap W BoostDash while Space held
                if (unit == null) yield null;
                ArenaEvidenceCapture.frame("wave0152-overview-clip");
                recordTrace("unit10001_subtick_and_boost_flight", unit);
                int jumpKey = mc.options.keyJump.getKey().getValue();
                if (ticks == 2) {
                    setJump(mc, true);
                }
                var jumpSnap = unit.getPredictedSourceJumpActionSnapshot();
                if (!subTickInjected && ticks >= 7 && !unit.onGround()
                        && jumpSnap.available() && jumpSnap.effectiveState() == SourceJumpActionRuntime.JUMP) {
                    subTickInjected = true;
                    subTickInjectTick = ticks;
                    subTickGaugeBefore = unit.getServerSyncedBoostGauge();
                    SourcePilotKeyTransitions.recordKey(mc, jumpKey, 0, GLFW.GLFW_RELEASE);
                    SourcePilotKeyTransitions.recordKey(mc, jumpKey, 0, GLFW.GLFW_PRESS);
                }
                if (subTickInjected) {
                    int dt = ticks - subTickInjectTick;
                    float srv = unit.getServerSyncedBoostGauge();
                    if (dt >= 1 && dt <= 5) {
                        if (subTickGaugeBefore - srv >= 15.0f) {
                            subTickServerBilled = true;
                        }
                        if (subTickServerBilled) {
                            subTickServerAfterMax = Math.max(subTickServerAfterMax, srv);
                            subTickServerAfterMin = Math.min(subTickServerAfterMin, srv);
                        }
                    }
                    if (!combinedCaptured && dt == 2) {
                        ArenaEvidenceCapture.still("wave0152-242-doublejump-thruster");
                    }
                    // Enter forward BoostDash while continuing to hold Space
                    if (dt >= 4 && dt <= 24) {
                        stepDoubleTapW(mc, subTickInjectTick + 4);
                    }
                    if (dt == 14 && unit.getMovementFSM().getCurrentState() == MovementState.BOOST_DASH) {
                        combinedCaptured = true;
                        ArenaEvidenceCapture.still("wave0152-243-doublejump-forward-boost");
                    }
                    if (dt >= 6 && dt <= 24
                            && unit.getMovementFSM().getCurrentState() == MovementState.BOOST_DASH
                            && unit.isClientSourceJumpActive()
                            && jumpHeld) {
                        combinedBothActiveTicks++;
                        if (combinedServerStart < 0f) combinedServerStart = srv;
                        combinedServerEnd = srv;
                        combinedMaxDrift = Math.max(combinedMaxDrift, Math.abs(unit.getBoostGauge() - srv));
                        float curClient = unit.getBoostGauge();
                        if (Float.isFinite(prevCombinedClientGauge)) {
                            float step = prevCombinedClientGauge - curClient;
                            combinedClientStepMin = Math.min(combinedClientStepMin, step);
                            combinedClientStepMax = Math.max(combinedClientStepMax, step);
                        }
                        prevCombinedClientGauge = curClient;
                        String mode = SourceUnitAudio.activeMovementMode(unit.getUUID());
                        if (!"THRUSTER".equals(mode)) {
                            combinedSilentTicks++;
                        }
                    } else {
                        prevCombinedClientGauge = Float.NaN;
                    }
                    if (dt >= 25) {
                        if (!combinedCaptured) {
                            combinedCaptured = true;
                            ArenaEvidenceCapture.still("wave0152-243-doublejump-forward-boost");
                        }
                        subTickNoSnapBack = subTickServerBilled
                                && subTickServerAfterMax <= subTickGaugeBefore - 15.0f;
                        combinedDrainActive = combinedBothActiveTicks >= 5
                                && (combinedServerStart - combinedServerEnd) >= 15.0f
                                && combinedClientStepMin >= 2.85f && combinedClientStepMax <= 3.15f
                                && combinedMaxDrift < 10.0f;
                        writeSummaryAndFinishChecks(mc);
                        boolean ok = predictedDash02 && meleeConfirmed
                                && customSecondJumpThrusterTicks >= 4 && customSilentAirTicks == 0
                                && customLandingObserved && customLandingSilent
                                && boostDashJumpAdmitted && releasedFallZeroDrain && boostDashFallThruster
                                && unit10001LandingObserved && unit10001LandingSilent
                                && subTickServerBilled && subTickNoSnapBack
                                && combinedDrainActive && combinedSilentTicks == 0;
                        if (!ok) {
                            yield finish("wave0152 assertion failed: dash02=" + predictedDash02
                                    + " melee=" + meleeConfirmed
                                    + " custom2ndAudio=" + customSecondJumpThrusterTicks + "/silent=" + customSilentAirTicks
                                    + " customLand=" + customLandingObserved + "/silent=" + customLandingSilent
                                    + " boostDashJump=" + boostDashJumpAdmitted
                                    + " fallZeroDrain=" + releasedFallZeroDrain + "(" + fallServerGaugeStart + "->" + fallServerGaugeEnd + ")"
                                    + " fallAudio=" + boostDashFallThruster
                                    + " u10001Land=" + unit10001LandingObserved + "/silent=" + unit10001LandingSilent
                                    + " subTick=" + subTickServerBilled + "/noSnap=" + subTickNoSnapBack
                                    + " combined=" + combinedDrainActive + "/ticks=" + combinedBothActiveTicks
                                    + "/drift=" + combinedMaxDrift + "/silent=" + combinedSilentTicks);
                        }
                        yield finish(null);
                    }
                }
                yield null;
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        };
    }

    private static void stepDoubleTapW(Minecraft mc, int startTick) {
        int rel = ticks - startTick;
        if (rel == 0) {
            doubleTapState = 1;
            setUp(mc, true);
        } else if (rel == 2 && doubleTapState == 1) {
            doubleTapState = 2;
            setUp(mc, false);
        } else if (rel >= 4 && doubleTapState == 2) {
            doubleTapState = 3;
            setUp(mc, true);
        }
    }

    private static void recordTrace(String stageName, UnitEntity unit) {
        JsonObject row = new JsonObject();
        row.addProperty("phase", stageName);
        row.addProperty("tick", ticks);
        row.addProperty("unitId", unit.getUnitId());
        row.addProperty("onGround", unit.onGround());
        row.addProperty("moveState", unit.getMovementFSM().getCurrentState().name());
        row.addProperty("serverMoveState", unit.getServerSyncedMovementFsmState().name());
        row.addProperty("boostDir", unit.getMovementFSM().getBoostDirection());
        row.addProperty("legacyMoveState", unit.getMovementState());
        row.addProperty("jumpState", unit.getPredictedSourceJumpActionSnapshot().effectiveState());
        row.addProperty("jumpAvailable", unit.getPredictedSourceJumpActionSnapshot().available());
        row.addProperty("audioMode", SourceUnitAudio.activeMovementMode(unit.getUUID()));
        var rSlot = UnitMeshRenderer.lastRenderedAnimationSlot(unit.getId());
        row.addProperty("renderedSlot", rSlot != null ? rSlot.name() : "NONE");
        row.addProperty("combatToken", unit.getCombatPlaybackToken() != null ? unit.getCombatPlaybackToken() : "");
        row.addProperty("combatAnim", unit.getCombatAnimationId() != null ? unit.getCombatAnimationId() : "");
        row.addProperty("clientGauge", unit.getBoostGauge());
        row.addProperty("serverGauge", unit.getServerSyncedBoostGauge());
        row.addProperty("y", unit.getY());
        row.addProperty("dy", unit.getDeltaMovement().y);
        traceRows.add(row);
    }

    private static void writeSummaryAndFinishChecks(Minecraft mc) {
        JsonObject summary = new JsonObject();
        summary.addProperty("scenario", SCENARIO);
        summary.addProperty("predictedDash02", predictedDash02);
        summary.addProperty("expectedDash02Anim", expectedDash02Anim);
        summary.addProperty("meleeConfirmed", meleeConfirmed);
        summary.addProperty("customAirTicks", customAirTicks);
        summary.addProperty("customSecondJumpThrusterTicks", customSecondJumpThrusterTicks);
        summary.addProperty("customSilentAirTicks", customSilentAirTicks);
        summary.addProperty("customLandingObserved", customLandingObserved);
        summary.addProperty("customLandingSilent", customLandingSilent);
        summary.addProperty("boostDashJumpAdmitted", boostDashJumpAdmitted);
        summary.addProperty("fallServerGaugeStart", fallServerGaugeStart);
        summary.addProperty("fallServerGaugeEnd", fallServerGaugeEnd);
        summary.addProperty("releasedFallZeroDrain", releasedFallZeroDrain);
        summary.addProperty("boostDashFallThruster", boostDashFallThruster);
        summary.addProperty("unit10001LandingObserved", unit10001LandingObserved);
        summary.addProperty("unit10001LandingSilent", unit10001LandingSilent);
        summary.addProperty("subTickGaugeBefore", subTickGaugeBefore);
        summary.addProperty("subTickServerAfterMin", subTickServerAfterMin);
        summary.addProperty("subTickServerAfterMax", subTickServerAfterMax);
        summary.addProperty("subTickServerBilled", subTickServerBilled);
        summary.addProperty("subTickNoSnapBack", subTickNoSnapBack);
        summary.addProperty("combinedBothActiveTicks", combinedBothActiveTicks);
        summary.addProperty("combinedServerStart", combinedServerStart);
        summary.addProperty("combinedServerEnd", combinedServerEnd);
        summary.addProperty("combinedMaxDrift", combinedMaxDrift);
        summary.addProperty("combinedClientStepMin", combinedClientStepMin);
        summary.addProperty("combinedClientStepMax", combinedClientStepMax);
        summary.addProperty("combinedSilentTicks", combinedSilentTicks);
        summary.addProperty("combinedDrainActive", combinedDrainActive);
        summary.add("ticks", traceRows);
        try {
            Path dir = mc.gameDirectory.toPath().resolve("evidence");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("wave0152-trace.json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(summary));
        } catch (Exception e) {
            CapsuleArena.LOGGER.warn("[Arena wave0152] failed to write trace", e);
        }
        CapsuleArena.LOGGER.info(
                "[Arena wave0152] dash02={} melee={} c2ndAudio={}/{} cLand={}/{} bdJump={} fallZero={}/{} uLand={}/{} subTick={}/{} comb={} silent={}",
                predictedDash02, meleeConfirmed, customSecondJumpThrusterTicks, customSilentAirTicks,
                customLandingObserved, customLandingSilent, boostDashJumpAdmitted,
                releasedFallZeroDrain, boostDashFallThruster, unit10001LandingObserved, unit10001LandingSilent,
                subTickServerBilled, subTickNoSnapBack, combinedDrainActive, combinedSilentTicks);
    }

    private static void discardDummy(MinecraftServer server) {
        var tu = targetDummyUuid;
        targetDummyUuid = null;
        if (server != null && tu != null) {
            server.execute(() -> {
                for (var lvl : server.getAllLevels()) {
                    var e = lvl.getEntity(tu);
                    if (e != null) e.discard();
                }
            });
        }
    }

    private static void teleportAndRefill(UnitEntity unit, MinecraftServer server, double x, double y, double z) {
        if (unit != null) {
            unit.setPos(x, y, z);
            unit.xo = unit.xOld = x;
            unit.yo = unit.yOld = y;
            unit.zo = unit.zOld = z;
            unit.setDeltaMovement(Vec3.ZERO);
            var uuid = unit.getUUID();
            server.execute(() -> {
                for (var lvl : server.getAllLevels()) {
                    if (lvl.getEntity(uuid) instanceof UnitEntity su) {
                        su.teleportTo(x, y, z);
                        su.setDeltaMovement(Vec3.ZERO);
                        su.hasImpulse = true;
                        su.getBoostSystem().setBoostGauge(su.getBoostSystem().getMaxBoost());
                        su.setBoostGauge(su.getBoostSystem().getMaxBoost());
                    }
                }
            });
        }
    }

    private static void setUp(Minecraft mc, boolean pressed) {
        if (upHeld == pressed) return;
        upHeld = pressed;
        ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(),
                pressed ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE);
    }

    private static void setJump(Minecraft mc, boolean pressed) {
        if (jumpHeld == pressed) return;
        jumpHeld = pressed;
        ArenaKeyboardFixture.key(mc.options.keyJump.getKey().getValue(),
                pressed ? GLFW.GLFW_PRESS : GLFW.GLFW_RELEASE);
    }

    private static void setUse(Minecraft mc, boolean pressed) {
        if (useHeld == pressed) return;
        useHeld = pressed;
        mc.options.keyUse.setDown(pressed);
    }

    private static void advance() {
        phase++;
        ticks = 0;
        doubleTapState = 0;
    }

    private static Integer finish(String failure) {
        cleanup();
        if (failure == null) return 0;
        CapsuleArena.LOGGER.error("[Arena wave0152] {}", failure);
        return 1;
    }
}
