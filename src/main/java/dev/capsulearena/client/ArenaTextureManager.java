package dev.capsulearena.client;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.HashMap;
import java.util.Map;

/**
 * Dynamically registers original textures with Minecraft's texture manager.
 * <p>
 * When the renderer needs a texture like {@code <namespace>:textures/<root>/0487.png},
 * Minecraft looks for it in the resource system. Since external textures aren't
 * part of any resource pack, we load them as {@link DynamicTexture} and register
 * them under the expected ResourceLocation.
 */
public final class ArenaTextureManager {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceLocation MISSING_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), ("textures/"+ContentIdentity.root()+"/missing.png"));
    /** One neutral texel for source materials that declare no texture at all. */
    private static final ResourceLocation SOURCE_UNTEXTURED_MATERIAL =
            ResourceLocation.fromNamespaceAndPath(
                    ContentIdentity.namespace(), "textures/internal/source_untextured_material");
    private static final Set<ResourceLocation> REGISTERED = new HashSet<>();
    private static final Set<ResourceLocation> MISSING_ALIASES = new HashSet<>();
    private static final Set<ResourceLocation> FAILED = new HashSet<>();
    private static final Set<ResourceLocation> FAILED_ALIASES = new HashSet<>();
    private static final Map<ResourceLocation,AbstractTexture> READY_TEXTURES = new HashMap<>();
    private static final Map<ResourceLocation,DynamicTexture> OWNED_DYNAMIC = new HashMap<>();
    private static long uploadReadinessQueryCount;
    public static long uploadReadinessQueryCount(){return uploadReadinessQueryCount;}

    private ArenaTextureManager() {}

    /**
     * Ensure a texture is available in Minecraft's texture manager.
     * If not already registered, tries to load from external folder.
     *
     * @param textureLoc the resource location (e.g. <namespace>:textures/<root>/0487.png)
     */
    public static void ensureRegistered(ResourceLocation textureLoc) {
        RenderSystem.assertOnRenderThreadOrInit();
        if (isAdmittedFromCache(textureLoc)) return;
        if (MISSING_ALIASES.contains(textureLoc)
                &&Minecraft.getInstance().getTextureManager().getTexture(textureLoc,null)==OWNED_DYNAMIC.get(textureLoc)) return;
        int previous=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        try{ensureRegisteredInternal(textureLoc);}finally{GlStateManager._bindTexture(previous);}
    }
    private static void ensureRegisteredInternal(ResourceLocation textureLoc) {
        if (MISSING_ALIASES.contains(textureLoc)
                && Minecraft.getInstance().getTextureManager().getTexture(textureLoc,null)==OWNED_DYNAMIC.get(textureLoc)) return;
        if (ensureRegisteredIfAvailable(textureLoc)) return;
        if (FAILED_ALIASES.contains(textureLoc)) return;
        LOGGER.warn("texture unavailable, using packaged missing texture: {}", textureLoc);
        registerMissingTextureAlias(textureLoc);
    }

    /**
     * Ensure a texture is available without binding the packaged missing texture.
     *
     * @return true if the requested texture itself is renderable
     */
    public static boolean ensureRegisteredIfAvailable(ResourceLocation textureLoc) {
        RenderSystem.assertOnRenderThreadOrInit();
        if (MISSING_ALIASES.contains(textureLoc)||FAILED.contains(textureLoc)) return false;
        if (isAdmittedFromCache(textureLoc)) return true;
        int previous=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        try{return ensureAvailableInternal(textureLoc);}
        finally{GlStateManager._bindTexture(previous);}
    }

    private static boolean ensureAvailableInternal(ResourceLocation textureLoc) {
        if (MISSING_ALIASES.contains(textureLoc)||FAILED.contains(textureLoc)) return false;
        var textureManager=Minecraft.getInstance().getTextureManager();
        var resident=textureManager.getTexture(textureLoc,null);
        if (REGISTERED.contains(textureLoc)&&resident!=null&&resident==READY_TEXTURES.get(textureLoc)
                &&resident!=MissingTextureAtlasSprite.getTexture()) return true;
        REGISTERED.remove(textureLoc);READY_TEXTURES.remove(textureLoc);

        var resourceManager = Minecraft.getInstance().getResourceManager();
        if (resourceManager.getResource(textureLoc).isPresent()) {
            // File existence is not decode/upload readiness. getTexture's first
            // result can even be the rejected SimpleTexture: register may have
            // stored the native missing singleton instead. Read the map back.
            textureManager.getTexture(textureLoc);
            resident=textureManager.getTexture(textureLoc,null);
            if(resident==null||resident==MissingTextureAtlasSprite.getTexture()) {
                FAILED.add(textureLoc);return false;
            }
            if(!uploaded(resident))return false; // e.g. a still-pending native preloaded texture
            markReady(textureLoc,resident);
            return true;
        }

        String path = textureLoc.getPath();

        String externalId = dev.capsulearena.data.SourceAssetNamespace.externalOverrideKey(
                textureLoc.getNamespace(), path, ("textures/"+ContentIdentity.root()+"/"), ".png");
        if (externalId == null) return false;
        byte[] bytes = ExternalAssetLoader.loadTextureBytes(externalId);
        if (bytes == null) {
            Path extPath = ExternalAssetLoader.getTexturePath(externalId);
            if (extPath != null) {
                try {
                    bytes = Files.readAllBytes(extPath);
                } catch (Exception e) {
                    // ignore
                }
            }
        }

        if (bytes == null) {
            return false;
        }

        NativeImage image=null;DynamicTexture dynamicTexture=null;boolean transferred=false;
        try (InputStream is = new ByteArrayInputStream(bytes)) {
            image = NativeImage.read(is);
            dynamicTexture = new DynamicTexture(image);
            textureManager.register(textureLoc, dynamicTexture);
            OWNED_DYNAMIC.put(textureLoc,dynamicTexture);transferred=true;
            markReady(textureLoc,dynamicTexture);
            LOGGER.info("Registered external texture: {} ({}x{})",
                    textureLoc, image.getWidth(), image.getHeight());
            return true;
        } catch (Exception e) {
            LOGGER.error("Failed to register texture {}: {}", textureLoc, e.getMessage());
            FAILED.add(textureLoc); // refuse until explicit invalidation/reload, never mark as ready
            return false;
        } finally {
            if(!transferred){if(dynamicTexture!=null)dynamicTexture.close();else if(image!=null)image.close();}
        }
    }

    private static void markReady(ResourceLocation location,AbstractTexture texture) {
        REGISTERED.add(location);READY_TEXTURES.put(location,texture);FAILED.remove(location);MISSING_ALIASES.remove(location);
    }
    /** Read-only inspection; unlike ensure this cannot load/upload a resource. */
    public static boolean isAdmittedFromCache(ResourceLocation location) {
        var expected=READY_TEXTURES.get(location);
        return expected!=null&&REGISTERED.contains(location)&&!MISSING_ALIASES.contains(location)&&!FAILED.contains(location)
                &&Minecraft.getInstance().getTextureManager().getTexture(location,null)==expected;
    }

    /** One query on admission, not every draw; restore the actual binding and
     * the GlStateManager cache together. Do not call getId as a readiness test. */
    private static boolean uploaded(AbstractTexture texture) {
        uploadReadinessQueryCount++;
        int previous=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager._bindTexture(texture.getId());
            return org.lwjgl.opengl.GL11.glGetTexLevelParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,0,
                    org.lwjgl.opengl.GL11.GL_TEXTURE_WIDTH)>0
                    &&org.lwjgl.opengl.GL11.glGetTexLevelParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,0,
                    org.lwjgl.opengl.GL11.GL_TEXTURE_HEIGHT)>0;
        } finally {GlStateManager._bindTexture(previous);}
    }

    /** Scoped resource reload. Replacing a native missing mapping via register
     * avoids release() deleting the shared missing-texture singleton's GL id. */
    public static void invalidateTexture(ResourceLocation location) {
        RenderSystem.assertOnRenderThreadOrInit();
        var manager=Minecraft.getInstance().getTextureManager();var current=manager.getTexture(location,null);
        int previous=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        boolean boundReleased=current!=null&&current!=MissingTextureAtlasSprite.getTexture()&&current.getId()==previous;
        try {
        if(current==MissingTextureAtlasSprite.getTexture()) {
            if(Minecraft.getInstance().getResourceManager().getResource(location).isPresent())
                manager.register(location,new SimpleTexture(location));
        } else if(current!=null)manager.release(location);
        REGISTERED.remove(location);READY_TEXTURES.remove(location);FAILED.remove(location);
        MISSING_ALIASES.remove(location);FAILED_ALIASES.remove(location);OWNED_DYNAMIC.remove(location);
        SOURCE_FILE_PRESENT.remove(location);
        }finally{GlStateManager._bindTexture(boundReleased?0:previous);}
    }

    /**
     * Register a semantic neutral sample for CModel material groups whose own
     * texture and CMeshEmitter texture are both empty. The source renderer still
     * draws those groups from diffuse vertex/material colour; this is not the
     * missing-texture or particle debug fallback path.
     */
    public static ResourceLocation sourceUntexturedMaterialTexture() {
        if (REGISTERED.contains(SOURCE_UNTEXTURED_MATERIAL)
                &&Minecraft.getInstance().getTextureManager().getTexture(SOURCE_UNTEXTURED_MATERIAL,null)==READY_TEXTURES.get(SOURCE_UNTEXTURED_MATERIAL)) {
            return SOURCE_UNTEXTURED_MATERIAL;
        }
        int previous=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        try {
        NativeImage image = new NativeImage(1, 1, true);
        image.setPixelRGBA(0, 0, 0xFFFFFFFF);
        DynamicTexture dynamicTexture = new DynamicTexture(image);
        Minecraft.getInstance().getTextureManager().register(
                SOURCE_UNTEXTURED_MATERIAL, dynamicTexture);
        OWNED_DYNAMIC.put(SOURCE_UNTEXTURED_MATERIAL,dynamicTexture);markReady(SOURCE_UNTEXTURED_MATERIAL,dynamicTexture);
        LOGGER.debug("Registered source-untextured material sample");
        return SOURCE_UNTEXTURED_MATERIAL;
        }finally{GlStateManager._bindTexture(previous);}
    }

    private static void registerMissingTextureAlias(ResourceLocation textureLoc) {
        if(FAILED_ALIASES.contains(textureLoc))return;
        if (MISSING_TEXTURE.equals(textureLoc)) {
            FAILED_ALIASES.add(textureLoc);
            return;
        }

        var resourceManager = Minecraft.getInstance().getResourceManager();
        var missingResource = resourceManager.getResource(MISSING_TEXTURE);
        if (missingResource.isEmpty()) {
            LOGGER.error("Packaged missing texture is unavailable: {}", MISSING_TEXTURE);
            FAILED_ALIASES.add(textureLoc);
            return;
        }

        NativeImage image=null;DynamicTexture dynamicTexture=null;boolean transferred=false;
        try (InputStream is = missingResource.get().open()) {
            image = NativeImage.read(is);
            dynamicTexture = new DynamicTexture(image);
            Minecraft.getInstance().getTextureManager().register(textureLoc, dynamicTexture);
            OWNED_DYNAMIC.put(textureLoc,dynamicTexture);transferred=true;REGISTERED.add(textureLoc);READY_TEXTURES.put(textureLoc,dynamicTexture);
            FAILED.remove(textureLoc);
            MISSING_ALIASES.add(textureLoc);
            LOGGER.info("Registered missing texture alias: {} -> {}", textureLoc, MISSING_TEXTURE);
        } catch (Exception e) {
            LOGGER.error("Failed to register missing texture alias {}: {}", textureLoc, e.getMessage());
            FAILED_ALIASES.add(textureLoc);
        } finally {
            if(!transferred){if(dynamicTexture!=null)dynamicTexture.close();else if(image!=null)image.close();}
        }
    }

    private static final Map<ResourceLocation,Boolean> SOURCE_FILE_PRESENT = new HashMap<>();
    private static volatile int sourceTextureCacheEpoch;

    public static int sourceTextureCacheEpoch() {
        return sourceTextureCacheEpoch;
    }

    /**
     * Whether a source texture's file exists at all (pack resource or external override), as
     * opposed to whether it is uploaded yet. A source material whose file does not exist keeps
     * no texture: CMaterial::SetTexture (zoa_graphics 0x1004DFE0) releases the texture it held
     * and a failed CTexture::Load leaves the stage handle empty, so the mesh draw
     * (0x100085E0, CMaterial::SetMaterialToDevice 0x1004DF90) binds nothing for it.
     */
    public static boolean sourceTextureFileExists(ResourceLocation location) {
        RenderSystem.assertOnRenderThreadOrInit();
        return SOURCE_FILE_PRESENT.computeIfAbsent(location, ArenaTextureManager::probeSourceTextureFile);
    }

    private static boolean probeSourceTextureFile(ResourceLocation location) {
        if (Minecraft.getInstance().getResourceManager().getResource(location).isPresent()) return true;
        String externalId = dev.capsulearena.data.SourceAssetNamespace.externalOverrideKey(
                location.getNamespace(), location.getPath(), ("textures/"+ContentIdentity.root()+"/"), ".png");
        if (externalId == null) return false;
        if (ExternalAssetLoader.loadTextureBytes(externalId) != null) return true;
        Path external = ExternalAssetLoader.getTexturePath(externalId);
        return external != null && Files.isRegularFile(external);
    }

    /**
     * Clear all registered textures. Call on resource reload.
     */
    public static void clearCache() {
        RenderSystem.assertOnRenderThreadOrInit();
        var manager=Minecraft.getInstance().getTextureManager();
        int previous=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        boolean[] boundReleased={false};
        try {
        OWNED_DYNAMIC.forEach((location,texture)->{
            if(manager.getTexture(location,null)==texture){boundReleased[0]|=texture.getId()==previous;manager.release(location);}
        });
        }finally{GlStateManager._bindTexture(boundReleased[0]?0:previous);}
        OWNED_DYNAMIC.clear();READY_TEXTURES.clear();FAILED.clear();FAILED_ALIASES.clear();
        REGISTERED.clear();
        MISSING_ALIASES.clear();
        SOURCE_FILE_PRESENT.clear();
        sourceTextureCacheEpoch++;
        LOGGER.info("texture cache cleared");
    }
}
