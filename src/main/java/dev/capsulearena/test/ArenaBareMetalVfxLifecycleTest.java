package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.network.BareMetalTestControlPayload;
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
import java.util.UUID;

/** Real-client sampler for stable original effect identity and particle continuity. */
public final class ArenaBareMetalVfxLifecycleTest {
    public static final String SCENARIO = "runtime_render_particle_lifecycle";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MINIMUM_VISIBLE_CHANGED_PIXELS = 8;
    private static final int REQUIRED_PHASE_FRAMES = 3;
    private static final int MAXIMUM_PHASE_FRAMES = 48;
    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static List<Integer> stableEffectIds = List.of();
    private static long stableCreateCount;
    private static long stableBindCount;
    private static int minimumParticles = Integer.MAX_VALUE;
    private static int maximumParticles;
    private static int maximumActiveEffects;
    private static long scopeStopsBeforeAction;
    private static int actionObsEffectsBefore;
    private static int maximumActionObsEffects;
    private static int actionSequenceBefore;
    private static boolean actionObserved;
    private static boolean swordTrailObserved;
    private static int idleTrailFadeTicks;
    private static int globalWeaponLightEffectId = -1;
    private static int maximumIdleRenderableParticles;
    private static boolean exactNodeLookupRoundTripIssued;
    private static boolean exactNodeLookupRoundTripPassed;
    private static int exactNodeLookupEffectId = -1;
    private static int exactNodeLookupBaselineActive;
    private static int exactNodeLookupBaselineDetached;
    private static long exactNodeLookupBaselineSuccess;
    private static long exactNodeLookupBaselineFailure;
    /** Warmup ticks by which the exact-node round trip must have run and re-enabled its resource. */
    private static final int WARMUP_LIMIT_TICKS = 120;
    private static NativeImage beforeSwordLightImage;
    private static boolean framebufferCaptureInProgress;
    private static CapturePhase pendingCapturePhase = CapturePhase.NONE;
    private static Path framebufferOutputDirectory;
    private static String framebufferEvidencePath = "";
    private static String framebufferFailure = "";
    private static boolean visibleFramebufferPhaseStarted;
    private static int idleFramebufferFrames;
    private static int visibleFramebufferFrames;
    private static int strongVisibleFramebufferFrames;
    private static int terminalFadeFramebufferFrames;
    private static int monotoneFadeSuffixFramebufferFrames;
    private static int recoveryFramebufferFrames;
    private static int minimumVisibleChangedPixels;
    private static int maximumRenderableSwordLightPairs;
    private static final List<FramebufferFrame> framebufferFrames = new ArrayList<>();

    private ArenaBareMetalVfxLifecycleTest() {}

    /** @return null while running, otherwise the final failure count. */
    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        stageTicks++;

