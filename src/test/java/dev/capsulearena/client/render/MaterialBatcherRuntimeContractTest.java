package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaterialBatcherRuntimeContractTest {

    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final String PENDING = "TO" + "DO:";

    @Test
    void materialBatcherFlushesThroughSharedVertexEmitter() throws IOException {
        String source = read("src/main/java/dev/capsulearena/client/render/MaterialBatcher.java");

        assertFalse(source.contains(PENDING), "MaterialBatcher must not leave vertex emission pending");
        assertTrue(source.contains("VertexConsumer vc = bufferSource.getBuffer(renderType)"),
                "batcher must acquire the concrete vertex consumer for each render type");
        assertTrue(source.contains("ArenaVertexEmitter.emitGroup(vc, pose, entry.group, entry.worldTM"),
                "batcher must emit queued mesh vertices through the shared emitter");
        assertTrue(source.contains("entry.material.resolveLight(packedLight)"),
                "batcher must preserve material emissive light handling");
        assertTrue(source.contains("entry.material.getPackedColor()"),
                "batcher must preserve material tint handling");
    }

    @Test
    void meshRendererUsesTheSameEmitterTruth() throws IOException {
        String source = read("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java");

        assertTrue(source.contains("import dev.capsulearena.client.render.ArenaVertexEmitter;"),
                "renderer must import the shared emitter");
        assertTrue(source.contains("ArenaVertexEmitter.emitGroup(bufferSource.getBuffer(groupRenderType), pose, group, worldTM,"),
                "renderer must use the shared emitter for mesh emission");
        assertTrue(source.contains("SourceNodeRenderPolicy.fromProperties(bone.sourceProperties)"),
                "production node state cannot be discarded before shared vertex emission");
        assertFalse(source.contains("emitTransformedVertex("),
                "renderer must not keep a second private vertex emission implementation");
    }

    @Test
    void meshRendererDoesNotReplaceMissingUnitWithFallbackModel() throws IOException {
        String source = read("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java");

        assertTrue(source.contains("UnitDefinition def = resolveUnitDefinition(entity);"));
        assertTrue(source.contains("if (def == null) return;"));
        assertTrue(source.contains("ResourceLocation modelLoc = def.getModelLocation();"));
        assertTrue(source.contains("float scale = entity.getSourceModelBaseScaleBlocks();"),
                "BF5540 transfers live orientation scale; target initializer is not a live scale writer");
        assertFalse(source.contains("FALLBACK_MODEL"));
        assertFalse(source.contains("FALLBACK_TEXTURE"));
        assertFalse(source.contains("DEFAULT_SCALE"));
        assertFalse(source.contains("/models/0000.mod"));
        assertFalse(source.contains("Fall back to idle"));
    }

    @Test
    void meshRendererSlotResolverDoesNotSwapMissingGeneratedAnimations() throws IOException {
        String source = read("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java");

        assertTrue(source.contains("resolveSlot(entity)"));
        assertTrue(source.replaceAll("\\s+", "").contains(
                "resolveDetailedCombatSlot(entity,AttackState.SNIPER_ATTACK)"));
        assertTrue(source.contains("static AnimationSlot resolveSlot(UnitEntity entity)"));
        assertTrue(source.contains("case UnitEntity.STATE_HOVER -> AnimationSlot.JUMP_02"));
        assertTrue(source.contains("case UnitEntity.STATE_TRANSFORM -> AnimationSlot.SWAP01"));
        assertFalse(source.contains("def.hasAnimation"));
        assertFalse(source.contains("resolveSlot(entity, def)"));
        assertFalse(source.contains("Fall back to boost forward"));
        assertFalse(source.contains("swapTimer"),
                "slot selection must not manufacture a render-frequency swap timer");
        assertTrue(source.contains("SourceAnimationClock.requiresRestart("),
                "semantic slot aliases must use the tested action-clock restart policy");
    }

    @Test
    void materialTextureResolutionUsesPrimaryTextureTruth() throws IOException {
        String batcher = read("src/main/java/dev/capsulearena/client/render/MaterialBatcher.java");
        String material = read("src/main/java/dev/capsulearena/client/render/ArenaMaterialProperties.java");
        String renderer = read("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java");

        assertTrue(batcher.contains("private final ResourceLocation primaryTexture"));
        assertTrue(material.contains("getRenderType(ResourceLocation primaryTexture)"));
        assertTrue(material.contains("textureLoc != null) ? textureLoc : primaryTexture"));
        assertTrue(renderer.contains("Unit primary texture RenderType"));

        assertFalse(batcher.contains("fallback"));
        assertFalse(material.contains("fallback"));
        assertFalse(material.contains("fall back"));
        assertFalse(material.contains("fallbackTexture"));
        assertFalse(renderer.contains("fallback for groups without per-material texture"));
    }

    @Test
    void emitterOwnsDxToMinecraftVertexConversion() throws IOException {
        String source = read("src/main/java/dev/capsulearena/client/render/ArenaVertexEmitter.java");

        assertTrue(source.contains("public final class ArenaVertexEmitter"), "missing shared emitter");
        assertTrue(source.contains("emitVertex(vc, pose, group, vertIdx2"),
                "emitter must duplicate the third vertex to form a degenerate quad");
        assertTrue(source.contains("vc.addVertex(pose, worldX, worldY, -worldZ)"),
                "emitter must negate position Z for DX to Minecraft conversion");
        assertTrue(source.contains("setNormal(pose, worldNX, worldNY, -worldNZ)"),
                "emitter must negate normal Z for DX to Minecraft conversion");
    }

    @Test
    void customRenderTypesUseQuadModeForEmitterOutput() throws IOException {
        String source = read("src/main/java/dev/capsulearena/client/render/ArenaRenderTypes.java");

        assertTrue(source.contains("VertexFormat.Mode.QUADS"), "custom render types must accept emitter quads");
        assertFalse(source.contains("VertexFormat.Mode.TRIANGLES"),
                "model material render types must not expect triangle vertices");
    }

    @Test
    void sourceBlendModesUseRendererAlphaStateTruth() throws IOException {
        String renderTypes = read("src/main/java/dev/capsulearena/client/render/ArenaRenderTypes.java");
        String batcher = read("src/main/java/dev/capsulearena/client/render/MaterialBatcher.java");

        assertTrue(renderTypes.contains("PARTICLE_ADDITIVE_TRANSPARENCY"),
                "additive model materials must use SetParticleAlphaState");
        assertTrue(renderTypes.contains("GlConst.GL_SRC_ALPHA, GlConst.GL_ONE, GlConst.GL_FUNC_ADD"),
                "particle additive must be SRC_ALPHA/ONE/ADD");
        assertTrue(renderTypes.contains("MULTIPLY_TRANSPARENCY"),
                "modulated model materials must use a custom multiply state");
        assertTrue(renderTypes.contains("GlConst.GL_DST_COLOR, GlConst.GL_ZERO, GlConst.GL_FUNC_ADD"),
                "multiply must be DST_COLOR/ZERO/ADD");
        assertTrue(renderTypes.contains("DARKEN_TRANSPARENCY"),
                "darken model materials must use a custom min-blend state");
        assertTrue(renderTypes.contains("BRIGHTEN_TRANSPARENCY"),
                "brighten model materials must use a custom max-blend state");
        assertTrue(renderTypes.contains("GlConst.GL_ONE, GlConst.GL_ONE, GlConst.GL_MIN"),
                "darken must be ONE/ONE/MIN");
        assertTrue(renderTypes.contains("GlConst.GL_ONE, GlConst.GL_ONE, GlConst.GL_MAX"),
                "brighten must be ONE/ONE/MAX");
        assertFalse(renderTypes.contains("case DARKEN, BRIGHTEN -> " + "alphaBlend"),
                "darken/brighten must not fall back to alpha blend");
        assertFalse(renderTypes.contains("RenderStateShard." + "ADDITIVE_TRANSPARENCY"),
                "MC additive is ONE/ONE and does not match particle alpha");
        assertFalse(renderTypes.contains("RenderStateShard." + "TRANSLUCENT_TRANSPARENCY"),
                "multiply must not fall back to translucent alpha blend");

        assertTrue(batcher.contains("case DARKEN                  -> darkenEntries.add(entry)"),
                "batcher must route darken materials to their own pass");
        assertTrue(batcher.contains("case BRIGHTEN                -> brightenEntries.add(entry)"),
                "batcher must route brighten materials to their own pass");
        assertTrue(batcher.contains("flushPass(darkenEntries, pose, bufferSource, packedLight, overlay)"),
                "batcher must flush the darken pass");
        assertTrue(batcher.contains("flushPass(brightenEntries, pose, bufferSource, packedLight, overlay)"),
                "batcher must flush the brighten pass");
    }

    private static String read(String relativePath) throws IOException {
        return Files.readString(ROOT.resolve(relativePath));
    }
}
