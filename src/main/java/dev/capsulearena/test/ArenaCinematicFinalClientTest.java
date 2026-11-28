package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaSpecialCameraController;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceActionTiming;
import dev.capsulearena.combat.SourceCinematicVictimContact;
import dev.capsulearena.combat.SourceReactionTimeline;
import dev.capsulearena.combat.SourceUnitHurtState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;

/**
 * Synthetic fixture arrangement followed by actual in-game key4 and attack
 * KeyMapping input. The assay observes the real source cinematic marker,
 * authoritative damage/state records, S2C replicas, renderer draws and
 * framebuffer. It never assigns cinematic phase, clock, marker, damage or
 * completion state.
 */
public final class ArenaCinematicFinalClientTest {
    public static final String MELEE = "runtime_input_cinematic_final_melee";
    public static final String RANGED = "runtime_input_cinematic_final_ranged";
    public static final List<String> CASES = List.of(MELEE, RANGED);

    private static final int FIXED_SOURCE_SECONDS = 100;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting()
            .serializeNulls().create();
    private static final List<JsonObject> SERVER = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> INPUTS = new ArrayList<>();
    private static final List<JsonObject> CLIENT = new ArrayList<>();
    private static final List<JsonObject> TARGET_CONTACTS = new ArrayList<>();
    private static final Map<String, BoundedFrameArchive.Frame> FRAME_RECEIPTS =
            new ConcurrentHashMap<>();
    private static final Map<String, List<JsonObject>> ARTIFACTS =
            new ConcurrentHashMap<>();

    private record Setup(long serverTick, String actorUuid, int actorEntityId,
                         String victimUuid, int victimEntityId,
                         String victimUnit, float victimHp,
                         String rangedCowUuid, int rangedCowId,
                         Float rangedCowHp, int movedOtherLivingFixtures,
                         long confirmationSequence, long hitWordSequence,
                         int actorWeaponSoundSequence, int victimHitSoundSequence,
                         int victimReactionSequence, int victimSourceReactionSequence) {}
    private record Seal(boolean passed, String error, List<JsonObject> artifacts) {}
    private record IndexedContact(int index, JsonObject row) {}
    private record DeliveryChain(int releaseIndex, int terminalIndex,
                                 JsonObject release, JsonObject terminal) {}
    private record DeliveryMotion(float[] position, float[] forward,
                                  float speed, float remaining,
                                  int updates, boolean arrived) {}
    private record CapturedReactionEvidence(
            int index, int sourceUpdate, long generation,
            long renderer, long playbackEpoch, long obsEpoch,
            float firstFrame, float lastFrame, int terminalHolds) {}

    private static String scenario = "", unit = "", fixture = "";
    private static int stage, ticks, total, generation, ownerId = -1, victimId = -1;
    private static int soundFenceTicks;
    private static int lastClientEntityTick = -1;
    private static boolean registered, key4Issued, attackIssued, finishing, done;
    private static CameraType previousCamera;
    private static UUID ownerUuid, victimUuid;
    private static volatile UUID rangedCowUuid;
    private static volatile int rangedCowId = -1;
    private static Path output, frameArchivePath;
    private static BoundedFrameArchive<NativeImage> frameArchive;
    private static CompletableFuture<Setup> setupFuture;
    private static CompletableFuture<Seal> sealFuture;
    private static Setup setupReceipt;
    private static String requestedError = "";

    private static volatile boolean serverReady;
    private static volatile String serverFailure = "";
    private static volatile int serverSelectedSlot = -1;
    private static volatile AttackState serverActorState = AttackState.IDLE;
    private static volatile int lastServerEntityTick = -1;
    private static volatile float serverBaselineHp;
    private static volatile float serverPreviousHp;
    private static volatile float serverFinalHp;
    private static volatile int serverHpDrops;
    private static volatile float serverCowBaselineHp;
    private static volatile float serverCowPreviousHp;
    private static volatile float serverCowFinalHp;
    private static volatile int serverCowHpDrops;
    private static volatile int serverCaptureSamples;
    private static volatile int serverCaptureSince = Integer.MIN_VALUE;
    private static volatile int serverFinalTick = -1;
    private static volatile int serverFinalSourceUpdate = -1;
    private static volatile int serverFinalAcceptedTargets = -1;
    private static volatile int serverStableTicks;
    private static volatile boolean serverSawIdleAfterFinal;
    private static volatile long serverFinalConfirmationSequence;
    private static volatile long serverFinalHitWordSequence;
    private static volatile int serverFinalActorWeaponSoundSequence;
    private static volatile int serverFinalVictimHitSoundSequence;
    private static volatile int serverFinalVictimReactionSequence;
    private static volatile int serverFinalVictimSourceReactionSequence;
    private static volatile boolean clientCaptureSeen;
    private static volatile boolean clientFinalSeen;
    private static volatile boolean clientTerminalSeen;
    private static volatile int clientSettledFrames;
    private static volatile String renderFailure = "";

    private static final Consumer<ServerTickEvent.Post> OBSERVER = event -> {
        if (!serverReady || ownerUuid == null || victimUuid == null) return;
        var level = event.getServer().overworld();
        if (!(level.getEntity(ownerUuid) instanceof UnitEntity actor)
                || !(level.getEntity(victimUuid) instanceof UnitEntity victim)
                || actor.tickCount == lastServerEntityTick) return;
        lastServerEntityTick = actor.tickCount;
        try {
            require(SERVER.size() < 700, "bounded cinematic server trace overflow");
            float hp = victim.getHealth();
            LivingEntity rangedCow = null;
            float cowHp = Float.NaN;
            if (RANGED.equals(scenario)) {
                var cowEntity = rangedCowUuid == null
                        ? null : level.getEntity(rangedCowUuid);
                require(cowEntity instanceof net.minecraft.world.entity.animal.Cow,
                        "retained ranged Cow is absent");
                rangedCow = (LivingEntity) cowEntity;
                require(rangedCow.getId() == rangedCowId,
                        "retained ranged Cow identity changed");
                cowHp = rangedCow.getHealth();
                require(cowHp <= serverCowPreviousHp + 1.0E-4f,
                        "cinematic ranged Cow HP increased unexpectedly");
                if (cowHp < serverCowPreviousHp - 1.0E-4f) {
                    serverCowHpDrops++;
                }
                serverCowPreviousHp = cowHp;
            }
            require(hp <= serverPreviousHp + 1.0E-4f,
                    "cinematic victim HP increased unexpectedly");
            if (hp < serverPreviousHp - 1.0E-4f) serverHpDrops++;
            serverPreviousHp = hp;
            serverSelectedSlot = actor.getWeaponSlot();
            serverActorState = actor.getAttackFSM().getCurrentState();

            if (serverFinalTick < 0) {
                if (!actor.isSourceCinematicFinalSubmitted()) {
                    require(Math.abs(hp - serverBaselineHp) < 1.0E-4f,
                            "capture/presentation changed HP before real message5");
                    if (rangedCow != null) {
                        require(Math.abs(cowHp - serverCowBaselineHp) < 1.0E-4f,
                                "ranged presentation changed Cow HP before real message5");
                    }
                    if (actor.isSpecialTargetControlled(victim.getId())) {
                        serverCaptureSamples++;
                        require(actor.getSourceServerHurtStateRaw() == 3,
                                "captured actor did not retain server raw3");
                        require(victim.getSourceServerHurtStateRaw() == 4,
                                "captured victim did not retain server raw4");
                        require(victim.getCurrentSourceUnitStatus()
                                        == SourceUnitHurtState.SPECIAL_HURT
                                        && victim.getAttackFSM().getCurrentState()
                                        == AttackState.SPECIAL_HURT,
                                "captured victim did not consume replicated/local raw4");
                        int since = victim.getSourceServerHurtSinceSeconds();
                        if (serverCaptureSince == Integer.MIN_VALUE) {
                            serverCaptureSince = since;
                        } else {
                            require(serverCaptureSince == since,
                                    "capture rewrote its fixed source timestamp");
                        }
                    }
                } else {
                    serverFinalTick = actor.tickCount;
                    serverFinalHp = hp;
                    serverFinalSourceUpdate =
                            actor.getSourceCinematicFinalSourceUpdate();
                    serverFinalAcceptedTargets =
                            actor.getSourceCinematicFinalAcceptedTargets();
                    serverFinalConfirmationSequence =
                            actor.getSourceHitConfirmationSoundSequence();
                    serverFinalHitWordSequence =
                            actor.getSourceHitWordSequence();
                    serverFinalActorWeaponSoundSequence =
                            actor.getWeaponSoundSequence();
                    serverFinalVictimHitSoundSequence =
                            victim.getHitSoundSequence();
                    serverFinalVictimReactionSequence =
                            victim.getHitReactionSequence();
                    serverFinalVictimSourceReactionSequence =
                            victim.getSourceReactionSequence();
                    require(serverCaptureSamples > 0,
                            "real message5 arrived without an observed capture window");
                    require(serverHpDrops == 1 && hp < serverBaselineHp,
                            "real message5 did not own exactly one HP decrement");
                    if (rangedCow != null) {
                        serverCowFinalHp = cowHp;
                        require(serverCowHpDrops == 1
                                        && cowHp < serverCowBaselineHp,
                                "real ranged message5 did not independently lower Cow HP once");
                    }
                    require(serverFinalAcceptedTargets == expectedTargets(),
                            "fixture accepted final roster differs from declared single/area case");
                    require(serverFinalSourceUpdate >= 0
                                    && actor.getAttackFSM().getSourceCinematicUpdate()
                                    >= serverFinalSourceUpdate,
                            "final damage did not retain the reached source marker");
                    require(actor.getSourceServerHurtStateRaw() == 1
                                    && actor.getSourceServerHurtSinceSeconds() == 0,
                            "final submission did not restore actor server raw1/time0");
                    require(victim.getSourceServerHurtStateRaw() == 4
                                    && victim.getSourceServerHurtSinceSeconds()
                                    == serverCaptureSince,
                            "final submission overwrote victim server raw4/timestamp");
                    require(victim.getCurrentSourceUnitStatus()
                                    == SourceUnitHurtState.KNOCKDOWN
                                    && victim.getAttackFSM().getCurrentState()
                                    == AttackState.KNOCKDOWN,
                            "final submission did not independently install local raw2");
                    require(!actor.isSpecialTargetControlled(victim.getId()),
                            "final submission did not release target control");
                    require(setupReceipt == null
                                    || serverFinalConfirmationSequence
                                    == setupReceipt.confirmationSequence(),
                            "cinematic capture/final manufactured ordinary confirmation");
                    require(setupReceipt == null
                                    || serverFinalHitWordSequence
                                    == setupReceipt.hitWordSequence(),
                            "cinematic capture/final manufactured ordinary hit-word telemetry");
                }
            } else {
                serverStableTicks = actor.tickCount - serverFinalTick;
                require(Math.abs(hp - serverFinalHp) < 1.0E-4f
                                && serverHpDrops == 1,
                        "cinematic tail/session end submitted HP more than once");
                if (rangedCow != null) {
                    require(Math.abs(cowHp - serverCowFinalHp) < 1.0E-4f
                                    && serverCowHpDrops == 1,
                            "cinematic ranged Cow tail repeated final HP settlement");
                }
                require(actor.getSourceHitConfirmationSoundSequence()
                                == serverFinalConfirmationSequence
                                && actor.getSourceHitWordSequence()
                                == serverFinalHitWordSequence
                                && actor.getWeaponSoundSequence()
                                == serverFinalActorWeaponSoundSequence,
                        "cinematic tail repeated actor feedback telemetry");
                require(victim.getHitSoundSequence()
                                == serverFinalVictimHitSoundSequence
                                && victim.getHitReactionSequence()
                                == serverFinalVictimReactionSequence
                                && victim.getSourceReactionSequence()
                                == serverFinalVictimSourceReactionSequence,
                        "cinematic tail repeated victim feedback/reaction telemetry");
                require(victim.getSourceServerHurtStateRaw() == 4
                                && victim.getSourceServerHurtSinceSeconds()
                                == serverCaptureSince,
                        "fixed source clock did not preserve victim raw4/timestamp");
                if (actor.getAttackFSM().getCurrentState() == AttackState.IDLE
                        && actor.getSpecialAttackPhase().name().equals("IDLE")) {
                    serverSawIdleAfterFinal = true;
                }
            }

            var row = new JsonObject();
            row.addProperty("thread", Thread.currentThread().getName());
            row.addProperty("serverTick", level.getGameTime());
            row.addProperty("actorEntityTick", actor.tickCount);
            row.addProperty("actorUnit", actor.getUnitId());
            row.addProperty("actorSlot", actor.getWeaponSlot());
            row.addProperty("actorState", actor.getAttackFSM().getCurrentState().name());
            row.addProperty("actorStatus", actor.getCurrentSourceUnitStatus().name());
            row.addProperty("actorServerRaw", actor.getSourceServerHurtStateRaw());
            row.addProperty("actorServerSince", actor.getSourceServerHurtSinceSeconds());
            row.addProperty("family", actor.getActiveSpecialAttackFamily().name());
            row.addProperty("phase", actor.getSpecialAttackPhase().name());
            row.addProperty("affected", actor.getSpecialAffectedTargetCount());
            row.add("affectedIds", GSON.toJsonTree(actor.getSpecialAffectedTargetIds()));
            row.addProperty("controlled", actor.getSpecialControlledTargetCount());
            row.addProperty("sourceUpdate",
                    actor.getAttackFSM().getSourceCinematicUpdate());
            row.addProperty("finalSubmitted",
                    actor.isSourceCinematicFinalSubmitted());
            row.addProperty("finalSourceUpdate",
                    actor.getSourceCinematicFinalSourceUpdate());
            row.addProperty("finalAcceptedTargets",
                    actor.getSourceCinematicFinalAcceptedTargets());
            row.addProperty("actorConfirmationSequence",
                    actor.getSourceHitConfirmationSoundSequence());
            row.addProperty("actorHitWordSequence",
                    actor.getSourceHitWordSequence());
            row.addProperty("actorWeaponSoundSequence",
                    actor.getWeaponSoundSequence());
            row.addProperty("victimHp", hp);
            row.addProperty("victimState",
                    victim.getAttackFSM().getCurrentState().name());
            row.addProperty("victimStatus",
                    victim.getCurrentSourceUnitStatus().name());
            row.addProperty("victimServerRaw",
                    victim.getSourceServerHurtStateRaw());
            row.addProperty("victimServerSince",
                    victim.getSourceServerHurtSinceSeconds());
            row.addProperty("victimHitSoundSequence",
                    victim.getHitSoundSequence());
            row.addProperty("victimReactionSequence",
                    victim.getHitReactionSequence());
            row.addProperty("victimSourceReactionSequence",
                    victim.getSourceReactionSequence());
            row.add("rangedCowId", GSON.toJsonTree(
                    rangedCow == null ? null : rangedCow.getId()));
            row.add("rangedCowHp", GSON.toJsonTree(
                    rangedCow == null ? null : Float.valueOf(cowHp)));
            row.addProperty("rangedCowHpDrops", serverCowHpDrops);
            row.addProperty("hpDrops", serverHpDrops);
            row.addProperty("stableTicks", serverStableTicks);
            SERVER.add(row);
        } catch (Throwable error) {
            serverFailure = error.toString();
        }
    };