        return switch (stage) {
            case PREPARE -> {
                PacketDistributor.sendToServer(new BareMetalTestControlPayload("10001"));
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> {
                UnitEntity entity = currentMachine();
                if (entity != null && "10001".equals(entity.getUnitId())) {
                    pressOriginalKey1();
                    advance(Stage.WAIT_SLOT);
                }
                yield null;
            }
            case WAIT_SLOT -> {
                UnitEntity entity = currentMachine();
                if (entity != null && entity.getWeaponSlot() == 0) {
                    advance(Stage.WARMUP);
                }
                yield null;
            }
            case WARMUP -> {
                if (!exactNodeLookupRoundTripIssued && stageTicks >= 40) {
                    exerciseExactNodeLookupRoundTrip();
                    if (failures > 0) yield finish();
                    if (!exactNodeLookupRoundTripIssued && stageTicks >= WARMUP_LIMIT_TICKS) {
                        fail("unit 10001 prepared 0020.zfx resource never appeared for the exact-node round trip");
                        yield finish();
                    }
                    yield null;
                }
                if (failures > 0) yield finish();
                if (exactNodeLookupRoundTripIssued
                        && !exactNodeLookupRoundTripPassed) {
                    validateExactNodeLookupRoundTrip();
                    if (failures > 0) yield finish();
                    if (!exactNodeLookupRoundTripPassed && stageTicks >= WARMUP_LIMIT_TICKS) {
                        ArenaEffect effect = ArenaEffectManager.getInstance().getEffect(exactNodeLookupEffectId);
                        fail("exact node reattach never re-enabled the retained resource: attached="
                                + (effect != null && effect.isBoneAttached())
                                + " renderEnabled=" + (effect != null && effect.isRenderEnabled()));
                        yield finish();
                    }
                    yield null;
                }
                if (stageTicks >= 80) {
                    UnitEntity entity = currentMachine();
                    if (entity == null) {
                        fail("RX-78 fixture disappeared during VFX warmup");
                        yield finish();
                    }
                    ArenaEffectManager manager = ArenaEffectManager.getInstance();
                    stableEffectIds = manager.getEffectsForEntity(entity.getId());
                    stableCreateCount = manager.createdEffectCount();
                    stableBindCount = manager.attachmentBindCount();
                    if (stableEffectIds.isEmpty()) {
                        fail("source OBS global effect identity was not created");
                    }
                    ArenaEffect globalWeaponLight = sourceGlobalWeaponLightEffect(manager);
                    if (globalWeaponLight == null
                            || globalWeaponLight.isStopped()
                            || !globalWeaponLight.isRenderEnabled()
                            || globalWeaponLight.activeParticleCount() <= 0) {
                        fail("RX-78 Global_Script 0020 weapon light was not persistently active on the visible sword node");
                    } else {
                        globalWeaponLightEffectId = stableEffectIds.stream()
                                .filter(id -> manager.getEffect(id) == globalWeaponLight)
                                .findFirst().orElse(-1);
                    }
                    try {
                        framebufferOutputDirectory = projectRoot().resolve(("run/"+ContentIdentity.researchPrefix()+"tests"))
                                .resolve("sword-light-framebuffer-" + UUID.randomUUID());
                        Files.createDirectories(framebufferOutputDirectory);
                    } catch (IOException exception) {
                        fail("cannot create sword-light framebuffer evidence directory: "
                                + exception);
                        yield finish();
                    }
                    advance(Stage.SAMPLE);
                }
                yield null;
            }
            case SAMPLE -> sampleContinuity();
            case WAIT_RIFLE_SLOT -> waitForRifleSlot();
            case WAIT_RIFLE_HIDDEN -> waitForRifleHidden();
            case WAIT_SWORD_RETURN -> waitForSwordReturn();
            case WAIT_ACTION -> waitForAction();
            case WAIT_RECOVERY -> waitForRecovery();
            case COMPLETE -> finish();
        };
    }

