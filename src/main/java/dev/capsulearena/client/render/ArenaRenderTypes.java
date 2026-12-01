package dev.capsulearena.client.render;

import com.mojang.blaze3d.platform.GlConst;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * Custom {@link RenderType} definitions matching the original's CRenderer blend modes.
 * <p>
 * original D3D9 blend state origin (ZOA engine, {@code chunk_004.c CRenderer::Set*AlphaState}):
 * <ul>
 *   <li><b>Opaque</b>    — {@code ALPHABLENDENABLE=FALSE}, {@code ZENABLE=TRUE}, depth write ON.</li>
 *   <li><b>AlphaBlend</b> — {@code SRCBLEND=SRCALPHA(5)}, {@code DESTBLEND=INVSRCALPHA(6)}, {@code BLENDOP=ADD(1)}.
 *       Standard {@code SetDefaultAlphaState} / {@code SetScreenAlphaState}.</li>
 *   <li><b>Additive</b>  — {@code SRCBLEND=SRCALPHA(5)}, {@code DESTBLEND=ONE(2)}, {@code BLENDOP=ADD(1)}.
 *       {@code SetParticleAlphaState}: used for beam sabers, thruster glow, emissive effects.</li>
 *   <li><b>Modulated</b> — {@code SRCBLEND=DESTCOLOR(9)}, {@code DESTBLEND=ZERO(1)}.
 *       {@code SetMultiplyAlphaState}: multiply/darken shadow overlays.</li>
 * </ul>
 * <p>
 * All translucent/additive types disable depth write (matching D3D9 behaviour where transparent
 * passes do not write to the depth buffer). Opaque uses MC's built-in entitySolid.
 * <p>
 * Results are cached per texture to avoid creating duplicate RenderType objects.
 */
public final class ArenaRenderTypes {

    // ---- RenderType caches (one entry per unique texture ResourceLocation) ----
    private static final Map<ResourceLocation, RenderType> OPAQUE_CACHE      = new HashMap<>();
    private static final Map<ResourceLocation, RenderType> ALPHA_BLEND_CACHE = new HashMap<>();
    private static final Map<ResourceLocation, RenderType> TERRAIN_DECAL_CACHE = new HashMap<>();

    /** C25AB0 sets D3DRS_ZWRITEENABLE(14)=0 for its identity-world terrain pass. */
    public static RenderType terrainDecal(ResourceLocation texture) {
        return TERRAIN_DECAL_CACHE.computeIfAbsent(texture,key->RenderType.create("capsulearena_terrain_decal",
                DefaultVertexFormat.NEW_ENTITY,VertexFormat.Mode.QUADS,256,false,true,
                RenderType.CompositeState.builder()
                        .setTextureState(new RenderStateShard.TextureStateShard(key,false,false))
                        .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                        .setTransparencyState(TERRAIN_DECAL_TRANSPARENCY)
                        .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                        .setCullState(RenderStateShard.NO_CULL).setLightmapState(RenderStateShard.LIGHTMAP)
                        .setOverlayState(RenderStateShard.OVERLAY)
                        .setOutputState(new RenderStateShard.OutputStateShard("arena_terrain_depth_observer",()->{
                            // Some loader versions invoke output setup before
                            // the write-mask shard. Enforce the source-required
                            // mask at the actual pass boundary before sampling.
                            RenderSystem.depthMask(false);
                            if(dev.capsulearena.util.ArenaTestFlags.captureDiagnostics())dev.capsulearena.test.ArenaTerrainDecalClientTest.observeGpuDepthWrite(
                                    org.lwjgl.opengl.GL11.glGetBoolean(org.lwjgl.opengl.GL11.GL_DEPTH_WRITEMASK));
                        },()->{})).createCompositeState(false)));
    }
    // Emission is source-authored/static or a discrete OBS write. Alpha/fade is
    // vertex data, NOT a cache key, so continuous fading cannot grow this cache.
    private record ShaderPackModelKey(ResourceLocation texture, boolean sorted, SourceNodeRenderPolicy policy) {}
    private static final Map<ShaderPackModelKey, RenderType> SHADER_PACK_MODEL_CACHE = new HashMap<>();
    private record ModelKey(ResourceLocation texture,boolean sorted,float r,float g,float b,SourceNodeRenderPolicy policy) {}
    private static final Map<ModelKey,RenderType> MODEL_CACHE=new HashMap<>();
    private static final Map<ResourceLocation, RenderType> ADDITIVE_CACHE    = new HashMap<>();
    private static final Map<ResourceLocation, RenderType> MODULATED_CACHE   = new HashMap<>();
    private static final Map<ResourceLocation, RenderType> DARKEN_CACHE      = new HashMap<>();
    private static final Map<ResourceLocation, RenderType> BRIGHTEN_CACHE    = new HashMap<>();

