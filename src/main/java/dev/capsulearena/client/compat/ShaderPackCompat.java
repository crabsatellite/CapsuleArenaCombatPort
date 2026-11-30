package dev.capsulearena.client.compat;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.capsulearena.vfx.SourceMeshParticleRenderState.BlendFactors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL40;
import org.lwjgl.opengl.ARBDrawBuffersBlend;
import org.lwjgl.system.MemoryStack;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Shader-pack (Iris) compatibility for this mod's own shader programs, read through Iris's public API (v0) by
 * reflection so the mod has no dependency on Iris.
 *
 * <p>Iris draws the world into its own buffers and binds them only through its replacements of the vanilla shader
 * programs. A draw with one of this mod's {@code ShaderInstance}s lands in the main framebuffer instead, which the
 * pack's final pass overwrites: with a pack enabled the units, their bars, markers and words, the lock-on reticle,
 * sword light and effects were invisible (BSL v10 and Photon, 2026-11-05). While a pack draws the world, those draws
 * take the vanilla program with the same vertex format, which Iris replaces with the pack's own, and model parts take
 * the vanilla entity render type of the same kind (Iris classifies a render type by its declared transparency, so a
 * custom blend state is not enough). Without Iris, with shaders off, and inside the special's cinematic stage (which
 * replaces the level pass and is drawn outside the pack's pipeline), every draw keeps this mod's own program and
 * render type exactly as before.
 */
public final class ShaderPackCompat {
    private static final Object API;
    private static final MethodHandle IN_USE;
    private static final MethodHandle SHADOW_PASS;

    static {
        Object api = null;
        MethodHandle inUse = null, shadowPass = null;
        try {
            Class<?> type = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            var lookup = MethodHandles.publicLookup();
            api = lookup.findStatic(type, "getInstance", MethodType.methodType(type)).invoke();
            inUse = lookup.findVirtual(type, "isShaderPackInUse", MethodType.methodType(boolean.class));
            shadowPass = lookup.findVirtual(type, "isRenderingShadowPass", MethodType.methodType(boolean.class));
        } catch (Throwable absent) {
            api = null;
        }
        API = api;
        IN_USE = inUse;
        SHADOW_PASS = shadowPass;
    }

    private ShaderPackCompat() {}

    /** True while a shader pack is loaded and enabled. */
    public static boolean active() {
        return ask(IN_USE);
    }

    /** True while the pack is drawing its shadow map. */
    public static boolean shadowPass() {
        return ask(SHADOW_PASS);
    }

    /** True while a shader pack draws the ordinary world pass (not the special's cinematic stage). */
    public static boolean worldPass() {
        return active() && !dev.capsulearena.client.camera.ArenaSpecialCameraController.active();
    }

    /** {@code own} unless a shader pack draws the world; then the vanilla program for the same vertex format. */
    public static ShaderInstance world(ShaderInstance own, VertexFormat format) {
        if (!worldPass()) return own;
        if (format == DefaultVertexFormat.POSITION_TEX_COLOR) return GameRenderer.getPositionTexColorShader();
        if (format == DefaultVertexFormat.POSITION_COLOR) return GameRenderer.getPositionColorShader();
        if (format == DefaultVertexFormat.PARTICLE) return GameRenderer.getParticleShader();
        return own;
    }

    /** True while a shader pack draws the world or its shadow map: model parts then use vanilla entity types. */
    public static boolean packDrawsWorld() {
        return worldPass() || shadowPass();
    }

    /** Borrow the pack's world framebuffer but draw effects with their own unlit alpha test. */
    public static void drawEffect(MeshData mesh, BlendFactors blend) {
        drawEffect(mesh, blend, GL14.GL_FUNC_ADD);
    }

