package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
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

/** Real double-W, mouse consumer, C2S/S2C, server Move/P1 and framebuffer.
 * Raw Jump/model handles and full native input admission remain OPEN. */
public final class ArenaBoostGaugeClientTest {
    public static final String SCENARIO="runtime_input_native_boost_gauge";
    public static final String STRAIGHT_SCENARIO="runtime_input_boost_camera_straight";
    public static final String AIR_SCENARIO="runtime_input_air_boost_terminal";
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().serializeNulls().create();
    private static int stage,ticks,generation,failures,turns;
    private static boolean done;
    private static boolean mouseOwned;
    private static boolean airJumpPressed,airJumpReleased;
    private static int airReleaseSourceStep;
    private static String activeScenario=SCENARIO;
    private static int startPairs,previousState;
    private static Vec3 previousPosition;
    private static String failure="";
    private static Path output;
    private static ZipOutputStream archive;
    private static CompletableFuture<JsonObject> fence;
    private static JsonObject serverFinal;
    private static Vec3 start;
    private static float startYaw;
    private static final List<JsonObject> TRACE=new ArrayList<>(),FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final Set<Integer> SEEN=new HashSet<>(),DRAWN=new HashSet<>();
    private ArenaBoostGaugeClientTest(){}
    public static boolean handles(String scenario){return SCENARIO.equals(scenario)||STRAIGHT_SCENARIO.equals(scenario)||AIR_SCENARIO.equals(scenario);}
    public static void resetForBatch(){
        resetForBatch(SCENARIO);
    }
    public static void resetForBatch(String scenario){
        if(!handles(scenario))throw new IllegalArgumentException("unknown boost evidence scenario");
        cleanup();stage=ticks=generation=failures=turns=0;done=false;failure="";
        fence=null;serverFinal=null;start=Vec3.ZERO;startYaw=0;
        activeScenario=scenario;
        airJumpPressed=airJumpReleased=false;airReleaseSourceStep=-1;
        startPairs=0;previousState=-1;previousPosition=null;
        TRACE.clear();FRAMES.clear();ARTIFACTS.clear();SEEN.clear();DRAWN.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/native-boost-gauge-")+UUID.randomUUID());
    }
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try{
            if(++ticks>200)throw new IllegalStateException("boost gauge timeout stage="+stage);
            if(!failure.isEmpty())throw new IllegalStateException(failure);
            if(stage==0){var r=new BareMetalCombatFixturePayload("10001","visual_melee_no_target");generation=r.generation();PacketDistributor.sendToServer(r);next(1);return null;}
            var g=current();if(g==null||g.getTestFixtureGeneration()!=generation||!g.hasAppliedUnitDefinition())return null;
            if(stage==1){if(ticks<16||!g.onGround()||UnitMeshRenderer.lastActionDraw(g)==null)return null;
                PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("30472"));next(2);return null;}
            if(stage==2){if(!g.getSourceCustomMovementSkillIds().equals(List.of(30472)))return null;
                start=g.position();startYaw=g.getYRot();
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());mouseOwned=true;
                key(true);next(3);return null;}
            if(stage==3){if(ticks>=2){key(false);next(4);}return null;}
            if(stage==4){if(ticks>=2){key(true);next(5);}return null;}
            if(stage==5||stage==6){
                if(mc.screen!=null)throw new IllegalStateException("boost input opened vanilla UI");
                int state=g.getMovementFSM().getCurrentState().getStateId();SEEN.add(state);TRACE.add(sample(g));
                if(state==3&&previousState==3){
                    if(g.position().distanceToSqr(previousPosition)>1e-12||g.getMovementFSM().getTickDisplacement().lengthSqr()>1e-12)
                        throw new IllegalStateException("actual BOOST_START moved despite no source3 translation");
                    startPairs++;
                }
                previousState=state;previousPosition=g.position();
                if(stage==5){
                    if(activeScenario.equals(AIR_SCENARIO)){
                        if(state==4&&!airJumpPressed){jump(true);airJumpPressed=true;}
                        var kernel=g.getPredictedSourceJumpActionSnapshot();
                        if(airJumpPressed&&kernel.sourceStep()==12){
                            airReleaseSourceStep=kernel.sourceStep();key(false);next(6);
                        }else if(kernel.sourceStep()>12)throw new IllegalStateException("missed exact Jump terminal input boundary");
                        return null;
                    }
                    if(activeScenario.equals(SCENARIO)&&(ticks==8||ticks==9)){
                        ((SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(12,0,.05);turns++;
                    }
                    if(ticks>=18){key(false);next(6);}return null;
                }
                if(state==1&&g.getServerSyncedMovementFsmState()==MovementState.WAIT){
                    if(activeScenario.equals(AIR_SCENARIO)){
                        boolean candidate=g.getSourceControllerPhases().stream().anyMatch(p->p.phase().equals("CLIENT_MOVE")
                                &&p.moveState()==MovementState.BOOST_END&&p.endJump48()==dev.capsulearena.movement.SourceGaugeRuntime.Truth.UNKNOWN
                                &&p.jump().current()==dev.capsulearena.movement.SourceJumpActionRuntime.START
                                &&p.jump().pending()==dev.capsulearena.movement.SourceJumpActionRuntime.JUMP);
                        if(!candidate)throw new IllegalStateException("real client lost the interleaved terminal window or fabricated raw knowledge");
                        if(!airJumpReleased){jump(false);airJumpReleased=true;}
                    }else if(!SEEN.containsAll(Set.of(3,4,5))||!DRAWN.containsAll(Set.of(3,4,5)))
                        throw new IllegalStateException("ordinary boost input/render phase missing: "+SEEN+" / "+DRAWN);
                    if((activeScenario.equals(SCENARIO)?turns!=2||g.getYRot()==startYaw:turns!=0||g.getYRot()!=startYaw)
                            ||startPairs<1||g.position().subtract(start).horizontalDistance()==0)
                        throw new IllegalStateException("actual mouse/travel path did not execute");
                    fence=serverFence(g);next(7);
                }return null;
            }
            if(stage==7){if(!fence.isDone())return null;serverFinal=fence.join();verifyFence(serverFinal);
                if(activeScenario.equals(AIR_SCENARIO)){
                    boolean early=false;
                    for(var value:serverFinal.getAsJsonArray("controllerPhases")){
                        var p=value.getAsJsonObject();if(p.get("phase").getAsString().equals("MOVE")
                                &&p.get("moveState").getAsString().equals("BOOST_END")&&p.get("endJump48").getAsString().equals("UNKNOWN")
                                &&p.getAsJsonObject("jump").get("current").getAsInt()==2&&p.getAsJsonObject("jump").get("pending").getAsInt()==3)early=true;
                    }
                    if(!early)throw new IllegalStateException("actual C2S/server source order lost the terminal window or fabricated contact provenance");
                }
                PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload(""));next(8);return null;}
            if(stage==8){if(!g.getSourceCustomMovementSkillIds().isEmpty())return null;
                if(FRAMES.size()<12)throw new IllegalStateException("boost actual frame window absent");return finish();}
            return null;
        }catch(Throwable e){failure=e.toString();failures++;CapsuleArena.LOGGER.error("[Arena boost gauge] failed",e);return finish();}
    }
    private static void verifyFence(JsonObject f){
        if(!f.get("pilot").getAsBoolean()||f.getAsJsonArray("events").size()<12)throw new IllegalStateException("native P1 input count/pilot differs");
        Float previous=null;
        for(var value:f.getAsJsonArray("events")){
            var e=value.getAsJsonObject();var c=e.getAsJsonObject("context");var r=e.getAsJsonObject("result");
            float amount=(float)((1.0-(double).1f)*(double)c.get("c10").getAsFloat()*1.25);
            if(e.get("moveMember").getAsInt()!=0x5c||e.get("sourceStep").getAsInt()<1||e.get("sourceStep").getAsInt()>3
                    ||c.get("masteredWeaponType").getAsInt()!=0||c.get("ba0").getAsFloat()!=.1f||c.get("feature6").getAsBoolean()
                    ||!r.get("disposition").getAsString().equals("APPLIED")||r.get("amount").getAsFloat()!=amount
                    ||Float.floatToRawIntBits(r.get("before").getAsFloat()-amount)!=Float.floatToRawIntBits(r.get("after").getAsFloat()))
                throw new IllegalStateException("actual P1 source frame/result differs: "+e);
            if(previous!=null&&Float.floatToRawIntBits(previous)!=Float.floatToRawIntBits(r.get("before").getAsFloat()))
                throw new IllegalStateException("generic Move debit/regen ran between actual P1 calls");
            previous=r.get("after").getAsFloat();
        }
    }
    private static CompletableFuture<JsonObject> serverFence(UnitEntity owner){
        var future=new CompletableFuture<JsonObject>();UUID id=owner.getUUID();var server=Minecraft.getInstance().getSingleplayerServer();
        server.execute(()->{try{if(!(server.overworld().getEntity(id) instanceof UnitEntity g))throw new IllegalStateException("server boost owner absent");
            var r=new JsonObject();r.addProperty("uuid",id.toString());r.addProperty("pilot",g.getControllingPassenger() instanceof net.minecraft.world.entity.player.Player);
            r.add("events",GSON.toJsonTree(g.getSourceMoveGaugeEvents()));r.add("persistent",GSON.toJsonTree(g.getSourcePersistentFeatureSnapshot()));
            r.add("controllerPhases",GSON.toJsonTree(g.getSourceControllerPhases()));future.complete(r);
        }catch(Throwable e){future.completeExceptionally(e);}});return future;
    }
    private static JsonObject sample(UnitEntity g){var r=new JsonObject();r.addProperty("stage",stage);r.addProperty("tick",g.tickCount);
        r.addProperty("gameTick",g.level().getGameTime());r.addProperty("state",g.getMovementFSM().getCurrentState().getStateId());
        r.addProperty("serverState",g.getServerSyncedMovementFsmState().getStateId());r.add("position",GSON.toJsonTree(g.position()));
        r.add("velocity",GSON.toJsonTree(g.getMovementFSM().getVelocity()));
        r.add("tickDisplacement",GSON.toJsonTree(g.getMovementFSM().getTickDisplacement()));
        r.addProperty("startBody",g.getMovementFSM().didExecuteSourceBoostStartBody());
        r.add("predictedJump",GSON.toJsonTree(g.getPredictedSourceJumpActionSnapshot()));
        r.addProperty("endNoNewAnimation",g.isSourceBoostEndNoNewAnimation());
        r.addProperty("yaw",g.getYRot());r.addProperty("boost",g.getBoostGauge());return r;}
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(done||stage<5||stage>6||!handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var g=current();if(g==null||g.getTestFixtureGeneration()!=generation)return;
        var draw=UnitMeshRenderer.lastActionDraw(g);if(draw==null||draw.renderTick()!=g.level().getGameTime())return;
        try{
            if(FRAMES.size()>=240)throw new IllegalStateException("bounded boost frame window exceeded");
            if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip")));}
            var row=sample(g);row.add("draw",GSON.toJsonTree(draw));row.add("camera",GSON.toJsonTree(camera.getPosition()));
            var observation=dev.capsulearena.client.camera.ArenaCameraController.lastViewObservation();
            if(observation==null||!observation.ownerUuid().equals(g.getUUID().toString())||observation.worldTick()!=g.level().getGameTime()
                    ||camera.getPosition().distanceTo(observation.appliedPosition())>1e-6)
                throw new IllegalStateException("actual Camera object lost its source-view readback");
            row.add("view",GSON.toJsonTree(observation));
            var slot=UnitMeshRenderer.lastRenderedAnimationSlot(g.getId());float rate=UnitMeshRenderer.lastRenderedAnimationRate(g.getId());
            row.addProperty("animation",slot==null?"":slot.getId());row.addProperty("rate",rate);
            var state=g.getVisualMovementFsmState();
            if(state==MovementState.BOOST_START||state==MovementState.BOOST_DASH||state==MovementState.BOOST_END){
                String expected="boost_forward_0"+(state==MovementState.BOOST_START?1:state==MovementState.BOOST_DASH?2:3);
                if(activeScenario.equals(AIR_SCENARIO)){
                    if(g.isSourceBoostEndNoNewAnimation()&&slot!=null&&slot.getId().endsWith("_03"))
                        throw new IllegalStateException("early END manufactured a new _03 renderer action");
                }else if(slot==null||!slot.getId().equals(expected)||Math.abs(rate-g.getSourceBoostAnimationPlaybackRate(expected))>.00001f)
                    throw new IllegalStateException("actual boost renderer slot/rate differs: "+slot+" / "+rate);
                DRAWN.add(state.getStateId());
            }
            byte[] bytes;try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){bytes=image.asByteArray();}
            String name=String.format("%05d.png",FRAMES.size());archive.putNextEntry(new ZipEntry(name));archive.write(bytes);archive.closeEntry();
            row.addProperty("file",name);row.addProperty("sha256",hash(bytes));FRAMES.add(row);
        }catch(Throwable e){failure=e.toString();}
    }
    private static Integer finish(){done=true;cleanup();if(!failure.isEmpty()&&failures==0)failures++;try{
        Files.createDirectories(output);var r=new JsonObject();r.addProperty("scenario",activeScenario);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
        r.addProperty("passed",failures==0&&failure.isEmpty());r.addProperty("failure",failure);r.add("trace",GSON.toJsonTree(TRACE));r.add("frames",GSON.toJsonTree(FRAMES));
        r.add("seen",GSON.toJsonTree(SEEN));r.add("drawn",GSON.toJsonTree(DRAWN));r.add("serverFinal",serverFinal);r.addProperty("turns",turns);
        r.addProperty("stationaryStartPairs",startPairs);
        r.addProperty("airReleaseSourceStep",airReleaseSourceStep);
        r.add("clientControllerPhases",GSON.toJsonTree(current()==null?List.of():current().getSourceControllerPhases()));
        r.addProperty("scope","actual doubleW/mouse/C2S/S2C, source3/no translation, P1, queued4/5 release and terminal5 friction/XZ/free Move budget, actual Camera/renderer/framebuffer; full native admission/raw Jump48/model handles/contact and original pixels/PCM remain OPEN");
        var p=output.resolve("receipt.json");Files.writeString(p,GSON.toJson(r)+"\n");
        for(var file:List.of(p,output.resolve("frames.zip")))if(Files.isRegularFile(file)){
            var a=new JsonObject();a.addProperty("path",root().relativize(file).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(file)));
            a.addProperty("kind",file.equals(p)?"native-boost-gauge-trace":"native-boost-gauge-framebuffer");ARTIFACTS.add(a);}
    }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("boost gauge evidence failed",e);}return failures;}
    public static void cleanup(){if(Minecraft.getInstance().player!=null){key(false);jump(false);}
        if(mouseOwned){dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();mouseOwned=false;}
        if(archive!=null){try{archive.close();}catch(Exception e){failure=e.toString();}archive=null;}}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static void key(boolean pressed){var key=Minecraft.getInstance().options.keyUp;
        ArenaKeyboardFixture.key(key.getKey().getValue(),pressed?org.lwjgl.glfw.GLFW.GLFW_PRESS:org.lwjgl.glfw.GLFW.GLFW_RELEASE);}
    private static void jump(boolean pressed){var key=Minecraft.getInstance().options.keyJump;
        ArenaKeyboardFixture.key(key.getKey().getValue(),pressed?org.lwjgl.glfw.GLFW.GLFW_PRESS:org.lwjgl.glfw.GLFW.GLFW_RELEASE);}
    private static void next(int s){stage=s;ticks=0;}
    private static UnitEntity current(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] b)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
}