    private static final RenderStateShard.TransparencyStateShard PARTICLE_ADDITIVE_TRANSPARENCY =
            sourceTransparency("capsulearena_particle_additive", GlConst.GL_SRC_ALPHA, GlConst.GL_ONE, GlConst.GL_FUNC_ADD);
    private static final RenderStateShard.TransparencyStateShard TERRAIN_DECAL_TRANSPARENCY =
            sourceTransparency("capsulearena_terrain_decal_alpha", GlConst.GL_SRC_ALPHA,
                    GlConst.GL_ONE_MINUS_SRC_ALPHA, GlConst.GL_FUNC_ADD);
    private static final RenderStateShard.TransparencyStateShard MULTIPLY_TRANSPARENCY =
            sourceTransparency("capsulearena_multiply", GlConst.GL_DST_COLOR, GlConst.GL_ZERO, GlConst.GL_FUNC_ADD);
    private static final RenderStateShard.TransparencyStateShard DARKEN_TRANSPARENCY =
            sourceTransparency("capsulearena_darken", GlConst.GL_ONE, GlConst.GL_ONE, GlConst.GL_MIN);
    private static final RenderStateShard.TransparencyStateShard BRIGHTEN_TRANSPARENCY =
            sourceTransparency("capsulearena_brighten", GlConst.GL_ONE, GlConst.GL_ONE, GlConst.GL_MAX);

    private ArenaRenderTypes() {}

    // =========================================================================
    // Public factory methods
    // =========================================================================

    /**
     * Opaque render type — equivalent to MC's {@code RenderType.entitySolid}.
     * <p>
     * D3D9: {@code ALPHABLENDENABLE=FALSE}, depth write ON, {@code D3DCULL_CCW}.
     * This is original DrawStyle 0 (Regular).
     *
     * @param texture ResourceLocation of the texture to bind
     * @return cached or new RenderType
     */
    public static RenderType opaque(ResourceLocation texture) {
        return OPAQUE_CACHE.computeIfAbsent(texture, RenderType::entitySolid);
    }

    /**
     * Alpha-blend render type — standard SRC_ALPHA / ONE_MINUS_SRC_ALPHA.
     * <p>
     * D3D9 equivalent: {@code CRenderer::SetDefaultAlphaState}:
     * <pre>
     *   D3DRS_ALPHABLENDENABLE = TRUE
     *   D3DRS_SRCBLEND         = D3DBLEND_SRCALPHA    (5)
     *   D3DRS_DESTBLEND        = D3DBLEND_INVSRCALPHA (6)
     *   D3DRS_BLENDOP          = D3DBLENDOP_ADD       (1)
     * </pre>
     * Depth write is disabled so translucent geometry does not occlude itself.
     * Used for original DrawStyle 1: visor glass, cockpit windows, translucent armour.
     *
     * @param texture ResourceLocation of the texture to bind
     * @return cached or new RenderType
     */
    public static RenderType alphaBlend(ResourceLocation texture) {
        return ALPHA_BLEND_CACHE.computeIfAbsent(texture, ArenaRenderTypes::buildAlphaBlend);
    }

