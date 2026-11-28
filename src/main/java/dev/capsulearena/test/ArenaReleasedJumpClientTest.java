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
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Actual free-world Space/W double-tap/release/V. Only arrangement configures
 * the owned fixture. Act never writes its position, velocity, FSM or clocks. */
public final class ArenaReleasedJumpClientTest {
    public static final String PREFIX="runtime_input_released_jump_";
    public static final List<String> CASES=List.of(PREFIX+"base",PREFIX+"alternate",PREFIX+"exception",PREFIX+"dive",PREFIX+"ship_unknown");
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().serializeNulls().create();
    private static String scenario="",unit="",frameFailure="";
    private static int stage,ticks,generation,failures,releaseRows;
    private static long previousTick,lastFrameTick;
    private static Vec3 previousPosition;
    private static boolean previousGrounded,done;
    private static double floorY;
    private static Path output;
    private static ZipOutputStream archive;
    private static CompletableFuture<JsonObject> fence;
    private static JsonObject initial,terminal;
    private static int diveInjectionTick,coherenceChecks;
    private static boolean injectionDiveLatch;
    private static final List<JsonObject> INPUT_EMISSIONS=new ArrayList<>();
    private static final List<JsonObject> TRACE=new ArrayList<>(),FRAMES=new ArrayList<>();
    private static final Set<Integer> HELD=new HashSet<>(),STATES=new HashSet<>();
    private static final Map<String,List<JsonObject>> ARTIFACTS=new HashMap<>();
    private ArenaReleasedJumpClientTest(){}
    public static boolean handles(String id){return CASES.contains(id);}
    private static boolean unknown(){return scenario.endsWith("ship_unknown");}
    private static boolean dive(){return scenario.endsWith("dive");}
    public static void resetForBatch(String id){
        if(!handles(id))throw new IllegalArgumentException("not a released-jump case");cleanup();scenario=id;
        unit=id.endsWith("alternate")||id.endsWith("dive")?"20020":id.endsWith("exception")?"17040":"10001";
        stage=ticks=generation=failures=releaseRows=0;previousTick=lastFrameTick=-1;previousPosition=Vec3.ZERO;previousGrounded=false;
        done=false;frameFailure="";TRACE.clear();FRAMES.clear();STATES.clear();ARTIFACTS.remove(id);fence=null;initial=terminal=null;
        diveInjectionTick=-1;coherenceChecks=0;injectionDiveLatch=false;INPUT_EMISSIONS.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/released-jump-")+UUID.randomUUID());
    }
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try{
            if(++ticks>240)throw new IllegalStateException("released jump timeout "+scenario+" stage="+stage);
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            if(stage==0){var r=new BareMetalCombatFixturePayload(unit,"visual_melee_no_target");generation=r.generation();PacketDistributor.sendToServer(r);next(1);return null;}
            var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(stage==1){
                if(ticks<16||!owner.onGround()||UnitMeshRenderer.lastActionDraw(owner)==null)return null;
                fence=serverFence(owner,true);next(2);return null;
            }
            if(stage==2){
                if(!fence.isDone()||(unknown()&&!owner.isSourceShipConfigurationAdmitted()))return null;initial=fence.join();
                floorY=owner.getY();key(mc.options.keyJump.getKey().getValue(),true);key(mc.options.keyUp.getKey().getValue(),true);next(3);return null;
            }
            if(stage==3){
                if(ticks==1)key(mc.options.keyUp.getKey().getValue(),false);
                if(ticks==3)key(mc.options.keyUp.getKey().getValue(),true);
                if(ticks<4||owner.getVisualMovementFsmState()!=MovementState.BOOST_DASH)return null;
                if(owner.onGround()||!owner.isClientSourceJumpActive())throw new IllegalStateException("natural Space/boost admission absent");
                key(mc.options.keyJump.getKey().getValue(),false);
                if(dive()){
                    diveInjectionTick=owner.tickCount;injectionDiveLatch=owner.getClientSourceDiveLatched();
                    if(injectionDiveLatch)throw new IllegalStateException("Dive repro baseline already held V");
                    key(dev.capsulearena.client.ClientSetup.DIVE_KEY.getKey().getValue(),true);
                }
                previousPosition=owner.position();previousTick=owner.tickCount;previousGrounded=owner.onGround();next(4);return null;
            }
            if(stage>=4){
                if(dive()&&stage==4&&ticks==1){
                    var emission=dev.capsulearena.client.ClientSetup.lastMovementInputEmission();
                    if(emission==null||!emission.owner().equals(owner.getUUID())||emission.entityTick()>diveInjectionTick)
                        throw new IllegalStateException("owned post-physics emission observation missing");
                    INPUT_EMISSIONS.add(GSON.toJsonTree(emission).getAsJsonObject());
                    if(emission.payload().diveHeld()!=injectionDiveLatch)
                        throw new IllegalStateException("post-physics V mixed a new live Dive with the preceding completed movement frame: "+GSON.toJson(emission));
                    coherenceChecks++;
                }
                if(dive()&&stage==4&&ticks==2){
                    var emission=dev.capsulearena.client.ClientSetup.lastMovementInputEmission();
                    if(emission==null||!emission.owner().equals(owner.getUUID())||emission.entityTick()!=diveInjectionTick+1
                            ||!emission.payload().diveHeld()||emission.payload().jumpHeld())
                        throw new IllegalStateException("next completed entity tick did not coherently publish V and Space release");
                    INPUT_EMISSIONS.add(GSON.toJsonTree(emission).getAsJsonObject());coherenceChecks++;
                }
                var row=sample(owner);row.addProperty("stage",stage);row.addProperty("stageTick",ticks);
                row.add("previousPosition",GSON.toJsonTree(previousPosition));row.addProperty("previousEntityTick",previousTick);row.addProperty("previousGrounded",previousGrounded);
                if(owner.tickCount!=previousTick+1)throw new IllegalStateException("actual physics ticks were skipped or duplicated");
                var receipt=owner.getClientReleasedGravityReceipt();
                if(unknown()){
                    if(receipt!=null||!owner.isSourceShipConfigurationAdmitted())throw new IllegalStateException("unknown ship controller borrowed free-START source");
                }else if(stage==4){
                    if(receipt==null)throw new IllegalStateException("ordinary release lost full source context: "+owner.getClientReleasedGravityDisposition());
                    if(receipt.steps().size()!=3)throw new IllegalStateException("not exactly three source steps");
                    for(var step:receipt.steps())STATES.add(step.context().movementState());
                    Vec3 actual=owner.position().subtract(previousPosition);
                    double requestedY=receipt.minecraftDelta();
                    double expected=actual.x*actual.x+requestedY*requestedY+actual.z*actual.z<=1e-7?0:requestedY;
                    if(!owner.onGround()&&!previousGrounded&&Math.abs(actual.y-expected)>1e-8)
                        throw new IllegalStateException("actual travel differs from one source batch: "+actual.y+" expected="+expected);
                }
                TRACE.add(row);previousPosition=owner.position();previousTick=owner.tickCount;previousGrounded=owner.onGround();
                if(stage==4){
                    releaseRows++;
                    if(dive()&&ticks==2)key(dev.capsulearena.client.ClientSetup.DIVE_KEY.getKey().getValue(),false);
                    if(ticks==6)key(mc.options.keyUp.getKey().getValue(),false);
                    boolean states=unknown()||(STATES.contains(4)&&STATES.contains(5)&&(STATES.contains(1)||STATES.contains(2)));
                    if(releaseRows>=14&&states&&FRAMES.size()>=10){fence=serverFence(owner,false);next(5);}
                }else if(stage==5&&fence.isDone()){
                    terminal=fence.join();if(!terminal.get("pilot").getAsBoolean()||!terminal.get("uuid").getAsString().equals(owner.getUUID().toString())
                            ||Math.abs(terminal.get("y").getAsDouble()-floorY)<.1)throw new IllegalStateException("actual server vehicle motion absent");
                    return finish();
                }
            }
            return null;
        }catch(Throwable e){frameFailure=e.toString();failures++;CapsuleArena.LOGGER.error("[Arena released jump] {} failed",scenario,e);return finish();}
    }
    private static JsonObject sample(UnitEntity g){
        var r=new JsonObject();r.addProperty("entityTick",g.tickCount);r.addProperty("gameTick",g.level().getGameTime());r.addProperty("uuid",g.getUUID().toString());
        r.add("position",GSON.toJsonTree(g.position()));r.addProperty("grounded",g.onGround());r.addProperty("space",g.getClientSourcePhysicalJumpHeld());
        r.addProperty("dive",g.getClientSourceDiveLatched());r.addProperty("shipConfigAdmitted",g.isSourceShipConfigurationAdmitted());
        r.addProperty("shipTriggerAdmitted",g.isSourceShipTriggerAdmitted());r.addProperty("disposition",g.getClientReleasedGravityDisposition());
        r.addProperty("nativeCarrierAdmitted",g.isSourceNativeCarrierAdmitted());
        r.add("receipt",GSON.toJsonTree(g.getClientReleasedGravityReceipt()));return r;
    }
    private static CompletableFuture<JsonObject> serverFence(UnitEntity owner,boolean arrange){
        var server=Minecraft.getInstance().getSingleplayerServer();var result=new CompletableFuture<JsonObject>();UUID uuid=owner.getUUID();
        server.execute(()->{try{var e=server.overworld().getEntity(uuid);if(!(e instanceof UnitEntity g))throw new IllegalStateException("server vehicle absent");
            if(arrange&&unknown())g.markSourceShipControllerAdmission(true,false);
            var r=new JsonObject();r.addProperty("uuid",g.getUUID().toString());r.addProperty("y",g.getY());r.addProperty("gameTick",g.level().getGameTime());
            r.addProperty("pilot",g.getControllingPassenger() instanceof net.minecraft.world.entity.player.Player);
            r.addProperty("shipConfigAdmitted",g.isSourceShipConfigurationAdmitted());r.addProperty("shipTriggerAdmitted",g.isSourceShipTriggerAdmitted());result.complete(r);
        }catch(Throwable e){result.completeExceptionally(e);}});return result;
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(done||stage<3||stage>5||!scenario.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var g=current();if(g==null||g.getTestFixtureGeneration()!=generation||lastFrameTick==g.tickCount)return;
        var draw=UnitMeshRenderer.lastActionDraw(g);if(draw==null||draw.renderTick()!=g.level().getGameTime())return;
        try{if(FRAMES.size()>=240)throw new IllegalStateException("released jump frame bound");
            if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip")));}
            var r=sample(g);r.addProperty("stage",stage);r.add("draw",GSON.toJsonTree(draw));r.add("camera",GSON.toJsonTree(camera.getPosition()));
            r.add("view",GSON.toJsonTree(view.get(new float[16])));r.add("projection",GSON.toJsonTree(projection.get(new float[16])));
            byte[] bytes;try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){bytes=image.asByteArray();}
            String name=String.format("%04d.png",FRAMES.size());archive.putNextEntry(new ZipEntry(name));archive.write(bytes);archive.closeEntry();
            r.addProperty("file",name);r.addProperty("sha256",hash(bytes));FRAMES.add(r);lastFrameTick=g.tickCount;
        }catch(Throwable e){frameFailure=e.toString();}
    }
    private static Integer finish(){done=true;cleanup();try{Files.createDirectories(output);var r=new JsonObject();
        r.addProperty("scenario",scenario);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.addProperty("unit",unit);
        r.addProperty("passed",failures==0);r.addProperty("frameFailure",frameFailure);r.addProperty("floorY",floorY);r.addProperty("releaseRows",releaseRows);
        r.addProperty("diveInjectionTick",diveInjectionTick);r.addProperty("injectionDiveLatch",injectionDiveLatch);
        r.addProperty("coherenceChecks",coherenceChecks);r.add("inputEmissions",GSON.toJsonTree(INPUT_EMISSIONS));
        r.add("serverInitial",initial);r.add("serverFinal",terminal);r.add("trace",GSON.toJsonTree(TRACE));r.add("frames",GSON.toJsonTree(FRAMES));
        r.addProperty("scope","actual free-START release in explicitly no-ship-config/trigger world adapter, post-MOVE contexts/input/vehicle/render; unknown ship policy refuses; not full native controller/JumpFSM/world/PCM/pixel parity");
        var p=output.resolve("receipt.json");Files.writeString(p,GSON.toJson(r)+"\n");var artifacts=new ArrayList<JsonObject>();
        for(var f:List.of(p,output.resolve("frames.zip")))if(Files.isRegularFile(f)){var a=new JsonObject();a.addProperty("path",root().relativize(f).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(f)));a.addProperty("kind",f.equals(p)?"released-jump-trace":"released-jump-world-frames");artifacts.add(a);}
        ARTIFACTS.put(scenario,List.copyOf(artifacts));CapsuleArena.LOGGER.info("[Arena released jump] {} passed={} rows={} states={} frames={}",scenario,failures==0,releaseRows,STATES,FRAMES.size());
    }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("released jump evidence failed",e);}return failures;}
    public static void cleanup(){for(int key:List.copyOf(HELD))key(key,false);if(archive!=null){try{archive.close();}catch(Exception e){frameFailure=e.toString();}archive=null;}}
    public static List<JsonObject> artifacts(String id){return ARTIFACTS.getOrDefault(id,List.of());}
    private static void key(int value,boolean down){ArenaKeyboardFixture.key(value,down?org.lwjgl.glfw.GLFW.GLFW_PRESS:org.lwjgl.glfw.GLFW.GLFW_RELEASE);if(down)HELD.add(value);else HELD.remove(value);}
    private static void next(int value){stage=value;ticks=0;}
    private static UnitEntity current(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}
