package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
/** Real current24011->24012 early transform then late24012->24011 return.
 * No pose/frame/rate/transform setter or Windows input; same loaded world. */
public final class ArenaParkedAnimationClientTest {
    public static final String SCENARIO="runtime_render_model_clock_return";
    private static final List<JsonObject> FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static int stage,ticks,generation,ownerId=-1,failures;private static boolean done,drawn;
    private static long liveOwnerGeneration,firstFormModel;private static boolean retainedCurrentFrameSeen;
    private static Path output;
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void cleanup(){drawn=false;}
    public static void resetForBatch(){cleanup();stage=ticks=generation=failures=0;ownerId=-1;done=false;liveOwnerGeneration=firstFormModel=0;retainedCurrentFrameSeen=false;FRAMES.clear();ARTIFACTS.clear();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/model-clock-return-")+UUID.randomUUID());}
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try{
            if(++ticks>240)throw new IllegalStateException("model clock return timeout stage="+stage);
            if(stage==0){var p=new BareMetalCombatFixturePayload("24011","visual_melee_no_target");generation=p.generation();PacketDistributor.sendToServer(p);stage=1;return null;}
            if(!(mc.player.getVehicle() instanceof UnitEntity e)||e.getTestFixtureGeneration()!=generation||!e.hasAppliedUnitDefinition())return null;
            ownerId=e.getId();
            var liveOwner=dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.inspect(e);
            if(liveOwnerGeneration>0&&liveOwner!=null&&liveOwner.ownerGeneration()!=liveOwnerGeneration)throw new IllegalStateException("paired form swap replaced the live unit model owner");
            if(stage==1&&ready(e,"24011")&&UnitMeshRenderer.lastPlaybackAdvance(e).currentFrame()>4){
                if(liveOwner==null)throw new IllegalStateException("paired model has no actual live owner");
                liveOwnerGeneration=liveOwner.ownerGeneration();firstFormModel=UnitMeshRenderer.modelFrameClockProbe(e).modelInstance();transform();stage=2;return null;}
            if(stage==2&&ready(e,"24012")){transform();stage=3;return null;}
            if(stage==3&&ready(e,"24011")){
                long samples=FRAMES.stream().filter(f->"24011".equals(f.get("body").getAsString())&&f.get("stage").getAsInt()==3).count();
                if(samples<3)return null;if(!retainedCurrentFrameSeen)throw new IllegalStateException("parked form never consumed its actual current host delta");save(true,"");done=true;cleanup();return 0;
            }
        }catch(Exception x){failures=1;save(false,x.toString());done=true;cleanup();CapsuleArena.LOGGER.error("[Arena parked animation] fail",x);return failures;}
        return null;
    }
    private static boolean ready(UnitEntity e,String form){return e.getUnitId().equals(form)&&e.getTransformAnimationAction().isBlank()&&e.isSourceTransformInputReady()
            &&form.equals(UnitMeshRenderer.lastResolvedBodyUnit(e.getId()))&&UnitMeshRenderer.lastPlaybackAdvance(e)!=null;}
    private static void transform(){int k=dev.capsulearena.client.ClientSetup.TRANSFORM_KEY.getKey().getValue();ArenaKeyboardFixture.key(k,GLFW.GLFW_PRESS);ArenaKeyboardFixture.key(k,GLFW.GLFW_RELEASE);}
    private static boolean active(){return !done&&SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    public static void beforeWorldFrame(){drawn=false;}
    public static void observeDraw(UnitEntity e){if(active()&&e.getId()==ownerId)drawn=true;}
    public static void afterWorldFrame(){
        if(!active()||!drawn)return;var mc=Minecraft.getInstance();if(!(mc.player.getVehicle() instanceof UnitEntity e)||e.getId()!=ownerId)return;
        try(var im=net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())){
            if(FRAMES.size()>=256)throw new IllegalStateException("model clock frame bound exceeded");Files.createDirectories(output);
            var path=output.resolve(String.format(Locale.ROOT,"frame-%04d.png",FRAMES.size()));im.writeToFile(path);
            var g=new GsonBuilder().create();var row=new JsonObject();row.addProperty("stage",stage);row.addProperty("body",UnitMeshRenderer.lastResolvedBodyUnit(ownerId));
            row.addProperty("model",UnitMeshRenderer.lastRenderedModel(ownerId).toString());row.addProperty("movement",e.getMovementState());
            row.addProperty("transformAction",e.getTransformAnimationAction());row.addProperty("transformSource",e.getTransformSourceUnitId());
            row.add("playbackAdvance",g.toJsonTree(UnitMeshRenderer.lastPlaybackAdvance(e)));row.add("playbackRestore",g.toJsonTree(UnitMeshRenderer.lastModelPlaybackRestore(e)));
            row.add("actualOwner",g.toJsonTree(dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.inspect(e)));
            var clock=UnitMeshRenderer.modelFrameClockProbe(e);row.add("actualFrameReceipt",g.toJsonTree(clock));
            if(stage==3&&"24011".equals(row.get("body").getAsString())){
                if(clock==null||clock.modelInstance()!=firstFormModel||!clock.status().equals("SCHEDULED")
                        ||Float.floatToRawIntBits(clock.consumedTicks())!=Float.floatToRawIntBits(clock.hostDeltaTicks()))
                    throw new IllegalStateException("parked model reset or accumulated its host clock instead of consuming one current frame");
                retainedCurrentFrameSeen=true;
            }
            row.addProperty("framebuffer",root().relativize(path).toString().replace('\\','/'));FRAMES.add(row);
            var a=new JsonObject();a.addProperty("kind","actual-parked-clock-world-frame");a.addProperty("path",row.get("framebuffer").getAsString());a.addProperty("sha256",sha(path));ARTIFACTS.add(a);
        }catch(Exception x){throw new IllegalStateException("actual model-clock world capture failed",x);}
    }
    private static Path root(){return Path.of(System.getProperty("capsulearena.tests.projectRoot",".")).toAbsolutePath();}
    private static String sha(Path p)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p)));}
    private static void save(boolean passed,String error){try{Files.createDirectories(output);var g=new GsonBuilder().setPrettyPrinting().create();var r=new JsonObject();r.addProperty("passed",passed);r.addProperty("error",error);
            r.addProperty("scenario",SCENARIO);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.addProperty("retainedCurrentFrameSeen",retainedCurrentFrameSeen);r.add("worldFrames",g.toJsonTree(FRAMES));
            var p=output.resolve("receipt.json");Files.writeString(p,g.toJson(r));var a=new JsonObject();a.addProperty("kind","actual-parked-clock-trace");a.addProperty("path",root().relativize(p).toString().replace('\\','/'));a.addProperty("sha256",sha(p));ARTIFACTS.add(a);
        }catch(Exception x){throw new IllegalStateException("model-clock evidence save failed",x);}}
}