    /**
     * Additive render type — SRC_ALPHA source, ONE destination (colour accumulates).
     * <p>
     * D3D9 equivalent: {@code CRenderer::SetParticleAlphaState}:
     * <pre>
     *   D3DRS_ALPHABLENDENABLE = TRUE
     *   D3DRS_SRCBLEND         = D3DBLEND_SRCALPHA (5)
     *   D3DRS_DESTBLEND        = D3DBLEND_ONE      (2)
     *   D3DRS_BLENDOP          = D3DBLENDOP_ADD    (1)
     * </pre>
     * Order-independent: additive compositing does not require back-to-front sorting.
     * Depth write OFF to avoid z-fighting with underlying opaque geometry.
     * Used for original DrawStyle 3: beam sabers, thruster glow, camera/sensor illumination.
     *
     * @param texture ResourceLocation of the texture to bind
     * @return cached or new RenderType
     */
    public static RenderType additive(ResourceLocation texture) {
        return ADDITIVE_CACHE.computeIfAbsent(texture, ArenaRenderTypes::buildAdditive);
    }

    /**
     * Modulated (multiply) render type — destination colour × source colour.
     * <p>
     * D3D9 equivalent: {@code CRenderer::SetMultiplyAlphaState}:
     * <pre>
     *   D3DRS_ALPHABLENDENABLE = TRUE
     *   D3DRS_SRCBLEND         = D3DBLEND_DESTCOLOR (9)
     *   D3DRS_DESTBLEND        = D3DBLEND_ZERO      (1)
     * </pre>
     * Note: GL_DST_COLOR / GL_ZERO is the OpenGL equivalent of D3D's
     * DESTCOLOR × ZERO multiply blend.
     * Depth write OFF (modulated surfaces are inherently blended).
     * Used for original DrawStyle 2: shadow overlays, darkening decals.
     *
     * @param texture ResourceLocation of the texture to bind
     * @return cached or new RenderType
     */
    public static RenderType modulated(ResourceLocation texture) {
        return MODULATED_CACHE.computeIfAbsent(texture, ArenaRenderTypes::buildModulated);
    }

    /** Normal CNode queue flags 0/2: blend 5/6, GREATER ref8 and z-write enabled. */
    public static RenderType sourceModel(ResourceLocation texture,boolean sorted) {
        return sourceModel(texture,sorted,0,0,0);
    }

    public static RenderType sourceModel(ResourceLocation texture,boolean sorted,float r,float g,float b) {
        return sourceModel(texture,sorted,r,g,b,SourceNodeRenderPolicy.DEFAULT);
    }

    public static RenderType sourceModel(ResourceLocation texture,boolean sorted,float r,float g,float b,SourceNodeRenderPolicy policy) {
        if(dev.capsulearena.client.compat.ShaderPackCompat.shadowPass()
                ||(dev.capsulearena.client.compat.ShaderPackCompat.worldPass()
                        &&dev.capsulearena.client.renderer.UnitMeshRenderer.isInWorldRender()))
            return shaderPackModel(texture,sorted,policy);
        return MODEL_CACHE.computeIfAbsent(new ModelKey(texture,sorted,r,g,b,policy),key->{
            var state=RenderType.CompositeState.builder()
                    .setTextureState(new RenderStateShard.TextureStateShard(key.texture(),false,false))
                    .setShaderState(new RenderStateShard.ShaderStateShard(()->{
                        var shader=dev.capsulearena.client.ArenaShaders.modelMaterialShader();
                        if(shader!=null)shader.safeGetUniform("MaterialEmission").set(key.r(),key.g(),key.b());
                        return shader;
                    }))
                    .setTransparencyState(new RenderStateShard.TransparencyStateShard("arena_source_model_default",()->{
                        RenderSystem.enableBlend();RenderSystem.blendEquation(GlConst.GL_FUNC_ADD);
                        int source=switch(key.policy().blend()) {
                            case NORMAL -> GlConst.GL_SRC_ALPHA;
                            // Native D3DBLEND10 is INVDESTCOLOR, not INVSRCCOLOR.
                            case SCREEN -> org.lwjgl.opengl.GL11.GL_ONE_MINUS_DST_COLOR;
                            case ADDITIVE -> GlConst.GL_ONE;
                        };
                        int destination=key.policy().blend()==SourceNodeRenderPolicy.Blend.NORMAL
                                ?GlConst.GL_ONE_MINUS_SRC_ALPHA:GlConst.GL_ONE;
                        RenderSystem.blendFunc(source,destination);
                        if(dev.capsulearena.util.ArenaTestFlags.captureDiagnostics())dev.capsulearena.test.ArenaNodePassClientChecks.observeSetup(key.policy());
                        if(dev.capsulearena.util.ArenaTestFlags.captureDiagnostics())dev.capsulearena.test.ArenaDeliveryClientTest.observeSourceModelBlendSetup();
                    },()->{RenderSystem.defaultBlendFunc();RenderSystem.disableBlend();}))
                    .setWriteMaskState(RenderStateShard.COLOR_DEPTH_WRITE)
                    .setCullState(key.policy().cull()?RenderStateShard.CULL:RenderStateShard.NO_CULL).setLightmapState(RenderStateShard.LIGHTMAP)
                    .setOutputState(new RenderStateShard.OutputStateShard("capsulearena_node_pass_observation",()->{
                        if(dev.capsulearena.util.ArenaTestFlags.captureDiagnostics())dev.capsulearena.test.ArenaNodePassClientChecks.observeGpu(key.texture(),key.policy());
                    },()->{}))
                    .setOverlayState(RenderStateShard.OVERLAY).createCompositeState(true);
            return RenderType.create("capsulearena_model_material_"+(key.sorted()?"alpha":"ordinary")+"_"+key.policy().blend()+"_"+key.policy().cull(),
                    DefaultVertexFormat.NEW_ENTITY,VertexFormat.Mode.QUADS,256,true,key.sorted(),state);
        });
    }

