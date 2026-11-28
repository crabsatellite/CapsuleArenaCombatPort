package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.client.camera.SourceOrbitCamera;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.movement.InputState;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.BareMetalMovementLoadoutPayload;
import org.lwjgl.glfw.GLFW;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Actual Ctrl/W/R, natural600-tick item expiry and replicated/rendered scalar.
 * Leader flag is explicit ARRANGE, not a claim of public leader-match gameplay. */
public final class ArenaScalarItemClientTest {
    public static final String SCENARIO="runtime_input_scalar_item_carrier";
    private static final List<JsonObject> PHASES=new ArrayList<>(),FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private record Sample(long tick,int applications,int status,List<Integer> statuses,int remainTicks,float multiplier){}
    private static int stage,ticks,generation,failures,phaseFrames;
    private static long upTick;
    private static String phase="",error="";
    private static boolean done;
    private static Path directory;
    private static CompletableFuture<Void> arranged;
    private static CompletableFuture<Sample> pending;
    private static net.minecraft.world.phys.Vec3 phaseStart;
    private record DrivePoint(int actorTick,Vec3 position,Vec3 velocity,Vec3 displacement,
            float runInput,float boostInput,float quickInput,float scalar,Vec3 origin,
            SourceOrbitCamera.Snapshot camera,MovementState state,float yaw,InputState firstInput,InputState input) {}
    private record Fence(UUID owner,int generation,long gameTick,int actorTick,Vec3 position,float runInput,
            float boostInput,float quickInput,float scalar) {}
    private record FenceRequest(int id,String phase,String label,UUID owner,int generation,
            DrivePoint point,CompletableFuture<Fence> future) {}
    private static final class DriveWindow {
        final String phase;
        final UUID owner;
        final List<DrivePoint> points=new ArrayList<>();
        boolean done;
        DriveWindow(String phase,UUID owner){this.phase=phase;this.owner=owner;}
    }
    private static final List<DriveWindow> DRIVES=new ArrayList<>();
    private static final List<FenceRequest> REQUESTS=new ArrayList<>();
    private static final java.util.Map<Integer,FenceRequest> FENCES=new java.util.concurrent.ConcurrentHashMap<>();
    private static DriveWindow driving;
    private static int restTicks,lastRestActorTick=-1,fenceSequence;
    private static SourceOrbitCamera.Snapshot previousRestCamera;
    private ArenaScalarItemClientTest(){}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void resetForBatch(){cleanup();stage=ticks=failures=phaseFrames=0;upTick=0;phase=error="";done=false;pending=null;arranged=null;
        PHASES.clear();FRAMES.clear();ARTIFACTS.clear();phaseStart=null;directory=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/scalar-carrier-")+UUID.randomUUID());
        DRIVES.clear();REQUESTS.clear();FENCES.clear();driving=null;restTicks=fenceSequence=0;lastRestActorTick=-1;previousRestCamera=null;}
    public static void cleanup(){var mc=Minecraft.getInstance();if(mc.player!=null){
        ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(),GLFW.GLFW_RELEASE);
        ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(),GLFW.GLFW_RELEASE);}}
    private static UnitEntity owner(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g
        &&g.getTestFixtureGeneration()==generation?g:null;}
    private static void next(int value){stage=value;ticks=0;phaseFrames=0;}
    private static void item(int id){PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("item:"+id+":1"));}
    public static Integer tick(){if(done)return failures;
        try{
            if(!error.isBlank())throw new IllegalStateException(error);
            if(++ticks>(stage==8?900:300))throw new IllegalStateException("scalar stage timeout "+stage);
            if(stage==0){Files.createDirectories(directory);var p=new BareMetalCombatFixturePayload("10082","named_missile_miss");
                generation=p.generation();PacketDistributor.sendToServer(p);next(1);return null;}
            var g=owner();if(g==null||!g.hasAppliedUnitDefinition())return null;
            captureDriveTick(g);
            if(stage==1){
                if(ticks<18||!g.getUnitId().equals(UnitMeshRenderer.lastResolvedBodyUnit(g.getId())))return null;
                require(g.getSourceSpeedMultiplier()==1f,"baseline must precede leader/item scalar writers");
                phase="baseline";resetDrive();next(10);return null;
            }
            // Drive clocks do not depend on asynchronous server-poll cadence.
            if(stage==10&&!ensureDrive(g,"baseline"))return null;
            if((stage==4||stage==6)&&!phase.isBlank()&&!ensureDrive(g,phase))return null;
            var s=poll(g);if(s==null)return null;
            if(stage==10){
                if(phaseFrames<3)return null;
                checkpoint(g,s);phase="";phaseStart=null;driving=null;
                arranged=new CompletableFuture<>();var future=arranged;UUID id=g.getUUID();var server=Minecraft.getInstance().getSingleplayerServer();
                server.execute(()->{try{var unit=(UnitEntity)server.overworld().getEntity(id);
                    require(unit.getTags().contains(ArenaTestFixtures.TAG)&&unit.setSourceLeader(true),"leader ARRANGE authority failed");future.complete(null);
                }catch(Throwable e){future.completeExceptionally(e);}});phase="leader";next(2);return null;
            }
            if(stage==2){if(!arranged.isDone())return null;arranged.join();if(!g.isSourceLeader()||g.getSourceSpeedMultiplier()!=1.7f||phaseFrames<3)return null;
                checkpoint(g,s);phase="";item(51021);next(3);return null;}
            if(stage==3||stage==5){int wanted=stage==3?51021:51022;
                if(g.getSourceCombatItemId()!=wanted||g.getSourceCombatItemRemain()!=1||g.isSourceCombatItemActionActive())return null;
                ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(),GLFW.GLFW_PRESS);next(stage+1);return null;}
            if(stage==4||stage==6){
                if(ticks>=3)ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(),GLFW.GLFW_RELEASE);
                int item=stage==4?51021:51022;float expected=stage==4?1.7f:.7f;
                if(s.status()!=item||g.isSourceCombatItemActionActive()||g.getSourceSpeedMultiplier()!=expected||s.multiplier()!=expected)return null;
                if(phase.isBlank()){phase=stage==4?"scale-up":"scale-down";ticks=0;phaseFrames=0;resetDrive();
                    if(stage==4)upTick=s.tick();return null;}
                if(driving==null||!driving.done||phaseFrames<3)return null;
                require(g.position().distanceTo(phaseStart)>.1,"actual W did not translate the scaled pilot");
                if(stage==4&&s.tick()-upTick<100)return null; // offset the independent natural deadlines
                checkpoint(g,s);phase="";phaseStart=null;driving=null;
                if(stage==4){item(51022);next(5);}else next(8);return null;
            }
            if(stage==8){
                if(s.statuses().contains(51021)||!s.statuses().contains(51022)||s.remainTicks()<=0||s.multiplier()!=1f
                    ||g.getSourceSpeedMultiplier()!=1f||g.getSourceCombatItemStatusIds().contains(51021))return null;
                if(phase.isBlank()){phase="expiry-no-fallback";phaseFrames=0;return null;}if(phaseFrames<3)return null;
                checkpoint(g,s);phase="transform-replay";int key=ClientSetup.TRANSFORM_KEY.getKey().getValue();
                ArenaKeyboardFixture.key(key,GLFW.GLFW_PRESS);ArenaKeyboardFixture.key(key,GLFW.GLFW_RELEASE);next(9);return null;
            }
            if(stage==9){
                if(!g.getUnitId().equals("10083")||!g.getTransformAnimationAction().isBlank()||g.getSourceSpeedMultiplier()!=1.7f
                    ||s.multiplier()!=1.7f||!s.statuses().contains(51022)||phaseFrames<3)return null;
                if(REQUESTS.stream().anyMatch(request->!request.future().isDone()))return null;
                for(var request:REQUESTS){
                    var fence=request.future().join();
                    require(fence.position().distanceTo(request.point().position())<=1e-4,
                            "actual vehicle C2S endpoint differs: "+request.phase()+"/"+request.label());
                }
                checkpoint(g,s);return finish(true,"");
            }
        }catch(Throwable e){return finish(false,e.toString());}return null;
    }
    private static Sample poll(UnitEntity g){if(pending!=null){if(!pending.isDone())return null;var value=pending.join();pending=null;return value;}
        pending=new CompletableFuture<>();var future=pending;UUID id=g.getUUID();var server=Minecraft.getInstance().getSingleplayerServer();
        server.execute(()->{try{var s=(UnitEntity)server.overworld().getEntity(id);future.complete(new Sample(s.level().getGameTime(),
            s.getSourceCombatItemApplicationSequence(),s.getSourceCombatItemStatusId(),s.getSourceCombatItemStatusIds(),
            s.getSourceCombatItemStatusTicks(),s.getSourceSpeedMultiplier()));}catch(Throwable e){future.completeExceptionally(e);}});return null;}
    private static void checkpoint(UnitEntity g,Sample s){var row=new JsonObject();row.addProperty("phase",phase);row.add("server",new GsonBuilder().create().toJsonTree(s));
        row.addProperty("clientMultiplier",g.getSourceSpeedMultiplier());row.addProperty("unit",g.getUnitId());row.addProperty("worldFrames",phaseFrames);
        if(phaseStart!=null)row.addProperty("translationBlocks",g.position().distanceTo(phaseStart));PHASES.add(row);}
    public static void afterWorldFrame(){if(done||phase.isBlank())return;var g=owner();if(g==null||!g.getUnitId().equals(UnitMeshRenderer.lastResolvedBodyUnit(g.getId())))return;
        float expected=phase.equals("scale-down")?.7f:phase.equals("expiry-no-fallback")||phase.equals("baseline")?1f:1.7f;
        if(g.getSourceSpeedMultiplier()!=expected)return;
        if(phase.equals("transform-replay")&&(!g.getUnitId().equals("10083")||!g.getTransformAnimationAction().isBlank()))return;
        if(phase.equals("expiry-no-fallback")&&(g.getSourceCombatItemStatusIds().contains(51021)||!g.getSourceCombatItemStatusIds().contains(51022)))return;
        // Three actual production passes at each stable phase, not static registry or a synthetic pose.
        if(phaseFrames>=3)return;
        try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            var path=directory.resolve(phase+"-"+phaseFrames+".png");image.writeToFile(path);artifact(path,"actual-scalar-carrier-framebuffer");
            var row=new JsonObject();var gson=new GsonBuilder().create();row.addProperty("phase",phase);row.addProperty("unit",g.getUnitId());
            row.addProperty("tick",g.level().getGameTime());row.addProperty("multiplier",g.getSourceSpeedMultiplier());
            row.addProperty("modelBaseline",g.getSourceModelBaseScaleRaw());row.addProperty("independentItemModelMultiplier",g.getSourceCombatItemModelScale());
            row.add("statuses",gson.toJsonTree(g.getSourceCombatItemStatusIds()));row.addProperty("statusRemain",g.getSourceCombatItemStatusTicks());
            row.add("position",gson.toJsonTree(g.position()));row.add("combatOrigin",gson.toJsonTree(g.getSourceCombatOrigin()));
            row.add("cameraPosition",gson.toJsonTree(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()));
            row.addProperty("model",String.valueOf(UnitMeshRenderer.lastRenderedModel(g.getId())));row.addProperty("animation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(g.getId())));
            row.addProperty("framebuffer",path.getFileName().toString());FRAMES.add(row);phaseFrames++;
        }catch(Exception e){error=e.toString();}}
    private static Integer finish(boolean pass,String message){done=true;failures=pass?0:1;cleanup();try{var row=new JsonObject();var gson=new GsonBuilder().setPrettyPrinting().create();
        row.addProperty("scenario",SCENARIO);row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("capturedAtUtc",Instant.now().toString());
        row.addProperty("passed",pass);row.addProperty("error",message);row.add("phases",gson.toJsonTree(PHASES));row.add("worldFrames",gson.toJsonTree(FRAMES));
        row.add("drivingWindows",gson.toJsonTree(DRIVES));
        var fenceRows=new ArrayList<JsonObject>();
        for(var request:REQUESTS){var f=new JsonObject();f.addProperty("id",request.id());f.addProperty("phase",request.phase());f.addProperty("label",request.label());
            f.add("client",gson.toJsonTree(request.point()));
            if(request.future().isDone()&&!request.future().isCompletedExceptionally())f.add("server",gson.toJsonTree(request.future().join()));
            fenceRows.add(f);}
        row.add("positionFences",gson.toJsonTree(fenceRows));
        row.addProperty("drivingClock","exact controlling-client entity ticks; physical KeyboardHandler W; read-only ordered C2S endpoint fences");
        row.addProperty("scope","leader flag ARRANGE; actual Ctrl/W/R and natural expiry; not public leader mode, original CModel body-scale propagation or pixels");
        var path=directory.resolve("receipt.json");Files.writeString(path,gson.toJson(row)+"\n");artifact(path,"scalar-carrier-natural-client-trace");
        CapsuleArena.LOGGER.info("[Arena scalar carrier] passed={} phases={} frames={} error={}",pass,PHASES.size(),FRAMES.size(),message);
    }catch(Exception e){failures++;CapsuleArena.LOGGER.error("scalar receipt",e);}return failures;}
    private static void artifact(Path p,String kind)throws Exception{var row=new JsonObject();row.addProperty("kind",kind);row.addProperty("path",root().relativize(p).toString().replace('\\','/'));
        row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))));ARTIFACTS.add(row);}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    private static void resetDrive(){
        keyW(false);driving=null;phaseStart=null;restTicks=0;lastRestActorTick=-1;previousRestCamera=null;
    }
    private static void keyW(boolean down){ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyUp.getKey().getValue(),down?GLFW.GLFW_PRESS:GLFW.GLFW_RELEASE);}
    private static DrivePoint point(UnitEntity g){
        var movement=g.getMovementFSM();var camera=ArenaCameraController.snapshot();
        require(movement!=null&&camera!=null,"actual driving/camera owner unavailable");
        return new DrivePoint(g.tickCount,g.position(),movement.getVelocity(),movement.getTickDisplacement(),
                movement.getMaxRunSpeed(),movement.getBoostDashSpeed(),movement.getQuickStepSpeed(),
                g.getSourceSpeedMultiplier(),g.getSourceCombatOrigin(),camera,movement.getCurrentState(),g.getYRot(),
                g.getFirstSourceMovementInputSnapshot(),g.getMovementInputSnapshot());
    }
    private static boolean ensureDrive(UnitEntity g,String name){
        if(driving!=null){require(driving.phase.equals(name),"mixed driving window owners");return driving.done;}
        var p=point(g);
        if(p.actorTick()==lastRestActorTick)return false;
        lastRestActorTick=p.actorTick();
        boolean cameraStable=previousRestCamera!=null&&previousRestCamera.equals(p.camera());
        previousRestCamera=p.camera();
        if(p.state()!=MovementState.WAIT||p.velocity().horizontalDistance()>1e-8||!cameraStable){restTicks=0;return false;}
        if(++restTicks<5)return false;
        driving=new DriveWindow(name,g.getUUID());DRIVES.add(driving);driving.points.add(p);phaseStart=p.position();
        requestFence(g,"start",p);keyW(true);return false;
    }
    private static void captureDriveTick(UnitEntity g){
        if(driving==null||driving.done)return;
        require(driving.owner.equals(g.getUUID()),"driving actor replaced");
        var p=point(g);var previous=driving.points.getLast();
        if(p.actorTick()==previous.actorTick())return;
        require(p.actorTick()==previous.actorTick()+1,"missing actual-client driving tick");
        driving.points.add(p);
        int elapsed=p.actorTick()-driving.points.getFirst().actorTick();
        require(elapsed<=20,"physical W window exceeded twenty entity ticks");
        if(elapsed==20){keyW(false);driving.done=true;requestFence(g,"end",p);}
    }
    private static void requestFence(UnitEntity g,String label,DrivePoint p){
        int id=++fenceSequence;var future=new CompletableFuture<Fence>();
        var request=new FenceRequest(id,driving.phase,label,g.getUUID(),generation,p,future);
        FENCES.put(id,request);REQUESTS.add(request);
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("scalar-observe:"+id+":"+p.actorTick()));
    }
    /** Observes the real server endpoint after the preceding vanilla vehicle packet. */
    public static void acceptServerFence(UnitEntity g,String encoded){
        var parts=encoded.split(":",-1);if(parts.length!=3)return;
        var request=FENCES.get(Integer.parseInt(parts[1]));if(request==null)return;
        try{
            require(request.owner().equals(g.getUUID())&&request.generation()==g.getTestFixtureGeneration()
                    &&request.point().actorTick()==Integer.parseInt(parts[2])&&ArenaTestFixtures.owns(g),"foreign scalar driving fence");
            var movement=g.getMovementFSM();
            request.future().complete(new Fence(g.getUUID(),g.getTestFixtureGeneration(),g.level().getGameTime(),g.tickCount,g.position(),
                    movement.getMaxRunSpeed(),movement.getBoostDashSpeed(),movement.getQuickStepSpeed(),g.getSourceSpeedMultiplier()));
        }catch(Throwable failure){request.future().completeExceptionally(failure);}
    }
}
