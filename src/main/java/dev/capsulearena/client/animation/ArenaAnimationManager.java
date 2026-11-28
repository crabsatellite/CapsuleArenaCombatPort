package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaAniFile;
import org.slf4j.Logger;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Central manager for original animation assets. Loads .ani files from the
 * Minecraft resource system, caches {@link AnimationClip} instances, and
 * delegates model binding to {@link AnimationBindingCache}.
 * <p>
 * All methods are intended to be called from the render thread only.
 */
public final class ArenaAnimationManager {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<ResourceLocation, AnimationClip> CLIP_CACHE = new HashMap<>();
    private static long cacheGeneration;

    private ArenaAnimationManager() {}
    public static long cacheGeneration() { return cacheGeneration; }

    // =========================================================================
    // Clip loading and caching
    // =========================================================================

    /**
     * Get or load an animation clip from the resource system.
     *
     * @param animLoc resource location of the .ani file
     * @return the cached or newly loaded clip, or null if loading failed
     */
    public static AnimationClip getClip(ResourceLocation animLoc) {
        // Use a two-step lookup to avoid caching null failures permanently
        // (computeIfAbsent would cache null and never retry)
        AnimationClip clip = CLIP_CACHE.get(animLoc);
        if (clip != null) return clip;

        if (CLIP_CACHE.containsKey(animLoc)) {
            // We already tried and failed to load this resource
            return null;
        }

        clip = loadClip(animLoc);
        CLIP_CACHE.put(animLoc, clip); // may be null (records the failure)
        return clip;
    }

    // =========================================================================
    // Binding
    // =========================================================================

    /**
     * Get or create a binding for an animation + model pair.
     * Delegates to {@link AnimationBindingCache}.
     *
     * @param animLoc  resource location of the animation
     * @param modelLoc resource location of the model
     * @param clip     the animation clip
     * @param model    the baked model
     * @return the cached or newly created binding
     */
    public static AnimationBinding getBinding(
            ResourceLocation animLoc, ResourceLocation modelLoc,
            AnimationClip clip, BakedArenaModel model) {
        return AnimationBindingCache.getBinding(clip, model, animLoc, modelLoc);
    }

    // =========================================================================
    // Cache management
    // =========================================================================

    /**
     * Clear all caches (clips and bindings). Call on resource reload.
     */
    public static void clearAll() {
        cacheGeneration++;
        CLIP_CACHE.clear();
        SourceAniCurveInputs.clear();
        AnimationBindingCache.clearCache();
        LOGGER.info("animation caches cleared");
    }

    /**
     * Clear all cached animations. Provided for backward compatibility
     * with {@link dev.capsulearena.client.ArenaResourceReloadListener}.
     */
    public static void clearCache() {
        clearAll();
    }

    // =========================================================================
    // Internal loading
    // =========================================================================

    private static AnimationClip loadClip(ResourceLocation loc) {
        try {
            String path = loc.getPath();
            String filename = path.substring(path.lastIndexOf('/') + 1);

            // Content packs that provide clips are their only source.
            var packs = dev.capsulearena.content.ContentPacks.get();
            boolean packClips = packs != null && packs.providesClips()
                    && loc.getNamespace().equals(dev.capsulearena.content.ContentIdentity.namespace());
            byte[] bytes = packClips ? dev.capsulearena.content.ContentPacks.clip(packs, path) : null;
            String source = "pack";
            if (packClips && bytes == null) {
                LOGGER.error("animation not provided by the content packs: {}", loc);
                return null;
            }

            // External assets override generated packaged resources.
            String externalId = packClips ? null : dev.capsulearena.data.SourceAssetNamespace.externalOverrideKey(
                    loc.getNamespace(), path, (ContentIdentity.root()+"/animations/"), ".ani");
            if (!packClips) {
                bytes = externalId == null ? null
                        : dev.capsulearena.client.ExternalAssetLoader.loadAnimationBytes(externalId);
                source = "external";
            }

            // Packaged resource layer.
            if (bytes == null) {
                Optional<Resource> optResource = Minecraft.getInstance()
                        .getResourceManager()
                        .getResource(loc);

                if (optResource.isEmpty()) {
                    LOGGER.error("animation not found (external or resource): {}", loc);
                    return null;
                }

                try (InputStream is = optResource.get().open()) {
                    bytes = is.readAllBytes();
                }
                source = "resource";
            }

            var decoded=SourceAniCurveInputs.decode(SourceMcAnimationInputs.adapt(Minecraft.getInstance().getResourceManager()),loc.toString(),bytes,filename,cacheGeneration);
            ZoaAniFile aniFile=decoded.data();var identity=decoded.reference();var provenance=decoded.provenance();
            AnimationClip clip=new AnimationClip(aniFile,identity,provenance);
            if(provenance!=null)LOGGER.info("External ANI input selected reference={} converted={} metadata={} clip={} keyedNodes={} originalDecoded={} decoderCalls={}",identity,provenance.converted(),provenance.metadata(),provenance.clip(),provenance.keyedNodes(),provenance.originalDecoded(),provenance.decoderCallsDuringLoad());

            int animatedCount = 0;
            for (ZoaAniFile.AniBone bone : aniFile.getBones()) {
                if (bone.isAnimated()) animatedCount++;
            }

            LOGGER.info("Loaded animation {} ({}): {} frames, {} bones ({} animated)",
                    loc, source, aniFile.getNumFrames(), aniFile.getBoneCount(), animatedCount);
            return clip;
        } catch (Exception e) {
            LOGGER.error("Failed to load animation: {}", loc, e);
            return null;
        }
    }
}
