package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.ModEntities;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.SourceReactionTimeline;
import dev.capsulearena.combat.SourceStealthVisualRuntime;
import dev.capsulearena.combat.SourceUnitHurtState;
import dev.capsulearena.combat.WeaponHitType;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectManager;
import dev.capsulearena.vfx.ArenaEffectRenderer;

/**
 * Controlled item/hit arrangement through the actual integrated-server S2C,
 * reaction FSM, model-opacity root, attached effect queue and framebuffer.
 *
 * <p>This is not a natural battle-input case and is not an original-client
 * pixel oracle. The ordinary Minecraft world is the explicitly named scene
 * adapter for the recovered item-reaction opacity writer.</p>
 */
public final class ArenaItemReactionOpacityClientTest {
    public static final String HURT = "runtime_render_item_reaction_hurt";
    public static final String KNOCKDOWN =
            "runtime_render_item_reaction_knockdown";

    private static final int MAX_FRAMES = 240;
    private static final long MAX_CAPTURE_BYTES = 640L * 1024L * 1024L;
    private static final float EPSILON = 1.0e-5f;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<Frame> FRAMES = new ArrayList<>();
    private static final List<PendingFrame> IMAGES = new ArrayList<>();
    private static final List<ServerEvent> SERVER_EVENTS =
            new CopyOnWriteArrayList<>();
    private static final List<JsonObject> ARTIFACTS =
            new CopyOnWriteArrayList<>();

    private static String scenario = "";
    private static String failure = "";
    private static String attachmentBone = "";
    private static Path output;
    private static int stage;
    private static int ticks;
    private static int totalTicks;
    private static int ownerId = -1;
    private static int effectId = -1;
    private static int initialHiddenFrames;
    private static int positiveFrames;
    private static int positiveFramebufferFrames;
    private static int reactionExitFrames;
    private static int rehiddenFrames;
    private static int independentKnockdownFrames;
    private static int cleanupStartedTick;
    private static long renderFrame;
    private static long retainedRawBytes;
    private static float beforeElapsed;
    private static boolean setupRequested;
    private static boolean observing;
    private static boolean hitRequested;
    private static boolean hitComplete;
    private static boolean reactionOwnerSeen;
    private static boolean reactionOwnerExited;
    private static boolean heldSeen;
    private static boolean getupSeen;
    private static boolean cleanupRequested;
    private static volatile boolean cleanupComplete;
    private static volatile String serverFailure = "";
    private static UUID ownerUuid;
    private static CameraType oldCamera;
    private static float oldYaw;
    private static float oldPitch;
    private static NativeImage beforeImage;
    private static CompletableFuture<Void> setupFuture;
    private static CompletableFuture<Void> hitFuture;
    private static CompletableFuture<Integer> sealFuture;
    private static ExecutorService encoder;

    private record PendingFrame(Frame frame, NativeImage before, NativeImage after) {}

    private record EffectQueueRow(
            int id,
            String source,
            String node,
            boolean parked,
            boolean renderEnabled,
            boolean queueEntered,
            float sourceOpacity,
            float elapsedSeconds,
            int particles) {}

    private record Frame(
            int index,
            long renderFrame,
            long worldTick,
            float partialTick,
            int entityTick,
            int itemStatusTicks,
            List<Integer> itemStatuses,
            int reactionSequence,
            String reactionStage,
            String reactionAction,
            String reactionBody,
            String resolvedBody,
            String unitStatus,
            int reactionOpacityCounter,
            float rawOpacity388,
            dev.capsulearena.client.render.SourceModelFadeState.Snapshot fade,
            float factor368,
            float factorEc,
            float actualRootOpacity,
            float sourceEffectOpacity,
            boolean sourceEffectQueueEntered,
            float effectElapsedBefore,
            float effectElapsedAfter,
            int effectParticles,
            List<EffectQueueRow> effectQueue,
            int framebufferWidth,
            int framebufferHeight,
            int changedPixels,
            int changedBoundsX,
            int changedBoundsY,
            int changedBoundsWidth,
            int changedBoundsHeight,
            String beforePath,
            String afterPath,
            String differencePath,
            String beforeRawSha256,
            String afterRawSha256,
            String differenceRawSha256,
            boolean itemActive,
            boolean reactionRevealing,
            boolean reactionOwnerExited,
            boolean independentKnockdownBlink) {}

    private record ServerEvent(
            String kind,
            long worldTick,
            String unit,
            int itemStatusTicks,
            int reactionSequence,
            String reactionStage,
            String unitStatus,
            float health,
            boolean invulnerable) {}

    private ArenaItemReactionOpacityClientTest() {}

    public static boolean handles(String value) {
        return HURT.equals(value) || KNOCKDOWN.equals(value);
    }

    public static List<JsonObject> artifacts() {
        return List.copyOf(ARTIFACTS);
    }
    public static boolean cleanupIncomplete() {
        return stage>=4&&(!cleanupComplete||Minecraft.getInstance().level!=null
                &&ownerId>=0&&Minecraft.getInstance().level.getEntity(ownerId)!=null);
    }

