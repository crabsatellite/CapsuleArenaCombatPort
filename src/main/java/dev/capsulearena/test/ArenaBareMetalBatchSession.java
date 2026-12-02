package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.ArenaSniperKeyInput;
import dev.capsulearena.client.hud.ArenaTargetReticleRenderer;
import dev.capsulearena.client.hud.ArenaWeaponCursorRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.vfx.ArenaEffectManager;
import dev.capsulearena.vfx.ArenaSwordLightRuntime;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** One loaded-world queue for the expensive actual-client regression lane. */
public final class ArenaBareMetalBatchSession {
    public static String requestedScenarios() { return REQUESTED_SPEC; }
    public static final String HARNESS_RECEIPT = (ContentIdentity.researchPrefix()+"status/client-session-harness.json");
    private static final String CLEANUP_SENTINEL = "runtime_batch_cleanup";
    private static final String REQUESTED_SPEC = System.getProperty(
            ArenaScenarioTests.SCENARIOS_PROP, "").trim();
    private static final List<String> REQUESTED = parseRequested(REQUESTED_SPEC);
    private static final String SESSION_ID = sessionId();
    private static final Instant STARTED = Instant.now();
    private static final List<Result> RESULTS = new ArrayList<>();
    private static final List<JsonArray> SCENARIO_ARTIFACTS = new ArrayList<>();
    /** Watches the client for a freeze while a scenario runs. */
    private static final ClientStallObserver SCENARIO_STALLS = new ClientStallObserver();
    /** Failed attempts the client was frozen through; each scenario of the queue repeats once. */
    private static final List<JsonObject> FROZEN_ATTEMPTS = new ArrayList<>();
    private static boolean repeatPending;

    private static int scenarioIndex;
    private static int scenarioTicks;
    private static int totalFailures;
    private static int cleanupFailures;
    private static long scenarioStartedAtTick;
    private static boolean scenarioStarted;
    private static Integer finishingScenarioFailures;
    private static boolean sessionAborted;
    private static CompletableFuture<Integer> resetFuture;
    private static int resetWaitTicks;
    private static boolean resetResourcesCleared;
    private static boolean initialCleanupCompleted;
    private static boolean initialCleanupPassed;
    private static String initialCleanupFailure = "";
    private static volatile List<Integer> removedFixtureIds = List.of();

    private ArenaBareMetalBatchSession() {}

    public static boolean requested() {
        return !REQUESTED.isEmpty();
    }

    /** @return null while the queue is running, otherwise its failure count. */
    public static Integer tick() {
        if (sessionAborted) return finish();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) {
            return null;
        }
        if (resetFuture != null) {
            return tickReset(minecraft);
        }
        if (!initialCleanupCompleted) {
            // The saved test world can load a mounted actor and produce cues
            // before case one. Single-case runs require the same removal/render
            // fence as later cases, not a special path with a dirty baseline.
            System.setProperty(ArenaScenarioTests.SCENARIOS_PROP, CLEANUP_SENTINEL);
            dev.capsulearena.util.ArenaTestFlags.setActiveScenarios(CLEANUP_SENTINEL);
            beginReset(minecraft);
            return null;
        }
        if (scenarioIndex >= REQUESTED.size()) {
            return finish();
        }

        String scenario = REQUESTED.get(scenarioIndex);
        if (!scenarioStarted) {
            scenarioStarted = true;
            scenarioTicks = 0;
            scenarioStartedAtTick = minecraft.level.getGameTime();
            SCENARIO_STALLS.reset(scenarioStartedAtTick);
            System.setProperty(ArenaScenarioTests.SCENARIOS_PROP, scenario);
            dev.capsulearena.util.ArenaTestFlags.setActiveScenarios(scenario);
            prepareReusableRunner(scenario);
            CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async scenario={}", scenario);
        }
        scenarioTicks++;
        SCENARIO_STALLS.observe(minecraft.level.getGameTime());
        Integer failures;
        try {
            if(finishingScenarioFailures!=null)failures=finishingScenarioFailures;
            else
            failures = tickScenario(scenario);
        } catch (Throwable throwable) {
            CapsuleArena.LOGGER.error("[ArenaBareMetalBatchSession] scenario crashed: {}",
                    scenario, throwable);
            failures = 1;
        }
        int timeout = ArenaBareMetalSniperMatrixTest.SCENARIO.equals(scenario)
                || ArenaBareMetalTransformCorpusTest.SCENARIO.equals(scenario)
                || ArenaTransformWindowCorpusTest.SCENARIO.equals(scenario)
                ? 30_000 : 8_000;
        if (ArenaFocusedWeaponClientTest.SCENARIO.equals(scenario)) timeout = ArenaFocusedWeaponClientTest.timeoutTicks();
        if (failures == null && scenarioTicks > timeout) {
            CapsuleArena.LOGGER.error(
                    "[ArenaBareMetalBatchSession] scenario timed out: {} ticks={}",
                    scenario, scenarioTicks);
            failures = ArenaFocusedWeaponClientTest.SCENARIO.equals(scenario)
                    ? ArenaFocusedWeaponClientTest.finishOnTimeout() : 1;
        }
        if (failures == null) {
            return null;
        }

