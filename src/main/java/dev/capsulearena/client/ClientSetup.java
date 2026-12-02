package dev.capsulearena.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import dev.capsulearena.ModEntities;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.animation.obs.ObsEventProcessor;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.client.renderer.ArenaProjectileRenderer;
import dev.capsulearena.client.hud.ArenaBattleHudRenderer;
import dev.capsulearena.client.hud.ArenaTargetReticleRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.TransformRequestPayload;
import dev.capsulearena.network.CombatControlInputPayload;
import dev.capsulearena.network.PilotAutoLockPayload;
import dev.capsulearena.network.MovementControlInputPayload;
import dev.capsulearena.network.CombatItemUsePayload;
import dev.capsulearena.test.ArenaRuntimeTests;
import dev.capsulearena.vfx.ArenaEffectManager;
import dev.capsulearena.vfx.ArenaEffectRenderer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * Client-side setup and event handlers. All methods in this class are registered
 * on the NeoForge mod event bus from the main mod class constructor.
 */
public final class ClientSetup {

    /** Original original transform input: DirectInput DIK_R / physical R key. */
    public static final KeyMapping TRANSFORM_KEY = new KeyMapping(
            "key.capsulearena.transform", GLFW.GLFW_KEY_R, "key.categories.capsulearena");

    /** Original scope input is a raw DIK_LSHIFT check, separate from configurable guard. */
    public static final KeyMapping SNIPER_SCOPE_KEY = new KeyMapping(
            "key.capsulearena.sniper_scope", GLFW.GLFW_KEY_LEFT_SHIFT,
            "key.categories.capsulearena");
    /** Minecraft-only exit, kept off the original raw Left-Shift sniper input. */
    public static final KeyMapping DISMOUNT_KEY = new KeyMapping(
            "key.capsulearena.dismount", GLFW.GLFW_KEY_RIGHT_SHIFT,
            "key.categories.capsulearena");
    /** Minecraft-only hangar entry; does not change original battle controls. */
    public static final KeyMapping HANGAR_KEY = new KeyMapping(
            "key.capsulearena.hangar", GLFW.GLFW_KEY_G, "key.categories.capsulearena");
    /** Explicit Minecraft practice room entry, separate from original battle keys. */
    public static final KeyMapping ROOM_KEY = new KeyMapping(
            "key.capsulearena.room", GLFW.GLFW_KEY_B, "key.categories.capsulearena");
    /** Original action D / K14: Tab release opens/closes the live Tag selector. */
    public static final KeyMapping TAG_KEY = new KeyMapping(
            "key.capsulearena.tag", GLFW.GLFW_KEY_TAB, "key.categories.capsulearena");
    /** Original action slot 19 / database K20: physical V DiveControl. */
    public static final KeyMapping DIVE_KEY = new KeyMapping(
            "key.capsulearena.dive", GLFW.GLFW_KEY_V, "key.categories.capsulearena");
    /** Original source action 8 shortcut: physical Left Ctrl uses the equipped item. */
    public static final KeyMapping ITEM_SHORTCUT_KEY = new KeyMapping(
            "key.capsulearena.item_shortcut", GLFW.GLFW_KEY_LEFT_CONTROL,
            "key.categories.capsulearena");

    // Numerical action slots are signed (006729B0); their original physical
    // bindings are not. Do not invent arrows as source defaults. Players may
    // explicitly bind these Minecraft keyboard adapters in Controls.
    public static final KeyMapping CAMERA_UP_KEY = cameraKey("up");
    public static final KeyMapping CAMERA_DOWN_KEY = cameraKey("down");
    public static final KeyMapping CAMERA_LEFT_KEY = cameraKey("left");
    public static final KeyMapping CAMERA_RIGHT_KEY = cameraKey("right");