    /**
     * A model part while a shader pack draws the world or its shadow map: the vanilla entity type of the same kind,
     * which the pack replaces with its own entity programs (see {@link dev.capsulearena.client.compat.ShaderPackCompat}).
     * The pack does the diffuse lighting and alpha test. The unit renderer submits the source
     * material's independent emission term through the pack's eyes layer.
     */
    private static RenderType shaderPackModel(ResourceLocation texture,boolean sorted,SourceNodeRenderPolicy policy) {
        // Submit model meshes with VertexFormat.Mode.TRIANGLES (3 vertices per triangle, sortOnUpload=false)
        // so shader packs preserve per-vertex normals and smooth tangents rather than overwriting degenerate
        // quad normals in fillExtendedData(4).
        return SHADER_PACK_MODEL_CACHE.computeIfAbsent(new ShaderPackModelKey(texture, sorted, policy), key -> {
            var builder = RenderType.CompositeState.builder()
                    .setTextureState(new RenderStateShard.TextureStateShard(key.texture(), false, false));
            String suffix;
            if (key.policy().blend() != SourceNodeRenderPolicy.Blend.NORMAL) {
                suffix = "translucent_emissive";
                builder.setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER)
                        .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                        .setCullState(RenderStateShard.NO_CULL)
                        .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                        .setOverlayState(RenderStateShard.OVERLAY);
            } else if (key.sorted()) {
                suffix = key.policy().cull() ? "translucent" : "translucent_nocull";
                builder.setShaderState(RenderStateShard.RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                        .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                        .setCullState(key.policy().cull() ? RenderStateShard.CULL : RenderStateShard.NO_CULL)
                        .setLightmapState(RenderStateShard.LIGHTMAP)
                        .setOverlayState(RenderStateShard.OVERLAY);
            } else {
                suffix = key.policy().cull() ? "cutout" : "cutout_nocull";
                builder.setShaderState(key.policy().cull()
                                ? RenderStateShard.RENDERTYPE_ENTITY_CUTOUT_SHADER
                                : RenderStateShard.RENDERTYPE_ENTITY_CUTOUT_NO_CULL_SHADER)
                        .setTransparencyState(RenderStateShard.NO_TRANSPARENCY)
                        .setCullState(key.policy().cull() ? RenderStateShard.CULL : RenderStateShard.NO_CULL)
                        .setLightmapState(RenderStateShard.LIGHTMAP)
                        .setOverlayState(RenderStateShard.OVERLAY);
            }
            return RenderType.create("capsulearena_shader_pack_model_" + suffix,
                    DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.TRIANGLES, 1536, false, false,
                    builder.createCompositeState(false));
        });
    }