    private static Integer sampleContinuity() {
        UnitEntity entity = currentMachine();
        if (entity == null) {
            fail("RX-78 fixture disappeared during VFX sampling");
            return finish();
        }
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        int particles = manager.totalParticleCount();
        minimumParticles = Math.min(minimumParticles, particles);
        maximumParticles = Math.max(maximumParticles, particles);

        List<Integer> currentEffectIds = manager.getEffectsForEntity(entity.getId());
        maximumActiveEffects = Math.max(maximumActiveEffects, currentEffectIds.size());
        int renderableParticles = manager.renderableParticleCountForEntity(entity.getId());
        maximumIdleRenderableParticles = Math.max(
                maximumIdleRenderableParticles, renderableParticles);
        if (!currentEffectIds.containsAll(stableEffectIds)) {
            fail("global OBS effect identity was replaced during animation refresh");
            return finish();
        }
        if (dev.capsulearena.client.MechVfx.hasDuplicateObsEffectKeys(entity.getId())) {
            fail("renderer retained duplicate OBS effects for the same path and bone");
            return finish();
        }
        // The model's effect objects are prepared when it loads; idle refreshes reuse them.
        if (!stableEffectIds.containsAll(currentEffectIds)) {
            var created = new java.util.ArrayList<>(currentEffectIds);
            created.removeAll(stableEffectIds);
            fail("idle animation created effect objects beyond the warmed-up set: warm="
                    + stableEffectIds.size() + " now=" + currentEffectIds.size() + " new=" + created.stream()
                    .map(id -> { var e = manager.getEffect(id); return id + ":" + (e == null ? "?" : e.def.sourcePath); })
                    .toList());
            return finish();
        }
        ArenaEffect globalWeaponLight = sourceGlobalWeaponLightEffect(manager);
        if (globalWeaponLight == null || globalWeaponLightEffectId < 0
                || !currentEffectIds.contains(globalWeaponLightEffectId)
                || globalWeaponLight.isStopped()
                || !globalWeaponLight.isRenderEnabled()
                || globalWeaponLight.activeParticleCount() <= 0
                || renderableParticles <= 0) {
            fail("persistent Global_Script weapon light lost identity, simulation, or visible-node submission while idle");
            return finish();
        }
        if (stageTicks >= 120) {
            long totalScopedStops = dev.capsulearena.client.MechVfx.animationScopeStopCount();
            long createdDelta = manager.createdEffectCount() - stableCreateCount;
            if (createdDelta > 16) {
                fail("animation loop created an unbounded number of effect instances");
                return finish();
            }
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalVfxLifecycleTest] stableGlobalEffects={} createdDelta={} scopedStops={} maxEffects={} bindDelta={} simulatedParticleRange={}..{} maxIdleRenderableParticles={} refreshes={}",
                    stableEffectIds.size(), createdDelta, totalScopedStops, maximumActiveEffects,
                    manager.attachmentBindCount() - stableBindCount,
                    minimumParticles, maximumParticles, maximumIdleRenderableParticles,
                    manager.attachmentRefreshCount());
            pressOriginalKey2();
            advance(Stage.WAIT_RIFLE_SLOT);
        }
        return null;
    }

    private static Integer waitForRifleSlot() {
        UnitEntity entity = currentMachine();
        if (entity != null && entity.getWeaponSlot() == 1) {
            advance(Stage.WAIT_RIFLE_HIDDEN);
        }
        return null;
    }

    private static Integer waitForRifleHidden() {
        UnitEntity entity = currentMachine();
        if (entity == null) return null;
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        ArenaEffect effect = sourceGlobalWeaponLightEffect(manager);
        if (effect == null || globalWeaponLightEffectId < 0
                || !manager.getEffectsForEntity(entity.getId()).contains(
                globalWeaponLightEffectId)) {
            fail("weapon switch replaced the persistent Global_Script weapon-light object");
            return finish();
        }
        if (stageTicks < 8) return null;
        // 0x6B9600 resets the sword-node child (0xBFD5C0: clock and emitters restart; not
        // stopped or detached). With its node hidden the update (0xBEA570) still runs, but the
        // draw pass (0xBEA3E0) skips hidden nodes and emission happens only there: no draw and
        // no new particles until the sword is shown again.
        if (effect.isStopped() || effect.isRenderEnabled() || !effect.isBoneAttached()) {
            fail("rifle selection must hide the sword-node child without stopping or detaching it: stopped="
                    + effect.isStopped() + " renderEnabled=" + effect.isRenderEnabled()
                    + " particles=" + effect.activeParticleCount() + " attached=" + effect.isBoneAttached());
            return finish();
        }
        pressOriginalKey1();
        advance(Stage.WAIT_SWORD_RETURN);
        return null;
    }

    private static Integer waitForSwordReturn() {
        UnitEntity entity = currentMachine();
        if (entity == null || entity.getWeaponSlot() != 0) return null;
        ArenaEffect effect = sourceGlobalWeaponLightEffect(
                ArenaEffectManager.getInstance());
        if (effect == null || effect.isStopped()
                || !effect.isRenderEnabled()
                || effect.activeParticleCount() <= 0) return null;
        if (stageTicks < 8) return null;
        scopeStopsBeforeAction = dev.capsulearena.client.MechVfx
                .animationScopeStopCount();
        actionObsEffectsBefore = dev.capsulearena.client.MechVfx
                .activeObsEffectCount(entity.getId());
        maximumActionObsEffects = actionObsEffectsBefore;
        actionSequenceBefore = entity.getCombatActionSequence();
        ArenaRuntimeTests.pressPrimaryAttack();
        advance(Stage.WAIT_ACTION);
        return null;
    }

    private static Integer waitForAction() {
        UnitEntity entity = currentMachine();
        if (entity != null) {
            maximumActionObsEffects = Math.max(maximumActionObsEffects,
                    dev.capsulearena.client.MechVfx.activeObsEffectCount(entity.getId()));
            if (entity.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK
                    && dev.capsulearena.vfx.ArenaSwordLightRuntime
                    .hasRenderableTrail(entity.getId())) {
                swordTrailObserved = true;
            }
        }
        if (entity != null && (entity.getSyncedAttackFsmState() != AttackState.IDLE
                || entity.getCombatActionSequence() > actionSequenceBefore)) {
            actionObserved = true;
            advance(Stage.WAIT_RECOVERY);
        } else if (stageTicks > 80) {
            fail("physical attack input did not reach the live mech during VFX lifecycle test");
            return finish();
        }
        return null;
    }

    private static Integer waitForRecovery() {
        UnitEntity entity = currentMachine();
        if (entity == null) {
            fail("RX-78 fixture disappeared before action VFX recovery");
            return finish();
        }
        maximumActionObsEffects = Math.max(maximumActionObsEffects,
                dev.capsulearena.client.MechVfx.activeObsEffectCount(entity.getId()));
        if (dev.capsulearena.vfx.ArenaSwordLightRuntime
                .hasRenderableTrail(entity.getId())) {
            swordTrailObserved = true;
        }
        if (actionObserved && entity.getSyncedAttackFsmState() == AttackState.IDLE) {
            if (!swordTrailObserved) {
                fail("physical melee input never enabled the independent CSwordLight trail");
                return finish();
            }
            if (dev.capsulearena.vfx.ArenaSwordLightRuntime
                    .hasRenderableTrail(entity.getId())) {
                idleTrailFadeTicks++;
                if (idleTrailFadeTicks < 60) return null;
                fail("CSwordLight trail remained renderable after melee recovery");
                return finish();
            }
            ArenaEffect globalWeaponLight = sourceGlobalWeaponLightEffect(
                    ArenaEffectManager.getInstance());
            if (globalWeaponLight == null
                    || globalWeaponLight.isStopped()
                    || !globalWeaponLight.isRenderEnabled()
                    || globalWeaponLight.activeParticleCount() <= 0) {
                fail("independent Global_Script weapon light did not survive melee recovery");
                return finish();
            }
            if (recoveryFramebufferFrames < REQUIRED_PHASE_FRAMES) {
                return null;
            }
            long stops = dev.capsulearena.client.MechVfx.animationScopeStopCount();
            if (maximumActionObsEffects > actionObsEffectsBefore
                    && stops <= scopeStopsBeforeAction) {
                fail("action animation ended without releasing its scoped effects");
                return finish();
            }
            if (dev.capsulearena.client.MechVfx.hasDuplicateObsEffectKeys(entity.getId())) {
                fail("action recovery retained duplicate OBS effect keys");
                return finish();
            }
            persistFramebufferSequence();
            advance(Stage.COMPLETE);
        } else if (stageTicks > 160) {
            fail("melee action did not recover to idle during VFX lifecycle test");
            return finish();
        }
        return null;
    }

    private static ArenaEffect sourceGlobalWeaponLightEffect(
            ArenaEffectManager manager) {
        for (int effectId : stableEffectIds) {
            var effect = manager.getEffect(effectId);
            if (effect != null && effect.def.sourcePath.endsWith("0020.zfx"))
                return effect;
        }
        return null;
    }

    /** Actual-client CModel::AttachSceneObject miss followed by exact reattach. The attach goes
     * through the model's prepared resource (owner form and common index), as an OBS attach event
     * does; the legacy path-keyed attach would not reuse that prepared object. */
    private static void exerciseExactNodeLookupRoundTrip() {
        UnitEntity entity = currentMachine();
        if (entity == null) return;
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        var store = dev.capsulearena.client.model.ArenaModelManager
                .getModel(entity.getUnitDefinition().getModelLocation()).getObsDataStore();
        for (int effectId : manager.getEffectsForEntity(entity.getId())) {
            ArenaEffect effect = manager.getEffect(effectId);
            if (effect == null || !effect.def.sourcePath.endsWith("0020.zfx")) continue;
            var prepared = dev.capsulearena.client.MechVfx.loadedEffectSnapshot(entity.getId()).stream()
                    .filter(row -> row.id() == effectId).findFirst().orElse(null);
            int local = prepared == null ? -1 : globalScriptLocalIndex(store, prepared.commonIndex());
            if (prepared == null || local < 0) {
                fail("0020.zfx is not a prepared Global_Script resource of the model");
                return;
            }
            exactNodeLookupEffectId = effectId;
            exactNodeLookupBaselineActive = dev.capsulearena.client.MechVfx
                    .activeObsEffectCount(entity.getId());
            exactNodeLookupBaselineDetached = dev.capsulearena.client.MechVfx
                    .detachedObsEffectCount(entity.getId());
            exactNodeLookupBaselineSuccess = dev.capsulearena.client.MechVfx
                    .exactNodeAttachSuccessCount();
            exactNodeLookupBaselineFailure = dev.capsulearena.client.MechVfx
                    .exactNodeAttachFailureCount();
            exactNodeLookupRoundTripIssued = true;

            int failedAttach = dev.capsulearena.client.MechVfx.attachPreparedObsEffect(
                    entity, effect.def, "Fxrs\\0020.zfx", "Beam Sword",
                    true, true, local, prepared.owner(), prepared.commonIndex(), store);
            if (failedAttach != effectId || effect.isBoneAttached()
                    || effect.isRenderEnabled()
                    || dev.capsulearena.client.MechVfx.activeObsEffectCount(entity.getId())
                    != exactNodeLookupBaselineActive - 1
                    || dev.capsulearena.client.MechVfx.detachedObsEffectCount(entity.getId())
                    != exactNodeLookupBaselineDetached + 1) {
                fail("case-mismatched OBS node did not retain the source resource detached");
                return;
            }
            int exactAttach = dev.capsulearena.client.MechVfx.attachPreparedObsEffect(
                    entity, effect.def, "Fxrs\\0020.zfx", "beam sword",
                    true, true, local, prepared.owner(), prepared.commonIndex(), store);
            if (exactAttach != effectId || !effect.isBoneAttached()
                    || dev.capsulearena.client.MechVfx.activeObsEffectCount(entity.getId())
                    != exactNodeLookupBaselineActive
                    || dev.capsulearena.client.MechVfx.detachedObsEffectCount(entity.getId())
                    != exactNodeLookupBaselineDetached) {
                fail("exact OBS node did not reattach the same retained source resource");
                return;
            }
            return;
        }
    }

    private static int globalScriptLocalIndex(dev.capsulearena.animation.obs.ObsDataStore store, int commonIndex) {
        var global = store.getGlobalScript();
        if (global == null) return -1;
        for (int local = 0; local < global.getResourceTable().size(); local++) {
            var resource = store.getSourceResource(global, local);
            if (resource != null && resource.index() == commonIndex) return local;
        }
        return -1;
    }

    private static void validateExactNodeLookupRoundTrip() {
        UnitEntity entity = currentMachine();
        ArenaEffect effect = ArenaEffectManager.getInstance().getEffect(
                exactNodeLookupEffectId);
        if (entity == null || effect == null || !effect.isBoneAttached()
                || !effect.isRenderEnabled()) return;
        long successDelta = dev.capsulearena.client.MechVfx
                .exactNodeAttachSuccessCount() - exactNodeLookupBaselineSuccess;
        long failureDelta = dev.capsulearena.client.MechVfx
                .exactNodeAttachFailureCount() - exactNodeLookupBaselineFailure;
        if (successDelta != 1 || failureDelta != 1) {
            fail("exact node lookup telemetry did not record one success and one failure");
            return;
        }
        exactNodeLookupRoundTripPassed = true;
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalVfxLifecycleTest] exactNodeLookup PASS effectId={} failedDelta={} successDelta={} sameResource=true detachedOnMiss=true exactReattach=true",
                exactNodeLookupEffectId, failureDelta, successDelta);
    }

    /** Capture the actual render target immediately before the isolated 0020.zfx draw. */
    public static void beforeSwordLightRender() {
        if (!isActive() || framebufferCaptureInProgress || beforeSwordLightImage != null
                || framebufferOutputDirectory == null
                || !framebufferEvidencePath.isBlank()) return;
        CapturePhase phase = capturePhase();
        if (phase == CapturePhase.NONE || phaseFrameCount(phase) >= MAXIMUM_PHASE_FRAMES) {
            return;
        }
        pendingCapturePhase = phase;
        framebufferCaptureInProgress = true;
        beforeSwordLightImage = Screenshot.takeScreenshot(
                Minecraft.getInstance().getMainRenderTarget());
    }

    /** Invoke the production original renderer with only RX-78's source sword light. */
    public static void renderIsolatedSwordLight(Camera camera, float partialTick) {
        if (!isActive()) return;
        UnitEntity entity = currentMachine();
        if (entity != null) {
            dev.capsulearena.vfx.ArenaSwordLightRuntime.render(camera, entity.getId());
        }
    }

    /** Capture the same render target immediately after the isolated 0020.zfx draw. */
    public static void afterSwordLightRender() {
        NativeImage before = beforeSwordLightImage;
        CapturePhase phase = pendingCapturePhase;
        if (!isActive() || !framebufferCaptureInProgress || before == null
                || phase == CapturePhase.NONE) return;
        beforeSwordLightImage = null;
        pendingCapturePhase = CapturePhase.NONE;
        try (before; NativeImage after = Screenshot.takeScreenshot(
                Minecraft.getInstance().getMainRenderTarget())) {
            if (before.getWidth() != after.getWidth()
                    || before.getHeight() != after.getHeight()) {
                framebufferFailure = "sword-light framebuffer dimensions changed inside one frame";
                return;
            }
            int width = after.getWidth();
            int height = after.getHeight();
            int changed = 0;
            int minX = width;
            int minY = height;
            int maxX = -1;
            int maxY = -1;
            int index = framebufferFrames.size();
            String stem = String.format("frame-%03d-%s", index,
                    phase.name().toLowerCase(java.util.Locale.ROOT));
            Path beforePath = framebufferOutputDirectory.resolve(stem + "-before.png");
            Path afterPath = framebufferOutputDirectory.resolve(stem + "-after.png");
            Path diffPath = framebufferOutputDirectory.resolve(stem + "-diff.png");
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
            framebufferFrames.add(new FramebufferFrame(
                    index, phase, worldFrame, width, height, changed,
                    changed == 0 ? 0 : minX, changed == 0 ? 0 : minY,
                    changed == 0 ? 0 : maxX - minX + 1,
                    changed == 0 ? 0 : maxY - minY + 1,
                    relative(projectRoot(), beforePath), sha256(beforePath),
                    relative(projectRoot(), afterPath), sha256(afterPath),
                    relative(projectRoot(), diffPath), sha256(diffPath)));
            switch (phase) {
                case IDLE -> idleFramebufferFrames++;
                case VISIBLE -> {
                    visibleFramebufferFrames++;
                }
                case RECOVERY -> recoveryFramebufferFrames++;
                case NONE -> { }
            }
        } catch (Throwable throwable) {
            framebufferFailure = "sword-light framebuffer capture failed: "
                    + throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
        } finally {
            framebufferCaptureInProgress = false;
        }
    }

    private static CapturePhase capturePhase() {
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        UnitEntity entity = currentMachine();
        if (entity == null) return CapturePhase.NONE;
        boolean hasSwordTrail = dev.capsulearena.vfx.ArenaSwordLightRuntime
                .hasRenderableTrail(entity.getId());
        maximumRenderableSwordLightPairs = Math.max(
                maximumRenderableSwordLightPairs,
                dev.capsulearena.vfx.ArenaSwordLightRuntime
                        .renderablePairCount(entity.getId()));
        if (hasSwordTrail) {
            if (recoveryFramebufferFrames > 0 && framebufferFailure.isBlank()) {
                framebufferFailure = "source sword light reappeared after recovery";
            }
            visibleFramebufferPhaseStarted = true;
            return CapturePhase.VISIBLE;
        }
        if (stage == Stage.SAMPLE) {
            return idleFramebufferFrames < REQUIRED_PHASE_FRAMES
                    ? CapturePhase.IDLE : CapturePhase.NONE;
        }
        if (visibleFramebufferPhaseStarted) {
            if (entity.getSyncedAttackFsmState() == AttackState.IDLE) {
                return CapturePhase.RECOVERY;
            }
            // Once the blade has appeared, every remaining rendered action
            // frame is a visible-phase obligation. A transient zero is flicker.
            return CapturePhase.VISIBLE;
        }
        return CapturePhase.NONE;
    }

    private static int phaseFrameCount(CapturePhase phase) {
        return switch (phase) {
            case IDLE -> idleFramebufferFrames;
            case VISIBLE -> visibleFramebufferFrames;
            case RECOVERY -> recoveryFramebufferFrames;
            case NONE -> 0;
        };
    }

    private static void persistFramebufferSequence() {
        if (!framebufferEvidencePath.isBlank()) return;
        if (beforeSwordLightImage != null) {
            beforeSwordLightImage.close();
            beforeSwordLightImage = null;
        }
        long previousWorldFrame = -1;
        int previousPhase = -1;
        boolean terminalFadeStarted = false;
        int previousTerminalFadePixels = Integer.MAX_VALUE;
        for (FramebufferFrame frame : framebufferFrames) {
            if (frame.worldFrame() <= previousWorldFrame && framebufferFailure.isBlank()) {
                framebufferFailure = "sword-light world framebuffer frames are not increasing";
            }
            previousWorldFrame = frame.worldFrame();
            int phase = frame.phase().ordinal();
            if (phase < previousPhase && framebufferFailure.isBlank()) {
                framebufferFailure = "sword-light framebuffer phase order regressed";
            }
            previousPhase = phase;
            if (frame.phase() == CapturePhase.VISIBLE) {
                if (frame.changedPixels() >= MINIMUM_VISIBLE_CHANGED_PIXELS) {
                    if (terminalFadeStarted && framebufferFailure.isBlank()) {
                        framebufferFailure = "source sword light brightened again after"
                                + " entering its terminal alpha fade at world frame "
                                + frame.worldFrame();
                    }
                    strongVisibleFramebufferFrames++;
                    minimumVisibleChangedPixels = minimumVisibleChangedPixels == 0
                            ? frame.changedPixels()
                            : Math.min(minimumVisibleChangedPixels,
                                    frame.changedPixels());
                } else {
                    terminalFadeStarted = true;
                    terminalFadeFramebufferFrames++;
                    if (frame.changedPixels() > previousTerminalFadePixels
                            && framebufferFailure.isBlank()) {
                        framebufferFailure = "source sword-light terminal alpha fade"
                                + " increased from " + previousTerminalFadePixels
                                + " to " + frame.changedPixels() + " pixels";
                    }
                    previousTerminalFadePixels = frame.changedPixels();
                }
            }
            if (frame.phase() != CapturePhase.VISIBLE && frame.changedPixels() != 0
                    && framebufferFailure.isBlank()) {
                framebufferFailure = "source sword light changed "
                        + frame.changedPixels() + " pixels during "
                        + frame.phase().name().toLowerCase(java.util.Locale.ROOT);
            }
        }
        if (idleFramebufferFrames < REQUIRED_PHASE_FRAMES && framebufferFailure.isBlank()) {
            framebufferFailure = "captured fewer than three idle sword-light framebuffer frames";
        }
        if (strongVisibleFramebufferFrames < REQUIRED_PHASE_FRAMES
                && framebufferFailure.isBlank()) {
            framebufferFailure = "captured fewer than three strong-visible sword-light framebuffer frames";
        }
        if (recoveryFramebufferFrames < REQUIRED_PHASE_FRAMES && framebufferFailure.isBlank()) {
            framebufferFailure = "captured fewer than three recovery sword-light framebuffer frames";
        }
        List<Integer> visiblePixels = framebufferFrames.stream()
                .filter(frame -> frame.phase() == CapturePhase.VISIBLE)
                .map(FramebufferFrame::changedPixels)
                .toList();
        if (!visiblePixels.isEmpty()) {
            monotoneFadeSuffixFramebufferFrames = 1;
            for (int index = visiblePixels.size() - 1; index > 0; index--) {
                if (visiblePixels.get(index - 1) < visiblePixels.get(index)) break;
                monotoneFadeSuffixFramebufferFrames++;
            }
        }
        if (monotoneFadeSuffixFramebufferFrames < REQUIRED_PHASE_FRAMES
                && framebufferFailure.isBlank()) {
            framebufferFailure = "captured fewer than three frames in the monotone"
                    + " source-alpha fade suffix";
        }
        try {
            Path root = projectRoot();
            Path resultPath = framebufferOutputDirectory.resolve("sequence.json");
            JsonObject json = new JsonObject();
            json.addProperty("schemaVersion", 1);
            json.addProperty("scenario", SCENARIO);
            json.addProperty("capturedAtUtc", Instant.now().toString());
            json.addProperty("unitId", "10001");
            json.addProperty("excludedIndependentGlobalEffectPath", "Fxrs\\0020.zfx");
            UnitEntity entity = currentMachine();
            dev.capsulearena.data.SourceSwordLightProfile profile = entity != null
                    && entity.getUnitDefinition() != null
                    ? entity.getUnitDefinition().getSourceSwordLightProfile()
                    : dev.capsulearena.data.SourceSwordLightProfile.NONE;
            JsonObject source = new JsonObject();
            source.addProperty("setupFunction", "original client:0x00666200");
            source.addProperty("playFunction", "original client:0x0068EB80");
            source.addProperty("stopFunction", "original client:0x0068D260");
            source.addProperty("graphicsClass", "CSwordLight");
            source.addProperty("geometryFunction", "zoa_graphics.dll:0x10043590");
            source.addProperty("renderFunction", "zoa_graphics.dll:0x100432F0");
            source.addProperty("widthRaw", profile.widthRaw());
            source.addProperty("widthBlocks", profile.widthBlocks());
            source.addProperty("interpolationDistanceRaw",
                    profile.interpolationDistanceRaw());
            source.addProperty("interpolationDistanceBlocks",
                    profile.interpolationDistanceBlocks());
            source.addProperty("centerColorArgb", String.format("0x%08X",
                    profile.centerColorArgb()));
            source.addProperty("edgeColorArgb", String.format("0x%08X",
                    profile.edgeColorArgb()));
            source.addProperty("texturePath", profile.texturePath());
            source.addProperty("alphaDecayPerRender", profile.alphaDecayPerRender());
            source.addProperty("blendModeRaw", profile.blendModeRaw());
            json.add("sourceSwordLight", source);
            json.addProperty("maximumRenderablePairCount",
                    maximumRenderableSwordLightPairs);
            json.addProperty("minimumVisibleChangedPixelsRequired",
                    MINIMUM_VISIBLE_CHANGED_PIXELS);
            json.addProperty("idleFrameCount", idleFramebufferFrames);
            json.addProperty("visibleFrameCount", visibleFramebufferFrames);
            json.addProperty("strongVisibleFrameCount", strongVisibleFramebufferFrames);
            json.addProperty("terminalFadeFrameCount", terminalFadeFramebufferFrames);
            json.addProperty("monotoneFadeSuffixFrameCount",
                    monotoneFadeSuffixFramebufferFrames);
            json.addProperty("recoveryFrameCount", recoveryFramebufferFrames);
            json.addProperty("minimumVisibleChangedPixels", minimumVisibleChangedPixels);
            JsonArray frames = new JsonArray();
            for (FramebufferFrame frame : framebufferFrames) {
                JsonObject item = new JsonObject();
                item.addProperty("captureIndex", frame.captureIndex());
                item.addProperty("phase", frame.phase().name().toLowerCase(
                        java.util.Locale.ROOT));
                item.addProperty("worldRenderFrame", frame.worldFrame());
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
                frames.add(item);
            }
            json.add("frames", frames);
            json.addProperty("claimStatus",
                    "actual-client-framebuffer-isolated-source-cswordlight-trail-idle-zero-strong-visible-monotone-alpha-fade-recovery-zero-global-weapon-zfx-excluded-original-client-pixel-differential-open");
            json.addProperty("passed", framebufferFailure.isBlank());
            json.addProperty("failure", framebufferFailure);
            Files.writeString(resultPath, GSON.toJson(json) + System.lineSeparator(),
                    StandardCharsets.UTF_8);
            Path currentPath = root.resolve(
                    (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"sword-light-framebuffer-lifecycle.json"));
            Files.writeString(currentPath, GSON.toJson(json) + System.lineSeparator(),
                    StandardCharsets.UTF_8);
            framebufferEvidencePath = relative(root, resultPath);
            if (!framebufferFailure.isBlank()) fail(framebufferFailure);
        } catch (IOException exception) {
            fail("could not persist sword-light framebuffer sequence: " + exception);
        }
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

    private static void pressOriginalKey1() {
        Minecraft minecraft = Minecraft.getInstance();
        KeyMapping key1 = minecraft.options.keyHotbarSlots[0];
        if (key1.getKey().getValue() != GLFW.GLFW_KEY_1) {
            fail("registered hotbar slot 1 is not physical key 1");
            return;
        }
        KeyMapping.click(key1.getKey());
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

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalVfxLifecycleTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalVfxLifecycleTest] {}", message);
    }

    private static Integer finish() {
        if (stage == Stage.COMPLETE && framebufferEvidencePath.isBlank()) {
            persistFramebufferSequence();
        }
        if (failures == 0 && framebufferFailure.isBlank()) {
            if (!exactNodeLookupRoundTripPassed) {
                fail("actual-client exact node lookup round trip did not complete");
                return failures;
            }
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalVfxLifecycleTest] PASS Global_Script 0020 stays simulated across physical key1-key2-key1 and follows sword-node visibility with stable identity; physical melee independently enables/fades CSwordLight trail; actual isolated-trail framebuffer idleFrames={} strongVisibleFrames={} terminalFadeFrames={} monotoneFadeSuffixFrames={} recoveryFrames={} minStrongVisibleChangedPixels={} evidence={} scope=global-zfx-vs-cswordlight-separated-not-original-client-pixel-parity",
                    idleFramebufferFrames, strongVisibleFramebufferFrames,
                    terminalFadeFramebufferFrames,
                    monotoneFadeSuffixFramebufferFrames, recoveryFramebufferFrames,
                    minimumVisibleChangedPixels, framebufferEvidencePath);
        }
        return failures;
    }

    private enum Stage { PREPARE, WAIT_SOURCE, WAIT_SLOT, WARMUP, SAMPLE,
        WAIT_RIFLE_SLOT, WAIT_RIFLE_HIDDEN, WAIT_SWORD_RETURN,
        WAIT_ACTION, WAIT_RECOVERY, COMPLETE }
    private enum CapturePhase { NONE, IDLE, VISIBLE, RECOVERY }

    private record FramebufferFrame(
            int captureIndex, CapturePhase phase, long worldFrame,
            int width, int height, int changedPixels,
            int boundsX, int boundsY, int boundsWidth, int boundsHeight,
            String beforePath, String beforeSha256,
            String afterPath, String afterSha256,
            String diffPath, String diffSha256) {}
}
