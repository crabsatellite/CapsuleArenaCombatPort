package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.animation.obs.*;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.audio.SourceSoundResources;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.ArenaEffectManager;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/** Controlled literal-model resource dispatch + real R/return + production GPU
 * submissions and completed world frames. Not natural weapon or original pixels. */
public final class ArenaEffectResourceIdentityClientTest {
    public static final String SCENARIO="runtime_render_effect_resource_identity";
    private static final String NORMAL="11126",ALTERNATE="11127",NODE="Bipcore";
    private static final List<JsonObject> ARTIFACTS=new ArrayList<>(),FRAMES=new ArrayList<>(),EVENTS=new ArrayList<>();
    private static final Set<Integer> DRAW_IDS=new LinkedHashSet<>();
    private static int stage,ticks,generation,ownerId=-1,failures;
    private static int[] normalIds=new int[2],alternateIds=new int[2];
    private static ObsDataStore store;
    private static String phase="";
    private static Path output;
    private static boolean done,drawn;
    private ArenaEffectResourceIdentityClientTest() { }
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void resetForBatch(){stage=ticks=generation=failures=0;ownerId=-1;done=drawn=false;phase="";store=null;
        normalIds=new int[2];alternateIds=new int[2];ARTIFACTS.clear();FRAMES.clear();EVENTS.clear();DRAW_IDS.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/effect-resource-identity-")+UUID.randomUUID()+".json");}
    private static UnitEntity owner(){var p=Minecraft.getInstance().player;
        return p!=null&&p.getVehicle() instanceof UnitEntity g&&g.getTestFixtureGeneration()==generation?g:null;}
    private static boolean ready(UnitEntity owner,String form){return owner.getUnitId().equals(form)
        &&owner.hasAppliedUnitDefinition()&&owner.getMovementState()!=UnitEntity.STATE_TRANSFORM
        &&owner.getTransformAnimationAction().isBlank()&&owner.getSyncedAttackFsmState()==dev.capsulearena.combat.AttackState.IDLE
        &&owner.isSourceTransformInputReady()
        &&form.equals(UnitMeshRenderer.lastResolvedBodyUnit(owner.getId()));}
    private static int id(UnitEntity owner,String form,int local){int common=store.getSourceResource(store.getGlobalScript(),local).index();
        return MechVfx.loadedEffectSnapshot(owner.getId()).stream().filter(e->e.owner().equals(SourceSoundResources.unitFormKey(form))
                &&e.commonIndex()==common).mapToInt(MechVfx.LoadedEffectSnapshot::id).findFirst().orElseThrow();}
    private static Set<Integer> ids(){return Set.of(normalIds[0],normalIds[1],alternateIds[0],alternateIds[1]);}
    private static boolean attached(int id){var e=ArenaEffectManager.getInstance().getEffect(id);return e!=null&&e.isBoneAttached();}
    private static void attach(UnitEntity owner,String form,int local){var descriptor=store.getSourceResource(store.getGlobalScript(),local);
        var def=ArenaEffectManager.getInstance().getOrLoadEffectDef(descriptor.path());
        int actual=MechVfx.attachPreparedObsEffect(owner,def,descriptor.path(),NODE,true,true,local,
                SourceSoundResources.unitFormKey(form),descriptor.index(),store);
        require(actual==id(owner,form,local),"attach changed a preconstructed source identity");}
    private static void dispatch(UnitEntity owner,String form,int target,String node){
        var bytes=ByteBuffer.allocate(AnimEventDef.STRUCT_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0,target);bytes.putInt(4,7);bytes.putFloat(8,0);
        byte[] name=node.getBytes(StandardCharsets.UTF_16LE);for(int k=0;k<name.length;k++)bytes.put(0x2c+k,name[k]);
        var event=AnimEventDef.parse(bytes,0);
        // Controlled single event, retaining the real Global action's local ->
        // common vector. This does not replay model initialization.
        var action=new ObsAnimationData("Global_Script","",0,Map.of(0,List.of(event)),store.getGlobalScript().getResourceTable());
        var row=new JsonObject();var gson=new GsonBuilder().create();row.addProperty("phase",phase);row.addProperty("form",form);
        row.addProperty("target",target);row.addProperty("node",node);row.addProperty("local",0);row.add("before",gson.toJsonTree(samples()));
        ObsEventProcessor.INSTANCE.processFrame(owner,action,store,0,0,0,SourceSoundResources.unitFormKey(form));
        row.add("after",gson.toJsonTree(samples()));EVENTS.add(row);
    }
    private static List<MechVfx.LoadedEffectSnapshot> samples(){var selected=ids();
        return MechVfx.loadedEffectSnapshot(ownerId).stream().filter(e->selected.contains(e.id())).sorted(Comparator.comparingInt(MechVfx.LoadedEffectSnapshot::id)).toList();}
    private static long frames(){return FRAMES.stream().filter(f->phase.equals(f.get("phase").getAsString())).count();}
    private static void begin(int next,String name){stage=next;phase=name;ticks=0;}
    private static void transform(){int key=ClientSetup.TRANSFORM_KEY.getKey().getValue();
        ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_PRESS);ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_RELEASE);}
    public static Integer tick(){
        if(done)return failures;
        try{
            if(++ticks>300)throw new IllegalStateException("resource identity timeout stage="+stage+" phase="+phase);
            if(stage==0){var request=new BareMetalCombatFixturePayload(NORMAL,"named_missile_miss");
                generation=request.generation();PacketDistributor.sendToServer(request);begin(1,"");return null;}
            var owner=owner();if(owner==null)return null;ownerId=owner.getId();
            if(stage==1){if(!ready(owner,NORMAL))return null;
                var model=ArenaModelManager.getModel(owner.getUnitDefinition().getModelLocation());store=model.getObsDataStore();
                require(model.hasSourceNodeExact(NODE)&&!model.hasSourceNodeExact("bipcore"),"literal exact-case carrier changed");
                for(int local=0;local<2;local++){normalIds[local]=id(owner,NORMAL,local);alternateIds[local]=id(owner,ALTERNATE,local);}
                require(ids().size()==4,"form/common descriptor identities merged");
                require(store.getSourceResource(store.getGlobalScript(),0).path().equals(store.getSourceResource(store.getGlobalScript(),1).path()),"twin file carrier changed");
                attach(owner,NORMAL,0);attach(owner,NORMAL,1);begin(2,"both-active");return null;
            }
            if(stage==8){if(ready(owner,ALTERNATE))begin(9,"alternate-active");return null;}
            if(stage==11){if(ready(owner,NORMAL))begin(12,"returned-one-twin");return null;}
            if(frames()<3)return null;
            switch(stage){
                case 2 -> {dispatch(owner,NORMAL,-1,"bipcore");require(attached(normalIds[0])&&attached(normalIds[1]),"case-only lookup detached a source object");begin(3,"exact-miss");}
                case 3 -> {dispatch(owner,NORMAL,0,NODE);require(attached(normalIds[0])&&attached(normalIds[1]),"ChildEvent invented a detach case");begin(4,"child-noop");}
                case 4 -> {dispatch(owner,NORMAL,-2,NODE);require(attached(normalIds[0])&&attached(normalIds[1]),"named GlobalEvent invented a detach case");begin(5,"named-global-noop");}
                case 5 -> {dispatch(owner,NORMAL,-1,NODE);require(!attached(normalIds[0])&&attached(normalIds[1]),"one descriptor detach removed another same-file/same-bone object");begin(6,"selected-detached");}
                case 6 -> {attach(owner,NORMAL,0);require(attached(normalIds[0])&&attached(normalIds[1]),"same identity did not reattach");begin(7,"reattached");}
                case 7 -> {transform();begin(8,"outbound-R");}
                case 9 -> {var before=samples().stream().filter(e->e.owner().equals(SourceSoundResources.unitFormKey(ALTERNATE))).toList();
                    dispatch(owner,NORMAL,-1,NODE);require(!attached(normalIds[0])&&attached(normalIds[1]),"inactive form selected resource was not detached");
                    var after=samples().stream().filter(e->e.owner().equals(SourceSoundResources.unitFormKey(ALTERNATE))).toList();
                    require(before.equals(after),"inactive-form dispatch changed current model objects");begin(10,"parked-selected-detached");}
                case 10 -> {transform();begin(11,"return-R");}
                case 12 -> {require(!attached(normalIds[0])&&attached(normalIds[1]),"R return replayed Global/reattached a source-detached resource");
                    attach(owner,NORMAL,0);begin(13,"final-both");}
                case 13 -> {save(true,"");done=true;return 0;}
                default -> throw new IllegalStateException("unexpected identity phase");
            }
        }catch(Throwable error){failures++;save(false,error.toString());done=true;return failures;}
        return null;
    }
    private static boolean active(){return !done&&ownerId>=0&&stage>=2&&SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    public static void beforeWorldFrame(){if(active()){drawn=false;DRAW_IDS.clear();}}
    public static void observeDraw(UnitEntity entity){if(active()&&entity.getId()==ownerId)drawn=true;}
    public static void observeParticleDraw(dev.capsulearena.vfx.ArenaEffect effect){if(active()&&effect.entityId==ownerId&&ids().contains(effect.effectId))DRAW_IDS.add(effect.effectId);}
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(!active()||!drawn||(stage!=8&&stage!=11&&frames()>=3))return;
        var owner=owner();if(owner==null)return;
        // The fixed phases exercise actual GPU submissions, not file existence.
        if(stage==2&&(!DRAW_IDS.contains(normalIds[0])||!DRAW_IDS.contains(normalIds[1])))return;
        if((stage==3||stage==4||stage==5||stage==7||stage==13)&&(!DRAW_IDS.contains(normalIds[0])||!DRAW_IDS.contains(normalIds[1])))return;
        if((stage==6||stage==12)&&(!DRAW_IDS.contains(normalIds[1])||DRAW_IDS.contains(normalIds[0])))return;
        try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            var dir=output.getParent().resolve(output.getFileName().toString().replace(".json",""));Files.createDirectories(dir);
            var file=dir.resolve(String.format(Locale.ROOT,"frame-%04d.png",FRAMES.size()));image.writeToFile(file);
            var gson=new GsonBuilder().create();var row=new JsonObject();row.addProperty("phase",phase);row.addProperty("frame",FRAMES.size());
            row.addProperty("unit",owner.getUnitId());row.addProperty("body",UnitMeshRenderer.lastResolvedBodyUnit(ownerId));
            row.add("resources",gson.toJsonTree(samples()));row.add("actualParticleDrawIds",gson.toJsonTree(DRAW_IDS));
            row.add("camera",gson.toJsonTree(camera.getPosition()));row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));
            row.addProperty("framebuffer",root().relativize(file).toString().replace('\\','/'));FRAMES.add(row);artifact(file,"actual-source-resource-identity-world-frame");
        }catch(Exception error){throw new IllegalStateException("resource identity framebuffer capture",error);}
    }
    private static void save(boolean passed,String error){try{var gson=new GsonBuilder().setPrettyPrinting().create();var row=new JsonObject();
        row.addProperty("scenario",SCENARIO);row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("capturedAtUtc",Instant.now().toString());
        row.addProperty("passed",passed);row.addProperty("error",error);row.add("normalIds",gson.toJsonTree(normalIds));row.add("alternateIds",gson.toJsonTree(alternateIds));
        row.add("events",gson.toJsonTree(EVENTS));row.add("worldFrames",gson.toJsonTree(FRAMES));
        row.addProperty("scope","controlled real units 11126/11127 Global twin descriptors/exact targets/production dispatch and GPU + real R/return; not natural weapon/full native scene-list/original pixels");
        Files.createDirectories(output.getParent());Files.writeString(output,gson.toJson(row)+"\n");artifact(output,"actual-source-resource-identity-trace");
    }catch(Exception writing){throw new IllegalStateException("resource identity evidence persistence",writing);}}
    private static void artifact(Path path,String kind)throws Exception{var a=new JsonObject();a.addProperty("kind",kind);a.addProperty("path",root().relativize(path).toString().replace('\\','/'));
        a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(a);}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    private static Path root(){return Path.of(System.getProperty("capsulearena.tests.projectRoot",".")).toAbsolutePath();}
}
