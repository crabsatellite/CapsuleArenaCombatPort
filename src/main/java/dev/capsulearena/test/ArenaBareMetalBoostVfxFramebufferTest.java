package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.SourceTerrainFlags;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectManager;
import dev.capsulearena.vfx.ArenaEffectRenderer;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Physical double-W unit 10001 source boost plus raw-0x1800 auxiliary framebuffer lifecycle, on
 * the 0xC00 floor where Jump stays in its air state. Move's writers decide the model there: the
 * first tap's RUN update 0x6DE800 draws boost_forward_02, the dash draws boost_forward_01..03, and
 * Wait's init 0x6DA740 draws jump_02 (loop 1) when Move returns to Wait, held until the terrain is
 * restored and Jump lands (jump_02, jump_03). Every attachment must come from those actions' OBS
 * attach events or the raw-0x1800 auxiliary, at most once per declaring action; the boost's terminal
 * zero comes after that landing.
 */
public final class ArenaBareMetalBoostVfxFramebufferTest {
    public static final String SCENARIO = "runtime_render_boost_vfx_framebuffer";
    /** The dash loop's set: boost_forward_02's seven OBS attachments plus the 1808 auxiliary. */
    private static final int EXPECTED_EFFECT_COUNT = 8;
    /** The actions the writers draw in this sequence. */
    private static final List<String> SEQUENCE_ACTIONS = List.of(
            "wait_01", "boost_forward_01", "boost_forward_02", "boost_forward_03", "jump_02", "jump_03");
    /** Wait's flight-terrain write (0x6DA740). */
    private static final String WAIT_WRITE_ACTION = "jump_02";
    /** The raw-0x1800 terrain auxiliary, not an OBS attachment. */
    private static final String AUXILIARY_ATTACHMENT = "1808.zfx@NULL";
    /** Ticks Wait's write is held before the terrain is restored. */
    private static final int WAIT_WRITE_HOLD_TICKS = 20;
    private static final List<String> SOURCE_EFFECT_PATHS = List.of(
            "0108.zfx", "0089.zfx", "0024.zfx", "1808.zfx");
    private static final int MINIMUM_STRONG_PIXELS = 8;
    private static final int REQUIRED_PHASE_FRAMES = 3;
    private static final int MAX_CAPTURE_FRAMES = 1024;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static int expectedGeneration = -1;
    private static int entityId = -1;
    private static boolean visibleStarted;
    private static boolean clientDashObserved;
    private static boolean serverDashObserved;
    private static int maximumEffectCount;
    private static int maximum0108Count;
    private static int maximum0089Count;
    private static int maximum0024Count;
    private static int maximum1808Count;
    private static int maximumParticleCount;
    private static int idleFrames;
    private static int visibleFrames;
    private static int startupFrames;
    private static int strongFrames;
    private static int lowAlphaFrames;
    private static int terminalZeroFrames;
    private static int fadeSuffixFrames;
    private static int recoveryFrames;
    private static int minimumStrongPixels;
    private static int strongHeldFrames;
    private static boolean sourceLoopAttachmentSetObserved;
    private static boolean rawC00TerrainObserved;
    private static int exactLoopAnimationFrames;
    private static double maximumAttachmentOriginError;
    private static double frameAttachmentOriginError;
    private static int attachedDrawBatchCount;
    private static int frameAttachedDrawBatchCount;
    private static final List<JsonObject> frameParticleSizeDraws = new ArrayList<>();
    private static int waitWriteTicks, stableSettleTicks;
    private static int waitWriteHeldFrames;
    private static boolean runWriteObserved;
    private static String attachmentBoundFailure = "";
    private static java.util.Map<String, Integer> declaredAttachmentBound = java.util.Map.of();
    private static java.util.Map<String, String> sequenceAnimations = java.util.Map.of();
    private static NativeImage beforeImage;
    private static boolean captureInProgress;
    private static CapturePhase pendingPhase = CapturePhase.NONE;
    private static Path outputDirectory;
    private static String evidencePath = "";
    private static String framebufferFailure = "";
    private static final List<Frame> frames = new ArrayList<>();
    private static boolean terrainSetupRequested;
    private static BlockPos terrainFloor;
    private static BlockPos terrainVolume;
    private static BlockState originalTerrainFloor;
    private static BlockState originalTerrainVolume;
    private static final java.util.Map<BlockPos, BlockState> ownedTerrain =
            new java.util.LinkedHashMap<>();
    private static CompletableFuture<Void> terrainSetupFuture;
    private static CompletableFuture<Void> terrainRestoreFuture;

    private ArenaBareMetalBoostVfxFramebufferTest() {}