    public static void resetForBatch() {
        cleanup();
        scenario = System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "");
        failure = serverFailure = attachmentBone = "";
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/item-reaction-opacity-")
                + (KNOCKDOWN.equals(scenario) ? "knockdown-" : "hurt-")
                + UUID.randomUUID());
        stage = ticks = totalTicks = initialHiddenFrames = positiveFrames = 0;
        positiveFramebufferFrames = reactionExitFrames = rehiddenFrames = 0;
        independentKnockdownFrames = cleanupStartedTick = 0;
        ownerId = effectId = -1;
        renderFrame = retainedRawBytes = 0;
        beforeElapsed = 0;
        setupRequested = observing = hitRequested = hitComplete = false;
        reactionOwnerSeen = reactionOwnerExited = heldSeen = getupSeen = false;
        cleanupRequested = cleanupComplete = false;
        ownerUuid = null;
        oldCamera = null;
        setupFuture = hitFuture = null;
        sealFuture = null;
        encoder = null;
        FRAMES.clear();
        IMAGES.clear();
        SERVER_EVENTS.clear();
        ARTIFACTS.clear();
    }

    public static Integer tick() {
        if (!handles(scenario)) return 1;
        if (stage == 6) return failure.isBlank() ? 0 : 1;
        try {
            ticks++;
            totalTicks++;
            if (!serverFailure.isBlank()) fail(serverFailure);
            if (stage < 4 && totalTicks > 260) {
                fail("item-reaction client timeout stage=" + stage);
            }
            if (!failure.isBlank() && stage < 4) beginFinish();

            var mc = Minecraft.getInstance();
            if (stage == 4) {
                boolean clientGone = ownerId < 0 || mc.level == null
                        || mc.level.getEntity(ownerId) == null;
                if ((!cleanupComplete || !clientGone)
                        && ticks - cleanupStartedTick <= 80) return null;
                if (!cleanupComplete || !clientGone) {
                    fail("owned item-reaction entity cleanup did not complete");
                }
                startSeal();
                stage = 5;
                return null;
            }

            if (stage == 5) {
                if (sealFuture == null || !sealFuture.isDone()) return null;
                int result = sealFuture.join();
                stage = 6;
                return result;
            }

            if (mc.player == null || mc.level == null
                    || mc.getSingleplayerServer() == null) return null;

            if (stage == 0 && !setupRequested && ticks >= 10) {
                requestSetup(mc);
                return null;
            }
            if (stage == 0) {
                if (setupFuture == null || !setupFuture.isDone()) return null;
                setupFuture.join();
                stage = 1;
                ticks = 0;
            }

            if (stage == 1) {
                UnitEntity owner = owner();
                if (owner == null || !owner.hasAppliedUnitDefinition()
                        || owner.getSourceCombatItemStatusId() != 51005) {
                    if (ticks > 100) {
                        fail("Feature-21 item never reached the client before "
                                + "its exact 100-tick lifetime elapsed");
                        beginFinish();
                    }
                    return null;
                }
                if (owner.getSourceCombatItemStatusTicks() <= 0) {
                    fail("Feature-21 item expired before the initial hidden "
                            + "frame could be observed");
                    beginFinish();
                    return null;
                }
                if (owner.isSourceCombatItemActionActive()) return null;
                aimAtOwner(owner);
                if (!"10001".equals(
                        UnitMeshRenderer.lastResolvedBodyUnit(ownerId))) return null;
                if (effectId < 0) installNamedRootEffect(owner);
                ArenaEffect effect = effect();
                float raw388 = UnitMeshRenderer.lastRenderedStealthAlpha(ownerId);
                float rootOpacity =
                        UnitMeshRenderer.lastRenderedModelOpacity(ownerId);
                if (effect == null || !effect.isBoneAttached()
                        || !Float.isFinite(raw388)
                        || !Float.isFinite(rootOpacity)) return null;
                if (raw388 != 0.0f || rootOpacity != 0.0f
                        || effect.getSourceOpacity() != 0.0f
                        || effect.wasSourceRenderQueueEntered()) return null;
                observing = true;
                stage = 2;
                ticks = 0;
                return null;
            }

            if (stage == 2) {
                UnitEntity owner = owner();
                if (owner == null) {
                    fail("owned item-reaction actor disappeared");
                    beginFinish();
                    return null;
                }
                aimAtOwner(owner);
                if (owner.getSourceCombatItemStatusId() != 51005
                        || owner.getSourceCombatItemStatusTicks() <= 0) {
                    fail("Feature-21 100-tick lifetime expired before "
                            + "reaction reveal/rehide completed");
                    beginFinish();
                    return null;
                }
                if (initialHiddenFrames >= 3 && !hitRequested) requestHit(mc);
                if (hitFuture != null && hitFuture.isDone()) {
                    hitFuture.join();
                    hitComplete = true;
                }
                if (rehiddenFrames >= 3
                        && positiveFrames >= 3
                        && reactionOwnerSeen
                        && reactionOwnerExited
                        && (!KNOCKDOWN.equals(scenario)
                        || independentKnockdownFrames >= 3
                        && heldSeen && getupSeen)) {
                    beginFinish();
                }
                return null;
            }
        } catch (Throwable error) {
            fail(error);
            if (stage < 4) beginFinish();
        }
        return null;
    }

    /**
     * Called after the actual entity pass and before the production effect
     * queue advances for this world frame.
     */
    public static void beforeFrame() {
        if (!activeCapture()) return;
        renderFrame++;
        ArenaEffect effect = effect();
        if (owner() == null || effect == null) {
            fail("owned model/effect identity disappeared before effect frame");
            return;
        }
        beforeElapsed = effect.getElapsedTime();
    }

    public static void beforeRender() {
        if (!activeCapture() || beforeImage != null) return;
        beforeImage = Screenshot.takeScreenshot(
                Minecraft.getInstance().getMainRenderTarget());
    }

    public static void render(Camera camera, float partialTick) {
        if (!activeCapture()) return;
        ArenaEffect effect = effect();
        if (effect != null) ArenaEffectRenderer.render(
                List.of(effect), camera, partialTick);
    }

    public static void afterRender() {
        NativeImage before = beforeImage;
        beforeImage = null;
        if (!activeCapture() || before == null) {
            if (before != null) before.close();
            return;
        }
        NativeImage after = null;
        try {
            after = Screenshot.takeScreenshot(
                    Minecraft.getInstance().getMainRenderTarget());
            capture(before, after);
            before = null;
            after = null;
        } catch (Throwable error) {
            fail(error);
        } finally {
            if (before != null) before.close();
            if (after != null) after.close();
        }
    }

    public static void cleanup() {
        observing = false;
        if (beforeImage != null) {
            beforeImage.close();
            beforeImage = null;
        }
        if (oldCamera != null) {
            var mc = Minecraft.getInstance();
            mc.options.setCameraType(oldCamera);
            if (mc.player != null) {
                mc.player.setYRot(oldYaw);
                mc.player.setXRot(oldPitch);
            }
            oldCamera = null;
        }
        if (effectId >= 0) {
            ArenaEffectManager.getInstance().destroyEffect(effectId);
            effectId = -1;
        }
        if (!cleanupRequested && ownerUuid != null) {
            cleanupRequested = true;
            var server = Minecraft.getInstance().getSingleplayerServer();
            if (server != null) {
                UUID id = ownerUuid;
                server.execute(() -> {
                    try {
                        var entity = server.overworld().getEntity(id);
                        if (entity != null) entity.discard();
                        cleanupComplete = true;
                    } catch (Throwable error) {
                        serverFailure = "item-reaction cleanup: " + error;
                    }
                });
            }
        }
        if (sealFuture == null) {
            for (PendingFrame pending : IMAGES) {
                pending.before().close();
                pending.after().close();
            }
            IMAGES.clear();
            retainedRawBytes = 0;
        }
    }

    private static void requestSetup(Minecraft mc) {
        setupRequested = true;
        setupFuture = new CompletableFuture<>();
        UUID playerId = mc.player.getUUID();
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            UnitEntity actor = null;
            try {
                var player = server.getPlayerList().getPlayer(playerId);
                require(player != null, "test player unavailable");
                player.stopRiding();
                var level = player.serverLevel();
                double x = player.getX();
                double z = player.getZ() + 8.0;
                int y = level.getHeight(
                        Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        (int) Math.floor(x), (int) Math.floor(z));
                actor = ModEntities.UNIT_ENTITY.get().create(level);
                require(actor != null, "registered unit factory failed");
                require(actor.initializeDeployedForm("10001"),
                        "10001 deployment initialization failed");
                actor.setNoAi(true);
                actor.setNoGravity(true);
                // This controlled incoming hit must pass the real health/
                // reaction admission. An invulnerable visual prop is not a
                // valid target for AttackFSM.handleHit.
                actor.setInvulnerable(false);
                actor.addTag("arena_item_reaction_opacity_fixture");
                actor.moveTo(x, y, z, 0.0f, 0.0f);
                actor.setOnGround(true);
                require(level.addFreshEntity(actor),
                        "item-reaction actor world admission failed");
                ownerUuid = actor.getUUID();
                ownerId = actor.getId();

                // The self-target is resolved only after the actor has entered
                // the actual world. Complete the authentic item action cursor
                // before any client world-frame observation begins.
                require(actor.setSourceCombatItem(51005, 1)
                                && actor.tryUseSourceCombatItem(),
                        "Feature-21 item admission failed");
                int actionUpdates = 0;
                while (actor.isSourceCombatItemActionActive()
                        && actionUpdates++ < 100) {
                    actor.tickSourceCombatItemActionForGameTest();
                }
                require(!actor.isSourceCombatItemActionActive(),
                        "Feature-21 item action cursor did not complete");
                require(actor.getSourceCombatItemStatusId() == 51005
                                && actor.getSourceCombatItemStatusTicks() == 100
                                && actor.isSourceStealthActive(),
                        "Feature-21 exact 100-tick active status missing");
                SERVER_EVENTS.add(serverEvent("item-active", actor));
                setupFuture.complete(null);
            } catch (Throwable error) {
                if (actor != null && ownerUuid == null) {
                    ownerUuid = actor.getUUID();
                    ownerId = actor.getId();
                }
                setupFuture.completeExceptionally(error);
            }
        });
    }

    private static void requestHit(Minecraft mc) {
        hitRequested = true;
        hitFuture = new CompletableFuture<>();
        UUID id = ownerUuid;
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                var entity = server.overworld().getEntity(id);
                require(entity instanceof UnitEntity,
                        "server item-reaction actor missing");
                var actor = (UnitEntity) entity;
                require(actor.isAlive()&&!actor.isInvulnerable(),
                        "ordinary hit fixture must be damage-admissible");
                require(actor.getSourceCombatItemStatusId() == 51005
                                && actor.getSourceCombatItemStatusTicks() > 0,
                        "Feature-21 inactive before synthetic hit");
                int sequence = actor.getSourceReactionSequence();
                actor.getAttackFSM().handleHit(
                        1.0f, new Vec3(0.0, 0.0, 1.0), 0.0f,
                        WeaponHitType.UNKNOWN, 99,
                        KNOCKDOWN.equals(scenario)
                                ? SourceUnitHurtState.KNOCKDOWN
                                : SourceUnitHurtState.NORMAL);
                require(actor.getSourceReactionSequence() == sequence,
                        "synthetic damage command must remain pending until MOVE consumes it");
                // Explicit source-step fixture, not a natural input/packet or
                // whole-world timing claim. Presentation still uses the real
                // renderer, attachment binding, root opacity and framebuffer.
                actor.getMovementFSM().tick(dev.capsulearena.movement.InputState.NEUTRAL,actor.getBoostGauge());
                require(actor.getSourceReactionSequence() == sequence + 1,
                        "authoritative synthetic hit did not create one "
                                + "reaction owner");
                SERVER_EVENTS.add(serverEvent("hit", actor));
                hitFuture.complete(null);
            } catch (Throwable error) {
                hitFuture.completeExceptionally(error);
            }
        });
    }

    private static void installNamedRootEffect(UnitEntity owner) {
        var definition = owner.getUnitDefinition();
        require(definition != null, "10001 definition unavailable");
        var model = dev.capsulearena.client.model.ArenaModelManager.getModel(
                definition.getModelLocation());
        if (model == null || model.getAllBones().isEmpty()) return;
        attachmentBone = model.getAllBones().getFirst().name;
        require(!attachmentBone.isBlank()
                        && !definition.isSourceGlobalWeaponLightNode(attachmentBone),
                "0020 fixture needs the real non-weapon-light named root");
        // resolveUnitDefinition/shouldRender may publish the body ID before
        // renderInternal has produced a real posed attachment binding. Do not
        // fabricate a loaded-pose/root fallback or attach on that early hint.
        if (!Float.isFinite(UnitMeshRenderer.lastRenderedStealthAlpha(ownerId))
                || !Float.isFinite(UnitMeshRenderer.lastRenderedDistanceOpacityEc(ownerId))
                || MechVfx.exactSourceNodeWorldPosition(owner, attachmentBone) == null) return;
        var manager = ArenaEffectManager.getInstance();
        var effectDefinition = manager.getOrLoadEffectDef("Fxrs\\0020.zfx");
        require(effectDefinition != null, "source 0020 unavailable");
        effectId = MechVfx.attachObsEffect(
                owner, effectDefinition, "Fxrs\\0020.zfx",
                attachmentBone, false, true);
        require(effectId >= 0 && effect() != null
                        && effect().isBoneAttached(),
                "named-root 0020 attachment failed");
    }

    private static void capture(NativeImage before, NativeImage after)
            throws Exception {
        UnitEntity owner = owner();
        ArenaEffect effect = effect();
        require(owner != null && effect != null,
                "capture lost owned actor/effect");
        require(before.getWidth() == after.getWidth()
                        && before.getHeight() == after.getHeight(),
                "framebuffer resized inside item-reaction pair");
        require(FRAMES.size() < MAX_FRAMES,
                "item-reaction frame cap exhausted without dropping frames");
        int width = after.getWidth();
        int height = after.getHeight();
        long oneImageBytes = Math.multiplyExact(
                Math.multiplyExact((long) width, (long) height), 4L);
        long retainedAfterPair = Math.addExact(
                retainedRawBytes, Math.multiplyExact(oneImageBytes, 2L));
        // Reserve three same-sized arrays for before/after/difference encoding.
        require(retainedAfterPair + Math.multiplyExact(oneImageBytes, 3L)
                        < MAX_CAPTURE_BYTES,
                "item-reaction in-memory framebuffer budget exhausted "
                        + "without dropping frames");

        float raw388 = UnitMeshRenderer.lastRenderedStealthAlpha(ownerId);
        float factor368 =
                UnitMeshRenderer.lastRenderedHurtOpacity368(ownerId);
        float factorEc =
                UnitMeshRenderer.lastRenderedDistanceOpacityEc(ownerId);
        float rootOpacity =
                UnitMeshRenderer.lastRenderedModelOpacity(ownerId);
        float effectOpacity = effect.getSourceOpacity();
        var fade = UnitMeshRenderer.modelFadeSnapshot(
                owner, owner.getUnitId());

        SourceReactionTimeline.Stage reactionStage =
                owner.getSourceReactionStage();
        boolean revealing =
                SourceStealthVisualRuntime.itemReactionRevealing(reactionStage);
        boolean activeItem = owner.getSourceCombatItemStatusId() == 51005
                && owner.getSourceCombatItemStatusTicks() > 0;
        boolean ownerExit = hitComplete && owner.getSourceReactionSequence() > 0
                && !revealing;
        boolean independentBlink = KNOCKDOWN.equals(scenario)
                && raw388 > 0.0f && factor368 != 1.0f
                && close(rootOpacity, factor368 * factorEc * raw388)
                && !close(rootOpacity, raw388 * factorEc);

        int index = FRAMES.size();
        String stem = String.format(Locale.ROOT, "frame-%03d", index);
        String beforePath = stem + "-before.png";
        String afterPath = stem + "-after.png";
        String differencePath = stem + "-difference.png";
        var mc = Minecraft.getInstance();
        Frame frame = new Frame(
                index, renderFrame, owner.level().getGameTime(),
                mc.getTimer().getGameTimeDeltaPartialTick(false),
                owner.tickCount, owner.getSourceCombatItemStatusTicks(),
                owner.getSourceCombatItemStatusIds(),
                owner.getSourceReactionSequence(), reactionStage.name(),
                owner.getSourceReactionAction(),
                owner.getSourceReactionUnit(),
                UnitMeshRenderer.lastResolvedBodyUnit(ownerId),
                owner.getCurrentSourceUnitStatus().name(),
                owner.getSourceReactionOpacityCounter(),
                raw388, fade, factor368, factorEc, rootOpacity,
                effectOpacity, effect.wasSourceRenderQueueEntered(),
                beforeElapsed, effect.getElapsedTime(),
                effect.activeParticleCount(), effectQueue(),
                width, height, -1, 0, 0, 0, 0,
                beforePath, afterPath, differencePath,
                "", "", "",
                activeItem, revealing, ownerExit, independentBlink);
        FRAMES.add(frame);
        IMAGES.add(new PendingFrame(frame, before, after));
        retainedRawBytes = retainedAfterPair;

        // Transfer the image pair to the evidence archive before validating
        // the telemetry, so the first causal mismatch retains its framebuffer.
        if (!Float.isFinite(raw388) || !Float.isFinite(factor368)
                || !Float.isFinite(factorEc)
                || !Float.isFinite(rootOpacity)
                || !Float.isFinite(effectOpacity) || fade == null) {
            fail("non-finite item-reaction opacity telemetry");
            return;
        }
        if (!close(rootOpacity, factor368 * factorEc * raw388)) {
            fail("actual root opacity does not equal independent "
                    + "+368*+EC*+388 channels");
            return;
        }
        if (!close(rootOpacity, effectOpacity)) {
            fail("attached 0020 did not consume actual total root opacity");
            return;
        }

        if (!hitRequested && raw388 == 0.0f && rootOpacity == 0.0f
                && effectOpacity == 0.0f
                && !effect.wasSourceRenderQueueEntered()) {
            initialHiddenFrames++;
        }
        if (hitComplete && owner.getSourceReactionSequence() > 0
                && revealing) reactionOwnerSeen = true;
        if (reactionStage == SourceReactionTimeline.Stage.HELD) heldSeen = true;
        if (reactionStage == SourceReactionTimeline.Stage.GETUP) getupSeen = true;
        if (ownerExit) {
            reactionOwnerExited = true;
            reactionExitFrames++;
        }
        if (hitComplete && revealing && close(fade.target(), 0.1f)
                && raw388 > 0.0f && rootOpacity > 0.0f) {
            positiveFrames++;
        }
        if (reactionOwnerExited && activeItem && close(fade.target(), 0.0f)
                && raw388 == 0.0f && rootOpacity == 0.0f
                && effectOpacity == 0.0f
                && !effect.wasSourceRenderQueueEntered()) {
            rehiddenFrames++;
        }
        if (independentBlink) independentKnockdownFrames++;
    }

    private static List<EffectQueueRow> effectQueue() {
        var manager = ArenaEffectManager.getInstance();
        List<EffectQueueRow> rows = new ArrayList<>();
        for (int id : manager.getEffectsForEntity(ownerId)) {
            ArenaEffect candidate = manager.getEffect(id);
            if (candidate == null) continue;
            rows.add(new EffectQueueRow(
                    id, candidate.def.sourcePath,
                    candidate.getBoneName() == null ? "" : candidate.getBoneName(),
                    candidate.isSourceModelParked(),
                    candidate.isRenderEnabled(),
                    candidate.wasSourceRenderQueueEntered(),
                    candidate.getSourceOpacity(),
                    candidate.getElapsedTime(),
                    candidate.activeParticleCount()));
        }
        return List.copyOf(rows);
    }

    private static void beginFinish() {
        if (stage >= 4) return;
        observing = false;
        if (beforeImage != null) {
            beforeImage.close();
            beforeImage = null;
        }
        restoreCamera();
        if (effectId >= 0) {
            ArenaEffectManager.getInstance().destroyEffect(effectId);
            effectId = -1;
        }
        cleanupRequested = true;
        cleanupStartedTick = ticks;
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) {
            fail("integrated server missing during item-reaction cleanup");
            cleanupComplete = false;
        } else {
            UUID id = ownerUuid;
            server.execute(() -> {
                try {
                    var entity = id == null ? null
                            : server.overworld().getEntity(id);
                    if (entity != null) entity.discard();
                    cleanupComplete = true;
                } catch (Throwable error) {
                    serverFailure = "item-reaction cleanup: " + error;
                }
            });
        }
        stage = 4;
    }

    private static void startSeal() {
        if (sealFuture != null) return;
        List<PendingFrame> pending = new ArrayList<>(IMAGES);
        IMAGES.clear();
        ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "item-reaction evidence");
            thread.setDaemon(true);
            return thread;
        });
        encoder = executor;
        sealFuture = CompletableFuture.supplyAsync(
                () -> writeEvidence(pending), executor);
        sealFuture.whenComplete((ignored, error) -> executor.shutdown());
    }

    private static int writeEvidence(List<PendingFrame> pending) {
        int processed = 0;
        try {
            Files.createDirectories(output);
            List<JsonObject> sealedFrames = new ArrayList<>(pending.size());
            int sealedInitialHiddenFrames = 0;
            int sealedPositiveFrames = 0;
            int sealedPositiveFramebufferFrames = 0;
            int sealedRehiddenFrames = 0;
            for (PendingFrame pair : pending) {
                JsonObject sealed =
                        GSON.toJsonTree(pair.frame()).getAsJsonObject();
                NativeImage before = pair.before();
                NativeImage after = pair.after();
                try (before; after) {
                    String beforeRawSha256 = writePng(
                            before, output.resolve(pair.frame().beforePath()),
                            "item-reaction-before-framebuffer");
                    String afterRawSha256 = writePng(
                            after, output.resolve(pair.frame().afterPath()),
                            "item-reaction-after-framebuffer");
                    int width = pair.frame().framebufferWidth();
                    int height = pair.frame().framebufferHeight();
                    int[] difference = new int[Math.multiplyExact(width, height)];
                    int index = 0;
                    int changed = 0;
                    int minX = width;
                    int minY = height;
                    int maxX = -1;
                    int maxY = -1;
                    for (int y = 0; y < height; y++) {
                        for (int x = 0; x < width; x++) {
                            boolean pixelChanged = before.getPixelRGBA(x, y)
                                    != after.getPixelRGBA(x, y);
                            difference[index++] = pixelChanged
                                    ? 0xffffffff : 0xff000000;
                            if (pixelChanged) {
                                changed++;
                                minX = Math.min(minX, x);
                                minY = Math.min(minY, y);
                                maxX = Math.max(maxX, x);
                                maxY = Math.max(maxY, y);
                            }
                        }
                    }
                    Path differencePath =
                            output.resolve(pair.frame().differencePath());
                    Files.write(differencePath,
                            LosslessFastPng.encodeRgba(
                                    width, height, difference),
                            StandardOpenOption.CREATE_NEW);
                    artifact(differencePath,
                            "item-reaction-difference-framebuffer");
                    sealed.addProperty(
                            "beforeRawSha256", beforeRawSha256);
                    sealed.addProperty(
                            "afterRawSha256", afterRawSha256);
                    sealed.addProperty(
                            "differenceRawSha256", rawRgbaSha256(difference));
                    sealed.addProperty("changedPixels", changed);
                    sealed.addProperty(
                            "changedBoundsX", changed == 0 ? 0 : minX);
                    sealed.addProperty(
                            "changedBoundsY", changed == 0 ? 0 : minY);
                    sealed.addProperty("changedBoundsWidth",
                            changed == 0 ? 0 : maxX - minX + 1);
                    sealed.addProperty("changedBoundsHeight",
                            changed == 0 ? 0 : maxY - minY + 1);

                    Frame frame = pair.frame();
                    boolean validFade = frame.fade() != null;
                    boolean initiallyHidden = frame.reactionSequence() == 0
                            && frame.rawOpacity388() == 0.0f
                            && frame.actualRootOpacity() == 0.0f
                            && frame.sourceEffectOpacity() == 0.0f
                            && !frame.sourceEffectQueueEntered()
                            && changed == 0;
                    boolean positive = frame.reactionSequence() > 0
                            && frame.reactionRevealing()
                            && validFade && close(frame.fade().target(), 0.1f)
                            && frame.rawOpacity388() > 0.0f
                            && frame.actualRootOpacity() > 0.0f;
                    boolean rehidden = frame.reactionOwnerExited()
                            && frame.itemActive()
                            && validFade && close(frame.fade().target(), 0.0f)
                            && frame.rawOpacity388() == 0.0f
                            && frame.actualRootOpacity() == 0.0f
                            && frame.sourceEffectOpacity() == 0.0f
                            && !frame.sourceEffectQueueEntered()
                            && changed == 0;
                    if (initiallyHidden) sealedInitialHiddenFrames++;
                    if (positive) {
                        sealedPositiveFrames++;
                        if (frame.sourceEffectQueueEntered() && changed > 0) {
                            sealedPositiveFramebufferFrames++;
                        }
                    }
                    if (rehidden) sealedRehiddenFrames++;
                } catch (Throwable error) {
                    fail(error);
                } finally {
                    processed++;
                }
                sealedFrames.add(sealed);
            }
            retainedRawBytes = 0;
            initialHiddenFrames = sealedInitialHiddenFrames;
            positiveFrames = sealedPositiveFrames;
            positiveFramebufferFrames = sealedPositiveFramebufferFrames;
            rehiddenFrames = sealedRehiddenFrames;

            JsonObject trace = new JsonObject();
            trace.addProperty("schemaVersion", 1);
            trace.addProperty("scenario", scenario);
            trace.addProperty("capturedAtUtc", Instant.now().toString());
            trace.addProperty("sessionId",
                    System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            trace.addProperty("scope",
                    "controlled Feature-21 item and exactly one synthetic "
                            + "authoritative hit; actual S2C/FSM/model/effect/"
                            + "framebuffer; not natural battle input and not "
                            + "native/original-client pixels");
            trace.add("serverEvents", GSON.toJsonTree(SERVER_EVENTS));
            trace.add("worldFrames", GSON.toJsonTree(sealedFrames));
            trace.add("artifacts", GSON.toJsonTree(List.copyOf(ARTIFACTS)));
            Path tracePath = output.resolve("trace.json");
            Files.writeString(tracePath, GSON.toJson(trace) + "\n",
                    StandardOpenOption.CREATE_NEW);
            artifact(tracePath, "immutable-item-reaction-raw-trace");

            boolean passed = failure.isBlank()
                    && initialHiddenFrames >= 3
                    && positiveFrames >= 3
                    && positiveFramebufferFrames >= 1
                    && reactionOwnerSeen && reactionOwnerExited
                    && rehiddenFrames >= 3
                    && (!KNOCKDOWN.equals(scenario)
                    || independentKnockdownFrames >= 3
                    && heldSeen && getupSeen)
                    && cleanupComplete;
            if (!passed && failure.isBlank()) {
                fail("incomplete item-reaction opacity coverage");
            }
            JsonObject receipt = new JsonObject();
            receipt.addProperty("schemaVersion", 1);
            receipt.addProperty("scenario", scenario);
            receipt.addProperty("capturedAtUtc", Instant.now().toString());
            receipt.addProperty("sessionId",
                    System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("passed", passed && failure.isBlank());
            receipt.addProperty("failure", failure);
            receipt.addProperty("unit", "10001");
            receipt.addProperty("item", 51005);
            receipt.addProperty("sourceItemDurationMinecraftTicks", 100);
            receipt.addProperty("sourceEffect", "0020");
            receipt.addProperty("attachmentBone", attachmentBone);
            receipt.addProperty("ownerId", ownerId);
            receipt.addProperty("frames", FRAMES.size());
            receipt.addProperty("initialHiddenFrames", initialHiddenFrames);
            receipt.addProperty("positiveFrames", positiveFrames);
            receipt.addProperty("positiveFramebufferFrames",
                    positiveFramebufferFrames);
            receipt.addProperty("reactionExitFrames", reactionExitFrames);
            receipt.addProperty("rehiddenFrames", rehiddenFrames);
            receipt.addProperty("independentKnockdownFrames",
                    independentKnockdownFrames);
            receipt.addProperty("heldSeen", heldSeen);
            receipt.addProperty("getupSeen", getupSeen);
            receipt.addProperty("serverCleanupComplete", cleanupComplete);
            receipt.addProperty("trace", relative(tracePath));
            receipt.addProperty("scope",
                    "controlled item/hit setup plus actual S2C/FSM/model/"
                            + "effect/framebuffer; not natural battle or "
                            + "native/original pixels");
            Path receiptPath = output.resolve("receipt.json");
            Files.writeString(receiptPath, GSON.toJson(receipt) + "\n",
                    StandardOpenOption.CREATE_NEW);
            artifact(receiptPath, "item-reaction-opacity-receipt");
            CapsuleArena.LOGGER.info(
                    "[Arena item reaction opacity] scenario={} frames={} "
                            + "hidden={} positive={} rehidden={} independent={} "
                            + "passed={} failure={}",
                    scenario, FRAMES.size(), initialHiddenFrames,
                    positiveFrames, rehiddenFrames,
                    independentKnockdownFrames, failure.isBlank(), failure);
        } catch (Throwable error) {
            fail(error);
        } finally {
            for (int index = processed; index < pending.size(); index++) {
                PendingFrame pair = pending.get(index);
                try {
                    pair.before().close();
                } catch (Throwable ignored) {}
                try {
                    pair.after().close();
                } catch (Throwable ignored) {}
            }
            retainedRawBytes = 0;
        }
        return failure.isBlank() ? 0 : 1;
    }

    private static String writePng(
            NativeImage image, Path path, String kind) throws Exception {
        int[] rgba = image.getPixelsRGBA();
        String rawSha256 = rawRgbaSha256(rgba);
        Files.write(path,
                LosslessFastPng.encodeRgba(
                        image.getWidth(), image.getHeight(), rgba),
                StandardOpenOption.CREATE_NEW);
        artifact(path, kind);
        return rawSha256;
    }

    private static void artifact(Path path, String kind) throws Exception {
        JsonObject row = new JsonObject();
        row.addProperty("kind", kind);
        row.addProperty("path", relative(path));
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(path)) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0) {
                if (count > 0) digest.update(buffer, 0, count);
            }
        }
        row.addProperty("sha256",
                HexFormat.of().formatHex(digest.digest()));
        ARTIFACTS.add(row);
    }

    private static ServerEvent serverEvent(
            String kind, UnitEntity actor) {
        return new ServerEvent(
                kind, actor.level().getGameTime(), actor.getUnitId(),
                actor.getSourceCombatItemStatusTicks(),
                actor.getSourceReactionSequence(),
                actor.getSourceReactionStage().name(),
                actor.getCurrentSourceUnitStatus().name(),actor.getHealth(),actor.isInvulnerable());
    }

    private static void aimAtOwner(UnitEntity owner) {
        var mc = Minecraft.getInstance();
        if (oldCamera == null) {
            oldCamera = mc.options.getCameraType();
            oldYaw = mc.player.getYRot();
            oldPitch = mc.player.getXRot();
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        }
        Vec3 delta = owner.position()
                .add(0.0, owner.getBbHeight() * 0.5, 0.0)
                .subtract(mc.player.getEyePosition());
        mc.player.setYRot((float) Math.toDegrees(
                Math.atan2(-delta.x, delta.z)));
        mc.player.setXRot((float) -Math.toDegrees(
                Math.atan2(delta.y,
                        Math.hypot(delta.x, delta.z))));
    }

    private static void restoreCamera() {
        if (oldCamera == null) return;
        var mc = Minecraft.getInstance();
        mc.options.setCameraType(oldCamera);
        if (mc.player != null) {
            mc.player.setYRot(oldYaw);
            mc.player.setXRot(oldPitch);
        }
        oldCamera = null;
    }

    private static UnitEntity owner() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getEntity(ownerId)
                instanceof UnitEntity actor ? actor : null;
    }

    private static ArenaEffect effect() {
        return ArenaEffectManager.getInstance().getEffect(effectId);
    }

    private static boolean activeCapture() {
        return observing && stage == 2 && handles(scenario)
                && scenario.equals(System.getProperty(
                ArenaScenarioTests.SCENARIOS_PROP, ""));
    }

    private static boolean close(float left, float right) {
        return Math.abs(left - right) <= EPSILON;
    }

    private static String rawRgbaSha256(int[] rgba) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[64 * 1024];
        int offset = 0;
        for (int value : rgba) {
            if (offset > buffer.length - 4) {
                digest.update(buffer, 0, offset);
                offset = 0;
            }
            buffer[offset++] = (byte) value;
            buffer[offset++] = (byte) (value >>> 8);
            buffer[offset++] = (byte) (value >>> 16);
            buffer[offset++] = (byte) (value >>> 24);
        }
        if (offset > 0) digest.update(buffer, 0, offset);
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String relative(Path path) {
        return root().relativize(path.toAbsolutePath().normalize())
                .toString().replace('\\', '/');
    }

    private static Path root() {
        return Path.of(System.getProperty(
                ArenaScenarioTests.PROJECT_ROOT_PROP, "."))
                .toAbsolutePath().normalize();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static synchronized void fail(Throwable error) {
        fail(error.toString());
    }

    private static synchronized void fail(String message) {
        if (failure.isBlank()) failure = message;
    }
}
