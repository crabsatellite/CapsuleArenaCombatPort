package dev.capsulearena.client;

import com.mojang.logging.LogUtils;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import dev.capsulearena.client.animation.AnimationBindingCache;
import dev.capsulearena.client.animation.ArenaAnimationManager;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.data.UnitDataReloadListener;
import dev.capsulearena.vfx.ArenaEffectRenderer;
import org.slf4j.Logger;

/**
 * Clears all original asset caches when resources are reloaded (F3+T).
 * This ensures that model, animation, and unit definition changes
 * in resource packs take effect without restarting the game.
 */
public final class ArenaResourceReloadListener extends SimplePreparableReloadListener<Void> {

    private static final Logger LOGGER = LogUtils.getLogger();

    @Override
    protected Void prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
        return null;
    }

    @Override
    protected void apply(Void nothing, ResourceManager resourceManager, ProfilerFiller profiler) {
        LOGGER.info("resource reload: clearing model, animation, texture, and unit caches");
        dev.capsulearena.client.audio.SourceUnitAudio.onResourceReload();
        dev.capsulearena.hud.SourceCombatItemHud.reload();
        dev.capsulearena.client.audio.SourceCombatItemAudio.clearAll();
        dev.capsulearena.client.audio.SourceObsSoundInstance.releaseAllResources();
        dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance.clearScene();
        dev.capsulearena.client.audio.SourceAudioBufferWarmup.onResourceReload();
        ArenaModelManager.clearCache();
        ArenaAnimationManager.clearCache();
        AnimationBindingCache.clearCache();
        dev.capsulearena.combat.SourceOrdinaryRangedPose.clearCachedAssets();
        dev.capsulearena.combat.SourceActionControlRegistry.clearAnimationFrameCache();
        ArenaTextureManager.clearCache();
        dev.capsulearena.client.hud.ArenaScopeOverlayRenderer.reload();
        dev.capsulearena.client.hud.ArenaBattleHudRenderer.reloadTerrainSamples();
        MechSpawnItemColors.clearCache();
        dev.capsulearena.vfx.ArenaEffectManager.getInstance().invalidateDefinitions();
        ArenaEffectRenderer.clearCaches();
        UnitRegistry.loadFromResourceManager(resourceManager);
        UnitDataReloadListener.reloadCustomMovementSkills(resourceManager);
    }
}
