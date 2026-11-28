package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.CameraType;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.client.camera.SourceOrbitCamera;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalTestControlPayload;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Actual Camera.setup/projection render path vs independent native pose references. */
public final class ArenaBareMetalCameraTest {
    private static JsonArray references;
    private static int index,stageTicks,failures;
    private static String requestedUnit="";
    private static boolean waitingForSource,releasing;
    private static boolean baselineEstablished;
    private static long startFrame,startProjection;
    private static CameraType initialCamera;
    private static double maxPositionError,maxDirectionError;
    private ArenaBareMetalCameraTest() {}

    public static Integer tick() {
        Minecraft mc=Minecraft.getInstance();
        if (mc.player==null || mc.level==null || mc.getSingleplayerServer()==null) return null;
        if (mc.screen!=null || mc.getOverlay()!=null) return null;
        if (!baselineEstablished) {
            if (mc.player.getVehicle()!=null) {
                net.minecraft.client.KeyMapping.set(dev.capsulearena.client.ClientSetup.DISMOUNT_KEY.getKey(),true);
                return null;
            }
            net.minecraft.client.KeyMapping.set(dev.capsulearena.client.ClientSetup.DISMOUNT_KEY.getKey(),false);
            initialCamera=CameraType.FIRST_PERSON;
            mc.options.setCameraType(initialCamera);
            baselineEstablished=true;return null;
        }
        if (references==null) {
            try (var in=dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/camera_reference.json"))) {
                if (in==null) throw new IllegalStateException("native renderer references absent");
                references=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("references");
            } catch (Exception e) { throw new IllegalStateException(e); }
        }
        if (++stageTicks>240) return fail("stage timed out index="+index+" waiting="+waitingForSource+" release="+releasing);
        if (releasing) {
            if (mc.player.getVehicle()!=null || stageTicks<12 || ArenaCameraController.projectionFrames()<=startProjection+2) return null;
            net.minecraft.client.KeyMapping.set(dev.capsulearena.client.ClientSetup.DISMOUNT_KEY.getKey(),false);
            if (mc.options.getCameraType()!=initialCamera || ArenaCameraController.lastProjectionNative()) return fail("on-foot camera mode not restored actual="+mc.options.getCameraType()+" expected="+initialCamera+" nativeProjection="+ArenaCameraController.lastProjectionNative());
            double far=ArenaCameraController.lastProjectionFar();
            double expected=-2*0.05*far/(far-0.05);
            if (Math.abs(ArenaCameraController.lastProjectionM32()-expected)>1e-4) return fail("on-foot near plane not restored");
            CapsuleArena.LOGGER.info("[ArenaBareMetalCameraTest] PASS actual renderer 144 native camera poses / 12 profiles / FOV45 / near2.5 / on-foot restore maxPositionError={} maxDirectionError={}",maxPositionError,maxDirectionError);
            return failures;
        }
        if (index>=references.size()) {
            net.minecraft.client.KeyMapping.set(dev.capsulearena.client.ClientSetup.DISMOUNT_KEY.getKey(),true);
            releasing=true;stageTicks=0;startProjection=ArenaCameraController.projectionFrames();return null;
        }
        JsonObject ref=references.get(index).getAsJsonObject();
        String id=ref.get("unitId").getAsString();
        if (!id.equals(requestedUnit)) {
            requestedUnit=id;waitingForSource=true;stageTicks=0;
            PacketDistributor.sendToServer(new BareMetalTestControlPayload(id));return null;
        }
        if (!(mc.player.getVehicle() instanceof UnitEntity owner) || !owner.getUnitId().equals(id)
                || !owner.hasAppliedUnitDefinition() || !owner.onGround()) return null;
        float yaw=(float)Math.toDegrees(ref.get("sourceYaw").getAsFloat());
        float pitch=(float)Math.toDegrees(ref.get("sourcePitch").getAsFloat()-SourceOrbitCamera.DEFAULT_PITCH);
        mc.player.setYRot(yaw);mc.player.yRotO=yaw;mc.player.setXRot(pitch);mc.player.xRotO=pitch;
        owner.setYRot(yaw);owner.yRotO=yaw;
        if (waitingForSource) { waitingForSource=false;stageTicks=0;startFrame=ArenaCameraController.appliedFrames();startProjection=ArenaCameraController.projectionFrames();return null; }
        if (stageTicks<5 || ArenaCameraController.appliedFrames()<=startFrame+2 || ArenaCameraController.projectionFrames()<=startProjection+2) return null;
        if (owner.getSourceSpeedMultiplier()!=1.0f) return fail("reference requires literal baseline scale 1: "+id);
        Vec3 nativeOffset=vec(ref.getAsJsonArray("sourceOffset"));
        Vec3 expected=owner.position().add(-nativeOffset.x/40,nativeOffset.y/40,nativeOffset.z/40);
        Vec3 nativeDirection=vec(ref.getAsJsonArray("sourceDirection"));
        Vec3 direction=new Vec3(-nativeDirection.x,nativeDirection.y,nativeDirection.z);
        var camera=mc.gameRenderer.getMainCamera();
        double positionError=expected.distanceTo(camera.getPosition());
        double directionError=direction.distanceTo(new Vec3(camera.getLookVector()));
        maxPositionError=Math.max(maxPositionError,positionError);maxDirectionError=Math.max(maxDirectionError,directionError);
        double far=ArenaCameraController.lastProjectionFar();
        double nearCoefficient=-2*2.5*far/(far-2.5);
        double fovCoefficient=1/Math.tan(ref.get("sourceFov").getAsDouble()/2);
        if (positionError>1e-5 || directionError>1e-6 || !ArenaCameraController.lastProjectionNative()
                || Math.abs(ArenaCameraController.lastProjectionM32()-nearCoefficient)>1e-4
                || Math.abs(ArenaCameraController.lastProjectionM11()-fovCoefficient)>1e-4) {
            return fail("native renderer mismatch index="+index+" unit="+id+" pos="+camera.getPosition()+" expected="+expected
                    +" positionError="+positionError+" directionError="+directionError+" projection="+ArenaCameraController.lastProjectionM11()+","+ArenaCameraController.lastProjectionM32());
        }
        CapsuleArena.LOGGER.info("[Arena camera render reference] index={} unit={} positionError={} directionError={} nearM32={} fovM11={}",index,id,positionError,directionError,ArenaCameraController.lastProjectionM32(),ArenaCameraController.lastProjectionM11());
        if (ref.get("heading").getAsInt()==0 && ref.get("tilt").getAsInt()==0) {
            Screenshot.grab(mc.gameDirectory,(ContentIdentity.researchPrefix()+"camera-profile-")+ref.get("profile").getAsInt()+".png",mc.getMainRenderTarget(),message->{});
        }
        index++;waitingForSource=true;stageTicks=0;return null;
    }
    private static Vec3 vec(JsonArray a) { return new Vec3(a.get(0).getAsDouble(),a.get(1).getAsDouble(),a.get(2).getAsDouble()); }
    private static Integer fail(String message) { failures++;CapsuleArena.LOGGER.error("[ArenaBareMetalCameraTest] {}",message);return failures; }
}