    public static void resetForBatch() {
        releaseInput();
        if (beforeImage != null) { beforeImage.close(); beforeImage = null; }
        stage = Stage.PREPARE; stageTicks = 0; failures = 0; expectedGeneration = -1;
        entityId = -1; visibleStarted = false; clientDashObserved = false;
        serverDashObserved = false; maximumEffectCount = 0; maximum0108Count = 0;
        maximum0089Count = 0; maximum0024Count = 0; maximum1808Count = 0;
        maximumParticleCount = 0; idleFrames = 0; visibleFrames = 0;
        startupFrames = 0; strongFrames = 0; lowAlphaFrames = 0;
        terminalZeroFrames = 0; fadeSuffixFrames = 0; recoveryFrames = 0;
        minimumStrongPixels = 0; strongHeldFrames = 0;
        sourceLoopAttachmentSetObserved = false; rawC00TerrainObserved = false;
        exactLoopAnimationFrames = 0; maximumAttachmentOriginError = 0.0;
        frameAttachmentOriginError = 0.0; attachedDrawBatchCount = 0;
        frameAttachedDrawBatchCount = 0; waitWriteTicks = 0; stableSettleTicks = 0;
        waitWriteHeldFrames = 0; runWriteObserved = false; attachmentBoundFailure = "";
        declaredAttachmentBound = java.util.Map.of(); sequenceAnimations = java.util.Map.of();
        frameParticleSizeDraws.clear();
        captureInProgress = false; pendingPhase = CapturePhase.NONE;
        outputDirectory = null; evidencePath = ""; framebufferFailure = ""; frames.clear();
        terrainSetupRequested = false; terrainFloor = null; terrainVolume = null;
        originalTerrainFloor = null; originalTerrainVolume = null;
        terrainSetupFuture = null; terrainRestoreFuture = null;
    }

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        stageTicks++;
        if (!framebufferFailure.isBlank()) {
            fail(framebufferFailure);
            return finish();
        }
        if (stageTicks > 300) {
            releaseInput();
            fail("stage timed out: " + stage);
            return finish();
        }
        return switch (stage) {
            case PREPARE -> {
                BareMetalCombatFixturePayload payload = new BareMetalCombatFixturePayload(
                        "10001", "visual_boost_no_target");
                expectedGeneration = payload.generation();
                PacketDistributor.sendToServer(payload);
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> {
                UnitEntity entity = currentMachine();
                if (entity != null && "10001".equals(entity.getUnitId())
                        && entity.getTestFixtureGeneration() == expectedGeneration
                        && entity.onGround() && stageTicks >= 20) {
                    entityId = entity.getId();
                    validatePhysicalInput();
                    KeyMapping key1 = minecraft.options.keyHotbarSlots[0];
                    if (key1.getKey().getValue() != GLFW.GLFW_KEY_1) {
                        fail("registered source weapon-1 mapping drifted");
                        yield finish();
                    }
                    KeyMapping.click(key1.getKey());
                    try {
                        outputDirectory = projectRoot().resolve(("run/"+ContentIdentity.researchPrefix()+"tests"))
                                .resolve("boost-vfx-framebuffer-" + UUID.randomUUID());
                        Files.createDirectories(outputDirectory);
                    } catch (IOException exception) {
                        fail("cannot create boost framebuffer evidence directory: " + exception);
                        yield finish();
                    }
                    advance(Stage.WAIT_SLOT);
                }
                yield null;
            }
            case WAIT_SLOT -> {
                UnitEntity entity = currentMachine();
                if (entity != null && entity.getWeaponSlot() == 0) {
                    requestTerrainSetup(entity);
                    advance(Stage.WAIT_TERRAIN);
                }
                yield null;
            }
            case WAIT_TERRAIN -> {
                UnitEntity entity = currentMachine();
                if (terrainSetupFuture != null && terrainSetupFuture.isCompletedExceptionally()) {
                    fail("raw-0xC00 terrain setup failed");
                    yield finish();
                }
                if (entity != null && terrainSetupFuture != null
                        && terrainSetupFuture.isDone() && entity.onGround()) {
                    int flags = SourceTerrainFlags.at(entity.level(), entity.blockPosition());
                    rawC00TerrainObserved |= flags == (SourceTerrainFlags.FLIGHT
                            | SourceTerrainFlags.FALLING_SPACE);
                    if (rawC00TerrainObserved) advance(Stage.IDLE_SETTLE);
                }
                yield null;
            }
            case IDLE_SETTLE -> {
                releaseInput();
                if (currentBoostEffects().isEmpty() && stageTicks >= 10) {
                    advance(Stage.WARMUP);
                }
                yield null;
            }
            case WARMUP -> {
                if (idleFrames >= REQUIRED_PHASE_FRAMES && stageTicks >= 10) {
                    minecraft.options.keyUp.setDown(true);
                    advance(Stage.FIRST_TAP);
                }
                yield null;
            }
            case FIRST_TAP -> {
                minecraft.options.keyUp.setDown(true);
                // Multiple logical ticks may run before a world render in a
                // background client. Don't release a tap which was never
                // presented/captured. This changes only the test's physical
                // hold, never freezes world/entity clocks or manufactures PNGs.
                if (stageTicks >= 2 && frames.stream().anyMatch(f -> f.driverStage().equals("FIRST_TAP"))) {
                    minecraft.options.keyUp.setDown(false);
                    advance(Stage.TAP_RELEASE);
                }
                yield null;
            }
            case TAP_RELEASE -> {
                minecraft.options.keyUp.setDown(false);
                if (stageTicks >= 3) {
                    minecraft.options.keyUp.setDown(true);
                    advance(Stage.HOLD_DASH);
                }
                yield null;
            }
            case HOLD_DASH -> {
                minecraft.options.keyUp.setDown(true);
                sampleEffects();
                UnitEntity entity = currentMachine();
                if (entity != null) {
                    clientDashObserved |= entity.getMovementInputSnapshot().boost
                            && entity.getMovementState() == UnitEntity.STATE_DASH;
                    serverDashObserved |= entity.getServerSyncedMovementState()
                            == UnitEntity.STATE_DASH;
                }
                if (stageTicks >= 24 && visibleStarted) {
                    minecraft.options.keyUp.setDown(false);
                    advance(Stage.WAIT_FADE);
                }
                yield null;
            }
            case WAIT_FADE -> {
                minecraft.options.keyUp.setDown(false);
                sampleEffects();
                UnitEntity entity = currentMachine();
                // On this terrain the boost ends in Move's Wait, whose init 0x6DA740 draws jump_02
                // (loop 1); nothing else writes while Move stays there, so its boosters keep
                // emitting. Hold it once the boost's own effect files have drained, then restore
                // the terrain, which lands Jump and ends it.
                if (visibleStarted && entity != null && waitWriteDrawn(entity) && boostOnlyEffectsDrained()) {
                    waitWriteTicks++;
                } else {
                    waitWriteTicks = 0;
                }
                if (waitWriteTicks >= WAIT_WRITE_HOLD_TICKS) {
                    requestTerrainRestore();
                    advance(Stage.WAIT_TERRAIN_RESTORE);
                }
                yield null;
            }
            case WAIT_TERRAIN_RESTORE -> {
                UnitEntity entity = currentMachine();
                if (terrainRestoreFuture != null && terrainRestoreFuture.isCompletedExceptionally()) {
                    fail("raw-0xC00 terrain restore failed");
                    yield finish();
                }
                // On flight terrain without a scene object the unit stands in Jump's air state
                // (0x6D53F0), whose jump_02 writer 0x6D5BB0 is gated off there. Restoring
                // ordinary terrain under it opens that writer and lands it (jump_02, jump_03),
                // whose own booster attachments are not the boost set: settle until the unit
                // is back in Ground and the effects have drained.
                boolean settled = entity != null && terrainRestoreFuture != null
                        && terrainRestoreFuture.isDone()
                        && !SourceTerrainFlags.has(
                        SourceTerrainFlags.at(entity.level(), entity.blockPosition()),
                        SourceTerrainFlags.FALLING_SPACE)
                        && entity.onGround() && !entity.isClientSourceJumpActive()
                        && boostEmissionDrained();
                stableSettleTicks = settled ? stableSettleTicks + 1 : 0;
                if (stableSettleTicks >= 10) advance(Stage.WAIT_RECOVERY);
                yield null;
            }
            case WAIT_RECOVERY -> {
                if (recoveryFrames >= REQUIRED_PHASE_FRAMES) {
                    persist();
                    advance(Stage.COMPLETE);
                }
                yield null;
            }
            case COMPLETE -> finish();
        };
    }

