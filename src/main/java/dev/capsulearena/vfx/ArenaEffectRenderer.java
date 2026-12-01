package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.blaze3d.platform.GlConst;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.client.ArenaTextureManager;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.client.render.TextureResolver;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Renders all live particles from all active {@link ArenaEffect} instances.
 * <p>
 * Rendering follows MC's own particle pipeline (SingleQuadParticle):
 * <ul>
 *   <li>Compute camera-relative positions (worldPos - cameraPos).</li>
 *   <li>Billboard quads via camera.rotation() quaternion (JOML rotate).</li>
 *   <li>addVertex(x, y, z) without matrix — the shader's ModelViewMat
 *       (frustumMatrix = camera rotation) handles world→view transform.</li>
 *   <li>No PoseStack, no ModelView manipulation.</li>
 * </ul>
 * <p>
 * Blend modes match the ZOA engine contract from {@code zoa_graphics/chunk_004.c}.
 * <p>
 * Reference: {@code CParticleEmitter::Render @ zoa_graphics/chunk_004.c},
 * MC's {@code SingleQuadParticle.renderRotatedQuad}.
 */
public final class ArenaEffectRenderer {

    private static final Logger LOGGER = LoggerFactory.getLogger(ArenaEffectRenderer.class);

    /** Render call counter for throttled diagnostics. */
    private static int renderCallCount = 0;

    /** Mesh emitter diagnostics are throttled independently from draw diagnostics. */
    private static int skippedMeshEmitterLogCount = 0;

    /** Missing source mesh models are cached so the renderer does not log every frame. */
    private static final Set<String> unavailableMeshModels = new HashSet<>();

    /** Monotonic bare-metal telemetry: model-backed mesh-particle draw submissions. */
    private static long renderedMeshParticleDrawCount;

    /** Per-source-model telemetry so a bare-metal proof cannot pass on unrelated mesh draws. */
    private static final Map<String, Long> renderedMeshParticleDrawCountByModel = new HashMap<>();

    /** Last source-Y-axis rotation probe submitted for each mesh particle model. */
    private static final Map<String, MeshRotationProbe> meshRotationProbeByModel = new HashMap<>();
    private static final Map<Integer,Boolean> spriteCullDisabledByEffect=new HashMap<>();
    private static final Map<Integer,Boolean> spriteFogDisabledByEffect=new HashMap<>();

    /** Fullbright packed light value (sky=15, block=15). */
    private static final int FULLBRIGHT = 0x00F000F0;
    private static final int[] QUAD_CORNER_ORDER = {1, 3, 2, 0};

    private ArenaEffectRenderer() {}

