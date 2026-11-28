package dev.capsulearena.mixin;

import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.client.camera.SourceCameraOrientation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow protected abstract void setRotation(float yaw,float pitch,float roll);
    @Shadow @Final private org.joml.Quaternionf rotation;
    @Shadow @Final private org.joml.Vector3f forwards;
    @Shadow @Final private org.joml.Vector3f up;
    @Shadow @Final private org.joml.Vector3f left;
    @Inject(method="setup",at=@At("TAIL"))
    private void capsulearena$ordinaryCamera(BlockGetter level,Entity entity,boolean detached,boolean reversed,float partial,CallbackInfo ci) {
        var view=ArenaCameraController.view((Camera)(Object)this,partial);
        if (view!=null) {
            setPosition(view.position());setRotation(view.yaw(),view.pitch(),0);
            var direction=view.direction();
            var q=SourceCameraOrientation.fromForward(direction.x,direction.y,direction.z);
            rotation.set(q.x(),q.y(),q.z(),q.w());
            forwards.set(0,0,-1).rotate(rotation);up.set(0,1,0).rotate(rotation);left.set(1,0,0).rotate(rotation);
        }
        // Showcase-only override must run here: ComputeCameraAngles fires before
        // vanilla setPosition, so writing the eye there silently loses translation.
        var showcase=dev.capsulearena.showcase.ArenaShowcaseDirector.cameraView(partial);
        if(showcase!=null){setPosition(showcase.position());setRotation(showcase.yaw(),showcase.pitch(),0);}
        var selection=dev.capsulearena.test.ArenaWeaponSelectionClientTest.cameraView();
        if(selection!=null){setPosition(selection.position());setRotation(selection.yaw(),selection.pitch(),0);}
        var fang=dev.capsulearena.test.ArenaCreateFangClientTest.cameraView(partial);
        if(fang!=null){setPosition(fang.position());setRotation(fang.yaw(),fang.pitch(),0);}
        var cycle=dev.capsulearena.test.ArenaFangLifecycleClientTest.cameraView(partial);
        if(cycle!=null){setPosition(cycle.position());setRotation(cycle.yaw(),cycle.pitch(),0);}
        var actorClock=dev.capsulearena.test.ArenaActorObsClockClientTest.cameraView(partial);
        if(actorClock!=null){setPosition(actorClock.position());setRotation(actorClock.yaw(),actorClock.pitch(),0);}
        var globalLight=dev.capsulearena.test.ArenaGlobalLightClientTest.cameraView(partial);
        if(globalLight!=null){setPosition(globalLight.position());setRotation(globalLight.yaw(),globalLight.pitch(),0);}
    }
}
