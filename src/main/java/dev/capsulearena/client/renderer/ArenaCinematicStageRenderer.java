package dev.capsulearena.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;
import dev.capsulearena.client.camera.ArenaSpecialCameraController;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.vfx.ArenaEffectManager;
import dev.capsulearena.vfx.ArenaEffectRenderer;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/** MC scene adapter: black background and only the authoritative special participants.
 * Uses their real entity/ZFX renderers and the source script camera; does not
 * move/remove world entities or substitute a GUI tint. Original pixel parity is open.
 */
public final class ArenaCinematicStageRenderer {
    private static long frames;
    private static java.util.Set<Integer> lastParticipants=java.util.Set.of();
    private static java.util.Set<Integer> lastDrawn=java.util.Set.of();
    private ArenaCinematicStageRenderer() { }

    public static boolean render(DeltaTracker delta,Camera camera,LightTexture light,Matrix4f view) {
        if(!ArenaSpecialCameraController.active())return false;
        var mc=Minecraft.getInstance();
        if(mc.level==null||mc.player==null)return false;
        var participants=ArenaSpecialCameraController.cinematicParticipants();
        var drawn=new java.util.LinkedHashSet<Integer>();
        var effectIds=new java.util.LinkedHashSet<Integer>();
        var entities=new java.util.ArrayList<net.minecraft.world.entity.Entity>();
        var manager=ArenaEffectManager.getInstance();
        effectIds.addAll(dev.capsulearena.client.SourceUnitDestructionVfx.cinematicEffects(participants));
        // The roster comes from committed server admission, not all state-4
        // entities in this world: two independent specials must not leak actors.
        for(var entity:mc.level.entitiesForRendering()) {
            boolean involved=participants.contains(entity.getId());
            if(entity instanceof ArenaProjectileEntity p && p.getOwner()!=null
                    && participants.contains(p.getOwner().getId())) {
                involved=true;
                if(p.getClientMuzzleEffectId()>=0)effectIds.add(p.getClientMuzzleEffectId());
                if(p.getClientImpactEffectId()>=0)effectIds.add(p.getClientImpactEffectId());
            }
            if(involved&&!entity.isRemoved())entities.add(entity);
        }
        float partial=delta.getGameTimeDeltaPartialTick(false);
        var eye=camera.getPosition();
        var dispatcher=mc.getEntityRenderDispatcher();
        dispatcher.prepare(mc.level,camera,null);
        var buffers=mc.renderBuffers().bufferSource();
        buffers.endBatch();
        float[] clearColor=new float[4];GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE,clearColor);
        boolean depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST),write=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        var stack=RenderSystem.getModelViewStack();stack.pushMatrix();stack.mul(view);
        light.turnOnLightLayer();
        try {
            RenderSystem.applyModelViewMatrix();
            mc.getMainRenderTarget().bindWrite(false);
            RenderSystem.clearColor(0,0,0,1);RenderSystem.depthMask(true);
            RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT,Minecraft.ON_OSX);
            RenderSystem.enableDepthTest();FogRenderer.setupNoFog();
            for(var entity:entities) {
                var poses=new PoseStack();
                dispatcher.render(entity,
                        Mth.lerp(partial,entity.xOld,entity.getX())-eye.x,
                        Mth.lerp(partial,entity.yOld,entity.getY())-eye.y,
                        Mth.lerp(partial,entity.zOld,entity.getZ())-eye.z,
                        Mth.rotLerp(partial,entity.yRotO,entity.getYRot()),partial,poses,buffers,
                        dispatcher.getPackedLightCoords(entity,partial));
                drawn.add(entity.getId());
                effectIds.addAll(manager.getEffectsForEntity(entity.getId()));
                if(entity instanceof ArenaProjectileEntity p){
                    if(p.getClientMuzzleEffectId()>=0)effectIds.add(p.getClientMuzzleEffectId());
                    if(p.getClientImpactEffectId()>=0)effectIds.add(p.getClientImpactEffectId());
                }
            }
            buffers.endBatch();
            dev.capsulearena.client.render.SourceCinematicTargetEffects.flushBeforeEffects();
            drawn.addAll(dev.capsulearena.client.render.SourceCinematicMissiles.renderUnsubmitted(
                    camera,partial,buffers,null,participants));
            buffers.endBatch();
            for(int id:drawn)effectIds.addAll(manager.getEffectsForEntity(id));
            if(!mc.isPaused())manager.advanceRenderFrame(delta.getGameTimeDeltaTicks()/20f);
            var effects=effectIds.stream().map(manager::getEffect).filter(java.util.Objects::nonNull).toList();
            ArenaEffectRenderer.render(effects,camera,partial);
            for(int id:drawn)dev.capsulearena.vfx.ArenaSwordLightRuntime.render(camera,id);
            dev.capsulearena.client.hud.ArenaHitWordRenderer.renderCinematic(camera,partial,participants);
            dev.capsulearena.client.hud.ArenaPersonaHudRenderer.renderCinematic(camera,partial,participants);
            lastParticipants=participants;lastDrawn=java.util.Set.copyOf(drawn);frames++;
            dev.capsulearena.test.ArenaDestructionClientTest.captureMeleeStage();
            dev.capsulearena.test.ArenaBareMetalCurrentCinematicsTest.captureStage();
            dev.capsulearena.test.ArenaBareMetalSpecialTest.captureFlightFrame();
            // The cinematic adapter replaces LevelRenderer and does not emit
            // AFTER_PARTICLES. Capture this actual production pass after its
            // entity buffers and effects have reached the framebuffer.
            dev.capsulearena.test.ArenaDeliveryClientTest.captureRapidBeamFrame();
        } finally {
            buffers.endBatch();light.turnOffLightLayer();
            RenderSystem.clearColor(clearColor[0],clearColor[1],clearColor[2],clearColor[3]);
            RenderSystem.depthMask(write);
            if(depth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();
            stack.popMatrix();RenderSystem.applyModelViewMatrix();
        }
        return true;
    }
    public static long frames(){return frames;}
    public static java.util.Set<Integer> lastParticipants(){return lastParticipants;}
    public static java.util.Set<Integer> lastDrawn(){return lastDrawn;}
}