    /** C00960 constructs a mesh emitter and calls C42240/Model::Load before
     * it can ever submit a particle. Prepare only those direct dependencies;
     * this neither creates particles nor claims composite-child readiness. */
    public record DirectAssetPreparation(long preparedAtNanos,java.util.List<String> meshModels,
            java.util.List<String> materialTextures,java.util.List<String> unavailableAssets,
            java.util.List<String> sourceEmptyModels) {}
    public static DirectAssetPreparation prepareDirectAssets(ArenaEffectDef definition) {
        var models=new java.util.LinkedHashSet<String>();
        var textures=new java.util.LinkedHashSet<ResourceLocation>();
        var unavailable=new java.util.ArrayList<String>();var emptyModels=new java.util.ArrayList<String>();
        for(var emitter:definition.emitters) {
            if(emitter.emitterType!=ArenaEmitterDef.EmitterType.MESH)continue;
            String name=normalizedMeshModelName(emitter.meshModelName);
            if(name.isBlank())continue; // native empty-name warning does not authorize an invented mesh
            name=dev.capsulearena.data.SourceAssetNamespace.effectMeshFilename(definition.sourcePath,name);
            models.add(name); // another emitter may use a different fallback material texture
            var model=ArenaModelManager.getModel(ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/models/")+name));
            if(model==null){unavailable.add("model:"+name);continue;}
            if(model.getMeshBones().isEmpty())emptyModels.add(name); // plain CModel must not instantiate embedded OBS children
            for(var bone:model.getMeshBones())for(var group:bone.meshGroups)textures.add(meshGroupTexture(definition,emitter,group));
        }
        for(var texture:textures)if(!ArenaTextureManager.ensureRegisteredIfAvailable(texture))unavailable.add("texture:"+texture);
        return new DirectAssetPreparation(System.nanoTime(),java.util.List.copyOf(models),
                textures.stream().map(Object::toString).toList(),java.util.List.copyOf(unavailable),java.util.List.copyOf(emptyModels));
    }

    // =========================================================================
    // Main render entry point
    // Called from ArenaEffectManager.render()
    // =========================================================================

    /**
     * Render all live particles from the provided effect collection.
     * <p>
     * Matches MC's ParticleEngine.render() approach:
     * - RenderSystem.getModelViewMatrix() already contains frustumMatrix (camera rotation)
     * - Vertex positions are camera-relative (worldPos - cameraPos)
     * - addVertex(x, y, z) without any matrix transform
     * - drawWithShader() applies frustumMatrix + projection via shader uniforms
     *
     * @param effects     collection of active effects to render
     * @param camera      active camera (used for billboard orientation and position offset)
     * @param partialTick partial tick for interpolation
     */
    public static void render(Collection<ArenaEffect> effects,
                              Camera camera,
                              float partialTick) {
        if (effects.isEmpty()) return;

        renderCallCount++;
        if (LOGGER.isDebugEnabled() && (renderCallCount <= 3 || renderCallCount % 60 == 0)) {
            int totalParticles = 0;
            for (ArenaEffect e : effects) totalParticles += e.activeParticleCount();
            LOGGER.debug("[ArenaEffectRenderer] render(): effects={} particles={} frame={}",
                    effects.size(), totalParticles, renderCallCount);
        }

        Vec3 camPos = camera.getPosition();
        Quaternionf camQuat = camera.rotation();

        ParticlePassState previous = ParticlePassState.capture(ArenaShaders.particleAlphaTestShader());
        try {
            // Native vertices own their RGBA. Never inherit the preceding
            // pass's ColorModulator (including zero alpha) or scene lighting.
            RenderSystem.setShaderColor(1, 1, 1, 1);
            if (ArenaShaders.particleAlphaTestShader() == null) {
                // Only the vanilla startup fallback consumes a lightmap. The
                // source shader is unlit; preserve the caller's slot otherwise.
                Minecraft.getInstance().gameRenderer.lightTexture().turnOnLightLayer();
            }
            RenderSystem.enableBlend();
            RenderSystem.disableCull();
            Tesselator tesselator = Tesselator.getInstance();
            ArenaParticleDrawPlan drawPlan = ArenaParticleDrawPlan.compile(effects);
            dev.capsulearena.test.ArenaGlobalLightClientTest.prepareFrame(drawPlan);
            dev.capsulearena.test.ArenaContactAudioClientTest.prepareImpactFrame(drawPlan);
            dev.capsulearena.test.ArenaImpactClientChecks.prepareFrame(drawPlan);
            dev.capsulearena.test.ArenaDestructionClientTest.prepareParticleFrame(drawPlan);
            for (ArenaParticleDrawPlan.Batch batch : drawPlan.batches()) {
                ArenaEffect effect = batch.effect();
                dev.capsulearena.test.ArenaDeliveryClientTest.afterShieldFacePass(effect.effectId);
                if(dev.capsulearena.test.ArenaDeliveryClientTest.suppressShieldFaceForDiagnostic(effect))continue;
                dev.capsulearena.test.ArenaDeliveryClientTest.beforeShieldFacePass(effect);
                Vec3 effectPos = effect.getInterpolatedPosition(partialTick);
                dev.capsulearena.test.ArenaBareMetalEffectParentTest.observeRender(effect, effectPos);
                dev.capsulearena.test.ArenaBareMetalBoostVfxFramebufferTest.observeEffectRender(
                        effect, effectPos);
                dev.capsulearena.test.ArenaImpactClientChecks.beforeBatch(effect,batch.emitterIndex());
                dev.capsulearena.test.ArenaDestructionClientTest.beforeEmitter(effect,batch.emitterIndex());
                dev.capsulearena.test.ArenaCreateFangClientTest.beforeParticleBatch(effect,batch.emitterIndex());
                dev.capsulearena.test.ArenaGlobalLightClientTest.beforeEmitter(effect,batch.emitterIndex());
                dev.capsulearena.test.ArenaContactAudioClientTest.beforeImpactEmitter(effect,batch.emitterIndex());
                dev.capsulearena.test.ArenaSwordLightAdmissionClientTest.beforeParticleEmitter(effect,batch.emitterIndex());
                renderEmitter(effect, batch.emitter(), effectPos,
                        tesselator, camPos, camQuat, partialTick);
                dev.capsulearena.test.ArenaSwordLightAdmissionClientTest.afterParticleEmitter();
                dev.capsulearena.test.ArenaImpactClientChecks.afterBatch();
                dev.capsulearena.test.ArenaDestructionClientTest.afterEmitter();
                dev.capsulearena.test.ArenaCreateFangClientTest.afterParticleBatch();
                dev.capsulearena.test.ArenaGlobalLightClientTest.afterEmitter();
                dev.capsulearena.test.ArenaContactAudioClientTest.afterImpactEmitter();
            }
        } finally {
            dev.capsulearena.test.ArenaDeliveryClientTest.afterShieldFacePass(-1);
            // Defaults are not the caller's state. Restore actual GL bindings
            // as well as RenderSystem's managed texture/shader handles.
            previous.restore();
        }
    }

    private record ParticlePassState(boolean blend, boolean depth, boolean write, boolean cull,
                                     int srcRgb, int dstRgb, int srcAlpha, int dstAlpha,
                                     int equationRgb, int equationAlpha, float[] color,
                                     ShaderInstance shader, int texture0, int texture2,
                                     int activeTexture, int activeBinding, int binding0, int binding2,
                                     int program, ShaderInstance particleShader, float alphaRef) {
        static ParticlePassState capture(ShaderInstance particleShader) {
            int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            int binding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            int binding0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GlStateManager._activeTexture(GL13.GL_TEXTURE2);
            int binding2 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GlStateManager._activeTexture(active);
            var uniform = particleShader == null ? null : particleShader.getUniform("AlphaRef");
            return new ParticlePassState(GL11.glIsEnabled(GL11.GL_BLEND),
                    GL11.glIsEnabled(GL11.GL_DEPTH_TEST), GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK),
                    GL11.glIsEnabled(GL11.GL_CULL_FACE), GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_RGB), GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),
                    GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA), GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB),
                    GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA), RenderSystem.getShaderColor().clone(),
                    RenderSystem.getShader(), RenderSystem.getShaderTexture(0), RenderSystem.getShaderTexture(2),
                    active, binding, binding0, binding2, GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM),
                    particleShader, uniform == null ? 0 : uniform.getFloatBuffer().get(0));
        }

        void restore() {
            if (particleShader != null) particleShader.safeGetUniform("AlphaRef").set(alphaRef);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderTexture(0, texture0);
            RenderSystem.setShaderTexture(2, texture2);
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            GL20.glBlendEquationSeparate(equationRgb, equationAlpha);
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(write);
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            GlStateManager._activeTexture(GL13.GL_TEXTURE0); GlStateManager._bindTexture(binding0);
            GlStateManager._activeTexture(GL13.GL_TEXTURE2); GlStateManager._bindTexture(binding2);
            GlStateManager._activeTexture(activeTexture); GlStateManager._bindTexture(activeBinding);
            GlStateManager._glUseProgram(program);
        }
    }

    // =========================================================================
    // Per-emitter rendering — all particles batched into one draw call
    // Mirrors MC's SingleQuadParticle.renderRotatedQuad() approach exactly
    // =========================================================================

    private static void renderEmitter(ArenaEffect effect,
                                      ArenaEmitter emitter,
                                      Vec3 effectWorldPos,
                                      Tesselator tesselator,
                                      Vec3 camPos,
                                      Quaternionf camQuat, float partialTick) {
        ArenaEmitterDef def = emitter.def;

        if (def.emitterType == ArenaEmitterDef.EmitterType.MESH) {
            renderMeshEmitter(effect, emitter, effectWorldPos, tesselator, camPos);
            return;
        }

        ResourceLocation texLoc = TextureResolver.resolveEffect(effect.def.sourcePath, def.textureName);
        if (texLoc == null || !ArenaTextureManager.ensureRegisteredIfAvailable(texLoc)) {
            if (renderCallCount <= 5) {
                LOGGER.warn("[ArenaEffectRenderer] skipped emitter with unavailable texture '{}'", def.textureName);
            }
            return;
        }

        // Set blend mode matching ZOA engine draw style
        applyBlendMode(def.drawStyle);
        applyDepthState(def);
        // C435B0 uses D3DCULL_NONE for every Sprite callback. A preceding mesh
        // emitter may have enabled culling; Sprite state must be self-contained.
        RenderSystem.disableCull();
        if (dev.capsulearena.util.ArenaTestFlags.captureDiagnostics()) {
            spriteCullDisabledByEffect.put(effect.effectId,
                    !org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_CULL_FACE));
        }

        // Source unlit colour and per-emitter alpha ref, matching
        // CRenderer::SetAlphaTest(ALPHAFUNC_GREATER, ALPHAREF).
        ShaderInstance shader = ArenaShaders.particleAlphaTestShader();
        if (shader != null) {
            RenderSystem.setShader(() -> shader);
            shader.safeGetUniform("AlphaRef").set(alphaRefThreshold(def));
        } else {
            RenderSystem.setShader(GameRenderer::getParticleShader);
        }
        RenderSystem.setShaderTexture(0, texLoc);

        if (LOGGER.isDebugEnabled() && renderCallCount <= 3) {
            var activeShader = RenderSystem.getShader();
            LOGGER.debug("[ArenaEffectRenderer] shader={} tex={} drawStyle={}",
                    activeShader != null ? activeShader.getName() : "NULL", texLoc, def.drawStyle);
        }

        BufferBuilder vertexBuf = tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);

        ArenaLiveParticle[] particles = emitter.getParticles();
        var spriteFrame = SourceSpriteRenderAdapter.prepare(effect, def,
                SourceSpriteRenderAdapter.context(effect, def, camPos, camQuat, partialTick));
        boolean needsQuadArray = dev.capsulearena.util.ArenaTestFlags.captureDiagnostics()
                || dev.capsulearena.test.ArenaStreakSubmissionTrace.active()
                || dev.capsulearena.test.ArenaImpactClientChecks.needsQuadObservation()
                || dev.capsulearena.test.ArenaCreateFangClientTest.needsQuadObservation();
        float[] drawMatrix = needsQuadArray ? null : SourceSpriteRenderAdapter.drawMatrix(effect, spriteFrame);
        double camX = camPos.x, camY = camPos.y, camZ = camPos.z;
        int emittedCount = 0;

        for (ArenaLiveParticle particle : particles) {
            if (!particle.alive) continue;
            emittedCount++;

            if (!needsQuadArray) {
                SourceSpriteRenderAdapter.emitQuad(vertexBuf, def, particle, spriteFrame, drawMatrix, camX, camY, camZ, FULLBRIGHT);
                continue;
            }

            var quad = SourceSpriteRenderAdapter.build(def, particle, spriteFrame);
            dev.capsulearena.test.ArenaStreakSubmissionTrace.sprite(effect,emitter,particle,spriteFrame,quad);
            dev.capsulearena.test.ArenaImpactClientChecks.observeConstructorQuad(effect,particle,quad);
            dev.capsulearena.test.ArenaCreateFangClientTest.observeParticleQuad(effect,particle,quad);
            if (dev.capsulearena.util.ArenaTestFlags.captureDiagnostics()) {
                dev.capsulearena.test.ArenaDeliveryClientTest.observeShieldSpriteDraw(effect, def, quad);
            }
            // Native buffer order is LL, LR, UL, UR; preserve the existing GL
            // quad winding while consuming the same renderer-shared vertices.
            for (int corner : QUAD_CORNER_ORDER) {
                var vertex = quad[corner];
                int colour = vertex.argb();
                vertexBuf.addVertex((float)(vertex.position().x - camX),
                                (float)(vertex.position().y - camY),
                                (float)(vertex.position().z - camZ))
                        .setUv(vertex.u(), vertex.v())
                        .setColor((colour >>> 16) & 255, (colour >>> 8) & 255, colour & 255, colour >>> 24)
                        .setLight(FULLBRIGHT);
            }
        }

        MeshData mesh = vertexBuf.build();
        if (mesh != null) {
            float oldFogStart=RenderSystem.getShaderFogStart(),oldFogEnd=RenderSystem.getShaderFogEnd();
            try{
                RenderSystem.setShaderFogStart(Float.MAX_VALUE);RenderSystem.setShaderFogEnd(Float.MAX_VALUE);
                if (dev.capsulearena.util.ArenaTestFlags.captureDiagnostics()) {
                    spriteFogDisabledByEffect.put(effect.effectId,
                            RenderSystem.getShaderFogStart() == Float.MAX_VALUE && RenderSystem.getShaderFogEnd() == Float.MAX_VALUE);
                }
                try (var diagnostic = dev.capsulearena.test.ArenaWorldSamplerClientTest.perturb(texLoc);
                     var sampling = WorldParticleTextureSampling.open(texLoc)) {
                    dev.capsulearena.test.ArenaWorldSamplerClientTest.beginDraw(sampling,false);
                    try {
                        dev.capsulearena.client.compat.ShaderPackCompat.drawEffect(
                                mesh, SourceMeshParticleRenderState.blendFactors(def.drawStyle));
                    } finally {dev.capsulearena.test.ArenaWorldSamplerClientTest.endDraw();}
                }
                if(dev.capsulearena.combat.SourceCombatEventObservation.watchesEffect(effect.effectId,effect))
                    dev.capsulearena.combat.SourceCombatEventObservation.effect("impact-emitter-submitted",effect.effectId,effect,
                            Minecraft.getInstance().level.getGameTime(),java.util.Map.of("effectId",effect.effectId,"path",effect.def.sourcePath,"kind","sprite"));
                dev.capsulearena.test.ArenaSameAssetFormSoundClientTest.observeParticleDraw(effect);
                dev.capsulearena.test.ArenaGlobalInitializationClientTest.observeParticleDraw(effect);
                dev.capsulearena.test.ArenaSkillAttachmentClientTest.observeParticleDraw(effect);
                dev.capsulearena.test.ArenaSkillFlashClientTest.observeParticleDraw(effect);
                dev.capsulearena.test.ArenaBareMetalBoostVfxFramebufferTest.observeParticleSizeDraw(effect, emitter);
                dev.capsulearena.test.ArenaEffectResourceIdentityClientTest.observeParticleDraw(effect);
                dev.capsulearena.test.ArenaContactAudioClientTest.observeParticleDraw(effect);
                dev.capsulearena.test.ArenaRushPulseClientTest.observeParticleDraw(effect);
                dev.capsulearena.test.ArenaAttackMembersClientTest.observeParticleDraw(effect);
                dev.capsulearena.test.ArenaRangedLuaClientTest.observeParticleDraw(effect);
                dev.capsulearena.test.ArenaRangedMultiClientTest.observeParticleDraw(effect);
                dev.capsulearena.test.ArenaTransformWindowCorpusTest.observeParticleDraw(effect);
            }finally{RenderSystem.setShaderFogStart(oldFogStart);RenderSystem.setShaderFogEnd(oldFogEnd);}
            dev.capsulearena.test.ArenaBareMetalEffectClockTest.observeSpriteSubmission(effect, emittedCount);
            if(dev.capsulearena.util.ArenaTestFlags.captureDiagnostics()){dev.capsulearena.client.camera.ArenaSpecialCameraController.recordSceneEffectSubmission(effect.effectId,emittedCount);dev.capsulearena.client.render.SourceCinematicTargetEffects.recordSubmission(effect.effectId,emittedCount);}
            dev.capsulearena.test.ArenaBareMetalEffectParentTest.observeSpriteSubmission(effect, emittedCount);
            dev.capsulearena.test.ArenaBareMetalParticleWarmupTest.observeSpriteSubmission(effect,emittedCount);
            dev.capsulearena.test.ArenaBareMetalEffectDetachTest.observeSpriteSubmission(effect,emittedCount);
            dev.capsulearena.test.ArenaBareMetalWeaponNodesTest.observeEffectSubmission(effect,emittedCount);
            dev.capsulearena.test.ArenaBareMetalInputLifecycleTest.observeMapTraceSubmission(effect,emittedCount);
            if (LOGGER.isDebugEnabled() && renderCallCount <= 5) {
                LOGGER.debug("[ArenaEffectRenderer] DRAW OK: vertices={} tex={} effectPos=({},{},{})",
                        emittedCount * 4, def.textureName,
                        String.format("%.1f", effectWorldPos.x),
                        String.format("%.1f", effectWorldPos.y),
                        String.format("%.1f", effectWorldPos.z));
            }
        } else if (LOGGER.isDebugEnabled() && renderCallCount <= 5) {
            LOGGER.debug("[ArenaEffectRenderer] mesh null (emittedCount={}): tex={} activeCount={}",
                    emittedCount, def.textureName, emitter.getActiveCount());
        }
    }

    /**
     * Render a CMeshEmitter with its source MOD model rather than a sprite substitute.
     * The source callback builds one world matrix per particle and delegates to
     * CModel::RenderEffect; this adapter mirrors that shape with rest-pose MOD bones,
     * full XYZ particle scale/rotation, source material textures, and the emitter's
     * blend/depth/cull flags. Current EXE T*S*R and integer-angle consumption are
     * differential-tested in SourceMeshParticleRenderAdapter. Model/material,
     * RNG and whole original-client pixel parity remain separate boundaries.
     */
    private static void renderMeshEmitter(ArenaEffect effect,
                                          ArenaEmitter emitter,
                                          Vec3 effectWorldPos,
                                          Tesselator tesselator,
                                          Vec3 camPos) {
        ArenaEmitterDef def = emitter.def;
        String modelName = normalizedMeshModelName(def.meshModelName);
        if (modelName.isBlank()) return;
        modelName = dev.capsulearena.data.SourceAssetNamespace.effectMeshFilename(effect.def.sourcePath, modelName);
        if (unavailableMeshModels.contains(modelName)) return;

        ResourceLocation modelLocation = ResourceLocation.fromNamespaceAndPath(
                ContentIdentity.namespace(), (ContentIdentity.root()+"/models/") + modelName);
        BakedArenaModel model = ArenaModelManager.getModel(modelLocation);
        if (model == null) {
            unavailableMeshModels.add(modelName);
            if (skippedMeshEmitterLogCount < 10) {
                skippedMeshEmitterLogCount++;
                LOGGER.warn("[ArenaEffectRenderer] source mesh emitter model unavailable: {}",
                        def.meshModelName);
            }
            return;
        }

        applyBlendMode(def.drawStyle);
        applyDepthState(def);
        if (def.meshFlag1 != 0) RenderSystem.disableCull();
        else RenderSystem.enableCull();

        boolean localCoordinates = effect.usesEffectTransformForSpriteRender();
        ArenaLiveParticle[] particles = emitter.getParticles();
        for (ArenaLiveParticle particle : particles) {
            if (!particle.alive) continue;
            var rotation = SourceMeshParticleRenderAdapter.rotation(def, particle);
            meshRotationProbeByModel.put(
                    modelName, new MeshRotationProbe(rotation[4], rotation[5], -rotation[6]));
            break;
        }
        for (BakedArenaModel.BakedBone bone : model.getMeshBones()) {
            for (BakedArenaModel.BakedMeshGroup group : bone.meshGroups) {
                ResourceLocation texture = meshGroupTexture(effect.def, def, group);
                if (texture == null || !ArenaTextureManager.ensureRegisteredIfAvailable(texture)) {
                    continue;
                }
                ShaderInstance shader = ArenaShaders.particleAlphaTestShader();
                if (shader != null) {
                    RenderSystem.setShader(() -> shader);
                    shader.safeGetUniform("AlphaRef").set(alphaRefThreshold(def));
                } else {
                    RenderSystem.setShader(GameRenderer::getParticleShader);
                }
                RenderSystem.setShaderTexture(0, texture);

                // Submit the literal MOD triangle list without a redundant
                // degenerate quad half. This topology cleanup alone is NOT
                // evidence of shield shape/UV/blend or missing-child parity.
                BufferBuilder vertexBuf = tesselator.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.PARTICLE);
                int submittedParticles = 0;
                for (ArenaLiveParticle particle : particles) {
                    if (!particle.alive) continue;
                    emitMeshParticleGroup(vertexBuf, effect, effectWorldPos, camPos,
                            def, particle, bone, group, localCoordinates);
                    submittedParticles++;
                }
                MeshData mesh = vertexBuf.build();
                if (mesh != null) {
                    try (var diagnostic = dev.capsulearena.test.ArenaWorldSamplerClientTest.perturb(texture);
                         var sampling = WorldParticleTextureSampling.open(texture)) {
                        dev.capsulearena.test.ArenaWorldSamplerClientTest.beginDraw(sampling,true);
                        try {
                            dev.capsulearena.client.compat.ShaderPackCompat.drawEffect(
                                    mesh, SourceMeshParticleRenderState.blendFactors(def.drawStyle));
                        } finally {dev.capsulearena.test.ArenaWorldSamplerClientTest.endDraw();}
                    }
                    if(dev.capsulearena.combat.SourceCombatEventObservation.watchesEffect(effect.effectId,effect))
                        dev.capsulearena.combat.SourceCombatEventObservation.effect("impact-emitter-submitted",effect.effectId,effect,
                                Minecraft.getInstance().level.getGameTime(),java.util.Map.of("effectId",effect.effectId,"path",effect.def.sourcePath,"kind","mesh","particles",submittedParticles));
                    dev.capsulearena.test.ArenaSameAssetFormSoundClientTest.observeParticleDraw(effect);
                    dev.capsulearena.test.ArenaGlobalInitializationClientTest.observeParticleDraw(effect);
                    dev.capsulearena.test.ArenaSkillAttachmentClientTest.observeParticleDraw(effect);
                    dev.capsulearena.test.ArenaSkillFlashClientTest.observeParticleDraw(effect);
                    dev.capsulearena.test.ArenaBareMetalBoostVfxFramebufferTest.observeParticleSizeDraw(effect, emitter);
                    dev.capsulearena.test.ArenaEffectResourceIdentityClientTest.observeParticleDraw(effect);
                    dev.capsulearena.test.ArenaContactAudioClientTest.observeParticleDraw(effect);
                    dev.capsulearena.test.ArenaRushPulseClientTest.observeParticleDraw(effect);
                    dev.capsulearena.test.ArenaAttackMembersClientTest.observeParticleDraw(effect);
                    dev.capsulearena.test.ArenaRangedLuaClientTest.observeParticleDraw(effect);
                    dev.capsulearena.test.ArenaRangedMultiClientTest.observeParticleDraw(effect);
                    dev.capsulearena.test.ArenaTransformWindowCorpusTest.observeParticleDraw(effect);
                    dev.capsulearena.test.ArenaBareMetalWeaponNodesTest.observeEffectSubmission(effect,submittedParticles);
                    dev.capsulearena.test.ArenaBareMetalInputLifecycleTest.observeMapTraceSubmission(effect,submittedParticles);
                    renderedMeshParticleDrawCount += submittedParticles;
                    if(dev.capsulearena.util.ArenaTestFlags.captureDiagnostics()){dev.capsulearena.client.camera.ArenaSpecialCameraController.recordSceneEffectSubmission(effect.effectId,submittedParticles);dev.capsulearena.client.render.SourceCinematicTargetEffects.recordSubmission(effect.effectId,submittedParticles);}
                    renderedMeshParticleDrawCountByModel.merge(
                            modelName, (long) submittedParticles, Long::sum);
                }
            }
        }
    }

    private static void emitMeshParticleGroup(BufferBuilder vertexBuf,
                                              ArenaEffect effect,
                                              Vec3 effectWorldPos,
                                              Vec3 camPos,
                                              ArenaEmitterDef def,
                                              ArenaLiveParticle particle,
                                              BakedArenaModel.BakedBone bone,
                                              BakedArenaModel.BakedMeshGroup group,
                                              boolean localCoordinates) {
        float[] pm;
        if (dev.capsulearena.test.ArenaStreakSubmissionTrace.active()) {
            var prepared = SourceMeshParticleRenderAdapter.prepare(effect, effectWorldPos, def, particle);
            dev.capsulearena.test.ArenaStreakSubmissionTrace.meshParticle(effect, def, particle, bone, group, prepared);
            pm = prepared.matrix();
        } else {
            pm = SourceMeshParticleRenderAdapter.prepareMatrixScratch(effect, def, particle);
        }
        int baseColor = group.color;
        float particleR = def.meshFlag2 != 0 ? particle.colorR : 1.0f;
        float particleG = def.meshFlag2 != 0 ? particle.colorG : 1.0f;
        float particleB = def.meshFlag2 != 0 ? particle.colorB : 1.0f;
        int red = Math.clamp(Math.round(((baseColor >> 16) & 0xFF) * particleR), 0, 255);
        int green = Math.clamp(Math.round(((baseColor >> 8) & 0xFF) * particleG), 0, 255);
        int blue = Math.clamp(Math.round((baseColor & 0xFF) * particleB), 0, 255);
        int sourceAlpha = (baseColor >>> 24) & 0xFF;
        if (sourceAlpha == 0) sourceAlpha = 255;
        int alpha = Math.clamp(Math.round(sourceAlpha * particle.colorA), 0, 255);

        float[] matrix = bone.restWorldTM;
        float[] positions = group.positions;
        float[] uvs = group.uvs;
        short[] indices = group.indices;
        double camX = camPos.x, camY = camPos.y, camZ = camPos.z;
        for (int faceIndex = 0; faceIndex < group.faceCount; faceIndex++) {
            int base = faceIndex * 3;
            emitMeshParticleVertex(vertexBuf, camX, camY, camZ, pm, matrix, positions, uvs, indices[base] & 0xFFFF, red, green, blue, alpha);
            emitMeshParticleVertex(vertexBuf, camX, camY, camZ, pm, matrix, positions, uvs, indices[base + 1] & 0xFFFF, red, green, blue, alpha);
            emitMeshParticleVertex(vertexBuf, camX, camY, camZ, pm, matrix, positions, uvs, indices[base + 2] & 0xFFFF, red, green, blue, alpha);
        }
    }

    private static void emitMeshParticleVertex(BufferBuilder vertexBuf,
                                               double camX, double camY, double camZ,
                                               float[] pm, float[] matrix,
                                               float[] positions, float[] uvs,
                                               int vertexIndex,
                                               int red, int green, int blue, int alpha) {
        int posOff = vertexIndex * 3;
        float localX = positions[posOff];
        float localY = positions[posOff + 1];
        float localZ = positions[posOff + 2];
        float modelX = localX * matrix[0] + localY * matrix[4] + localZ * matrix[8] + matrix[12];
        float modelY = localX * matrix[1] + localY * matrix[5] + localZ * matrix[9] + matrix[13];
        float modelZ = localX * matrix[2] + localY * matrix[6] + localZ * matrix[10] + matrix[14];
        float sx = modelX * pm[0] + modelY * pm[4] + modelZ * pm[8] + pm[12];
        float sy = modelX * pm[1] + modelY * pm[5] + modelZ * pm[9] + pm[13];
        float sz = modelX * pm[2] + modelY * pm[6] + modelZ * pm[10] + pm[14];
        int uvOff = vertexIndex * 2;
        vertexBuf.addVertex((float) (sx / 40.0 - camX), (float) (sy / 40.0 - camY), (float) (-sz / 40.0 - camZ))
                .setUv(uvs[uvOff], uvs[uvOff + 1])
                .setColor(red, green, blue, alpha).setLight(FULLBRIGHT);
    }

    private static Vec3 particleWorldPosition(ArenaEffect effect,
                                              Vec3 effectWorldPos,
                                              ArenaLiveParticle particle,
                                              boolean localCoordinates) {
        if (!localCoordinates) {
            return new Vec3(particle.posX, particle.posY, particle.posZ);
        }
        return new Vec3(
                effectWorldPos.x + effect.transformLocalVectorX(
                        particle.posX, particle.posY, particle.posZ),
                effectWorldPos.y + effect.transformLocalVectorY(
                        particle.posX, particle.posY, particle.posZ),
                effectWorldPos.z + effect.transformLocalVectorZ(
                        particle.posX, particle.posY, particle.posZ));
    }

    private static ResourceLocation meshGroupTexture(
            ArenaEffectDef owner, ArenaEmitterDef def, BakedArenaModel.BakedMeshGroup group) {
        if (group.textureId != null && !group.textureId.isBlank()) {
            return ResourceLocation.fromNamespaceAndPath(
                    ContentIdentity.namespace(), ("textures/"+ContentIdentity.root()+"/") + group.textureId + ".png");
        }
        ResourceLocation emitterTexture = TextureResolver.resolveEffect(owner.sourcePath, def.textureName);
        return emitterTexture != null ? emitterTexture
                : ArenaTextureManager.sourceUntexturedMaterialTexture();
    }

    private static String normalizedMeshModelName(String sourceName) {
        if (sourceName == null) return "";
        String normalized = sourceName.replace('\\', '/').toLowerCase(Locale.ROOT);
        int slash = normalized.lastIndexOf('/');
        String filename = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        return filename.endsWith(".mod") ? filename : "";
    }

    public static long renderedMeshParticleDrawCount() {
        return renderedMeshParticleDrawCount;
    }

    public static long renderedMeshParticleDrawCount(String modelName) {
        return renderedMeshParticleDrawCountByModel.getOrDefault(
                normalizedMeshModelName(modelName), 0L);
    }

    public static MeshRotationProbe meshRotationProbe(String modelName) {
        return meshRotationProbeByModel.get(normalizedMeshModelName(modelName));
    }

    public record MeshRotationProbe(float x, float y, float z) {}
    public static boolean spriteCullDisabled(int effectId){return spriteCullDisabledByEffect.getOrDefault(effectId,false);}
    public static boolean spriteFogDisabled(int effectId){return spriteFogDisabledByEffect.getOrDefault(effectId,false);}

    public static void clearCaches() {
        unavailableMeshModels.clear();
    }

    // =========================================================================
    // GL blend mode helpers
    // Matches CParticleEmitter::SetDrawStyle @ zoa_graphics/chunk_004.c
    // =========================================================================

    private static void applyBlendMode(ArenaEmitterDef.DrawStyle style) {
        RenderSystem.blendEquation(GlConst.GL_FUNC_ADD);
        SourceMeshParticleRenderState.BlendFactors factors =
                SourceMeshParticleRenderState.blendFactors(style);
        if (factors.alphaBlendEnabled()) {
            RenderSystem.enableBlend();
        } else {
            RenderSystem.disableBlend();
        }
        RenderSystem.blendFunc(
                factors.sourceFactor(), factors.destinationFactor());
    }

    private static void applyDepthState(ArenaEmitterDef def) {
        if (def.zTest) {
            RenderSystem.enableDepthTest();
        } else {
            RenderSystem.disableDepthTest();
        }
        RenderSystem.depthMask(def.zWrite);
    }

    private static float alphaRefThreshold(ArenaEmitterDef def) {
        if (!def.alphaTest) {
            return -1f;
        }
        return Math.clamp(def.alphaRef, 0, 255) / 255f;
    }

    // =========================================================================
    // Texture resolution
    // =========================================================================


    // =========================================================================
    // Helpers
    // =========================================================================

    /** Clamp a normalized [0..1] float color channel to [0..255] byte range. */
    private static int clampColor(float f) {
        return Math.clamp(Math.round(f * 255f), 0, 255);
    }

}
