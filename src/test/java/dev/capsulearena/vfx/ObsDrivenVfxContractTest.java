package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class ObsDrivenVfxContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void particlePassRestoresCallerStateAndDoesNotInheritZeroAlphaTint() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffectRenderer.java"));
        assertTrue(source.contains("ParticlePassState previous = ParticlePassState.capture("));
        assertTrue(source.contains("previous.restore();"));
        assertTrue(source.contains("RenderSystem.setShaderColor(1, 1, 1, 1);"));
        assertTrue(source.contains("GlStateManager._glUseProgram(program);"));
        assertTrue(source.contains("GlStateManager._bindTexture(activeBinding);"));
        assertTrue(source.contains("particleShader.safeGetUniform(\"AlphaRef\").set(alphaRef)"));
        assertFalse(source.contains("lightTexture.turnOffLightLayer()"));
    }

    @Test
    void rendererDispatchesObsEventsFromAnimationFrames() throws IOException {
        String renderer = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        String model = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/model/BakedArenaModel.java"));
        String manager = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/model/ArenaModelManager.java"));

        assertTrue(model.contains("ObsDataStore"));
        // Generalized model inputs own the original-source OBS parse (P03n).
        assertTrue(manager.contains("SourceModelInputs.decode("));
        assertTrue(Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/client/model/SourceModelInputs.java"))
                .contains("obs=ObsDataStore.parse(bytes,data.getKudizOffset())"));
        assertTrue(renderer.contains("dispatchObsAnimationEvents"));
        assertTrue(renderer.contains("ObsEventProcessor.INSTANCE.selectFrame"));
        assertTrue(renderer.contains("ObsEventProcessor.INSTANCE.processSelectedFrame"));
        assertTrue(renderer.contains("ObsEventProcessor.INSTANCE.processGlobalScript"));
    }

    @Test
    void mechVfxNoLongerCreatesBoostOrAttackEffectsFromCoarseState() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/MechVfx.java"));

        assertFalse(source.contains("createBoostEffects"));
        assertFalse(source.contains("createAttackEffects"));
        assertFalse(source.contains("BoostEffectDefs"));
        assertFalse(Files.exists(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/BoostEffectDefs.java")));
        assertFalse(source.contains("spawnJumpBurst"));
        assertFalse(source.contains("spawnLandingDust"));
        assertFalse(source.contains("spawnHitImpact"));
        assertFalse(source.contains("non-OBS fallback"));
        assertTrue(source.contains("attachObsEffect"));
        assertTrue(source.contains("OBS animation frame events are the primary source"));
    }

    @Test
    void machineEntityDoesNotTriggerStateDrivenParticleFallbacks() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/entity/UnitEntity.java"));

        assertFalse(source.contains("MechVfx.spawnLandingDust"));
        assertFalse(source.contains("MechVfx.tick"));
    }

    @Test
    void effectRendererHasNoDebugQuadPath() throws IOException {
        String renderer = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffectRenderer.java"));
        String clientSetup = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/ClientSetup.java"));

        assertFalse(renderer.contains("DEBUG_RENDER_TEST"));
        assertFalse(renderer.contains("renderDebugQuad"));
        assertFalse(renderer.contains("[DEBUG QUAD]"));
        assertFalse(renderer.contains("textures/misc/white.png"));
        assertFalse(clientSetup.contains("renderDebugQuad"));
    }

    @Test
    void effectRendererUsesSharedTextureResolverAndSubdivisionUv() throws IOException {
        String renderer = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffectRenderer.java"));

        assertTrue(renderer.contains("TextureResolver.resolveEffect(effect.def.sourcePath, def.textureName)"));
        String adapter=Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/vfx/SourceSpriteRenderAdapter.java"));
        String nativeGeometry=Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/vfx/SourceSpriteGeometry.java"));
        assertTrue(renderer.contains("SourceSpriteRenderAdapter.build(def, particle, spriteFrame)"));
        assertTrue(adapter.contains("def.textureUSubdivisions,def.textureVSubdivisions"));
        assertTrue(nativeGeometry.contains("frame/p.vDivisions"));
        assertTrue(nativeGeometry.contains("frame%p.vDivisions"));
    }

    @Test
    void effectRendererSkipsUnrenderableParticleTextures() throws IOException {
        String renderer = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffectRenderer.java"));
        String textureManager = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/ArenaTextureManager.java"));

        assertTrue(renderer.contains("ArenaTextureManager.ensureRegisteredIfAvailable(texLoc)"));
        assertTrue(renderer.contains("skipped emitter with unavailable texture"));
        assertFalse(renderer.contains("/missing.png"));
        assertTrue(textureManager.contains("ensureRegisteredIfAvailable"));
        assertTrue(textureManager.contains("MISSING_ALIASES"));
    }

    @Test
    void meshRendererKeepsSourceUntexturedDiffuseMaterialsDistinctFromFallbacks()
            throws IOException {
        String renderer = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffectRenderer.java"));
        String textureManager = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/ArenaTextureManager.java"));
        assertTrue(renderer.contains("sourceUntexturedMaterialTexture()"));
        assertTrue(textureManager.contains("SOURCE_UNTEXTURED_MATERIAL"));
        assertTrue(textureManager.contains("source materials that declare no texture"));
        assertFalse(renderer.contains("textures/misc/white.png"));
        assertFalse(renderer.contains("/missing.png"));
    }

    @Test
    void effectRendererUsesSpriteEmitterBlendStateFromZoa() throws IOException {
        String renderer = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffectRenderer.java"));
        String sourceState = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/SourceMeshParticleRenderState.java"));

        assertTrue(renderer.contains("RenderSystem.blendEquation(GlConst.GL_FUNC_ADD);"));
        assertTrue(renderer.contains("SourceMeshParticleRenderState.blendFactors(style)"));
        assertTrue(sourceState.contains("case MODULATED"));
        assertTrue(sourceState.contains("GL_DST_COLOR, GL_SRC_COLOR, true"));
        assertFalse(sourceState.contains("GL_DST_ALPHA"));
    }

    @Test
    void sourceParticleShaderKeepsOriginalUnfoggedSpriteOutput() throws IOException {
        String fragment = Files.readString(ROOT.resolve(
                ("content/original/assets/"+ContentIdentity.namespace()+"/shaders/core/"+ContentIdentity.root()+"_particle_alpha_test.fsh")));
        String shaderJson = Files.readString(ROOT.resolve(
                ("content/original/assets/"+ContentIdentity.namespace()+"/shaders/core/"+ContentIdentity.root()+"_particle_alpha_test.json")));

        assertTrue(fragment.contains("fragColor = color;"));
        assertFalse(fragment.contains("linear_fog"));
        assertFalse(fragment.contains("fog.glsl"));
        assertFalse(fragment.contains("FogStart"));
        assertFalse(shaderJson.contains("FogStart"));
        assertFalse(shaderJson.contains("FogEnd"));
        assertFalse(shaderJson.contains("FogColor"));
        assertFalse(shaderJson.contains("FogShape"));
        assertFalse(shaderJson.contains("Sampler2"));
        assertTrue(shaderJson.contains((ContentIdentity.namespace()+":"+ContentIdentity.root()+"_particle_unlit")));
        String vertex = Files.readString(ROOT.resolve(
                ("content/original/assets/"+ContentIdentity.namespace()+"/shaders/core/"+ContentIdentity.root()+"_particle_unlit.vsh")));
        assertTrue(vertex.contains("vertexColor = Color;"));
        assertFalse(vertex.contains("uniform sampler2D"));
        assertFalse(vertex.contains("texelFetch"));
    }

    @Test
    void effectRendererUsesSourceModelsForMeshEmittersInsteadOfSpriteQuads() throws IOException {
        String renderer = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffectRenderer.java"));

        int meshGuard = renderer.indexOf("def.emitterType == ArenaEmitterDef.EmitterType.MESH");
        int textureResolve = renderer.indexOf("ResourceLocation texLoc = TextureResolver.resolveEffect(effect.def.sourcePath, def.textureName);");

        assertTrue(meshGuard > 0);
        assertTrue(textureResolve > meshGuard);
        assertTrue(renderer.contains("renderMeshEmitter(effect, emitter"));
        assertTrue(renderer.contains("ArenaModelManager.getModel(modelLocation)"));
        assertTrue(renderer.contains("emitMeshParticleGroup"));
        assertTrue(renderer.contains("SourceMeshParticleRenderAdapter.prepare("));
    }

    @Test
    void effectRendererUsesZoaFacingDirectionAxes() throws IOException {
        String renderer = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffectRenderer.java"));

        String geometry=Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/vfx/SourceSpriteGeometry.java"));
        assertTrue(renderer.contains("SourceSpriteRenderAdapter.prepare(effect, def"));
        assertTrue(geometry.contains("p.position.subtract(p.previous)"));
        assertTrue(geometry.contains("case 3,4"));
        assertTrue(geometry.contains("case 1,2,5,6"));
        assertFalse(renderer.contains("worldVelocityDirection"));
        assertFalse(renderer.contains("Vector3f v0v = new Vector3f( halfW, -halfH, 0).rotate"));
    }

    @Test
    void boneAttachedEffectsCarryBoneBasisIntoParticleCoordinates() throws IOException {
        String effect = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffect.java"));
        String emitter = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEmitter.java"));
        String renderer = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffectRenderer.java"));
        String particle = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaLiveParticle.java"));

        assertTrue(effect.contains("SourceCinematicParentMatrix.meshNode(root,SourceEffectParentState.multiply(local,node))"));
        assertTrue(effect.contains("transformLocalVectorX"));
        assertTrue(effect.contains("bakesParticleTransformAtSpawn()"));
        assertTrue(emitter.contains("SourceParticleSpatialState.birth"));
        assertTrue(emitter.contains("sourceSpatial.worldBaked"));
        assertTrue(emitter.contains("particle.accX"));
        String adapter=Files.readString(ROOT.resolve("src/main/java/dev/capsulearena/vfx/SourceSpriteRenderAdapter.java"));
        assertTrue(adapter.contains("effect.usesEffectTransformForSpriteRender()"));
        assertTrue(adapter.contains("effect.sourceParticleFrame().world()"));
        assertTrue(adapter.contains("p.sourceSpatial.previous"));
        assertTrue(particle.contains("public float accX, accY, accZ;"));
    }

    @Test
    void emitterColorPathDoesNotClaimProceduralTextureFallback() throws IOException {
        String emitter = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEmitter.java"));

        assertFalse(emitter.contains("procedural fallback textures"));
        assertFalse(emitter.contains("fall back"));
        assertTrue(emitter.contains("particle.lifetime=randRange(sourceControl.minimum(),sourceControl.maximum());"));
        assertTrue(emitter.contains("if (sourceControl.maximum() <= 0) return;"));
        assertFalse(emitter.contains("def.lifetimeValue"));
        assertTrue(emitter.contains("colorA/B are fade factors"));
        assertTrue(emitter.contains("SourceParticleColourState.from(def)"));
        assertTrue(emitter.contains("particle.colorR = ((argb >>> 16) & 255) / 255f;"));
        assertFalse(emitter.contains("lerp(def.colorAr, def.colorBr, t)"));
    }

    @Test
    void obsAttachReusesLiveDuplicateInsteadOfRestartingAdditiveParticles() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/MechVfx.java"));

        int lookup = source.indexOf("int existingEffectId = preloaded >= 0 ? preloaded : findMatchingObsEffect(");
        int reuseBranch = source.indexOf("if (existingEffectId >= 0)", lookup);
        int refresh = source.indexOf("refreshObsEffectAttachment(mgr, existingEffectId", reuseBranch);
        int reuseReturn = source.indexOf("return existingEffectId;", refresh);
        int destroyBeforeCreate = source.indexOf("destroyMatchingObsEffects(entityId, cleanPath, cleanBone);", reuseReturn);
        int create = source.indexOf("int effectId = mgr.createEffect(def, entityId, initialObsPosition(entity));");
        int findHelper = source.indexOf("private static int findMatchingObsEffect");
        int staleCleanup = source.indexOf("mgr.getEffect(entry.effectId()) == null", findHelper);
        int duplicateDestroy = source.indexOf("mgr.destroyEffect(entry.effectId());", staleCleanup);
        int refreshHelper = source.indexOf("private static void refreshObsEffectAttachment");
        int destroyHelper = source.indexOf("private static int destroyMatchingObsEffects");
        int destroyCall = source.indexOf("mgr.destroyEffect(entry.effectId());", destroyHelper);
        int stopCall = source.indexOf("mgr.stopEffect(entry.effectId());", destroyHelper);

        assertTrue(lookup > 0);
        assertTrue(source.contains("preparedEffect(entity.getId(), owner, commonIndex)"),
                "native resource-table object must be preferred before the legacy attachment lookup");
        assertTrue(reuseBranch > lookup);
        assertTrue(refresh > reuseBranch);
        assertTrue(reuseReturn > refresh);
        assertTrue(destroyBeforeCreate > reuseReturn);
        assertTrue(create > destroyBeforeCreate);
        assertTrue(findHelper > 0);
        assertTrue(staleCleanup > findHelper);
        assertTrue(duplicateDestroy > staleCleanup);
        assertTrue(refreshHelper > findHelper);
        assertTrue(destroyCall > destroyHelper);
        assertTrue(stopCall > destroyCall);
    }

    @Test
    void animationScopedEffectsStopAtActionBoundaryButReuseAcrossLoopWhileGlobalAttachmentsSurvive() throws IOException {
        String mechVfx = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/MechVfx.java"));
        String renderer = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        String processor = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/animation/obs/ObsEventProcessor.java"));

        assertTrue(mechVfx.contains("boolean globalScope"));
        assertTrue(mechVfx.contains("stopAnimationEffects"));
        assertTrue(mechVfx.contains("SourceObsEffectExitPolicy.select(false, incoming.contains(entry.effectId())"));
        assertTrue(mechVfx.contains("effect.isBoneAttached(), true, effect.def.detachOption"));
        assertTrue(mechVfx.contains("case FORCED_END -> effect.forcedEndSourceController()"));
        assertTrue(mechVfx.contains("case SET_FORCED_END -> effect.setForcedEndSourceController()"));
        assertTrue(renderer.contains("MechVfx.stopAnimationEffects(actor.getId(),owner,store,incoming)"));
        assertTrue(renderer.contains("if (changedAnimation)"));
        assertFalse(renderer.contains("changedAnimation || loopedAnimation"));
        assertTrue(renderer.contains("float prevFrame = animState.obsPreviousAdvanceFrame;"));
        assertTrue(processor.contains("action.queryFrameEvents(previous,frame,terminal)"));
        assertFalse(renderer.contains("prevFrame = -1;"),
                "loop attachment reuse must not manufacture an early frame-zero query");
        assertTrue(processor.contains("dispatchEvent(entity, event.event(), obsData, store, true)"));
        assertTrue(processor.contains("dispatchEvent(entity, event, obsData, store, false)"));
    }

    @Test
    void renderFrameAttachmentRefreshIsIdempotentAndInstrumented() throws IOException {
        String effect = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffect.java"));
        String manager = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffectManager.java"));

        assertTrue(effect.contains("boolean changed = this.boneAttachment != binding"));
        assertTrue(effect.contains("return changed;"));
        assertTrue(manager.contains("attachmentBindCount++"));
        assertTrue(manager.contains("attachmentRefreshCount++"));
        assertTrue(manager.contains("createdEffectCount()"));
    }

    @Test
    void globalObsWeaponLightRemainsIndependentFromNativeSwordLightPlayback() throws IOException {
        String mechVfx = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/MechVfx.java"));
        String effect = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffect.java"));
        String emitter = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEmitter.java"));
        String drawPlan = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaParticleDrawPlan.java"));
        String clientSetup = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/ClientSetup.java"));

        assertFalse(mechVfx.contains("isSupplementalWeaponLightGateNode"));
        assertFalse(mechVfx.contains("definition.isSourceSwordLightNode(entry.boneName())"));
        assertFalse(mechVfx.contains("effect.setSourcePlaybackEnabled("));
        assertTrue(mechVfx.contains("Global_Script CEffect resources are independent"));
        assertFalse(effect.contains("sourcePlaybackEnabled"));
        assertTrue(emitter.contains("setEmissionEnabled(boolean enabled)"));
        assertTrue(emitter.contains("!stopped && emissionEnabled"));
        assertTrue(drawPlan.contains("if (!effect.isRenderEnabled())"));
        assertTrue(clientSetup.contains("MechVfx.setObsNodeVisible(entity.getId(), boneName, visible)"));
    }

    @Test
    void effectDetachRestoresSourceLocalMatrixWithoutFallbackWording() throws IOException {
        String effect = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/vfx/ArenaEffect.java"));

        assertFalse(effect.contains("fall back"));
        assertTrue(effect.contains("restore the effect's own local transform"));
        assertTrue(effect.contains("restoreSourceLocalTransformAfterDetach"));
        assertTrue(effect.contains("SourceEffectParentState.particleOwner(def.trailerFlag39,owner,sourceCommittedWorld)"));
    }
}
