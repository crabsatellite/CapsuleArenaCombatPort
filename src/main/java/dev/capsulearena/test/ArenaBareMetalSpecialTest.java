package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.SpecialAttackFamily;
import dev.capsulearena.combat.SpecialAttackPhase;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceUnitHurtState;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.data.AnimationSlot;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.ArenaSwordLightRuntime;
import org.lwjgl.glfw.GLFW;

/**
 * Integrated-client key-4 special trace using the real hotbar-4 and attack
 * KeyMappings, client/server riding path, entity-data synchronization, and live
 * world targets.
 */
public final class ArenaBareMetalSpecialTest {
    public static final String FLIGHT_SCENARIO="runtime_input_special_ranged_flight";
    private static boolean focusedFlight(){return FLIGHT_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    private static final int STAGE_TIMEOUT_TICKS = 240;
    private static Stage stage = focusedFlight()?Stage.PREPARE_RANGED:Stage.PREPARE_MODE3;
    private static int stageTicks;
    private static int failures;
    private static double attackerStartZ;
    private static float rangedVictimHealthBeforeFinish;
    private static int rangedVictimId = -1;
    private static int rangedCowId = -1;
    private static net.minecraft.world.phys.Vec3 rangedCowAnchor;
    /** Cow health when the anchor was taken; the capture window ends when the final HP lands. */
    private static float rangedCowCaptureHealth;
    private static int rangedCowSettleTicks, rangedCowSamples;
    private static double rangedCowMaximumDrift;
    private static final java.util.List<CowMotionRow> rangedCowRows = new java.util.ArrayList<>();
    private static long unit10020InitialSwordDraws;
    private static long unit10020FirstPlayDraws;
    private static int unit10020TailCountdownMask;
    private static int genericTailCountdownMask;
    private static long rangedSpecialCameraFramesBefore;
    private static long rangedSpecialCameraInvocationsBefore;
    private static long rangedSpecialCameraSessionsBefore;
    private static long rangedSpecialCameraCleanupBefore;
    /** Script-camera invocations before a map special: the map path never runs the script. */
    private static long mapCameraInvocationsBefore;
    private static long mapHeadingInputUpdate = -1;
    private static long mapHeadingDrawBefore;
    private static int lastDrawOwner = -1;
    private static int lastDrawSequence = -1;
    private static long checkedActionDraws;
    private static int checkedActionStarts;
    private static ArenaSpecialCameraAdmissionTrace admissionTrace;
    private static final java.util.concurrent.ConcurrentLinkedQueue<com.google.gson.JsonObject> flightSamples=new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static volatile int flightObservedOwner=-1;
    private static boolean flightObserverRegistered;
    private static int lastFlightServerTick=-1;
    private static final com.google.gson.JsonArray flightRows=new com.google.gson.JsonArray(),flightFrames=new com.google.gson.JsonArray();
    private static final com.google.gson.JsonArray flightClientPoseRows=new com.google.gson.JsonArray();
    private static java.nio.file.Path flightOutput=java.nio.file.Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,"."))
            .resolve(("run/"+ContentIdentity.researchPrefix()+"tests/special-flight-")+java.util.UUID.randomUUID());
    private static int flightCapturedTick=-1,flightCaptureFailures;
    private static final java.util.List<com.google.gson.JsonObject> flightArtifacts=new java.util.ArrayList<>();
    public static java.util.List<com.google.gson.JsonObject> artifacts(){return java.util.List.copyOf(flightArtifacts);}
    public static void resetForBatch(){
        releaseMapHeadingProbe();
        stage=Stage.PREPARE_RANGED;stageTicks=failures=0;flightObservedOwner=-1;lastFlightServerTick=-1;flightSamples.clear();
        flightRows.asList().clear();flightFrames.asList().clear();flightArtifacts.clear();
        flightClientPoseRows.asList().clear();
        flightCapturedTick=-1;flightCaptureFailures=0;admissionTrace=null;
        lastDrawOwner=lastDrawSequence=-1;checkedActionDraws=checkedActionStarts=0;
        rangedVictimId=rangedCowId=-1;rangedCowAnchor=null;rangedCowCaptureHealth=0;rangedCowRows.clear();
        rangedCowSettleTicks=rangedCowSamples=0;rangedCowMaximumDrift=0;
        flightOutput=java.nio.file.Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,"."))
                .resolve(("run/"+ContentIdentity.researchPrefix()+"tests/special-flight-")+java.util.UUID.randomUUID());
    }

    private ArenaBareMetalSpecialTest() {}

    /** @return null while running, otherwise the final failure count. */
    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        observeRangedCowMotion();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) {
            return null;
        }
        stageTicks++;
        if(admissionTrace==null)admissionTrace=new ArenaSpecialCameraAdmissionTrace(focusedFlight()?FLIGHT_SCENARIO:"runtime_input_specials");
        observeFlight();
        admissionTrace.observe();
        UnitEntity renderedOwner = currentMachine();
        var draw = renderedOwner == null ? null : UnitMeshRenderer.lastActionDraw(renderedOwner);
        if (draw != null && dev.capsulearena.combat.AttackFSM.isSpecialState(draw.state())) {
            if (draw.unexpectedSwapDraws() != 0 || draw.rewinds() != 0) {
                fail("special action interrupted/restarted by presentation: " + draw);
                return finish();
            }
            checkedActionDraws++;
            if (lastDrawOwner != renderedOwner.getId() || lastDrawSequence != draw.sequence()) {
                lastDrawOwner = renderedOwner.getId();
                lastDrawSequence = draw.sequence();
                checkedActionStarts++;
                CapsuleArena.LOGGER.info("[ArenaBareMetalSpecialTest] source action firstDraw={}", draw);
            }
        }
        if (stageTicks % 40 == 0) {
            UnitEntity entity = currentMachine();
            if (entity != null) {
                CapsuleArena.LOGGER.info(
                        "[ArenaBareMetalSpecialTest] observe stage={} slot={} attack={} family={} phase={} primary={} targets={} pos={}",
                        stage, entity.getWeaponSlot(), entity.getSyncedAttackFsmState(),
                        entity.getActiveSpecialAttackFamily(), entity.getSpecialAttackPhase(),
                        entity.getSpecialPrimaryTargetId(), entity.getSpecialControlledTargetCount(),
                        entity.position());
            }
        }
        if (stageTicks > STAGE_TIMEOUT_TICKS) {
            fail("stage timed out: " + stage);
            return finish();
        }

        return switch (stage) {
            case PREPARE_MODE3 -> prepare(
                    "10001", "unit_sp_mode3", Stage.WAIT_MODE3_SOURCE);
            case WAIT_MODE3_SOURCE -> waitForUnitAndSp("10001", 0, () -> {
                pressOriginalKey2();
                advance(Stage.WAIT_MODE3_SLOT);
            });
            case WAIT_MODE3_SLOT -> waitForSlot(1, () ->
                    advance(Stage.ARM_MODE3_INPUT));
            case ARM_MODE3_INPUT -> afterTicks(1, () -> {
                pressAttackInput();
                advance(Stage.WAIT_MODE3_RESULT);
            });
            case WAIT_MODE3_RESULT -> waitForMode3TargetSp(() ->
                    advance(Stage.PREPARE_REJECT));
            case PREPARE_REJECT -> prepare(
                    "10001", "special_melee_empty_sp", Stage.WAIT_REJECT_SOURCE);
            case WAIT_REJECT_SOURCE -> waitForUnitAndSp("10001", 0, () -> {
                pressOriginalKey4();
                advance(Stage.WAIT_REJECT_SLOT);
            });
            case WAIT_REJECT_SLOT -> waitForSlot4(
                    () -> advance(Stage.ARM_REJECT_INPUT));
            case ARM_REJECT_INPUT -> afterTicks(1, () -> {
                pressAttackInput();
                advance(Stage.WAIT_REJECT_RESULT);
            });
            case WAIT_REJECT_RESULT -> afterTicks(12, () -> {
                UnitEntity entity = currentMachine();
                if (entity == null || entity.getSourceSp() != 0
                        || entity.getSpecialSpConsumeSequence() != 0
                        || entity.getSyncedAttackFsmState() != AttackState.IDLE
                        || entity.getActiveSpecialAttackFamily() != SpecialAttackFamily.NONE) {
                    fail("physical key 4 was not rejected below full SP");
                }
                advance(Stage.PREPARE_MELEE);
            });
            case PREPARE_MELEE -> prepare("10001", "special_melee", Stage.WAIT_MELEE_SOURCE);
            case WAIT_MELEE_SOURCE -> waitForUnit("10001", () -> {
                UnitEntity entity = currentMachine();
                if (entity != null) attackerStartZ = entity.getZ();
                pressOriginalKey4();
                advance(Stage.WAIT_MELEE_SLOT);
            });
            case WAIT_MELEE_SLOT -> waitForSlot4(() -> {
                advance(Stage.ARM_MELEE_INPUT);
            });
            case ARM_MELEE_INPUT -> afterTicks(1, () -> {
                pressAttackInput();
                advance(Stage.WAIT_MELEE_RESULT);
            });
            case WAIT_MELEE_RESULT -> waitForSpecialResult(
                    SpecialAttackFamily.SPECIAL_MELEE, SpecialAttackPhase.CINEMATIC,
                    1, 1, () -> {
                        verifyPrimaryTargetDamaged();
                        verifyAttackerSpecialStatus();
                        verifyStrikeHeading();
                        advance(Stage.WAIT_MELEE_POSITION);
                    });
            case WAIT_MELEE_POSITION -> {
                // Entity metadata and interpolated movement arrive separately.
                // Keep the same displacement assertion, but observe the actual
                // position fence instead of assuming it shares the phase packet.
                UnitEntity entity=currentMachine();
                if(entity!=null&&entity.getZ()>attackerStartZ+0.5) {
                    CapsuleArena.LOGGER.info("[ArenaBareMetalSpecialTest] actual melee approach startZ={} observedZ={}",
                            attackerStartZ,entity.getZ());
                    advance(Stage.WAIT_MELEE_RENDER);
                }
                yield null;
            }
            case WAIT_MELEE_RENDER -> waitForRenderedSpecialVictim(
                    () -> advance(Stage.PREPARE_RANGED));
            case PREPARE_RANGED -> prepare("10002", focusedFlight()?"special_ranged_flight":"special_ranged", Stage.WAIT_RANGED_SOURCE);
            case WAIT_RANGED_SOURCE -> waitForUnit("10002", () -> {
                rangedCowId = -1;
                rangedCowAnchor = null;
                rangedCowCaptureHealth = 0;
                rangedCowSettleTicks = rangedCowSamples = 0;
                rangedCowMaximumDrift = 0.0;
                rangedCowRows.clear();
                rangedSpecialCameraFramesBefore=dev.capsulearena.client.camera.ArenaSpecialCameraController.appliedFrames();
                rangedSpecialCameraInvocationsBefore=dev.capsulearena.client.camera.ArenaSpecialCameraController.sourceScriptInvocations();
                rangedSpecialCameraSessionsBefore=dev.capsulearena.client.camera.ArenaSpecialCameraController.sessionStarts();
                rangedSpecialCameraCleanupBefore=dev.capsulearena.client.camera.ArenaSpecialCameraController.cleanupCount();
                pressOriginalKey4();
                advance(Stage.WAIT_RANGED_SLOT);
            });
            case WAIT_RANGED_SLOT -> waitForSlot4(() -> {
                advance(Stage.ARM_RANGED_INPUT);
            });
            case ARM_RANGED_INPUT -> afterTicks(1, () -> {
                pressAttackInput();
                advance(Stage.WAIT_RANGED_RESULT);
            });
            case WAIT_RANGED_RESULT -> waitForSpecialResult(
                    SpecialAttackFamily.SPECIAL_RANGED, SpecialAttackPhase.CINEMATIC,
                    2, 2, () -> {
                        verifyPrimaryTargetDamaged();
                        verifyAttackerSpecialStatus();
                        advance(Stage.WAIT_RANGED_RENDER);
                    });
            case WAIT_RANGED_RENDER -> waitForRenderedSpecialVictim(
                    () -> {
                        // Client entity-data/victim rendering can precede the
                        // next Camera.setup. Observe that actual fence before
                        // asserting admission; do not require same-frame arrival.
                        if(!verifyRangedSpecialCamera())return;
                        advance(Stage.WAIT_RANGED_SCRIPT_TAIL);
                    });
            case WAIT_RANGED_SCRIPT_TAIL -> waitForAttackerAnimation(
                    "3404", () -> {
                        Entity victim = minecraft.level.getEntity(rangedVictimId);
                        rangedVictimHealthBeforeFinish = victim instanceof LivingEntity living
                                ? living.getHealth() : Float.NaN;
                        advance(Stage.WAIT_RANGED_FINISH);
                    });
            case WAIT_RANGED_FINISH -> waitForRangedFinish(() -> advance(focusedFlight()?Stage.COMPLETE:Stage.PREPARE_MAP_WEAPON));
            case PREPARE_MAP_WEAPON -> prepare(
                    "15001", "special_map_weapon", Stage.WAIT_MAP_WEAPON_SOURCE);
            case WAIT_MAP_WEAPON_SOURCE -> waitForUnit("15001", () -> {
                pressOriginalKey4();
                advance(Stage.WAIT_MAP_WEAPON_SLOT);
            });
            case WAIT_MAP_WEAPON_SLOT -> waitForSlot4(() -> advance(Stage.ARM_MAP_WEAPON_INPUT));
            case ARM_MAP_WEAPON_INPUT -> afterTicks(1, () -> {
                pressAttackInput();
                advance(Stage.WAIT_MAP_WEAPON_RESULT);
            });
            case WAIT_MAP_WEAPON_RESULT -> waitForSpecialResult(
                    SpecialAttackFamily.SPECIAL_MAP_WEAPON,
                    SpecialAttackPhase.MAP_WEAPON_VOLUME, 0, 2, () -> {
                        verifyMapVolumeVictims();
                        verifyPrimaryTargetDamaged();
                        verifyMapWeaponHurtType();
                        advance(Stage.WAIT_MAP_WEAPON_RELEASE);
                    });
            case WAIT_MAP_WEAPON_RELEASE -> {
                if (ArenaBareMetalCursorFeedbackCapture.captured("map-release-visible"))
                    advance(Stage.PREPARE_UNIT_16005_MAP);
                yield null;
            }
            case PREPARE_UNIT_16005_MAP -> prepare(
                    "16005", "special_map_weapon", Stage.WAIT_UNIT_16005_MAP_SOURCE);
            case WAIT_UNIT_16005_MAP_SOURCE -> waitForUnit("16005", () -> {
                mapCameraInvocationsBefore = dev.capsulearena.client.camera
                        .ArenaSpecialCameraController.sourceScriptInvocations();
                pressOriginalKey4();
                advance(Stage.WAIT_UNIT_16005_MAP_SLOT);
            });
            case WAIT_UNIT_16005_MAP_SLOT -> waitForSlot4(
                    () -> advance(Stage.ARM_UNIT_16005_MAP_INPUT));
            case ARM_UNIT_16005_MAP_INPUT -> afterTicks(1, () -> {
                pressAttackInput();
                advance(Stage.WAIT_UNIT_16005_MAP_RESULT);
            });
            case WAIT_UNIT_16005_MAP_RESULT -> waitForSpecialResult(
                    SpecialAttackFamily.SPECIAL_MAP_WEAPON,
                    SpecialAttackPhase.MAP_WEAPON_VOLUME, 0, 1, () -> {
                        verifyPrimaryTargetDamaged();
                        advance(Stage.WAIT_UNIT_16005_MAP_COMBO);
                    });
            case WAIT_UNIT_16005_MAP_COMBO -> waitForLiteralMapCombo(
                    "7509", () -> advance(Stage.PREPARE_UNIT_10020_SWORD));
            case PREPARE_UNIT_10020_SWORD -> prepare(
                    "10020", "special_melee", Stage.WAIT_UNIT_10020_SWORD_SOURCE);
            case WAIT_UNIT_10020_SWORD_SOURCE -> waitForUnit("10020", () -> {
                UnitEntity entity = currentMachine();
                if (entity != null) {
                    unit10020InitialSwordDraws = ArenaSwordLightRuntime
                            .renderedDrawCount(entity.getId());
                }
                pressOriginalKey4();
                advance(Stage.WAIT_UNIT_10020_SWORD_SLOT);
            });
            case WAIT_UNIT_10020_SWORD_SLOT -> waitForSlot4(
                    () -> advance(Stage.ARM_UNIT_10020_SWORD_INPUT));
            case ARM_UNIT_10020_SWORD_INPUT -> afterTicks(1, () -> {
                pressAttackInput();
                advance(Stage.WAIT_UNIT_10020_SWORD_PLAY);
            });
            case WAIT_UNIT_10020_SWORD_PLAY -> waitForUnit10020SwordPlay(() ->
                    advance(Stage.WAIT_UNIT_10020_SWORD_STOP));
            case WAIT_UNIT_10020_SWORD_STOP -> waitForUnit10020SwordStop(() ->
                    advance(Stage.WAIT_UNIT_10020_SWORD_REPLAY));
            case WAIT_UNIT_10020_SWORD_REPLAY -> waitForUnit10020SwordReplay(() ->
                    advance(Stage.WAIT_UNIT_10020_SWORD_TAIL));
            case WAIT_UNIT_10020_SWORD_TAIL -> waitForUnit10020SwordTail(() ->
                    advance(Stage.WAIT_UNIT_10020_SWORD_FADE));
            case WAIT_UNIT_10020_SWORD_FADE -> waitForUnit10020SwordFade(() ->
                    advance(Stage.PREPARE_GENERIC_TAIL));
            case PREPARE_GENERIC_TAIL -> prepare(
                    "10001", "special_melee", Stage.WAIT_GENERIC_TAIL_SOURCE);
            case WAIT_GENERIC_TAIL_SOURCE -> waitForUnit("10001", () -> {
                pressOriginalKey4();
                advance(Stage.WAIT_GENERIC_TAIL_SLOT);
            });
            case WAIT_GENERIC_TAIL_SLOT -> waitForSlot4(
                    () -> advance(Stage.ARM_GENERIC_TAIL_INPUT));
            case ARM_GENERIC_TAIL_INPUT -> afterTicks(1, () -> {
                pressAttackInput();
                advance(Stage.WAIT_GENERIC_TAIL_RESULT);
            });
            case WAIT_GENERIC_TAIL_RESULT -> waitForGenericScriptTail(
                    () -> advance(Stage.PREPARE_UNIT_10005_MAP));
            case PREPARE_UNIT_10005_MAP -> prepare(
                    "10005", "special_map_weapon", Stage.WAIT_UNIT_10005_MAP_SOURCE);
            case WAIT_UNIT_10005_MAP_SOURCE -> waitForUnit("10005", () -> {
                mapCameraInvocationsBefore = dev.capsulearena.client.camera
                        .ArenaSpecialCameraController.sourceScriptInvocations();
                pressOriginalKey4();
                advance(Stage.WAIT_UNIT_10005_MAP_SLOT);
            });
            case WAIT_UNIT_10005_MAP_SLOT -> waitForSlot4(
                    () -> advance(Stage.ARM_UNIT_10005_MAP_INPUT));
            case ARM_UNIT_10005_MAP_INPUT -> afterTicks(1, () -> {
                pressAttackInput();
                advance(Stage.WAIT_UNIT_10005_MAP_RESULT);
            });
            case WAIT_UNIT_10005_MAP_RESULT -> waitForSpecialResult(
                    SpecialAttackFamily.SPECIAL_MAP_WEAPON,
                    SpecialAttackPhase.MAP_WEAPON_VOLUME, 0, 1, () -> {
                        verifyPrimaryTargetDamaged();
                        advance(Stage.WAIT_UNIT_10005_MAP_COMBO);
                    });
            case WAIT_UNIT_10005_MAP_COMBO -> waitForLiteralMapCombo(
                    "3995", () -> advance(Stage.COMPLETE));
            case COMPLETE -> finish();
        };
    }

    private static Integer prepare(String unitId, String fixture, Stage next) {
        PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(unitId, fixture));
        advance(next);
        return null;
    }

    private static Integer waitForUnit(String unitId, Runnable ready) {
        return waitForUnitAndSp(unitId, 30_000, ready);
    }

    private static Integer waitForUnitAndSp(String unitId, int expectedSp, Runnable ready) {
        UnitEntity entity = currentMachine();
        if (entity != null && unitId.equals(entity.getUnitId())
                && entity.getSourceSp() == expectedSp) ready.run();
        return null;
    }

    private static Integer waitForSlot4(Runnable ready) {
        return waitForSlot(3, ready);
    }

    private static Integer waitForSlot(int slot, Runnable ready) {
        UnitEntity entity = currentMachine();
        if (entity != null && entity.getWeaponSlot() == slot) ready.run();
        return null;
    }

    private static Integer waitForSpecialResult(SpecialAttackFamily family,
                                                 SpecialAttackPhase phase,
                                                 int minimumControlledTargets,
                                                 int minimumAffectedTargets,
                                                 Runnable ready) {
        UnitEntity entity = currentMachine();
        if (entity != null
                && entity.getActiveSpecialAttackFamily() == family
                && entity.getSpecialAttackPhase() == phase
                && entity.getLastSpecialSpBefore() == 30_000
                && entity.getLastSpecialSpAfter() == 20_000
                && entity.getSpecialSpConsumeSequence() == 1
                && entity.getSpecialControlledTargetCount() >= minimumControlledTargets
                && entity.getSpecialAffectedTargetCount() >= minimumAffectedTargets) {
            ready.run();
        }
        return null;
    }

    private static void verifyStrikeHeading() {
        UnitEntity unit = currentMachine();
        var player = Minecraft.getInstance().player;
        if (unit == null || player == null) {
            fail("missing local pilot when the melee special landed");
            return;
        }
        float yawGap = net.minecraft.util.Mth.wrapDegrees(player.getYRot() - unit.getYRot());
        float sourcePitch = (float) Math.toRadians(player.getXRot())
                + dev.capsulearena.client.camera.SourceOrbitCamera.DEFAULT_PITCH;
        ArenaEvidenceCapture.still("melee-special-strike-camera");
        CapsuleArena.LOGGER.info("[Arena melee camera facing] strike body={} pilot={} sourcePitch={}",
                unit.getYRot(), player.getYRot(), sourcePitch);
        if (Math.abs(yawGap) > 0.01f || Math.abs(sourcePitch) > 0.0002f)
            fail("the melee special strike did not realign the pilot's heading and pitch");
    }

    private static Integer afterTicks(int ticks, Runnable action) {
        if (stageTicks >= ticks) action.run();
        return null;
    }

    private static void pressOriginalKey4() {
        Minecraft minecraft = Minecraft.getInstance();
        KeyMapping key4 = minecraft.options.keyHotbarSlots[3];
        if (key4.getKey().getValue() != GLFW.GLFW_KEY_4) {
            fail("registered hotbar slot 4 is not physical key 4");
            return;
        }
        KeyMapping.click(key4.getKey());
    }

    private static void pressOriginalKey2() {
        Minecraft minecraft = Minecraft.getInstance();
        KeyMapping key2 = minecraft.options.keyHotbarSlots[1];
        if (key2.getKey().getValue() != GLFW.GLFW_KEY_2) {
            fail("registered hotbar slot 2 is not physical key 2");
            return;
        }
        KeyMapping.click(key2.getKey());
    }

    private static void pressAttackInput() {
        ArenaRuntimeTests.pressPrimaryAttack();
    }

    private static void verifyPrimaryTargetDamaged() {
        UnitEntity entity = currentMachine();
        verifyPrimaryTargetDamaged(entity == null ? -1 : entity.getSpecialPrimaryTargetId());
    }

    private static void verifyPrimaryTargetDamaged(int targetId) {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity entity = currentMachine();
        if (entity == null || minecraft.level == null) {
            fail("missing client mech/world while verifying special target");
            return;
        }
        Entity target = minecraft.level.getEntity(targetId);
        // A capture only retains its damage until the cinematic final; other families have hit.
        // Each target is compared with its own full health: the durable fixture's 5000 base is
        // capped at Minecraft's MAX_HEALTH limit, and the primary may be a different fixture.
        boolean captureOnly=entity.getActiveSpecialAttackFamily()==SpecialAttackFamily.SPECIAL_MELEE
                ||entity.getActiveSpecialAttackFamily()==SpecialAttackFamily.SPECIAL_RANGED;
        if (!(target instanceof LivingEntity living)
                || living.getHealth() <= 0.0f
                ||(captureOnly?living.getHealth()!=living.getMaxHealth():living.getHealth()>=living.getMaxHealth())) {
            fail("special target HP differs from its source capture/damage phase: target="
                    + (target == null ? "none" : target.getId() + " " + target.getType())
                    + (target instanceof LivingEntity l ? " health=" + l.getHealth() + "/" + l.getMaxHealth() : "")
                    + " capture=" + captureOnly);
        }
    }

    private static void verifyMapVolumeVictims() {
        var mc = Minecraft.getInstance();
        var attacker = currentMachine();
        if (mc.level == null || attacker == null) {
            fail("missing map volume scene"); return;
        }
        int inside = 0, outside = 0;
        // Tags are server-only entity metadata, not vanilla synced data.
        // Use this controlled fixture's live type/positions for the observation.
        for (var cow : mc.level.getEntitiesOfClass(
                net.minecraft.world.entity.animal.Cow.class, attacker.getBoundingBox().inflate(24))) {
            if (Math.abs(cow.getX() - attacker.getX()) < 1.5 && cow.getZ()-attacker.getZ() > 8) {
                inside++;
                if (cow.getHealth() >= cow.getMaxHealth()) {
                    fail("far map volume cow did not receive synchronized damage"); return;
                }
            } else if (cow.getX()-attacker.getX() > 2 && cow.getZ()-attacker.getZ() < 7) {
                outside++;
                if (cow.getHealth() != cow.getMaxHealth()) {
                    fail("out-of-width cow received explosion-sphere damage"); return;
                }
            }
        }
        if (inside != 1 || outside != 1) {fail("map volume live victim inventory incomplete"); return;}
        CapsuleArena.LOGGER.info("[Arena map volume client] alongRayVictims=2 outsideWidthUntouched={} nativePixels=false",
                outside == 1);
    }

    private static Integer waitForMode3TargetSp(Runnable ready) {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity attacker = currentMachine();
        if (attacker == null || minecraft.level == null) return null;
        for (UnitEntity target : minecraft.level.getEntitiesOfClass(
                UnitEntity.class, attacker.getBoundingBox().inflate(24.0),
                candidate -> candidate != attacker)) {
            if (stageTicks % 40 == 0) {
                CapsuleArena.LOGGER.info(
                        "[ArenaBareMetalSpecialTest] mode3 probe attackerPos={} targetPos={} targetSp={} health={} shotSoundSequence={}",
                        attacker.position(), target.position(), target.getSourceSp(),
                        target.getHealth(), attacker.getWeaponSoundSequence());
            }
            if (target.getSourceUnitSpCase3BonusRaw() == 180
                    && target.isSourceUnitSpRuntimeConsumed()
                    &&target.getSourceSpReceivedDamageRaw()>0
                    &&target.getSourceSpReceivedDamageRaw()==Math.round((target.getMaxHealth()-target.getHealth())/.04f)
                    &&target.getSourceSpReceivedBaseRaw()==target.getSourceSpReceivedDamageRaw()*800/1000
                    &&target.getSourceSpReceivedGainRaw()==target.getSourceSpReceivedBaseRaw()
                    &&target.getSourceSp()==target.getSourceSpReceivedGainRaw()+180
                    &&attacker.getSourceSpReportedPacketSequence()==1
                    &&attacker.getSourceSpReportedGainRaw()==attacker.getSourceSpReportedDamageRaw()*1100/1000
                    &&attacker.getSourceSp()==attacker.getSourceSpReportedGainRaw()
                    && target.getHealth() < target.getMaxHealth()) {
                CapsuleArena.LOGGER.info(
                        "[ArenaBareMetalSpecialTest] mode3 target={} physicalKey2 SP=HPmode1+SkillPart10(180)->{} health={}",
                        target.getId(), target.getSourceSp(), target.getHealth());
                CapsuleArena.LOGGER.info("[Arena ordinary SP client] physicalKey2=true casterReported={} casterGain={} casterSP={} packetCount={} victimActual={} victimBase={} victimGain={} mode3=180 victimSP={} victimHealthBefore={} victimHealthAfter={}",
                        attacker.getSourceSpReportedDamageRaw(),attacker.getSourceSpReportedGainRaw(),
                        attacker.getSourceSp(),attacker.getSourceSpReportedPacketSequence(),
                        target.getSourceSpReceivedDamageRaw(),target.getSourceSpReceivedBaseRaw(),
                        target.getSourceSpReceivedGainRaw(),target.getSourceSp(),target.getMaxHealth(),target.getHealth());
                ready.run();
                break;
            }
        }
        return null;
    }

    private static void verifyAttackerSpecialStatus() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity attacker = currentMachine();
        if (attacker == null || minecraft.level == null) {
            fail("missing client mech/world while verifying source special states");
            return;
        }
        if (attacker.getCurrentSourceUnitStatus() != SourceUnitHurtState.SPECIAL) {
            fail("cinematic attacker did not synchronize source UnitHurtState 3");
        }
    }

    private static void verifyMapWeaponHurtType() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity attacker = currentMachine();
        if (attacker == null || minecraft.level == null) {
            fail("missing client mech/world while verifying map-weapon hurt type");
            return;
        }
        Entity target = minecraft.level.getEntity(attacker.getSpecialPrimaryTargetId());
        if (!(target instanceof UnitEntity victim)) {
            fail("map weapon primary target was not the expected unit");
            return;
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalSpecialTest] mapVictim={} hurtTypeRaw={} sourceStatus={} fsm={} health={}",
                victim.getId(), victim.getLastHurtTypeRaw(),
                victim.getLastUnitHurtState().getSourceRaw(),
                victim.getSyncedAttackFsmState(), victim.getHealth());
        if (victim.getLastHurtTypeRaw() != 1
                || victim.getLastUnitHurtState() != SourceUnitHurtState.NORMAL
                || victim.getSyncedAttackFsmState() != AttackState.HURT_FLINCH) {
            fail("map weapon did not synchronize raw hurt type 1 as ordinary HurtInit");
            return;
        }
    }

    private static Integer waitForRenderedSpecialVictim(Runnable ready) {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity attacker = currentMachine();
        if (attacker == null || minecraft.level == null) return null;
        for (UnitEntity target : minecraft.level.getEntitiesOfClass(
                UnitEntity.class, attacker.getBoundingBox().inflate(32.0),
                candidate -> candidate != attacker)) {
            AnimationSlot rendered = UnitMeshRenderer.lastRenderedAnimationSlot(target.getId());
            if (target.getCurrentSourceUnitStatus() == SourceUnitHurtState.SPECIAL_HURT
                    && target.getSyncedAttackFsmState() == AttackState.SPECIAL_HURT
                    && rendered == AnimationSlot.HURT_SPECIAL) {
                if (stage == Stage.WAIT_RANGED_RENDER) rangedVictimId = target.getId();
                CapsuleArena.LOGGER.info(
                        "[ArenaBareMetalSpecialTest] victim={} sourceStatus=4 fsm={} renderedSlot={}",
                        target.getId(), target.getSyncedAttackFsmState(), rendered.getId());
                ready.run();
                break;
            }
        }
        return null;
    }

    private static Integer waitForAttackerAnimation(String animationId, Runnable ready) {
        UnitEntity attacker = currentMachine();
        if (attacker == null) return null;
        var rendered = UnitMeshRenderer.lastRenderedAnimation(attacker.getId());
        if (rendered != null && rendered.getPath().endsWith(
                "/" + animationId + ".ani")) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalSpecialTest] unit={} rendered script tail ANI {}",
                    attacker.getUnitId(), animationId);
            ready.run();
        }
        return null;
    }

    private static Integer waitForRangedFinish(Runnable ready) {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity attacker = currentMachine();
        if (attacker == null || minecraft.level == null) return null;
        Entity target = minecraft.level.getEntity(rangedVictimId);
        AnimationSlot rendered = target != null
                ? UnitMeshRenderer.lastRenderedAnimationSlot(target.getId()) : null;
        if (target instanceof UnitEntity victim
                && attacker.getSyncedAttackFsmState() == AttackState.IDLE
                && attacker.getSpecialControlledTargetCount() == 0
                && victim.getCurrentSourceUnitStatus() == SourceUnitHurtState.KNOCKDOWN
                && victim.getSyncedAttackFsmState() == AttackState.KNOCKDOWN
                && (rendered == AnimationSlot.KNOCKDOWN || rendered == AnimationSlot.KNOCKDOWN_BACK)
                && !dev.capsulearena.client.camera.ArenaSpecialCameraController.active()) {
            if (!(victim.getHealth() < rangedVictimHealthBeforeFinish)) {
                fail("message5 final packet did not apply the one cinematic HP submission");
            }
            if(dev.capsulearena.client.camera.ArenaSpecialCameraController.cleanupCount()
                    <=rangedSpecialCameraCleanupBefore)fail("scripted special camera session did not clean up on attack completion");
            if (rangedCowSamples < 60 || rangedCowMaximumDrift >= 1.0E-5)
                fail("AI-enabled cinematic cow lacked a stable client motion window: samples="
                        + rangedCowSamples + " drift=" + rangedCowMaximumDrift);
            CapsuleArena.LOGGER.info("[ArenaBareMetalSpecialTest] cinematicMob victim={} aiEnabled=true samples={} maxDrift={}",
                    rangedCowId, rangedCowSamples, rangedCowMaximumDrift);
            saveRangedCowMotion();
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalSpecialTest] PASS ranged capture preserves HP; message5 final HP + local state2; complete script cleans camera");
            ready.run();
        }
        return null;
    }

    private static void observeRangedCowMotion() {
        if (stage != Stage.WAIT_RANGED_RENDER && stage != Stage.WAIT_RANGED_SCRIPT_TAIL
                && stage != Stage.WAIT_RANGED_FINISH) return;
        Minecraft mc = Minecraft.getInstance();
        UnitEntity attacker = currentMachine();
        if (mc.level == null || attacker == null
                || attacker.getSpecialAttackPhase() != SpecialAttackPhase.CINEMATIC
                || attacker.getSpecialControlledTargetCount()==0) return;
        if (rangedCowId < 0) {
            var cows = mc.level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class,
                    attacker.getBoundingBox().inflate(32.0), cow -> cow.isAlive()
                            && attacker.getSpecialAffectedTargetIds().contains(cow.getId()));
            if (cows.size() != 1) return;
            rangedCowId = cows.getFirst().getId();
        }
        Entity entity = mc.level.getEntity(rangedCowId);
        if (!(entity instanceof net.minecraft.world.entity.animal.Cow cow) || cow.isNoAi()) {
            fail("cinematic cow fixture must remain alive with its original enabled AI flag");
            return;
        }
        // Allow only the initial vanilla three-tick position interpolation and
        // damage/metadata arrival to settle; never reset the observed anchor.
        if (++rangedCowSettleTicks <= 8) return;
        if (rangedCowAnchor == null) {
            rangedCowAnchor = cow.position();
            rangedCowCaptureHealth = cow.getHealth();
        }
        // The capture holds the cow until the cinematic's final HP submission (message 5). That
        // hit's knockback can land while the phase still reads CINEMATIC; it is not capture drift.
        if (cow.getHealth() < rangedCowCaptureHealth) return;
        rangedCowMaximumDrift = Math.max(rangedCowMaximumDrift,
                cow.position().distanceTo(rangedCowAnchor));
        rangedCowSamples++;
        rangedCowRows.add(new CowMotionRow(mc.player.tickCount, attacker.getId(), cow.getId(),
                cow.getX(), cow.getY(), cow.getZ(), cow.getHealth(), cow.isNoAi()));
    }

    private record CowMotionRow(int clientTick, int owner, int victim,
                                double x, double y, double z, float health, boolean noAi) {}

    private static void saveRangedCowMotion() {
        try {
            var root = java.nio.file.Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, "."));
            var path = root.resolve(("run/"+ContentIdentity.researchPrefix()+"tests/cinematic-victim-motion-") + java.util.UUID.randomUUID() + ".json");
            java.nio.file.Files.createDirectories(path.getParent());
            java.nio.file.Files.writeString(path, new com.google.gson.GsonBuilder().setPrettyPrinting().create()
                    .toJson(java.util.Map.of("schemaVersion", 1, "scenario", "runtime_input_specials",
                            "samples", rangedCowSamples, "maximumDrift", rangedCowMaximumDrift,
                            "rows", java.util.List.copyOf(rangedCowRows))) + "\n");
            CapsuleArena.LOGGER.info("[Arena cinematic victim motion] samples={} maxDrift={} artifact={}",
                    rangedCowSamples, rangedCowMaximumDrift, root.relativize(path).toString().replace('\\', '/'));
        } catch (Exception exception) {
            fail("could not save actual client cinematic mob motion: " + exception);
        }
    }

    private static boolean verifyRangedSpecialCamera() {
        if(!dev.capsulearena.client.camera.ArenaSpecialCameraController.active()
                || dev.capsulearena.client.camera.ArenaSpecialCameraController.sourceWeaponId()!=43005
                || dev.capsulearena.client.camera.ArenaSpecialCameraController.appliedFrames()<=rangedSpecialCameraFramesBefore
                || dev.capsulearena.client.camera.ArenaSpecialCameraController.sourceScriptInvocations()<=rangedSpecialCameraInvocationsBefore
                || dev.capsulearena.client.camera.ArenaSpecialCameraController.sessionStarts()<=rangedSpecialCameraSessionsBefore
                || dev.capsulearena.client.camera.ArenaSpecialCameraController.lastCameraCallCount()<=0) {
            return false; // The unchanged stage timeout remains fail-closed.
        } else {
            CapsuleArena.LOGGER.info("[ArenaBareMetalSpecialTest] scripted camera weapon=43005 frames={} sourceInvocations={} cameraCalls={}",
                    dev.capsulearena.client.camera.ArenaSpecialCameraController.appliedFrames()-rangedSpecialCameraFramesBefore,
                    dev.capsulearena.client.camera.ArenaSpecialCameraController.sourceScriptInvocations()-rangedSpecialCameraInvocationsBefore,
                    dev.capsulearena.client.camera.ArenaSpecialCameraController.lastCameraCallCount());
            return true;
        }
    }

    private static Integer waitForUnit10020SwordPlay(Runnable ready) {
        UnitEntity attacker = currentMachine();
        if (attacker == null) return null;
        long draws = ArenaSwordLightRuntime.renderedDrawCount(attacker.getId());
        if (stageTicks % 20 == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalSpecialTest] sword probe unit={} token={} state={} playing={} constructed={} renderable={} draws={} baseline={}",
                    attacker.getUnitId(), attacker.getCombatAnimationToken(),
                    attacker.getSyncedAttackFsmState(),
                    attacker.isSourceSwordLightPlaying(),
                    ArenaSwordLightRuntime.constructedTrailCount(attacker.getId()),
                    ArenaSwordLightRuntime.hasRenderableTrail(attacker.getId()),
                    draws, unit10020InitialSwordDraws);
        }
        if (attacker.getSyncedAttackFsmState() == AttackState.SPECIAL_MELEE_ATTACK
                && "sp_melee_script1".equals(attacker.getCombatAnimationToken())
                && attacker.isSourceSwordLightPlaying()
                && ArenaSwordLightRuntime.constructedTrailCount(attacker.getId()) == 1) {
            unit10020FirstPlayDraws = draws;
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalSpecialTest] sword timeline action0 Play token={} draws={} pairs={}",
                    attacker.getCombatAnimationToken(), draws,
                    ArenaSwordLightRuntime.renderablePairCount(attacker.getId()));
            ready.run();
        }
        return null;
    }

    private static Integer waitForUnit10020SwordStop(Runnable ready) {
        UnitEntity attacker = currentMachine();
        if (attacker != null
                && "sp_melee_script2".equals(attacker.getCombatAnimationToken())
                && !attacker.isSourceSwordLightPlaying()) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalSpecialTest] sword timeline action1 Stop token={} fadingRenderable={}",
                    attacker.getCombatAnimationToken(),
                    ArenaSwordLightRuntime.hasRenderableTrail(attacker.getId()));
            ready.run();
        }
        return null;
    }

    private static Integer waitForUnit10020SwordReplay(Runnable ready) {
        UnitEntity attacker = currentMachine();
        if (attacker == null) return null;
        long draws = ArenaSwordLightRuntime.renderedDrawCount(attacker.getId());
        if ("sp_melee_script3".equals(attacker.getCombatAnimationToken())
                && attacker.isSourceSwordLightPlaying()
                && ArenaSwordLightRuntime.constructedTrailCount(attacker.getId()) == 1) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalSpecialTest] sword timeline action2 Play token={} draws={} pairs={}",
                    attacker.getCombatAnimationToken(), draws,
                    ArenaSwordLightRuntime.renderablePairCount(attacker.getId()));
            ready.run();
        }
        return null;
    }

    private static Integer waitForUnit10020SwordTail(Runnable ready) {
        UnitEntity attacker = currentMachine();
        if (attacker == null) return null;
        int remaining = attacker.getSourceScriptPostSequenceTicksRemaining();
        if (remaining >= 1 && remaining <= 5) {
            if (!attacker.isSourceSwordLightPlaying()
                    || attacker.getSyncedAttackFsmState()
                    != AttackState.SPECIAL_MELEE_ATTACK) {
                fail("unit 10020 delayed Stop fired before the native post-sequence deadline");
                ready.run();
                return null;
            }
            unit10020TailCountdownMask |= 1 << remaining;
        }
        if (attacker.getSyncedAttackFsmState() == AttackState.IDLE) {
            if (!tailMaskCoversSynchronizedWindow(unit10020TailCountdownMask)) {
                fail("unit 10020 client did not observe a synchronized high-to-low tail window: mask="
                        + unit10020TailCountdownMask);
            }
            if (attacker.isSourceSwordLightPlaying()) {
                fail("unit 10020 deadline Stop did not clear the synchronized client latch");
            }
            ready.run();
        }
        return null;
    }

    private static Integer waitForUnit10020SwordFade(Runnable ready) {
        UnitEntity attacker = currentMachine();
        if (attacker == null) return null;
        if (!ArenaSwordLightRuntime.hasRenderableTrail(attacker.getId())) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalSpecialTest] sword timeline PASS unit=10020 physicalKey4 actionPlayStopReplay tailMask={} constructed=1 GPUdraws={} finalRenderable=false",
                    unit10020TailCountdownMask,
                    ArenaSwordLightRuntime.renderedDrawCount(attacker.getId()));
            ready.run();
        }
        return null;
    }

    private static Integer waitForGenericScriptTail(Runnable ready) {
        UnitEntity attacker = currentMachine();
        if (attacker == null) return null;
        var key4 = attacker.getUnitDefinition().getCombatWeapon(3);
        if (key4 == null
                || key4.getSourceSwordLightTimeline().isDeclared()
                || key4.getSourceScriptPostSequenceHoldTicks20() != 5) {
            fail("generic script-tail fixture did not load a non-sword 250 ms profile");
            ready.run();
            return null;
        }
        int remaining = attacker.getSourceScriptPostSequenceTicksRemaining();
        if (remaining >= 1 && remaining <= 5) {
            if (attacker.getSyncedAttackFsmState()
                    != AttackState.SPECIAL_MELEE_ATTACK) {
                fail("generic script tail left its special state before the deadline");
                ready.run();
                return null;
            }
            genericTailCountdownMask |= 1 << remaining;
        }
        if (attacker.getSyncedAttackFsmState() == AttackState.IDLE
                && genericTailCountdownMask != 0) {
            if (!tailMaskCoversSynchronizedWindow(genericTailCountdownMask)) {
                fail("generic non-sword client did not observe a synchronized high-to-low tail window: mask="
                        + genericTailCountdownMask);
            }
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalSpecialTest] generic script tail PASS unit=10001 physicalKey4 tailMask={} swordTimeline=false",
                    genericTailCountdownMask);
            ready.run();
        }
        return null;
    }

    /**
     * A map special whose weapon data also names a script plays only its literal map actions and
     * runs no script camera: the map path (0x6B92A0 case 3 -> 0x6C7040 -> 0x6C73B0) never reaches
     * the script runner 0x691850.
     */
    private static Integer waitForLiteralMapCombo(String comboAnimationId, Runnable ready) {
        UnitEntity attacker = currentMachine();
        if (attacker == null) return null;
        String token = attacker.getCombatAnimationToken();
        if (token != null && token.contains("_script")) {
            fail("map special of unit " + attacker.getUnitId() + " played a script action: " + token);
            ready.run();
            return null;
        }
        if (dev.capsulearena.client.camera.ArenaSpecialCameraController.sourceScriptInvocations()
                != mapCameraInvocationsBefore) {
            fail("map special of unit " + attacker.getUnitId() + " ran its script camera");
            ready.run();
            return null;
        }
        var rendered = UnitMeshRenderer.lastRenderedAnimation(attacker.getId());
        if (rendered == null || !rendered.getPath().endsWith("/" + comboAnimationId + ".ani")) return null;
        if (stage == Stage.WAIT_UNIT_10005_MAP_COMBO && Boolean.getBoolean("capsulearena.tests.mapHeading")
                && !observeMapHeading(attacker)) return null;
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalSpecialTest] literal map PASS unit={} comboAni={} scriptCamera=0",
                attacker.getUnitId(), comboAnimationId);
        ready.run();
        return null;
    }

    private static boolean observeMapHeading(UnitEntity attacker) {
        if (!attacker.isSourceCameraInputEnabled()) return false;
        var sample = UnitMeshRenderer.lastRenderedHeading(attacker);
        if (sample == null) return false;
        if (mapHeadingInputUpdate < 0) {
            ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
            var mouse = (SourceMouseTestAccess)(Object)Minecraft.getInstance().mouseHandler;
            mouse.capsulearena$injectMouseMotion(180.0, 0.0, 1.0 / 30.0);
            mapHeadingInputUpdate = ArenaMouseInputController.nativeUpdates();
            mapHeadingDrawBefore = sample.drawSequence();
            return false;
        }
        if (sample.drawSequence() <= mapHeadingDrawBefore || sample.sourceInputUpdate() < mapHeadingInputUpdate)
            return false;
        float expected = (float)Math.toDegrees(sample.sourceYawRadians());
        float difference = Math.abs(net.minecraft.util.Mth.wrapDegrees(sample.drawn() - expected));
        ArenaEvidenceCapture.still("map-weapon-live-heading");
        CapsuleArena.LOGGER.info("[Arena special map heading] drawn={} mouse={} difference={} shared={} sourceUpdate={}",
                sample.drawn(), expected, difference, sample.sourceMouseOwned(), sample.sourceInputUpdate());
        if (!sample.sourceMouseOwned() || difference > 0.01f)
            fail("map-weapon mesh did not use the current admitted mouse heading");
        releaseMapHeadingProbe();
        return true;
    }

    private static void releaseMapHeadingProbe() {
        if (mapHeadingInputUpdate >= 0) ArenaMouseInputController.endDeterministicTest();
        mapHeadingInputUpdate = -1;
    }

    private static boolean tailMaskCoversSynchronizedWindow(int mask) {
        int sourceValues = mask & 0x3E;
        boolean high = (sourceValues & ((1 << 4) | (1 << 5))) != 0;
        boolean low = (sourceValues & ((1 << 1) | (1 << 2))) != 0;
        return Integer.bitCount(sourceValues) >= 3 && high && low;
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalSpecialTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalSpecialTest] {}", message);
    }

    private static Integer finish() {
        releaseMapHeadingProbe();
        if(admissionTrace==null||admissionTrace.finish()!=0)fail("camera action-admission trace failed");
        if(focusedFlight())verifyAndSaveFlight();
        if (!focusedFlight() && failures == 0 && (!ArenaBareMetalCursorFeedbackCapture.captured("map-combo-hidden")
                || !ArenaBareMetalCursorFeedbackCapture.captured("map-release-visible")
                || ArenaBareMetalCursorFeedbackCapture.failures() != 0))
            fail("map combo cursor suppression/release was not rendered correctly");
        if (failures == 0 && (checkedActionStarts < (focusedFlight()?4:8) || checkedActionDraws < 20)) {
            fail("missing actual multi-frame special action trace");
        }
        if (failures == 0) {
            CapsuleArena.LOGGER.info("[ArenaBareMetalSpecialTest] actionStarts={} observedActionTicks={} unexpectedSwapDraws=0 rewinds=0",
                    checkedActionStarts, checkedActionDraws);
            if(!focusedFlight())CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalSpecialTest] PASS physical key 4 rejects SP0, then fullSP30000->20000 + attack -> melee/ranged state3/state4 hurt_special + ranged ANI 3404 + map raw1 ordinary HurtInit + literal map combos 7509/3995 without script + unit 10020 Play/Stop/Play constructed sword controller and complete 5..1 script tail; physical key2 reported caster mode0 + actualHP victim mode1 + target SkillPart+0x10 mode3 SP +180");
        }
        return failures;
    }

    /** Snapshot on the actual ServerLevel thread; never manufacture a hit or FSM state. */
    private static void observeFlight(){
        if(!focusedFlight())return;
        if(!flightObserverRegistered){
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    (net.neoforged.neoforge.event.tick.ServerTickEvent.Post event)->recordFlightServerTick(event.getServer()));
            flightObserverRegistered=true;
        }
        for(com.google.gson.JsonObject row;(row=flightSamples.poll())!=null;)flightRows.add(row);
        var owner=currentMachine();
        flightObservedOwner=owner!=null&&stage.ordinal()>=Stage.ARM_RANGED_INPUT.ordinal()&&stage!=Stage.COMPLETE?owner.getId():-1;
        if(owner!=null&&flightObservedOwner>=0&&owner.getSpecialAttackPhase()!=SpecialAttackPhase.CINEMATIC){
            var row=new com.google.gson.JsonObject();row.addProperty("clientTick",owner.tickCount);
            row.addProperty("slot",owner.getWeaponSlot());row.addProperty("fresh",dev.capsulearena.client.MechVfx.hasFreshWeaponSamples(owner));
            row.add("members",new com.google.gson.Gson().toJsonTree(dev.capsulearena.client.MechVfx.getWeaponMembers(owner,3)));
            row.add("muzzle",new com.google.gson.Gson().toJsonTree(dev.capsulearena.client.MechVfx.getWeaponSnapshot(owner,3)));
            row.addProperty("renderedModel",String.valueOf(UnitMeshRenderer.lastRenderedModel(owner.getId())));
            row.addProperty("renderedAnimation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(owner.getId())));
            row.addProperty("renderedFrame",UnitMeshRenderer.lastRenderedAnimationFrame(owner.getId()));
            row.addProperty("sourceUpdates",owner.getOwnerAxisActionSourceUpdate());
            row.addProperty("animationToken",owner.getCombatAnimationToken());
            row.add("preparationDraw",new com.google.gson.Gson().toJsonTree(UnitMeshRenderer.rangedPreparationClock(owner)));
            flightClientPoseRows.add(row);
        }
    }

    private static void recordFlightServerTick(net.minecraft.server.MinecraftServer server){
            if(!focusedFlight()||flightObservedOwner<0)return;
            var level=server.overworld();
            if(!(level.getEntity(flightObservedOwner) instanceof UnitEntity actor)||actor.tickCount==lastFlightServerTick)return;
            lastFlightServerTick=actor.tickCount;
            var row=new com.google.gson.JsonObject();row.addProperty("tick",actor.tickCount);
            row.addProperty("phase",actor.getSpecialAttackPhase().name());
            row.addProperty("releaseTick",actor.getAttackFSM().getActiveReleaseTick());
            row.addProperty("releaseProducer",actor.getAttackFSM().getActiveReleaseTimingProducer());
            row.addProperty("affected",actor.getSpecialAffectedTargetCount());
            row.addProperty("finalSubmitted",actor.isSourceCinematicFinalSubmitted());
            row.addProperty("finalSourceUpdate",actor.getSourceCinematicFinalSourceUpdate());
            row.addProperty("finalAcceptedTargets",actor.getSourceCinematicFinalAcceptedTargets());
            row.addProperty("sourceUpdates",actor.getOwnerAxisActionSourceUpdate());
            row.add("transport",new com.google.gson.Gson().toJsonTree(actor.getSourceWeaponPoseTransportObservation()));
            row.add("poseBank",new com.google.gson.Gson().toJsonTree(actor.getSourceWeaponPoseBankObservation(3)));
            row.add("consumedPose",new com.google.gson.Gson().toJsonTree(actor.getSourceWeaponMemberSnapshot(3,0,8)));
            row.add("releasePose",new com.google.gson.Gson().toJsonTree(actor.getSourceRangedReleasePose()));
            row.add("releaseStart",new com.google.gson.Gson().toJsonTree(actor.getSourceRangedReleaseStart()));
            row.add("ownerPosition",new com.google.gson.Gson().toJsonTree(java.util.List.of(actor.getX(),actor.getY(),actor.getZ())));
            row.add("combatOrigin",new com.google.gson.Gson().toJsonTree(actor.getSourceCombatOrigin()));
            var targets=level.getEntitiesOfClass(UnitEntity.class,actor.getBoundingBox().inflate(60),
                    target->target!=actor&&target.getTags().contains(ArenaTestFixtures.TAG));
            if(!targets.isEmpty())row.addProperty("victimHp",targets.getFirst().getHealth());
            var projectile=level.getEntity(actor.getSourceRangedSpecialProjectileId());
            if(projectile instanceof dev.capsulearena.entity.ArenaProjectileEntity p){
                row.addProperty("missile",p.getId());row.addProperty("moving",p.isMovingDelivery());
                row.addProperty("speedRaw",p.getBaseSpeedRateRaw());
                row.add("position",new com.google.gson.Gson().toJsonTree(java.util.List.of(p.getX(),p.getY(),p.getZ())));
            }
            flightSamples.add(row);
    }

    /** Called after production world/stage drawing; bounded compressed PNGs, no alternate renderer. */
    public static void captureFlightFrame(){
        if(!Boolean.getBoolean("capsulearena.tests.enabled")||!focusedFlight()||stage==Stage.COMPLETE)return;
        var actor=currentMachine();
        if(actor==null||actor.getSyncedAttackFsmState()!=AttackState.SPECIAL_RANGED_ATTACK||actor.tickCount==flightCapturedTick)return;
        flightCapturedTick=actor.tickCount;
        if(flightFrames.size()>=240){flightCaptureFailures++;return;}
        try(var pixels=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            java.nio.file.Files.createDirectories(flightOutput);
            var path=flightOutput.resolve("frame-"+actor.tickCount+".png");pixels.writeToFile(path);
            var row=new com.google.gson.JsonObject();row.addProperty("tick",actor.tickCount);
            row.addProperty("phase",actor.getSpecialAttackPhase().name());
            row.addProperty("animation",actor.getCombatAnimationId());
            row.addProperty("path",path.toAbsolutePath().toString());
            row.addProperty("sha256",java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(java.nio.file.Files.readAllBytes(path))));flightFrames.add(row);
        }catch(Exception error){flightCaptureFailures++;CapsuleArena.LOGGER.error("special flight capture",error);}
    }

    private static void verifyAndSaveFlight(){
        try{
            var pending=new java.util.ArrayList<com.google.gson.JsonObject>();
            float previous=Float.NaN;int hpDrops=0;
            for(var value:flightRows){var row=value.getAsJsonObject();
                if(row.has("missile")&&row.get("moving").getAsBoolean()){
                    pending.add(row);
                    if(row.get("affected").getAsInt()!=0||row.get("speedRaw").getAsInt()!=80)fail("precontact freeze or wrong speed");
                    if(!row.get("releaseProducer").getAsString().equals("source-ranged-special-preparation-ATTACK_POINT")
                            ||row.get("releaseTick").getAsInt()!=11)fail("wrong actual preparation release clock");
                }
                if(row.has("victimHp")){float hp=row.get("victimHp").getAsFloat();
                    if(Float.isFinite(previous)&&hp<previous){hpDrops++;if(row.has("missile")
                            ||!row.get("finalSubmitted").getAsBoolean())fail("damage before source cinematic message5 final submission");}previous=hp;}
            }
            if(pending.size()<2||hpDrops!=1||flightCaptureFailures!=0||flightFrames.size()<40)fail("incomplete actual flight/contact/frame window");
            if(!pending.isEmpty()){
                var birth=pending.getFirst();var source=birth.getAsJsonObject("releasePose");var start=birth.getAsJsonObject("releaseStart");
                if(source==null||source.get("nodeAbsent").getAsBoolean()||!source.get("node").getAsString().equals("mega beam_01")
                        ||source.get("sourceUpdate").getAsInt()!=31||source.get("sourceFrame").getAsFloat()!=30.5f)
                    fail("actual release did not consume its point's literal model node");
                if(start==null)fail("actual release position missing");
                else{
                    var position=birth.getAsJsonArray("position");var origin=birth.getAsJsonObject("combatOrigin");double error=0,separation=0;
                    for(int i=0;i<3;i++){String axis=new String[]{"x","y","z"}[i];
                        error+=Math.pow(position.get(i).getAsDouble()-start.get(axis).getAsDouble(),2);
                        separation+=Math.pow(origin.get(axis).getAsDouble()-start.get(axis).getAsDouble(),2);}
                    if(Math.sqrt(error)>1e-8||Math.sqrt(separation)<.5)fail("actual missile birth fell back to origin or differs from its source node");
                }
            }
            double travel=0;
            if(pending.size()>1){var first=pending.getFirst().getAsJsonArray("position");var last=pending.getLast().getAsJsonArray("position");
                for(int i=0;i<3;i++)travel+=Math.pow(last.get(i).getAsDouble()-first.get(i).getAsDouble(),2);
                travel=Math.sqrt(travel);if(travel<8)fail("fixture lacks a measured distant flight window");}
            var result=new com.google.gson.JsonObject();result.addProperty("scenario",FLIGHT_SCENARIO);result.addProperty("passed",failures==0);
            result.addProperty("pendingSamples",pending.size());result.addProperty("pendingTravelBlocks",travel);
            result.addProperty("hpDropCount",hpDrops);result.addProperty("captureFailures",flightCaptureFailures);
            result.addProperty("scope","actual Minecraft key/C2S/ServerLevel flight/contact/cinematic and production framebuffer; not original runtime parity");
            result.add("serverRows",flightRows);result.add("frames",flightFrames);result.add("clientPoseRows",flightClientPoseRows);
            java.nio.file.Files.createDirectories(flightOutput);
            java.nio.file.Files.writeString(flightOutput.resolve("trace.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(result)+"\n");
            var root=java.nio.file.Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();
            for(var value:flightFrames){var frame=value.getAsJsonObject();var artifact=new com.google.gson.JsonObject();
                artifact.addProperty("path",root.relativize(java.nio.file.Path.of(frame.get("path").getAsString())).toString().replace('\\','/'));artifact.addProperty("sha256",frame.get("sha256").getAsString());flightArtifacts.add(artifact);}
            var artifact=new com.google.gson.JsonObject();artifact.addProperty("path",root.relativize(flightOutput.resolve("trace.json").toAbsolutePath()).toString().replace('\\','/'));
            artifact.addProperty("sha256",java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(java.nio.file.Files.readAllBytes(flightOutput.resolve("trace.json")))));flightArtifacts.add(artifact);
            CapsuleArena.LOGGER.info("[Arena special flight] passed={} pending={} travel={} hpDrops={} frames={} artifact={}",failures==0,pending.size(),travel,hpDrops,flightFrames.size(),flightOutput);
        }catch(Exception error){fail("flight trace save/verify: "+error);}
    }

    private enum Stage {
        PREPARE_MODE3,
        WAIT_MODE3_SOURCE,
        WAIT_MODE3_SLOT,
        ARM_MODE3_INPUT,
        WAIT_MODE3_RESULT,
        PREPARE_REJECT,
        WAIT_REJECT_SOURCE,
        WAIT_REJECT_SLOT,
        ARM_REJECT_INPUT,
        WAIT_REJECT_RESULT,
        PREPARE_MELEE,
        WAIT_MELEE_SOURCE,
        WAIT_MELEE_SLOT,
        ARM_MELEE_INPUT,
        WAIT_MELEE_RESULT,
        WAIT_MELEE_POSITION,
        WAIT_MELEE_RENDER,
        PREPARE_RANGED,
        WAIT_RANGED_SOURCE,
        WAIT_RANGED_SLOT,
        ARM_RANGED_INPUT,
        WAIT_RANGED_RESULT,
        WAIT_RANGED_RENDER,
        WAIT_RANGED_SCRIPT_TAIL,
        WAIT_RANGED_FINISH,
        PREPARE_MAP_WEAPON,
        WAIT_MAP_WEAPON_SOURCE,
        WAIT_MAP_WEAPON_SLOT,
        ARM_MAP_WEAPON_INPUT,
        WAIT_MAP_WEAPON_RESULT,
        PREPARE_UNIT_16005_MAP,
        WAIT_UNIT_16005_MAP_SOURCE,
        WAIT_UNIT_16005_MAP_SLOT,
        ARM_UNIT_16005_MAP_INPUT,
        WAIT_UNIT_16005_MAP_RESULT,
        WAIT_UNIT_16005_MAP_COMBO,
        WAIT_MAP_WEAPON_RELEASE,
        PREPARE_UNIT_10020_SWORD,
        WAIT_UNIT_10020_SWORD_SOURCE,
        WAIT_UNIT_10020_SWORD_SLOT,
        ARM_UNIT_10020_SWORD_INPUT,
        WAIT_UNIT_10020_SWORD_PLAY,
        WAIT_UNIT_10020_SWORD_STOP,
        WAIT_UNIT_10020_SWORD_REPLAY,
        WAIT_UNIT_10020_SWORD_TAIL,
        WAIT_UNIT_10020_SWORD_FADE,
        PREPARE_GENERIC_TAIL,
        WAIT_GENERIC_TAIL_SOURCE,
        WAIT_GENERIC_TAIL_SLOT,
        ARM_GENERIC_TAIL_INPUT,
        WAIT_GENERIC_TAIL_RESULT,
        PREPARE_UNIT_10005_MAP,
        WAIT_UNIT_10005_MAP_SOURCE,
        WAIT_UNIT_10005_MAP_SLOT,
        ARM_UNIT_10005_MAP_INPUT,
        WAIT_UNIT_10005_MAP_RESULT,
        WAIT_UNIT_10005_MAP_COMBO,
        COMPLETE
    }
}
