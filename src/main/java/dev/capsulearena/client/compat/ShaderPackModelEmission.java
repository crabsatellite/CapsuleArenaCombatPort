package dev.capsulearena.client.compat;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.client.model.BakedArenaModel.BakedMeshGroup;
import dev.capsulearena.client.render.ArenaVertexEmitter;
import dev.capsulearena.client.render.SourceModelMaterialAlpha;
import dev.capsulearena.client.render.SourceNodeRenderPolicy;
import dev.capsulearena.vfx.SourceMeshParticleRenderState.BlendFactors;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;

/** Post-lighting model emission for shader packs whose eyes program replaces the base colour. */
public final class ShaderPackModelEmission {
    private static final List<Draw> draws = new ArrayList<>();
    private static final BlendFactors NORMAL = new BlendFactors(GL11.GL_SRC_ALPHA, GL11.GL_ONE, true);
    private static final BlendFactors SCREEN = new BlendFactors(GL11.GL_ONE_MINUS_DST_COLOR, GL11.GL_ONE, true);
    private static final BlendFactors ADDITIVE = new BlendFactors(GL11.GL_ONE, GL11.GL_ONE, true);

    private record Draw(ResourceLocation texture, BakedMeshGroup group, PoseStack.Pose pose,
                        float[] bone, int color, int overlay, SourceNodeRenderPolicy policy) {}

    private ShaderPackModelEmission() {}

    public static boolean enqueue(ResourceLocation texture, BakedMeshGroup group, PoseStack.Pose pose,
                                  float[] bone, int color, int overlay, SourceNodeRenderPolicy policy) {
        var capabilities = GL.getCapabilities();
        if (!(capabilities.OpenGL40 || capabilities.GL_ARB_draw_buffers_blend)
                || ArenaShaders.particleAlphaTestShader() == null) return false;
        draws.add(new Draw(texture, group, pose.copy(), bone.clone(), color, overlay, policy));
        return true;
    }

    public static void clear() {
        draws.clear();
    }

    public static void render() {
        if (draws.isEmpty() || !ShaderPackCompat.worldPass() || ShaderPackCompat.shadowPass()) return;
        var shader = ArenaShaders.particleAlphaTestShader();
        var oldShader = RenderSystem.getShader();
        float[] oldColor = RenderSystem.getShaderColor().clone();
        int oldTexture = RenderSystem.getShaderTexture(0);
        int oldDepth = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        boolean oldDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean oldCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean oldOffset = GL11.glIsEnabled(GL11.GL_POLYGON_OFFSET_FILL);
        float oldOffsetFactor = GL11.glGetFloat(GL11.GL_POLYGON_OFFSET_FACTOR);
        float oldOffsetUnits = GL11.glGetFloat(GL11.GL_POLYGON_OFFSET_UNITS);
        try {
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            // The pack can jitter the base projection for temporal sampling.
            // Use the standard co-planar overlay bias while keeping scene depth.
            RenderSystem.polygonOffset(-1, -1);
            RenderSystem.enablePolygonOffset();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.setShader(() -> shader);
            shader.safeGetUniform("AlphaRef").set(SourceModelMaterialAlpha.ALPHA_REFERENCE / 255.0f);
            for (var draw : draws) {
                if (draw.policy().cull()) RenderSystem.enableCull();
                else RenderSystem.disableCull();
                RenderSystem.setShaderTexture(0, draw.texture());
                var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
                ArenaVertexEmitter.emitGroup(buffer, draw.pose(), draw.group(), draw.bone(),
                        draw.color(), LightTexture.FULL_BRIGHT, draw.overlay());
                var mesh = buffer.build();
                if (mesh != null) {
                    var blend = switch (draw.policy().blend()) {
                        case NORMAL -> NORMAL;
                        case SCREEN -> SCREEN;
                        case ADDITIVE -> ADDITIVE;
                    };
                    ShaderPackCompat.drawEffect(mesh, blend);
                }
            }
        } finally {
            clear();
            RenderSystem.setShader(() -> oldShader);
            RenderSystem.setShaderColor(oldColor[0], oldColor[1], oldColor[2], oldColor[3]);
            RenderSystem.setShaderTexture(0, oldTexture);
            RenderSystem.polygonOffset(oldOffsetFactor, oldOffsetUnits);
            if (!oldOffset) RenderSystem.disablePolygonOffset();
            RenderSystem.depthFunc(oldDepth);
            if (!oldDepthTest) RenderSystem.disableDepthTest();
            if (oldCull) RenderSystem.enableCull();
            else RenderSystem.disableCull();
        }
    }
}
