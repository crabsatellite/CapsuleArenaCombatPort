package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Three real walking loop boundaries on actual input/network/renderer. No
 * animation seek, duration/rate helper or artificially stalled render frame. */
public final class ArenaLocomotionClockClientTest {
    public static final String SCENARIO="runtime_render_locomotion_loop_clock";
    private static int stage,ticks,generation,failures,wraps;
    private static long epoch;
    private static boolean done;
    private static Path output;
    private static ZipOutputStream archive;
    private static String frameFailure="";
    private static final List<JsonObject> FRAMES=new java.util.ArrayList<>(),ARTIFACTS=new java.util.ArrayList<>();
    private ArenaLocomotionClockClientTest() { }
    public static void resetForBatch(){cleanup();stage=ticks=generation=failures=wraps=0;epoch=-1;done=false;frameFailure="";
        FRAMES.clear();ARTIFACTS.clear();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/locomotion-clock-")+UUID.randomUUID());}
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try {
            if(++ticks>320)throw new IllegalStateException("locomotion clock timeout stage="+stage+" wraps="+wraps);
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            if(stage==0){var request=new BareMetalCombatFixturePayload("10058","visual_melee_no_target");generation=request.generation();PacketDistributor.sendToServer(request);stage=1;ticks=0;return null;}
            var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(stage==1){if(ticks<16||!owner.onGround()||UnitMeshRenderer.lastActionDraw(owner)==null)return null;left(true);stage=2;ticks=0;return null;}
            if(stage==2&&wraps>=3&&FRAMES.size()>=18)return finish();
            return null;
        }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("[Arena locomotion clock] failed",e);return finish();}
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(done||stage!=2||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation||owner.getVisualMovementFsmState()!=MovementState.RUN)return;
        var draw=UnitMeshRenderer.lastActionDraw(owner);var advance=UnitMeshRenderer.lastPlaybackAdvance(owner);
        if(draw==null||advance==null||draw.renderTick()!=owner.level().getGameTime())return;
        try {
            if(FRAMES.size()>=320)throw new IllegalStateException("bounded locomotion framebuffer window exceeded");
            if(!advance.looping()||advance.scheduled()||advance.wasFinished()||!draw.animation().getPath().endsWith("22463.ani"))
                throw new IllegalStateException("natural RUN did not expose the native ordinary looping clock");
            if(epoch<0)epoch=advance.epoch();else if(epoch!=advance.epoch())throw new IllegalStateException("walking loop restarted ChangeAni epoch");
            float calculated=(float)((double)(advance.deltaTicks()/20f)*30.0*advance.consumedRate()+advance.previousFrame());
            float expected=calculated>=advance.terminalFrame()?0:calculated;
            if(Math.abs(expected-advance.currentFrame())>1e-5)throw new IllegalStateException("actual walk clock differs from original BEFE50 boundary");
            boolean wrapped=calculated>=advance.terminalFrame();if(wrapped)wraps++;
            var query=UnitMeshRenderer.lastObsFrameQuery(owner);
            if(query==null||!query.action().equals("run_left")||query.previousFrame()!=advance.previousFrame()
                    ||query.currentFrame()!=advance.currentFrame()||query.terminalFrame()!=advance.terminalFrame())
                throw new IllegalStateException("ordinary OBS query did not consume the actual float advance receipt");
            if(wrapped&&!query.eventFrames().isEmpty())throw new IllegalStateException("wrap replayed a synthetic OBS head/tail");
            if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip")));}
            var gson=new GsonBuilder().create();var row=new JsonObject();row.add("draw",gson.toJsonTree(draw));row.add("advance",gson.toJsonTree(advance));
            row.add("obsQuery",gson.toJsonTree(query));
            var curveInput=draw.curveInput();
            if(curveInput!=null)row.add("externalCurveInput",gson.toJsonTree(curveInput));
            var loaded=UnitMeshRenderer.loadedAnimationAssets(owner);
            if(loaded!=null&&loaded.modelRigInput()!=null){if(!loaded.model().equals(loaded.modelRigInput().original()))throw new IllegalStateException("model rig belongs to another loaded model");row.add("externalModelRigInput",gson.toJsonTree(loaded.modelRigInput()));}
            row.addProperty("wrapped",wrapped);row.addProperty("gameTick",owner.level().getGameTime());row.add("position",gson.toJsonTree(owner.position()));
            row.addProperty("movement",owner.getVisualMovementFsmState().name());row.addProperty("direction",owner.getMovementDirection());
            byte[] bytes;try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){bytes=image.asByteArray();}
            String name=String.format("%04d.png",FRAMES.size());archive.putNextEntry(new ZipEntry(name));archive.write(bytes);archive.closeEntry();
            row.addProperty("file",name);row.addProperty("sha256",hash(bytes));row.add("camera",gson.toJsonTree(camera.getPosition()));
            row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));FRAMES.add(row);
        }catch(Exception e){frameFailure=e.toString();}
    }
    private static Integer finish(){done=true;cleanup();
        try {
            Files.createDirectories(output);var gson=new GsonBuilder().setPrettyPrinting().create();var r=new JsonObject();
            r.addProperty("scenario",SCENARIO);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.addProperty("passed",failures==0);
            r.addProperty("frameFailure",frameFailure);r.addProperty("wraps",wraps);r.addProperty("epoch",epoch);r.add("frames",gson.toJsonTree(FRAMES));
            r.addProperty("scope","natural physical A, actual C2S/S2C/render advances and complete walking-loop world frame window; not all wrapper caller/OBS/PCM/original pixels");
            var p=output.resolve("receipt.json");Files.writeString(p,gson.toJson(r)+"\n");
            for(var file:List.of(p,output.resolve("frames.zip")))if(Files.isRegularFile(file)){
                var a=new JsonObject();a.addProperty("path",root().relativize(file).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(file)));
                a.addProperty("kind",file.equals(p)?"locomotion-clock-trace":"locomotion-clock-world-frames");ARTIFACTS.add(a);}
            CapsuleArena.LOGGER.info("[Arena locomotion clock] passed={} wraps={} frames={}",failures==0,wraps,FRAMES.size());
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("locomotion clock evidence failed",e);}return failures;}
    public static void cleanup(){var mc=Minecraft.getInstance();if(mc.player!=null)left(false);
        if(archive!=null){try{archive.close();}catch(Exception e){frameFailure=e.toString();}archive=null;}}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static void left(boolean down){int key=Minecraft.getInstance().options.keyLeft.getKey().getValue();ArenaKeyboardFixture.key(key,down?org.lwjgl.glfw.GLFW.GLFW_PRESS:org.lwjgl.glfw.GLFW.GLFW_RELEASE);}
    private static UnitEntity current(){var player=Minecraft.getInstance().player;return player!=null&&player.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] b)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
}
