package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.SourceJumpCurve;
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

/** Physical Space held through the native cap, then released and naturally
 * landed. Act writes no position/velocity/clock/pose/FSM/gauge/terrain fields. */
public final class ArenaJumpHoldClientTest {
    public static final String SCENARIO="runtime_input_jump_hold_cap";
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().create();
    private static int stage,ticks,generation,failures,plateauSamples;
    private static long lastFrameTick;
    private static double floorY,plateauY;
    private static boolean done;
    private static String frameFailure="";
    private static Path output;
    private static ZipOutputStream archive;
    private static CompletableFuture<JsonObject> fence;
    private static final List<JsonObject> TRACE=new java.util.ArrayList<>(),FRAMES=new java.util.ArrayList<>(),ARTIFACTS=new java.util.ArrayList<>();
    private static JsonObject serverPlateau,serverLanded;
    private ArenaJumpHoldClientTest() { }
    public static void resetForBatch(){
        cleanup();stage=ticks=generation=failures=plateauSamples=0;lastFrameTick=-1;done=false;frameFailure="";
        floorY=plateauY=0;fence=null;serverPlateau=serverLanded=null;TRACE.clear();FRAMES.clear();ARTIFACTS.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/jump-hold-")+UUID.randomUUID());
    }
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try {
            if(++ticks>260)throw new IllegalStateException("jump hold timeout stage="+stage);
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            if(stage==0){var r=new BareMetalCombatFixturePayload("10001","visual_melee_no_target");generation=r.generation();PacketDistributor.sendToServer(r);next(1);return null;}
            var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(stage==1){
                if(ticks<16||!owner.onGround()||UnitMeshRenderer.lastActionDraw(owner)==null)return null;
                floorY=owner.getY();jump(true);next(2);return null;
            }
            if(stage>=2){var row=sample(owner);row.addProperty("stage",stage);row.addProperty("stageTick",ticks);TRACE.add(row);}
            if(stage==2){
                if(ticks>=32){
                    if(!mc.options.keyJump.isDown()||!owner.isClientSourceJumpActive()||owner.getClientSourceJumpFrames()!=80
                            ||owner.getClientSourceVerticalStep()!=0||owner.onGround())
                        throw new IllegalStateException("held native cap prematurely entered release");
                    if(plateauSamples++==0)plateauY=owner.getY();
                    if(Math.abs(owner.getY()-plateauY)>1e-5)throw new IllegalStateException("held cap drifted vertically");
                }
                if(ticks<42)return null;
                double expected=hostHeight(owner.getSourceJumpScale());
                if(Math.abs(plateauY-floorY-expected)>1e-8)throw new IllegalStateException("held source/host height differs: "+(plateauY-floorY)+" expected="+expected);
                fence=serverFence(owner);next(3);return null;
            }
            if(stage==3){
                if(!fence.isDone())return null;serverPlateau=fence.join();
                if(!serverPlateau.get("uuid").getAsString().equals(owner.getUUID().toString())
                        ||Math.abs(serverPlateau.get("y").getAsDouble()-plateauY)>1e-4)
                    throw new IllegalStateException("vehicle packets did not reach server plateau");
                jump(false);next(4);return null;
            }
            if(stage==4){
                if(ticks==5&&(!(owner.getY()<plateauY-.04)||!(owner.getClientSourceVerticalStep()<0)))
                    throw new IllegalStateException("physical Space release did not resume gravity");
                if(ticks<6||!owner.onGround())return null;
                if(Math.abs(owner.getY()-floorY)>1e-4)throw new IllegalStateException("natural landing missed fixture floor");
                fence=serverFence(owner);next(5);return null;
            }
            if(stage==5){if(!fence.isDone())return null;serverLanded=fence.join();
                if(Math.abs(serverLanded.get("y").getAsDouble()-floorY)>1e-4)throw new IllegalStateException("server did not receive natural landing");
                if(FRAMES.size()<24)throw new IllegalStateException("actual renderer window incomplete");return finish();}
            return null;
        }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("[Arena jump hold] failed",e);return finish();}
    }
    private static JsonObject sample(UnitEntity owner){
        var r=new JsonObject();r.addProperty("gameTick",owner.level().getGameTime());r.addProperty("entityTick",owner.tickCount);
        r.addProperty("uuid",owner.getUUID().toString());r.addProperty("y",owner.getY());r.addProperty("grounded",owner.onGround());
        r.addProperty("space",Minecraft.getInstance().options.keyJump.isDown());r.addProperty("sourceUpdates",owner.getClientSourceJumpFrames());
        r.addProperty("sourceStep",owner.getClientSourceVerticalStep());r.addProperty("sourceActive",owner.isClientSourceJumpActive());
        r.addProperty("scale",owner.getSourceJumpScale());r.addProperty("boost",owner.getBoostGauge());return r;
    }
    /** 21.1.219 Entity.move checks collided displacement.lengthSqr()>1e-7
     * before setPos. Keep this host loss visible, never tune the source curve. */
    private static double hostHeight(float scale){
        double height=0;for(int update=0;update<81;update+=3){
            double d=SourceJumpCurve.minecraftTickDelta(update,false,scale);
            if(d*d>1.0E-7)height+=d;
        }return height;
    }
    private static CompletableFuture<JsonObject> serverFence(UnitEntity owner){
        var mc=Minecraft.getInstance();var result=new CompletableFuture<JsonObject>();UUID id=owner.getUUID();
        mc.getSingleplayerServer().execute(()->{try{var entity=mc.getSingleplayerServer().overworld().getEntity(id);
            if(!(entity instanceof UnitEntity g))throw new IllegalStateException("source vehicle absent at server fence");
            var r=new JsonObject();r.addProperty("uuid",g.getUUID().toString());r.addProperty("y",g.getY());r.addProperty("gameTick",g.level().getGameTime());
            r.addProperty("grounded",g.onGround());r.addProperty("pilot",g.getControllingPassenger() instanceof net.minecraft.world.entity.player.Player);result.complete(r);
        }catch(Throwable e){result.completeExceptionally(e);}});return result;
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(done||stage<2||stage>5||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation||lastFrameTick==owner.tickCount)return;
        var draw=UnitMeshRenderer.lastActionDraw(owner);if(draw==null||draw.renderTick()!=owner.level().getGameTime())return;
        try {
            if(FRAMES.size()>=220)throw new IllegalStateException("jump hold frame bound exceeded");
            if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip")));}
            var row=sample(owner);row.addProperty("stage",stage);row.add("draw",GSON.toJsonTree(draw));
            row.add("camera",GSON.toJsonTree(camera.getPosition()));row.add("view",GSON.toJsonTree(view.get(new float[16])));row.add("projection",GSON.toJsonTree(projection.get(new float[16])));
            byte[] bytes;try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){bytes=image.asByteArray();}
            String name=String.format("%04d.png",FRAMES.size());archive.putNextEntry(new ZipEntry(name));archive.write(bytes);archive.closeEntry();
            row.addProperty("file",name);row.addProperty("sha256",hash(bytes));FRAMES.add(row);lastFrameTick=owner.tickCount;
        }catch(Throwable e){frameFailure=e.toString();}
    }
    private static Integer finish(){done=true;cleanup();try{
        Files.createDirectories(output);var r=new JsonObject();r.addProperty("scenario",SCENARIO);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
        r.addProperty("passed",failures==0);r.addProperty("frameFailure",frameFailure);r.addProperty("floorY",floorY);r.addProperty("plateauY",plateauY);r.addProperty("plateauSamples",plateauSamples);
        r.add("trace",GSON.toJsonTree(TRACE));r.add("frames",GSON.toJsonTree(FRAMES));r.add("serverPlateau",serverPlateau);r.add("serverLanded",serverLanded);
        r.addProperty("scope","physical Space/native-cap/release/natural-landing, vehicle packets and actual world renderer; not complete JumpFSM/gauge exhaustion/flight/carrier/native-pixels parity");
        var p=output.resolve("receipt.json");Files.writeString(p,GSON.toJson(r)+"\n");
        for(var f:List.of(p,output.resolve("frames.zip")))if(Files.isRegularFile(f)){var a=new JsonObject();a.addProperty("path",root().relativize(f).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(f)));a.addProperty("kind",f.equals(p)?"jump-hold-trace":"jump-hold-world-frames");ARTIFACTS.add(a);}
        CapsuleArena.LOGGER.info("[Arena jump hold] passed={} plateauSamples={} height={} frames={}",failures==0,plateauSamples,plateauY-floorY,FRAMES.size());
    }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("jump hold evidence failed",e);}return failures;}
    public static void cleanup(){var mc=Minecraft.getInstance();if(mc.player!=null)jump(false);if(archive!=null){try{archive.close();}catch(Exception e){frameFailure=e.toString();}archive=null;}}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static void jump(boolean down){ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyJump.getKey().getValue(),down?org.lwjgl.glfw.GLFW.GLFW_PRESS:org.lwjgl.glfw.GLFW.GLFW_RELEASE);}
    private static void next(int value){stage=value;ticks=0;}
    private static UnitEntity current(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}