    private ArenaCinematicFinalClientTest() {}

    public static boolean handles(String id) {
        return CASES.contains(id);
    }

    public static void resetForBatch(String id) {
        if (!handles(id)) {
            throw new IllegalArgumentException("not a cinematic-final case: " + id);
        }
        cleanup();
        if (frameArchive != null && !frameArchive.terminated()) {
            throw new IllegalStateException(
                    "previous cinematic-final frame archive has not drained");
        }
        scenario = id;
        boolean ranged = RANGED.equals(id);
        unit = ranged ? "10002" : "10001";
        fixture = ranged ? "special_ranged" : "special_melee";
        stage = ticks = total = generation = soundFenceTicks = 0;
        ownerId = victimId = -1;
        rangedCowId = -1;
        lastClientEntityTick = lastServerEntityTick = -1;
        registered = key4Issued = attackIssued = finishing = done = false;
        ownerUuid = victimUuid = rangedCowUuid = null;
        setupFuture = null;
        setupReceipt = null;
        sealFuture = null;
        requestedError = "";
        SERVER.clear();
        INPUTS.clear();
        CLIENT.clear();
        TARGET_CONTACTS.clear();
        FRAME_RECEIPTS.clear();
        ARTIFACTS.remove(id);
        serverReady = false;
        serverFailure = renderFailure = "";
        serverSelectedSlot = -1;
        serverActorState = AttackState.IDLE;
        serverBaselineHp = serverPreviousHp = serverFinalHp = 0;
        serverCowBaselineHp = serverCowPreviousHp = serverCowFinalHp = 0;
        serverHpDrops = serverCaptureSamples = serverStableTicks = 0;
        serverCowHpDrops = 0;
        serverCaptureSince = Integer.MIN_VALUE;
        serverFinalTick = serverFinalSourceUpdate =
                serverFinalAcceptedTargets = -1;
        serverSawIdleAfterFinal = false;
        serverFinalConfirmationSequence = serverFinalHitWordSequence = 0;
        serverFinalActorWeaponSoundSequence =
                serverFinalVictimHitSoundSequence =
                serverFinalVictimReactionSequence =
                serverFinalVictimSourceReactionSequence = 0;
        clientCaptureSeen = clientFinalSeen = clientTerminalSeen = false;
        clientSettledFrames = 0;
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/cinematic-final-")
                + (ranged ? "ranged-" : "melee-") + UUID.randomUUID());
        frameArchivePath = output.resolve("frames.zip");
        frameArchive = new BoundedFrameArchive<>(
                frameArchivePath, image->LosslessFramePng.encode(image.getWidth(),image.getHeight(),image.getPixelsRGBA()),
                280, 16, 640L << 20, 1L << 30);
    }

    public static Integer tick() {
        if (done) return ARTIFACTS.containsKey(scenario)
                && requestedError.isEmpty() ? 0 : 1;
        if (finishing) return pollSeal();
        try {
            require(++total <= 520,
                    "cinematic-final timeout scenario=" + scenario
                            + " stage=" + stage);
            ticks++;
            require(serverFailure.isEmpty(), serverFailure);
            require(renderFailure.isEmpty(), renderFailure);
            Minecraft mc = Minecraft.getInstance();
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload(unit, fixture);
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                next(1);
                return null;
            }
            UnitEntity actor = owner();
            if (actor == null || !actor.hasAppliedUnitDefinition()) return null;
            UnitEntity victim = victim();
            if (stage == 1) {
                if (ticks < 18 || !actor.onGround()
                        || UnitMeshRenderer.lastActionDraw(actor) == null) {
                    return null;
                }
                var candidates = mc.level.getEntitiesOfClass(
                        UnitEntity.class,
                        actor.getBoundingBox().inflate(128),
                        candidate -> candidate != actor
                                && candidate.isAlive()
                                && candidate.hasAppliedUnitDefinition());
                candidates.sort(Comparator.comparingDouble(
                        actor::distanceToSqr));
                require(candidates.size() == 1,
                        "ambiguous fixture unit victims="
                                + candidates.size());
                victim = candidates.getFirst();
                ownerId = actor.getId();
                victimId = victim.getId();
                ownerUuid = actor.getUUID();
                victimUuid = victim.getUUID();
                previousCamera = mc.options.getCameraType();
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                mc.player.setYRot(0);
                mc.player.setXRot(0);
                actor.setYRot(0);
                actor.setXRot(0);
                NeoForge.EVENT_BUS.addListener(OBSERVER);
                registered = true;
                setupFuture = arrangeServerFixture(mc, actor, victim);
                next(2);
                return null;
            }
            require(victim != null,
                    "client lost fixture victim " + victimId);
            if (stage == 2) {
                if (!setupFuture.isDone()) return null;
                setupReceipt = setupFuture.join();
                if (!key4Issued) {
                    int key = mc.options.keyHotbarSlots[3]
                            .getKey().getValue();
                    require(key == GLFW.GLFW_KEY_4,
                            "slot4 is not physical GLFW key4: " + key);
                    recordInput("physical-in-game-key4", key, actor);
                    ArenaKeyboardFixture.tapSlot(3);
                    key4Issued = true;
                }
                if (ticks < 4 || actor.getWeaponSlot() != 3
                        || serverSelectedSlot != 3
                        || serverActorState != AttackState.IDLE) {
                    return null;
                }
                int key = mc.options.keyAttack.getKey().getValue();
                recordInput("actual-primary-KeyMapping-press", key, actor);
                ArenaRuntimeTests.pressPrimaryAttack(4);
                attackIssued = true;
                next(3);
                return null;
            }
            if (stage == 3) {
                if (ticks == 5) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    recordInput("actual-primary-KeyMapping-release",
                            mc.options.keyAttack.getKey().getValue(), actor);
                }
                if (serverFinalTick >= 0) next(4);
                return null;
            }
            if (stage == 4) {
                if (serverStableTicks < 20
                        || !serverSawIdleAfterFinal
                        || actor.getSyncedAttackFsmState()
                        != AttackState.IDLE
                        || victim.getCurrentSourceUnitStatus()
                        != SourceUnitHurtState.KNOCKDOWN
                        || ArenaSpecialCameraController.active()
                        || !clientCaptureSeen || !clientFinalSeen
                        || !clientTerminalSeen || clientSettledFrames < 2) {
                    return null;
                }
                var contactSnapshot =
                        dev.capsulearena.client.render.SourceCinematicTargetEffects
                                .observations(ownerId);
                if (!contactAudioFenceComplete(contactSnapshot)) {
                    require(++soundFenceTicks <= 40,
                            "cinematic contact audio callback fence timed out");
                    return null;
                }
                beginSeal(true, "");
                return null;
            }
            return null;
        } catch (Throwable error) {
            CapsuleArena.LOGGER.error(
                    "[Arena cinematic final client] {} stage={} failed",
                    scenario, stage, error);
            beginSeal(false, error.toString());
            return null;
        }
    }

    public static void afterWorldFrame(
            net.minecraft.client.Camera camera,
            org.joml.Matrix4f view,
            org.joml.Matrix4f projection) {
        if (done || finishing || !attackIssued
                || !scenario.equals(System.getProperty(
                ArenaScenarioTests.SCENARIOS_PROP, ""))) return;
        Minecraft mc = Minecraft.getInstance();
        UnitEntity actor = owner();
        UnitEntity victim = victim();
        if (mc.level == null || actor == null || victim == null
                || actor.tickCount == lastClientEntityTick) return;
        var actorDraw = UnitMeshRenderer.lastActionDraw(actor);
        if (actorDraw == null
                || actorDraw.renderTick() != mc.level.getGameTime()) return;
        var victimDraw = UnitMeshRenderer.lastActionDraw(victim);
        boolean victimDrawCurrent = victimDraw != null
                && victimDraw.renderTick() == mc.level.getGameTime();
        try {
            require(CLIENT.size() < 280,
                    "bounded cinematic framebuffer trace overflow");
            var clock = actor.getSourceCinematicClock();
            int clockUpdate = clock == null ? -1 : clock.sourceUpdate();
            int terminalUpdate = -1;
            int finalAnimationEndUpdate = -1;
            if (clock != null) {
                var weapon = actor.getUnitDefinition() == null
                        ? null : actor.getUnitDefinition()
                        .getCombatWeapon(3);
                var timeline = weapon == null ? null
                        : weapon.getSourceCinematicTimeline(
                        clock.initialRemainingTicks20());
                require(timeline != null,
                        "replicated cinematic clock has no source timeline");
                terminalUpdate = timeline.terminalUpdate();
                finalAnimationEndUpdate =
                        timeline.finalAnimationEndUpdate();
            }
            boolean capture = actor.getSpecialAttackPhase().name()
                    .equals("CINEMATIC")
                    && victim.getCurrentSourceUnitStatus()
                    == SourceUnitHurtState.SPECIAL_HURT
                    && Math.abs(victim.getHealth()
                    - serverBaselineHp) < 1.0E-4f;
            boolean finalReplica =
                    victim.getCurrentSourceUnitStatus()
                    == SourceUnitHurtState.KNOCKDOWN
                    && victim.getHealth()
                    < serverBaselineHp - 1.0E-4f;
            boolean terminal = terminalUpdate >= 0
                    && clockUpdate == terminalUpdate;
            boolean settled = finalReplica
                    && actor.getSyncedAttackFsmState()
                    == AttackState.IDLE
                    && actor.getActiveSpecialAttackFamily().name()
                    .equals("NONE")
                    && !ArenaSpecialCameraController.active();

            String file = String.format(Locale.ROOT, "%05d.png",
                    CLIENT.size());
            var row = new JsonObject();
            row.addProperty("thread",
                    Thread.currentThread().getName());
            row.addProperty("clientGameTick",
                    mc.level.getGameTime());
            row.addProperty("actorEntityTick", actor.tickCount);
            row.addProperty("actorId", actor.getId());
            row.addProperty("victimId", victim.getId());
            row.addProperty("actorUnit", actor.getUnitId());
            row.addProperty("actorState",
                    actor.getSyncedAttackFsmState().name());
            row.addProperty("actorStatus",
                    actor.getCurrentSourceUnitStatus().name());
            row.addProperty("family",
                    actor.getActiveSpecialAttackFamily().name());
            row.addProperty("phase",
                    actor.getSpecialAttackPhase().name());
            row.addProperty("actorToken",
                    actor.getCombatAnimationToken());
            row.addProperty("actorActionSequence",
                    actor.getCombatActionSequence());
            row.addProperty("postSequenceTicks",
                    actor.getSourceScriptPostSequenceTicksRemaining());
            row.addProperty("controlled",
                    actor.getSpecialControlledTargetCount());
            row.addProperty("affected",
                    actor.getSpecialAffectedTargetCount());
            row.add("affectedIds",
                    GSON.toJsonTree(
                            actor.getSpecialAffectedTargetIds()));
            row.addProperty("victimHp", victim.getHealth());
            row.addProperty("victimState",
                    victim.getSyncedAttackFsmState().name());
            row.addProperty("victimStatus",
                    victim.getCurrentSourceUnitStatus().name());
            row.addProperty("victimToken",
                    victim.getCombatAnimationToken());
            row.addProperty("victimHitSoundSequence",
                    victim.getHitSoundSequence());
            row.addProperty("victimReactionSequence",
                    victim.getHitReactionSequence());
            row.addProperty("victimSourceReactionSequence",
                    victim.getSourceReactionSequence());
            row.addProperty("clockEpoch",
                    clock == null ? -1 : clock.epoch());
            row.addProperty("clockUpdate", clockUpdate);
            row.addProperty("clockInitialTicks",
                    clock == null ? -1
                            : clock.initialRemainingTicks20());
            row.addProperty("clockTerminalUpdate",
                    terminalUpdate);
            row.addProperty("clockFinalAnimationEndUpdate",
                    finalAnimationEndUpdate);
            row.addProperty("capture", capture);
            row.addProperty("finalReplica", finalReplica);
            row.addProperty("terminal", terminal);
            row.addProperty("settled", settled);
            row.addProperty("cameraActive",
                    ArenaSpecialCameraController.active());
            row.add("actorDraw", GSON.toJsonTree(actorDraw));
            row.addProperty("actorRenderedAnimation",
                    String.valueOf(UnitMeshRenderer
                            .lastRenderedAnimation(actor.getId())));
            row.addProperty("actorRenderedModel",
                    String.valueOf(UnitMeshRenderer
                            .lastRenderedModel(actor.getId())));
            row.addProperty("actorResolvedBody",
                    UnitMeshRenderer.lastResolvedBodyUnit(
                            actor.getId()));
            row.addProperty("victimDrawCurrent",
                    victimDrawCurrent);
            row.add("victimDraw",
                    GSON.toJsonTree(victimDrawCurrent
                            ? victimDraw : null));
            row.addProperty("victimRenderedSlot",
                    String.valueOf(UnitMeshRenderer
                            .lastRenderedAnimationSlot(
                                    victim.getId())));
            row.addProperty("victimRenderedAnimation",
                    String.valueOf(UnitMeshRenderer
                            .lastRenderedAnimation(
                                    victim.getId())));
            row.add("cameraPosition",
                    GSON.toJsonTree(camera.getPosition()));
            row.add("view",
                    GSON.toJsonTree(view.get(new float[16])));
            row.add("projection",
                    GSON.toJsonTree(
                            projection.get(new float[16])));
            row.addProperty("file", file);

            NativeImage image = net.minecraft.client.Screenshot
                    .takeScreenshot(mc.getMainRenderTarget());
            long rawBytes = (long) image.getWidth()
                    * image.getHeight() * 4L;
            boolean admitted = frameArchive.submit(
                    image, rawBytes,
                    frame -> FRAME_RECEIPTS.put(
                            frame.file(), frame));
            require(admitted,
                    "bounded cinematic frame archive refused "
                            + file);
            CLIENT.add(row);
            lastClientEntityTick = actor.tickCount;
            if (capture && victimDrawCurrent
                    && victimDraw.state()
                    == AttackState.SPECIAL_HURT) {
                clientCaptureSeen = true;
            }
            if (finalReplica && victimDrawCurrent
                    && victimDraw.state()
                    == AttackState.KNOCKDOWN) {
                clientFinalSeen = true;
            }
            if (terminal) clientTerminalSeen = true;
            if (settled) clientSettledFrames++;
        } catch (Throwable error) {
            renderFailure = error.toString();
        }
    }

    public static List<JsonObject> artifacts(String id) {
        return ARTIFACTS.getOrDefault(id, List.of());
    }

    public static void cleanup() {
        stopObservation();
        if (frameArchive != null
                && !frameArchive.snapshot().admissionClosed()) {
            frameArchive.finish(() -> null);
        }
    }

    private static void stopObservation() {
        serverReady = false;
        ownerUuid = victimUuid = null;
        if (registered) {
            NeoForge.EVENT_BUS.unregister(OBSERVER);
            registered = false;
        }
        ArenaRuntimeTests.releasePrimaryAttack();
        if (previousCamera != null) {
            Minecraft.getInstance().options.setCameraType(
                    previousCamera);
            previousCamera = null;
        }
    }

    private static CompletableFuture<Setup> arrangeServerFixture(
            Minecraft mc, UnitEntity clientActor,
            UnitEntity clientVictim) {
        var result = new CompletableFuture<Setup>();
        var server = mc.getSingleplayerServer();
        UUID actorUuid = clientActor.getUUID();
        UUID targetUuid = clientVictim.getUUID();
        server.execute(() -> {
            try {
                var level = server.overworld();
                ArenaTestFixtures.requireDedicatedWorld(level);
                var actorEntity = level.getEntity(actorUuid);
                var victimEntity = level.getEntity(targetUuid);
                require(actorEntity instanceof UnitEntity,
                        "server fixture actor absent");
                require(victimEntity instanceof UnitEntity,
                        "server fixture victim absent");
                UnitEntity actor = (UnitEntity) actorEntity;
                UnitEntity victim = (UnitEntity) victimEntity;
                require(ArenaTestFixtures.owns(actor)
                                && ArenaTestFixtures.owns(victim),
                        "cinematic arrangement escaped fixture ownership");
                require(actor.getTestFixtureGeneration() == generation,
                        "server fixture generation changed");
                // Generic special fixtures publish generation only on the
                // rider's actor. Confirm the unique target's server ownership
                // before assigning test metadata; no client tag assumption.
                victim.setTestFixtureGeneration(generation);
                int moved = 0;
                var rangedCows =
                        new ArrayList<net.minecraft.world.entity.animal.Cow>();
                for (var entity : level.getAllEntities()) {
                    if (entity == actor || entity == victim
                            || !ArenaTestFixtures.owns(entity)
                            || !(entity instanceof LivingEntity living)) {
                        continue;
                    }
                    if (RANGED.equals(scenario)
                            && living instanceof net.minecraft.world.entity.animal.Cow cow) {
                        rangedCows.add(cow);
                        continue; // Real area capture: retain the one owned live cow.
                    }
                    living.setPos(actor.getX() + 64 + moved * 4,
                            actor.getY(), actor.getZ() - 64);
                    living.setDeltaMovement(Vec3.ZERO);
                    moved++;
                }
                var maximum = victim.getAttribute(
                        Attributes.MAX_HEALTH);
                require(maximum != null,
                        "fixture victim lacks max-health attribute");
                maximum.setBaseValue(5000);
                victim.setHealth(5000);
                net.minecraft.world.entity.animal.Cow rangedCow = null;
                if (RANGED.equals(scenario)) {
                    require(rangedCows.size() == 1,
                            "ranged fixture must retain exactly one owned Cow, found "
                                    + rangedCows.size());
                    rangedCow = rangedCows.getFirst();
                    var cowMaximum = rangedCow.getAttribute(
                            Attributes.MAX_HEALTH);
                    require(cowMaximum != null,
                            "ranged Cow lacks max-health attribute");
                    cowMaximum.setBaseValue(5000);
                    rangedCow.setHealth(5000);
                    rangedCowUuid = rangedCow.getUUID();
                    rangedCowId = rangedCow.getId();
                    serverCowBaselineHp = serverCowPreviousHp =
                            rangedCow.getHealth();
                }
                actor.setSourceServerHurtClockForGameTest(
                        () -> FIXED_SOURCE_SECONDS);
                victim.setSourceServerHurtClockForGameTest(
                        () -> FIXED_SOURCE_SECONDS);
                require(actor.getSourceServerHurtStateRaw() == 1
                                && victim.getSourceServerHurtStateRaw()
                                == 1,
                        "fixture did not start from source server raw1");
                serverBaselineHp = serverPreviousHp =
                        victim.getHealth();
                var receipt = new Setup(
                        level.getGameTime(),
                        actor.getUUID().toString(),
                        actor.getId(),
                        victim.getUUID().toString(),
                        victim.getId(),
                        victim.getUnitId(),
                        victim.getHealth(),
                        rangedCow == null ? null
                                : rangedCow.getUUID().toString(),
                        rangedCow == null ? -1 : rangedCow.getId(),
                        rangedCow == null ? null
                                : rangedCow.getHealth(),
                        moved,
                        actor.getSourceHitConfirmationSoundSequence(),
                        actor.getSourceHitWordSequence(),
                        actor.getWeaponSoundSequence(),
                        victim.getHitSoundSequence(),
                        victim.getHitReactionSequence(),
                        victim.getSourceReactionSequence());
                setupReceipt = receipt;
                serverReady = true;
                result.complete(receipt);
            } catch (Throwable error) {
                result.completeExceptionally(error);
            }
        });
        return result;
    }

    private static void recordInput(
            String kind, int key, UnitEntity actor) {
        var row = new JsonObject();
        row.addProperty("kind", kind);
        row.addProperty("key", key);
        row.addProperty("clientTick",
                actor.level().getGameTime());
        row.addProperty("actorEntityTick", actor.tickCount);
        row.addProperty("slot", actor.getWeaponSlot());
        row.addProperty("state",
                actor.getSyncedAttackFsmState().name());
        INPUTS.add(row);
    }

    private static void beginSeal(
            boolean requestedPass, String error) {
        if (finishing || done) return;
        TARGET_CONTACTS.clear();
        for(var contact:dev.capsulearena.client.render.SourceCinematicTargetEffects.observations(ownerId))
            TARGET_CONTACTS.add(GSON.toJsonTree(contact).getAsJsonObject());
        requestedError = error == null ? "" : error;
        finishing = true;
        stopObservation();
        if (frameArchive == null) {
            sealFuture = CompletableFuture.completedFuture(
                    writeEvidence(false,
                            requestedError.isEmpty()
                                    ? "frame archive was not initialized"
                                    : requestedError));
            return;
        }
        sealFuture = frameArchive.finish(() ->
                writeEvidence(requestedPass,
                        requestedError));
    }

    private static Integer pollSeal() {
        if (sealFuture == null || !sealFuture.isDone()
                || frameArchive != null && !frameArchive.terminated())
            return null;
        try {
            Seal seal = sealFuture.join();
            requestedError = seal.passed() ? "" : seal.error();
            ARTIFACTS.put(scenario,
                    List.copyOf(seal.artifacts()));
            done = true;
            finishing = false;
            CapsuleArena.LOGGER.info(
                    "[Arena cinematic final client] {} passed={} serverRows={} clientFrames={} artifacts={}",
                    scenario, seal.passed(), SERVER.size(),
                    CLIENT.size(), seal.artifacts().size());
            return seal.passed() ? 0 : 1;
        } catch (Throwable error) {
            requestedError = "cinematic-final evidence seal failed: "
                    + error;
            done = true;
            finishing = false;
            CapsuleArena.LOGGER.error(
                    "[Arena cinematic final client] evidence seal failed",
                    error);
            return 1;
        }
    }

    private static Seal writeEvidence(
            boolean requestedPass, String error) {
        var artifacts = new ArrayList<JsonObject>();
        String validationError = error == null ? "" : error;
        boolean passed = requestedPass
                && validationError.isEmpty();
        try {
            var archiveSnapshot = frameArchive == null
                    ? null : frameArchive.snapshot();
            if (passed) validateEvidence(archiveSnapshot);
        } catch (Throwable validation) {
            passed = false;
            validationError = validation.toString();
        }
        try {
            Files.createDirectories(output);
            var serverTrace = new JsonObject();
            serverTrace.addProperty("scenario", scenario);
            serverTrace.addProperty("sessionId",
                    System.getenv(
                            "MINECRAFT_MOD_TEST_SESSION_ID"));
            serverTrace.addProperty("threadScope",
                    "dedicated ServerTickEvent.Post only");
            serverTrace.add("setup",
                    GSON.toJsonTree(setupReceipt));
            serverTrace.add("samples",
                    GSON.toJsonTree(SERVER));
            Path serverPath = output.resolve(
                    "server-trace.json");
            Files.writeString(serverPath,
                    GSON.toJson(serverTrace) + "\n");

            var clientTrace = new JsonObject();
            clientTrace.addProperty("scenario", scenario);
            clientTrace.addProperty("sessionId",
                    System.getenv(
                            "MINECRAFT_MOD_TEST_SESSION_ID"));
            clientTrace.addProperty("threadScope",
                    "client tick plus actual afterWorldFrame renderer callback");
            clientTrace.add("inputs",
                    GSON.toJsonTree(INPUTS));
            clientTrace.add("targetContacts",GSON.toJsonTree(TARGET_CONTACTS));
            var frameRows = new ArrayList<JsonObject>();
            for (var original : CLIENT) {
                var row = original.deepCopy();
                var receipt = FRAME_RECEIPTS.get(
                        row.get("file").getAsString());
                row.add("pngReceipt",
                        GSON.toJsonTree(receipt));
                frameRows.add(row);
            }
            clientTrace.add("frames",
                    GSON.toJsonTree(frameRows));
            clientTrace.add("archive",
                    GSON.toJsonTree(frameArchive == null
                            ? null : frameArchive.snapshot()));
            Path clientPath = output.resolve(
                    "client-render-trace.json");
            Files.writeString(clientPath,
                    GSON.toJson(clientTrace) + "\n");

            var receipt = new JsonObject();
            receipt.addProperty("scenario", scenario);
            receipt.addProperty("sessionId",
                    System.getenv(
                            "MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("unit", unit);
            receipt.addProperty("fixture", fixture);
            receipt.addProperty("generation", generation);
            receipt.addProperty("passed", passed);
            receipt.addProperty("error", validationError);
            receipt.addProperty("serverCaptureSamples",
                    serverCaptureSamples);
            receipt.addProperty("serverHpDrops",
                    serverHpDrops);
            receipt.addProperty("serverRangedCowId",
                    rangedCowId);
            receipt.addProperty("serverRangedCowHpDrops",
                    serverCowHpDrops);
            receipt.add("serverRangedCowFinalHp",
                    GSON.toJsonTree(RANGED.equals(scenario)
                            ? Float.valueOf(serverCowFinalHp) : null));
            receipt.addProperty("serverFinalTick",
                    serverFinalTick);
            receipt.addProperty("serverFinalSourceUpdate",
                    serverFinalSourceUpdate);
            receipt.addProperty("serverFinalAcceptedTargets",
                    serverFinalAcceptedTargets);
            receipt.addProperty("serverStableTicks",
                    serverStableTicks);
            receipt.addProperty("serverSawIdleAfterFinal",
                    serverSawIdleAfterFinal);
            receipt.addProperty("clientCaptureSeen",
                    clientCaptureSeen);
            receipt.addProperty("clientFinalSeen",
                    clientFinalSeen);
            receipt.addProperty("clientTerminalSeen",
                    clientTerminalSeen);
            receipt.addProperty("clientSettledFrames",
                    clientSettledFrames);
            long audioChannelStarts = TARGET_CONTACTS.stream()
                    .filter(ArenaCinematicFinalClientTest
                            ::contactHasStartedChannel)
                    .count();
            long audioRequests = TARGET_CONTACTS.stream()
                    .filter(contact -> !contact.get("soundPath")
                            .getAsString().isBlank())
                    .count();
            long audioHostRejections = TARGET_CONTACTS.stream()
                    .filter(ArenaCinematicFinalClientTest
                            ::contactHasHostRejection)
                    .count();
            receipt.addProperty("audioChannelStarts",
                    audioChannelStarts);
            receipt.addProperty("audioRequests",
                    audioRequests);
            receipt.addProperty("audioHostRejections",
                    audioHostRejections);
            receipt.addProperty("audioPlaybackScope",
                    audioRequests == 0
                            ? "literal source path empty; no playback or PCM-fidelity claim"
                            : audioHostRejections == 0
                            ? "source-dispatch-plus-observed-host-channel-start; muted; no PCM-fidelity claim"
                            : "source-dispatch with explicit host rejection; no playback or PCM-fidelity claim");
            receipt.addProperty("scope",
                    "fixture-owned high-HP target and fixed per-entity source hurt clock; actual in-game key4/attack KeyMapping, C2S, minecraftSingleActionAdapter message5, S2C, renderer and framebuffer; not original whole-model/frame, pixel/PCM, latency or all-unit parity");
            receipt.addProperty("nonClaims",
                    "fixture health/clock and removal of extra fixture targets are synthetic arrangement; no cinematic state, clock, marker, damage or completion assignment");
            Path receiptPath = output.resolve("receipt.json");
            Files.writeString(receiptPath,
                    GSON.toJson(receipt) + "\n");

            artifacts.add(artifact(serverPath,
                    "cinematic-final-server-trace"));
            artifacts.add(artifact(clientPath,
                    "cinematic-final-client-render-trace"));
            artifacts.add(artifact(receiptPath,
                    "cinematic-final-receipt"));
            if (Files.isRegularFile(frameArchivePath)) {
                artifacts.add(artifact(frameArchivePath,
                        "cinematic-final-framebuffers"));
            }
        } catch (Throwable writing) {
            return new Seal(false,
                    validationError
                            + (validationError.isEmpty() ? "" : "; ")
                            + "evidence write failed: " + writing,
                    List.copyOf(artifacts));
        }
        return new Seal(passed, validationError,
                List.copyOf(artifacts));
    }

    private static void validateEvidence(
            BoundedFrameArchive.Snapshot archiveSnapshot) {
        require(setupReceipt != null,
                "server setup receipt missing");
        require(serverFailure.isEmpty(), serverFailure);
        require(renderFailure.isEmpty(), renderFailure);
        require(serverCaptureSamples >= 3,
                "capture window too short: "
                        + serverCaptureSamples);
        require(serverCaptureSince == FIXED_SOURCE_SECONDS,
                "capture timestamp did not use fixed source clock");
        require(serverHpDrops == 1
                        && serverFinalHp < serverBaselineHp,
                "final HP decrement was not exactly once");
        if (RANGED.equals(scenario)) {
            require(setupReceipt.rangedCowUuid() != null
                            && setupReceipt.rangedCowId() == rangedCowId
                            && setupReceipt.rangedCowHp() != null
                            && serverCowHpDrops == 1
                            && serverCowFinalHp
                            < serverCowBaselineHp - 1.0E-4f,
                    "ranged final did not independently settle the retained Cow once");
        } else {
            require(setupReceipt.rangedCowUuid() == null
                            && setupReceipt.rangedCowId() == -1
                            && setupReceipt.rangedCowHp() == null
                            && serverCowHpDrops == 0,
                    "melee case leaked ranged-Cow evidence");
        }
        require(serverFinalSourceUpdate >= 0
                        && serverFinalAcceptedTargets == expectedTargets(),
                "real final marker/accepted roster missing");
        validateTargetContacts();
        require(serverStableTicks >= 20,
                "post-final no-repeat window shorter than 20 ticks");
        require(serverSawIdleAfterFinal,
                "session end was not observed after final marker");
        require(archiveSnapshot != null
                        && archiveSnapshot.failure().isEmpty()
                        && archiveSnapshot.submitted()
                        == CLIENT.size()
                        && archiveSnapshot.written()
                        == CLIENT.size()
                        && FRAME_RECEIPTS.size()
                        == CLIENT.size(),
                "bounded framebuffer archive is incomplete: "
                        + archiveSnapshot);
        long captureFrames = CLIENT.stream()
                .filter(row -> row.get("capture").getAsBoolean())
                .count();
        long finalFrames = CLIENT.stream()
                .filter(row -> row.get("finalReplica")
                        .getAsBoolean()).count();
        long terminalFrames = CLIENT.stream()
                .filter(row -> row.get("terminal")
                        .getAsBoolean()).count();
        long settledFrames = CLIENT.stream()
                .filter(row -> row.get("settled")
                        .getAsBoolean()).count();
        require(captureFrames >= 2,
                "actual capture framebuffer window missing");
        require(finalFrames >= 1,
                "actual final-replica framebuffer missing");
        require(terminalFrames >= 1,
                "actual source terminal framebuffer missing");
        require(settledFrames >= 2,
                "actual settled framebuffer window missing");
        require(CLIENT.stream().anyMatch(row ->
                        row.get("capture").getAsBoolean()
                                && row.get("victimDrawCurrent")
                                .getAsBoolean()
                                && row.get("victimState")
                                .getAsString()
                                .equals("SPECIAL_HURT")),
                "capture lacks actual victim hurt_special draw");
        require(CLIENT.stream().anyMatch(row ->
                        row.get("finalReplica").getAsBoolean()
                                && row.get("victimDrawCurrent")
                                .getAsBoolean()
                                && row.get("victimState")
                                .getAsString()
                                .equals("KNOCKDOWN")),
                "final replica lacks actual victim knockdown draw");
        require(CLIENT.stream().anyMatch(row ->
                        row.get("capture").getAsBoolean()
                                && row.get("clockUpdate")
                                .getAsInt() >= 0
                                && row.get("clockUpdate")
                                .getAsInt()
                                < serverFinalSourceUpdate),
                "renderer/framebuffer did not observe source marker before");
        require(CLIENT.stream().anyMatch(row ->
                        row.get("finalReplica").getAsBoolean()
                                && row.get("clockUpdate")
                                .getAsInt()
                                >= serverFinalSourceUpdate),
                "renderer/framebuffer did not observe source marker after");
    }

    private static boolean contactAudioFenceComplete(
            List<dev.capsulearena.client.render.SourceCinematicTargetEffects.Observation>
                    observations) {
        for (var observation : observations) {
            JsonObject contact = GSON.toJsonTree(observation)
                    .getAsJsonObject();
            if (contact.get("soundPath").getAsString().isBlank()) {
                continue;
            }
            if (!contact.get("soundSourceAdmitted").getAsBoolean()) {
                continue;
            }
            if (contact.get("sound").isJsonNull()) {
                if ("source-request-dispatched".equals(
                        contact.get("soundDisposition").getAsString())) {
                    return false;
                }
                continue;
            }
            JsonObject sound = contact.getAsJsonObject("sound");
            if (sound.get("channel").isJsonNull()
                    && sound.get("rejection").isJsonNull()) {
                return false;
            }
        }
        return true;
    }

    private static void validateTargetContacts() {
        require(!TARGET_CONTACTS.isEmpty(),
                "actual cinematic target-contact observations missing");
        var identities = new HashSet<String>();
        var rangedGenericTargets =
                new LinkedHashMap<String, Set<Integer>>();
        var deliveryContacts = new ArrayList<IndexedContact>();
        Set<Integer> expectedRangedRoster = RANGED.equals(scenario)
                ? Set.of(victimId, rangedCowId) : Set.of();
        Set<Integer> allowedTargets = RANGED.equals(scenario)
                ? expectedRangedRoster : Set.of(victimId);
        int rangedSelectionRows = 0;
        var terminalContacts = new ArrayList<JsonObject>();
        for (int index = 0; index < TARGET_CONTACTS.size(); index++) {
            JsonObject contact = TARGET_CONTACTS.get(index);
            require(contact.get("owner").getAsInt() == ownerId,
                    "cinematic contact belongs to another actor");
            int message = contact.get("message").getAsInt();
            require(message == 1 || message == 5,
                    "unattributed cinematic presentation message");
            if (message == 5) terminalContacts.add(contact);
            String branch = contact.get("branch").getAsString();
            boolean delivery = branch.equals("delivery-release")
                    || branch.equals("delivery-terminal")
                    || branch.equals("delivery-arrival");
            if (delivery) {
                require(RANGED.equals(scenario),
                        "type22 delivery escaped ranged fixture");
                require(branch.equals("delivery-arrival")
                                ? allowedTargets.contains(
                                contact.get("target").getAsInt())
                                : contact.get("target").getAsInt() == -1,
                        "type22 delivery target identity differs");
                deliveryContacts.add(new IndexedContact(index, contact));
            } else {
                require(allowedTargets.contains(
                                contact.get("target").getAsInt()),
                        "cinematic contact escaped admitted fixture targets");
            }
            require(!branch.equals("custom-callback-unresolved")
                            && !branch.equals("delivery-factory-open"),
                    "canonical cinematic case reached explicit OPEN branch "
                            + branch);
            String identity = contact.get("epoch").getAsLong() + ":"
                    + contact.get("action").getAsInt() + ":"
                    + contact.get("frame").getAsInt() + ":"
                    + contact.get("ordinal").getAsInt() + ":"
                    + message + ":"
                    + contact.get("target").getAsInt() + ":"
                    + contact.get("member").getAsInt() + ":"
                    + branch + ":"
                    + (delivery
                    ? contact.get("deliveryObjectId").getAsInt() : -1);
            require(identities.add(identity),
                    "duplicate actual contact identity " + identity);

            boolean generic = branch.equals("point")
                    || branch.equals("terminal-point")
                    || branch.equals("empty-node-point-fallback")
                    || branch.equals("ray");
            boolean callback = branch.equals("custom-callback-ray")
                    || branch.equals("custom-callback-return");
            require(generic || callback || delivery,
                    "unknown cinematic presentation branch " + branch);
            if (callback) {
                require(!contact.get("callbackExecution").isJsonNull(),
                        "custom callback branch lacks executed Lua receipt");
            }
            boolean selectionCarrier = generic
                    || branch.equals("custom-callback-return");
            if (RANGED.equals(scenario) && message == 1
                    && selectionCarrier) {
                rangedSelectionRows++;
                require(contact.get("selectionScope").getAsString().equals(
                                "native-CRT-modulo;MC-view-local-seed-and-admitted-roster-adapter"),
                        "ranged generic selection scope differs");
                int raw = contact.get("presentationSelectionRaw").getAsInt();
                require(raw >= 0 && raw <= 32767,
                        "ranged generic selection raw is outside native RAND_MAX");
                var rosterJson = contact.getAsJsonArray(
                        "presentationRoster");
                var roster = new ArrayList<Integer>();
                rosterJson.forEach(value ->
                        roster.add(value.getAsInt()));
                require(roster.size() == expectedRangedRoster.size()
                                && Set.copyOf(roster)
                                .equals(expectedRangedRoster),
                        "ranged generic presentation roster differs from admitted unit/Cow");
                int selected = roster.get(raw % roster.size());
                require(contact.get("target").getAsInt() == selected,
                        "ranged generic marker did not use native raw modulo roster");
                String marker = contact.get("epoch").getAsLong() + ":"
                        + contact.get("action").getAsInt() + ":"
                        + contact.get("frame").getAsInt() + ":"
                        + contact.get("ordinal").getAsInt() + ":"
                        + message;
                rangedGenericTargets.computeIfAbsent(marker,
                                ignored -> new HashSet<>())
                        .add(contact.get("target").getAsInt());
            }
            validateContactEffect(contact);
            if (!delivery) validateContactSound(contact);
        }
        if (MELEE.equals(scenario)) {
            require(terminalContacts.size() == 1,
                    "actual melee terminal OBS presentation missing/repeated");
            JsonObject contact = terminalContacts.getFirst();
            require(contact.get("branch").getAsString()
                            .equals("terminal-point")
                            && contact.get("rangeType").getAsInt() == 1
                            && contact.get("bipcore").isJsonNull(),
                    "terminal borrowed message1 Bipcore/ray branch");
        } else {
            require(terminalContacts.isEmpty(),
                    "ranged final must not manufacture melee terminal contact");
            require(!deliveryContacts.isEmpty()
                            || rangedSelectionRows > 0
                            && !rangedGenericTargets.isEmpty(),
                    "ranged OBS presentation selection/delivery marker missing");
            for (var entry : rangedGenericTargets.entrySet()) {
                require(entry.getValue().size() == 1,
                        "ranged generic marker selected multiple roster targets "
                                + entry.getKey() + " -> " + entry.getValue());
            }
            if (!deliveryContacts.isEmpty()) {
                validateDeliveryContacts(deliveryContacts,
                        expectedRangedRoster);
            }
        }
        validateSoundCallOrder();
    }

    private static void validateSoundCallOrder() {
        var sounds = TARGET_CONTACTS.stream()
                .filter(c -> c.has("sound") && !c.get("sound").isJsonNull())
                .map(c -> c.getAsJsonObject("sound"))
                .sorted(java.util.Comparator.comparingLong(s ->
                        s.getAsJsonObject("sourceEvent").get("dispatchNanos").getAsLong()))
                .toList();
        long previousReturn=0;
        for (JsonObject sound : sounds) {
            long dispatch=sound.getAsJsonObject("sourceEvent").get("dispatchNanos").getAsLong();
            require(dispatch>=previousReturn,"next source 2D call overtook previous host start boundary");
            require(sound.has("preparation")&&!sound.get("preparation").isJsonNull(),"source 2D actual load preparation missing");
            JsonObject prepared=sound.getAsJsonObject("preparation");
            require(prepared.get("disposition").getAsString().equals("static-buffer-ready")
                            &&prepared.get("failure").getAsString().isEmpty()
                            &&prepared.get("startedNanos").getAsLong()>=dispatch
                            &&prepared.get("completedNanos").getAsLong()>=prepared.get("startedNanos").getAsLong(),
                    "source 2D load did not precede actual voice start");
            require(sound.has("startFence") && !sound.get("startFence").isJsonNull(),
                    "source 2D synchronous start boundary missing");
            JsonObject fence=sound.getAsJsonObject("startFence");
            boolean rejected=!sound.get("rejection").isJsonNull();
            JsonObject observation=sound.getAsJsonObject(rejected?"rejection":"channel");
            require(observation!=null,"source 2D start boundary lacks host observation");
            long observed=fence.get("observedAtNanos").getAsLong();
            long returned=fence.get("returnedAtNanos").getAsLong();
            require(fence.get("outcome").getAsString().equals(
                            rejected?"actual-host-rejection":"actual-channel-callback")
                            && dispatch>0 && returned>=observed
                            && observed>=observation.get("observedAtNanos").getAsLong()
                            && observation.get("observedAtNanos").getAsLong()>=dispatch,
                    "source 2D returned before its actual host start/rejection");
            if(!rejected) {
                require(sound.has("preparedHost")&&!sound.get("preparedHost").isJsonNull(),"source 2D prepared host buffer proof missing");
                JsonObject host=sound.getAsJsonObject("preparedHost");
                require(host.get("sameFuture").getAsBoolean()&&host.get("sameDecodedBuffer").getAsBoolean()
                                &&host.get("file").getAsString().equals(prepared.get("file").getAsString())
                                &&host.get("resolvedCalls").getAsInt()>=1
                                &&host.get("observedAtNanos").getAsLong()>=prepared.get("completedNanos").getAsLong()
                                &&observation.get("observedAtNanos").getAsLong()>=host.get("observedAtNanos").getAsLong(),
                        "source 2D actual host changed or reloaded prepared buffer");
            }
            previousReturn=returned;
        }
    }

    private static void validateDeliveryContacts(
            List<IndexedContact> indexed,
            Set<Integer> expectedRoster) {
        require(!expectedRoster.isEmpty(),
                "type22 delivery observations are only admitted in ranged fixture");
        Map<Integer, Map<String, List<IndexedContact>>> byObject =
                new LinkedHashMap<>();
        for (IndexedContact indexedContact : indexed) {
            JsonObject row = indexedContact.row();
            String branch = row.get("branch").getAsString();
            require(row.get("message").getAsInt() == 1,
                    "type22 observation lost its release OBS1 identity");
            var rosterJson = row.getAsJsonArray("presentationRoster");
            var roster = new ArrayList<Integer>();
            rosterJson.forEach(value -> roster.add(value.getAsInt()));
            require(row.get("member").getAsInt() == 0
                            && row.get("presentationSelectionRaw").getAsInt()
                            == -1
                            && row.get("selectionScope").getAsString()
                            .equals("native-primary-or-delivery-branch")
                            && roster.size() == expectedRoster.size()
                            && Set.copyOf(roster).equals(expectedRoster),
                    "type22 observation forged generic selection or lost admitted roster");
            require(row.get("sourceUpdate").getAsInt()
                            == row.get("deliveryReleaseUpdate").getAsInt()
                            && row.get("deliveryReleaseUpdate").getAsInt() >= 0,
                    "type22 release OBS/source-update identity differs");
            require(row.get("deliveryObjectId").getAsInt()
                            <= -1_000_000,
                    "type22 delivery object must use the client-scene negative ID domain");
            require(row.get("callbackExecution").isJsonNull(),
                    "type22 delivery borrowed callback execution");
            require(row.get("traceEffectId").getAsInt() == -1
                            && row.get("tracePath").getAsString().isBlank()
                            && row.get("traceDrawCalls").getAsLong() == 0
                            && row.get("traceSubmittedParticles").getAsLong()
                            == 0,
                    "type22 delivery borrowed generic trace effect");
            require(row.get("bipcore").isJsonNull(),
                    "type22 delivery borrowed melee Bipcore");
            byObject.computeIfAbsent(
                            row.get("deliveryObjectId").getAsInt(),
                            ignored -> new LinkedHashMap<>())
                    .computeIfAbsent(branch,
                            ignored -> new ArrayList<>())
                    .add(indexedContact);
        }

        var chains = new LinkedHashMap<Integer, DeliveryChain>();
        var expiryGroups = new LinkedHashMap<String, List<Integer>>();
        for (var objectEntry : byObject.entrySet()) {
            int objectId = objectEntry.getKey();
            var branches = objectEntry.getValue();
            var releases = branches.getOrDefault(
                    "delivery-release", List.of());
            var terminals = branches.getOrDefault(
                    "delivery-terminal", List.of());
            require(releases.size() == 1 && terminals.size() == 1,
                    "type22 object lacks one release and one terminal observation");
            IndexedContact releaseContact = releases.getFirst();
            IndexedContact terminalContact = terminals.getFirst();
            JsonObject release = releaseContact.row();
            JsonObject terminal = terminalContact.row();
            require(releaseContact.index() < terminalContact.index(),
                    "type22 terminal was observed before its release");
            require(deliveryReleaseIdentity(release).equals(
                            deliveryReleaseIdentity(terminal)),
                    "type22 terminal substituted another release OBS identity");
            require(release.get("target").getAsInt() == -1
                            && release.get("deliveryNativeMessage").getAsInt()
                            == 1
                            && release.get("effectId").getAsInt() == -1
                            && release.get("path").getAsString().isBlank()
                            && release.get("disposition").getAsString().equals(
                            "literal-type22-scene-release")
                            && release.get("deliveryExpiryUpdate").getAsInt()
                            == -1
                            && release.get("deliveryEventSourceUpdate")
                            .getAsInt() == release.get("sourceUpdate").getAsInt()
                            && release.get("deliveryObservedSourceUpdate")
                            .getAsInt() >= release.get("sourceUpdate").getAsInt()
                            && release.get("deliveryCoordinates").getAsString()
                            .equals("source-relative-to-release-point;MC-double-world-translation-adapter")
                            && release.get("deliveryArrivalDisposition")
                            .getAsString().isBlank()
                            && release.get("arrivalWordId").getAsInt() == -1,
                    "type22 release fields differ from literal OBS1 factory birth");
            require(release.get("soundPath").getAsString().isBlank()
                            && !release.get("soundSourceAdmitted").getAsBoolean()
                            && release.get("sound").isJsonNull(),
                    "type22 release borrowed terminal audio");
            DeliveryMotion releaseMotion = validateDeliveryMotion(
                    release.getAsJsonObject("deliveryState"),
                    "type22 release motion state missing");
            require(vectorsClose(releaseMotion.position(),
                            new float[]{0, 0, 0})
                            && releaseMotion.updates() == 0
                            && !releaseMotion.arrived(),
                    "type22 release is not the source-relative initial motion state");
            JsonObject releaseBirth = validateDeliveryScene(
                    release.getAsJsonObject("deliverySceneAtEvent"),
                    release, true, false);
            require(releaseBirth.get("renderedFrames").getAsInt() == 0
                            && releaseBirth.get("modelDraws").getAsLong() == 0
                            && releaseBirth.get(
                            "actualSubmittedModelScale").isJsonNull(),
                    "type22 release birth already claimed renderer/model submission");
            require(vectorsClose(
                            deliveryVector(releaseBirth.getAsJsonObject(
                                            "currentPosition"),
                                    "type22 release scene position missing"),
                            deliveryVector(release.getAsJsonObject("point"),
                                    "type22 release world point missing")),
                    "type22 release scene did not start at its actual node point");
            JsonObject releaseFinal = validateDeliveryScene(
                    release.getAsJsonObject("deliveryScene"),
                    release, false, true);

            int expiry = terminal.get(
                    "deliveryExpiryUpdate").getAsInt();
            require(terminal.get("target").getAsInt() == -1
                            && terminal.get("deliveryNativeMessage").getAsInt()
                            == 2
                            && terminal.get("disposition").getAsString().equals(
                            "literal-type22-MSG2-terminal")
                            && terminal.get("deliveryReleaseUpdate").getAsInt()
                            == release.get("sourceUpdate").getAsInt()
                            && expiry > release.get("sourceUpdate").getAsInt()
                            && terminal.get("deliveryEventSourceUpdate")
                            .getAsInt() == expiry
                            && terminal.get("deliveryObservedSourceUpdate")
                            .getAsInt() >= expiry
                            && terminal.get("deliveryCoordinates").getAsString()
                            .equals("source-relative-to-release-point;MC-double-world-translation-adapter")
                            && terminal.get("deliveryArrivalDisposition")
                            .getAsString().equals(
                            "literal-owner-MSG28-queued-next-source-update-A68")
                            && terminal.get("arrivalWordId").getAsInt() == -1,
                    "type22 terminal fields differ from literal self MSG2");
            DeliveryMotion terminalMotion = validateDeliveryMotion(
                    terminal.getAsJsonObject("deliveryState"),
                    "type22 terminal motion state missing");
            require(terminalMotion.arrived()
                            && terminalMotion.remaining() <= 0
                            && terminalMotion.updates()
                            == expiry
                            - release.get("sourceUpdate").getAsInt()
                            && terminalMotion.updates() >= 1
                            && vectorsClose(terminalMotion.forward(),
                            releaseMotion.forward())
                            && close(terminalMotion.speed(),
                            releaseMotion.speed()),
                    "type22 terminal motion/expiry relation differs from source kernel");
            float[] expectedPosition = releaseMotion.position().clone();
            float expectedRemaining = releaseMotion.remaining();
            for (int update = 0;
                 update < terminalMotion.updates() - 1; update++) {
                require(expectedRemaining > 0,
                        "type22 motion arrived after a state that was already terminal");
                for (int axis = 0; axis < 3; axis++) {
                    expectedPosition[axis] = (float) (
                            (double) releaseMotion.forward()[axis]
                                    * releaseMotion.speed()
                                    + expectedPosition[axis]);
                }
                expectedRemaining = (float) (
                        (double) expectedRemaining
                                - releaseMotion.speed());
            }
            require(expectedRemaining <= 0
                            && vectorsClose(terminalMotion.position(),
                            expectedPosition)
                            && close(terminalMotion.remaining(),
                            expectedRemaining),
                    "type22 terminal state does not replay the literal float32 motion kernel");
            JsonObject terminalEvent = validateDeliveryScene(
                    terminal.getAsJsonObject("deliverySceneAtEvent"),
                    terminal, true, true);
            JsonObject terminalFinal = validateDeliveryScene(
                    terminal.getAsJsonObject("deliveryScene"),
                    terminal, false, true);
            for (JsonObject scene : List.of(
                    releaseFinal, terminalEvent, terminalFinal)) {
                require(scene.get("objectUuid").getAsString().equals(
                                releaseBirth.get("objectUuid").getAsString())
                                && scene.get("modelPath").getAsString().equals(
                                releaseBirth.get("modelPath").getAsString())
                                && close(scene.get("event3ScaleRaw").getAsFloat(),
                                releaseBirth.get("event3ScaleRaw").getAsFloat()),
                        "type22 scene identity/model changed across release and MSG2");
            }
            require(releaseFinal.get("modelDraws").getAsLong()
                            >= terminalEvent.get("modelDraws").getAsLong()
                            && terminalFinal.get("modelDraws").getAsLong()
                            >= terminalEvent.get("modelDraws").getAsLong(),
                    "type22 cumulative scene draw counters regressed after MSG2");
            require(vectorsClose(
                            deliveryVector(terminalEvent.getAsJsonObject(
                                            "currentPosition"),
                                    "type22 terminal scene position missing"),
                            deliveryVector(terminal.getAsJsonObject("point"),
                                    "type22 terminal world point missing")),
                    "type22 terminal effect did not use the actual object position");
            if (!terminal.get("path").getAsString().isBlank()) {
                require(terminal.get("effectId").getAsInt() >= 0
                                && terminal.get("drawCalls").getAsLong() > 0
                                && terminal.get("submittedParticles")
                                .getAsLong() > 0,
                        "type22 active terminal FX has no actual draw submission");
            } else {
                require(terminal.get("effectId").getAsInt() == -1
                                && terminal.get("drawCalls").getAsLong() == 0
                                && terminal.get("submittedParticles")
                                .getAsLong() == 0,
                        "empty type22 terminal FX path created a presentation effect");
            }
            validateDeliverySound(terminal,
                    releaseBirth.get("objectUuid").getAsString());
            chains.put(objectId, new DeliveryChain(
                    releaseContact.index(), terminalContact.index(),
                    release, terminal));
            String expiryKey = release.get("owner").getAsInt() + ":"
                    + release.get("epoch").getAsLong() + ":" + expiry;
            expiryGroups.computeIfAbsent(expiryKey,
                            ignored -> new ArrayList<>())
                    .add(objectId);
        }

        var arrivalObjects = new HashSet<Integer>();
        var capturedReactions =
                new ArrayList<CapturedReactionEvidence>();
        for (var objectEntry : byObject.entrySet()) {
            int objectId = objectEntry.getKey();
            var arrivals = objectEntry.getValue().getOrDefault(
                    "delivery-arrival", List.of());
            if (arrivals.isEmpty()) continue;
            arrivalObjects.add(objectId);
            DeliveryChain chain = chains.get(objectId);
            var targets = new HashSet<Integer>();
            for (IndexedContact arrivalContact : arrivals) {
                JsonObject arrival = arrivalContact.row();
                require(chain.terminalIndex() < arrivalContact.index(),
                        "type22 arrival was observed before terminal MSG2");
                require(deliveryReleaseIdentity(arrival).equals(
                                deliveryReleaseIdentity(chain.release())),
                        "type22 arrival substituted another release OBS identity");
                int target = arrival.get("target").getAsInt();
                require(expectedRoster.contains(target)
                                && targets.add(target),
                        "type22 arrival target escaped or duplicated retained roster");
                require(arrival.get("deliveryNativeMessage").getAsInt()
                                == 0x0C
                                && arrival.get("effectId").getAsInt() == -1
                                && arrival.get("path").getAsString().isBlank()
                                && arrival.get("disposition").getAsString()
                                .equals("literal-type22-A68-roster-arrival")
                                && arrival.get("deliveryExpiryUpdate").getAsInt()
                                == chain.terminal().get(
                                "deliveryExpiryUpdate").getAsInt()
                                && arrival.get("deliveryEventSourceUpdate")
                                .getAsInt() == chain.terminal().get(
                                "deliveryExpiryUpdate").getAsInt() + 1
                                && arrival.get("deliveryObservedSourceUpdate")
                                .getAsInt() >= arrival.get(
                                "deliveryEventSourceUpdate").getAsInt()
                                && arrival.get(
                                "deliveryArrivalDisposition").getAsString()
                                .equals("actual-roster0C-dispatched;actual-690A00-word")
                                && arrival.get("arrivalWordId").getAsInt() >= 0
                                && arrival.get("deliveryState").isJsonNull()
                                && arrival.get("deliveryScene").isJsonNull()
                                && arrival.get(
                                "deliverySceneAtEvent").isJsonNull()
                                && arrival.get("deliveryCoordinates")
                                .getAsString().isBlank(),
                        "type22 next-owner-update arrival fields differ from A68/0C observation");
                require(arrival.get("soundPath").getAsString().isBlank()
                                && !arrival.get("soundSourceAdmitted")
                                .getAsBoolean()
                                && arrival.get("sound").isJsonNull(),
                        "type22 arrival borrowed terminal audio");
                CapturedReactionEvidence evidence =
                        validateVictimReaction(arrival,
                                arrivalContact.index());
                if (evidence != null) {
                    capturedReactions.add(evidence);
                }
            }
            require(targets.equals(expectedRoster),
                    "type22 coalesced arrival did not retain the complete unit/Cow roster");
        }
        require(!arrivalObjects.isEmpty(),
                "type22 release/terminal chain never reached next-owner arrival");
        for (var entry : expiryGroups.entrySet()) {
            long admitted = entry.getValue().stream()
                    .filter(arrivalObjects::contains).count();
            require(admitted == 1,
                    "type22 A68 coalescing admitted zero or multiple objects for one expiry");
        }
        capturedReactions.sort(Comparator.comparingInt(
                CapturedReactionEvidence::index));
        require(capturedReactions.size() >= 2,
                "type22 captured0C repeated actual renderer contacts missing");
        boolean resetSeen = false;
        for (int index = 1; index < capturedReactions.size(); index++) {
            CapturedReactionEvidence previous =
                    capturedReactions.get(index - 1);
            CapturedReactionEvidence current =
                    capturedReactions.get(index);
            require(current.sourceUpdate() > previous.sourceUpdate()
                            && current.generation() > previous.generation()
                            && current.renderer() == previous.renderer()
                            && current.playbackEpoch()
                            > previous.playbackEpoch()
                            && current.obsEpoch() > previous.obsEpoch(),
                    "type22 captured0C repeated contact did not start a new renderer/OBS epoch");
            resetSeen |= current.firstFrame() + 1.0E-6f
                    < previous.lastFrame();
        }
        require(resetSeen,
                "type22 captured0C repeated contact never reset the source frame");
        require(capturedReactions.getLast().terminalHolds() >= 2,
                "type22 captured0C terminal source frame was not held across actual draws");
    }

    private static CapturedReactionEvidence validateVictimReaction(
            JsonObject arrival, int arrivalIndex) {
        require(arrival.has("victimReaction")
                        && !arrival.get("victimReaction").isJsonNull(),
                "type22 accepted 0C arrival lacks a victim reaction receipt");
        JsonObject receipt =
                arrival.getAsJsonObject("victimReaction");
        int target = arrival.get("target").getAsInt();
        String targetUuid;
        if (target == setupReceipt.victimEntityId()) {
            targetUuid = setupReceipt.victimUuid();
        } else if (target == setupReceipt.rangedCowId()) {
            targetUuid = setupReceipt.rangedCowUuid();
        } else {
            throw new IllegalStateException(
                    "type22 victim reaction target escaped setup identity");
        }
        try {
            UUID.fromString(setupReceipt.actorUuid());
            UUID.fromString(targetUuid);
        } catch (IllegalArgumentException | NullPointerException error) {
            throw new IllegalStateException(
                    "type22 victim reaction UUID identity missing", error);
        }
        JsonObject key = receipt.getAsJsonObject("key");
        require(key != null
                        && key.get("caster").getAsString()
                        .equals(setupReceipt.actorUuid())
                        && key.get("epoch").getAsLong()
                        == arrival.get("epoch").getAsLong()
                        && key.get("objectId").getAsInt()
                        == arrival.get("deliveryObjectId").getAsInt()
                        && key.get("victim").getAsString()
                        .equals(targetUuid)
                        && key.get("sourceUpdate").getAsInt()
                        == arrival.get(
                        "deliveryEventSourceUpdate").getAsInt(),
                "type22 victim reaction key differs from arrival identity");
        float hpBefore = receipt.get("hpBefore").getAsFloat();
        float hpAfter = receipt.get("hpAfter").getAsFloat();
        require(receipt.get("targetId").getAsInt() == target
                        && receipt.get("inputScope").getAsString().equals(
                        "MC alive/respawn and active-casting-FSM adapter; not raw native memory")
                        && Float.isFinite(hpBefore)
                        && Float.isFinite(hpAfter)
                        && close(hpBefore, hpAfter)
                        && receipt.get("reactionSequenceBefore").getAsInt()
                        == receipt.get(
                        "reactionSequenceAfter").getAsInt(),
                "type22 event0C changed HP/legacy hit sequence or lost target scope");
        if (target == setupReceipt.rangedCowId()) {
            require(receipt.get("captorId").getAsInt() == -1
                            && receipt.get("unitStatus").getAsInt() == -1
                            && receipt.get(
                            "movementStateRaw").getAsInt() == -1
                            && receipt.get("unit").getAsString().isBlank()
                            && receipt.get("model").getAsString().isBlank()
                            && receipt.get("action").getAsString().isBlank()
                            && receipt.get(
                            "animation").getAsString().isBlank()
                            && receipt.get("disposition").getAsString().equals(
                            "explicit-MC-living-target-extension-no-CUnit-FSM")
                            && receipt.get("decision").isJsonNull()
                            && receipt.get("input").isJsonNull()
                            && receipt.get(
                            "reactionSequenceBefore").getAsInt() == 0
                            && receipt.get("generation").getAsLong() == 0
                            && receipt.getAsJsonArray("draws").isEmpty(),
                    "type22 Cow extension masqueraded as native CUnit event0C");
            return null;
        }

        require(receipt.get("unit").getAsString().equals(
                        setupReceipt.victimUnit()),
                "type22 captured0C receipt belongs to another victim unit");
        JsonObject inputJson = receipt.getAsJsonObject("input");
        require(inputJson != null && inputJson.size() == 6
                        && inputJson.has("spawnState")
                        && inputJson.has("attackProtected")
                        && inputJson.has("unitStatus")
                        && inputJson.has("captorId")
                        && inputJson.has("senderId")
                        && inputJson.has("movementStateRaw"),
                "type22 captured0C MC input receipt missing");
        SourceCinematicVictimContact.Input input =
                GSON.fromJson(inputJson,
                        SourceCinematicVictimContact.Input.class);
        require(input.spawnState() == 2
                        && !input.attackProtected()
                        && input.unitStatus()
                        == receipt.get("unitStatus").getAsInt()
                        && input.unitStatus() == 4
                        && input.captorId()
                        == receipt.get("captorId").getAsInt()
                        && input.captorId()
                        == arrival.get("owner").getAsInt()
                        && input.senderId()
                        == arrival.get("owner").getAsInt()
                        && input.movementStateRaw()
                        == receipt.get(
                        "movementStateRaw").getAsInt()
                        && input.movementStateRaw() != 12
                        && input.movementStateRaw() != 13,
                "type22 captured0C input is not the live same-captor status4 branch");
        SourceCinematicVictimContact.Decision expectedDecision =
                SourceCinematicVictimContact.decide(input);
        SourceCinematicVictimContact.Decision actualDecision =
                GSON.fromJson(receipt.getAsJsonObject("decision"),
                        SourceCinematicVictimContact.Decision.class);
        require(expectedDecision.equals(actualDecision)
                        && expectedDecision.disposition().equals(
                        "native-captured0C-HurtInit-control0")
                        && receipt.get("disposition").getAsString().equals(
                        expectedDecision.disposition()),
                "type22 captured0C source decision/disposition differs");
        SourceReactionTimeline.Profile profile =
                SourceReactionTimeline.get(
                        receipt.get("unit").getAsString(),
                        "hurt_special");
        require(profile != null && profile.supportedClock()
                        && receipt.get("model").getAsString().equals(
                        profile.model())
                        && receipt.get("action").getAsString().equals(
                        profile.action())
                        && receipt.get("animation").getAsString().equals(
                        profile.animation()),
                "type22 captured0C model/action/ANI differs from frozen source profile");
        SourceActionTiming.Plan plan =
                SourceActionTiming.resolveSampled(
                        profile.sourceControls(), profile.frames(), 1);
        require(plan != null,
                "type22 captured0C exact source reaction profile is OPEN");
        var draws = receipt.getAsJsonArray("draws");
        require(draws != null && !draws.isEmpty(),
                "type22 captured0C actual renderer draw receipt missing");
        long renderer = -1, playbackEpoch = -1, obsEpoch = -1;
        double previousAge = -1;
        float previousFrame = -1;
        long previousTick = -1;
        int terminalHolds = 0;
        float firstFrame = 0, lastFrame = 0;
        for (int index = 0; index < draws.size(); index++) {
            JsonObject draw = draws.get(index).getAsJsonObject();
            long drawRenderer = draw.get("renderer").getAsLong();
            long drawPlaybackEpoch =
                    draw.get("playbackEpoch").getAsLong();
            long drawObsEpoch = draw.get("obsEpoch").getAsLong();
            long worldTick = draw.get("tick").getAsLong();
            require(draw.has("entityTick"),"type22 captured0C actual client entity tick missing");
            long tick = draw.get("entityTick").getAsLong();
            double sourceUpdates =
                    draw.get("sourceUpdates").getAsDouble();
            float drawPrevious =
                    draw.get("previousFrame").getAsFloat();
            float frame = draw.get("frame").getAsFloat();
            float rate = draw.get("rate").getAsFloat();
            require(drawRenderer > 0 && drawPlaybackEpoch > 0
                            && drawObsEpoch == drawPlaybackEpoch
                            && tick >= 0
                            && worldTick>=0 && Double.isFinite(sourceUpdates)
                            && Float.isFinite(drawPrevious)
                            && Float.isFinite(frame)
                            && Float.isFinite(rate)
                            && draw.get("meshGroups").getAsInt() > 0,
                    "type22 captured0C draw lacks actual renderer/mesh evidence");
            require(draw.get("model").getAsString().equals(
                            (ContentIdentity.namespace()+":"+ContentIdentity.root()+"/models/")
                                    + profile.model() + ".mod")
                            && draw.get("animation").getAsString().equals(
                            (ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/")
                                    + profile.animation() + ".ani")
                            && draw.get("obsAction").getAsString()
                            .equals("hurt_special"),
                    "type22 captured0C draw carrier/OBS action differs");
            require(sourceUpdates >= -1.0E-6
                            && sourceUpdates
                            <= plan.terminalSourceUpdate() + 1.0E-6
                            && close(frame,
                            plan.delayedFrameAtSourceUpdates(
                                    sourceUpdates))
                            && close(rate,
                            plan.delayedRateAtSourceUpdates(
                                    sourceUpdates)),
                    "type22 captured0C draw did not replay source action timing");
            if (index == 0) {
                renderer = drawRenderer;
                playbackEpoch = drawPlaybackEpoch;
                obsEpoch = drawObsEpoch;
                firstFrame = frame;
            }
            require(drawRenderer == renderer
                            && drawPlaybackEpoch == playbackEpoch
                            && drawObsEpoch == obsEpoch,
                    "type22 captured0C renderer epoch changed inside one contact");
            if (index > 0) {
                require(sourceUpdates + 1.0E-6 >= previousAge
                                && frame + 1.0E-6f
                                >= previousFrame
                                && tick >= previousTick,
                        "type22 captured0C per-contact age/frame/tick regressed");
            }
            previousAge = sourceUpdates;
            previousFrame = frame;
            previousTick = tick;
            lastFrame = frame;
            if (sourceUpdates
                    >= plan.terminalSourceUpdate() - 1.0E-6
                    && close(frame, profile.frames() - 1)) {
                terminalHolds++;
            }
        }
        long generationValue =
                receipt.get("generation").getAsLong();
        require(generationValue > 0,
                "type22 captured0C generation missing");
        return new CapturedReactionEvidence(
                arrivalIndex, key.get("sourceUpdate").getAsInt(),
                generationValue, renderer, playbackEpoch, obsEpoch,
                firstFrame, lastFrame, terminalHolds);
    }

    private static String deliveryReleaseIdentity(JsonObject row) {
        return row.get("owner").getAsInt() + "\u001f"
                + row.get("epoch").getAsLong() + "\u001f"
                + row.get("form").getAsString() + "\u001f"
                + row.get("action").getAsInt() + "\u001f"
                + row.get("frame").getAsInt() + "\u001f"
                + row.get("ordinal").getAsInt() + "\u001f"
                + row.get("message").getAsInt() + "\u001f"
                + row.get("sourceUpdate").getAsInt() + "\u001f"
                + row.get("setterUpdate").getAsInt() + "\u001f"
                + row.get("token").getAsString() + "\u001f"
                + row.get("selectedSlot").getAsInt() + "\u001f"
                + row.get("selectedWeapon").getAsInt() + "\u001f"
                + row.get("member").getAsInt();
    }

    private static JsonObject validateDeliveryScene(
            JsonObject scene, JsonObject row,
            boolean atEvent, boolean requireDraws) {
        require(scene != null, "type22 actual scene snapshot missing");
        require(scene.get("objectId").getAsInt()
                        == row.get("deliveryObjectId").getAsInt(),
                "type22 scene belongs to another object");
        try {
            UUID.fromString(scene.get("objectUuid").getAsString());
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException(
                    "type22 scene object UUID missing", error);
        }
        var profile =
                dev.capsulearena.combat.SourceMissileModelProfile.forWeapon(
                        row.get("selectedWeapon").getAsInt());
        float rawScale = scene.get("event3ScaleRaw").getAsFloat();
        require(profile != null
                        && scene.get("modelPath").getAsString()
                        .equals(profile.modelPath())
                        && Float.isFinite(rawScale)
                        && close(rawScale, profile.event3ScaleRaw()),
                "type22 scene model/scale differs from frozen selected-weapon profile");
        int renderedFrames = scene.get("renderedFrames").getAsInt();
        long modelDraws = scene.get("modelDraws").getAsLong();
        require(renderedFrames >= 0 && modelDraws >= 0,
                "type22 scene draw counters are invalid");
        deliveryVector(scene.getAsJsonObject("currentPosition"),
                "type22 scene current position is nonfinite");
        if (atEvent) {
            require(!scene.get("removed").getAsBoolean(),
                    "type22 scene was already removed at its source event");
        }
        if (requireDraws) {
            require(renderedFrames > 0,
                    "type22 renderer was never invoked");
            require(modelDraws > 0,
                    "type22 renderer invocations submitted no actual model draw");
            require(!scene.get(
                            "actualSubmittedModelScale").isJsonNull(),
                    "type22 actual submitted model scale missing");
            float submitted = scene.get(
                    "actualSubmittedModelScale").getAsFloat();
            require(Float.isFinite(submitted)
                            && close(submitted,
                            dev.capsulearena.combat.ArenaCombatSpatialAdapter
                                    .toMinecraftModelScale(rawScale)),
                    "type22 actual submitted model scale differs from source-world adapter");
        }
        return scene;
    }

    private static DeliveryMotion validateDeliveryMotion(
            JsonObject state, String message) {
        require(state != null, message);
        float[] position = deliveryVector(
                state.getAsJsonObject("position"), message);
        float[] forward = deliveryVector(
                state.getAsJsonObject("forward"), message);
        float speed = state.get("speed").getAsFloat();
        float remaining = state.get("remaining").getAsFloat();
        int updates = state.get("updates").getAsInt();
        require(Float.isFinite(speed) && Float.isFinite(remaining)
                        && updates >= 0,
                message);
        return new DeliveryMotion(position, forward, speed, remaining,
                updates, state.get("arrived").getAsBoolean());
    }

    private static float[] deliveryVector(
            JsonObject vector, String message) {
        require(vector != null, message);
        float[] result = {
                vector.get("x").getAsFloat(),
                vector.get("y").getAsFloat(),
                vector.get("z").getAsFloat()
        };
        require(Float.isFinite(result[0])
                        && Float.isFinite(result[1])
                        && Float.isFinite(result[2]),
                message);
        return result;
    }

    private static boolean vectorsClose(float[] left, float[] right) {
        return close(left[0], right[0])
                && close(left[1], right[1])
                && close(left[2], right[2]);
    }

    private static boolean close(float left, float right) {
        return Math.abs((double) left - right)
                <= 1.0E-6 * Math.max(1.0,
                Math.max(Math.abs(left), Math.abs(right)));
    }

    private static void validateDeliverySound(
            JsonObject contact, String objectUuid) {
        String path = contact.get("soundPath").getAsString();
        require(!path.isBlank(),
                "type22 terminal source sound path missing");
        require(contact.get("soundSourceAdmitted").getAsBoolean()
                        && !contact.get("sound").isJsonNull(),
                "type22 terminal actual sound producer/voice absent");
        require(contact.get("soundDisposition").getAsString().equals(
                        "source-type22-terminal-request-dispatched"),
                "type22 terminal sound disposition differs");
        JsonObject sound = contact.getAsJsonObject("sound");
        require(sound.get("handle").getAsLong() > 0
                        && sound.get("requestedHandle").getAsLong() == 0
                        && sound.get("slot").getAsInt() >= 0
                        && sound.get("slot").getAsInt() < 4,
                "type22 terminal sound did not use a fresh requested handle0 pool slot");
        require(Math.abs(sound.get("gain").getAsFloat() - 2.0f)
                        < 1.0E-6f
                        && Math.abs(sound.get("pan").getAsFloat() - 0.5f)
                        < 1.0E-6f
                        && sound.get("bus").getAsInt() == 0
                        && sound.get("relative").getAsBoolean()
                        && sound.get("attenuation").getAsString()
                        .equals("NONE")
                        && sound.get("category").getAsString()
                        .equals("NEUTRAL"),
                "wrong actual type22 terminal voice parameters");
        JsonObject event = sound.getAsJsonObject("sourceEvent");
        JsonObject sourceContact = event.getAsJsonObject("contact");
        require(event.get("producer").getAsString().equals(
                        "cinematic-type22-MSG2-2d-C4B500")
                        && event.get("formId").getAsString().equals(
                        contact.get("form").getAsString())
                        && sourceContact.get("ownerId").getAsInt()
                        == contact.get("owner").getAsInt()
                        && sourceContact.get("ownerUuid").getAsString()
                        .equals(setupReceipt.actorUuid())
                        && sourceContact.get("callerUuid").getAsString()
                        .equals(objectUuid)
                        && sourceContact.get("objectId").getAsInt()
                        == contact.get("deliveryObjectId").getAsInt()
                        && sourceContact.get("weaponId").getAsInt()
                        == contact.get("selectedWeapon").getAsInt()
                        && sourceContact.get("sourcePath").getAsString()
                        .equals(path)
                        && sourceContact.get("sequence").getAsLong()
                        == contact.get("deliveryExpiryUpdate").getAsInt()
                        && sourceContact.get("epoch").getAsLong()
                        == contact.get("epoch").getAsLong()
                        && sourceContact.get("releaseUpdate").getAsInt()
                        == contact.get("deliveryReleaseUpdate").getAsInt()
                        && sourceContact.get("expiryUpdate").getAsInt()
                        == contact.get("deliveryExpiryUpdate").getAsInt(),
                "actual type22 terminal voice belongs to another delivery object");
        require(event.get("dispatchNanos").getAsLong()
                        >= contact.get("contactNanos").getAsLong()
                        && contact.get("contactNanos").getAsLong()
                        >= contact.get("obsMessageNanos").getAsLong(),
                "type22 terminal sound dispatch preceded its MSG2 observation");
        JsonObject rejection = sound.get("rejection").isJsonNull()
                ? null : sound.getAsJsonObject("rejection");
        JsonObject channel = sound.get("channel").isJsonNull()
                ? null : sound.getAsJsonObject("channel");
        if (rejection != null) {
            require(channel == null
                            && !rejection.get("reason")
                            .getAsString().isBlank(),
                    "type22 host audio rejection is ambiguous or lacks a reason");
        } else {
            require(channel != null
                            && !channel.get("retiredAtCallback").getAsBoolean()
                            && channel.get("playbackRunningAfterFence")
                            .getAsBoolean()
                            && channel.get("observedAtNanos").getAsLong()
                            >= event.get("dispatchNanos").getAsLong(),
                    "type22 terminal voice has no live host channel start");
        }
    }

    private static void validateContactEffect(JsonObject contact) {
        int effectId = contact.get("effectId").getAsInt();
        if (effectId >= 0) {
            require(contact.get("drawCalls").getAsLong() > 0
                            && contact.get("submittedParticles").getAsLong() > 0,
                    "source-active impact did not reach actual draw submissions");
        }
        int traceEffectId = contact.get("traceEffectId").getAsInt();
        if (traceEffectId >= 0) {
            require(contact.get("traceDrawCalls").getAsLong() > 0
                            && contact.get("traceSubmittedParticles").getAsLong() > 0,
                    "source-active trace did not reach actual draw submissions");
        }
        if (contact.get("branch").getAsString().equals("ray")
                && !contact.get("tracePath").getAsString().isBlank()) {
            require(traceEffectId >= 0,
                    "literal generic ray path did not create a trace effect");
        }
    }

    private static void validateContactSound(JsonObject contact) {
        String path = contact.get("soundPath").getAsString();
        if (path.isBlank()) {
            require(!contact.get("soundSourceAdmitted").getAsBoolean()
                            && contact.get("sound").isJsonNull(),
                    "empty primary sound borrowed another contact voice");
            return;
        }
        require(contact.get("soundSourceAdmitted").getAsBoolean()
                        && !contact.get("sound").isJsonNull(),
                "native contact sound producer/voice absent");
        JsonObject sound = contact.getAsJsonObject("sound");
        require(Math.abs(sound.get("gain").getAsFloat() - 2.0f)
                        < 1.0E-6f
                        && Math.abs(sound.get("pan").getAsFloat() - 0.5f)
                        < 1.0E-6f
                        && sound.get("bus").getAsInt() == 0
                        && sound.get("relative").getAsBoolean()
                        && sound.get("attenuation").getAsString()
                        .equals("NONE"),
                "wrong actual contact voice parameters");
        JsonObject event = sound.getAsJsonObject("sourceEvent");
        JsonObject sourceContact = event.getAsJsonObject("contact");
        JsonObject marker = sourceContact.getAsJsonObject("marker");
        require(event.get("producer").getAsString()
                        .equals("cinematic-OBS-contact-2d-C4B500")
                        && event.get("formId").getAsString()
                        .equals(contact.get("form").getAsString())
                        && sourceContact.get("ownerId").getAsInt()
                        == contact.get("owner").getAsInt()
                        && sourceContact.get("targetId").getAsInt()
                        == contact.get("target").getAsInt()
                        && sourceContact.get("weaponId").getAsInt()
                        == contact.get("selectedWeapon").getAsInt()
                        && sourceContact.get("sourcePath").getAsString()
                        .equals(path)
                        && marker.get("epoch").getAsLong()
                        == contact.get("epoch").getAsLong()
                        && marker.get("action").getAsInt()
                        == contact.get("action").getAsInt()
                        && marker.get("frame").getAsInt()
                        == contact.get("frame").getAsInt()
                        && marker.get("ordinal").getAsInt()
                        == contact.get("ordinal").getAsInt()
                        && marker.get("sourceUpdate").getAsInt()
                        == contact.get("sourceUpdate").getAsInt()
                        && marker.get("member").getAsInt()
                        == contact.get("member").getAsInt(),
                "actual contact voice belongs to another source marker");
        int expectedTargetKind =
                contact.get("target").getAsInt() == victimId ? 7 : 0;
        require(sourceContact.get("nativeTargetKind").getAsInt()
                        == expectedTargetKind
                        && sourceContact.get("livingMobExtension")
                        .getAsBoolean() == (expectedTargetKind == 0),
                "actual contact voice target-kind adapter differs");
        require(event.get("dispatchNanos").getAsLong()
                        >= contact.get("contactNanos").getAsLong()
                        && contact.get("contactNanos").getAsLong()
                        >= contact.get("obsMessageNanos").getAsLong(),
                "contact sound dispatch preceded its OBS marker");
        JsonObject rejection = sound.get("rejection").isJsonNull()
                ? null : sound.getAsJsonObject("rejection");
        if (rejection != null) {
            require(!rejection.get("reason").getAsString().isBlank(),
                    "host audio rejection lacks an explicit reason");
        } else {
            require(contactHasStartedChannel(contact),
                    "actual contact voice has no live host channel start");
        }
    }

    private static boolean contactHasStartedChannel(JsonObject contact) {
        if (!contact.has("sound") || contact.get("sound").isJsonNull()) {
            return false;
        }
        if (contactHasHostRejection(contact)) return false;
        JsonObject sound = contact.getAsJsonObject("sound");
        if (sound.get("channel").isJsonNull()) return false;
        JsonObject channel = sound.getAsJsonObject("channel");
        return !channel.get("retiredAtCallback").getAsBoolean()
                && channel.get("playbackRunningAfterFence").getAsBoolean();
    }

    private static boolean contactHasHostRejection(JsonObject contact) {
        return contact.has("sound")
                && !contact.get("sound").isJsonNull()
                && !contact.getAsJsonObject("sound")
                .get("rejection").isJsonNull();
    }

    private static JsonObject artifact(
            Path path, String kind) throws Exception {
        var row = new JsonObject();
        row.addProperty("path", relative(path));
        row.addProperty("kind", kind);
        row.addProperty("sha256", HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                        .digest(Files.readAllBytes(path))));
        return row;
    }

    private static void next(int value) {
        stage = value;
        ticks = 0;
    }
    private static int expectedTargets(){return RANGED.equals(scenario)?2:1;}

    private static UnitEntity owner() {
        var player = Minecraft.getInstance().player;
        return player != null
                && player.getVehicle()
                instanceof UnitEntity actor
                && actor.getTestFixtureGeneration()
                == generation ? actor : null;
    }

    private static UnitEntity victim() {
        var level = Minecraft.getInstance().level;
        return level != null
                && level.getEntity(victimId)
                instanceof UnitEntity victim
                ? victim : null;
    }

    private static Path root() {
        return Path.of(System.getProperty(
                        ArenaScenarioTests.PROJECT_ROOT_PROP, "."))
                .toAbsolutePath().normalize();
    }

    private static String relative(Path path) {
        return root().relativize(path).toString()
                .replace('\\', '/');
    }

    private static void require(
            boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
