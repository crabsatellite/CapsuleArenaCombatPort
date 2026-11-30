package dev.capsulearena.client.hud;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import dev.capsulearena.client.audio.SourceAcquiredSoundInstance;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModSounds;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.ArenaTargetReticlePlan;
import dev.capsulearena.hud.SourceTargetReticleState;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import java.util.ArrayList;
import java.util.List;

/** Renders the source 1536 dual-strip reticle as a target-centered billboard. */
public final class ArenaTargetReticleRenderer {
    // C08280 -> BF7C40(1, 8): D3DCMP_GREATER, byte alpha reference 8.
    private static final float SOURCE_ALPHA_REF = 8.0f / 255.0f;
    private static ResourceLocation atlas;
    private static final SourceTargetReticleState STATE = new SourceTargetReticleState();

    private static ResourceLocation atlas() {
        if (atlas == null) atlas = ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),
                "textures/" + ContentIdentity.root() + "/hud/" + dev.capsulearena.content.SourceEngineResources.get()
                        .textureId(ArenaTargetReticlePlan.ATLAS_ROLE) + ".png");
        return atlas;
    }
    private static ArenaTargetReticlePlan.Plan lastDraw;
    private static int soundRequests;
    private static final List<SourceAcquiredSoundInstance> CUES = new ArrayList<>();

    private ArenaTargetReticleRenderer() {}

    public static void render(
            UnitEntity owner, Camera camera, float partialTick) {
        int targetId = owner.getLockedTargetId();
        Entity target = targetId < 0 ? null : owner.level().getEntity(targetId);
        if (target == null || !target.isAlive()) targetId = -1;
        double milliseconds = (owner.tickCount + (double) partialTick) * 50.0;
        boolean acquired = ArenaWeaponCursorRenderer.queryAcquired(owner, camera, milliseconds);
        var state = STATE.advance(owner.getId(), targetId, acquired, milliseconds);
        // ABFF00 plays on the query's 1->2 edge, even without an explicit lock
        // carrier. C4B500 volume=1, pan=.5: a centered non-positional source cue.
        if (state.playAcquiredSound()) {
            var sound = ModSounds.SOURCE_SOUNDS.get(dev.capsulearena.animation.obs.ObsEventProcessor.soundEventIdFromPath(SourceAcquiredSoundInstance.path()));
            if (sound != null) {
                var manager = Minecraft.getInstance().getSoundManager();
                CUES.removeIf(cue -> !manager.isActive(cue));
                var cue = SourceAcquiredSoundInstance.play(owner.getId());
                if (cue != null) CUES.add(cue);
                soundRequests++;
            }
        }
        lastDraw = null;
        if (targetId >= 0 && !hasAllocatedTargetBracket(owner)) {
            dev.capsulearena.test.ArenaBareMetalLockOnTest.observeSuppressedPlayerReticle(owner, state.mode());
            return;
        }
        if (targetId < 0 || !hasAllocatedTargetBracket(owner)) return;
        float horizontalExtent=(float) sourcePivotOffset(target);
        if(target instanceof UnitEntity targetUnit){
            // Native Unit+8 is the C5A9F0 model: its vtable+14 is BF1E00,
            // which accepts the literal CModel type id2. Use the actual body
            // resource,including a latched R form,not collision height/radius.
            var resource=dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedModel(targetUnit.getId());
            var model=resource==null?null:dev.capsulearena.client.model.ArenaModelManager.getModel(resource);
            float sceneScale=targetUnit.getSourceModelBaseScaleRaw();
            if(model==null||!(sceneScale>0)||!Float.isFinite(sceneScale))return;
            horizontalExtent=ArenaTargetReticlePlan.sourceHorizontalExtentBlocks(true,
                    sceneScale,model.getSourceCommonBounds().maxX());
        }
        ArenaTargetReticlePlan.Plan plan =
                ArenaTargetReticlePlan.compile(
                        targetId, state.scale(), state.mode(), horizontalExtent);

        double targetX = Mth.lerp(partialTick, target.xo, target.getX());
        double targetY = Mth.lerp(partialTick, target.yo, target.getY())
                + sourcePivotOffset(target);
        double targetZ = Mth.lerp(partialTick, target.zo, target.getZ());
        dev.capsulearena.test.ArenaBareMetalLockOnTest.beforeReticleRender(plan);
        Vec3 worldCenter=new Vec3(targetX,targetY,targetZ);
        dev.capsulearena.showcase.ArenaShowcaseRecorder.beforeTargetReticleRender(owner,plan,worldCenter,camera);
        renderPlan(plan, worldCenter, camera);
        dev.capsulearena.showcase.ArenaShowcaseRecorder.afterTargetReticleRender();
        lastDraw = plan;
        dev.capsulearena.test.ArenaBareMetalLockOnTest.afterReticleRender(plan);
    }

    private static double sourcePivotOffset(Entity target) {
        if (target instanceof UnitEntity machine
                && machine.getUnitDefinition() != null
                && machine.getUnitDefinition().getSourceMovementProfile() != null) {
            return ArenaTargetReticlePlan.sourceUnitPivotOffsetBlocks(
                    machine.getSourceModelBaseScaleRaw());
        }
        // Cross-engine fallback: vanilla entities have no CUnit scene scale.
        return target.getBbHeight() * 0.5;
    }

    private static void renderPlan(
            ArenaTargetReticlePlan.Plan plan, Vec3 worldCenter, Camera camera) {
        Vec3 cameraPosition = camera.getPosition();
        float centerX = (float) (worldCenter.x - cameraPosition.x);
        float centerY = (float) (worldCenter.y - cameraPosition.y);
        float centerZ = (float) (worldCenter.z - cameraPosition.z);
        Quaternionf cameraRotation = camera.rotation();
        Vector3f right = new Vector3f(1.0f, 0.0f, 0.0f)
                .rotate(cameraRotation);
        Vector3f up = new Vector3f(0.0f, 1.0f, 0.0f)
                .rotate(cameraRotation);

        boolean previousBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean previousDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean previousDepthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean previousCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        int sourceRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int destinationRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int sourceAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int destinationAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        int equationRgb = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
        int equationAlpha = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
        float[] previousColor = RenderSystem.getShaderColor().clone();
        ShaderInstance previousShader = RenderSystem.getShader();
        int previousTexture = RenderSystem.getShaderTexture(0);
        int previousLightTexture = RenderSystem.getShaderTexture(2);
        ShaderInstance sourceShader = ArenaShaders.targetReticleShader();
        if (sourceShader == null) throw new IllegalStateException("reticle shader is not loaded");
        var alphaRef = sourceShader.getUniform("AlphaRef");
        if (alphaRef == null) throw new IllegalStateException("reticle AlphaRef is missing");
        float previousAlphaRef = alphaRef.getFloatBuffer().get(0);
        try {
            // C07840 stores 0xFFFFFFFF in all four source vertex colors. A
            // preceding effect's ColorModulator must not tint/hide those pixels.
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            // C08280 temporarily disables scene fog via BF7B20(0,0,0,0).
            // Vanilla particles apply linear fog and discard alpha<.1, erasing
            // distant brackets and their low-alpha source edges. Keep literal
            // source geometry/UVs. The native white vertices also bypass scene
            // lighting; do not sample Minecraft's lightmap or the atlas as light.
            RenderSystem.setShader(() -> dev.capsulearena.client.compat.ShaderPackCompat.world(
                    sourceShader, DefaultVertexFormat.POSITION_TEX_COLOR));
            alphaRef.set(SOURCE_ALPHA_REF);
            RenderSystem.setShaderTexture(0, atlas());
            BufferBuilder buffer = Tesselator.getInstance().begin(
                    VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (ArenaTargetReticlePlan.Strip strip : plan.strips()) {
                addStrip(buffer, strip, plan.quad(), right, up, centerX, centerY, centerZ);
            }
            MeshData mesh = buffer.build();
            if (mesh != null) {
                dev.capsulearena.test.ArenaBareMetalLockOnTest.observeReticleDrawPolicy();
                dev.capsulearena.showcase.ArenaShowcaseRecorder.observeTargetReticleDrawPolicy();
                BufferUploader.drawWithShader(mesh);
            }
        } finally {
            // Restore the shader uniform as well as the caller's GL state.
            alphaRef.set(previousAlphaRef);
            RenderSystem.setShaderColor(previousColor[0], previousColor[1], previousColor[2], previousColor[3]);
            RenderSystem.blendFuncSeparate(sourceRgb, destinationRgb, sourceAlpha, destinationAlpha);
            GL20.glBlendEquationSeparate(equationRgb, equationAlpha);
            if (previousBlend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (previousDepthTest) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(previousDepthWrite);
            if (previousCull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            RenderSystem.setShader(() -> previousShader);
            RenderSystem.setShaderTexture(0, previousTexture);
            RenderSystem.setShaderTexture(2, previousLightTexture);
        }
    }

    private static void addStrip(
            BufferBuilder buffer, ArenaTargetReticlePlan.Strip strip,
            ArenaTargetReticlePlan.Quad quad,
            Vector3f right, Vector3f up,
            float centerX, float centerY, float centerZ) {
        Vector3f bottomRight = new Vector3f(right).mul(quad.right()).fma(quad.bottom(), up)
                .add(centerX, centerY, centerZ);
        Vector3f topRight = new Vector3f(right).mul(quad.right()).fma(quad.top(), up)
                .add(centerX, centerY, centerZ);
        Vector3f topLeft = new Vector3f(right).mul(quad.left()).fma(quad.top(), up)
                .add(centerX, centerY, centerZ);
        Vector3f bottomLeft = new Vector3f(right).mul(quad.left()).fma(quad.bottom(), up)
                .add(centerX, centerY, centerZ);
        buffer.addVertex(bottomRight.x, bottomRight.y, bottomRight.z)
                .setUv(strip.u1(), strip.v1()).setColor(255, 255, 255, 255);
        buffer.addVertex(topRight.x, topRight.y, topRight.z)
                .setUv(strip.u1(), strip.v0()).setColor(255, 255, 255, 255);
        buffer.addVertex(topLeft.x, topLeft.y, topLeft.z)
                .setUv(strip.u0(), strip.v0()).setColor(255, 255, 255, 255);
        buffer.addVertex(bottomLeft.x, bottomLeft.y, bottomLeft.z)
                .setUv(strip.u0(), strip.v1()).setColor(255, 255, 255, 255);
    }

    public static void clear() {
        CUES.forEach(SourceAcquiredSoundInstance::retireSource);
        CUES.clear();
        STATE.clear();
        lastDraw = null;
        soundRequests = 0;
    }

    public static boolean hasAllocatedTargetBracket(UnitEntity owner) {
        // Native 0x00ABF610 checks [reticle+8]!=0 before drawing; player FSMs never call 0x00ABF640.
        return false;
    }

    public static ArenaTargetReticlePlan.Plan lastDraw() { return lastDraw; }
    public static int soundRequests() { return soundRequests; }
}