    /**
     * Darken render type matching {@code CRenderer::SetDarkenAlphaState}.
     *
     * @param texture ResourceLocation of the texture to bind
     * @return cached or new RenderType
     */
    public static RenderType darken(ResourceLocation texture) {
        return DARKEN_CACHE.computeIfAbsent(texture, ArenaRenderTypes::buildDarken);
    }

    /**
     * Brighten render type matching {@code CRenderer::SetLightenAlphaState}.
     *
     * @param texture ResourceLocation of the texture to bind
     * @return cached or new RenderType
     */
    public static RenderType brighten(ResourceLocation texture) {
        return BRIGHTEN_CACHE.computeIfAbsent(texture, ArenaRenderTypes::buildBrighten);
    }

    /**
     * Returns the appropriate RenderType for a given {@link BlendMode} and texture.
     * Convenience dispatch that covers all four supported modes.
     *
     * @param mode    the desired blend mode
     * @param texture the texture to bind
     * @return appropriate RenderType
     */
    public static RenderType forBlendMode(BlendMode mode, ResourceLocation texture) {
        return switch (mode) {
            case OPAQUE    -> opaque(texture);
            case ALPHA_BLEND -> alphaBlend(texture);
            case ADDITIVE  -> additive(texture);
            case MODULATED -> modulated(texture);
            case DARKEN    -> darken(texture);
            case BRIGHTEN  -> brighten(texture);
        };
    }

    /**
     * Clears all cached RenderType entries.
     * Should be called on resource reload ({@code ArenaResourceReloadListener}).
     */
    public static void clearCaches() {
        OPAQUE_CACHE.clear();
        ALPHA_BLEND_CACHE.clear();
        TERRAIN_DECAL_CACHE.clear();
        SHADER_PACK_MODEL_CACHE.clear();
        MODEL_CACHE.clear();
        ADDITIVE_CACHE.clear();
        MODULATED_CACHE.clear();
        DARKEN_CACHE.clear();
        BRIGHTEN_CACHE.clear();
        dev.capsulearena.vfx.WorldParticleTextureSampling.clearCache();
        TextureResolver.clearCaches();
    }

    // =========================================================================
    // RenderType builders
    // =========================================================================

    /**
     * Build the alpha-blend RenderType.
     * Uses MC's {@code entityTranslucent} as its base so the entity shader
     * (which handles overlay/hurt flash and packed light) is applied correctly.
     * Depth write is forced OFF via {@link RenderStateShard.WriteMaskStateShard}.
     */
    private static RenderType buildAlphaBlend(ResourceLocation texture) {
        // entityTranslucent already uses SRC_ALPHA / ONE_MINUS_SRC_ALPHA and disables
        // depth write — it is a direct match for the original's SetDefaultAlphaState.
        return RenderType.entityTranslucent(texture);
    }

    /**
     * Build the additive RenderType.
     * <p>
     * Uses a custom {@link RenderType.CompositeState} with:
     * <ul>
     *   <li>Texture: the provided texture, blur OFF, mipmap OFF</li>
     *   <li>Shader: entityCutout (entity shader with alpha test support)</li>
     *   <li>Transparency: additive (SRC_ALPHA, ONE) matching D3D DESTBLEND=ONE</li>
     *   <li>WriteMask: color-only (no depth write, matching D3D ZWRITEENABLE=FALSE)</li>
     *   <li>Cull: disabled — backfaces visible for glow/beam meshes</li>
     *   <li>Lightmap: enabled — uses the emissive override light level</li>
     * </ul>
     */
    private static RenderType buildAdditive(ResourceLocation texture) {
        RenderType.CompositeState state = RenderType.CompositeState.builder()
                // Bind the texture (no blur/mipmap for sharp original textures)
                .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                // Use the standard entity cutout shader (supports overlay + lightmap)
                .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_CUTOUT_SHADER)
                // Additive blend: SRC_ALPHA * src + ONE * dst
                // D3D9: SRCBLEND=D3DBLEND_SRCALPHA(5), DESTBLEND=D3DBLEND_ONE(2)
                .setTransparencyState(PARTICLE_ADDITIVE_TRANSPARENCY)
                // Depth write OFF — additive layers must not overwrite the depth buffer
                .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                // Cull OFF — beam sabers and glow effects are double-sided meshes
                .setCullState(RenderStateShard.NO_CULL)
                // Lightmap ON — allows 0x00F000F0 full-bright override for emissive parts
                .setLightmapState(RenderStateShard.LIGHTMAP)
                // Overlay ON — preserves entity hurt flash support
                .setOverlayState(RenderStateShard.OVERLAY)
                .createCompositeState(false);

