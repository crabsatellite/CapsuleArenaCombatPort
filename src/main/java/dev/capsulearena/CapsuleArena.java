package dev.capsulearena;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.content.ContentModFiles;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.client.hud.ArenaMiniMapSettings;
import dev.capsulearena.command.ArenaCommands;
import dev.capsulearena.data.UnitDataReloadListener;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.ArenaNetwork;
import org.slf4j.Logger;
import com.mojang.logging.LogUtils;

@Mod(CapsuleArena.MODID)
public class CapsuleArena {

    public static final String MODID = "capsulearena";
    public static final Logger LOGGER = LogUtils.getLogger();

    public CapsuleArena(IEventBus modEventBus, ModContainer modContainer) {
        LOGGER.info("Capsule Arena initializing...");
        // The original content input declares its namespace and content mod (ContentIdentity);
        // without a declaration the content is absent.
        String contentMod;
        try {
            ContentModFiles.bindLoadedContent();
            contentMod = ContentIdentity.contentMod();
        } catch (IllegalStateException absent) {
            net.neoforged.fml.ModLoader.addLoadingIssue(net.neoforged.fml.ModLoadingIssue.error(absent.getMessage()));
            return;
        }
        if (!dev.capsulearena.content.OriginalContentRoot.requireOneSource(
                net.neoforged.fml.ModList.get().isLoaded(contentMod))) return;

        dev.capsulearena.content.ContentPacks.warmInBackground();
        // Register deferred registries
        ModEntities.ENTITY_TYPES.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);
        ModSounds.SOUNDS.register(modEventBus);
        dev.capsulearena.content.CollectiblePacks.register(modEventBus);
        ModCreativeTabs.TABS.register(modEventBus);
        modEventBus.addListener(EventPriority.LOWEST, ModCreativeTabs::collectTaggedItems);

        // Register attribute creation listener
        modEventBus.addListener(this::onAttributeCreation);
        modEventBus.addListener(ArenaNetwork::registerPayloads);
        modEventBus.addListener(dev.capsulearena.network.ContentPackConnectionCheck::registerPayloads);
        modEventBus.addListener(dev.capsulearena.network.ContentPackConnectionCheck::registerTask);
        // Terrain regions: datapack boxes carrying source terrain flags, synced to clients.
        modEventBus.addListener((net.neoforged.neoforge.registries.DataPackRegistryEvent.NewRegistry event) ->
                event.dataPackRegistry(dev.capsulearena.movement.TerrainRegion.REGISTRY,
                        dev.capsulearena.movement.TerrainRegion.CODEC, dev.capsulearena.movement.TerrainRegion.CODEC));
        // Original content supplied as a folder instead of the private content mod (step 3b).
        modEventBus.addListener(dev.capsulearena.content.OriginalContentPacks::register);

        // Register server commands
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(this::onAddReloadListeners);