    private static void validatePhysicalInput() {
        KeyMapping key = Minecraft.getInstance().options.keyUp;
        if (key.getKey().getValue() != GLFW.GLFW_KEY_W) {
            fail("registered forward input is not physical W");
        }
    }

    private static List<ArenaEffect> currentBoostEffects() {
        if (entityId < 0) return List.of();
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        return manager.getEffectsForEntity(entityId).stream()
                .map(manager::getEffect)
                .filter(effect -> effect != null
                        && !effect.isSourceModelParked()
                        && SOURCE_EFFECT_PATHS.stream().anyMatch(
                        effect.def.sourcePath::endsWith))
                .toList();
    }

    /** Move is in Wait on flight terrain and the model draws the unit's jump_02 (Wait's flight write). */
    private static boolean waitWriteDrawn(UnitEntity entity) {
        var definition = entity.getUnitDefinition();
        var animation = dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedAnimation(entityId);
        return definition != null && animation != null
                && entity.getVisualMovementFsmState() == dev.capsulearena.movement.MovementState.WAIT
                && animation.equals(definition.getAnimationLocation(
                dev.capsulearena.data.AnimationSlot.fromId(WAIT_WRITE_ACTION)));
    }

    /** No effect file the boost owns is left; jump_02's own boosters may still run. */
    private static boolean boostOnlyEffectsDrained() {
        resolveSequenceDeclarations();
        java.util.Set<String> waitFiles = new java.util.HashSet<>();
        for (String key : declaredAttachments(WAIT_WRITE_ACTION)) waitFiles.add(key.substring(0, key.indexOf('@')));
        return currentBoostEffects().stream().allMatch(effect -> waitFiles.contains(fileName(effect.def.sourcePath)));
    }

    /**
     * Each sequence action's OBS attach events (types 2 and 6) as file@bone, from the unit's model.
     * One action owns one effect per attach (its resource array), so a file@bone is drawn at most
     * once per action declaring it, plus the raw-0x1800 auxiliary once.
     */
    private static void resolveSequenceDeclarations() {
        if (!declaredAttachmentBound.isEmpty()) return;
        UnitEntity entity = currentMachine();
        var definition = entity != null ? entity.getUnitDefinition() : null;
        if (definition == null) return;
        java.util.Map<String, Integer> bound = new java.util.TreeMap<>();
        java.util.Map<String, String> animations = new java.util.TreeMap<>();
        for (String action : SEQUENCE_ACTIONS) {
            var location = definition.getAnimationLocation(dev.capsulearena.data.AnimationSlot.fromId(action));
            if (location != null) animations.put(action, location.toString());
            for (String key : new java.util.HashSet<>(declaredAttachments(action))) bound.merge(key, 1, Integer::sum);
        }
        bound.merge(AUXILIARY_ATTACHMENT, 1, Integer::sum);
        declaredAttachmentBound = java.util.Collections.unmodifiableMap(bound);
        sequenceAnimations = java.util.Collections.unmodifiableMap(animations);
    }

    private static List<String> declaredAttachments(String action) {
        UnitEntity entity = currentMachine();
        var definition = entity != null ? entity.getUnitDefinition() : null;
        var model = definition == null ? null
                : dev.capsulearena.client.model.ArenaModelManager.getModel(definition.getModelLocation());
        var data = model == null ? null : model.getObsDataStore().getAnimation(action);
        if (data == null) return List.of();
        List<String> keys = new ArrayList<>();
        for (var frameEvents : data.getEvents().values()) {
            for (var event : frameEvents) {
                var type = event.resolvedType();
                if (type != dev.capsulearena.animation.obs.AnimEventType.ATTACH_EFFECT
                        && type != dev.capsulearena.animation.obs.AnimEventType.ATTACH_EFFECT_FORCED) continue;
                String bone = event.boneName == null || event.boneName.isEmpty() ? "NULL" : event.boneName;
                keys.add(fileName(data.getResourcePath(event.resourceSlotIndex())) + "@" + bone);
            }
        }
        return keys;
    }

