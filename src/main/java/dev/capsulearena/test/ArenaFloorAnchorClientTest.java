package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Actual Space input, natural airborne pose, real Minecraft resource reload
 * and actual completed-world frames. No seek/pose/health/damage/anchor helper. */
public final class ArenaFloorAnchorClientTest {
    public static final String SCENARIO="runtime_render_floor_anchor_late_entry";
    private static int stage,ticks,generation,failures,beforeFrames,afterFrames,baselineCalculations;
    private static double startY;
    private static long baselineRendererInstance;
    private static boolean done;
    private static CompletableFuture<Void> reload;
    private static Path output;
    private static ZipOutputStream archive;
    private static String frameFailure="";
    private static final List<JsonObject> FRAMES=new java.util.ArrayList<>(),ARTIFACTS=new java.util.ArrayList<>();
    private ArenaFloorAnchorClientTest() { }
    public static void resetForBatch(){cleanup();stage=ticks=generation=failures=beforeFrames=afterFrames=baselineCalculations=0;
        startY=0;baselineRendererInstance=0;done=false;reload=null;frameFailure="";FRAMES.clear();ARTIFACTS.clear();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/floor-anchor-")+UUID.randomUUID());}
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try {
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            if(mc.getOverlay()!=null)return null;
            if(++ticks>500)throw new IllegalStateException("floor anchor lifecycle timeout stage="+stage);
            if(stage==0){var request=new BareMetalCombatFixturePayload("10014","visual_melee_no_target");generation=request.generation();
                PacketDistributor.sendToServer(request);stage=1;ticks=0;return null;}
            var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            var probe=UnitMeshRenderer.modelFloorAnchorProbe(owner);
            if(stage==1){
                if(ticks<12||probe==null)return null;
                baselineCalculations=probe.calculations();baselineRendererInstance=probe.rendererInstanceId();startY=owner.getY();space(true);stage=2;ticks=0;return null;
            }
            if(stage==2){
                if(beforeFrames<6||owner.getY()<startY+.25)return null;
                // This is the same production reload operation used by F3+T,
                // not an artificial renderer-state eviction or a second game.
                reload=mc.reloadResourcePacks();stage=3;ticks=0;return null;
            }
            if(stage==3){
                if(!reload.isDone())return null;reload.join();stage=4;ticks=0;return null;
            }
            if(stage==4){
                if(probe==null||afterFrames<8)return null;
                // Minecraft may replace the whole EntityRenderer during F3+T.
                // Its private calculation count correctly restarts at one.
                if(probe.rendererInstanceId()==baselineRendererInstance&&probe.calculations()<=baselineCalculations)
                    throw new IllegalStateException("same renderer retained the old asset floor reference");
                space(false);stage=5;ticks=0;return null;
            }
            if(stage==5&&ticks>=4)return finish();
            return null;
        }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("[Arena floor anchor] actual client failed",e);return finish();}
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(done||stage<1||stage>4||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation)return;
        var probe=UnitMeshRenderer.modelFloorAnchorProbe(owner);if(probe==null)return;
        try {
            if(FRAMES.size()>=400)throw new IllegalStateException("bounded floor frame window exceeded");
            if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip")));}
            byte[] bytes;try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){bytes=image.asByteArray();}
            String name=String.format("%04d.png",FRAMES.size());archive.putNextEntry(new ZipEntry(name));archive.write(bytes);archive.closeEntry();
            var gson=new GsonBuilder().create();var row=new JsonObject();row.addProperty("file",name);row.addProperty("sha256",hash(bytes));
            row.addProperty("phase",stage==1?"baseline":stage==2?"airborne-before-reload":stage==3?"reload": "airborne-after-reload");
            row.addProperty("unit",owner.getUnitId());row.addProperty("tick",owner.level().getGameTime());row.addProperty("movement",owner.getMovementState());
            row.addProperty("y",owner.getY());row.add("anchorProbe",gson.toJsonTree(probe));row.add("camera",gson.toJsonTree(camera.getPosition()));
            row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));FRAMES.add(row);
            boolean distinctPose=Math.abs(probe.livePoseMinimumY()-probe.reference().minimumY())>.01f;
            if(stage==2&&owner.getY()>startY+.25&&distinctPose)beforeFrames++;
            if(stage==4&&owner.getY()>startY+.25&&distinctPose)afterFrames++;
        }catch(Exception e){frameFailure=e.toString();}
    }
    private static Integer finish(){
        done=true;cleanup();
        try {
            Files.createDirectories(output);var gson=new GsonBuilder().setPrettyPrinting().create();var receipt=new JsonObject();
            receipt.addProperty("scenario",SCENARIO);receipt.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("passed",failures==0);receipt.addProperty("frameFailure",frameFailure);receipt.addProperty("baselineCalculations",baselineCalculations);
            receipt.addProperty("baselineRendererInstance",baselineRendererInstance);
            receipt.addProperty("airborneBeforeFrames",beforeFrames);receipt.addProperty("airborneAfterFrames",afterFrames);receipt.addProperty("startY",startY);
            receipt.add("frames",gson.toJsonTree(FRAMES));receipt.addProperty("scope","actual Space/normal flight + real resource reload + actual world framebuffer; fixed MC idle origin, not original native world-origin/pixel parity");
            var path=output.resolve("receipt.json");Files.writeString(path,gson.toJson(receipt)+"\n");
            for(var p:List.of(path,output.resolve("frames.zip")))if(Files.isRegularFile(p)){
                var a=new JsonObject();a.addProperty("path",root().relativize(p).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(p)));
                a.addProperty("kind",p.equals(path)?"floor-anchor-natural-lifecycle":"floor-anchor-world-frames");ARTIFACTS.add(a);}
            CapsuleArena.LOGGER.info("[Arena floor anchor] actual client passed={} before={} after={} frames={}",failures==0,beforeFrames,afterFrames,FRAMES.size());
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("floor anchor evidence failed",e);}
        return failures;
    }
    private static void space(boolean down){int key=Minecraft.getInstance().options.keyJump.getKey().getValue();ArenaKeyboardFixture.key(key,down?org.lwjgl.glfw.GLFW.GLFW_PRESS:org.lwjgl.glfw.GLFW.GLFW_RELEASE);}
    public static void cleanup(){if(Minecraft.getInstance().player!=null)space(false);if(archive!=null){try{archive.close();}catch(Exception e){frameFailure=e.toString();}archive=null;}}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static UnitEntity current(){var player=Minecraft.getInstance().player;return player!=null&&player.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] data)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));}
}