        return RenderType.create(
                "capsulearena_additive",
                DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.QUADS,
                // Buffer size: ~512 quads worth (4 verts × 4 bytes per component × ~8 attrs)
                256,
                // sort on upload: false — additive is order-independent
                false,
                // needs sorting: false
                false,
                state
        );
    }

    /**
     * Build the modulated (multiply) RenderType.
     * <p>
     * Uses a custom {@link RenderType.CompositeState} with:
     * <ul>
     *   <li>Texture: the provided texture</li>
     *   <li>Shader: entityCutout</li>
     *   <li>Transparency: multiply (DST_COLOR, ZERO) — GL equivalent of D3D DESTCOLOR/ZERO</li>
     *   <li>WriteMask: color-only</li>
     *   <li>Cull: back-faces culled (standard for multiply shadow overlays)</li>
     * </ul>
     * Note: There is no built-in MC shard for multiply blending.
     * {@code MULTIPLY_TRANSPARENCY} is a custom shard wrapping GL DST_COLOR/ZERO.
     */
    private static RenderType buildModulated(ResourceLocation texture) {
        RenderType.CompositeState state = RenderType.CompositeState.builder()
                .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_CUTOUT_SHADER)
                // Multiply blend: DESTCOLOR * src + ZERO * dst
                // D3D9: SRCBLEND=D3DBLEND_DESTCOLOR(9), DESTBLEND=D3DBLEND_ZERO(1)
                // GL equivalent: glBlendFunc(GL_DST_COLOR, GL_ZERO)
                .setTransparencyState(MULTIPLY_TRANSPARENCY)
                .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                .setCullState(RenderStateShard.CULL)
                .setLightmapState(RenderStateShard.LIGHTMAP)
                .setOverlayState(RenderStateShard.OVERLAY)
                .createCompositeState(false);

        return RenderType.create(
                "capsulearena_modulated",
                DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.QUADS,
                256,
                false,
                false,
                state
        );
    }

    private static RenderType buildDarken(ResourceLocation texture) {
        return buildMinMaxBlend("capsulearena_darken", texture, DARKEN_TRANSPARENCY);
    }

    private static RenderType buildBrighten(ResourceLocation texture) {
        return buildMinMaxBlend("capsulearena_brighten", texture, BRIGHTEN_TRANSPARENCY);
    }

    private static RenderType buildMinMaxBlend(
            String name,
            ResourceLocation texture,
            RenderStateShard.TransparencyStateShard transparency) {
        RenderType.CompositeState state = RenderType.CompositeState.builder()
                .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                .setShaderState(RenderStateShard.RENDERTYPE_ENTITY_CUTOUT_SHADER)
                .setTransparencyState(transparency)
                .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                .setCullState(RenderStateShard.CULL)
                .setLightmapState(RenderStateShard.LIGHTMAP)
                .setOverlayState(RenderStateShard.OVERLAY)
                .createCompositeState(false);

        return RenderType.create(
                name,
                DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.QUADS,
                256,
                false,
                false,
                state
        );
    }

    private static RenderStateShard.TransparencyStateShard sourceTransparency(
            String name,
            int srcFactor,
            int dstFactor,
            int equation) {
        return new RenderStateShard.TransparencyStateShard(name, () -> {
            RenderSystem.enableBlend();
            RenderSystem.blendEquation(equation);
            RenderSystem.blendFunc(srcFactor, dstFactor);
        }, () -> {
            RenderSystem.disableBlend();
            RenderSystem.blendEquation(GlConst.GL_FUNC_ADD);
            RenderSystem.defaultBlendFunc();
        });
    }
}
