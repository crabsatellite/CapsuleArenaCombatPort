package dev.capsulearena.vfx;

import com.mojang.blaze3d.platform.GlStateManager;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL33;

/** CRenderDevice BF7A00/BF7900 world LINEAR2, not BF7120's UI POINT1.
 * Texture instances are shared with models/HUD: change only inside this draw.
 * Existing address modes, uploaded mip chain and Java filter metadata stay intact.
 */
public final class WorldParticleTextureSampling implements AutoCloseable {
    private record CachedTexFilter(int beforeMin, int beforeMag, int drawMin) {}
    private static final Int2ObjectOpenHashMap<CachedTexFilter> FILTER_CACHE = new Int2ObjectOpenHashMap<>();
    private static Boolean samplerObjectsSupported;

    private final int textureId, samplerId, beforeMin, beforeMag, drawMin;
    private final boolean fastMode;
    private final int savedActiveTexture, savedBinding;
    private boolean closed;

    private static boolean hasSamplerObjects() {
        Boolean supported = samplerObjectsSupported;
        if (supported == null) {
            var caps = GL.getCapabilities();
            supported = caps.OpenGL33 || caps.GL_ARB_sampler_objects;
            samplerObjectsSupported = supported;
        }
        return supported;
    }

    public static void clearCache() {
        FILTER_CACHE.clear();
    }

    private WorldParticleTextureSampling(ResourceLocation texture) {
        textureId=Minecraft.getInstance().getTextureManager().getTexture(texture).getId();
        boolean diag = dev.capsulearena.util.ArenaTestFlags.captureDiagnostics()
                || dev.capsulearena.test.ArenaWorldSamplerClientTest.isRendering();
        if (!diag) {
            int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            int binding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            try {
                GlStateManager._bindTexture(textureId);
                int sId = hasSamplerObjects() ? GL11.glGetInteger(GL33.GL_SAMPLER_BINDING) : 0;
                CachedTexFilter cached = sId == 0 ? FILTER_CACHE.get(textureId) : null;
                if (cached == null) {
                    int bMin = sId == 0 ? GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER)
                            : GL33.glGetSamplerParameteri(sId, GL11.GL_TEXTURE_MIN_FILTER);
                    int bMag = sId == 0 ? GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER)
                            : GL33.glGetSamplerParameteri(sId, GL11.GL_TEXTURE_MAG_FILTER);
                    int dMin = SourceWorldParticleSamplerPolicy.minFilter(
                            GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 1, GL11.GL_TEXTURE_WIDTH) > 0);
                    if (sId == 0) {
                        FILTER_CACHE.put(textureId, new CachedTexFilter(bMin, bMag, dMin));
                    }
                    beforeMin = bMin;
                    beforeMag = bMag;
                    drawMin = dMin;
                } else {
                    beforeMin = cached.beforeMin();
                    beforeMag = cached.beforeMag();
                    drawMin = cached.drawMin();
                }
                samplerId = sId;
                fastMode = true;
                savedActiveTexture = active;
                savedBinding = binding;
                if (samplerId == 0) {
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, drawMin);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, SourceWorldParticleSamplerPolicy.magFilter());
                } else {
                    GL33.glSamplerParameteri(samplerId, GL11.GL_TEXTURE_MIN_FILTER, drawMin);
                    GL33.glSamplerParameteri(samplerId, GL11.GL_TEXTURE_MAG_FILTER, SourceWorldParticleSamplerPolicy.magFilter());
                }
            } finally {
                GlStateManager._bindTexture(binding);
                GlStateManager._activeTexture(active);
            }
            return;
        }
        fastMode = false;
        savedActiveTexture = 0;
        savedBinding = 0;
        int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        int binding=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager._bindTexture(textureId);
            samplerId=hasSamplerObjects()?GL11.glGetInteger(GL33.GL_SAMPLER_BINDING):0;
            beforeMin=parameter(GL11.GL_TEXTURE_MIN_FILTER);
            beforeMag=parameter(GL11.GL_TEXTURE_MAG_FILTER);
            // D3D MIPFILTER is LINEAR as well. Don't fabricate missing source mip
            // levels or make single-level DynamicTexture objects incomplete.
            drawMin=SourceWorldParticleSamplerPolicy.minFilter(
                    GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D,1,GL11.GL_TEXTURE_WIDTH)>0);
            set(GL11.GL_TEXTURE_MIN_FILTER,drawMin);
            set(GL11.GL_TEXTURE_MAG_FILTER,SourceWorldParticleSamplerPolicy.magFilter());
        } finally {
            GlStateManager._bindTexture(binding);
            GlStateManager._activeTexture(active);
        }
    }

    public static WorldParticleTextureSampling open(ResourceLocation texture) {
        return new WorldParticleTextureSampling(texture);
    }
    public int textureId(){return textureId;}
    public int samplerId(){return samplerId;}
    public int drawMin(){return drawMin;}
    public int beforeMin(){return beforeMin;}
    public int beforeMag(){return beforeMag;}
    private int parameter(int name){return samplerId==0?GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,name):GL33.glGetSamplerParameteri(samplerId,name);}
    private void set(int name,int value){if(samplerId==0)GL11.glTexParameteri(GL11.GL_TEXTURE_2D,name,value);else GL33.glSamplerParameteri(samplerId,name,value);}

    @Override public void close() {
        if(closed)return;
        int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        int binding=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager._bindTexture(textureId);
            set(GL11.GL_TEXTURE_MIN_FILTER,beforeMin);
            set(GL11.GL_TEXTURE_MAG_FILTER,beforeMag);
            closed=true;
        } finally {
            GlStateManager._bindTexture(binding);
            GlStateManager._activeTexture(active);
        }
    }
}