    private static String fileName(String path) {
        if (path == null) return "";
        String normalized = path.replace('\\', '/');
        return normalized.substring(normalized.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
    }

    /** Every drawn attachment is declared, and no file@bone is drawn more often than its actions declare it. */
    private static void checkAttachmentBound(Frame frame) {
        if (!attachmentBoundFailure.isBlank()) return;
        java.util.Map<String, Integer> drawn = new java.util.TreeMap<>();
        for (String attachment : frame.sourceAttachments()) {
            int at = attachment.indexOf('@');
            drawn.merge(fileName(attachment.substring(0, at)) + attachment.substring(at), 1, Integer::sum);
        }
        for (var entry : drawn.entrySet()) {
            int declared = declaredAttachmentBound.getOrDefault(entry.getKey(), 0);
            if (entry.getValue() > declared) {
                attachmentBoundFailure = "frame " + frame.index() + " drew " + entry.getKey() + " x" + entry.getValue()
                        + ", declared by " + declared + " sequence action(s)";
                return;
            }
        }
    }

    private static boolean boostEmissionDrained() {
        // MakeResArray owns resources after their visible action has finished.
        // Require particle/controller quiescence, not deletion of owned handles;
        // the existing isolated framebuffer gate still requires terminal zero.
        return currentBoostEffects().stream().allMatch(effect -> effect.activeParticleCount() == 0
                && (effect.isStopped() || !effect.isBoneAttached()));
    }

    private static void sampleEffects() {
        List<ArenaEffect> effects = currentBoostEffects();
        maximumEffectCount = Math.max(maximumEffectCount, effects.size());
        maximum0108Count = Math.max(maximum0108Count, (int) effects.stream()
                .filter(effect -> effect.def.sourcePath.endsWith("0108.zfx")).count());
        maximum0089Count = Math.max(maximum0089Count, (int) effects.stream()
                .filter(effect -> effect.def.sourcePath.endsWith("0089.zfx")).count());
        maximum0024Count = Math.max(maximum0024Count, (int) effects.stream()
                .filter(effect -> effect.def.sourcePath.endsWith("0024.zfx")).count());
        maximum1808Count = Math.max(maximum1808Count, (int) effects.stream()
                .filter(effect -> effect.def.sourcePath.endsWith("1808.zfx")).count());
        maximumParticleCount = Math.max(maximumParticleCount,
                effects.stream().mapToInt(ArenaEffect::activeParticleCount).sum());
        if (!effects.isEmpty()) visibleStarted = true;
    }

    public static void beforeRender() {
        if (!isActive() || captureInProgress || beforeImage != null
                || outputDirectory == null || !evidencePath.isBlank()) return;
        CapturePhase phase = capturePhase();
        if (phase == CapturePhase.NONE) return;
        if (frames.size() >= MAX_CAPTURE_FRAMES) {
            framebufferFailure = "boost framebuffer capture limit reached before input-window completion";
            return;
        }
        pendingPhase = phase;
        frameAttachmentOriginError = 0.0;
        frameAttachedDrawBatchCount = 0;
        frameParticleSizeDraws.clear();
        captureInProgress = true;
        beforeImage = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }

    public static void render(Camera camera, float partialTick) {
        if (!isActive()) return;
        List<ArenaEffect> effects = currentBoostEffects();
        if (!effects.isEmpty()) ArenaEffectRenderer.render(effects, camera, partialTick);
    }

    /** Called with the actual position consumed by the production renderer. */
    public static void observeEffectRender(ArenaEffect effect, Vec3 submittedPosition) {
        if (!isActive() || !captureInProgress || effect.entityId != entityId
                || !effect.isBoneAttached()) return;
        double error = submittedPosition.distanceTo(effect.getPosition());
        attachedDrawBatchCount++;
        frameAttachedDrawBatchCount++;
        maximumAttachmentOriginError = Math.max(maximumAttachmentOriginError, error);
        frameAttachmentOriginError = Math.max(frameAttachmentOriginError, error);
        if ((!Double.isFinite(error) || error > 1.0E-9) && framebufferFailure.isBlank()) {
            framebufferFailure = "renderer pulled attached ZFX away from the current bone pose: "
                    + effect.getBoneName() + " error=" + error;
        }
    }

    /** Only called after the actual renderer submits this sprite/mesh batch. */
    public static void observeParticleSizeDraw(ArenaEffect effect, dev.capsulearena.vfx.ArenaEmitter emitter) {
        if (!isActive() || !captureInProgress || effect.entityId != entityId || !effect.isBoneAttached()) return;
        int index = effect.getEmitters().indexOf(emitter);
        for (int particleIndex = 0; particleIndex < emitter.getParticles().length; particleIndex++) {
            var particle = emitter.getParticles()[particleIndex];
            if (!particle.alive) continue;
            if (frameParticleSizeDraws.size() >= 8192) { framebufferFailure = "bounded boost size-draw observations exceeded"; return; }
            var row = new JsonObject();
            row.addProperty("stage", "after-actual-BufferUploader.drawWithShader");
            row.addProperty("path", effect.def.sourcePath);
            row.addProperty("effectId", effect.effectId);
            row.addProperty("node", effect.getBoneName());
            row.addProperty("emitter", index);
            row.addProperty("particle", particleIndex);
            row.addProperty("kind", emitter.def.emitterType.value);
            row.addProperty("age", particle.age);
            row.addProperty("lifetime", particle.lifetime);
            row.add("base", GSON.toJsonTree(new float[]{particle.sourceSpawnSizeX, particle.sourceSpawnSizeY, particle.sourceSpawnSizeZ}));
            row.add("size", GSON.toJsonTree(new float[]{particle.sourceSizeX, particle.sourceSizeY, particle.sourceSizeZ}));
            frameParticleSizeDraws.add(row);
        }
    }

    public static void afterRender() {
        NativeImage before = beforeImage;
        CapturePhase phase = pendingPhase;
        if (!isActive() || !captureInProgress || before == null
                || phase == CapturePhase.NONE) return;
        beforeImage = null;
        pendingPhase = CapturePhase.NONE;
        try (before; NativeImage after = Screenshot.takeScreenshot(
                Minecraft.getInstance().getMainRenderTarget())) {
            if (before.getWidth() != after.getWidth()
                    || before.getHeight() != after.getHeight()) {
                framebufferFailure = "boost framebuffer dimensions changed inside one frame";
                return;
            }
            int width = after.getWidth(), height = after.getHeight();
            int changed = 0, minX = width, minY = height, maxX = -1, maxY = -1;
            int index = frames.size();
            String stem = String.format("frame-%03d-%s", index,
                    phase.name().toLowerCase(Locale.ROOT));
            Path beforePath = outputDirectory.resolve(stem + "-before.png");
            Path afterPath = outputDirectory.resolve(stem + "-after.png");
            Path diffPath = outputDirectory.resolve(stem + "-diff.png");
            try (NativeImage diff = new NativeImage(width, height, true)) {
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        boolean different = before.getPixelRGBA(x, y)
                                != after.getPixelRGBA(x, y);
                        diff.setPixelRGBA(x, y, different ? 0xFFFFFFFF : 0xFF000000);
                        if (!different) continue;
                        changed++;
                        minX = Math.min(minX, x);
                        minY = Math.min(minY, y);
                        maxX = Math.max(maxX, x);
                        maxY = Math.max(maxY, y);
                    }
                }
                before.writeToFile(beforePath);
                after.writeToFile(afterPath);
                diff.writeToFile(diffPath);
            }
            long worldFrame = dev.capsulearena.client.camera.ArenaCameraController.appliedFrames();
            UnitEntity entity = currentMachine();
            var animation = dev.capsulearena.client.renderer.UnitMeshRenderer
                    .lastRenderedAnimation(entityId);
            String animationPath = animation != null ? animation.toString() : "";
            if (stage == Stage.HOLD_DASH
                    && animationPath.equals((ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/0645.ani"))) {
                exactLoopAnimationFrames++;
            }
            List<ArenaEffect> effects = currentBoostEffects();
            List<String> attachments = effects.stream().map(effect ->
                    effect.def.sourcePath + "@" + effect.getBoneName()).sorted().toList();
            sourceLoopAttachmentSetObserved |= effects.size() >= EXPECTED_EFFECT_COUNT
                    && attachments.contains((ContentIdentity.root()+"/fxrs/0108.zfx@NULL"))
                    && attachments.contains((ContentIdentity.root()+"/fxrs/1808.zfx@NULL"))
                    && attachments.contains((ContentIdentity.root()+"/fxrs/0089.zfx@booster_01"))
                    && attachments.contains((ContentIdentity.root()+"/fxrs/0089.zfx@booster_02"))
                    && java.util.stream.IntStream.rangeClosed(3, 6).allMatch(indexValue ->
                    attachments.contains((ContentIdentity.root()+"/fxrs/0024.zfx@booster_0") + indexValue));
            frames.add(new Frame(index, phase, worldFrame, width, height, changed,
                    changed == 0 ? 0 : minX, changed == 0 ? 0 : minY,
                    changed == 0 ? 0 : maxX - minX + 1,
                    changed == 0 ? 0 : maxY - minY + 1,
                    relative(projectRoot(), beforePath), sha256(beforePath),
                    relative(projectRoot(), afterPath), sha256(afterPath),
                    relative(projectRoot(), diffPath), sha256(diffPath),
                    stage.name(), stageTicks,
                    entity != null ? entity.tickCount : -1,
                    Minecraft.getInstance().options.keyUp.isDown(),
                    attachments, frameAttachmentOriginError, frameAttachedDrawBatchCount,
                    animationPath, Minecraft.getInstance().level.getDayTime(), List.copyOf(frameParticleSizeDraws)));
            switch (phase) {
                case IDLE -> idleFrames++;
                case VISIBLE -> visibleFrames++;
                case RECOVERY -> recoveryFrames++;
                case NONE -> { }
            }
            sampleEffects();
        } catch (Throwable throwable) {
            framebufferFailure = "boost framebuffer capture failed: "
                    + throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
        } finally {
            captureInProgress = false;
        }
    }

    private static CapturePhase capturePhase() {
        // Sampling depends on the fixed input driver, never on effect existence.
        // Missing effect objects must yield captured zero pixels, not skipped frames.
        return switch (stage) {
            case WARMUP -> CapturePhase.IDLE;
            case FIRST_TAP, TAP_RELEASE, HOLD_DASH, WAIT_FADE -> CapturePhase.VISIBLE;
            case WAIT_TERRAIN_RESTORE -> CapturePhase.SETTLE;
            case WAIT_RECOVERY -> CapturePhase.RECOVERY;
            default -> CapturePhase.NONE;
        };
    }

    private static void persist() {
        if (!evidencePath.isBlank()) return;
        if (beforeImage != null) {
            beforeImage.close();
            beforeImage = null;
        }
        long previousWorld = -1;
        int previousPhase = -1;
        boolean strongStarted = false, terminalZeroStarted = false;
        boolean lowAlphaStarted = false, waitWriteStarted = false;
        int previousLowAlphaPixels = Integer.MAX_VALUE;
        List<Integer> positive = new ArrayList<>();
        resolveSequenceDeclarations();
        String runWrite = sequenceAnimations.get("boost_forward_02");
        String waitWrite = sequenceAnimations.get(WAIT_WRITE_ACTION);
        for (Frame frame : frames) {
            checkAttachmentBound(frame);
            if (frame.phase() != CapturePhase.NONE && !frame.renderedAnimation().isEmpty()
                    && !sequenceAnimations.containsValue(frame.renderedAnimation()) && framebufferFailure.isBlank()) {
                framebufferFailure = "the sequence drew an action no writer selects: " + frame.renderedAnimation();
            }
            // Only the first tap's RUN draws the loop before the dash; its write can reach the
            // model on the frame after the tap's driver stage has moved on to its release.
            if ((frame.driverStage().equals("FIRST_TAP") || frame.driverStage().equals("TAP_RELEASE"))
                    && frame.renderedAnimation().equals(runWrite)) {
                runWriteObserved = true;
            }
            if (previousWorld >= 0 && frame.worldFrame() != previousWorld + 1
                    && framebufferFailure.isBlank()) {
                framebufferFailure = "boost framebuffer skipped or repeated an actual world render frame";
            }
            previousWorld = frame.worldFrame();
            if (frame.phase().ordinal() < previousPhase && framebufferFailure.isBlank()) {
                framebufferFailure = "boost framebuffer phase order regressed";
            }
            previousPhase = frame.phase().ordinal();
            if (frame.phase() != CapturePhase.VISIBLE && frame.phase() != CapturePhase.SETTLE
                    && frame.changedPixels() != 0 && framebufferFailure.isBlank()) {
                framebufferFailure = "boost effect set drew during "
                        + frame.phase().name().toLowerCase(Locale.ROOT);
            }
            int changed = frame.changedPixels();
            // After the boost, Wait's held jump_02 and the landing draw their own boosters: the
            // boost set's terminal zero comes once the restored terrain has landed the unit.
            waitWriteStarted |= frame.driverStage().equals("WAIT_FADE") && frame.renderedAnimation().equals(waitWrite);
            if (frame.phase() == CapturePhase.SETTLE
                    || frame.phase() == CapturePhase.VISIBLE && waitWriteStarted) {
                if (frame.phase() == CapturePhase.VISIBLE) {
                    if (!frame.renderedAnimation().equals(waitWrite) && framebufferFailure.isBlank())
                        framebufferFailure = "Wait's flight-terrain jump_02 was not held while Move stayed in Wait: "
                                + frame.renderedAnimation();
                    waitWriteHeldFrames++;
                }
                if (changed == 0 && frame.sourceAttachments().isEmpty()) {
                    terminalZeroStarted = true;
                    terminalZeroFrames++;
                } else if (terminalZeroStarted && changed > 0 && framebufferFailure.isBlank()) {
                    framebufferFailure = "boost effect set reappeared after terminal zero";
                }
                continue;
            }
            if (frame.phase() != CapturePhase.VISIBLE) continue;
            if (strongStarted && frame.driverStage().equals("HOLD_DASH")
                    && changed < MINIMUM_STRONG_PIXELS && framebufferFailure.isBlank()) {
                framebufferFailure = "boost effect disappeared while physical W was still held";
            }
            if (frame.driverStage().equals("HOLD_DASH") && changed >= MINIMUM_STRONG_PIXELS) {
                strongHeldFrames++;
            }
            if (changed > 0) positive.add(changed);
            if (!strongStarted) {
                if (changed >= MINIMUM_STRONG_PIXELS) {
                    strongStarted = true;
                    strongFrames++;
                    minimumStrongPixels = changed;
                } else {
                    startupFrames++;
                }
            } else if (changed == 0) {
                // A zero-pixel raster sample with live owned effects is not destruction. Native
                // fade/quantization/camera may expose a residual pixel on the following frame
                // without any resurrection; Wait's jump_02 follows the boost directly here.
                if (frame.sourceAttachments().isEmpty() && framebufferFailure.isBlank())
                    framebufferFailure = "boost effect set ended before Wait's flight-terrain write";
            } else if (changed >= MINIMUM_STRONG_PIXELS) {
                if (lowAlphaStarted && framebufferFailure.isBlank())
                    framebufferFailure = "boost effect set reappeared after terminal low-alpha fade";
                strongFrames++;
                minimumStrongPixels = Math.min(minimumStrongPixels, changed);
            } else {
                lowAlphaFrames++;
                if (!frame.driverStage().equals("WAIT_FADE") && framebufferFailure.isBlank())
                    framebufferFailure = "boost effect set underdrew before input release";
                if (changed > previousLowAlphaPixels && framebufferFailure.isBlank())
                    framebufferFailure = "boost effect set brightened inside terminal low-alpha fade";
                lowAlphaStarted = true;
                previousLowAlphaPixels = changed;
            }
        }
        if (!positive.isEmpty()) {
            fadeSuffixFrames = 1;
            for (int index = positive.size() - 1; index > 0; index--) {
                if (positive.get(index - 1) < positive.get(index)) break;
                fadeSuffixFrames++;
            }
        }
        if (!attachmentBoundFailure.isBlank() && framebufferFailure.isBlank()) {
            framebufferFailure = attachmentBoundFailure;
        }
        if (idleFrames < 3 || recoveryFrames < 3 || strongFrames < 3
                || terminalZeroFrames < 1
                || maximumEffectCount < EXPECTED_EFFECT_COUNT
                || !runWriteObserved || waitWriteHeldFrames < REQUIRED_PHASE_FRAMES
                || maximum0108Count < 1 || maximum0089Count < 2
                || maximum0024Count < 4 || maximum1808Count < 1
                || strongHeldFrames < 3 || !sourceLoopAttachmentSetObserved
                || !rawC00TerrainObserved
                || exactLoopAnimationFrames < 3
                || attachedDrawBatchCount < 1 || maximumAttachmentOriginError > 1.0E-9
                || maximumParticleCount <= 0 || !clientDashObserved || !serverDashObserved) {
            if (framebufferFailure.isBlank()) {
                framebufferFailure = "boost ZFX framebuffer/input/effect coverage incomplete";
            }
        }
        try {
            JsonObject json = new JsonObject();
            json.addProperty("schemaVersion", 5);
            json.addProperty("terminalZeroPolicy", "after-terrain-restore-landing-owned-source-effects-empty-and-no-pixels");
            json.add("sequenceActions", GSON.toJsonTree(SEQUENCE_ACTIONS));
            json.add("sequenceAnimations", GSON.toJsonTree(sequenceAnimations));
            json.add("declaredAttachmentBound", GSON.toJsonTree(declaredAttachmentBound));
            json.addProperty("attachmentBoundFailure", attachmentBoundFailure);
            json.addProperty("runWriteObserved", runWriteObserved);
            json.addProperty("waitWriteHeldFrameCount", waitWriteHeldFrames);
            json.addProperty("scenario", SCENARIO);
            json.addProperty("capturedAtUtc", Instant.now().toString());
            json.addProperty("unitId", "10001");
            json.addProperty("sourceAnimation", "boost_forward_02");
            JsonArray paths = new JsonArray();
            paths.add("Fxrs\\0108.zfx");
            paths.add("Fxrs\\0089.zfx");
            paths.add("Fxrs\\0024.zfx");
            paths.add("Fxrs\\1808.zfx");
            json.add("sourceEffectPaths", paths);
            JsonObject counts = new JsonObject();
            counts.addProperty("0108.zfx", 1);
            counts.addProperty("0089.zfx", 2);
            counts.addProperty("0024.zfx", 4);
            counts.addProperty("1808.zfx", 1);
            json.add("sourceEffectCounts", counts);
            json.addProperty("sourceAttachmentCount", EXPECTED_EFFECT_COUNT);
            json.addProperty("physicalInput", "double-tap-and-hold-W");
            json.addProperty("sourceTerrainFlags", "0x0C00");
            json.addProperty("terrainAdapter", "end_stone surface plus structure_void falling-space volume marker");
            json.addProperty("capturePolicy", "every-world-render-frame-from-warmup-through-recovery-independent-of-effect-existence");
            json.addProperty("maximumCaptureFrames", MAX_CAPTURE_FRAMES);
            json.addProperty("captureWindowComplete", stage == Stage.WAIT_RECOVERY || stage == Stage.COMPLETE);
            json.addProperty("capturedFrameCount", frames.size());
            json.addProperty("strongHeldFrameCount", strongHeldFrames);
            json.addProperty("sourceLoopAttachmentSetObserved", sourceLoopAttachmentSetObserved);
            json.addProperty("rawC00TerrainObserved", rawC00TerrainObserved);
            json.addProperty("exactLoopAnimationFrameCount", exactLoopAnimationFrames);
            json.addProperty("fixtureLighting", "fixed-daytime-6000-no-rain");
            json.addProperty("maximumAttachmentOriginErrorBlocks", maximumAttachmentOriginError);
            json.addProperty("attachedDrawBatchCount", attachedDrawBatchCount);
            json.addProperty("clientDashObserved", clientDashObserved);
            json.addProperty("serverDashObserved", serverDashObserved);
            json.addProperty("maximumEffectCount", maximumEffectCount);
            json.addProperty("maximum0108Count", maximum0108Count);
            json.addProperty("maximum0089Count", maximum0089Count);
            json.addProperty("maximum0024Count", maximum0024Count);
            json.addProperty("maximum1808Count", maximum1808Count);
            json.addProperty("maximumParticleCount", maximumParticleCount);
            json.addProperty("minimumStrongChangedPixelsRequired", MINIMUM_STRONG_PIXELS);
            json.addProperty("idleFrameCount", idleFrames);
            json.addProperty("visibleFrameCount", visibleFrames);
            json.addProperty("startupFrameCount", startupFrames);
            json.addProperty("strongVisibleFrameCount", strongFrames);
            json.addProperty("lowAlphaFrameCount", lowAlphaFrames);
            json.addProperty("terminalZeroFrameCount", terminalZeroFrames);
            json.addProperty("monotoneFadeSuffixFrameCount", fadeSuffixFrames);
            json.addProperty("recoveryFrameCount", recoveryFrames);
            json.addProperty("minimumStrongChangedPixels", minimumStrongPixels);
            JsonArray items = new JsonArray();
            for (Frame frame : frames) {
                JsonObject item = new JsonObject();
                item.addProperty("captureIndex", frame.index());
                item.addProperty("phase", frame.phase().name().toLowerCase(Locale.ROOT));
                item.addProperty("worldRenderFrame", frame.worldFrame());
                item.addProperty("driverStage", frame.driverStage());
                item.addProperty("driverStageTick", frame.driverStageTick());
                item.addProperty("entityTick", frame.entityTick());
                item.addProperty("physicalWHeld", frame.physicalWHeld());
                item.add("sourceAttachments", GSON.toJsonTree(frame.sourceAttachments()));
                item.addProperty("maximumAttachmentOriginErrorBlocks", frame.attachmentOriginError());
                item.addProperty("attachedDrawBatchCount", frame.attachedDrawBatches());
                item.addProperty("renderedAnimation", frame.renderedAnimation());
                item.addProperty("worldDayTime", frame.worldDayTime());
                item.add("particleSizeDraws", GSON.toJsonTree(frame.particleSizeDraws()));
                item.addProperty("framebufferWidth", frame.width());
                item.addProperty("framebufferHeight", frame.height());
                item.addProperty("changedPixels", frame.changedPixels());
                item.addProperty("changedBoundsX", frame.boundsX());
                item.addProperty("changedBoundsY", frame.boundsY());
                item.addProperty("changedBoundsWidth", frame.boundsWidth());
                item.addProperty("changedBoundsHeight", frame.boundsHeight());
                item.addProperty("beforePath", frame.beforePath());
                item.addProperty("beforeSha256", frame.beforeSha256());
                item.addProperty("afterPath", frame.afterPath());
                item.addProperty("afterSha256", frame.afterSha256());
                item.addProperty("diffPath", frame.diffPath());
                item.addProperty("diffSha256", frame.diffSha256());
                items.add(item);
            }
            json.add("frames", items);
            json.addProperty("claimStatus",
                    "actual-client-framebuffer-physical-double-W-rawC00-flight-RUN-boost-loop-held-Wait-jump_02-OBS-declared-attachments-plus-1808-auxiliary-startup-continuous-strong-terminal-zero-after-landing-recovery-world-restored-original-client-pixel-differential-open");
            json.addProperty("passed", framebufferFailure.isBlank());
            json.addProperty("failure", framebufferFailure);
            Path sequence = outputDirectory.resolve("sequence.json");
            Files.writeString(sequence, GSON.toJson(json) + System.lineSeparator(),
                    StandardCharsets.UTF_8);
            Files.writeString(projectRoot().resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"boost-vfx-framebuffer.json")),
                    GSON.toJson(json) + System.lineSeparator(), StandardCharsets.UTF_8);
            evidencePath = relative(projectRoot(), sequence);
            if (!framebufferFailure.isBlank()) fail(framebufferFailure);
        } catch (IOException exception) {
            fail("could not persist boost framebuffer sequence: " + exception);
        }
    }

    private static void releaseInput() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.options.keyUp.setDown(false);
    }

    private static void requestTerrainSetup(UnitEntity entity) {
        if (terrainSetupRequested) return;
        terrainSetupRequested = true;
        terrainSetupFuture = new CompletableFuture<>();
        int requestedEntityId = entity.getId();
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) {
            terrainSetupFuture.completeExceptionally(
                    new IllegalStateException("integrated server unavailable"));
            return;
        }
        server.execute(() -> {
            try {
                if (!(server.overworld().getEntity(requestedEntityId)
                        instanceof UnitEntity serverEntity)) {
                    throw new IllegalStateException("server unit unavailable");
                }
                terrainFloor = serverEntity.blockPosition().below();
                terrainVolume = serverEntity.blockPosition();
                originalTerrainFloor = server.overworld().getBlockState(terrainFloor);
                originalTerrainVolume = server.overworld().getBlockState(terrainVolume);
                // Cover the entire physical tap/boost path. A single marker
                // block stops testing the 0xC00 branch as soon as corrected
                // source-speed movement crosses its boundary.
                for (int z = -2; z <= 32; z++) {
                    for (int x = -2; x <= 2; x++) {
                        BlockPos floor = terrainFloor.offset(x, 0, z);
                        BlockPos volume = terrainVolume.offset(x, 0, z);
                        ownedTerrain.put(floor, server.overworld().getBlockState(floor));
                        ownedTerrain.put(volume, server.overworld().getBlockState(volume));
                        server.overworld().setBlock(floor, Blocks.END_STONE.defaultBlockState(), 3);
                        server.overworld().setBlock(volume, Blocks.STRUCTURE_VOID.defaultBlockState(), 3);
                    }
                }
                terrainSetupFuture.complete(null);
            } catch (Throwable throwable) {
                terrainSetupFuture.completeExceptionally(throwable);
            }
        });
    }

    private static void requestTerrainRestore() {
        if (terrainRestoreFuture != null || terrainFloor == null || terrainVolume == null) return;
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) return;
        BlockPos floor = terrainFloor;
        BlockPos volume = terrainVolume;
        BlockState floorState = originalTerrainFloor;
        BlockState volumeState = originalTerrainVolume;
        terrainRestoreFuture = new CompletableFuture<>();
        server.execute(() -> {
            try {
                for (var entry : ownedTerrain.entrySet()) {
                    server.overworld().setBlock(entry.getKey(), entry.getValue(), 3);
                }
                for (var entry : ownedTerrain.entrySet()) {
                    if (!server.overworld().getBlockState(entry.getKey()).equals(entry.getValue())) {
                        throw new IllegalStateException("boost corridor restoration failed: " + entry.getKey());
                    }
                }
                ownedTerrain.clear();
                terrainRestoreFuture.complete(null);
            } catch (Throwable throwable) {
                terrainRestoreFuture.completeExceptionally(throwable);
            }
        });
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null
                && minecraft.player.getVehicle() instanceof UnitEntity entity
                ? entity : null;
    }

    private static Path projectRoot() {
        return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, "."))
                .toAbsolutePath().normalize();
    }

    private static String relative(Path root, Path path) {
        return root.relativize(path.toAbsolutePath().normalize())
                .toString().replace('\\', '/');
    }

    private static String sha256(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var input = Files.newInputStream(path)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    if (read > 0) digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private static boolean isActive() {
        return SCENARIO.equals(System.getProperty(
                ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalBoostVfxFramebufferTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalBoostVfxFramebufferTest] {}", message);
    }

    private static Integer finish() {
        releaseInput();
        if (terrainSetupFuture != null && !terrainSetupFuture.isDone()) return null;
        requestTerrainRestore();
        if (terrainRestoreFuture != null && !terrainRestoreFuture.isDone()) return null;
        if (outputDirectory != null && evidencePath.isBlank()) {
            if (failures > 0 && framebufferFailure.isBlank()) {
                framebufferFailure = "boost scenario ended before capture-window completion";
            }
            persist();
        }
        if (failures == 0 && framebufferFailure.isBlank()) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalBoostVfxFramebufferTest] PASS physical=double-W terrain=0xC00 restored=true effects={} paths=1+2+4+1 particles={} strongFrames={} terminalZeroFrames={} recoveryFrames={} minStrongChangedPixels={} evidence={} scope=seven-OBS-plus-1808-auxiliary-source-boost-effect-set-not-original-client-pixel-parity",
                    maximumEffectCount, maximumParticleCount, strongFrames,
                    terminalZeroFrames, recoveryFrames, minimumStrongPixels,
                    evidencePath);
        }
        return failures;
    }

    private enum Stage {
        PREPARE, WAIT_SOURCE, WAIT_SLOT, WAIT_TERRAIN, IDLE_SETTLE, WARMUP,
        FIRST_TAP, TAP_RELEASE, HOLD_DASH, WAIT_FADE, WAIT_TERRAIN_RESTORE,
        WAIT_RECOVERY, COMPLETE
    }

    private enum CapturePhase { NONE, IDLE, VISIBLE, SETTLE, RECOVERY }

    private record Frame(
            int index, CapturePhase phase, long worldFrame,
            int width, int height, int changedPixels,
            int boundsX, int boundsY, int boundsWidth, int boundsHeight,
            String beforePath, String beforeSha256,
            String afterPath, String afterSha256,
            String diffPath, String diffSha256,
            String driverStage, int driverStageTick, int entityTick,
            boolean physicalWHeld, List<String> sourceAttachments,
            double attachmentOriginError, int attachedDrawBatches,
            String renderedAnimation, long worldDayTime, List<JsonObject> particleSizeDraws) {}
}
