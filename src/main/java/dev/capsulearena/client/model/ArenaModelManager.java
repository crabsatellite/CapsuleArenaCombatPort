package dev.capsulearena.client.model;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import dev.capsulearena.format.ZoaModFile;
import dev.capsulearena.format.ZoaModParser;
import dev.capsulearena.animation.obs.ObsDataStore;
import org.slf4j.Logger;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Singleton model cache with lazy loading for original .mod models.
 * <p>
 * Models are loaded from the Minecraft resource system, parsed via
 * {@link ZoaModParser}, and baked into render-ready {@link BakedArenaModel}
 * instances. Parsed models are cached by their {@link ResourceLocation}.
 */
public final class ArenaModelManager {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<ResourceLocation, BakedArenaModel> CACHE = new HashMap<>();
    private static final Map<String, Optional<ObsDataStore>> ACTION_CARRIERS = new HashMap<>();
    private static long cacheGeneration;

    private ArenaModelManager() {
        // no instances
    }

    /**
     * Get a baked model for the given resource location, loading and caching
     * it on first access.
     *
     * @param modelLoc resource location of the .mod file
     *                 (e.g. "<namespace>:<root>/models/NNNN.mod")
     * @return the baked model, or null if loading failed
     */
    public static BakedArenaModel getModel(ResourceLocation modelLoc) {
        return CACHE.computeIfAbsent(modelLoc, ArenaModelManager::loadModel);
    }
    public static boolean isCached(ResourceLocation modelLoc) { return CACHE.containsKey(modelLoc); }
    public static long cacheGeneration() { return cacheGeneration; }

    /**
     * Clear all cached models. Should be called on resource reload.
     */
    public static void clearCache() {
        cacheGeneration++;
        CACHE.clear();
        ACTION_CARRIERS.clear();
        SourceModelInputs.clear();
    }

    /**
     * An authenticated third-party source label is an OBS carrier, not a renderable
     * model id. Keep its complete resource tables separate from the visual
     * model's geometry and Global_Script. Cache failures until resource reload.
     */
    public static ObsDataStore getActionCarrier(String modelId) {
        return ACTION_CARRIERS.computeIfAbsent(modelId, id -> {
            if (!id.startsWith("union-atad-")) {
                BakedArenaModel model = getModel(ResourceLocation.fromNamespaceAndPath(
                        ContentIdentity.namespace(), (ContentIdentity.root()+"/models/") + id + ".mod"));
                return Optional.ofNullable(model == null ? null : model.getObsDataStore());
            }
            ResourceLocation location = ResourceLocation.fromNamespaceAndPath(
                    ContentIdentity.namespace(), (ContentIdentity.root()+"/obs-carriers/") + id + ".mod");
            try {
                var packed = dev.capsulearena.content.ModelInputs.fromPacks("obs-carriers/" + id + ".mod", id + ".mod");
                var resource = packed != null ? null : Minecraft.getInstance().getResourceManager()
                        .getResource(location).orElseThrow();
                try (InputStream stream = packed != null ? InputStream.nullInputStream() : resource.open()) {
                    byte[] bytes = packed != null ? null : stream.readAllBytes();
                    ZoaModFile parsed = packed != null ? packed.geometry() : ZoaModParser.parse(bytes, id + ".mod");
                    ObsDataStore store = packed != null ? packed.obs() : ObsDataStore.parse(bytes, parsed.getKudizOffset());
                    if (store.getAnimations().isEmpty()) {
                        throw new IllegalStateException("empty action carrier");
                    }
                    LOGGER.info("Loaded OBS carrier {}: {} actions", location,
                            store.getAnimations().size());
                    return Optional.of(store);
                }
            } catch (Exception exception) {
                LOGGER.error("Failed to load declared OBS carrier: {}", location, exception);
                return Optional.empty();
            }
        }).orElse(null);
    }

    /**
     * Load and bake a single model from the external layer, then the packaged resource layer.
     */
    private static BakedArenaModel loadModel(ResourceLocation loc) {
        try {
            String path = loc.getPath();
            String filename = path.substring(path.lastIndexOf('/') + 1);

            // Content packs that provide models are their only source.
            if (loc.getNamespace().equals(dev.capsulearena.content.ContentIdentity.namespace()) && path.startsWith((ContentIdentity.root()+"/models/"))) {
                var packed = dev.capsulearena.content.ModelInputs.fromPacks(path.substring((ContentIdentity.root()+"/").length()), filename);
                if (packed != null) {
                    var identity = new dev.capsulearena.data.SourceAssetIdentity(loc.toString(), packed.sourceSha256(), cacheGeneration);
                    BakedArenaModel baked = new BakedArenaModel(packed.geometry(), packed.obs(), identity, null);
                    LOGGER.info("Loaded model {} (pack): {} bones, {} meshes, {} mesh bones, obsActions={}, minY={}",
                            loc, packed.geometry().getBoneCount(), packed.geometry().getMeshCount(),
                            baked.getMeshBones().size(), packed.obs().getAnimations().size(), baked.getMinY());
                    return baked;
                }
            }

            // External assets override generated packaged resources.
            String externalId = dev.capsulearena.data.SourceAssetNamespace.externalOverrideKey(
                    loc.getNamespace(), path, (ContentIdentity.root()+"/models/"), ".mod");
            byte[] bytes = externalId == null ? null
                    : dev.capsulearena.client.ExternalAssetLoader.loadModelBytes(externalId);
            String source = "external";

            // Packaged resource layer.
            if (bytes == null) {
                Optional<Resource> optResource = Minecraft.getInstance()
                        .getResourceManager()
                        .getResource(loc);

                if (optResource.isEmpty()) {
                    LOGGER.error("model not found (external or resource): {}", loc);
                    return null;
                }

                try (InputStream is = optResource.get().open()) {
                    bytes = is.readAllBytes();
                }
                source = "resource";
            }

            var decoded=SourceModelInputs.decode(dev.capsulearena.client.animation.SourceMcAnimationInputs.adapt(
                    Minecraft.getInstance().getResourceManager()),loc.toString(),bytes,filename,cacheGeneration);
            ZoaModFile parsedFile=decoded.data();
            ObsDataStore obsDataStore=decoded.obs();
            BakedArenaModel baked=new BakedArenaModel(parsedFile,obsDataStore,decoded.original(),decoded.provenance());
            if(decoded.provenance()!=null)LOGGER.info("External model inputs selected reference={} rig={} geometry={} originalGeometryDecoded={} decoderCalls={}",decoded.original(),decoded.provenance().rig(),decoded.provenance().geometry(),decoded.provenance().originalGeometryDecoded(),decoded.decoderCalls());
            if(decoded.provenance()!=null&&decoded.provenance().program()!=null)LOGGER.info("External presentation selected program={} obsDecoderCalls={}",decoded.provenance().program().program(),decoded.obsDecoderCalls());
            LOGGER.info("Loaded model {} ({}): {} bones, {} meshes, {} mesh bones, obsActions={}, minY={}",
                    loc, source, parsedFile.getBoneCount(), parsedFile.getMeshCount(),
                    baked.getMeshBones().size(), obsDataStore.getAnimations().size(), baked.getMinY());
            return baked;
        } catch (Exception e) {
            LOGGER.error("Failed to load model: {}", loc, e);
            return null;
        }
    }
}