    private static final IKeyConflictContext PILOT_CAMERA_CONTEXT = new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            var minecraft = Minecraft.getInstance();
            return minecraft.screen == null && minecraft.player != null
                    && minecraft.player.getVehicle() instanceof UnitEntity;
        }

        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this;
        }
    };

    /** Source held action 12 defaults to the middle mouse button. */
    public static final KeyMapping FRONT_VIEW_KEY = new KeyMapping("key.capsulearena.camera_front",
            PILOT_CAMERA_CONTEXT, InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_MIDDLE,
            "key.categories.capsulearena");

    private static KeyMapping cameraKey(String direction) {
        return new KeyMapping("key.capsulearena.camera_" + direction,
                GLFW.GLFW_KEY_UNKNOWN, "key.categories.capsulearena");
    }

    public static int cameraActionMask() {
        var mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || !(mc.player.getVehicle() instanceof UnitEntity)) return 0;
        return (CAMERA_UP_KEY.isDown() ? 1 << 21 : 0)
                | (CAMERA_DOWN_KEY.isDown() ? 1 << 22 : 0)
                | (CAMERA_LEFT_KEY.isDown() ? 1 << 23 : 0)
                | (CAMERA_RIGHT_KEY.isDown() ? 1 << 24 : 0);
    }

    private ClientSetup() {}

    /** Saved camera type to restore when the player exits the mech. */
    private static CameraType savedCameraType = null;
    private static int rejectedLocalTransformInputs;
    private static int suppressedDropClicks,suppressedInventoryClicks,cancelledVanillaInteractions;

    public static int getRejectedLocalTransformInputs() { return rejectedLocalTransformInputs; }
    public static int getSuppressedDropClicks() { return suppressedDropClicks; }
    public static int getSuppressedInventoryClicks() { return suppressedInventoryClicks; }
    public static int getCancelledVanillaInteractions() { return cancelledVanillaInteractions; }
    private static boolean lastAutoLockHeld, lastGuardHeld;
    private static boolean explicitGuardForTest;

    public static void setExplicitGuardForTest(boolean held) {
        if (held && !Boolean.getBoolean(ArenaRuntimeTests.ENABLED_PROP))
            throw new IllegalStateException("explicit test guard requires test mode");
        explicitGuardForTest = held;
    }
    private static boolean lastSniperHeld;
    private static boolean lastPrimaryAttackHeld;
    private static UnitEntity sampledPrimaryPress;
    private static int lastPrimaryAttackSlot = -1;
    private static int lastPilotHotbarSlot = -1;
    private static boolean lastJumpHeld;
    private static boolean lastBoostHeld;
    private static boolean lastDashHeld;
    private static boolean lastDiveHeld;
    private static boolean lastItemShortcutHeld;
    private static int lastMovementDirection;
    private static dev.capsulearena.movement.SourceJumpGaugeFrame lastJumpGaugeFrame;
    private static boolean lastJumpDisplayAvailable;
    private static int lastCombatControlSyncTick = Integer.MIN_VALUE;
    private static int lastCombatControlEntityId = -1;
    private static double lastSentCamPosX, lastSentCamPosY, lastSentCamPosZ;
    private static float lastSentCamDirX, lastSentCamDirY, lastSentCamDirZ;
    private static net.minecraft.client.player.LocalPlayer pilotInputPlayer;
    private static UnitEntity pilotInputOwner;
    private static long pilotInputEpoch;
    private static PilotInputSnapshot lastPilotInputSnapshot;
    private static PilotInputSnapshot pendingPilotInputSnapshot;
    /** Test-only readback of an actual send, not a second input producer. */
    public record MovementInputEmission(int entityId,java.util.UUID owner,int entityTick,long gameTick,
                                        boolean completedDiveLatch,MovementControlInputPayload payload) {}
    private static MovementInputEmission lastMovementInputEmission;
    public static MovementInputEmission lastMovementInputEmission(){return lastMovementInputEmission;}

    /** The first real combat command and completed movement after an identity
     * change. A mount in Post can defer movement until its next physics tick. */
    public record PilotInputSnapshot(int entityId, long epoch, boolean directHandoff,
                                     int direction, boolean primaryHeld, boolean primaryPressed,
                                     int weaponSlot, boolean guardHeld) {}
    public static PilotInputSnapshot lastPilotInputSnapshot() { return lastPilotInputSnapshot; }

    private static void resetPilotInputHistory() {
        pendingPilotInputSnapshot=null;
        lastAutoLockHeld = lastGuardHeld = lastSniperHeld = lastPrimaryAttackHeld = false;
        lastPrimaryAttackSlot = -1;
        lastPilotHotbarSlot = -1;
        lastJumpHeld = lastBoostHeld = lastDashHeld = lastDiveHeld = lastItemShortcutHeld = false;
        lastMovementDirection = 0;
        lastJumpGaugeFrame=null;
        lastJumpDisplayAvailable=false;
        lastMovementInputEmission=null;
        lastCombatControlSyncTick = Integer.MIN_VALUE;
        lastCombatControlEntityId = -1;
    }

    /** Do not release physical keys or lose a raw scope edge already accepted
     * for the new owner before Post. Held commands must be sent again even when
     * the new mech receives exactly the same values as the previous mech. */
    private static boolean synchronizePilotInputOwner(net.minecraft.client.player.LocalPlayer player,
                                                       UnitEntity owner) {
        if (player == pilotInputPlayer && owner == pilotInputOwner) return false;
        resetPilotInputHistory();
        dev.capsulearena.client.camera.ArenaSniperKeyInput.retainPendingFor(player, owner);
        pilotInputPlayer = player;
        pilotInputOwner = owner;
        if (owner == null) lastPilotInputSnapshot = null;
        pilotInputEpoch++;
        return true;
    }

    /** Registers the custom entity renderer for UnitEntity. */
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        ObsEventProcessor.INSTANCE.setRuntimeBridge(new ObsEventProcessor.RuntimeBridge() {
            @Override
            public void applyMaterial(UnitEntity entity,int materialIndex,int channel,
                                      float r,float g,float b,float a,float power) {
                UnitMeshRenderer.applyObsMaterial(entity,materialIndex,channel,r,g,b,a,power);
            }
            @Override
            public void applySourceModelFade(UnitEntity entity,float start,float target,float delta,
                    dev.capsulearena.animation.obs.ObsDataStore store,String modelOwner,String action,int sourceFrame) {
                UnitMeshRenderer.applyObsModelFade(entity,start,target,delta,store,modelOwner,action,sourceFrame);
            }
            @Override
            public void setSourceModelPlayRate(UnitEntity entity,float rate,dev.capsulearena.animation.obs.ObsDataStore store,
                    String owner,String action,int frame){UnitMeshRenderer.applyObsModelPlayRate(entity,rate,store,owner,action,frame);}

            @Override
            public void setNodeVisible(UnitEntity entity, String boneName, boolean visible) {
                MechVfx.setObsNodeVisible(entity.getId(), boneName, visible);
            }

            @Override
            public void applyScopedScale(
                    UnitEntity entity, int resourceIndex,
                    float x, float y, float z, boolean globalScope) {
                MechVfx.setObsEffectScale(
                        entity.getId(), resourceIndex, new net.minecraft.world.phys.Vec3(x, y, z),
                        globalScope);
            }

            @Override
            public void applyScopedRotation(
                    UnitEntity entity, int resourceIndex,
                    float yaw, float pitch, float roll, boolean globalScope) {
                MechVfx.setObsEffectRotation(
                        entity.getId(), resourceIndex,
                        new net.minecraft.world.phys.Vec3(yaw, pitch, roll), globalScope);
            }

            @Override
            public void applyScopedPosition(
                    UnitEntity entity, int resourceIndex,
                    float x, float y, float z, boolean globalScope) {
                MechVfx.setObsEffectPosition(
                        entity.getId(), resourceIndex, new net.minecraft.world.phys.Vec3(x, y, z),
                        globalScope);
            }

            @Override
            public void setSoundVolume(UnitEntity entity, int resourceIndex,
                                       dev.capsulearena.animation.obs.AnimEventType type,
                                       float value, dev.capsulearena.animation.obs.ObsDataStore store,
                                       dev.capsulearena.animation.obs.ObsAnimationData action, String modelOwner) {
                dev.capsulearena.client.audio.SourceObsSoundInstance.setSoundVolume(
                        entity.getId(), modelOwner, store, action, resourceIndex, value);
            }

            @Override
            public void setSoundDistance(UnitEntity entity, int resourceIndex,
                                         float nearRaw, float farRaw, dev.capsulearena.animation.obs.ObsDataStore store,
                                         dev.capsulearena.animation.obs.ObsAnimationData action, String modelOwner) {
                dev.capsulearena.client.audio.SourceObsSoundInstance.setSoundDistance(
                        entity.getId(), modelOwner, store, action, resourceIndex, nearRaw, farRaw);
            }
        });
        event.<UnitEntity>registerEntityRenderer(ModEntities.UNIT_ENTITY.get(), UnitMeshRenderer::new);
        event.<dev.capsulearena.entity.ArenaProjectileEntity>registerEntityRenderer(
                ModEntities.PROJECTILE.get(), ArenaProjectileRenderer::new);
    }

    /** Registers the resource reload listener that triggers UnitRegistry.reload() on F3+T. */
    public static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new ArenaResourceReloadListener());
    }

    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        dev.capsulearena.network.ReactionModelClientBridge.install(SourceReactionClientRuntime::receive);
        dev.capsulearena.network.OwnerAxisMotionClientBridge.install(payload -> {
            var client = net.minecraft.client.Minecraft.getInstance();
            if (client.level != null && client.level.getEntity(payload.actorId()) instanceof UnitEntity machine)
                machine.receiveSourceOwnerAxisMotion(payload);
        });
        dev.capsulearena.network.HangarClientBridge.install(dev.capsulearena.client.hud.ArenaHangarScreen::receive);
        event.register(HANGAR_KEY);
        dev.capsulearena.network.RoomClientBridge.install(dev.capsulearena.client.hud.ArenaRoomClient::receive);
        dev.capsulearena.network.UnitDestructionClientBridge.install(SourceUnitDestructionVfx::receive);
        dev.capsulearena.network.PhaseEvadeClientBridge.install(payload -> {
            var level = net.minecraft.client.Minecraft.getInstance().level;
            if (level != null && level.getEntity(payload.actorId()) instanceof UnitEntity machine) {
                machine.receiveSourcePhaseEvadeState(payload.active(), payload.spawnEffect());
            }
        });
        dev.capsulearena.network.CustomCriticalEffectClientBridge.install(SourceCustomCriticalVfx::receive);
        dev.capsulearena.network.SkillFlashClientBridge.install(MechVfx::receiveSkillActivationFlash);
        dev.capsulearena.network.ContactStatusEffectClientBridge.install(MechVfx::receiveContactStatusEffect);
        dev.capsulearena.network.ChargeCueClientBridge.install(MechVfx::receiveChargeCue);
        dev.capsulearena.network.HitConfirmationSoundClientBridge.install(
                dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance::receive);
        dev.capsulearena.network.AttackRefusalSoundClientBridge.install(
                dev.capsulearena.client.audio.SourceAttackRefusalSound::receive);
        dev.capsulearena.network.FunnelInitializationSoundClientBridge.install(
                dev.capsulearena.client.audio.SourceAcquiredSoundInstance::receiveFunnelInitialization);
        dev.capsulearena.network.CombatItemSoundClientBridge.install(dev.capsulearena.client.audio.SourceCombatItemAudio::receive);
        dev.capsulearena.network.MapWarpClientBridge.install(payload -> {
            var player = net.minecraft.client.Minecraft.getInstance().player;
            if (player != null && player.getVehicle() instanceof UnitEntity unit
                    && unit.getId() == payload.actorId() && unit.getUUID().equals(payload.actorUuid())) {
                unit.snapSourceMapWarpPose(payload.position(), payload.yaw(), payload.pitch());
                player.setYRot(payload.yaw());
                player.setXRot(payload.pitch());
                player.setOldPosAndRot();
                dev.capsulearena.client.camera.ArenaMouseInputController.reset();
            }
        });
        dev.capsulearena.network.HitWordClientBridge.install(dev.capsulearena.client.hud.ArenaHitWordRenderer::receive);
        dev.capsulearena.network.UnitKillNoticeClientBridge.install(dev.capsulearena.client.hud.ArenaPersonaHudRenderer::receiveKill);
        dev.capsulearena.network.ActorContactTraceClientBridge.install(dev.capsulearena.client.renderer.ArenaProjectileRenderer::receiveActorContactTrace);
        dev.capsulearena.network.TagClientBridge.install(ArenaTagClient::receive);
        dev.capsulearena.network.GridClientBridge.install(ArenaGridClient::receive);
        event.register(TAG_KEY);
        event.register(ROOM_KEY);
        event.register(TRANSFORM_KEY);
        event.register(SNIPER_SCOPE_KEY);
        event.register(DISMOUNT_KEY);
        event.register(DIVE_KEY);
        event.register(ITEM_SHORTCUT_KEY);
        event.register(CAMERA_UP_KEY);
        event.register(CAMERA_DOWN_KEY);
        event.register(CAMERA_LEFT_KEY);
        event.register(CAMERA_RIGHT_KEY);
        event.register(FRONT_VIEW_KEY);
    }

    /** Hide the player model when piloting a mech. */
    public static void onRenderPlayer(RenderPlayerEvent.Pre event) {
        if (event.getEntity().getVehicle() instanceof UnitEntity) {
            event.setCanceled(true);
        }
    }

    /** Maintain authoritative projectile anchors; particle time advances in the render queue. */
    public static void onClientTick_Effects(ClientTickEvent.Post event) {
        dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.tick();
        dev.capsulearena.client.render.SourceTerrainDecalRuntime.tick();
        dev.capsulearena.client.audio.SourceUnitAudio.tick();
        dev.capsulearena.client.hud.ArenaHitWordRenderer.tick();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null) {
            for (var entity : minecraft.level.entitiesForRendering()) {
                if (entity instanceof dev.capsulearena.entity.ArenaProjectileEntity projectile) {
                    ArenaProjectileRenderer.updateSourceEffects(projectile);
                    if(!projectile.isSourceCinematicVisualOnly())dev.capsulearena.client.render.SourceTerrainDecalRuntime.observe(projectile);
                }
            }
        }
    }

    /**
     * Render all active original ZFX effects after vanilla particles.
     * The shader path is owned by {@link ArenaEffectRenderer}; native MC particle
     * providers are intentionally not registered for original effects.
     */
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        // GameRendererMixin replaces the ordinary LevelRenderer pass with the
        // production cinematic stage while a source special is active.  Keep
        // this event-side fallback from submitting the normal world effects a
        // second time on loaders that still dispatch the stage event during
        // the redirected render call.
        if (dev.capsulearena.client.camera.ArenaSpecialCameraController.active()) return;

        dev.capsulearena.client.compat.ShaderPackModelEmission.render();
        dev.capsulearena.client.hud.ArenaUnitHealthRenderer.render(event);
        dev.capsulearena.client.hud.ArenaLeaderMarkerRenderer.render(event);
        dev.capsulearena.client.hud.ArenaHitWordRenderer.render(event);
        dev.capsulearena.client.hud.ArenaPersonaHudRenderer.renderWorld(event);

        Camera camera = event.getCamera();
        dev.capsulearena.client.render.SourceCinematicTargetEffects.flushBeforeEffects();
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var sceneBuffers=Minecraft.getInstance().renderBuffers().bufferSource();
        dev.capsulearena.client.render.SourceCinematicMissiles.renderUnsubmitted(
                camera,partialTick,sceneBuffers,event.getFrustum(),null);
        sceneBuffers.endBatch();
        dev.capsulearena.test.ArenaBareMetalEffectParentTest.beforeWorldFrame();
        dev.capsulearena.test.ArenaBareMetalEffectOpacityTest.beforeFrame();
        dev.capsulearena.test.ArenaItemReactionOpacityClientTest.beforeFrame();
        boolean advanceEffects = !Minecraft.getInstance().isPaused();
        // Game delta is in Minecraft ticks; unlike getRealtimeDeltaTicks(), it
        // does not replace >350ms frames with a fixed 25ms value. Pause is an
        // explicit Minecraft adapter. Source queue substeps retain elapsed time.
        float effectFrameSeconds = !advanceEffects ? 0f
                : event.getPartialTick().getGameTimeDeltaTicks() / 20f;
        dev.capsulearena.test.ArenaBareMetalEffectClockTest.beforeFrame(effectFrameSeconds);
        dev.capsulearena.test.ArenaBareMetalParticleWarmupTest.beforeFrame(effectFrameSeconds);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaBareMetalEffectDetachTest.beforeEffectFrame();
        if (advanceEffects) ArenaEffectManager.getInstance().advanceRenderFrame(effectFrameSeconds);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaBareMetalEffectDetachTest.afterEffectFrame();
        dev.capsulearena.test.ArenaBareMetalEffectClockTest.afterFrame(effectFrameSeconds);
        dev.capsulearena.test.ArenaBareMetalParticleWarmupTest.afterFrame(effectFrameSeconds);
        if("runtime_input_combat_controls".equals(System.getProperty("capsulearena.tests.scenarios","")))
            dev.capsulearena.test.ArenaBareMetalCombatControlTest.observeProjection(
                    Math.toDegrees(dev.capsulearena.client.camera.ArenaCameraController.fov(partialTick)),event.getProjectionMatrix());
        if(dev.capsulearena.test.ArenaBareMetalSniperMatrixTest.SCENARIO.equals(System.getProperty("capsulearena.tests.scenarios","")))
            dev.capsulearena.test.ArenaBareMetalSniperMatrixTest.observeProjection(event.getProjectionMatrix());
        MultiBufferSource.BufferSource bufferSource =
                Minecraft.getInstance().renderBuffers().bufferSource();
        boolean beamFramebufferTest =
                dev.capsulearena.test.ArenaBareMetalBeamContinuityTest.SCENARIO.equals(
                        System.getProperty("capsulearena.tests.scenarios", "").trim());
        boolean swordLightFramebufferTest =
                dev.capsulearena.test.ArenaBareMetalVfxLifecycleTest.SCENARIO.equals(
                        System.getProperty("capsulearena.tests.scenarios", "").trim());
        boolean texturedSwordLightFramebufferTest =
                dev.capsulearena.test.ArenaBareMetalTexturedSwordLightTest.SCENARIO.equals(
                        System.getProperty("capsulearena.tests.scenarios", "").trim());
        boolean boostVfxFramebufferTest =
                dev.capsulearena.test.ArenaBareMetalBoostVfxFramebufferTest.SCENARIO.equals(
                        System.getProperty("capsulearena.tests.scenarios", "").trim());
        boolean opacityFramebufferTest = dev.capsulearena.test.ArenaBareMetalEffectOpacityTest.SCENARIO.equals(
                System.getProperty("capsulearena.tests.scenarios", "").trim());
        boolean itemReactionFramebufferTest=dev.capsulearena.test.ArenaItemReactionOpacityClientTest.handles(
                System.getProperty("capsulearena.tests.scenarios", "").trim());
        boolean warmupFramebufferTest = dev.capsulearena.test.ArenaBareMetalParticleWarmupTest.SCENARIO.equals(
                System.getProperty("capsulearena.tests.scenarios", "").trim());
        boolean meshCorpusFramebufferTest =
                dev.capsulearena.test.ArenaBareMetalMeshParticleTest.CORPUS_SCENARIO.equals(
                        System.getProperty("capsulearena.tests.scenarios", "").trim())
                ||dev.capsulearena.test.ArenaBareMetalMeshParticleTest.HEADER_SCENARIO.equals(
                        System.getProperty("capsulearena.tests.scenarios", "").trim());
        if (beamFramebufferTest || swordLightFramebufferTest
                || texturedSwordLightFramebufferTest || boostVfxFramebufferTest
                || opacityFramebufferTest || itemReactionFramebufferTest || warmupFramebufferTest
                || meshCorpusFramebufferTest) {
            bufferSource.endBatch();
            if (meshCorpusFramebufferTest) {
                dev.capsulearena.test.ArenaBareMetalMeshParticleTest.beforeCorpusRender();
            } else if(warmupFramebufferTest){
                dev.capsulearena.test.ArenaBareMetalParticleWarmupTest.beforeRender();
            } else if(itemReactionFramebufferTest){
                dev.capsulearena.test.ArenaItemReactionOpacityClientTest.beforeRender();
            } else if (opacityFramebufferTest) {
                dev.capsulearena.test.ArenaBareMetalEffectOpacityTest.beforeRender();
            } else if (beamFramebufferTest) {
                dev.capsulearena.test.ArenaBareMetalBeamContinuityTest
                        .beforeWorldEffectsRender();
            } else if (swordLightFramebufferTest) {
                dev.capsulearena.test.ArenaBareMetalVfxLifecycleTest
                        .beforeSwordLightRender();
            } else if (texturedSwordLightFramebufferTest) {
                dev.capsulearena.test.ArenaBareMetalTexturedSwordLightTest.beforeRender();
            } else {
                dev.capsulearena.test.ArenaBareMetalBoostVfxFramebufferTest.beforeRender();
            }
        }
        if (meshCorpusFramebufferTest) {
            dev.capsulearena.test.ArenaBareMetalMeshParticleTest.renderCorpus(
                    camera, partialTick);
        } else if(warmupFramebufferTest){
            dev.capsulearena.test.ArenaBareMetalParticleWarmupTest.render(camera,partialTick);
        } else if(itemReactionFramebufferTest){
            dev.capsulearena.test.ArenaItemReactionOpacityClientTest.render(camera,partialTick);
        } else if (opacityFramebufferTest) {
            dev.capsulearena.test.ArenaBareMetalEffectOpacityTest.render(camera, partialTick);
        } else if (beamFramebufferTest) {
            dev.capsulearena.test.ArenaBareMetalBeamContinuityTest
                    .renderIsolatedBeam(camera, partialTick);
        } else if (swordLightFramebufferTest) {
            dev.capsulearena.test.ArenaBareMetalVfxLifecycleTest
                    .renderIsolatedSwordLight(camera, partialTick);
        } else if (texturedSwordLightFramebufferTest) {
            dev.capsulearena.test.ArenaBareMetalTexturedSwordLightTest.render(camera);
        } else if (boostVfxFramebufferTest) {
            dev.capsulearena.test.ArenaBareMetalBoostVfxFramebufferTest.render(
                    camera, partialTick);
        } else {
            ArenaEffectManager.getInstance().render(bufferSource, camera, partialTick);
            dev.capsulearena.vfx.ArenaSwordLightRuntime.render(camera);
        }
        if (meshCorpusFramebufferTest) {
            bufferSource.endBatch();
            dev.capsulearena.test.ArenaBareMetalMeshParticleTest.afterCorpusRender();
        } else if(warmupFramebufferTest){
            bufferSource.endBatch();dev.capsulearena.test.ArenaBareMetalParticleWarmupTest.afterRender();
        } else if(itemReactionFramebufferTest){
            bufferSource.endBatch();dev.capsulearena.test.ArenaItemReactionOpacityClientTest.afterRender();
        } else if (opacityFramebufferTest) {
            bufferSource.endBatch();
            dev.capsulearena.test.ArenaBareMetalEffectOpacityTest.afterRender();
        } else if (beamFramebufferTest) {
            bufferSource.endBatch();
            dev.capsulearena.test.ArenaBareMetalBeamContinuityTest
                    .afterWorldEffectsRender();
        } else if (swordLightFramebufferTest) {
            bufferSource.endBatch();
            dev.capsulearena.test.ArenaBareMetalVfxLifecycleTest
                    .afterSwordLightRender();
        } else if (texturedSwordLightFramebufferTest) {
            bufferSource.endBatch();
            dev.capsulearena.test.ArenaBareMetalTexturedSwordLightTest.afterRender();
        } else if (boostVfxFramebufferTest) {
            bufferSource.endBatch();
            dev.capsulearena.test.ArenaBareMetalBoostVfxFramebufferTest.afterRender();
        }
        // Keep the rapid-beam visual gate on the real client render thread,
        // after world entities and original effects have submitted their batches.
        dev.capsulearena.test.ArenaDeliveryClientTest.captureRapidBeamFrame();
        bufferSource.endBatch();
        dev.capsulearena.test.ArenaTerrainDecalClientTest.beforeRender();
        dev.capsulearena.client.render.SourceTerrainDecalRuntime.render(bufferSource,camera,partialTick);
        bufferSource.endBatch();
        dev.capsulearena.test.ArenaTerrainDecalClientTest.afterRender(camera,partialTick);
        dev.capsulearena.test.ArenaBareMetalSpecialTest.captureFlightFrame();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null
                && minecraft.player.getVehicle() instanceof UnitEntity machine
                && !dev.capsulearena.client.camera.ArenaSpecialCameraController.active()) {
            ArenaTargetReticleRenderer.render(machine, camera, partialTick);
        }
    }

    /** Remove Minecraft combat-HUD layers while the source battle UI owns the cockpit. */
    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        boolean piloting = minecraft.player != null
                && minecraft.player.getVehicle() instanceof UnitEntity;
        ArenaBattleHudRenderer.suppressVanillaLayer(event, piloting);
    }

    /** Draw the source-atlas battle interface after the remaining platform layers. */
    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null
                || !(minecraft.player.getVehicle() instanceof UnitEntity machine)) return;
        if (dev.capsulearena.client.camera.ArenaSpecialCameraController.active()) {
            // Keep the source cinematic's black stage and actor interaction
            // free of the ordinary cockpit HUD, weapon strip and reticle.
            ArenaBattleHudRenderer.markCinematicSuppressed();
            // The level renderer now owns an opaque black stage BEFORE actor
            // draws, not a screen tint that also darkens the participants.
            return;
        }
        boolean framebufferHudTest =
                dev.capsulearena.test.ArenaBareMetalHudRenderTest.handles(
                        System.getProperty("capsulearena.tests.scenarios", "").trim());
        if (framebufferHudTest) {
            dev.capsulearena.test.ArenaBareMetalHudRenderTest.beforeHudRender(
                    event.getGuiGraphics(), machine);
        }
        ArenaBattleHudRenderer.render(
                event.getGuiGraphics(), machine,
                event.getPartialTick().getGameTimeDeltaPartialTick(false));
        dev.capsulearena.client.hud.ArenaTagHudRenderer.render(event.getGuiGraphics());
        dev.capsulearena.client.hud.ArenaGridHudRenderer.render(event.getGuiGraphics());
        if (framebufferHudTest) {
            dev.capsulearena.test.ArenaBareMetalHudRenderTest.afterHudRender(
                    event.getGuiGraphics(), machine);
        }
    }

    public static void onUnitAddedToClientLevel(UnitEntity unit) {
        var level = Minecraft.getInstance().level;
        if (level != null && unit.level() == level && level.getEntity(unit.getId()) == unit) {
            dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.entityJoined(unit);
            SourceReactionClientRuntime.entityJoined(unit);
            dev.capsulearena.client.audio.SourceUnitAudio.prepare(unit);
        }
    }

    /** Clean up effects when a UnitEntity leaves the level. */
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide && event.getEntity() instanceof UnitEntity unit) {
            dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.entityLeft(unit);
        } else if (event.getLevel().isClientSide
                && event.getEntity() instanceof dev.capsulearena.entity.ArenaProjectileEntity projectile) {
            dev.capsulearena.client.render.SourceTerrainDecalRuntime.forgetProducer(projectile.getUUID());
            dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance.forgetCaller(projectile.getUUID());
            ArenaProjectileRenderer.releaseConstructorEffect(projectile);
            if(projectile.isSourceMapTrace())ArenaEffectManager.getInstance().cleanup(projectile.getId());
            else ArenaEffectManager.getInstance().stopAllForEntity(projectile.getId());
            ArenaProjectileRenderer.clearAnimationState(projectile.getId());
        }
    }

    /** Clear all active effects when the client disconnects from a server. */
    public static void onClientDisconnect(ClientPlayerNetworkEvent.LoggingOut event) {
        SourceReactionClientRuntime.close();
        dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.close();
        dev.capsulearena.client.render.SourceCinematicTargetEffects.clear();
        dev.capsulearena.client.render.SourceTerrainDecalRuntime.clear();
        ArenaTagClient.reset();
        ArenaGridClient.reset();
        dev.capsulearena.client.input.SourcePilotKeyTransitions.clear();
        dev.capsulearena.client.hud.ArenaRoomClient.reset();
        synchronizePilotInputOwner(null, null);
        if (savedCameraType != null) {
            Minecraft.getInstance().options.setCameraType(savedCameraType);
            savedCameraType = null;
        }
        ArenaEffectManager.getInstance().clearAll();
        dev.capsulearena.client.audio.SourceUnitAudio.clearAll();
        dev.capsulearena.client.audio.SourceCombatItemAudio.clearAll();
        dev.capsulearena.client.audio.SourceObsSoundInstance.releaseAllResources();
        dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance.clearScene();
        SourceUnitDestructionVfx.resetBindings();
        dev.capsulearena.vfx.ArenaSwordLightRuntime.clearAll();
        ArenaBattleHudRenderer.closeDynamicResources();
        ArenaTargetReticleRenderer.clear();
        dev.capsulearena.client.hud.ArenaUnitHealthRenderer.clear();
        dev.capsulearena.client.hud.ArenaHitWordRenderer.clear();
    }

    /**
     * Per-tick client logic for camera management and key suppression.
     * Camera is forced to third-person while piloting; Q/E click queues are drained
     * so vanilla drop/inventory actions do not conflict with mech dash controls.
     */
    public static void onClientTick(ClientTickEvent.Post event) {
        SourceReactionClientRuntime.tick();
        dev.capsulearena.client.hud.ArenaPersonaHudRenderer.tick();
        ArenaRuntimeTests.runClientTick();
        dev.capsulearena.client.camera.ArenaCameraController.tick();

        Minecraft mc = Minecraft.getInstance();
        dev.capsulearena.client.hud.ArenaRoomClient.tick();
        while (ROOM_KEY.consumeClick()) if(mc.screen==null && mc.player!=null && mc.level!=null)
            dev.capsulearena.client.hud.ArenaRoomClient.open();
        while (HANGAR_KEY.consumeClick()) if (mc.screen==null && mc.player!=null && mc.level!=null)
            mc.setScreen(new dev.capsulearena.client.hud.ArenaHangarScreen());
        UnitEntity currentPilotOwner = mc.player != null
                && mc.player.getVehicle() instanceof UnitEntity g ? g : null;
        boolean directHandoff = pilotInputOwner != null && currentPilotOwner != null;
        boolean pilotChanged = synchronizePilotInputOwner(mc.player, currentPilotOwner);
        if (pilotChanged && currentPilotOwner == null) ArenaBattleHudRenderer.releasePilotMap();
        dev.capsulearena.client.hud.ArenaScopeOverlayRenderer.tick(currentPilotOwner);
        ArenaTagClient.tick();
        ArenaGridClient.tick();
        if (mc.player == null) return;

        boolean piloting = mc.player.getVehicle() instanceof UnitEntity;

        if (piloting) {
            UnitEntity machine = (UnitEntity) mc.player.getVehicle();
            CameraType current = mc.options.getCameraType();
            if (savedCameraType == null) savedCameraType = current;
            if (current != CameraType.THIRD_PERSON_BACK) {
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            }

            while (TRANSFORM_KEY.consumeClick()) {
                // original client 006D7260 gates the local physical edge before request
                // dispatch. Server readiness can advance during packet latency;
                // it must not retroactively admit a locally premature R press.
                if (!machine.isSourceTransformInputReady()) {
                    rejectedLocalTransformInputs++;
                    CapsuleArena.LOGGER.info("[Arena input] local transform R rejected unit={} ready={} action={}",
                            machine.getUnitId(), machine.getSourceTransformLocalReadyTicks(),
                            machine.getTransformAnimationAction());
                    continue;
                }
                CapsuleArena.LOGGER.info("[Arena input] consumed transform R KeyMapping; sending server request");
                PacketDistributor.sendToServer(new TransformRequestPayload());
            }
            boolean itemShortcutHeld = ITEM_SHORTCUT_KEY.isDown();
            if (itemShortcutHeld && !lastItemShortcutHeld) {
                if (Boolean.getBoolean(ArenaRuntimeTests.ENABLED_PROP))
                    CapsuleArena.LOGGER.info("[Arena item shortcut client] entity={} tick={} selected={} weaponSlot={} state={} actionTicks={} item={} remain={} sequence={}",
                            machine.getId(), machine.tickCount, mc.player.getInventory().selected,
                            machine.getWeaponSlot(), machine.getSyncedAttackFsmState(),
                            machine.getSourceCombatItemActionTicks(), machine.getSourceCombatItemId(),
                            machine.getSourceCombatItemRemain(), machine.getSourceCombatItemUseSequence());
                PacketDistributor.sendToServer(new CombatItemUsePayload());
            }
            lastItemShortcutHeld = itemShortcutHeld;
            if (itemShortcutHeld) mc.player.setSprinting(false);
            boolean autoLockHeld = mc.screen == null && mc.options.keyUse.isDown();
            // 0x690E70 retargets a held lock only from an attached game
            // controller (DI8DEVCLASS_GAMECTRL, DIJ actions 5-8). Keyboard and
            // mouse never send a direction; movement keys keep the target.
            if (pilotChanged || autoLockHeld != lastAutoLockHeld) {
                PacketDistributor.sendToServer(new PilotAutoLockPayload(
                        machine.getId(), autoLockHeld, PilotAutoLockPayload.Direction.NONE));
                lastAutoLockHeld = autoLockHeld;
            }
            boolean guardHeld = explicitGuardForTest;
            boolean sniperHeld = SNIPER_SCOPE_KEY.isDown();
            boolean sampledPress = sampledPrimaryPress == machine;
            boolean latePress = ((dev.capsulearena.mixin.PilotKeyMappingClicks) mc.options.keyAttack)
                    .capsulearena$getQueuedClickCount() > 0;
            // The source front-camera branch clears the pending ordinary attack input.
            boolean primaryAimSuppressed = dev.capsulearena.client.camera.ArenaCameraController.suppressesPrimaryAim(machine);
            boolean primaryAttackHeld = !primaryAimSuppressed && mc.options.keyAttack.isDown() && (sampledPress || !latePress);
            boolean primaryAttackPressed = !primaryAimSuppressed && (sampledPress || primaryAttackHeld && !lastPrimaryAttackHeld);
            int currentHotbar = mc.player.getInventory().selected;
            if (pilotChanged) {
                lastPilotHotbarSlot = currentHotbar;
            } else if (currentHotbar != lastPilotHotbarSlot) {
                int previousHotbar = lastPilotHotbarSlot;
                lastPilotHotbarSlot = currentHotbar;
                machine.requestClientMcaRelease(currentHotbar);
                if (currentHotbar == 0 && previousHotbar > 0) {
                    dev.capsulearena.client.renderer.UnitMeshRenderer.predictLocalSwap01(machine, previousHotbar);
                }
            }
            if (primaryAttackHeld && !machine.isSourceKnockdownAttackBlocked())
                dev.capsulearena.client.renderer.UnitMeshRenderer.predictScopedFire(machine);
            int primaryAttackSlot = dev.capsulearena.combat.SourceWeaponSelection.pilotInputSlot(
                    mc.player.getInventory().selected, machine.getWeaponSlot(), machine.getSyncedAttackFsmState());
            machine.setOriginalCombatControlInputs(
                    guardHeld, sniperHeld, primaryAttackHeld, primaryAttackSlot);
            machine.onClientCombatButtonBoostDemotion(
                    primaryAttackSlot, primaryAttackPressed, primaryAttackHeld, primaryAimSuppressed);
            // The renderer resolves the literal 0011.gdt node against the live
            // ANI pose.  Send a relative offset so the server can apply it to
            // the current entity position when the projectile release frame arrives.
            var muzzleSnapshot = MechVfx.getWeaponSnapshot(machine, primaryAttackSlot);
            var muzzleOffset = muzzleSnapshot != null
                    ? new net.minecraft.world.phys.Vec3(
                    muzzleSnapshot.x(), muzzleSnapshot.y(), muzzleSnapshot.z())
                    : net.minecraft.world.phys.Vec3.ZERO;
            boolean combatControlChanged = guardHeld != lastGuardHeld || sniperHeld != lastSniperHeld
                    || primaryAttackPressed
                    || primaryAttackHeld != lastPrimaryAttackHeld
                    || primaryAttackSlot != lastPrimaryAttackSlot;
            // The native release callback obtains the current render-camera ray,
            // not a parallel ray translated to the muzzle. Refresh during windup
            // and after button release too, since OBS can release a later shot.
            Camera aimCamera = mc.gameRenderer.getMainCamera();
            boolean hasCameraRay = !primaryAimSuppressed && aimCamera.isInitialized() && aimCamera.getEntity() == mc.player;
            var cameraPosition = aimCamera.getPosition();
            var cameraDirection = aimCamera.getLookVector();
            if (primaryAttackPressed && hasCameraRay && !guardHeld && !sniperHeld) {
                machine.predictLocalMeleeStart(mc.player, primaryAttackSlot, autoLockHeld,
                        cameraPosition, new net.minecraft.world.phys.Vec3(cameraDirection));
            }
            if (!guardHeld && !sniperHeld) {
                machine.tickClientCombatFeelPrediction(primaryAttackPressed, primaryAttackHeld, primaryAttackSlot);
                if (primaryAttackPressed && machine.getLocalMeleeStart() == null) {
                    dev.capsulearena.client.renderer.UnitMeshRenderer.predictLocalPrimaryAttack(
                            machine, primaryAttackSlot);
                } else if (!primaryAttackHeld && lastPrimaryAttackHeld && !primaryAimSuppressed) {
                    dev.capsulearena.client.renderer.UnitMeshRenderer.predictLocalChargeRelease(
                            machine, primaryAttackSlot);
                }
            }
            // Actual render-camera axes, including pitch/roll. Never reconstruct
            // a custom Funnel spread plane from its actor or from forward alone.
            var cameraRight = new org.joml.Vector3f(1,0,0).rotate(aimCamera.rotation());
            var cameraUp = new org.joml.Vector3f(0,1,0).rotate(aimCamera.rotation());
            boolean cameraMoved = !hasCameraRay || machine.getId() != lastCombatControlEntityId
                    || Math.abs(cameraPosition.x - lastSentCamPosX) > 0.01
                    || Math.abs(cameraPosition.y - lastSentCamPosY) > 0.01
                    || Math.abs(cameraPosition.z - lastSentCamPosZ) > 0.01
                    || (cameraDirection.x() * lastSentCamDirX + cameraDirection.y() * lastSentCamDirY
                    + cameraDirection.z() * lastSentCamDirZ) < 0.9999f;
            boolean activeCombatAim = machine.getSyncedAttackFsmState() != dev.capsulearena.combat.AttackState.IDLE
                    || sniperHeld || guardHeld || autoLockHeld || muzzleSnapshot != null;
            if (pilotChanged || hasCameraRay || combatControlChanged || primaryAttackHeld) {
                boolean transmitCombatControl = pilotChanged || combatControlChanged || primaryAttackHeld
                        || activeCombatAim || cameraMoved || (machine.tickCount - lastCombatControlSyncTick >= 20);
                if (transmitCombatControl) {
                    // Vanilla processes hotbar keys after its usual carried-item
                    // sync. Flush through the same sender before the fire frame.
                    if (mc.gameMode != null) {
                        ((dev.capsulearena.mixin.CarriedItemSynchronizer) mc.gameMode).capsulearena$flushCarriedItem();
                    }
                    PacketDistributor.sendToServer(
                            new CombatControlInputPayload(
                                    guardHeld, sniperHeld,
                                    primaryAttackHeld, primaryAttackPressed,
                                    primaryAttackSlot,
                                    muzzleSnapshot != null,
                                    machine.getId(),machine.getUnitId(),machine.getSourceHardpointAmmoIdentity(primaryAttackSlot),
                                    (float) muzzleOffset.x, (float) muzzleOffset.y,
                                    (float) muzzleOffset.z,
                                    hasCameraRay,
                                    cameraPosition.x, cameraPosition.y, cameraPosition.z,
                                    cameraDirection.x(), cameraDirection.y(), cameraDirection.z(),
                                    mc.gameRenderer.getDepthFar(),
                                    muzzleSnapshot != null && muzzleSnapshot.hasDirection(),
                                    muzzleSnapshot != null ? (float)muzzleSnapshot.dx() : 0,
                                    muzzleSnapshot != null ? (float)muzzleSnapshot.dy() : 0,
                                    muzzleSnapshot != null ? (float)muzzleSnapshot.dz() : 0,
                                    muzzleSnapshot != null && muzzleSnapshot.hasSecondary(),
                                    muzzleSnapshot != null ? (float)muzzleSnapshot.ux() : 0,
                                    muzzleSnapshot != null ? (float)muzzleSnapshot.uy() : 0,
                                    muzzleSnapshot != null ? (float)muzzleSnapshot.uz() : 0,
                                    MechVfx.getWeaponMembers(machine,primaryAttackSlot),hasCameraRay,
                                    cameraRight.x(),cameraRight.y(),cameraRight.z(),cameraUp.x(),cameraUp.y(),cameraUp.z(),MechVfx.hasFreshWeaponSamples(machine)));
                    lastCombatControlSyncTick = machine.tickCount;
                    lastCombatControlEntityId = machine.getId();
                    if (hasCameraRay) {
                        lastSentCamPosX = cameraPosition.x;
                        lastSentCamPosY = cameraPosition.y;
                        lastSentCamPosZ = cameraPosition.z;
                        lastSentCamDirX = cameraDirection.x();
                        lastSentCamDirY = cameraDirection.y();
                        lastSentCamDirZ = cameraDirection.z();
                    }
                    lastGuardHeld = guardHeld;
                    lastSniperHeld = sniperHeld;
                    lastPrimaryAttackHeld = primaryAttackHeld;
                    lastPrimaryAttackSlot = primaryAttackSlot;
                }
            }
            dev.capsulearena.client.camera.ArenaSniperKeyInput.flush(machine);
            if (pilotChanged) pendingPilotInputSnapshot = new PilotInputSnapshot(machine.getId(),
                    pilotInputEpoch, directHandoff, 0,
                    primaryAttackHeld, primaryAttackPressed, primaryAttackSlot, guardHeld);
            var movementFrame = machine.getCompletedClientMovementFrame();
            if (movementFrame == null) return;
            var movementInput = movementFrame.movement();
            var firstMovementInput = movementFrame.firstMovement();
            boolean diveHeld = movementFrame.diveHeld();
            var jumpGaugeFrame=movementFrame.jumpGauge();
            if (pilotChanged || lastJumpGaugeFrame == null || movementInput.jumpEdge || movementInput.jump != lastJumpHeld
                    || movementInput.boost != lastBoostHeld
                    || firstMovementInput.dash != lastDashHeld
                    || diveHeld != lastDiveHeld
                    || movementInput.dashDirection != lastMovementDirection
                    || firstMovementInput.dashDirection != movementInput.dashDirection
                    || !jumpGaugeFrame.sameCommand(lastJumpGaugeFrame)||movementFrame.jumpDisplay().available()
                    ||lastJumpDisplayAvailable) {
                var movementPayload=new MovementControlInputPayload(
                        movementInput.jump, movementInput.jumpEdge, movementInput.boost,
                        firstMovementInput.dash, diveHeld, movementInput.dashDirection,
                        firstMovementInput.dashDirection,jumpGaugeFrame,movementFrame.jumpDisplay());
                PacketDistributor.sendToServer(movementPayload);
                if(Boolean.getBoolean(ArenaRuntimeTests.ENABLED_PROP))
                    lastMovementInputEmission=new MovementInputEmission(machine.getId(),machine.getUUID(),movementFrame.entityTick(),
                            movementFrame.gameTick(),machine.getClientSourceDiveLatched(),movementPayload);
                lastJumpHeld = movementInput.jump;
                lastBoostHeld = movementInput.boost;
                lastDashHeld = firstMovementInput.dash;
                lastDiveHeld = diveHeld;
                lastMovementDirection = movementInput.dashDirection;
                lastJumpGaugeFrame=jumpGaugeFrame;
                lastJumpDisplayAvailable=movementFrame.jumpDisplay().available();
            }
            if (pendingPilotInputSnapshot != null) {
                var first=pendingPilotInputSnapshot;
                lastPilotInputSnapshot = new PilotInputSnapshot(machine.getId(),
                        first.epoch(), first.directHandoff(), movementInput.dashDirection,
                        first.primaryHeld(), first.primaryPressed(), first.weaponSlot(), first.guardHeld());
                pendingPilotInputSnapshot=null;
            }
        } else {
            dev.capsulearena.client.camera.ArenaSniperKeyInput.clearPending();
            if (savedCameraType != null) {
                mc.options.setCameraType(savedCameraType);
                savedCameraType = null;
            }
            resetPilotInputHistory();
            dev.capsulearena.client.input.SourcePilotKeyTransitions.clear();
        }
    }

    public static void onComputeFov(net.neoforged.neoforge.client.event.ViewportEvent.ComputeFov event) {
        if (dev.capsulearena.client.camera.ArenaCameraController.active()) {
            event.setFOV(Math.toDegrees(dev.capsulearena.client.camera.ArenaCameraController.fov((float)event.getPartialTick())));
        }
    }

    public static void onMovementInput(net.neoforged.neoforge.client.event.MovementInputUpdateEvent event) {
        if (event.getEntity().getVehicle() instanceof UnitEntity) {
            // Preserve raw Left Shift in SNIPER_SCOPE_KEY, but do not let the
            // same physical key become vanilla sneak/dismount/descent input.
            event.getInput().shiftKeyDown = DISMOUNT_KEY.isDown();
        }
    }

    /** Must run before Minecraft.handleKeybinds, not after vanilla consumes Q/E/middle. */
    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft mc=Minecraft.getInstance();
        sampledPrimaryPress = null;
        if (mc.player==null || !(mc.player.getVehicle() instanceof UnitEntity machine)) return;
        // Sample the edge before vanilla drains clicks and read the slot after
        // vanilla processes hotbar keys. Late clicks belong to the next pass.
        if (mc.screen == null) {
            while (mc.options.keyAttack.consumeClick()) sampledPrimaryPress = machine;
        }
        while(mc.options.keyDrop.consumeClick()) suppressedDropClicks++;
        while(mc.options.keyInventory.consumeClick()) suppressedInventoryClicks++;
        while(mc.options.keyPickItem.consumeClick()) {}
        while(FRONT_VIEW_KEY.consumeClick()) {}
    }

    public static void onInteractionInput(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc=Minecraft.getInstance();
        if (mc.player==null || !(mc.player.getVehicle() instanceof UnitEntity)) return;
        // Held fire and auto-lock are sent separately. Vanilla mining, placing,
        // item interaction and creative picking must not also execute.
        event.setSwingHand(false);event.setCanceled(true);cancelledVanillaInteractions++;
    }
}
