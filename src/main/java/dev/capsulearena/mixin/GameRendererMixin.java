package dev.capsulearena.mixin;

import net.minecraft.client.renderer.GameRenderer;
import dev.capsulearena.client.camera.ArenaCameraController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Redirect(method="renderLevel",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V"))
    private void capsulearena$cinematicStage(net.minecraft.client.renderer.LevelRenderer renderer,
            net.minecraft.client.DeltaTracker delta,boolean outlines,net.minecraft.client.Camera camera,
            GameRenderer game,net.minecraft.client.renderer.LightTexture light,
            org.joml.Matrix4f view,org.joml.Matrix4f projection){
        var mc=net.minecraft.client.Minecraft.getInstance();
        dev.capsulearena.client.renderer.UnitMeshRenderer.beginWorldRender(delta.getGameTimeDeltaTicks(),mc.isPaused(),
                !mc.level.tickRateManager().runsNormally());
        try {
        dev.capsulearena.client.render.SourceCinematicModelParenting.beginWorldFrame();
        dev.capsulearena.client.render.SourceCinematicTargetEffects.beginWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaCreativeMechPlacementClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaSwordLightAdmissionClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaBareMetalTransformTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaSameAssetFormSoundClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaParkedAnimationClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaCinematicSelectionClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaGlobalInitializationClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaEffectResourceIdentityClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaModelFadeClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaModelPlayRateClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaAssetReloadClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaActionTimingClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaPrimaryBurstClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaAttackMembersClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaRangedLuaClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaItemActionTimingClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaContactAudioClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaBareMetalHitReactionTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaBareMetalWeaponActionMotionTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaRushPulseClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaTransformWindowCorpusTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaUnit11063VisibilityClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaCreateFangClientTest.beforeWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaRangedMultiClientTest.beforeWorldFrame();
        if(!dev.capsulearena.client.renderer.ArenaCinematicStageRenderer.render(delta,camera,light,view)) {
            renderer.renderLevel(delta,outlines,camera,game,light,view,projection);
            dev.capsulearena.client.renderer.UnitMeshRenderer.advanceUnrenderedLocalReaction(
                    delta.getGameTimeDeltaPartialTick(false));
        }
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaBareMetalTransformTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaSameAssetFormSoundClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaParkedAnimationClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaCinematicSelectionClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaGlobalInitializationClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaEffectResourceIdentityClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaBareMetalEffectDetachTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaModelFadeClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaModelPlayRateClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaAssetReloadClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaActorObsClockClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaActionTimingClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaPrimaryBurstClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaAttackMembersClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaRangedLuaClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaItemActionTimingClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaContactAudioClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaMediaSoundLifecycleClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaType1AutoFormClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaReactionTransformClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaFormServiceClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaStealthActivationClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaCinematicFinalClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaBareMetalHitReactionTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaBareMetalWeaponActionMotionTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaRushPulseClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))
            dev.capsulearena.test.ArenaTransformWindowCorpusTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaUnit11063VisibilityClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaCreateFangClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaFangLifecycleClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaRangedMultiClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaActorPacketClientTrace.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaFloorAnchorClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaRangedInitClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaSwordLightVisibilityClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaSwordLightAdmissionClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaSameAniMeleeClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaModelNormalClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaLiveModelOwnerClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaModelFrameClockClientTest.afterWorldFrame(delta);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaOpacityIndexClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaNaturalKoTransformClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaRangedLayerBoundaryClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaJumpHoldClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaReleasedJumpClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaJumpRepressClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaSideThrustClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaBoostGaugeClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaLocomotionClockClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaSkillMaterialClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaSkillAttachmentClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaSkillFlashClientTest.afterWorldFrame(camera,view,projection);
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaWorldSamplerClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaParticleColourClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaTextureReadinessClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaCreativeMechPlacementClientTest.afterWorldFrame();
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaScalarItemClientTest.afterWorldFrame();
        } finally {
            dev.capsulearena.client.renderer.UnitMeshRenderer.endWorldRender();
        }
    }
    @ModifyArg(method="getProjectionMatrix",at=@At(value="INVOKE",target="Lorg/joml/Matrix4f;perspective(FFFF)Lorg/joml/Matrix4f;"),index=2)
    private float capsulearena$sourceNearPlane(float value) { return ArenaCameraController.nearPlane(value); }
    @Inject(method="renderLevel",at=@At("RETURN"))
    private void capsulearena$observeAfterWorldScope(net.minecraft.client.DeltaTracker delta,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaModelFrameClockClientTest.afterWorldScope(delta);
    }
    @Inject(method="getProjectionMatrix",at=@At("RETURN"))
    private void capsulearena$observeProjection(double fov,CallbackInfoReturnable<org.joml.Matrix4f> cir) {
        ArenaCameraController.observeProjection(cir.getReturnValue(),((GameRenderer)(Object)this).getDepthFar());
    }
}
