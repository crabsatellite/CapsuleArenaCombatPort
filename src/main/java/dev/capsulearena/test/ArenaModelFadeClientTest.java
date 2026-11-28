package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.animation.obs.*;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.audio.SourceSoundResources;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.client.render.SourceModelFadeState;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.*;
import java.nio.file.*;
import java.time.Instant;
import java.security.MessageDigest;
import java.util.*;

/** Natural source FADE in unit 16013 special, then explicitly controlled paired
 * model persistence. Actual completed stage/world framebuffer, not native pixels. */
public final class ArenaModelFadeClientTest {
    public static final String SCENARIO="runtime_render_model_fade";
    private static final List<JsonObject> ARTIFACTS=new ArrayList<>(),FRAMES=new ArrayList<>(),COMMANDS=new ArrayList<>();
    private static int stage,ticks,generation,ownerId=-1,failures;
    private static long naturalStartCommands;
    private static boolean done,drawn,specialSeen;
    private static String phase="";
    private static Path output;
    private ArenaModelFadeClientTest() { }
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void resetForBatch(){cleanup();stage=ticks=generation=failures=0;ownerId=-1;done=drawn=specialSeen=false;phase="";
        ARTIFACTS.clear();FRAMES.clear();COMMANDS.clear();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/model-fade-")+UUID.randomUUID()+".json");}
    public static void cleanup(){ArenaRuntimeTests.releasePrimaryAttack();}
    private static UnitEntity owner(){var p=Minecraft.getInstance().player;
        return p!=null&&p.getVehicle() instanceof UnitEntity g&&g.getTestFixtureGeneration()==generation?g:null;}
    private static void begin(int value,String name){stage=value;ticks=0;phase=name;}
    private static boolean ready(UnitEntity owner,String form){return form.equals(owner.getUnitId())&&owner.hasAppliedUnitDefinition()
        &&owner.getTransformAnimationAction().isBlank()&&owner.getSyncedAttackFsmState()==AttackState.IDLE
        &&(form.equals("16013")||owner.isSourceTransformInputReady())&&form.equals(UnitMeshRenderer.lastResolvedBodyUnit(owner.getId()))
        &&UnitMeshRenderer.modelFadeSnapshot(owner,form)!=null
        &&UnitMeshRenderer.modelAppearanceSnapshot(owner,-1).stream().anyMatch(bank->bank.form().equals(form)&&bank.initialized());}
    private static long count(String name){return FRAMES.stream().filter(r->name.equals(r.get("phase").getAsString())).count();}
    private static void transform(){int key=ClientSetup.TRANSFORM_KEY.getKey().getValue();
        ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_PRESS);ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_RELEASE);}
    private static void controlled(UnitEntity owner,String form,float start){
        var bytes=ByteBuffer.allocate(AnimEventDef.STRUCT_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0,-1);bytes.putInt(4,24);bytes.putFloat(8,start);bytes.putFloat(12,start);bytes.putFloat(16,0);
        var store=ArenaModelManager.getModel(owner.getUnitDefinition().getModelLocation()).getObsDataStore();
        var action=new ObsAnimationData("controlled-model-fade","",0,Map.of(0,List.of(AnimEventDef.parse(bytes,0))));
        ObsEventProcessor.INSTANCE.processFrame(owner,action,store,0,0,0,SourceSoundResources.unitFormKey(form));
    }
    public static Integer tick(){if(done)return failures;
        try{
            if(++ticks>700)throw new IllegalStateException("model fade timeout stage="+stage+" phase="+phase);
            if(stage==0){var request=new BareMetalCombatFixturePayload("16013","special_melee");generation=request.generation();
                PacketDistributor.sendToServer(request);begin(1,"");return null;}
            var owner=owner();if(owner==null)return null;ownerId=owner.getId();
            if(stage==1){if(!ready(owner,"16013")||owner.getSourceSp()!=30000)return null;
                naturalStartCommands=UnitMeshRenderer.modelFadeSnapshot(owner,"16013").commands();
                ArenaKeyboardFixture.tapSlot(3);begin(2,"");return null;}
            if(stage==2){if(owner.getWeaponSlot()!=3||owner.getSyncedAttackFsmState()!=AttackState.IDLE)return null;
                ArenaRuntimeTests.pressPrimaryAttack(1);begin(3,"natural-unit16013-special");return null;}
            if(stage==3){specialSeen|=dev.capsulearena.combat.AttackFSM.isSpecialState(owner.getSyncedAttackFsmState());
                if(!specialSeen||owner.getSyncedAttackFsmState()!=AttackState.IDLE||ticks<50)return null;
                var fade=UnitMeshRenderer.modelFadeSnapshot(owner,"16013");
                require(fade.commands()>naturalStartCommands&&count(phase)>=20,"natural special never reached source FADE/actual renderer");
                require(FRAMES.stream().filter(f->phase.equals(f.get("phase").getAsString()))
                    .anyMatch(f->f.getAsJsonObject("fade").get("current").getAsFloat()<.15f),"natural source fade did not affect rendered +388");
                require(COMMANDS.stream().anyMatch(c->c.get("form").getAsString().equals("16013")&&c.get("target").getAsFloat()==0),"natural zero-target source command missing");
                var request=new BareMetalCombatFixturePayload("11126","named_missile_miss");generation=request.generation();PacketDistributor.sendToServer(request);
                begin(4,"");return null;}
            if(stage==4){if(!ready(owner,"11126"))return null;begin(5,"normal-four-tenths");controlled(owner,"11126",.4f);return null;}
            if(stage==5){if(count(phase)<3)return null;require(UnitMeshRenderer.modelFadeSnapshot(owner,"11126").current()==.4f,"neutral unit rewrote OBS alpha");transform();begin(6,"outbound-R");return null;}
            if(stage==6){if(!ready(owner,"11127"))return null;begin(7,"alternate-opaque");return null;}
            if(stage==7){if(count(phase)<3)return null;require(UnitMeshRenderer.modelFadeSnapshot(owner,"11127").current()==1,"independent alternate merged source opacity");
                controlled(owner,"11126",.1f);require(UnitMeshRenderer.modelFadeSnapshot(owner,"11127").current()==1,"inactive-model setter changed active model");
                begin(8,"parked-one-tenth");return null;}
            if(stage==8){if(count(phase)<3)return null;transform();begin(9,"return-R");return null;}
            if(stage==9){if(!ready(owner,"11126"))return null;begin(10,"returned-one-tenth");return null;}
            if(stage==10){if(count(phase)<3)return null;require(UnitMeshRenderer.modelFadeSnapshot(owner,"11126").current()==.1f,"R cleared parked source opacity");
                controlled(owner,"11126",1);begin(11,"restored-opaque");return null;}
            if(stage==11&&count(phase)>=3){save(true,"");cleanup();done=true;return 0;}
        }catch(Throwable error){failures++;save(false,error.toString());cleanup();done=true;return failures;}return null;}
    public static void observeSourceFade(UnitEntity entity,String form,String action,int sourceFrame,float start,float target,float delta,
            SourceModelFadeState.Snapshot before,SourceModelFadeState.Snapshot after){
        if(!active()||entity.getId()!=ownerId)return;var row=new JsonObject();var gson=new GsonBuilder().create();
        row.addProperty("phase",phase);row.addProperty("owner",ownerId);row.addProperty("form",form);row.addProperty("action",action);
        row.addProperty("sourceFrame",sourceFrame);row.addProperty("start",start);row.addProperty("target",target);row.addProperty("delta",delta);
        row.add("before",gson.toJsonTree(before));row.add("after",gson.toJsonTree(after));COMMANDS.add(row);
    }
    private static boolean active(){return !done&&ownerId>=0&&!phase.isBlank()&&SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    public static void beforeWorldFrame(){if(active())drawn=false;}
    public static void observeDraw(UnitEntity entity){if(active()&&entity.getId()==ownerId)drawn=true;}
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(!active()||!drawn||(stage!=3&&stage!=6&&stage!=9&&count(phase)>=3))return;var owner=owner();if(owner==null)return;
        try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            var dir=output.getParent().resolve(output.getFileName().toString().replace(".json",""));Files.createDirectories(dir);
            var file=dir.resolve(String.format(Locale.ROOT,"frame-%04d.png",FRAMES.size()));image.writeToFile(file);
            var row=new JsonObject();var gson=new GsonBuilder().create();row.addProperty("phase",phase);row.addProperty("owner",ownerId);
            row.addProperty("unit",owner.getUnitId());row.addProperty("frame",FRAMES.size());
            row.add("fade",gson.toJsonTree(UnitMeshRenderer.modelFadeSnapshot(owner,owner.getUnitId())));
            row.add("normal",gson.toJsonTree(UnitMeshRenderer.modelFadeSnapshot(owner,"11126")));
            row.add("alternate",gson.toJsonTree(UnitMeshRenderer.modelFadeSnapshot(owner,"11127")));
            var dispatch=UnitMeshRenderer.lastObsDispatch(owner);row.addProperty("action",dispatch==null?"":dispatch.action());
            row.addProperty("sourceFrame",UnitMeshRenderer.lastRenderedAnimationFrame(ownerId));
            row.addProperty("submittedModelOpacity",UnitMeshRenderer.lastRenderedModelOpacity(ownerId));
            row.addProperty("factor368",UnitMeshRenderer.lastRenderedHurtOpacity368(ownerId));row.addProperty("factorEc",UnitMeshRenderer.lastRenderedDistanceOpacityEc(ownerId));
            row.addProperty("actualBody",UnitMeshRenderer.lastResolvedBodyUnit(ownerId));
            row.add("camera",gson.toJsonTree(camera.getPosition()));row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));
            row.addProperty("framebuffer",root().relativize(file).toString().replace('\\','/'));FRAMES.add(row);artifact(file,"actual-model-fade-world-frame");
        }catch(Exception error){throw new IllegalStateException("fade actual framebuffer capture",error);}
    }
    private static void save(boolean passed,String error){try{var gson=new GsonBuilder().setPrettyPrinting().create();var row=new JsonObject();
        row.addProperty("scenario",SCENARIO);row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("capturedAtUtc",Instant.now().toString());
        row.addProperty("passed",passed);row.addProperty("error",error);row.add("commands",gson.toJsonTree(COMMANDS));row.add("worldFrames",gson.toJsonTree(FRAMES));
        row.addProperty("scope","natural unit 16013 special FADE + controlled paired-form opacity/R with actual renderer; not whole native scene/stealth caller interleaving/pixels");
        Files.createDirectories(output.getParent());Files.writeString(output,gson.toJson(row)+"\n");artifact(output,"actual-model-fade-trace");
    }catch(Exception errorWriting){throw new IllegalStateException("fade evidence persistence",errorWriting);}}
    private static void artifact(Path path,String kind)throws Exception{var a=new JsonObject();a.addProperty("kind",kind);a.addProperty("path",root().relativize(path).toString().replace('\\','/'));
        a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(a);}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    private static Path root(){return Path.of(System.getProperty("capsulearena.tests.projectRoot",".")).toAbsolutePath();}
}