        finishingScenarioFailures=failures;
        Integer archiveFailures=ArenaActorPacketClientTrace.finish(failures);
        if(archiveFailures==null)return null; // poll the drain; never join render-thread IO
        failures += archiveFailures;
        if(ArenaRangedLuaClientTest.handles(scenario)){
            Integer luaArchiveFailures=ArenaRangedLuaClientTest.drainFrames();
            if(luaArchiveFailures==null)return null;
            failures+=luaArchiveFailures;
        }
        finishingScenarioFailures=null;
        int ordinal = scenarioIndex;
        if (failures > 0 && SCENARIO_STALLS.stalled()
                && FROZEN_ATTEMPTS.stream().noneMatch(attempt -> attempt.get("ordinal").getAsInt() == ordinal)) {
            // A frozen client draws and samples nothing, so its checks could not be judged:
            // run the scenario once more. The attempt is reported, never dropped silently.
            JsonObject attempt = new JsonObject();
            attempt.addProperty("ordinal", ordinal);
            attempt.addProperty("id", scenario);
            attempt.addProperty("failureCount", failures);
            attempt.addProperty("startedAtTick", scenarioStartedAtTick);
            attempt.addProperty("finishedAtTick", minecraft.level.getGameTime());
            FROZEN_ATTEMPTS.add(attempt);
            repeatPending = true;
            CapsuleArena.LOGGER.warn(
                    "[ArenaRuntimeTests] async repeat scenario={} failures={} reason=client-froze-during-scenario",
                    scenario, failures);
            System.setProperty(ArenaScenarioTests.SCENARIOS_PROP, CLEANUP_SENTINEL);
            dev.capsulearena.util.ArenaTestFlags.setActiveScenarios(CLEANUP_SENTINEL);
            beginReset(minecraft);
            return null;
        }
        totalFailures += failures;
        RESULTS.add(new Result(scenario, failures == 0, failures,
                scenarioStartedAtTick, minecraft.level.getGameTime(), false, "", -1, -1));
        // Freeze producer artifacts before a subsequent reset reuses its
        // static collector. Queue ordinal preserves repeated scenario ids.
        SCENARIO_ARTIFACTS.add(collectScenarioArtifacts(RESULTS.getLast()));
        System.setProperty(ArenaScenarioTests.SCENARIOS_PROP, CLEANUP_SENTINEL);
        dev.capsulearena.util.ArenaTestFlags.setActiveScenarios(CLEANUP_SENTINEL);
        beginReset(minecraft);
        return null;
    }

    private static Integer tickReset(Minecraft minecraft) {
        resetWaitTicks++;
        if (!resetFuture.isDone()) {
            if (resetWaitTicks > 200) {
                completeReset(false, "server reset did not complete within 200 client ticks");
            }
            return null;
        }
        if (resetFuture.isCompletedExceptionally()) {
            try {
                resetFuture.join();
            } catch (Throwable throwable) {
                completeReset(false, "server reset failed: " + throwable.getMessage());
            }
            return null;
        }
        if (resetWaitTicks < 8) {
            return null;
        }
        if (!resetResourcesCleared) {
            String removalLeak = clientRemovalLeak(minecraft);
            if (!removalLeak.isEmpty()) {
                if (resetWaitTicks >= 80) completeReset(false, removalLeak);
                return null;
            }
            // Still-renderable actors retain their exact prepared resources.
            // Observe normal entity/model retirement before clearing scene
            // leftovers; the global reset must not conceal an owner leak.
            clearRetiredSceneResources();
            resetResourcesCleared = true;
        }
        String leak = cleanupLeak(minecraft);
        if (!leak.isEmpty() && resetWaitTicks < 80) {
            return null;
        }
        if (leak.isEmpty()) {
            // The old mounted entity can render between beginReset and the
            // server removal packet. Clear renderer-owned state again only
            // after the client removal fence, before admitting the next case.
            ArenaTargetReticleRenderer.clear();
            ArenaWeaponCursorRenderer.clear();
            if (ArenaTargetReticleRenderer.soundRequests() != 0
                    || ArenaTargetReticleRenderer.lastDraw() != null
                    || ArenaWeaponCursorRenderer.lastDraw() != null)
                leak = "client retained cursor state after entity-removal fence";
        }
        completeReset(leak.isEmpty(), leak);
        return scenarioIndex >= REQUESTED.size() ? finish() : null;
    }

    private static void beginReset(Minecraft minecraft) {
        ArenaRuntimeTests.clearPrimaryAttackInput();
        ArenaActorPacketClientTrace.cleanup();
        ArenaCombatParityClientTest.cleanup();
        ArenaWave0146ClientScenario.cleanup();
        ArenaWave0147ClientScenario.cleanup();
        ArenaWave0148ClientScenario.cleanup();
        ArenaWave0149ClientScenario.cleanup();
        ArenaWave0150ClientScenario.cleanup();
        ArenaWave0151ClientScenario.cleanup();
        ArenaWave0152ClientScenario.cleanup();
        ArenaWave0153ClientScenario.cleanup();
        ArenaWave0154ClientScenario.cleanup();
        ArenaPerfBenchmarkClientTest.cleanup();
        ArenaFloorAnchorClientTest.cleanup();
        ArenaDownedAttackClientTest.cleanup();
        ArenaScopedDeliveryClientTest.cleanup();
        ArenaScopeOverlayClientTest.cleanup();
        ArenaMeleeTrackingAdmissionClientTest.cleanup();
        ArenaFlightViewClientTest.cleanup();
        ArenaCombinedBoostGaugeClientTest.cleanup();
        ArenaReleasedBoostJumpClientTest.cleanup();
        ArenaOrdinaryJumpMovementClientTest.cleanup();
        ArenaContactStatusPresentationClientTest.cleanup();
        ArenaChainPullClientTest.cleanup();
        ArenaRangedInitClientTest.cleanup();
        ArenaSwordLightVisibilityClientTest.cleanup();
        ArenaSwordLightAdmissionClientTest.cleanup();
        ArenaAssetReloadClientTest.cleanup();
        ArenaModelFrameClockClientTest.cleanup();
        ArenaOpacityIndexClientTest.cleanup();
        ArenaNaturalKoTransformClientTest.cleanup();
        ArenaSameAniMeleeClientTest.cleanup();
        ArenaModelNormalClientTest.cleanup();
        ArenaRangedLayerBoundaryClientTest.cleanup();
        ArenaJumpHoldClientTest.cleanup();
        ArenaAttackJumpHoldClientTest.cleanup();
        ArenaAttackJumpGroundReturnClientTest.cleanup();
        ArenaReactionJumpClientTest.cleanup();
        ArenaGroundFallClientTest.cleanup();
        ArenaAttackJumpAirLockClientTest.cleanup();
        ArenaGroundPressGateClientTest.cleanup();
        ArenaSpecialHurtHoverClientTest.cleanup();
        ArenaFlightTerrainClientTest.cleanup();
        ArenaScopeFallJumpClockClientTest.cleanup();
        ArenaChargePresentationClientTest.cleanup();
        ArenaReleasedJumpClientTest.cleanup();
        ArenaJumpRepressClientTest.cleanup();
        ArenaSideThrustClientTest.cleanup();
        ArenaBoostGaugeClientTest.cleanup();
        ArenaLocomotionClockClientTest.cleanup();
        ArenaActorObsClockClientTest.cleanup();
        ArenaSkillMaterialClientTest.cleanup();
        ArenaSkillAttachmentClientTest.cleanup();
        ArenaSkillFlashClientTest.cleanup();
        ArenaWorldSamplerClientTest.cleanup();
        ArenaParticleColourClientTest.cleanup();
        ArenaTextureReadinessClientTest.cleanup();
        ArenaSharedSound2DClientTest.cleanup();
        ArenaSoundLoadTransactionClientTest.cleanup();
        ArenaFormServiceClientTest.cleanup();
        ArenaItemReactionOpacityClientTest.cleanup();
        ArenaStealthActivationClientTest.cleanup();
        // Includes failure paths: close only the scenario-owned screen and restore its display options.
        ArenaSourceUiClientTest.cleanup();
        ArenaHangarClientTest.cleanup();
        ArenaCreativeMechPlacementClientTest.cleanup();
        ArenaScalarItemClientTest.cleanup();
        ArenaRoomClientTest.cleanup();
        ArenaTagClientTest.cleanup();
        ArenaTagHudClientTest.cleanup();
        ArenaGridClientTest.cleanup();
        ArenaGridHudClientTest.cleanup();
        ArenaLeaderClientTest.cleanup();
        ArenaLeaderMarkerClientTest.cleanup();
        ArenaUnitHealthClientTest.cleanup();
        ArenaWorldCombatClientTest.cleanup();
        ArenaDestructionClientTest.cleanup();
        ArenaDeliveryClientTest.cleanup();
        ArenaContactAudioClientTest.cleanup();
        ArenaMeleeTimingClientTrace.cleanup();
        ArenaMediaSoundLifecycleClientTest.cleanup();
        ArenaType1AutoFormClientTest.cleanup();
        ArenaReactionTransformClientTest.cleanup();
        ArenaCinematicFinalClientTest.cleanup();
        ArenaGlobalLightClientTest.cleanup();
        ArenaRushPulseClientTest.cleanup();
        ArenaCreateFangClientTest.cleanup();
        ArenaFangLifecycleClientTest.cleanup();
        ArenaFunnelLifecycleClientTest.cleanup();
        ArenaRangedMultiClientTest.cleanup();
        ArenaSpreadBeamClientTest.cleanup();
        ArenaBareMetalHitReactionTest.cleanup();
        ArenaUnitDeathAudioClientTest.cleanup();
        ArenaCombatItemAudioClientTest.cleanup();
        ArenaParkedAnimationClientTest.cleanup();
        ArenaCinematicSelectionClientTest.cleanup();
        dev.capsulearena.client.camera.ArenaSpecialCameraController.resetSceneEffectsForTests();
        dev.capsulearena.client.render.SourceCinematicTargetEffects.clearForTests();
        ArenaModelFadeClientTest.cleanup();
        ArenaModelPlayRateClientTest.cleanup();
        ArenaActionTimingClientTest.cleanup();
        ArenaPrimaryBurstClientTest.cleanup();
        ArenaAttackMembersClientTest.cleanup();
        ArenaRangedLuaClientTest.cleanup();
        ArenaItemActionTimingClientTest.cleanup();
        ArenaReactionJournalClientTest.cleanup();
        ArenaWeaponContactClientTest.cleanup();
        releaseInputs(minecraft);
        ArenaSingleShotClientChecks.end();
        ArenaHitWordMapClientTest.cleanup();
        dev.capsulearena.client.hud.ArenaHitWordRenderer.clear();
        dev.capsulearena.client.hud.ArenaUnitHealthRenderer.clear();
        ArenaTargetReticleRenderer.clear();
        ArenaWeaponCursorRenderer.clear();
        ArenaSniperKeyInput.clearPending();
        ArenaMouseInputController.reset();

        UUID playerId = minecraft.player.getUUID();
        resetFuture = new CompletableFuture<>();
        resetWaitTicks = 0;
        resetResourcesCleared = false;
        minecraft.getSingleplayerServer().execute(() -> {
            try {
                var player = minecraft.getSingleplayerServer()
                        .getPlayerList().getPlayer(playerId);
                if (player == null) {
                    throw new IllegalStateException("integrated-server player unavailable");
                }
                Path worldPath = minecraft.getSingleplayerServer().getWorldPath(
                        net.minecraft.world.level.storage.LevelResource.ROOT).toAbsolutePath().normalize();
                if (!worldPath.getFileName().toString().equals(ArenaRuntimeTests.AUTO_WORLD_NAME))
                    throw new IllegalStateException("refusing fixture reset outside the dedicated test world: " + worldPath);
                ArenaRushPulseClientTest.restoreOwnedPlayerMode(player);
                ArenaBareMetalBeamContinuityTest.restoreOwnedPlayerMode(player);
                ArenaBareMetalHitReactionTest.restoreProtectionOwnedState(player);
                player.stopRiding();
                dev.capsulearena.battle.SourceRoomService.forget(player);
                dev.capsulearena.battle.CreativeHangarService.release(playerId);
                var level = player.serverLevel();
                ArenaFunnelLifecycleClientTest.restoreOwnedTerrain(level);
                removedFixtureIds = ArenaTestFixtures.discardOwned(level);
                for (Entity entity : level.getAllEntities()) {
                    if (entity instanceof UnitEntity || entity instanceof ArenaProjectileEntity)
                        throw new IllegalStateException("unowned combat entity preserved; refusing ambiguous arena: " + entity.getUUID());
                }
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        var pos = new net.minecraft.core.BlockPos(x, 63, z);
                        if (level.getBlockState(pos).is(Blocks.STONE)) {
                            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                        }
                    }
                }
                level.setDayTime(6000L);
                level.getGameRules().getRule(GameRules.RULE_DAYLIGHT)
                        .set(true, level.getServer());
                level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE)
                        .set(true, level.getServer());
                level.setWeatherParameters(0, 0, false, false);
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        0, 0);
                player.connection.teleport(0.0, y, 0.0, 0.0f, 0.0f);
                player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                player.setHealth(player.getMaxHealth());
                // Before creating the next actor, both ends must agree on the
                // source melee slot. Otherwise a saved rifle selection can
                // acquire/play a cue during fixture loading before key 1 arrives.
                player.getInventory().selected = 0;
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(0));
                player.clearFire();
                player.fallDistance = 0.0f;
                resetFuture.complete(removedFixtureIds.size());
            } catch (Throwable throwable) {
                resetFuture.completeExceptionally(throwable);
            }
        });
    }

    private static String clientRemovalLeak(Minecraft minecraft) {
        String modeLeak=ArenaRushPulseClientTest.playerModeCleanupLeak(minecraft);
        if(!modeLeak.isEmpty())return modeLeak;
        modeLeak=ArenaBareMetalBeamContinuityTest.playerModeCleanupLeak(minecraft);
        if(!modeLeak.isEmpty())return modeLeak;
        modeLeak=ArenaBareMetalHitReactionTest.protectionModeCleanupLeak(minecraft);
        if(!modeLeak.isEmpty())return modeLeak;
        if (minecraft.player.getVehicle() != null) return "client player remained mounted";
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (removedFixtureIds.contains(entity.getId()))
                return "client retained scenario entity " + entity.getId() + " type=" + entity.getType();
        }
        if(dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.size()!=0)return "client retained actual live unit model owners after entity removal";
        if(dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.pendingRetirements()!=0)return "client retained failed live model retirements";
        if(dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.cleanupFailures()!=0)return "client observed live model retirement failures";
        for (int entityId : removedFixtureIds) {
            if (MechVfx.preparedResourceTableCount(entityId) != 0)
                return "client retained prepared Common resource tables for removed entity " + entityId;
        }
        // Check native retirement, not a globally cleared substitute for it.
        if (dev.capsulearena.client.audio.SourceObsSoundInstance.trackedResourceCount() != 0)
            return "client retained OBS sound resource aliases after entity-removal fence";
        if (dev.capsulearena.client.audio.SourceObsSoundInstance.playingResourceVoiceCount() != 0)
            return "client retained a live native sample tail after resource removal";
        if (dev.capsulearena.client.audio.SourceUnitAudio.bankCount() != 0)
            return "client retained unit-owned source sound banks";
        if(dev.capsulearena.client.SourceReactionClientRuntime.trackedActorCount()!=0)
            return "client retained reaction journal actor/cursor after entity removal";
        return "";
    }

    private static void clearRetiredSceneResources() {
        ArenaObsSoundResourceClientTest.cleanup();
        ArenaSoundAdmissionClientTest.cleanup();
        ArenaSameAssetFormSoundClientTest.cleanup();
        dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance.clearScene();
        dev.capsulearena.client.audio.SourceUnitAudio.clearAll();
        dev.capsulearena.client.audio.SourceCombatItemAudio.clearAll();
        ArenaEffectManager.getInstance().resetTestRuntimeInstances();
        dev.capsulearena.client.SourceUnitDestructionVfx.resetBindings();
        ArenaSwordLightRuntime.clearAll();
        MechVfx.clearAllTestCaches();
    }

    private static String cleanupLeak(Minecraft minecraft) {
        String removalLeak = clientRemovalLeak(minecraft);
        if (!removalLeak.isEmpty()) return removalLeak;
        if(ArenaNaturalKoTransformClientTest.cleanupIncomplete())return "natural KO form observer/archive drain remains";
        if(ArenaBareMetalHitReactionTest.protectionCleanupIncomplete())return "downed admission fixture restore remains";
        if(ArenaMeleeTimingClientTrace.cleanupIncomplete())return "melee timing archive still owns accepted images";
        if(ArenaFormServiceClientTest.cleanupIncomplete())return "form-service owned player/entity cleanup incomplete";
        if(ArenaItemReactionOpacityClientTest.cleanupIncomplete())return "item reaction owned entity cleanup incomplete";
        if(ArenaStealthActivationClientTest.cleanupIncomplete())return "stealth activation owned entity cleanup incomplete";
        if(ArenaSoundLoadTransactionClientTest.cleanupIncomplete())
            return "source2D load test still owns unreclaimed audio/cache state";
        if(dev.capsulearena.client.render.SourceCinematicVictimReactions.ownedCount()!=0)
            return "client retained captured0C pose owners after scenario reset";
        if (minecraft.player.getVehicle() != null) {
            return "client player remained mounted";
        }
        if (minecraft.player.getInventory().selected != 0) return "client retained a selected weapon/item slot";
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (removedFixtureIds.contains(entity.getId())) {
                return "client retained scenario entity " + entity.getId()
                        + " type=" + entity.getType();
            }
        }
        // Native type6 has independent ownership/lifetime and outlives its
        // projectile. Only the explicit scenario reset may retire these owned
        // objects, after the client entity-removal fence (not during combat).
        dev.capsulearena.client.render.SourceTerrainDecalRuntime.clearOwned(removedFixtureIds);
        if(dev.capsulearena.client.render.SourceTerrainDecalRuntime.active().stream().anyMatch(d->
                removedFixtureIds.contains(d.ownerId())||removedFixtureIds.contains(d.producerId()))
                ||dev.capsulearena.client.render.SourceTerrainDecalRuntime.lastDraws().stream().anyMatch(d->
                removedFixtureIds.contains(d.decal().ownerId())||removedFixtureIds.contains(d.decal().producerId())))
            return "client retained scenario-owned independent type6 decals/draw metadata";
        // This dedicated client/world rejects unowned combat actors. Observe
        // actual entity-removal cleanup, do not clear sound aliases to pass it.
        if (dev.capsulearena.client.audio.SourceObsSoundInstance.trackedResourceCount() != 0) {
            return "client retained OBS sound resource aliases after entity-removal fence";
        }
        if (dev.capsulearena.client.audio.SourceObsSoundInstance.playingResourceVoiceCount() != 0) {
            return "client retained a live native sample tail after resource removal";
        }
        if (dev.capsulearena.client.audio.SourceUnitAudio.bankCount() != 0) return "client retained unit-owned source sound banks";
        if (dev.capsulearena.client.audio.SourceCombatItemAudio.allocationCount() != 0) return "client retained scene by-filename source sounds";
        if(dev.capsulearena.client.ActorContactPresentation.retainedKeys()!=0)return "client retained MC actor contact presentation identity";
        if(dev.capsulearena.client.SourceReactionClientRuntime.trackedActorCount()!=0)return "client retained reaction journal actor/cursor after entity removal";
        if(dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.size()!=0)return "client retained actual live unit model owners after entity removal";
        if(dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.pendingRetirements()!=0)return "client retained failed live model retirements";
        if(dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.cleanupFailures()!=0)return "client observed live model retirement failures";
        if (ArenaEffectManager.getInstance().activeEffectCount() != 0
                || ArenaEffectManager.getInstance().totalParticleCount() != 0) {
            return "client retained effects or particles";
        }
        if (minecraft.options.keyAttack.isDown() || minecraft.options.keyUse.isDown()
                || minecraft.options.keyUp.isDown() || minecraft.options.keyDown.isDown()
                || minecraft.options.keyLeft.isDown() || minecraft.options.keyRight.isDown()
                || minecraft.options.keyJump.isDown() || ClientSetup.TRANSFORM_KEY.isDown()
                || ClientSetup.SNIPER_SCOPE_KEY.isDown() || ClientSetup.DIVE_KEY.isDown()
                || ClientSetup.ITEM_SHORTCUT_KEY.isDown()
                || ClientSetup.TAG_KEY.isDown()
                || ClientSetup.CAMERA_UP_KEY.isDown() || ClientSetup.CAMERA_DOWN_KEY.isDown()
                || ClientSetup.CAMERA_LEFT_KEY.isDown() || ClientSetup.CAMERA_RIGHT_KEY.isDown()) {
            return "client retained a held gameplay key";
        }
        if(dev.capsulearena.client.ArenaTagClient.view()!=null || dev.capsulearena.client.ArenaTagClient.modal())return "client retained a Tag view or modal key latch";
        return "";
    }

    private static void completeReset(boolean passed, String failure) {
        if (!initialCleanupCompleted) {
            initialCleanupCompleted = true;
            initialCleanupPassed = passed;
            initialCleanupFailure = failure;
            if (!passed) { cleanupFailures++; totalFailures++; sessionAborted = true; }
            CapsuleArena.LOGGER.info("[ArenaBareMetalBatchSession] initial cleanup passed={} failure={}",
                    passed, failure.isEmpty() ? "none" : failure);
            resetFuture = null;
            resetWaitTicks = 0;
            return;
        }
        if (repeatPending) {
            repeatPending = false;
            JsonObject attempt = FROZEN_ATTEMPTS.getLast();
            attempt.addProperty("cleanupPassed", passed);
            attempt.addProperty("cleanupFailure", failure);
            if (!passed) {
                cleanupFailures++;
                totalFailures++;
                sessionAborted = true;
            }
            CapsuleArena.LOGGER.info("[ArenaRuntimeTests] async repeat cleanup scenario={} cleanupPassed={} cleanupFailure={}",
                    attempt.get("id").getAsString(), passed, failure.isEmpty() ? "none" : failure);
            resetFuture = null;
            resetWaitTicks = 0;
            scenarioStarted = false;
            return;
        }
        int last = RESULTS.size() - 1;
        Result result = RESULTS.get(last);
        RESULTS.set(last, new Result(result.scenario(), result.passed(),
                result.failureCount(), result.startedAtTick(), result.finishedAtTick(),
                passed, failure, dev.capsulearena.client.audio.SourceObsSoundInstance.trackedResourceCount(),
                dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.size()));
        if (!passed) {
            cleanupFailures++;
            totalFailures++;
            sessionAborted = true;
        }
        CapsuleArena.LOGGER.info(
                "[ArenaRuntimeTests] async result scenario={} failures={} cleanupPassed={} cleanupFailure={}",
                result.scenario(), result.failureCount(), passed,
                failure.isEmpty() ? "none" : failure);
        resetFuture = null;
        resetWaitTicks = 0;
        scenarioStarted = false;
        scenarioIndex++;
    }

    private static void releaseInputs(Minecraft minecraft) {
        ArenaRuntimeTests.releasePrimaryAttack();
        KeyMapping.releaseAll();
        minecraft.options.keyAttack.setDown(false);
        minecraft.options.keyUse.setDown(false);
        dev.capsulearena.client.ClientSetup.setExplicitGuardForTest(false);
        minecraft.options.keyUp.setDown(false);
        minecraft.options.keyDown.setDown(false);
        minecraft.options.keyLeft.setDown(false);
        minecraft.options.keyRight.setDown(false);
        minecraft.options.keyJump.setDown(false);
        ClientSetup.TRANSFORM_KEY.setDown(false);
        ClientSetup.SNIPER_SCOPE_KEY.setDown(false);
        ClientSetup.DISMOUNT_KEY.setDown(false);
        ClientSetup.DIVE_KEY.setDown(false);
        ClientSetup.ITEM_SHORTCUT_KEY.setDown(false);
        ClientSetup.ROOM_KEY.setDown(false);
        ClientSetup.TAG_KEY.setDown(false);
        dev.capsulearena.client.ArenaTagClient.reset();
    }

    private static void prepareReusableRunner(String scenario) {
        if(ArenaReactionJournalClientTest.handles(scenario))ArenaReactionJournalClientTest.resetForBatch(scenario);
        if(ArenaCombatParityClientTest.handles(scenario))ArenaCombatParityClientTest.resetForBatch(scenario);
        if(ArenaWave0146ClientScenario.handles(scenario))ArenaWave0146ClientScenario.resetForBatch(scenario);
        if(ArenaWave0147ClientScenario.handles(scenario))ArenaWave0147ClientScenario.resetForBatch(scenario);
        if(ArenaWave0148ClientScenario.handles(scenario))ArenaWave0148ClientScenario.resetForBatch(scenario);
        if(ArenaWave0149ClientScenario.handles(scenario))ArenaWave0149ClientScenario.resetForBatch(scenario);
        if(ArenaWave0150ClientScenario.handles(scenario))ArenaWave0150ClientScenario.resetForBatch(scenario);
        if(ArenaWave0151ClientScenario.handles(scenario))ArenaWave0151ClientScenario.resetForBatch(scenario);
        if(ArenaWave0152ClientScenario.handles(scenario))ArenaWave0152ClientScenario.resetForBatch(scenario);
        if(ArenaWave0153ClientScenario.handles(scenario))ArenaWave0153ClientScenario.resetForBatch(scenario);
        if(ArenaWave0154ClientScenario.handles(scenario))ArenaWave0154ClientScenario.resetForBatch(scenario);
        if(ArenaPerfBenchmarkClientTest.handles(scenario))ArenaPerfBenchmarkClientTest.resetForBatch(scenario);
        ArenaActorPacketClientTrace.begin(scenario);
        if(scenario.equals(ArenaFloorAnchorClientTest.SCENARIO))ArenaFloorAnchorClientTest.resetForBatch();
        if(scenario.equals(ArenaCreativeMechPlacementClientTest.SCENARIO))ArenaCreativeMechPlacementClientTest.resetForBatch();
        if(ArenaRangedInitClientTest.handles(scenario))ArenaRangedInitClientTest.resetForScenario(scenario);
        if(scenario.equals(ArenaSwordLightVisibilityClientTest.SCENARIO))ArenaSwordLightVisibilityClientTest.resetForBatch();
        if(ArenaSwordLightAdmissionClientTest.handles(scenario))ArenaSwordLightAdmissionClientTest.resetForBatch();
        if(scenario.equals(ArenaAssetReloadClientTest.SCENARIO))ArenaAssetReloadClientTest.resetForBatch();
        if(ArenaSameAniMeleeClientTest.handles(scenario))ArenaSameAniMeleeClientTest.resetForBatch();
        if(ArenaModelNormalClientTest.handles(scenario))ArenaModelNormalClientTest.resetForBatch();
        if(ArenaRangedLayerBoundaryClientTest.handles(scenario))ArenaRangedLayerBoundaryClientTest.resetForBatch(scenario);
        if(scenario.equals(ArenaJumpHoldClientTest.SCENARIO))ArenaJumpHoldClientTest.resetForBatch();
        if(scenario.equals(ArenaAttackJumpHoldClientTest.SCENARIO))ArenaAttackJumpHoldClientTest.resetForBatch();
        if(scenario.equals(ArenaAttackJumpGroundReturnClientTest.SCENARIO))ArenaAttackJumpGroundReturnClientTest.resetForBatch();
        if(scenario.equals(ArenaReactionJumpClientTest.SCENARIO))ArenaReactionJumpClientTest.resetForBatch();
        if(scenario.equals(ArenaGroundFallClientTest.SCENARIO))ArenaGroundFallClientTest.resetForBatch();
        if(scenario.equals(ArenaAttackJumpAirLockClientTest.SCENARIO))ArenaAttackJumpAirLockClientTest.resetForBatch();
        if(scenario.equals(ArenaGroundPressGateClientTest.SCENARIO))ArenaGroundPressGateClientTest.resetForBatch();
        if(scenario.equals(ArenaSpecialHurtHoverClientTest.SCENARIO))ArenaSpecialHurtHoverClientTest.resetForBatch();
        if(scenario.equals(ArenaFlightTerrainClientTest.SCENARIO))ArenaFlightTerrainClientTest.resetForBatch();
        if(scenario.equals(ArenaScopeFallJumpClockClientTest.SCENARIO))ArenaScopeFallJumpClockClientTest.resetForBatch();
        if(scenario.equals(ArenaChargePresentationClientTest.SCENARIO))ArenaChargePresentationClientTest.resetForBatch();
        if(ArenaReleasedJumpClientTest.handles(scenario))ArenaReleasedJumpClientTest.resetForBatch(scenario);
        if(ArenaJumpRepressClientTest.handles(scenario))ArenaJumpRepressClientTest.resetForBatch(scenario);
        if(scenario.equals(ArenaSideThrustClientTest.SCENARIO))ArenaSideThrustClientTest.resetForBatch();
        if(ArenaBoostGaugeClientTest.handles(scenario))ArenaBoostGaugeClientTest.resetForBatch(scenario);
        if(scenario.equals(ArenaLocomotionClockClientTest.SCENARIO))ArenaLocomotionClockClientTest.resetForBatch();
        if(ArenaActorObsClockClientTest.handles(scenario))ArenaActorObsClockClientTest.resetForBatch(scenario);
        if(scenario.equals(ArenaSkillMaterialClientTest.SCENARIO))ArenaSkillMaterialClientTest.resetForBatch();
        if(scenario.equals(ArenaSkillAttachmentClientTest.SCENARIO))ArenaSkillAttachmentClientTest.resetForBatch();
        if(scenario.equals(ArenaSkillFlashClientTest.SCENARIO))ArenaSkillFlashClientTest.resetForBatch();
        if(scenario.equals(ArenaWorldSamplerClientTest.SCENARIO))ArenaWorldSamplerClientTest.resetForBatch();
        if(scenario.equals(ArenaParticleColourClientTest.SCENARIO))ArenaParticleColourClientTest.resetForBatch();
        if(scenario.equals(ArenaSharedSound2DClientTest.SCENARIO))ArenaSharedSound2DClientTest.resetForBatch();
        if(scenario.equals(ArenaSoundLoadTransactionClientTest.SCENARIO))ArenaSoundLoadTransactionClientTest.resetForBatch();
        if(ArenaHitWordMapClientTest.handles(scenario))ArenaHitWordMapClientTest.resetForScenario(scenario);
        if(scenario.equals(ArenaWeaponSelectionClientTest.SCENARIO))ArenaWeaponSelectionClientTest.resetForBatch();
        if(scenario.equals(ArenaUnit11063VisibilityClientTest.SCENARIO))ArenaUnit11063VisibilityClientTest.resetForBatch();
        if(scenario.equals(ArenaCreateFangClientTest.SCENARIO))ArenaCreateFangClientTest.resetForBatch();
        if(scenario.equals(ArenaRangedMultiClientTest.SCENARIO))ArenaRangedMultiClientTest.resetForBatch();
        if (dev.capsulearena.showcase.ArenaShowcaseDirector.handles(scenario)) { dev.capsulearena.showcase.ArenaShowcaseDirector.reset(scenario); return; }
        if(scenario.equals(ArenaFunnelReadyClientTest.SCENARIO))ArenaFunnelReadyClientTest.resetForBatch();
        if(ArenaFangLifecycleClientTest.handles(scenario))ArenaFangLifecycleClientTest.resetForScenario(scenario);
        if(scenario.equals("runtime_input_remote_melee"))ArenaBareMetalRemoteMeleeTest.resetForBatch();
        if(ArenaSplitLifecycleClientTest.handles(scenario))ArenaSplitLifecycleClientTest.resetForScenario(scenario);
        if(scenario.equals(ArenaUnitModelCorpusClientTest.SCENARIO))ArenaUnitModelCorpusClientTest.resetForBatch();
        if(scenario.equals(ArenaBuiltinUnitClientTest.SCENARIO))ArenaBuiltinUnitClientTest.resetForBatch();
        if(scenario.equals(ArenaFocusedWeaponClientTest.SCENARIO))ArenaFocusedWeaponClientTest.resetForBatch();
        if(ArenaNamedMissileClientTest.handles(scenario))ArenaNamedMissileClientTest.resetForScenario(scenario);
        if(scenario.equals(ArenaObsSoundResourceClientTest.SCENARIO))ArenaObsSoundResourceClientTest.resetForBatch();
        if(ArenaContactAudioClientTest.handles(scenario))ArenaContactAudioClientTest.resetForBatch();
        if(scenario.equals(ArenaMediaSoundLifecycleClientTest.SCENARIO))ArenaMediaSoundLifecycleClientTest.resetForBatch();
        if(scenario.equals(ArenaType1AutoFormClientTest.SCENARIO))ArenaType1AutoFormClientTest.resetForBatch();
        if(ArenaFormServiceClientTest.handles(scenario))ArenaFormServiceClientTest.resetForBatch();
        if(ArenaItemReactionOpacityClientTest.handles(scenario))ArenaItemReactionOpacityClientTest.resetForBatch();
        if(ArenaStealthActivationClientTest.SCENARIO.equals(scenario))ArenaStealthActivationClientTest.resetForBatch();
        if(scenario.startsWith("runtime_render_reaction_transform_"))ArenaReactionTransformClientTest.resetForBatch();
        if(ArenaCinematicFinalClientTest.handles(scenario))ArenaCinematicFinalClientTest.resetForBatch(scenario);
        if(scenario.equals(ArenaGlobalLightClientTest.SCENARIO))ArenaGlobalLightClientTest.resetForBatch();
        if(scenario.equals(ArenaBareMetalSpecialTest.FLIGHT_SCENARIO))ArenaBareMetalSpecialTest.resetForBatch();
        if(scenario.equals(ArenaSoundAdmissionClientTest.SCENARIO))ArenaSoundAdmissionClientTest.resetForBatch();
        if(scenario.equals(ArenaUnitDeathAudioClientTest.SCENARIO))ArenaUnitDeathAudioClientTest.resetForBatch();
        if(scenario.equals(ArenaCombatItemAudioClientTest.SCENARIO))ArenaCombatItemAudioClientTest.resetForBatch();
        if(scenario.equals(ArenaSameAssetFormSoundClientTest.SCENARIO))ArenaSameAssetFormSoundClientTest.resetForBatch();
        if(scenario.equals(ArenaParkedAnimationClientTest.SCENARIO))ArenaParkedAnimationClientTest.resetForBatch();
        if(ArenaCinematicSelectionClientTest.handles(scenario))ArenaCinematicSelectionClientTest.resetForScenario(scenario);
        if(scenario.equals(ArenaGlobalInitializationClientTest.SCENARIO))ArenaGlobalInitializationClientTest.resetForBatch();
        if(scenario.equals(ArenaEffectResourceIdentityClientTest.SCENARIO))ArenaEffectResourceIdentityClientTest.resetForBatch();
        if(scenario.equals(ArenaModelFadeClientTest.SCENARIO))ArenaModelFadeClientTest.resetForBatch();
        if(scenario.equals(ArenaModelPlayRateClientTest.SCENARIO))ArenaModelPlayRateClientTest.resetForBatch();
        if(scenario.equals(ArenaActionTimingClientTest.SCENARIO))ArenaActionTimingClientTest.resetForBatch();
        if(scenario.equals(ArenaPrimaryBurstClientTest.SCENARIO))ArenaPrimaryBurstClientTest.resetForBatch();
        if(scenario.equals(ArenaAttackMembersClientTest.SCENARIO))ArenaAttackMembersClientTest.resetForBatch();
        if(ArenaRangedLuaClientTest.handles(scenario))ArenaRangedLuaClientTest.resetForScenario(scenario);
        if(scenario.equals(ArenaItemActionTimingClientTest.SCENARIO))ArenaItemActionTimingClientTest.resetForBatch();
        if(ArenaLiveModelOwnerClientTest.handles(scenario))ArenaLiveModelOwnerClientTest.resetForBatch(scenario);
        if(scenario.equals(ArenaModelFrameClockClientTest.SCENARIO))ArenaModelFrameClockClientTest.resetForBatch();
        if(scenario.equals(ArenaOpacityIndexClientTest.SCENARIO))ArenaOpacityIndexClientTest.resetForBatch();
        if(ArenaNaturalKoTransformClientTest.handles(scenario))ArenaNaturalKoTransformClientTest.resetForBatch();
        if(scenario.equals(ArenaScalarItemClientTest.SCENARIO))ArenaScalarItemClientTest.resetForBatch();
        if(ArenaFunnelLifecycleClientTest.handles(scenario))ArenaFunnelLifecycleClientTest.resetForScenario(scenario);
        if(scenario.equals(ArenaUnitSkillMovementClientTest.SCENARIO))ArenaUnitSkillMovementClientTest.resetForBatch();
        if(scenario.equals(ArenaUnitSkillClientTest.SCENARIO))ArenaUnitSkillClientTest.resetForBatch();
        if(ArenaBareMetalHudRenderTest.handles(scenario))ArenaBareMetalHudRenderTest.resetForBatch();
        if (scenario.equals(ArenaMinimapClientTest.SCENARIO)) ArenaMinimapClientTest.resetForBatch();
        if (scenario.equals(ArenaMeleeAcquisitionClientTest.SCENARIO)) ArenaMeleeAcquisitionClientTest.resetForBatch();
        if (scenario.equals(ArenaLockLifetimeClientTest.SCENARIO)) ArenaLockLifetimeClientTest.resetForBatch();
        if (scenario.equals(ArenaMeleeCameraFacingClientTest.SCENARIO)) ArenaMeleeCameraFacingClientTest.resetForBatch();
        if (scenario.equals(ArenaMeleeTrackingAdmissionClientTest.SCENARIO)) ArenaMeleeTrackingAdmissionClientTest.resetForBatch();
        if (scenario.equals(ArenaSpecialMeleeApproachClientTest.SCENARIO)) ArenaSpecialMeleeApproachClientTest.resetForBatch();
        if (scenario.equals(ArenaTurningRunClientTest.SCENARIO)) ArenaTurningRunClientTest.resetForBatch();
        if (ArenaFlightViewClientTest.handles(scenario)) ArenaFlightViewClientTest.resetForBatch(scenario);
        if (scenario.equals(ArenaCombinedBoostGaugeClientTest.SCENARIO)) ArenaCombinedBoostGaugeClientTest.resetForBatch();
        if (scenario.equals(ArenaReleasedBoostJumpClientTest.SCENARIO)) ArenaReleasedBoostJumpClientTest.resetForBatch();
        if (scenario.equals(ArenaOrdinaryJumpMovementClientTest.SCENARIO)) ArenaOrdinaryJumpMovementClientTest.resetForBatch();
        if (ArenaCombatInputTimingClientTest.handles(scenario)) ArenaCombatInputTimingClientTest.resetForBatch(scenario);
        if(scenario.equals("runtime_input_transform"))ArenaBareMetalTransformTest.resetForBatch();
        if(scenario.equals(ArenaBareMetalTransformCorpusTest.SCENARIO))ArenaBareMetalTransformCorpusTest.resetForBatch();
        if(scenario.equals(ArenaTransformWindowCorpusTest.SCENARIO))ArenaTransformWindowCorpusTest.resetForBatch();
        if (ArenaWorldCombatClientTest.handles(scenario)) ArenaWorldCombatClientTest.resetForScenario(scenario);
        if (ArenaDestructionClientTest.handles(scenario)) ArenaDestructionClientTest.resetForBatch();
        if (ArenaDeliveryClientTest.handles(scenario)) ArenaDeliveryClientTest.resetForScenario(scenario);
        if (ArenaWeaponContactClientTest.handles(scenario)) ArenaWeaponContactClientTest.resetForScenario(scenario);
        if (scenario.equals(ArenaHangarClientTest.SCENARIO)) ArenaHangarClientTest.resetForBatch();
        if (scenario.equals(ArenaHangarClientTest.WORLD_SCENARIO)) ArenaHangarClientTest.resetWorldForBatch();
        if (ArenaRoomClientTest.handles(scenario)) ArenaRoomClientTest.resetForBatch();
        if (scenario.equals(ArenaTagClientTest.SCENARIO)) ArenaTagClientTest.resetForBatch();
        if (scenario.equals(ArenaTagHudClientTest.SCENARIO)) ArenaTagHudClientTest.resetForBatch();
        if (scenario.equals(ArenaGridClientTest.SCENARIO)) ArenaGridClientTest.resetForBatch();
        if (scenario.equals(ArenaGridHudClientTest.SCENARIO)) ArenaGridHudClientTest.resetForBatch();
        if (scenario.equals(ArenaLeaderClientTest.SCENARIO)) ArenaLeaderClientTest.resetForBatch();
        if (scenario.equals(ArenaLeaderMarkerClientTest.SCENARIO)) ArenaLeaderMarkerClientTest.resetForBatch();
        if (scenario.equals(ArenaUnitHealthClientTest.SCENARIO)) ArenaUnitHealthClientTest.resetForBatch();
        if (scenario.equals(ArenaSourceUiClientTest.SCENARIO)) ArenaSourceUiClientTest.resetForBatch();
        if (scenario.equals(ArenaBareMetalPilotInputTest.SCENARIO)) ArenaBareMetalPilotInputTest.resetForBatch();
        if (scenario.equals(ArenaDownedAttackClientTest.SCENARIO)) ArenaDownedAttackClientTest.resetForBatch();
        if (scenario.equals(ArenaScopedDeliveryClientTest.SCENARIO)) ArenaScopedDeliveryClientTest.resetForBatch();
        if (scenario.equals(ArenaScopeOverlayClientTest.SCENARIO)) ArenaScopeOverlayClientTest.resetForBatch();
        if (scenario.equals(ArenaContactStatusPresentationClientTest.SCENARIO)) ArenaContactStatusPresentationClientTest.resetForBatch();
        if (scenario.equals(ArenaMapWeaponOriginClientTest.SCENARIO)) ArenaMapWeaponOriginClientTest.resetForBatch();
        if (scenario.equals(ArenaUnitStanceClientTest.SCENARIO)) ArenaUnitStanceClientTest.resetForBatch();
        if (scenario.equals(ArenaChainPullClientTest.SCENARIO) || scenario.equals(ArenaChainPullClientTest.RIDER_SCENARIO))
            ArenaChainPullClientTest.resetForBatch(scenario);
        if (scenario.equals(ArenaWaterRunClientTest.SCENARIO)) ArenaWaterRunClientTest.resetForBatch();
        if (scenario.equals(ArenaStopCellClientTest.SCENARIO)) ArenaStopCellClientTest.resetForBatch();
        if (scenario.equals(ArenaSpreadBeamClientTest.SCENARIO)) ArenaSpreadBeamClientTest.resetForBatch();
        if (scenario.equals(ArenaWaterSurfaceClientTest.SURFACE) || scenario.equals(ArenaWaterSurfaceClientTest.SPLASH))
            ArenaWaterSurfaceClientTest.resetForBatch(scenario);
        if (scenario.equals("runtime_input_melee_tracking") || scenario.equals(ArenaBareMetalMeleeTrackingTest.SHEATH_SCENARIO)||ArenaMeleeTimingClientTrace.handles(scenario))
            ArenaBareMetalMeleeTrackingTest.resetForScenario(scenario);
        if(scenario.equals("runtime_input_mouse") || scenario.equals(ArenaBareMetalMouseTest.KEYBOARD_SCENARIO))
            ArenaBareMetalMouseTest.resetForScenario(scenario);
        if (scenario.equals("runtime_input_cardinal")
                || scenario.equals(ArenaBareMetalMovementTest.STEERING_SCENARIO)
                || scenario.equals(ArenaBareMetalMovementTest.SUBSTEPS_SCENARIO)
                || scenario.equals(ArenaBareMetalMovementTest.ITEM_SPLIT_SCENARIO)
                || scenario.equals(ArenaBareMetalMovementTest.ITEM_SHORTCUT_SCENARIO))
            ArenaBareMetalMovementTest.resetForScenario(scenario);
        ArenaBareMetalCursorFeedbackCapture.resetForScenario();
        if(scenario.equals("runtime_input_input_lifecycle"))
            ArenaBareMetalInputLifecycleTest.resetForBatch();
        if (scenario.equals(ArenaBareMetalWeaponNodesTest.SCENARIO))
            ArenaBareMetalWeaponNodesTest.resetForBatch();
        if (scenario.equals(ArenaBareMetalFunnelTest.SCENARIO))
            ArenaBareMetalFunnelTest.resetForBatch();
        if (scenario.equals(ArenaActiveActorClientChecks.STOLEN_SCENARIO))
            ArenaActiveActorClientChecks.resetStolenOnly();
        if (scenario.equals(ArenaActiveActorClientChecks.RETARGET_SCENARIO))
            ArenaActiveActorClientChecks.resetRetargetOnly();
        if (scenario.equals(ArenaActiveActorClientChecks.OBJECT_SCENARIO))
            ArenaActiveActorClientChecks.resetObjectOnly();
        if (scenario.equals(ArenaActiveActorClientChecks.POST_HIT_SCENARIO))
            ArenaActiveActorClientChecks.resetPostHitOnly();
        if (scenario.equals(ArenaActiveActorClientChecks.NORMAL_FAKE_SCENARIO))
            ArenaActiveActorClientChecks.resetNormalFakeOnly();
        if (scenario.equals("runtime_input_lock_on"))
            ArenaBareMetalLockOnTest.resetForBatch();
        if (scenario.equals(ArenaBareMetalFakeFunnelAudioTest.SCENARIO))
            ArenaBareMetalFakeFunnelAudioTest.resetForBatch();
        if (scenario.equals("runtime_input_advanced_projectiles"))
            ArenaBareMetalAdvancedProjectileTest.resetForBatch();
        if (scenario.equals("runtime_input_physical_projectile")
                || scenario.equals("runtime_input_custom_attack")) {
            ArenaBareMetalPhysicalProjectileTest.resetForBatch();
        }
        if (scenario.equals("runtime_render_mesh_particle")
                || scenario.equals("runtime_render_recovered_mesh_particle")
                || scenario.equals(ArenaBareMetalMeshParticleTest.CORPUS_SCENARIO)
                || scenario.equals(ArenaBareMetalMeshParticleTest.HEADER_SCENARIO)) {
            ArenaBareMetalMeshParticleTest.resetForBatch();
        }
        if(scenario.equals(ArenaBareMetalSpecialTargetCameraTest.SCENARIO))
            ArenaBareMetalSpecialTargetCameraTest.resetForBatch();
        if(scenario.equals(ArenaBareMetalCurrentCinematicsTest.SCENARIO))
            ArenaBareMetalCurrentCinematicsTest.resetForBatch();
        if(scenario.equals("runtime_input_hit_reaction")||scenario.equals(ArenaBareMetalHitReactionTest.RECOVERY_SCENARIO)||scenario.equals(ArenaBareMetalHitReactionTest.REACTION_SCENARIO)||scenario.equals(ArenaBareMetalHitReactionTest.DISCRETE_SCENARIO)||scenario.equals(ArenaBareMetalHitReactionTest.TAIL_STRAFE_SCENARIO)||scenario.equals(ArenaBareMetalHitReactionTest.PROTECTION_SCENARIO))
            ArenaBareMetalHitReactionTest.resetForBatch();
        if(scenario.equals(ArenaBareMetalEffectOpacityTest.SCENARIO))
            ArenaBareMetalEffectOpacityTest.resetForBatch();
        if(scenario.equals(ArenaBareMetalBoostVfxFramebufferTest.SCENARIO))
            ArenaBareMetalBoostVfxFramebufferTest.resetForBatch();
        if(scenario.equals(ArenaBareMetalWeaponStatusFeatureTest.SCENARIO))
            ArenaBareMetalWeaponStatusFeatureTest.resetForBatch();
        if(ArenaBareMetalWeaponActionMotionTest.handles(scenario))
            ArenaBareMetalWeaponActionMotionTest.resetForBatch();
        if(scenario.equals(ArenaTextureReadinessClientTest.SCENARIO))ArenaTextureReadinessClientTest.resetForBatch();
        if(ArenaRushPulseClientTest.handles(scenario))ArenaRushPulseClientTest.resetForBatch();
        if(scenario.equals(ArenaBareMetalSwordLightConstructionTest.SCENARIO))
            ArenaBareMetalSwordLightConstructionTest.resetForBatch();
        if(scenario.equals(ArenaBareMetalEffectClockTest.SCENARIO))
            ArenaBareMetalEffectClockTest.resetForBatch();
        if(scenario.equals(ArenaBareMetalEffectParentTest.SCENARIO))
            ArenaBareMetalEffectParentTest.resetForBatch();
        if(scenario.equals(ArenaBareMetalEffectDetachTest.SCENARIO))
            ArenaBareMetalEffectDetachTest.resetForBatch();
        if(scenario.equals(ArenaTerrainDecalClientTest.SCENARIO))
            ArenaTerrainDecalClientTest.resetForBatch();
    }

    private static Integer tickScenario(String scenario) {
        if(ArenaReactionJournalClientTest.handles(scenario))return ArenaReactionJournalClientTest.tick();
        if(ArenaCombatParityClientTest.handles(scenario))return ArenaCombatParityClientTest.tick();
        if(ArenaWave0146ClientScenario.handles(scenario))return ArenaWave0146ClientScenario.tick();
        if(ArenaWave0147ClientScenario.handles(scenario))return ArenaWave0147ClientScenario.tick();
        if(ArenaWave0148ClientScenario.handles(scenario))return ArenaWave0148ClientScenario.tick();
        if(ArenaWave0149ClientScenario.handles(scenario))return ArenaWave0149ClientScenario.tick();
        if(ArenaWave0150ClientScenario.handles(scenario))return ArenaWave0150ClientScenario.tick();
        if(ArenaWave0151ClientScenario.handles(scenario))return ArenaWave0151ClientScenario.tick();
        if(ArenaWave0152ClientScenario.handles(scenario))return ArenaWave0152ClientScenario.tick();
        if(ArenaWave0153ClientScenario.handles(scenario))return ArenaWave0153ClientScenario.tick();
        if(ArenaWave0154ClientScenario.handles(scenario))return ArenaWave0154ClientScenario.tick();
        if(ArenaPerfBenchmarkClientTest.handles(scenario))return ArenaPerfBenchmarkClientTest.tick();
        if (ArenaDestructionClientTest.handles(scenario)) return ArenaDestructionClientTest.tick();
        if (dev.capsulearena.showcase.ArenaShowcaseDirector.handles(scenario)) return dev.capsulearena.showcase.ArenaShowcaseDirector.tick(scenario);
        if (ArenaDeliveryClientTest.handles(scenario)) return ArenaDeliveryClientTest.tick();
        if (ArenaRangedInitClientTest.handles(scenario)) return ArenaRangedInitClientTest.tick();
        if (scenario.equals(ArenaSwordLightVisibilityClientTest.SCENARIO)) return ArenaSwordLightVisibilityClientTest.tick();
        if (ArenaSwordLightAdmissionClientTest.handles(scenario)) return ArenaSwordLightAdmissionClientTest.tick();
        if (scenario.equals(ArenaAssetReloadClientTest.SCENARIO)) return ArenaAssetReloadClientTest.tick();
        if (ArenaSameAniMeleeClientTest.handles(scenario)) return ArenaSameAniMeleeClientTest.tick();
        if (ArenaModelNormalClientTest.handles(scenario)) return ArenaModelNormalClientTest.tick();
        return switch (scenario) {
            case ArenaFloorAnchorClientTest.SCENARIO -> ArenaFloorAnchorClientTest.tick();
            case ArenaCreativeMechPlacementClientTest.SCENARIO -> ArenaCreativeMechPlacementClientTest.tick();
            case ArenaRangedLayerBoundaryClientTest.STATIONARY,ArenaRangedLayerBoundaryClientTest.AIR_BOOST -> ArenaRangedLayerBoundaryClientTest.tick();
            case ArenaJumpHoldClientTest.SCENARIO -> ArenaJumpHoldClientTest.tick();
            case ArenaAttackJumpHoldClientTest.SCENARIO -> ArenaAttackJumpHoldClientTest.tick();
            case ArenaAttackJumpGroundReturnClientTest.SCENARIO -> ArenaAttackJumpGroundReturnClientTest.tick();
            case ArenaReactionJumpClientTest.SCENARIO -> ArenaReactionJumpClientTest.tick();
            case ArenaGroundFallClientTest.SCENARIO -> ArenaGroundFallClientTest.tick();
            case ArenaAttackJumpAirLockClientTest.SCENARIO -> ArenaAttackJumpAirLockClientTest.tick();
            case ArenaGroundPressGateClientTest.SCENARIO -> ArenaGroundPressGateClientTest.tick();
            case ArenaSpecialHurtHoverClientTest.SCENARIO -> ArenaSpecialHurtHoverClientTest.tick();
            case ArenaFlightTerrainClientTest.SCENARIO -> ArenaFlightTerrainClientTest.tick();
            case ArenaScopeFallJumpClockClientTest.SCENARIO -> ArenaScopeFallJumpClockClientTest.tick();
            case ArenaChargePresentationClientTest.SCENARIO -> ArenaChargePresentationClientTest.tick();
            case ArenaJumpRepressClientTest.SCENARIO,ArenaJumpRepressClientTest.GAUGE_SCENARIO, ArenaJumpRepressClientTest.FEE_WAIVER -> ArenaJumpRepressClientTest.tick();
            case ArenaSideThrustClientTest.SCENARIO -> ArenaSideThrustClientTest.tick();
            case ArenaBoostGaugeClientTest.SCENARIO,ArenaBoostGaugeClientTest.STRAIGHT_SCENARIO,ArenaBoostGaugeClientTest.AIR_SCENARIO -> ArenaBoostGaugeClientTest.tick();
            case "runtime_input_released_jump_base","runtime_input_released_jump_alternate","runtime_input_released_jump_exception",
                 "runtime_input_released_jump_dive","runtime_input_released_jump_ship_unknown" -> ArenaReleasedJumpClientTest.tick();
            case ArenaLocomotionClockClientTest.SCENARIO -> ArenaLocomotionClockClientTest.tick();
            case ArenaActorObsClockClientTest.DEFAULT,ArenaActorObsClockClientTest.MISSILE -> ArenaActorObsClockClientTest.tick();
            case ArenaSkillMaterialClientTest.SCENARIO -> ArenaSkillMaterialClientTest.tick();
            case ArenaSkillAttachmentClientTest.SCENARIO -> ArenaSkillAttachmentClientTest.tick();
            case ArenaSkillFlashClientTest.SCENARIO -> ArenaSkillFlashClientTest.tick();
            case ArenaWorldSamplerClientTest.SCENARIO -> ArenaWorldSamplerClientTest.tick();
            case ArenaParticleColourClientTest.SCENARIO -> ArenaParticleColourClientTest.tick();
            case ArenaSharedSound2DClientTest.SCENARIO -> ArenaSharedSound2DClientTest.tick();
            case ArenaSoundLoadTransactionClientTest.SCENARIO -> ArenaSoundLoadTransactionClientTest.tick();
            case ArenaHitWordMapClientTest.SCENARIO,ArenaHitWordMapClientTest.RUSH_SCENARIO,ArenaHitWordMapClientTest.RANGED_SCENARIO -> ArenaHitWordMapClientTest.tick();
            case ArenaWeaponSelectionClientTest.SCENARIO -> ArenaWeaponSelectionClientTest.tick();
            case ArenaUnit11063VisibilityClientTest.SCENARIO -> ArenaUnit11063VisibilityClientTest.tick();
            case ArenaCreateFangClientTest.SCENARIO -> ArenaCreateFangClientTest.tick();
            case ArenaRangedMultiClientTest.SCENARIO -> ArenaRangedMultiClientTest.tick();
            case ArenaWorldCombatClientTest.FIRE, ArenaWorldCombatClientTest.MELEE, ArenaWorldCombatClientTest.AUDIO, ArenaWorldCombatClientTest.SP, ArenaWorldCombatClientTest.SWEEP, ArenaWorldCombatClientTest.MCA -> ArenaWorldCombatClientTest.tick();
            case ArenaWeaponContactClientTest.SCENARIO, ArenaWeaponContactClientTest.CONFUSION_SCENARIO, ArenaWeaponContactClientTest.FAULT_SCENARIO -> ArenaWeaponContactClientTest.tick();
            case "runtime_input_input_lifecycle" -> ArenaBareMetalInputLifecycleTest.tick();
            case "runtime_input_mouse", ArenaBareMetalMouseTest.KEYBOARD_SCENARIO -> ArenaBareMetalMouseTest.tick();
            case "runtime_input_camera" -> ArenaBareMetalCameraTest.tick();
            case ArenaBareMetalSniperMatrixTest.SCENARIO -> ArenaBareMetalSniperMatrixTest.tick();
            case ArenaScopedDeliveryClientTest.SCENARIO -> ArenaScopedDeliveryClientTest.tick();
            case ArenaScopeOverlayClientTest.SCENARIO -> ArenaScopeOverlayClientTest.tick();
            case ArenaContactStatusPresentationClientTest.SCENARIO -> ArenaContactStatusPresentationClientTest.tick();
            case "runtime_input_combat_controls" -> ArenaBareMetalCombatControlTest.tick();
            case ArenaBareMetalPilotInputTest.SCENARIO -> ArenaBareMetalPilotInputTest.tick();
            case ArenaDownedAttackClientTest.SCENARIO -> ArenaDownedAttackClientTest.tick();
            case ArenaMapWeaponOriginClientTest.SCENARIO -> ArenaMapWeaponOriginClientTest.tick();
            case ArenaUnitStanceClientTest.SCENARIO -> ArenaUnitStanceClientTest.tick();
            case ArenaChainPullClientTest.SCENARIO, ArenaChainPullClientTest.RIDER_SCENARIO -> ArenaChainPullClientTest.tick();
            case ArenaWaterRunClientTest.SCENARIO -> ArenaWaterRunClientTest.tick();
            case ArenaWaterSurfaceClientTest.SURFACE, ArenaWaterSurfaceClientTest.SPLASH -> ArenaWaterSurfaceClientTest.tick();
            case ArenaStopCellClientTest.SCENARIO -> ArenaStopCellClientTest.tick();
            case ArenaSpreadBeamClientTest.SCENARIO -> ArenaSpreadBeamClientTest.tick();
            case ArenaBareMetalWeaponStatusFeatureTest.SCENARIO ->
                    ArenaBareMetalWeaponStatusFeatureTest.tick();
            case ArenaBareMetalWeaponActionMotionTest.SCENARIO,ArenaBareMetalWeaponActionMotionTest.UNIT_17026,
                 ArenaBareMetalWeaponActionMotionTest.UNIT_17065,ArenaBareMetalWeaponActionMotionTest.UNIT_17079,
                 ArenaBareMetalWeaponActionMotionTest.UNIT_23003,ArenaBareMetalWeaponActionMotionTest.CANNON,
                 ArenaBareMetalWeaponActionMotionTest.UNIT_15040_DELAY ->
                    ArenaBareMetalWeaponActionMotionTest.tick();
            case ArenaTextureReadinessClientTest.SCENARIO -> ArenaTextureReadinessClientTest.tick();
            case "runtime_input_guard_depletion" -> ArenaBareMetalGuardDepletionTest.tick();
            case "runtime_input_hit_reaction", ArenaBareMetalHitReactionTest.RECOVERY_SCENARIO, ArenaBareMetalHitReactionTest.REACTION_SCENARIO, ArenaBareMetalHitReactionTest.DISCRETE_SCENARIO, ArenaBareMetalHitReactionTest.TAIL_STRAFE_SCENARIO, ArenaBareMetalHitReactionTest.PROTECTION_SCENARIO -> ArenaBareMetalHitReactionTest.tick();
            case "runtime_input_physical_projectile",
                 "runtime_input_custom_attack" -> ArenaBareMetalPhysicalProjectileTest.tick();
            case "runtime_input_homing_missile" -> ArenaBareMetalHomingMissileTest.tick();
            case "runtime_input_advanced_projectiles" -> ArenaBareMetalAdvancedProjectileTest.tick();
            case "runtime_input_lock_on" -> ArenaBareMetalLockOnTest.tick();
            case "runtime_input_funnel" -> ArenaBareMetalFunnelTest.tick();
            case ArenaFunnelLifecycleClientTest.NORMAL -> ArenaActorObsClockClientTest.tick();
            case ArenaFunnelLifecycleClientTest.MULTI,ArenaFunnelLifecycleClientTest.UNIT_11018,ArenaFunnelLifecycleClientTest.UNIT_11087 -> ArenaFunnelLifecycleClientTest.tick();
            case ArenaFunnelLifecycleClientTest.STATIC,ArenaFunnelLifecycleClientTest.STATIC_EMPTY -> ArenaFunnelLifecycleClientTest.tick();
            case ArenaFunnelReadyClientTest.SCENARIO -> ArenaFunnelReadyClientTest.tick();
            case ArenaFangLifecycleClientTest.FIVE,ArenaFangLifecycleClientTest.THREE -> ArenaFangLifecycleClientTest.tick();
            case ArenaSplitLifecycleClientTest.SCENARIO,ArenaSplitLifecycleClientTest.ALTERNATE -> ArenaSplitLifecycleClientTest.tick();
            case ArenaUnitModelCorpusClientTest.SCENARIO -> ArenaUnitModelCorpusClientTest.tick();
            case ArenaBuiltinUnitClientTest.SCENARIO -> ArenaBuiltinUnitClientTest.tick();
            case ArenaFocusedWeaponClientTest.SCENARIO -> ArenaFocusedWeaponClientTest.tick();
            case ArenaNamedMissileClientTest.BOOM,ArenaNamedMissileClientTest.CHAIN,ArenaNamedMissileClientTest.LINEAR,ArenaNamedMissileClientTest.MISS -> ArenaNamedMissileClientTest.tick();
            case ArenaActiveActorClientChecks.STOLEN_SCENARIO -> ArenaActiveActorClientChecks.tick();
            case ArenaActiveActorClientChecks.RETARGET_SCENARIO -> ArenaActiveActorClientChecks.tick();
            case ArenaActiveActorClientChecks.OBJECT_SCENARIO -> ArenaActiveActorClientChecks.tick();
            case ArenaActiveActorClientChecks.POST_HIT_SCENARIO -> ArenaActiveActorClientChecks.tick();
            case ArenaActiveActorClientChecks.NORMAL_FAKE_SCENARIO -> ArenaActiveActorClientChecks.tick();
            case "runtime_input_remote_melee" -> ArenaBareMetalRemoteMeleeTest.tick();
            case "runtime_input_melee_tracking", ArenaBareMetalMeleeTrackingTest.SHEATH_SCENARIO,ArenaMeleeTimingClientTrace.SCENARIO,ArenaMeleeTimingClientTrace.REPEAT -> ArenaBareMetalMeleeTrackingTest.tick();
            case "runtime_input_action_carriers" -> ArenaBareMetalActionCarrierTest.tick();
            case "runtime_input_specials" -> ArenaBareMetalSpecialTest.tick();
            case ArenaBareMetalWeaponNodesTest.SCENARIO -> ArenaBareMetalWeaponNodesTest.tick();
            case ArenaObsSoundResourceClientTest.SCENARIO -> ArenaObsSoundResourceClientTest.tick();
            case ArenaContactAudioClientTest.SCENARIO,ArenaContactAudioClientTest.MATRIX_SCENARIO,ArenaContactAudioClientTest.FIRST_ELIGIBLE_SCENARIO,ArenaContactAudioClientTest.REJECTED_SCENARIO -> ArenaContactAudioClientTest.tick();
            case ArenaMediaSoundLifecycleClientTest.SCENARIO -> ArenaMediaSoundLifecycleClientTest.tick();
            case ArenaType1AutoFormClientTest.SCENARIO -> ArenaType1AutoFormClientTest.tick();
            case ArenaReactionTransformClientTest.HURT,ArenaReactionTransformClientTest.HURT_SPECIAL,ArenaReactionTransformClientTest.FALLING,
                 ArenaReactionTransformClientTest.HELD,ArenaReactionTransformClientTest.GETUP,
                 ArenaReactionTransformClientTest.WATCHDOG_FALLING,ArenaReactionTransformClientTest.WATCHDOG_HELD -> ArenaReactionTransformClientTest.tick();
            case ArenaCinematicFinalClientTest.MELEE,ArenaCinematicFinalClientTest.RANGED -> ArenaCinematicFinalClientTest.tick();
            case ArenaSameAniMeleeClientTest.SCENARIO -> ArenaSameAniMeleeClientTest.tick();
            case ArenaSoundAdmissionClientTest.SCENARIO -> ArenaSoundAdmissionClientTest.tick();
            case ArenaGlobalLightClientTest.SCENARIO -> ArenaGlobalLightClientTest.tick();
            case ArenaBareMetalSpecialTest.FLIGHT_SCENARIO -> ArenaBareMetalSpecialTest.tick();
            case ArenaUnitDeathAudioClientTest.SCENARIO -> ArenaUnitDeathAudioClientTest.tick();
            case ArenaCombatItemAudioClientTest.SCENARIO -> ArenaCombatItemAudioClientTest.tick();
            case ArenaSameAssetFormSoundClientTest.SCENARIO -> ArenaSameAssetFormSoundClientTest.tick();
            case ArenaParkedAnimationClientTest.SCENARIO -> ArenaParkedAnimationClientTest.tick();
            case ArenaCinematicSelectionClientTest.SCENARIO,ArenaCinematicSelectionClientTest.PLAINTEXT_UNIT_11126,ArenaCinematicSelectionClientTest.PLAINTEXT_UNIT_25010,ArenaCinematicSelectionClientTest.SCENE_SCALE,ArenaCinematicSelectionClientTest.SCENE_DIRECTION,ArenaCinematicSelectionClientTest.TARGET_CONTACT,ArenaCinematicSelectionClientTest.CONTACT_AUDIO,ArenaCinematicSelectionClientTest.MISSING_NODES,ArenaCinematicSelectionClientTest.REJECTED_SELECTION,ArenaCinematicSelectionClientTest.FRAMING,ArenaCinematicSelectionClientTest.FRAMING_PITCH,ArenaCinematicSelectionClientTest.TRACE_OVERRIDE,ArenaCinematicSelectionClientTest.CALLBACK -> ArenaCinematicSelectionClientTest.tick();
            case ArenaGlobalInitializationClientTest.SCENARIO -> ArenaGlobalInitializationClientTest.tick();
            case ArenaLiveModelOwnerClientTest.RETRACK,ArenaLiveModelOwnerClientTest.REBUILD -> ArenaLiveModelOwnerClientTest.tick();
            case ArenaModelFrameClockClientTest.SCENARIO -> ArenaModelFrameClockClientTest.tick();
            case ArenaOpacityIndexClientTest.SCENARIO -> ArenaOpacityIndexClientTest.tick();
            case ArenaNaturalKoTransformClientTest.NATURAL,ArenaNaturalKoTransformClientTest.STALL -> ArenaNaturalKoTransformClientTest.tick();
            case ArenaEffectResourceIdentityClientTest.SCENARIO -> ArenaEffectResourceIdentityClientTest.tick();
            case ArenaModelFadeClientTest.SCENARIO -> ArenaModelFadeClientTest.tick();
            case ArenaModelPlayRateClientTest.SCENARIO -> ArenaModelPlayRateClientTest.tick();
            case ArenaActionTimingClientTest.SCENARIO -> ArenaActionTimingClientTest.tick();
            case ArenaPrimaryBurstClientTest.SCENARIO -> ArenaPrimaryBurstClientTest.tick();
            case ArenaAttackMembersClientTest.SCENARIO -> ArenaAttackMembersClientTest.tick();
            case ArenaRangedLuaClientTest.MISSILES,ArenaRangedLuaClientTest.PRIMARY -> ArenaRangedLuaClientTest.tick();
            case ArenaRangedLuaClientTest.CAMERA_LIMITS -> ArenaRangedLuaClientTest.tick();
            case ArenaItemActionTimingClientTest.SCENARIO -> ArenaItemActionTimingClientTest.tick();
            case ArenaScalarItemClientTest.SCENARIO -> ArenaScalarItemClientTest.tick();
            case ArenaBareMetalFakeFunnelAudioTest.SCENARIO ->
                    ArenaBareMetalFakeFunnelAudioTest.tick();
            case ArenaBareMetalSpecialTargetCameraTest.SCENARIO -> ArenaBareMetalSpecialTargetCameraTest.tick();
            case ArenaBareMetalCurrentCinematicsTest.SCENARIO -> ArenaBareMetalCurrentCinematicsTest.tick();
            case "runtime_input_server_rush" -> ArenaBareMetalServerRushTest.tick();
            case ArenaRushPulseClientTest.UNIT_15018,ArenaRushPulseClientTest.UNIT_22055,
                 ArenaRushPulseClientTest.UNIT_17029,ArenaRushPulseClientTest.UNIT_25011 -> ArenaRushPulseClientTest.tick();
            case "runtime_input_cardinal" -> ArenaBareMetalMovementTest.tick();
            case ArenaBareMetalMovementTest.STEERING_SCENARIO -> ArenaBareMetalMovementTest.tick();
            case ArenaBareMetalMovementTest.SUBSTEPS_SCENARIO -> ArenaBareMetalMovementTest.tick();
            case ArenaBareMetalMovementTest.ITEM_SPLIT_SCENARIO -> ArenaBareMetalMovementTest.tick();
            case ArenaBareMetalMovementTest.ITEM_SHORTCUT_SCENARIO -> ArenaBareMetalMovementTest.tick();
            case "runtime_input_transform" -> ArenaBareMetalTransformTest.tick();
            case ArenaBareMetalTransformCorpusTest.SCENARIO -> ArenaBareMetalTransformCorpusTest.tick();
            case ArenaTransformWindowCorpusTest.SCENARIO -> ArenaTransformWindowCorpusTest.tick();
            case "runtime_render_unit10001_beam_no_flicker" -> ArenaBareMetalBeamContinuityTest.tick();
            case ArenaTerrainDecalClientTest.SCENARIO -> ArenaTerrainDecalClientTest.tick();
            case "runtime_render_particle_lifecycle" -> ArenaBareMetalVfxLifecycleTest.tick();
            case ArenaBareMetalTexturedSwordLightTest.SCENARIO -> ArenaBareMetalTexturedSwordLightTest.tick();
            case ArenaBareMetalSwordLightConstructionTest.SCENARIO ->
                    ArenaBareMetalSwordLightConstructionTest.tick();
            case ArenaBareMetalBoostVfxFramebufferTest.SCENARIO -> ArenaBareMetalBoostVfxFramebufferTest.tick();
            case ArenaBareMetalHudRenderTest.SCENARIO, ArenaBareMetalHudRenderTest.SKILLS_SCENARIO -> ArenaBareMetalHudRenderTest.tick();
            case ArenaMinimapClientTest.SCENARIO -> ArenaMinimapClientTest.tick();
            case ArenaMeleeAcquisitionClientTest.SCENARIO -> ArenaMeleeAcquisitionClientTest.tick();
            case ArenaLockLifetimeClientTest.SCENARIO -> ArenaLockLifetimeClientTest.tick();
            case ArenaMeleeCameraFacingClientTest.SCENARIO -> ArenaMeleeCameraFacingClientTest.tick();
            case ArenaMeleeTrackingAdmissionClientTest.SCENARIO -> ArenaMeleeTrackingAdmissionClientTest.tick();
            case ArenaSpecialMeleeApproachClientTest.SCENARIO -> ArenaSpecialMeleeApproachClientTest.tick();
            case ArenaTurningRunClientTest.SCENARIO -> ArenaTurningRunClientTest.tick();
            case ArenaFlightViewClientTest.SCENARIO, ArenaFlightViewClientTest.DESCENT -> ArenaFlightViewClientTest.tick();
            case ArenaCombinedBoostGaugeClientTest.SCENARIO -> ArenaCombinedBoostGaugeClientTest.tick();
            case ArenaReleasedBoostJumpClientTest.SCENARIO -> ArenaReleasedBoostJumpClientTest.tick();
            case ArenaOrdinaryJumpMovementClientTest.SCENARIO -> ArenaOrdinaryJumpMovementClientTest.tick();
            case ArenaCombatInputTimingClientTest.SCENARIO, ArenaCombatInputTimingClientTest.TARGET_LOST,
                    ArenaCombatInputTimingClientTest.MAP_CAMERA, ArenaCombatInputTimingClientTest.RANGED_SPECIAL_CAMERA,
                    ArenaCombatInputTimingClientTest.MAP_BEGIN_CAMERA,
                    ArenaCombatInputTimingClientTest.SCOPE_CAMERA, ArenaCombatInputTimingClientTest.SCOPE_EXIT,
                    ArenaCombatInputTimingClientTest.SCOPE_DENIED -> ArenaCombatInputTimingClientTest.tick();
            case ArenaBareMetalHudRenderTest.SKILL_PROGRESS_SCENARIO -> ArenaBareMetalHudRenderTest.tick();
            case ArenaUnitSkillClientTest.SCENARIO -> ArenaUnitSkillClientTest.tick();
            case ArenaUnitSkillMovementClientTest.SCENARIO -> ArenaUnitSkillMovementClientTest.tick();
            case ArenaSourceUiClientTest.SCENARIO -> ArenaSourceUiClientTest.tick();
            case ArenaHangarClientTest.SCENARIO, ArenaHangarClientTest.WORLD_SCENARIO -> ArenaHangarClientTest.tick();
            case ArenaRoomClientTest.SCENARIO, ArenaRoomClientTest.LEADER_SCENARIO, ArenaRoomClientTest.GRID_SCENARIO, ArenaRoomClientTest.TAG_SCENARIO, ArenaRoomClientTest.PERSONAL_SCENARIO, ArenaRoomClientTest.AI_SCENARIO -> ArenaRoomClientTest.tick();
            case ArenaTagClientTest.SCENARIO -> ArenaTagClientTest.tick();
            case ArenaTagHudClientTest.SCENARIO -> ArenaTagHudClientTest.tick();
            case ArenaGridClientTest.SCENARIO -> ArenaGridClientTest.tick();
            case ArenaGridHudClientTest.SCENARIO -> ArenaGridHudClientTest.tick();
            case ArenaLeaderClientTest.SCENARIO -> ArenaLeaderClientTest.tick();
            case ArenaLeaderMarkerClientTest.SCENARIO -> ArenaLeaderMarkerClientTest.tick();
            case ArenaUnitHealthClientTest.SCENARIO -> ArenaUnitHealthClientTest.tick();
            case ArenaBareMetalParticleWarmupTest.SCENARIO -> ArenaBareMetalParticleWarmupTest.tick();
            case ArenaBareMetalEffectDetachTest.SCENARIO -> ArenaBareMetalEffectDetachTest.tick();
            case ArenaFormServiceClientTest.WORLD,ArenaFormServiceClientTest.CREATIVE -> ArenaFormServiceClientTest.tick();
            case ArenaItemReactionOpacityClientTest.HURT,ArenaItemReactionOpacityClientTest.KNOCKDOWN -> ArenaItemReactionOpacityClientTest.tick();
            case ArenaStealthActivationClientTest.SCENARIO -> ArenaStealthActivationClientTest.tick();
            case ArenaBareMetalEffectOpacityTest.SCENARIO -> ArenaBareMetalEffectOpacityTest.tick();
            case ArenaBareMetalEffectClockTest.SCENARIO ->
                    ArenaBareMetalEffectClockTest.tick();
            case ArenaBareMetalEffectParentTest.SCENARIO ->
                    ArenaBareMetalEffectParentTest.tick();
            case "runtime_render_mesh_particle",
                 "runtime_render_recovered_mesh_particle",
                 ArenaBareMetalMeshParticleTest.CORPUS_SCENARIO,
                 ArenaBareMetalMeshParticleTest.HEADER_SCENARIO -> ArenaBareMetalMeshParticleTest.tick();
            default -> throw new IllegalArgumentException(
                    "scenario is not batch-capable: " + scenario);
        };
    }

    private static JsonArray collectScenarioArtifacts(Result result) {
        JsonArray artifacts = new JsonArray();
        if(ArenaReactionJournalClientTest.handles(result.scenario()))ArenaReactionJournalClientTest.artifacts().forEach(artifacts::add);
        if(ArenaFormServiceClientTest.handles(result.scenario()))ArenaFormServiceClientTest.artifacts().forEach(artifacts::add);
        if(ArenaItemReactionOpacityClientTest.handles(result.scenario()))ArenaItemReactionOpacityClientTest.artifacts().forEach(artifacts::add);
        if(ArenaStealthActivationClientTest.SCENARIO.equals(result.scenario()))ArenaStealthActivationClientTest.artifacts().forEach(artifacts::add);
        ArenaActorPacketClientTrace.artifacts(result.scenario()).forEach(artifacts::add);
        if(result.scenario().equals(ArenaFloorAnchorClientTest.SCENARIO))ArenaFloorAnchorClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaCreativeMechPlacementClientTest.SCENARIO))ArenaCreativeMechPlacementClientTest.artifacts().forEach(artifacts::add);
        if(ArenaRangedInitClientTest.handles(result.scenario()))ArenaRangedInitClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaSwordLightVisibilityClientTest.SCENARIO))ArenaSwordLightVisibilityClientTest.artifacts().forEach(artifacts::add);
        if(ArenaSwordLightAdmissionClientTest.handles(result.scenario()))ArenaSwordLightAdmissionClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaAssetReloadClientTest.SCENARIO))ArenaAssetReloadClientTest.artifacts().forEach(artifacts::add);
        if(ArenaRangedLayerBoundaryClientTest.handles(result.scenario()))ArenaRangedLayerBoundaryClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(result.scenario().equals(ArenaJumpHoldClientTest.SCENARIO))ArenaJumpHoldClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaAttackJumpHoldClientTest.SCENARIO))ArenaAttackJumpHoldClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaAttackJumpGroundReturnClientTest.SCENARIO))ArenaAttackJumpGroundReturnClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaReactionJumpClientTest.SCENARIO))ArenaReactionJumpClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaGroundFallClientTest.SCENARIO))ArenaGroundFallClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaAttackJumpAirLockClientTest.SCENARIO))ArenaAttackJumpAirLockClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaGroundPressGateClientTest.SCENARIO))ArenaGroundPressGateClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaSpecialHurtHoverClientTest.SCENARIO))ArenaSpecialHurtHoverClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaFlightTerrainClientTest.SCENARIO))ArenaFlightTerrainClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaScopeFallJumpClockClientTest.SCENARIO))ArenaScopeFallJumpClockClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaChargePresentationClientTest.SCENARIO))ArenaChargePresentationClientTest.artifacts().forEach(artifacts::add);
        if(ArenaReleasedJumpClientTest.handles(result.scenario()))ArenaReleasedJumpClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(ArenaJumpRepressClientTest.handles(result.scenario()))ArenaJumpRepressClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaSideThrustClientTest.SCENARIO))ArenaSideThrustClientTest.artifacts().forEach(artifacts::add);
        if(ArenaBoostGaugeClientTest.handles(result.scenario()))ArenaBoostGaugeClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaLocomotionClockClientTest.SCENARIO))ArenaLocomotionClockClientTest.artifacts().forEach(artifacts::add);
        if(ArenaActorObsClockClientTest.handles(result.scenario()))ArenaActorObsClockClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(result.scenario().equals(ArenaSkillMaterialClientTest.SCENARIO))ArenaSkillMaterialClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaSkillAttachmentClientTest.SCENARIO))ArenaSkillAttachmentClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaSkillFlashClientTest.SCENARIO))ArenaSkillFlashClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaWorldSamplerClientTest.SCENARIO))ArenaWorldSamplerClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaParticleColourClientTest.SCENARIO))ArenaParticleColourClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaSharedSound2DClientTest.SCENARIO))ArenaSharedSound2DClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaSoundLoadTransactionClientTest.SCENARIO))ArenaSoundLoadTransactionClientTest.artifacts().forEach(artifacts::add);
        if(ArenaHitWordMapClientTest.handles(result.scenario()))ArenaHitWordMapClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(result.scenario().equals(ArenaWeaponSelectionClientTest.SCENARIO))ArenaWeaponSelectionClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaUnit11063VisibilityClientTest.SCENARIO))ArenaUnit11063VisibilityClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaCreateFangClientTest.SCENARIO))ArenaCreateFangClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaRangedMultiClientTest.SCENARIO))ArenaRangedMultiClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaFunnelReadyClientTest.SCENARIO))ArenaFunnelReadyClientTest.artifacts().forEach(artifacts::add);
        if(ArenaFangLifecycleClientTest.handles(result.scenario()))ArenaFangLifecycleClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(ArenaSplitLifecycleClientTest.handles(result.scenario()))ArenaSplitLifecycleClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(result.scenario().equals(ArenaUnitModelCorpusClientTest.SCENARIO))ArenaUnitModelCorpusClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(result.scenario().equals(ArenaBuiltinUnitClientTest.SCENARIO))ArenaBuiltinUnitClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaFocusedWeaponClientTest.SCENARIO))ArenaFocusedWeaponClientTest.artifacts().forEach(artifacts::add);
        if(ArenaNamedMissileClientTest.handles(result.scenario()))ArenaNamedMissileClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(result.scenario().equals(ArenaBareMetalFakeFunnelAudioTest.SCENARIO))ArenaBareMetalFakeFunnelAudioTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaObsSoundResourceClientTest.SCENARIO))ArenaObsSoundResourceClientTest.artifacts().forEach(artifacts::add);
        if(ArenaContactAudioClientTest.handles(result.scenario()))ArenaContactAudioClientTest.artifacts().forEach(artifacts::add);
        if(ArenaMeleeTimingClientTrace.handles(result.scenario()))ArenaMeleeTimingClientTrace.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaMediaSoundLifecycleClientTest.SCENARIO))ArenaMediaSoundLifecycleClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaType1AutoFormClientTest.SCENARIO))ArenaType1AutoFormClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().startsWith("runtime_render_reaction_transform_"))ArenaReactionTransformClientTest.artifacts().forEach(artifacts::add);
        if(ArenaCinematicFinalClientTest.handles(result.scenario()))ArenaCinematicFinalClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(ArenaSameAniMeleeClientTest.handles(result.scenario()))ArenaSameAniMeleeClientTest.artifacts().forEach(artifacts::add);
        if(ArenaModelNormalClientTest.handles(result.scenario()))ArenaModelNormalClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaBareMetalHitReactionTest.RECOVERY_SCENARIO)||result.scenario().equals(ArenaBareMetalHitReactionTest.REACTION_SCENARIO)||result.scenario().equals(ArenaBareMetalHitReactionTest.DISCRETE_SCENARIO)||result.scenario().equals(ArenaBareMetalHitReactionTest.TAIL_STRAFE_SCENARIO)||result.scenario().equals(ArenaBareMetalHitReactionTest.PROTECTION_SCENARIO))ArenaBareMetalHitReactionTest.artifacts().forEach(artifacts::add);
        if(ArenaBareMetalWeaponActionMotionTest.handles(result.scenario()))ArenaBareMetalWeaponActionMotionTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(result.scenario().equals(ArenaTextureReadinessClientTest.SCENARIO))ArenaTextureReadinessClientTest.artifacts().forEach(artifacts::add);
        if(ArenaRushPulseClientTest.handles(result.scenario()))ArenaRushPulseClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(result.scenario().equals(ArenaSoundAdmissionClientTest.SCENARIO))ArenaSoundAdmissionClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaUnitDeathAudioClientTest.SCENARIO))ArenaUnitDeathAudioClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaCombatItemAudioClientTest.SCENARIO))ArenaCombatItemAudioClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaSameAssetFormSoundClientTest.SCENARIO))ArenaSameAssetFormSoundClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaParkedAnimationClientTest.SCENARIO))ArenaParkedAnimationClientTest.artifacts().forEach(artifacts::add);
        if(ArenaCinematicSelectionClientTest.handles(result.scenario()))ArenaCinematicSelectionClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaGlobalLightClientTest.SCENARIO))ArenaGlobalLightClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaBareMetalSpecialTest.FLIGHT_SCENARIO)){
            ArenaBareMetalSpecialTest.artifacts().forEach(artifacts::add);
            ArenaSpecialCameraAdmissionTrace.artifacts(result.scenario()).forEach(artifacts::add);
        }
        if(result.scenario().equals(ArenaGlobalInitializationClientTest.SCENARIO))ArenaGlobalInitializationClientTest.artifacts().forEach(artifacts::add);
        if(ArenaLiveModelOwnerClientTest.handles(result.scenario()))ArenaLiveModelOwnerClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaModelFrameClockClientTest.SCENARIO))ArenaModelFrameClockClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaOpacityIndexClientTest.SCENARIO))ArenaOpacityIndexClientTest.artifacts().forEach(artifacts::add);
        if(ArenaNaturalKoTransformClientTest.handles(result.scenario()))ArenaNaturalKoTransformClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaEffectResourceIdentityClientTest.SCENARIO))ArenaEffectResourceIdentityClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaBareMetalEffectDetachTest.SCENARIO))ArenaBareMetalEffectDetachTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaModelFadeClientTest.SCENARIO))ArenaModelFadeClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaModelPlayRateClientTest.SCENARIO))ArenaModelPlayRateClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaActionTimingClientTest.SCENARIO))ArenaActionTimingClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaPrimaryBurstClientTest.SCENARIO))ArenaPrimaryBurstClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaAttackMembersClientTest.SCENARIO))ArenaAttackMembersClientTest.artifacts().forEach(artifacts::add);
        if(ArenaRangedLuaClientTest.handles(result.scenario()))ArenaRangedLuaClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(result.scenario().equals(ArenaItemActionTimingClientTest.SCENARIO))ArenaItemActionTimingClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaScalarItemClientTest.SCENARIO))ArenaScalarItemClientTest.artifacts().forEach(artifacts::add);
        if(ArenaFunnelLifecycleClientTest.handles(result.scenario()))ArenaFunnelLifecycleClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(result.scenario().equals(ArenaUnitSkillMovementClientTest.SCENARIO))ArenaUnitSkillMovementClientTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaUnitSkillClientTest.SCENARIO))ArenaUnitSkillClientTest.artifacts().forEach(artifacts::add);
        if(ArenaBareMetalHudRenderTest.handles(result.scenario()))ArenaBareMetalHudRenderTest.artifacts().forEach(artifacts::add);
        if (ArenaWorldCombatClientTest.handles(result.scenario())) ArenaWorldCombatClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if (ArenaDestructionClientTest.handles(result.scenario())) ArenaDestructionClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if (ArenaDeliveryClientTest.handles(result.scenario())) ArenaDeliveryClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if (ArenaWeaponContactClientTest.handles(result.scenario())) ArenaWeaponContactClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if(result.scenario().equals("runtime_input_transform"))ArenaBareMetalTransformTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaBareMetalTransformCorpusTest.SCENARIO))ArenaBareMetalTransformCorpusTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaTransformWindowCorpusTest.SCENARIO))ArenaTransformWindowCorpusTest.artifacts().forEach(artifacts::add);
        if(result.scenario().equals(ArenaBareMetalCurrentCinematicsTest.SCENARIO))ArenaSpecialCameraAdmissionTrace.artifacts(result.scenario()).forEach(artifacts::add);
        // A failed-before-capture scenario must retain its first failure,
        // not seal a stale historical map whose intermediate PNGs are gone.
        // Successful scenarios still require every declared framebuffer byte.
        if(result.passed())framebufferArtifacts(result.scenario()).forEach(artifacts::add);
        if (result.scenario().equals(ArenaSourceUiClientTest.SCENARIO)) ArenaSourceUiClientTest.artifacts().forEach(artifacts::add);
        if (result.scenario().equals(ArenaHangarClientTest.SCENARIO) || result.scenario().equals(ArenaHangarClientTest.WORLD_SCENARIO)) ArenaHangarClientTest.artifacts().forEach(artifacts::add);
        if (ArenaRoomClientTest.handles(result.scenario())) ArenaRoomClientTest.artifacts(result.scenario()).forEach(artifacts::add);
        if (result.scenario().equals(ArenaTagClientTest.SCENARIO)) ArenaTagClientTest.artifacts().forEach(artifacts::add);
        if (result.scenario().equals(ArenaTagHudClientTest.SCENARIO)) ArenaTagHudClientTest.artifacts().forEach(artifacts::add);
        if (result.scenario().equals(ArenaGridClientTest.SCENARIO)) ArenaGridClientTest.artifacts().forEach(artifacts::add);
        if (result.scenario().equals(ArenaGridHudClientTest.SCENARIO)) ArenaGridHudClientTest.artifacts().forEach(artifacts::add);
        if (result.scenario().equals(ArenaLeaderClientTest.SCENARIO)) ArenaLeaderClientTest.artifacts().forEach(artifacts::add);
        if (result.scenario().equals(ArenaLeaderMarkerClientTest.SCENARIO)) ArenaLeaderMarkerClientTest.artifacts().forEach(artifacts::add);
        if (result.scenario().equals(ArenaUnitHealthClientTest.SCENARIO)) ArenaUnitHealthClientTest.artifacts().forEach(artifacts::add);
        return artifacts.deepCopy();
    }

    private static int finish() {
        System.setProperty(ArenaScenarioTests.SCENARIOS_PROP, REQUESTED_SPEC);
        dev.capsulearena.util.ArenaTestFlags.setActiveScenarios(REQUESTED_SPEC);
        // Promotional showcase recordings are not regression evidence.
        if (!REQUESTED.stream().allMatch(dev.capsulearena.showcase.ArenaShowcaseDirector::handles)) writeReceipt();
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalBatchSession] complete session={} processStarts=1 worldLoads=1 scenarios={} failures={} cleanupFailures={}",
                SESSION_ID, REQUESTED.size(), totalFailures, cleanupFailures);
        return totalFailures;
    }

    private static void writeReceipt() {
        if(SCENARIO_ARTIFACTS.size()!=RESULTS.size())
            throw new IllegalStateException("scenario artifact snapshots incomplete");
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("sessionId", SESSION_ID);
        root.addProperty("startedAtUtc", STARTED.toString());
        root.addProperty("finishedAtUtc", Instant.now().toString());
        root.addProperty("processStartCount", 1);
        root.addProperty("worldLoadCount", 1);
        root.addProperty("scenarioCount", REQUESTED.size());
        root.addProperty("failedCount", RESULTS.stream()
                .mapToInt(Result::failureCount).sum());
        root.addProperty("cleanupFailureCount", cleanupFailures);
        root.addProperty("initialCleanupPassed", initialCleanupPassed);
        root.addProperty("initialCleanupFailure", initialCleanupFailure);
        root.addProperty("allScenariosPassed", totalFailures == 0
                && RESULTS.size() == REQUESTED.size());
        JsonArray requested = new JsonArray();
        REQUESTED.forEach(requested::add);
        root.add("requestedScenarios", requested);
        JsonArray observed = new JsonArray();
        RESULTS.forEach(result -> observed.add(result.scenario()));
        root.add("observedScenarios", observed);
        JsonArray unexecuted = new JsonArray();
        REQUESTED.stream().skip(RESULTS.size()).forEach(unexecuted::add);
        root.add("unexecutedScenarios", unexecuted);
        root.addProperty("abortedAfterCleanupFailure", sessionAborted);
        JsonArray frozenAttempts = new JsonArray();
        FROZEN_ATTEMPTS.forEach(attempt -> frozenAttempts.add(attempt.deepCopy()));
        root.add("repeatedAfterClientFreeze", frozenAttempts);
        JsonArray scenarios = new JsonArray();
        for (Result result : RESULTS) {
            JsonObject row = new JsonObject();
            row.addProperty("id", result.scenario());
            row.addProperty("passed", result.passed());
            row.addProperty("failureCount", result.failureCount());
            row.addProperty("cleanupPassed", result.cleanupPassed());
            row.addProperty("cleanupFailure", result.cleanupFailure());
            row.addProperty("remainingObsSoundResourceAliases", result.remainingObsSoundResourceAliases());
            row.addProperty("remainingLiveModelOwners", result.remainingLiveModelOwners());
            row.addProperty("startedAtTick", result.startedAtTick());
            row.addProperty("finishedAtTick", result.finishedAtTick());
            JsonArray artifacts = SCENARIO_ARTIFACTS.get(scenarios.size()).deepCopy();
            row.add("artifacts", artifacts);
            scenarios.add(row);
        }
        root.add("scenarios", scenarios);
        try {
            Path projectRoot = Path.of(System.getProperty(
                    ArenaScenarioTests.PROJECT_ROOT_PROP, "")).toAbsolutePath().normalize();
            Path output = projectRoot.resolve(HARNESS_RECEIPT);
            Files.createDirectories(output.getParent());
            Files.writeString(output,
                    new GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n",
                    StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new IllegalStateException("failed to write batch harness receipt", exception);
        }
    }

    static List<String> parseRequested(String spec) {
        spec = spec.trim();
        if (!spec.contains(",")) {
            return (spec.startsWith("runtime_input_") && !spec.startsWith("runtime_input_content_")) || spec.startsWith("runtime_render_")
                    || ArenaReactionJournalClientTest.handles(spec)
                    || spec.equals("runtime_render_unit10001_beam_no_flicker") ? List.of(spec) : List.of();
        }
        return Arrays.stream(spec.split(",", -1))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .toList();
    }

    /** Bind existing per-frame render evidence into the same session receipt. */
    private static List<JsonObject> framebufferArtifacts(String scenario) {
        String name = switch(scenario) {
            case "runtime_render_unit10001_beam_no_flicker" -> (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"beam-framebuffer-continuity.json");
            case ArenaBareMetalBoostVfxFramebufferTest.SCENARIO -> (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"boost-vfx-framebuffer.json");
            case ArenaBareMetalParticleWarmupTest.SCENARIO -> (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"particle-warmup-client.json");
            case ArenaTerrainDecalClientTest.SCENARIO -> (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"terrain-decal-client.json");
            case ArenaBareMetalEffectOpacityTest.SCENARIO -> (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"effect-opacity-client.json");
            case ArenaBareMetalTexturedSwordLightTest.SCENARIO -> (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"textured-sword-light-framebuffer.json");
            case ArenaActiveActorClientChecks.NORMAL_FAKE_SCENARIO -> (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"funnel-normal-fake-client.json");
            case ArenaBareMetalMeshParticleTest.HEADER_SCENARIO -> (ContentIdentity.researchPrefix()+"status/model-header-mesh-framebuffer.json");
            default -> null;
        };
        if(name==null)return List.of();
        try {
            var root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();
            var result=new ArrayList<JsonObject>();
            if(!Files.exists(root.resolve(name)))return List.of(); // failed-before-capture case; auditor denies stale/missing output
            result.add(framebufferArtifact(root,name));
            var json=com.google.gson.JsonParser.parseString(Files.readString(root.resolve(name))).getAsJsonObject();
            var frameList=json.has("frames")?json.getAsJsonArray("frames"):json.getAsJsonArray("cases");
            if(frameList!=null)for(var value:frameList) {
                var frame=value.getAsJsonObject();
                for(var kind:List.of("before","after","diff")) {
                    var key=kind+"Path";
                    if(frame.has(key) && !frame.get(key).getAsString().isBlank())
                        result.add(framebufferArtifact(root,frame.get(key).getAsString()));
                }
            }
            return result;
        }catch(Exception error){throw new IllegalStateException("framebuffer session evidence cannot be sealed",error);}
    }
    private static JsonObject framebufferArtifact(Path root,String name) throws Exception {
        var path=root.resolve(name).normalize();
        if(!path.startsWith(root))throw new IllegalStateException("framebuffer artifact outside project");
        var artifact=new JsonObject();artifact.addProperty("path",root.relativize(path).toString().replace('\\','/'));
        artifact.addProperty("sha256",java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
        return artifact;
    }

    private static String sessionId() {
        String inherited = System.getenv("MINECRAFT_MOD_TEST_SESSION_ID");
        return inherited == null || inherited.isBlank()
                ? UUID.randomUUID().toString() : inherited;
    }

    private record Result(String scenario, boolean passed, int failureCount,
                          long startedAtTick, long finishedAtTick,
                          boolean cleanupPassed, String cleanupFailure,
                          int remainingObsSoundResourceAliases, int remainingLiveModelOwners) {}
}
