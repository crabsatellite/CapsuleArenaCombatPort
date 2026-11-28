package dev.capsulearena.client.renderer;

import dev.capsulearena.client.animation.ArenaAnimationManager;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.data.UnitRegistry;

/** MC resource replacement, never native Reset, form selection or network route. */
record SourceLiveModelAssetEpoch(long models,long animations,long definitions) {
    static SourceLiveModelAssetEpoch current(){return new SourceLiveModelAssetEpoch(
            ArenaModelManager.cacheGeneration(),ArenaAnimationManager.cacheGeneration(),UnitRegistry.contentGeneration());}
}
