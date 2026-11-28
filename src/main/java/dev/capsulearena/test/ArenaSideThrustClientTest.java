package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.BareMetalMovementLoadoutPayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** PhysicalQ thenE, real C2S/server entry/S2C and actual renderer/framebuffer.
 * Act writes no entity/FSM/position/velocity/gauge/clock state. */
public final class ArenaSideThrustClientTest {
    public static final String SCENARIO="runtime_input_native_side_thrust";
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().serializeNulls().create();
    private static int stage,ticks,generation,phase,failures,idleTicks;
    private static boolean done;
    private static String failure="";
    private static Path output;
    private static ZipOutputStream archive;
    private static CompletableFuture<JsonObject> fence;
    private static JsonObject serverFinal;
    private static Vec3 start,left;
    private static final List<JsonObject> TRACE=new ArrayList<>(),FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final List<Set<Integer>> SEEN=List.of(new HashSet<>(),new HashSet<>());
    private static final List<Set<Integer>> DRAWN=List.of(new HashSet<>(),new HashSet<>());
    private ArenaSideThrustClientTest(){}
    public static void resetForBatch(){
        cleanup();stage=ticks=generation=phase=failures=idleTicks=0;done=false;failure="";
        fence=null;serverFinal=null;start=left=Vec3.ZERO;TRACE.clear();FRAMES.clear();ARTIFACTS.clear();
        SEEN.forEach(Set::clear);DRAWN.forEach(Set::clear);
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/native-side-thrust-")+UUID.randomUUID());
    }
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try{
            if(++ticks>220)throw new IllegalStateException("native side timeout stage="+stage);
            if(!failure.isEmpty())throw new IllegalStateException(failure);
            if(stage==0){var r=new BareMetalCombatFixturePayload("10001","visual_melee_no_target");generation=r.generation();PacketDistributor.sendToServer(r);next(1);return null;}
            var g=current();if(g==null||g.getTestFixtureGeneration()!=generation||!g.hasAppliedUnitDefinition())return null;
            if(stage==1){if(ticks<16||!g.onGround()||UnitMeshRenderer.lastActionDraw(g)==null)return null;
                PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("30192"));next(2);return null;}
            if(stage==2){if(!g.getSourceCustomMovementSkillIds().equals(List.of(30192))||!g.areSourceSideInputsObserved())return null;
                begin(g,0);next(3);return null;}
            if(mc.screen!=null)throw new IllegalStateException("Q/E opened vanilla UI while piloting");
            if(stage==3||stage==5){
                if(ticks==1)key(false);
                var state=g.getMovementFSM().getCurrentState();SEEN.get(phase).add(state.getStateId());
                TRACE.add(sample(g));
                if(state==MovementState.DASH)throw new IllegalStateException("physical side key entered fabricated state20");
                if(state==MovementState.THRUST_DASH){
                    double direction=g.getMovementFSM().getVelocity().dot(left)*(phase==0?1:-1);
                    if(direction<=0)throw new IllegalStateException("side recurrence travels in wrong facing-relative direction");
                }
                if(SEEN.get(phase).containsAll(Set.of(6,7,8))&&state==MovementState.WAIT){
                    if((g.position().subtract(start).dot(left))*(phase==0?1:-1)<=0)
                        throw new IllegalStateException("actual Minecraft travel did not move in source side direction");
                    fence=serverFence(g);next(phase==0?4:6);
                }
                return null;
            }
            if(stage==4){if(!fence.isDone())return null;verifyFence(fence.join(),1);
                if(++idleTicks<10)return null;begin(g,1);next(5);return null;}
            if(stage==6){if(!fence.isDone())return null;serverFinal=fence.join();verifyFence(serverFinal,2);
                for(int p=0;p<2;p++)if(!DRAWN.get(p).containsAll(Set.of(6,7,8)))throw new IllegalStateException("actual renderer omitted a side phase: "+DRAWN);
                PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload(""));next(7);return null;}
            if(stage==7){if(!g.getSourceCustomMovementSkillIds().isEmpty())return null;
                if(FRAMES.size()<12)throw new IllegalStateException("actual side framebuffer window missing");return finish();}
            return null;
        }catch(Throwable e){failure=e.toString();failures++;CapsuleArena.LOGGER.error("[Arena native side] failed",e);return finish();}
    }
    private static void begin(UnitEntity g,int p){phase=p;start=g.position();double yaw=Math.toRadians(g.getYRot());left=new Vec3(Math.cos(yaw),0,Math.sin(yaw));key(true);}
    private static void verifyFence(JsonObject f,int count){
        if(!f.get("pilot").getAsBoolean()||f.getAsJsonArray("events").size()!=count)throw new IllegalStateException("server native side entry count/pilot differs");
        for(var e:f.getAsJsonArray("events")){var event=e.getAsJsonObject();var r=event.getAsJsonObject("result");
            if(event.get("moveMember").getAsInt()!=0x84||event.get("sourceStep").getAsInt()<1
                    ||!r.get("disposition").getAsString().equals("APPLIED")||r.get("amount").getAsFloat()!=13.5f)
                throw new IllegalStateException("real C2S native P2 entry differs");}
    }
    private static JsonObject sample(UnitEntity g){var r=new JsonObject();r.addProperty("phase",phase);r.addProperty("stage",stage);
        r.addProperty("tick",g.tickCount);r.addProperty("gameTick",g.level().getGameTime());r.addProperty("state",g.getMovementFSM().getCurrentState().getStateId());
        r.addProperty("pending",g.getMovementFSM().getPendingSourceState()==null?0:g.getMovementFSM().getPendingSourceState().getStateId());
        r.addProperty("remainingUpdates",g.getMovementFSM().getSideThrustRemainingSourceUpdates());r.add("position",GSON.toJsonTree(g.position()));
        r.add("velocity",GSON.toJsonTree(g.getMovementFSM().getVelocity()));r.addProperty("boost",g.getBoostGauge());return r;}
    private static CompletableFuture<JsonObject> serverFence(UnitEntity owner){
        var future=new CompletableFuture<JsonObject>();UUID id=owner.getUUID();var server=Minecraft.getInstance().getSingleplayerServer();
        server.execute(()->{try{if(!(server.overworld().getEntity(id) instanceof UnitEntity g))throw new IllegalStateException("server side owner absent");
            var r=new JsonObject();r.addProperty("uuid",id.toString());r.addProperty("pilot",g.getControllingPassenger() instanceof net.minecraft.world.entity.player.Player);
            r.add("events",GSON.toJsonTree(g.getSourceMoveGaugeEvents()));future.complete(r);
        }catch(Throwable e){future.completeExceptionally(e);}});return future;
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(done||stage<3||stage>6||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var g=current();if(g==null||g.getTestFixtureGeneration()!=generation)return;
        var draw=UnitMeshRenderer.lastActionDraw(g);if(draw==null||draw.renderTick()!=g.level().getGameTime())return;
        try{
            if(FRAMES.size()>=420)throw new IllegalStateException("bounded side frame window exceeded");
            if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip")));}
            var row=sample(g);row.add("draw",GSON.toJsonTree(draw));row.add("camera",GSON.toJsonTree(camera.getPosition()));
            var slot=UnitMeshRenderer.lastRenderedAnimationSlot(g.getId());float rate=UnitMeshRenderer.lastRenderedAnimationRate(g.getId());
            row.addProperty("animation",slot==null?"":slot.getId());row.addProperty("rate",rate);
            var state=g.getVisualMovementFsmState();
            if(state==MovementState.THRUST_START||state==MovementState.THRUST_DASH||state==MovementState.THRUST_END){
                String expected="boost_"+(phase==0?"left":"right")+"_0"+(state==MovementState.THRUST_START?1:state==MovementState.THRUST_DASH?2:3);
                float expectedRate=g.getSourceBoostAnimationPlaybackRate(expected);
                if(slot==null||!slot.getId().equals(expected)||Math.abs(rate-expectedRate)>.00001f)
                    throw new IllegalStateException("actual side renderer action/rate differs: "+slot+"/"+rate+" expected="+expected+"/"+expectedRate);
                DRAWN.get(phase).add(state.getStateId());
            }
            byte[] bytes;try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){bytes=image.asByteArray();}
            String name=String.format("%05d.png",FRAMES.size());archive.putNextEntry(new ZipEntry(name));archive.write(bytes);archive.closeEntry();
            row.addProperty("file",name);row.addProperty("sha256",hash(bytes));FRAMES.add(row);
        }catch(Throwable e){failure=e.toString();}
    }
    private static Integer finish(){done=true;cleanup();if(!failure.isEmpty()&&failures==0)failures++;try{
        Files.createDirectories(output);var r=new JsonObject();r.addProperty("scenario",SCENARIO);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
        r.addProperty("passed",failures==0&&failure.isEmpty());r.addProperty("failure",failure);r.add("trace",GSON.toJsonTree(TRACE));r.add("frames",GSON.toJsonTree(FRAMES));
        r.add("seen",GSON.toJsonTree(SEEN));r.add("drawn",GSON.toJsonTree(DRAWN));r.add("serverFinal",serverFinal);
        r.addProperty("scope","physicalQ/E -> current source side6/7/8, C2S/S2C actual P2/BA4, actual Minecraft travel and every captured renderer frame; full retained-model ownership/original pixels/PCM/native contact remain OPEN");
        var p=output.resolve("receipt.json");Files.writeString(p,GSON.toJson(r)+"\n");
        for(var file:List.of(p,output.resolve("frames.zip")))if(Files.isRegularFile(file)){
            var a=new JsonObject();a.addProperty("path",root().relativize(file).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(file)));
            a.addProperty("kind",file.equals(p)?"native-side-trace":"native-side-framebuffer");ARTIFACTS.add(a);}
    }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("native side evidence failed",e);}return failures;}
    public static void cleanup(){if(Minecraft.getInstance().player!=null){for(var key:List.of(Minecraft.getInstance().options.keyDrop,Minecraft.getInstance().options.keyInventory))
        ArenaKeyboardFixture.key(key.getKey().getValue(),org.lwjgl.glfw.GLFW.GLFW_RELEASE);}
        if(archive!=null){try{archive.close();}catch(Exception e){failure=e.toString();}archive=null;}}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static void key(boolean pressed){var mc=Minecraft.getInstance();var key=phase==0?mc.options.keyDrop:mc.options.keyInventory;
        ArenaKeyboardFixture.key(key.getKey().getValue(),pressed?org.lwjgl.glfw.GLFW.GLFW_PRESS:org.lwjgl.glfw.GLFW.GLFW_RELEASE);}
    private static void next(int s){stage=s;ticks=0;}
    private static UnitEntity current(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] b)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
}
