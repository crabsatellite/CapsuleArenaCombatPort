package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Camera;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectRenderer;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Same frozen source effect, production renderer, actual GPU; never a desktop screenshot.
 * The legacy shader is constructed only during the existing mesh test. Its old
 * minecraft:particle vertex reads undeclared Sampler2 from texture unit zero.
 * Both passes share particle state, camera position, projection, depth and light.
 */
public final class ArenaParticleShaderClientProbe {
    private ArenaParticleShaderClientProbe() {}

    public static void capture(String source, ArenaEffect effect) throws Exception {
        if (!UnattendedClientTestMode.enabled() || effect == null)
            throw new IllegalStateException("shader probe requires isolated actual client and live effect");
        RenderSystem.assertOnRenderThread();
        var mc = Minecraft.getInstance();
        var main = mc.gameRenderer.getMainCamera();
        var relative = effect.getInterpolatedPosition(0).subtract(main.getPosition());
        if (relative.lengthSqr() < .001) throw new IllegalStateException("shader probe camera at effect origin");
        // Use a separate deterministic camera. Both the vertex view matrix and
        // source billboard callbacks consume this same rotation, not mismatched
        // main-camera billboards under a test-only lookAt matrix.
        var camera = new ProbeCamera(main.getPosition(), relative);
        // Test-only counterfactual: swap the existing renderer's handle, never its
        // geometry/colour/material code. Restore it in finally even after failure.
        var field = ArenaShaders.class.getDeclaredField("particleAlphaTestShader");
        field.setAccessible(true);
        ShaderInstance fixed = ArenaShaders.particleAlphaTestShader();
        var state = State.capture();
        float oldAlphaRef = fixed.getUniform("AlphaRef").getFloatBuffer().get(0);
        TextureTarget target = null;
        var matrices = RenderSystem.getModelViewStack();
        matrices.pushMatrix();
        try (ShaderInstance legacy = new ShaderInstance(mc.getResourceManager(),
                ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), (ContentIdentity.root()+"_particle_legacy_lightmap_probe")),
                DefaultVertexFormat.PARTICLE)) {
            target = new TextureTarget(256, 256, true, Minecraft.ON_OSX);
            target.setClearColor(0, 0, 0, 0);
            matrices.identity().rotation(new Quaternionf(camera.rotation()).conjugate());
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(new Matrix4f().perspective(
                    (float) Math.PI / 2, 1, .05f, 256), VertexSorting.DISTANCE_TO_ORIGIN);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            var passStates = new JsonArray();
            field.set(null, legacy);
            try (NativeImage before = draw(target, effect, camera, "legacy", passStates)) {
                int location = GL20.glGetUniformLocation(legacy.getId(), "Sampler2");
                int legacyUnit = location < 0 ? -1 : GL20.glGetUniformi(legacy.getId(), location);
                field.set(null, fixed);
                try (NativeImage after = draw(target, effect, camera, "fixed", passStates)) {
                    int fixedLocation = GL20.glGetUniformLocation(fixed.getId(), "Sampler2");
                    int legacyPixels = 0, fixedPixels = 0, changed = 0;
                    long legacyRgb = 0, fixedRgb = 0;
                    for (int y = 0; y < 256; y++) for (int x = 0; x < 256; x++) {
                        int a = before.getPixelRGBA(x, y) & 0xFFFFFF;
                        int b = after.getPixelRGBA(x, y) & 0xFFFFFF;
                        if (a != 0) legacyPixels++;
                        if (b != 0) fixedPixels++;
                        if (a != b) changed++;
                        legacyRgb += (a & 255) + ((a >>> 8) & 255) + ((a >>> 16) & 255);
                        fixedRgb += (b & 255) + ((b >>> 8) & 255) + ((b >>> 16) & 255);
                    }
                    var directory = mc.gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests/vfx-shader-probe-") + UUID.randomUUID());
                    Files.createDirectories(directory);
                    var beforePath = directory.resolve(source + "-legacy.png");
                    var afterPath = directory.resolve(source + "-fixed.png");
                    before.writeToFile(beforePath); after.writeToFile(afterPath);
                    JsonObject row = new JsonObject();
                    row.addProperty("source", source); row.addProperty("effectId", effect.effectId);
                    row.addProperty("liveParticles", effect.activeParticleCount());
                    row.addProperty("legacySampler2Unit", legacyUnit);
                    row.addProperty("fixedSampler2Absent", fixedLocation < 0);
                    row.addProperty("legacyPixels", legacyPixels); row.addProperty("fixedPixels", fixedPixels);
                    row.addProperty("legacyRgbSum", legacyRgb); row.addProperty("fixedRgbSum", fixedRgb);
                    row.addProperty("changedPixels", changed);
                    row.addProperty("width", 256); row.addProperty("height", 256);
                    row.addProperty("legacyPath", "run/" + mc.gameDirectory.toPath().relativize(beforePath).toString().replace('\\', '/'));
                    row.addProperty("fixedPath", "run/" + mc.gameDirectory.toPath().relativize(afterPath).toString().replace('\\', '/'));
                    row.addProperty("legacySha256", hash(beforePath)); row.addProperty("fixedSha256", hash(afterPath));
                    row.addProperty("productionRenderer", true); row.addProperty("sameParticleState", true);
                    row.add("renderStateCaptures", passStates);
                    row.addProperty("cameraRelativeX", relative.x); row.addProperty("cameraRelativeY", relative.y);
                    row.addProperty("cameraRelativeZ", relative.z); row.addProperty("verticalFovDegrees", 90);
                    CapsuleArena.LOGGER.info("[Arena particle shader evidence] {}", row);
                    if (legacyUnit != 0 || fixedLocation >= 0 || fixedPixels < 1)
                        throw new IllegalStateException("source shader sampler/framebuffer regression: " + row);
                }
            }
        } finally {
            field.set(null, fixed);
            fixed.getUniform("AlphaRef").set(oldAlphaRef);
            if (target != null) target.destroyBuffers();
            matrices.popMatrix(); RenderSystem.applyModelViewMatrix();
            state.restore();
        }
    }

    private static NativeImage draw(TextureTarget target, ArenaEffect effect, net.minecraft.client.Camera camera,
                                    String side, JsonArray captures) {
        target.clear(Minecraft.ON_OSX); target.bindWrite(true);
        var baseline = State.capture();
        try {
            // This is the actual production pass, not the probe's outer finally.
            // A zero-alpha caller must neither erase the source vertices nor be
            // reset to vanilla defaults by the returning renderer.
            RenderSystem.enableBlend(); RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false); RenderSystem.disableCull();
            RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ZERO,
                    GL11.GL_DST_ALPHA, GL11.GL_SRC_ALPHA);
            GL20.glBlendEquationSeparate(GL14.GL_MIN, GL14.GL_MAX);
            RenderSystem.setShaderColor(.25f, .5f, .75f, 0);
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.setShaderTexture(0, target.getColorTextureId());
            RenderSystem.setShaderTexture(2, target.getDepthTextureId());
            GlStateManager._activeTexture(GL13.GL_TEXTURE0); GlStateManager._bindTexture(target.getColorTextureId());
            GlStateManager._activeTexture(GL13.GL_TEXTURE2); GlStateManager._bindTexture(target.getDepthTextureId());
            GlStateManager._activeTexture(GL13.GL_TEXTURE7); GlStateManager._bindTexture(target.getColorTextureId());
            GlStateManager._glUseProgram(GameRenderer.getPositionColorShader().getId());
            RenderSystem.setShaderFogStart(0); RenderSystem.setShaderFogEnd(1);
            RenderSystem.setShaderFogColor(.75f, .1f, .8f, 1);
            ArenaShaders.particleAlphaTestShader().getUniform("AlphaRef").set(.8f);
            var caller = State.capture().json();
            ArenaEffectRenderer.render(List.of(effect), camera, 0);
            var returned = State.capture().json();
            var evidence = new JsonObject();
            evidence.addProperty("side", side); evidence.add("caller", caller); evidence.add("returned", returned);
            evidence.addProperty("restored", caller.equals(returned)); captures.add(evidence);
            if (!caller.equals(returned))
                throw new IllegalStateException("production particle pass leaked caller state: " + evidence);
            return Screenshot.takeScreenshot(target);
        } finally {
            baseline.restore();
        }
    }

    static final class ProbeCamera extends Camera {
        ProbeCamera(Vec3 position, Vec3 direction) {
            setPosition(position);
            setRotation((float) Math.toDegrees(Math.atan2(-direction.x, direction.z)),
                    (float) -Math.toDegrees(Math.atan2(direction.y,
                            Math.hypot(direction.x, direction.z))), 0);
        }
    }

    private static String hash(java.nio.file.Path path) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
    }

    record State(Matrix4f projection, VertexSorting sorting, ShaderInstance shader, float[] color,
                         int texture0, int texture2, int drawFramebuffer, int readFramebuffer, int[] viewport,
                         boolean blend, boolean depth, boolean write, boolean cull,
                         int srcRgb, int dstRgb, int srcAlpha, int dstAlpha, int eqRgb, int eqAlpha,
                         int activeTexture, int activeBinding, int binding0, int binding2, int program,
                         ShaderInstance particle, float alphaRef, float fogStart, float fogEnd, float[] fogColor) {
        static State capture() {
            int[] viewport = new int[4]; GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            int activeBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            int binding0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GlStateManager._activeTexture(GL13.GL_TEXTURE2);
            int binding2 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GlStateManager._activeTexture(active);
            var particle = ArenaShaders.particleAlphaTestShader();
            return new State(new Matrix4f(RenderSystem.getProjectionMatrix()), RenderSystem.getVertexSorting(),
                    RenderSystem.getShader(), RenderSystem.getShaderColor().clone(),
                    RenderSystem.getShaderTexture(0), RenderSystem.getShaderTexture(2),
                    GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING), GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING), viewport,
                    GL11.glIsEnabled(GL11.GL_BLEND), GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
                    GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK), GL11.glIsEnabled(GL11.GL_CULL_FACE),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                    GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                    GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB), GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA),
                    active, activeBinding, binding0, binding2, GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM),
                    particle, particle.getUniform("AlphaRef").getFloatBuffer().get(0),
                    RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd(), RenderSystem.getShaderFogColor().clone());
        }
        JsonObject json() {
            var row = new JsonObject();
            row.addProperty("blend", blend); row.addProperty("depthTest", depth);
            row.addProperty("depthWrite", write); row.addProperty("cull", cull);
            row.addProperty("sourceRgb", srcRgb); row.addProperty("destinationRgb", dstRgb);
            row.addProperty("sourceAlpha", srcAlpha); row.addProperty("destinationAlpha", dstAlpha);
            row.addProperty("equationRgb", eqRgb); row.addProperty("equationAlpha", eqAlpha);
            var tint = new JsonArray(); for (float value : color) tint.add(value); row.add("color", tint);
            row.addProperty("shader", shader == null ? "null" : shader.getName());
            row.addProperty("texture0", texture0); row.addProperty("texture2", texture2);
            row.addProperty("activeTexture", activeTexture); row.addProperty("activeBinding", activeBinding);
            row.addProperty("binding0", binding0); row.addProperty("binding2", binding2); row.addProperty("program", program);
            row.addProperty("sourceAlphaRef", alphaRef);
            row.addProperty("fogStart", fogStart); row.addProperty("fogEnd", fogEnd);
            var fog = new JsonArray(); for (float value : fogColor) fog.add(value); row.add("fogColor", fog);
            row.addProperty("drawFramebuffer", drawFramebuffer); row.addProperty("readFramebuffer", readFramebuffer);
            var view = new JsonArray(); for (int value : viewport) view.add(value); row.add("viewport", view);
            return row;
        }
        void restore() {
            RenderSystem.setProjectionMatrix(projection, sorting); RenderSystem.setShader(() -> shader);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
            RenderSystem.setShaderTexture(0, texture0); RenderSystem.setShaderTexture(2, texture2);
            GlStateManager._activeTexture(GL13.GL_TEXTURE0); GlStateManager._bindTexture(binding0);
            GlStateManager._activeTexture(GL13.GL_TEXTURE2); GlStateManager._bindTexture(binding2);
            GlStateManager._activeTexture(activeTexture); GlStateManager._bindTexture(activeBinding);
            GlStateManager._glUseProgram(program);
            particle.getUniform("AlphaRef").set(alphaRef);
            RenderSystem.setShaderFogStart(fogStart); RenderSystem.setShaderFogEnd(fogEnd);
            RenderSystem.setShaderFogColor(fogColor[0], fogColor[1], fogColor[2], fogColor[3]);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
            GL20.glBlendEquationSeparate(eqRgb, eqAlpha);
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(write);
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
        }
    }
}
