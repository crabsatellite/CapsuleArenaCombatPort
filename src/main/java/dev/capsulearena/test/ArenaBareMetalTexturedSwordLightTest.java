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
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.data.SourceSwordLightProfile;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.ArenaSwordLightRuntime;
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

/** Textured, particle-blend, five-node source CSwordLight framebuffer variant. */
public final class ArenaBareMetalTexturedSwordLightTest {
    public static final String SCENARIO = "runtime_render_textured_sword_light";
    private static final String UNIT_ID = "16052";
    private static final int EXPECTED_TRAIL_COUNT = 5;
    private static final int MINIMUM_STRONG_CHANGED_PIXELS = 64;
    private static final int REQUIRED_PHASE_FRAMES = 3;
    private static final int MAXIMUM_CAPTURE_FRAMES = 1024;
    private static final long MAXIMUM_CAPTURE_BYTES = 512L * 1024L * 1024L;
    private static final int CAPTURE_FRAMERATE_LIMIT = 60;
    private static Integer previousFramerateLimit;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static int entityId = -1;
    private static int expectedGeneration = -1;
    private static boolean visibleStarted;
    private static int maximumRenderableTrails;
    private static int maximumRenderablePairs;
    private static int idleFrames;
    private static int visibleFrames;
    private static int strongVisibleFrames;
    private static int startupUnderdrawFrames;
    private static int lowAlphaFrames;
    private static int terminalZeroFrames;
    private static int monotoneFadeSuffixFrames;
    private static int submittedAlphaFadeSuffixFrames;
    private static int recoveryFrames;
    private static int minimumStrongChangedPixels;
    private static int subTenPercentAlphaVisibleFrames;
    private static int maximumSourceUndefinedUvPairs;
    private static NativeImage beforeImage;
    private static boolean captureInProgress;
    private static CapturePhase pendingPhase = CapturePhase.NONE;
    private static Path outputDirectory;
    private static String evidencePath = "";
    private static String framebufferFailure = "";
    private static final List<Frame> frames = new ArrayList<>();
    private static final List<CapturedFrame> captures = new ArrayList<>();
    private static long capturedImageBytes;

