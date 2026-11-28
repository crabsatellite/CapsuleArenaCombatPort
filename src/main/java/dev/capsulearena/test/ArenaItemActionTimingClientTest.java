package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.audio.SourceCombatItemAudio;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.SourceItemActionTimeline;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.BareMetalMovementLoadoutPayload;
import org.lwjgl.glfw.GLFW;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Normal Ctrl, source per-body item clock, authoritative point counts and
 * completed real world frames/channels. Null-body case is retained MC
 * compatibility observation, not native zero-handle caller/pixel proof. */
public final class ArenaItemActionTimingClientTest {
    public static final String SCENARIO="runtime_render_item_action_timing";
    private record Case(String id,String unit,int applications) { }
    private static final List<Case> CASES=List.of(new Case("rx-native-rate","10001",1),
            new Case("dual-native-points","25123",2),new Case("no-native-message","17034",0),
            new Case("literal-spaced-alias","11012",1),new Case("null-handle-compatibility","10040",1));
    private record Sample(long tick,long startTick,int admissions,int applications,int attempts,int remain,
                          int actionTicks,int sp,int sounds,SourceItemActionTimeline.Profile profile) { }
    private static final List<JsonObject> FRAMES=new ArrayList<>(),SAMPLES=new ArrayList<>(),PHASES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final List<JsonObject> CHANNELS=new CopyOnWriteArrayList<>();
    private static volatile int ownerId=-1;
    private static volatile boolean done;
    private static int phaseIndex,stage,ticks,generation,failures;
    private static boolean recording,drawn,seenAdmission;
    private static String phase="",renderFailure="";
    private static Path output;
    private static CompletableFuture<Sample> pending;
    private static final Consumer<PlaySoundSourceEvent> AUDIO=event->{
        if(done||!recording||!(event.getSound() instanceof SourceObsSoundInstance s)||s.sourceEvent()==null
                ||s.sourceEvent().entityId()!=ownerId||!s.sourceEvent().producer().equals("combat-item-activation"))return;
        var gson=new GsonBuilder().create();var row=new JsonObject();row.addProperty("phase",phase);
        row.add("sourceEvent",gson.toJsonTree(s.sourceEvent()));row.add("start",gson.toJsonTree(s.channelStartObservation()));
        row.add("identity",gson.toJsonTree(s.resourceIdentity()));row.add("origin",gson.toJsonTree(SourceCombatItemAudio.origin(s.resourceIdentity().allocationId())));
        row.addProperty("playing",s.channelPlayingOnAudioThread());row.addProperty("channelStartNanos",System.nanoTime());CHANNELS.add(row);
    };
    private ArenaItemActionTimingClientTest() { }
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void resetForBatch(){
        cleanup();ownerId=-1;phaseIndex=stage=ticks=generation=failures=0;done=recording=drawn=seenAdmission=false;
        phase=renderFailure="";pending=null;FRAMES.clear();SAMPLES.clear();PHASES.clear();ARTIFACTS.clear();CHANNELS.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/item-action-timing-")+UUID.randomUUID()+".json");NeoForge.EVENT_BUS.addListener(AUDIO);
    }
    public static void cleanup(){
        recording=false;NeoForge.EVENT_BUS.unregister(AUDIO);
        if(Minecraft.getInstance().player!=null)ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(),GLFW.GLFW_RELEASE);
    }
    private static void next(int value){stage=value;ticks=0;}
    private static UnitEntity owner(){var p=Minecraft.getInstance().player;
        return p!=null&&p.getVehicle() instanceof UnitEntity g&&g.getTestFixtureGeneration()==generation?g:null;}
    public static Integer tick(){
        if(done)return failures;
        try{
            if(!renderFailure.isEmpty())throw new IllegalStateException(renderFailure);
            if(++ticks>240)throw new IllegalStateException("item clock actual client timeout phase="+phaseIndex+" stage="+stage);
            var current=CASES.get(phaseIndex);
            if(stage==0){
                recording=false;seenAdmission=false;pending=null;
                var request=new BareMetalCombatFixturePayload(current.unit(),"named_missile_miss");generation=request.generation();
                PacketDistributor.sendToServer(request);next(1);return null;
            }
            var g=owner();if(g==null||!g.hasAppliedUnitDefinition())return null;ownerId=g.getId();
            if(stage==1){
                if(ticks<18||!current.unit().equals(UnitMeshRenderer.lastResolvedBodyUnit(ownerId)))return null;
                PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("item:51024:2"));next(2);return null;
            }
            var sample=poll(g);if(sample==null)return null;
            if(stage==2){
                if(ticks<10||sample.remain()!=2||sample.admissions()!=0||sample.applications()!=0||sample.sp()!=0)return null;
                phase=current.id();recording=true;ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(),GLFW.GLFW_PRESS);next(3);return null;
            }
            if(ticks>=3)ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(),GLFW.GLFW_RELEASE);
            var row=new JsonObject();row.addProperty("phase",phase);row.addProperty("owner",ownerId);row.add("server",new GsonBuilder().create().toJsonTree(sample));SAMPLES.add(row);
            seenAdmission|=sample.admissions()==1;
            if(!seenAdmission||sample.actionTicks()!=0||sample.tick()-sample.startTick()<24)return null;
            require(sample.admissions()==1&&sample.applications()==current.applications()&&sample.sp()==current.applications()*10000
                    &&sample.remain()==2-current.applications(),"literal source item points/application/inventory differ");
            var channels=CHANNELS.stream().filter(c->phase.equals(c.get("phase").getAsString())).toList();
            require(channels.size()==current.applications()&&channels.stream().allMatch(c->c.get("playing").getAsBoolean()),
                    "actual item application channels absent/duplicate");
            require(sample.profile()!=null&&sample.attempts()==sample.profile().releaseTicks20().size(),"actual item clock did not preserve all/no points");
            long frames=FRAMES.stream().filter(f->phase.equals(f.get("phase").getAsString())).count();require(frames>=8,"item action completed-world window absent");
            var result=new JsonObject();var gson=new GsonBuilder().create();result.addProperty("id",phase);result.addProperty("unit",current.unit());result.addProperty("owner",ownerId);
            result.addProperty("actualApplications",sample.applications());result.addProperty("actualChannels",channels.size());result.addProperty("worldFrames",frames);
            result.add("profile",gson.toJsonTree(sample.profile()));PHASES.add(result);recording=false;
            if(++phaseIndex<CASES.size()){next(0);return null;}
            save(true,"");cleanup();done=true;return 0;
        }catch(Throwable error){failures++;save(false,error.toString());cleanup();done=true;return failures;}
    }
    private static Sample poll(UnitEntity g){
        if(pending!=null){if(!pending.isDone())return null;var result=pending.join();pending=null;return result;}
        pending=new CompletableFuture<>();var future=pending;UUID id=g.getUUID();var server=Minecraft.getInstance().getSingleplayerServer();
        server.execute(()->{try{var entity=(UnitEntity)server.overworld().getEntity(id);
            future.complete(new Sample(entity.level().getGameTime(),entity.getSourceCombatItemActionStartTick(),entity.getSourceCombatItemUseSequence(),
                    entity.getSourceCombatItemApplicationSequence(),entity.getSourceCombatItemFactoryAttempts(),entity.getSourceCombatItemRemain(),
                    entity.getSourceCombatItemActionTicks(),entity.getSourceSp(),entity.getWeaponSoundSequence(),entity.getSourceCombatItemActionProfile()));
        }catch(Throwable error){future.completeExceptionally(error);}});return null;
    }
    private static boolean active(){return recording&&!done&&SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    public static void beforeWorldFrame(){if(active())drawn=false;}
    public static void observeDraw(UnitEntity g){if(active()&&g.getId()==ownerId)drawn=true;}
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(!active())return;var g=owner();if(g==null)return;
        try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            var dir=output.getParent().resolve(output.getFileName().toString().replace(".json",""));Files.createDirectories(dir);
            var file=dir.resolve(String.format(Locale.ROOT,"world-%04d.png",FRAMES.size()));image.writeToFile(file);
            var row=new JsonObject();var gson=new GsonBuilder().create();row.addProperty("phase",phase);row.addProperty("frame",FRAMES.size());row.addProperty("owner",ownerId);
            row.addProperty("actualBodyDrawn",drawn);
            row.addProperty("actualBody",UnitMeshRenderer.lastResolvedBodyUnit(ownerId));row.addProperty("animation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(ownerId)));
            var dispatch=UnitMeshRenderer.lastObsDispatch(g);row.addProperty("action",dispatch==null?"":dispatch.action());
            row.addProperty("sourceFrame",UnitMeshRenderer.lastRenderedAnimationFrame(ownerId));row.addProperty("consumedRate",UnitMeshRenderer.lastRenderedAnimationRate(ownerId));
            row.addProperty("active",g.isSourceCombatItemActionActive());row.addProperty("startTick",g.getSourceCombatItemActionStartTick());
            row.addProperty("worldTick",g.level().getGameTime());row.addProperty("partialTick",Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
            row.addProperty("clockDomain","replicated-item-source-updates");
            row.addProperty("sourceUpdates",g.getSourceCombatItemActionUpdates());
            row.addProperty("applications",g.getSourceCombatItemApplicationSequence());row.addProperty("actionTicks",g.getSourceCombatItemActionTicks());
            row.add("camera",gson.toJsonTree(camera.getPosition()));row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));
            row.addProperty("framebuffer",root().relativize(file).toString().replace('\\','/'));FRAMES.add(row);artifact(file,"actual-item-action-timing-world-frame");
        }catch(Exception error){renderFailure="item action completed-world capture: "+error;}
    }
    private static void save(boolean passed,String error){
        try{var gson=new GsonBuilder().setPrettyPrinting().create();var row=new JsonObject();row.addProperty("scenario",SCENARIO);
            row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("capturedAtUtc",Instant.now().toString());
            row.addProperty("passed",passed);row.addProperty("error",error);row.addProperty("renderFailure",renderFailure);
            row.add("phases",gson.toJsonTree(PHASES));row.add("samples",gson.toJsonTree(SAMPLES));row.add("worldFrames",gson.toJsonTree(FRAMES));row.add("actualChannels",gson.toJsonTree(CHANNELS));
            row.addProperty("scope","natural Ctrl/source item rate/message/count/application/actual renderer and sound channels; null path is retained MC compatibility, original caller/pixel/PCM and all item routes remain OPEN");
            Files.createDirectories(output.getParent());Files.writeString(output,gson.toJson(row)+"\n");artifact(output,"natural-item-action-timing-trace");
        }catch(Exception writing){throw new IllegalStateException("item clock evidence persistence",writing);}
    }
    private static void artifact(Path file,String kind)throws Exception{var row=new JsonObject();row.addProperty("kind",kind);
        row.addProperty("path",root().relativize(file).toString().replace('\\','/'));row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))));ARTIFACTS.add(row);}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    private static Path root(){return Path.of(System.getProperty("capsulearena.tests.projectRoot",".")).toAbsolutePath();}
}