        // Cancel player's normal attack while piloting a mech
        // (mech handles its own attack via swing detection)
        NeoForge.EVENT_BUS.addListener(this::onPlayerAttack);
        NeoForge.EVENT_BUS.addListener(this::onPlayerLoggedOut);
        NeoForge.EVENT_BUS.addListener(dev.capsulearena.battle.SourceBattleMatchController::onLevelTick);
        NeoForge.EVENT_BUS.addListener(dev.capsulearena.battle.SourceBattleMatchController::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(dev.capsulearena.battle.SourceRoomService::onLevelTick);
        NeoForge.EVENT_BUS.addListener(dev.capsulearena.battle.SourceRoomService::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(dev.capsulearena.combat.CinematicTargetMotionControl::onEntityTickPost);
        NeoForge.EVENT_BUS.addListener(dev.capsulearena.combat.CinematicTargetMotionControl::onEntityLeaveLevel);
        NeoForge.EVENT_BUS.addListener(dev.capsulearena.entity.UnitEntity::breatheUnderWater);

        // Register client-side renderers and reload listeners (only on physical client)
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ArenaMiniMapSettings.register(modContainer);
            modEventBus.addListener(ClientSetup::onRegisterRenderers);
            modEventBus.addListener(dev.capsulearena.client.collectible.FigureRenderer::register);
            modEventBus.addListener(dev.capsulearena.client.collectible.FigureRenderer::reload);
            modEventBus.addListener(dev.capsulearena.client.collectible.FigureRenderer::items);
            NeoForge.EVENT_BUS.addListener(dev.capsulearena.client.collectible.FigureTextures::afterFrame);
            modEventBus.addListener(dev.capsulearena.client.MechSpawnItemColors::register);
            modEventBus.addListener(dev.capsulearena.client.MechSpawnItemModels::register);
            modEventBus.addListener(dev.capsulearena.client.MechSpawnItemModels::bind);
            modEventBus.addListener(ClientSetup::onRegisterReloadListeners);
            modEventBus.addListener(ClientSetup::onRegisterKeyMappings);
            modEventBus.addListener(ArenaShaders::onRegisterShaders);
            // Game event bus: hide player model and manage camera while piloting
            NeoForge.EVENT_BUS.addListener(ClientSetup::onRenderPlayer);
            NeoForge.EVENT_BUS.addListener(ClientSetup::onClientTick);
            NeoForge.EVENT_BUS.addListener(ClientSetup::onClientTickPre);
            NeoForge.EVENT_BUS.addListener(ClientSetup::onInteractionInput);
            NeoForge.EVENT_BUS.addListener(ClientSetup::onComputeFov);
            NeoForge.EVENT_BUS.addListener(ClientSetup::onMovementInput);
            // ArenaEffectManager lifecycle: tick, render, cleanup, disconnect
            NeoForge.EVENT_BUS.addListener(ClientSetup::onClientTick_Effects);
            NeoForge.EVENT_BUS.addListener(ClientSetup::onRenderLevel);
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ClientSetup::onRenderGuiLayer);
            NeoForge.EVENT_BUS.addListener(ClientSetup::onRenderGui);
            NeoForge.EVENT_BUS.addListener(ClientSetup::onEntityLeaveLevel);
            NeoForge.EVENT_BUS.addListener(ClientSetup::onClientDisconnect);
            NeoForge.EVENT_BUS.addListener(dev.capsulearena.client.audio.SourceObsSoundInstance::onSoundSourceStarted);
            NeoForge.EVENT_BUS.addListener(dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance::onSoundSourceStarted);
            NeoForge.EVENT_BUS.addListener(dev.capsulearena.client.audio.SourceObsSoundInstance::onStreamingSourceStarted);
            NeoForge.EVENT_BUS.addListener(dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance::onStreamingSourceStarted);
            if (dev.capsulearena.test.ArenaBareMetalSniperMatrixTest.SCENARIO.equals(
                    System.getProperty(dev.capsulearena.test.ArenaScenarioTests.SCENARIOS_PROP, ""))) {
                NeoForge.EVENT_BUS.addListener(dev.capsulearena.test.ArenaBareMetalSniperMatrixTest::sound);
            }
        }
    }

    private void onAttributeCreation(EntityAttributeCreationEvent event) {
        event.put(ModEntities.UNIT_ENTITY.get(), UnitEntity.createAttributes().build());
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        ArenaCommands.register(event.getDispatcher());
    }

    private void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new UnitDataReloadListener());
    }

    /**
     * Cancel the player's normal attack while piloting a mech.
     * The mech's own attack system detects swings via {@code rider.swinging}.
     * Without this, the player would deal direct damage AND trigger the mech attack.
     */
    private void onPlayerAttack(AttackEntityEvent event) {
        if (event.getEntity().getVehicle() instanceof UnitEntity) {
            event.setCanceled(true);
        }
    }

    private void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)
            dev.capsulearena.battle.SourceRoomService.forget(player);
        dev.capsulearena.battle.CreativeHangarService.release(event.getEntity().getUUID());
        dev.capsulearena.battle.WorldMechService.forget(event.getEntity().getUUID());
        dev.capsulearena.combat.SourceCrtRandomStreams.clearSession(
                event.getEntity().getUUID());
        dev.capsulearena.combat.SourceCustomCritical.clearSession(event.getEntity().getUUID());
    }
}