    private ArenaBareMetalTexturedSwordLightTest() {}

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
            fail("stage timed out: " + stage);
            return finish();
        }
        return switch (stage) {
            case PREPARE -> {
                // Bound capture cost without skipping rendered frames or changing simulation ticks.
                // This temporary fixture setting is restored; never save the user's options.
                previousFramerateLimit = minecraft.options.framerateLimit().get();
                minecraft.options.framerateLimit().set(CAPTURE_FRAMERATE_LIMIT);
                BareMetalCombatFixturePayload payload =
                        new BareMetalCombatFixturePayload(
                                UNIT_ID, "visual_melee_no_target");
                expectedGeneration = payload.generation();
                PacketDistributor.sendToServer(payload);
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> {
                UnitEntity entity = currentMachine();
                if (entity != null && UNIT_ID.equals(entity.getUnitId())
                        && entity.getTestFixtureGeneration() == expectedGeneration) {
                    entityId = entity.getId();
                    validateSourceProfile(entity);
                    pressOriginalKey1();
                    advance(Stage.WAIT_SLOT);
                }
                yield null;
            }
            case WAIT_SLOT -> {
                UnitEntity entity = currentMachine();
                if (entity != null && entity.getWeaponSlot() == 0) {
                    try {
                        outputDirectory = projectRoot().resolve(("run/"+ContentIdentity.researchPrefix()+"tests"))
                                .resolve("textured-sword-light-framebuffer-" + UUID.randomUUID());
                        Files.createDirectories(outputDirectory);
                    } catch (IOException exception) {
                        fail("cannot create textured sword-light evidence directory: " + exception);
                        yield finish();
                    }
                    advance(Stage.WARMUP);
                }
                yield null;
            }
            case WARMUP -> {
                if (idleFrames >= REQUIRED_PHASE_FRAMES && stageTicks >= 20) {
                    ArenaRuntimeTests.pressPrimaryAttack();
                    advance(Stage.WAIT_VISIBLE);
                }
                yield null;
            }
            case WAIT_VISIBLE -> {
                UnitEntity entity = currentMachine();
                sampleRuntimeGeometry();
                if (entity != null && ArenaSwordLightRuntime.hasRenderableTrail(entityId)) {
                    visibleStarted = true;
                    advance(Stage.SAMPLE);
                }
                yield null;
            }
            case SAMPLE -> {
                UnitEntity entity = currentMachine();
                sampleRuntimeGeometry();
                if (entity != null && visibleStarted
                        && entity.getSyncedAttackFsmState() == AttackState.IDLE
                        && !ArenaSwordLightRuntime.hasRenderableTrail(entityId)) {
                    advance(Stage.WAIT_RECOVERY);
                }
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

    private static void validateSourceProfile(UnitEntity entity) {
        if (entity.getUnitDefinition() == null) {
            fail("textured sword-light unit definition was not loaded");
            return;
        }
        SourceSwordLightProfile profile = entity.getUnitDefinition()
                .getSourceSwordLightProfile();
        List<String> nodes = entity.getUnitDefinition()
                .getSourceWeaponAttachmentNodesForSlot(0).stream()
                .filter(entity.getUnitDefinition()::isSourceSwordLightNode)
                .toList();
        if (profile.widthRaw() != 45
                || Math.abs(profile.widthBlocks() - 1.125f) > 1.0E-6f
                || Math.abs(profile.interpolationDistanceRaw() - 10.0f) > 1.0E-6f
                || !profile.texturePath().equals("Txrs\\3159.txr")
                || Math.abs(profile.alphaDecayPerRender() - 0.85f) > 1.0E-5f
                || profile.blendModeRaw() != 7
                || nodes.size() != EXPECTED_TRAIL_COUNT) {
            fail("Kerberos Bucue H source CSwordLight profile drifted: "
                    + profile + " nodes=" + nodes);
        }
    }

    private static void sampleRuntimeGeometry() {
        maximumRenderableTrails = Math.max(maximumRenderableTrails,
                ArenaSwordLightRuntime.renderableTrailCount(entityId));
        maximumRenderablePairs = Math.max(maximumRenderablePairs,
                ArenaSwordLightRuntime.renderablePairCount(entityId));
    }

    public static void beforeRender() {
        if (!isActive() || captureInProgress || beforeImage != null
                || outputDirectory == null || !evidencePath.isBlank()) return;
        CapturePhase phase = capturePhase();
        if (phase == CapturePhase.NONE) return;
        if (captures.size() >= MAXIMUM_CAPTURE_FRAMES) {
            framebufferFailure = "textured sword-light capture truncated before fixed-input window ended";
            return;
        }
        pendingPhase = phase;
        captureInProgress = true;
        beforeImage = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }

    public static void render(Camera camera) {
        if (isActive() && entityId >= 0) {
            ArenaSwordLightRuntime.render(camera, entityId);
        }
    }

    public static void afterRender() {
        NativeImage before = beforeImage;
        CapturePhase phase = pendingPhase;
        if (!isActive() || !captureInProgress || before == null
                || phase == CapturePhase.NONE) return;
        beforeImage = null;
        pendingPhase = CapturePhase.NONE;
        NativeImage after = null;
        try {
            after = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
            if (before.getWidth() != after.getWidth()
                    || before.getHeight() != after.getHeight()) {
                throw new IllegalStateException("framebuffer dimensions changed inside one frame");
            }
            long bytes = (long) before.getWidth() * before.getHeight() * 8L;
            if (capturedImageBytes + bytes > MAXIMUM_CAPTURE_BYTES) {
                throw new IllegalStateException("framebuffer capture memory bound reached before completion");
            }
            captures.add(new CapturedFrame(captures.size(), phase,
                    dev.capsulearena.client.camera.ArenaCameraController.appliedFrames(),
                    before, after, ArenaSwordLightRuntime.lastRenderedMaximumAlphaByte(entityId),
                    ArenaSwordLightRuntime.lastRenderedShaderName(entityId),
                    ArenaSwordLightRuntime.lastRenderedSourceUndefinedUvPairCount(entityId)));
            capturedImageBytes += bytes;
            before = null;
            after = null;
            switch (phase) {
                case IDLE -> idleFrames++;
                case VISIBLE -> visibleFrames++;
                case RECOVERY -> recoveryFrames++;
                case NONE -> { }
            }
            sampleRuntimeGeometry();
        } catch (Throwable throwable) {
            framebufferFailure = "textured sword-light capture failed: "
                    + throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
        } finally {
            if (before != null) before.close();
            if (after != null) after.close();
            captureInProgress = false;
        }
    }

    /** Encode evidence only after the input/animation window has completed. */
    private static void materializeCaptures() {
        try {
            for (CapturedFrame capture : captures) {
                NativeImage before = capture.before();
                NativeImage after = capture.after();
                int width = after.getWidth(), height = after.getHeight();
                int changed = 0, minX = width, minY = height, maxX = -1, maxY = -1;
                String stem = String.format("frame-%03d-%s", capture.index(),
                        capture.phase().name().toLowerCase(Locale.ROOT));
                Path beforePath = outputDirectory.resolve(stem + "-before.png");
                Path afterPath = outputDirectory.resolve(stem + "-after.png");
                Path diffPath = outputDirectory.resolve(stem + "-diff.png");
                try (NativeImage diff = new NativeImage(width, height, true)) {
                    for (int y = 0; y < height; y++) {
                        for (int x = 0; x < width; x++) {
                            boolean different = before.getPixelRGBA(x, y) != after.getPixelRGBA(x, y);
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
                frames.add(new Frame(capture.index(), capture.phase(), capture.worldFrame(),
                        width, height, changed, changed == 0 ? 0 : minX, changed == 0 ? 0 : minY,
                        changed == 0 ? 0 : maxX - minX + 1, changed == 0 ? 0 : maxY - minY + 1,
                        relative(projectRoot(), beforePath), sha256(beforePath),
                        relative(projectRoot(), afterPath), sha256(afterPath),
                        relative(projectRoot(), diffPath), sha256(diffPath),
                        capture.maximumSubmittedAlphaByte(), capture.actualShader(),
                        capture.sourceUndefinedUvPairCount()));
                maximumSourceUndefinedUvPairs = Math.max(maximumSourceUndefinedUvPairs,
                        capture.sourceUndefinedUvPairCount());
                if (capture.maximumSubmittedAlphaByte() > 0
                        && capture.maximumSubmittedAlphaByte() <= 25 && changed > 0) {
                    subTenPercentAlphaVisibleFrames++;
                }
            }
        } catch (IOException exception) {
            framebufferFailure = "failed to materialize captured sword-light framebuffers: " + exception;
        } finally {
            for (CapturedFrame capture : captures) {
                capture.before().close();
                capture.after().close();
            }
            captures.clear();
        }
    }

    private static CapturePhase capturePhase() {
        // The driver owns capture bounds. A vanished trail must not skip frames.
        return switch (stage) {
            case WARMUP -> CapturePhase.IDLE;
            case WAIT_VISIBLE, SAMPLE -> CapturePhase.VISIBLE;
            case WAIT_RECOVERY -> CapturePhase.RECOVERY;
            default -> CapturePhase.NONE;
        };
    }

    private static void persist() {
        if (!evidencePath.isBlank()) return;
        materializeCaptures();
        if (beforeImage != null) {
            beforeImage.close();
            beforeImage = null;
        }
        long previousWorld = -1;
        int previousPhase = -1;
        List<Integer> visiblePixels = new ArrayList<>();
        boolean strongStarted = false;
        boolean terminalZeroStarted = false;
        List<Integer> positiveVisiblePixels = new ArrayList<>();
        for (Frame frame : frames) {
            if (previousWorld >= 0 && frame.worldFrame() != previousWorld + 1
                    && framebufferFailure.isBlank()) {
                framebufferFailure = "textured sword-light skipped or repeated a world frame";
            }
            previousWorld = frame.worldFrame();
            if (frame.phase().ordinal() < previousPhase && framebufferFailure.isBlank()) {
                framebufferFailure = "textured sword-light phase order regressed";
            }
            previousPhase = frame.phase().ordinal();
            if (frame.phase() != CapturePhase.VISIBLE && frame.changedPixels() != 0
                    && framebufferFailure.isBlank()) {
                framebufferFailure = "textured sword light drew during "
                        + frame.phase().name().toLowerCase(Locale.ROOT);
            }
            if (frame.phase() == CapturePhase.VISIBLE) {
                visiblePixels.add(frame.changedPixels());
                if (frame.changedPixels() > 0) {
                    positiveVisiblePixels.add(frame.changedPixels());
                }
                if (!strongStarted) {
                    if (frame.changedPixels() >= MINIMUM_STRONG_CHANGED_PIXELS) {
                        strongStarted = true;
                        strongVisibleFrames++;
                        minimumStrongChangedPixels = frame.changedPixels();
                    } else {
                        startupUnderdrawFrames++;
                    }
                } else if (frame.changedPixels() == 0) {
                    terminalZeroStarted = true;
                    terminalZeroFrames++;
                } else if (frame.changedPixels() >= MINIMUM_STRONG_CHANGED_PIXELS) {
                    if (terminalZeroStarted && framebufferFailure.isBlank()) {
                        framebufferFailure = "textured sword light reappeared after terminal zero";
                    }
                    strongVisibleFrames++;
                    minimumStrongChangedPixels = Math.min(
                            minimumStrongChangedPixels, frame.changedPixels());
                } else {
                    if (terminalZeroStarted && framebufferFailure.isBlank()) {
                        framebufferFailure = "textured sword light reappeared after terminal zero";
                    }
                    lowAlphaFrames++;
                }
            }
        }
        if (!positiveVisiblePixels.isEmpty()) {
            monotoneFadeSuffixFrames = 1;
            for (int index = positiveVisiblePixels.size() - 1; index > 0; index--) {
                if (positiveVisiblePixels.get(index - 1)
                        < positiveVisiblePixels.get(index)) break;
                monotoneFadeSuffixFrames++;
            }
        }
        List<Integer> submittedAlpha = frames.stream()
                .filter(frame -> frame.phase() == CapturePhase.VISIBLE
                        && frame.maximumSubmittedAlphaByte() > 0)
                .map(Frame::maximumSubmittedAlphaByte).toList();
        if (!submittedAlpha.isEmpty()) {
            submittedAlphaFadeSuffixFrames = 1;
            for (int index = submittedAlpha.size() - 1; index > 0; index--) {
                if (submittedAlpha.get(index - 1) < submittedAlpha.get(index)) break;
                submittedAlphaFadeSuffixFrames++;
            }
        }
        if (idleFrames < REQUIRED_PHASE_FRAMES || recoveryFrames < REQUIRED_PHASE_FRAMES
                || strongVisibleFrames < REQUIRED_PHASE_FRAMES
                || submittedAlphaFadeSuffixFrames < REQUIRED_PHASE_FRAMES) {
            if (framebufferFailure.isBlank()) {
                framebufferFailure = "textured sword-light framebuffer lifecycle coverage incomplete";
            }
        }
        if (maximumRenderableTrails != EXPECTED_TRAIL_COUNT && framebufferFailure.isBlank()) {
            framebufferFailure = "expected five simultaneous source trails, observed "
                    + maximumRenderableTrails;
        }
        if (subTenPercentAlphaVisibleFrames < 3 && framebufferFailure.isBlank()) {
            framebufferFailure = "source trail has no three framebuffer-visible frames below alpha 0.1; observed="
                    + subTenPercentAlphaVisibleFrames;
        }
        if (maximumSourceUndefinedUvPairs <= 0 && framebufferFailure.isBlank()) {
            framebufferFailure = "textured sword-light never exercised the declared source-indeterminate first-use UV adapter";
        }
        long draws = ArenaSwordLightRuntime.renderedDrawCount(entityId);
        long texturedDraws = ArenaSwordLightRuntime.texturedDrawCount(entityId);
        long particleBlendDraws = ArenaSwordLightRuntime.particleBlendDrawCount(entityId);
        if ((draws <= 0 || texturedDraws != draws || particleBlendDraws != draws)
                && framebufferFailure.isBlank()) {
            framebufferFailure = "textured/particle-blend renderer telemetry diverged: "
                    + draws + "/" + texturedDraws + "/" + particleBlendDraws;
        }
        try {
            JsonObject json = new JsonObject();
            json.addProperty("schemaVersion", 3);
            json.addProperty("scenario", SCENARIO);
            json.addProperty("capturedAtUtc", Instant.now().toString());
            json.addProperty("unitId", UNIT_ID);
            json.addProperty("sourceModelId", "3979");
            json.addProperty("sourceWeaponId", 42735);
            json.addProperty("sourceTexturePath", "Txrs\\3159.txr");
            json.addProperty("sourceBlendModeRaw", 7);
            json.addProperty("sourceWidthRaw", 45);
            json.addProperty("sourceWidthBlocks", 1.125f);
            json.addProperty("sourceAlphaDecayPerRender", 0.85f);
            json.addProperty("sourceNodeCount", EXPECTED_TRAIL_COUNT);
            json.addProperty("minimumStrongChangedPixelsRequired",
                    MINIMUM_STRONG_CHANGED_PIXELS);
            json.addProperty("idleFrameCount", idleFrames);
            json.addProperty("visibleFrameCount", visibleFrames);
            json.addProperty("strongVisibleFrameCount", strongVisibleFrames);
            json.addProperty("startupUnderdrawFrameCount", startupUnderdrawFrames);
            json.addProperty("lowAlphaFrameCount", lowAlphaFrames);
            json.addProperty("terminalZeroFrameCount", terminalZeroFrames);
            json.addProperty("monotoneFadeSuffixFrameCount", monotoneFadeSuffixFrames);
            json.addProperty("submittedAlphaFadeSuffixFrameCount", submittedAlphaFadeSuffixFrames);
            json.addProperty("recoveryFrameCount", recoveryFrames);
            json.addProperty("minimumStrongChangedPixels", minimumStrongChangedPixels);
            json.addProperty("subTenPercentAlphaVisibleFrameCount", subTenPercentAlphaVisibleFrames);
            json.addProperty("capturePolicy", "complete-input-window-independent-of-trail-existence");
            json.addProperty("captureWindowComplete", stage == Stage.WAIT_RECOVERY || stage == Stage.COMPLETE);
            json.addProperty("capturedFrameCount", frames.size());
            json.addProperty("maximumCaptureFrames", MAXIMUM_CAPTURE_FRAMES);
            json.addProperty("frameEncodingPolicy", "deferred-until-input-window-complete");
            json.addProperty("capturedImageBytes", capturedImageBytes);
            json.addProperty("maximumCaptureBytes", MAXIMUM_CAPTURE_BYTES);
            json.addProperty("captureFramerateLimit", CAPTURE_FRAMERATE_LIMIT);
            json.addProperty("maximumRenderableTrailCount", maximumRenderableTrails);
            json.addProperty("maximumRenderablePairCount", maximumRenderablePairs);
            json.addProperty("renderedDrawCount", draws);
            json.addProperty("texturedDrawCount", texturedDraws);
            json.addProperty("particleBlendDrawCount", particleBlendDraws);
            json.addProperty("sourceUndefinedUvAdapter",
                    ArenaSwordLightRuntime.SOURCE_UNDEFINED_UV_ADAPTER);
            json.addProperty("maximumSourceUndefinedUvPairCount",
                    maximumSourceUndefinedUvPairs);
            JsonArray frameJson = new JsonArray();
            for (Frame frame : frames) {
                JsonObject item = new JsonObject();
                item.addProperty("captureIndex", frame.index());
                item.addProperty("phase", frame.phase().name().toLowerCase(Locale.ROOT));
                item.addProperty("worldRenderFrame", frame.worldFrame());
                item.addProperty("maximumSubmittedAlphaByte", frame.maximumSubmittedAlphaByte());
                item.addProperty("actualShader", frame.actualShader());
                item.addProperty("sourceUndefinedUvPairCount",
                        frame.sourceUndefinedUvPairCount());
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
                frameJson.add(item);
            }
            json.add("frames", frameJson);
            json.addProperty("claimStatus",
                    "actual-client-framebuffer-source-textured-five-node-cswordlight-complete-window-zero-alpha-reference-low-alpha-pixels-and-explicit-indeterminate-first-use-uv-adapter-verified-original-client-differential-open");
            json.addProperty("passed", framebufferFailure.isBlank());
            json.addProperty("failure", framebufferFailure);
            Path sequence = outputDirectory.resolve("sequence.json");
            Files.writeString(sequence, GSON.toJson(json) + System.lineSeparator(),
                    StandardCharsets.UTF_8);
            Files.writeString(projectRoot().resolve(
                            (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"textured-sword-light-framebuffer.json")),
                    GSON.toJson(json) + System.lineSeparator(), StandardCharsets.UTF_8);
            evidencePath = relative(projectRoot(), sequence);
            if (!framebufferFailure.isBlank()) fail(framebufferFailure);
        } catch (IOException exception) {
            fail("could not persist textured sword-light framebuffer sequence: " + exception);
        }
    }

    private static void pressOriginalKey1() {
        KeyMapping key = Minecraft.getInstance().options.keyHotbarSlots[0];
        if (key.getKey().getValue() != GLFW.GLFW_KEY_1) {
            fail("registered weapon slot 1 is not physical key 1");
            return;
        }
        KeyMapping.click(key.getKey());
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null
                && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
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
        CapsuleArena.LOGGER.info("[ArenaBareMetalTexturedSwordLightTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalTexturedSwordLightTest] {}", message);
    }

    private static Integer finish() {
        if (outputDirectory != null && evidencePath.isBlank()) {
            if (failures > 0 && framebufferFailure.isBlank()) {
                framebufferFailure = "textured sword-light capture ended before window completion";
            }
            persist();
        }
        if (previousFramerateLimit != null) {
            Minecraft.getInstance().options.framerateLimit().set(previousFramerateLimit);
            previousFramerateLimit = null;
        }
        if (failures == 0 && framebufferFailure.isBlank()) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalTexturedSwordLightTest] PASS unit={} textured=3159 blend=7 trails={} startupFrames={} strongFrames={} fadeSuffixFrames={} terminalZeroFrames={} recoveryFrames={} minStrongChangedPixels={} draws={} lowAlphaVisibleFrames={} submittedAlphaFadeFrames={} evidence={} scope=source-textured-five-node-cswordlight-not-original-client-pixel-parity",
                    UNIT_ID, maximumRenderableTrails,
                    startupUnderdrawFrames, strongVisibleFrames,
                    monotoneFadeSuffixFrames, terminalZeroFrames, recoveryFrames,
                    minimumStrongChangedPixels,
                    ArenaSwordLightRuntime.renderedDrawCount(entityId),
                    subTenPercentAlphaVisibleFrames, submittedAlphaFadeSuffixFrames, evidencePath);
        }
        return failures;
    }

    private enum Stage {
        PREPARE, WAIT_SOURCE, WAIT_SLOT, WARMUP, WAIT_VISIBLE,
        SAMPLE, WAIT_RECOVERY, COMPLETE
    }

    private enum CapturePhase { NONE, IDLE, VISIBLE, RECOVERY }

    private record CapturedFrame(int index, CapturePhase phase, long worldFrame,
                                 NativeImage before, NativeImage after,
                                 int maximumSubmittedAlphaByte, String actualShader,
                                 int sourceUndefinedUvPairCount) {}

    private record Frame(
            int index, CapturePhase phase, long worldFrame,
            int width, int height, int changedPixels,
            int boundsX, int boundsY, int boundsWidth, int boundsHeight,
            String beforePath, String beforeSha256,
            String afterPath, String afterSha256,
            String diffPath, String diffSha256,
            int maximumSubmittedAlphaByte, String actualShader,
            int sourceUndefinedUvPairCount) {}
}