    /** Borrow the pack's world framebuffer while preserving custom blend factors and RGB equation. */
    public static void drawEffect(MeshData mesh, BlendFactors blend, int rgbEquation) {
        var effect = RenderSystem.getShader();
        var capabilities = GL.getCapabilities();
        if (!worldPass() || effect == null || !(capabilities.OpenGL40 || capabilities.GL_ARB_draw_buffers_blend)) {
            BufferUploader.drawWithShader(mesh);
            return;
        }
        // Iris uses this program to select the current translucent framebuffer.
        // Its fragment shader treats every submitted fragment as world material
        // (including fog and G-buffer writes), even when source RGB is neutral.
        var format = mesh.drawState().format();
        var worldShader = format == DefaultVertexFormat.POSITION_COLOR
                ? GameRenderer.getPositionColorShader()
                : GameRenderer.getPositionTexColorShader();
        if (worldShader == null || worldShader == effect) {
            BufferUploader.drawWithShader(mesh);
            return;
        }
        var window = Minecraft.getInstance().getWindow();
        var mode = mesh.drawState().mode();
        var view = RenderSystem.getModelViewMatrix();
        var projection = RenderSystem.getProjectionMatrix();
        worldShader.setDefaultUniforms(mode, view, projection, window);
        worldShader.apply();
        try {
            var previous = ColourBlend.capture();
            try (var stack = MemoryStack.stackPush()) {
                int count = GL11.glGetInteger(GL20.GL_MAX_DRAW_BUFFERS);
                var attachments = stack.mallocInt(count);
                for (int i = 0; i < count; i++)
                    attachments.put(i, GL11.glGetInteger(GL20.GL_DRAW_BUFFER0 + i));
                var mask = stack.malloc(4);
                GL30.glGetBooleani_v(GL11.GL_COLOR_WRITEMASK, 0, mask);
                boolean depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
                effect.setDefaultUniforms(mode, view, projection, window);
                effect.apply();
                try {
                    GL20.glDrawBuffers(attachments.get(0));
                    GL30.glColorMaski(0, mask.get(0) != 0, mask.get(1) != 0, mask.get(2) != 0, false);
                    // A blended effect has no world surface in the pack's
                    // material buffer. Keep the depth test against real scene geometry.
                    if (blend.alphaBlendEnabled()) RenderSystem.depthMask(false);
                    previous.apply(blend, rgbEquation, capabilities.OpenGL40);
                    BufferUploader.draw(mesh);
                } finally {
                    previous.apply(previous.factors(), previous.rgbEquation(), capabilities.OpenGL40);
                    RenderSystem.depthMask(depthWrite);
                    GL30.glColorMaski(0, mask.get(0) != 0, mask.get(1) != 0, mask.get(2) != 0, mask.get(3) != 0);
                    GL20.glDrawBuffers(attachments);
                    effect.clear();
                }
            }
        } finally {
            worldShader.clear();
        }
    }

    private record ColourBlend(BlendFactors factors, int sourceAlpha, int destinationAlpha,
            int rgbEquation, int alphaEquation) {
        private static ColourBlend capture() {
            return new ColourBlend(new BlendFactors(GL30.glGetIntegeri(GL14.GL_BLEND_SRC_RGB, 0),
                    GL30.glGetIntegeri(GL14.GL_BLEND_DST_RGB, 0),
                    GL30.glIsEnabledi(GL11.GL_BLEND, 0)), GL30.glGetIntegeri(GL14.GL_BLEND_SRC_ALPHA, 0),
                    GL30.glGetIntegeri(GL14.GL_BLEND_DST_ALPHA, 0),
                    GL30.glGetIntegeri(GL20.GL_BLEND_EQUATION_RGB, 0),
                    GL30.glGetIntegeri(GL20.GL_BLEND_EQUATION_ALPHA, 0));
        }

        private void apply(BlendFactors rgb, int equation, boolean core) {
            if (rgb.alphaBlendEnabled()) GL30.glEnablei(GL11.GL_BLEND, 0);
            else GL30.glDisablei(GL11.GL_BLEND, 0);
            if (core) {
                GL40.glBlendFuncSeparatei(0, rgb.sourceFactor(), rgb.destinationFactor(), sourceAlpha, destinationAlpha);
                GL40.glBlendEquationSeparatei(0, equation, alphaEquation);
            } else {
                ARBDrawBuffersBlend.glBlendFuncSeparateiARB(
                        0, rgb.sourceFactor(), rgb.destinationFactor(), sourceAlpha, destinationAlpha);
                ARBDrawBuffersBlend.glBlendEquationSeparateiARB(0, equation, alphaEquation);
            }
        }
    }

    private static boolean ask(MethodHandle query) {
        if (API == null || query == null) return false;
        try {
            return (boolean) query.invoke(API);
        } catch (Throwable error) {
            return false;
        }
    }
}
