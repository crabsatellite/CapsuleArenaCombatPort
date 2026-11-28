package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.animation.obs.AnimEventType;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/** Natural model preparation/production world draws, no direct Global dispatch
 * or effect/model creation helper. Not an original first-pose/pixel oracle. */
public final class ArenaGlobalInitializationClientTest {
    public static final String SCENARIO="runtime_render_global_initialization";
    private static final List<String> UNITS=List.of("12024","15064","17017","17018","17040","18001","22078","22079","22112","22143","23006","23012","24719");
    private static final List<JsonObject> ARTIFACTS=new ArrayList<>(), FRAMES=new ArrayList<>(), CASES=new ArrayList<>();
    private static int index,stage,ticks,generation,ownerId=-1,failures;
    private static boolean done,drawn;
    private static Path output;
    private static final Set<Integer> PARTICLE_DRAWS=new LinkedHashSet<>();
    private static final Map<String,JsonObject> INITIAL_POSES=new LinkedHashMap<>();
    private static final Map<String,JsonObject> FIRST_EVALUATIONS=new LinkedHashMap<>();
    private ArenaGlobalInitializationClientTest() { }
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void resetForBatch(){index=stage=ticks=generation=failures=0;ownerId=-1;done=drawn=false;
        ARTIFACTS.clear();FRAMES.clear();CASES.clear();PARTICLE_DRAWS.clear();INITIAL_POSES.clear();FIRST_EVALUATIONS.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/global-initialization-")+UUID.randomUUID()+".json");}
    private static UnitEntity owner(){var player=Minecraft.getInstance().player;
        return player!=null&&player.getVehicle() instanceof UnitEntity g&&g.getTestFixtureGeneration()==generation?g:null;}
    public static Integer tick(){
        if(done)return failures;
        try{
            if(++ticks>200)throw new IllegalStateException("Global case timeout index="+index+" stage="+stage);
            if(stage==0){var request=new BareMetalCombatFixturePayload(UNITS.get(index),"named_missile_miss");
                generation=request.generation();PacketDistributor.sendToServer(request);stage=1;ticks=0;return null;}
            var owner=owner();if(owner==null||!owner.hasAppliedUnitDefinition()||!owner.getUnitId().equals(UNITS.get(index)))return null;
            ownerId=owner.getId();
            if(stage==1){
                var definition=UnitRegistry.getUnit(owner.getUnitId());var model=ArenaModelManager.getModel(definition.getModelLocation());
                var banks=UnitMeshRenderer.modelAppearanceSnapshot(owner,-1);
                if(banks.stream().noneMatch(b->b.form().equals(owner.getUnitId())&&b.initialized()))return null;
                if(!definition.getUnitId().equals(UnitMeshRenderer.lastResolvedBodyUnit(ownerId)))return null;
                var global=model.getObsDataStore().getGlobalScript();var loaded=MechVfx.loadedEffectSnapshot(ownerId);
                var attached=MechVfx.obsEffectSnapshot(ownerId);
                int expected=0;
                for(var row:global.initializationEvents())if(row.event().resolvedType()==AnimEventType.ATTACH_EFFECT_FORCED
                        ||row.event().resolvedType()==AnimEventType.ATTACH_EFFECT){
                    var event=row.event();var descriptor=model.getObsDataStore().getSourceResource(global,event.effectSlotIndex());
                    var resource=loaded.stream().filter(e->e.owner().equals("unit-form:"+owner.getUnitId())
                            &&e.commonIndex()==descriptor.index()).findFirst().orElseThrow();
                    if(model.hasSourceNodeExact(event.boneName)){
                        require(attached.stream().anyMatch(e->e.id()==resource.id()&&e.globalScope()&&e.live()
                                &&e.bone().equals(event.boneName)),"missing natural Global attachment at frame="+row.sourceFrame());expected++;
                    }
                }
                var result=new JsonObject();result.addProperty("unit",owner.getUnitId());result.addProperty("owner",ownerId);
                if(model.rigInput()!=null)result.add("externalModelInput",new GsonBuilder().create().toJsonTree(model.rigInput()));
                result.addProperty("model",definition.getModelId());result.addProperty("allGlobalEvents",global.initializationEvents().size());
                result.addProperty("nonMinusOneEvents",global.initializationEvents().stream().filter(e->e.sourceFrame()!=-1).count());
                result.addProperty("expectedExactNodeAttachments",expected);result.add("initialBanks",new GsonBuilder().create().toJsonTree(banks));
                var initial=INITIAL_POSES.get(ownerId+"/"+owner.getUnitId());
                require(initial!=null,"production load-time pose was not observed before Global");
                result.add("loadedPoseBeforeGlobal",initial);
                CASES.add(result);stage=2;ticks=0;return null;
            }
            if(stage==2&&FRAMES.stream().filter(f->f.get("owner").getAsInt()==ownerId).count()>=3){
                var first=FIRST_EVALUATIONS.get(ownerId+"/"+owner.getUnitId());
                require(first!=null,"first production evaluation did not consume the form-owned serialized seed");
                CASES.getLast().add("firstEvaluation",first);
                index++;if(index==UNITS.size()){save(true,"");done=true;return 0;}stage=0;ticks=0;ownerId=-1;
            }
        }catch(Throwable error){failures++;save(false,error.toString());done=true;return failures;}
        return null;
    }
    private static boolean active(){return !done&&ownerId>=0&&stage==2&&SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    /** Observer only: called by the normal production initializer before its
     * Global dispatch. It never updates or supplies the pose being tested. */
    public static void observeInitialPose(UnitEntity entity,dev.capsulearena.data.UnitDefinition definition,
            dev.capsulearena.client.model.BakedArenaModel model,dev.capsulearena.client.animation.AnimationBinding binding,
            dev.capsulearena.client.render.SourceModelAppearanceBank.Entry entry){
        if(done||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        try{
            require(entry.asset()==model,"wrong loaded form entry");
            require(entry.initialization()==dev.capsulearena.client.render.SourceModelAppearanceBank.Entry.Initialization.LOADING,
                    "Global observer did not run inside the actual loading transaction");
            verifyLoadedHistory(model,entry,entry.nodes().copyWorld(),entry.nodes().copySourceSqt());
            require(entry.nodes().snapshotForAnimationPlay(binding.getClip(),false)==null,
                    "loaded SQT invented a previous ANI/first-play blend");
            var hash=MessageDigest.getInstance("SHA-256");
            var buffer=java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            for(int node=0;node<model.getAllBones().size();node++){
                float[] expected=model.getAllBones().get(node).restWorldTM,actual=binding.getCorrectedWorldTM(node);
                for(int k=0;k<16;k++){
                    int bits=Float.floatToRawIntBits(actual[k]);
                    require(bits==Float.floatToRawIntBits(expected[k]),"premature pose update before Global node="+node);
                    buffer.clear();buffer.putInt(bits);hash.update(buffer.array());
                }
            }
            var row=new JsonObject();row.addProperty("model",definition.getModelId());row.addProperty("nodes",model.getAllBones().size());
            row.addProperty("exactSerializedWorldBeforeGlobal",true);row.addProperty("worldMatrixSha256",HexFormat.of().formatHex(hash.digest()));
            row.addProperty("ownedSeedRevision",entry.nodes().revisions());row.addProperty("ownedSeedOrigin",entry.nodes().origin().name());
            row.addProperty("firstPlayBlendAdmitted",false);
            INITIAL_POSES.put(entity.getId()+"/"+definition.getUnitId(),row);
        }catch(Exception error){throw new IllegalStateException("load-time production pose observation",error);}
    }
    /** Read-only hook at the real first animation consumer, before capturePose.
     * It does not evaluate a pose or move the model/event clock. */
    public static void observeFirstEvaluation(UnitEntity entity,dev.capsulearena.data.UnitDefinition definition,
            dev.capsulearena.client.render.SourceModelAppearanceBank.Entry entry,
            dev.capsulearena.client.animation.AnimationBinding binding,float[][] previousWorld,float[][] previousSqt,
            boolean transition,boolean lowerTransition){
        if(done||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        String key=entity.getId()+"/"+definition.getUnitId();if(FIRST_EVALUATIONS.containsKey(key))return;
        require(INITIAL_POSES.containsKey(key),"first evaluation preceded the production load/Global observer");
        verifyLoadedHistory(binding.getModel(),entry,previousWorld,previousSqt);
        require(entry.initialized(),"first model evaluation used a non-READY form");
        require(!transition,"empty-slot first ANI incorrectly blends from serialized node state");
        require(!lowerTransition,"empty-slot first secondary ANI incorrectly blends from serialized node state");
        var row=new JsonObject();row.addProperty("modelInstance",entry.id());row.addProperty("historyRevisionBeforeCapture",entry.nodes().revisions());
        row.addProperty("previousSerializedWorldAndSqtExact",true);row.addProperty("transition",transition);
        row.addProperty("lowerTransition",lowerTransition);
        FIRST_EVALUATIONS.put(key,row);
    }
    private static void verifyLoadedHistory(dev.capsulearena.client.model.BakedArenaModel model,
            dev.capsulearena.client.render.SourceModelAppearanceBank.Entry entry,float[][] world,float[][] sqt){
        require(entry.nodes().revisions()==1,"serialized node seed was missing/replaced before first evaluation");
        require(entry.nodes().origin()==dev.capsulearena.client.render.SourceModelNodeHistory.Origin.SERIALIZED_MODEL_LOAD,"wrong node seed provenance");
        require(world!=null&&sqt!=null&&world.length==model.getAllBones().size()&&sqt.length==world.length,"missing paired loaded node vector");
        for(int i=0;i<world.length;i++){
            var bone=model.getAllBones().get(i);require(world[i].length==16&&sqt[i].length==10,"incomplete loaded node row");
            for(int k=0;k<16;k++)require(Float.floatToRawIntBits(world[i][k])==Float.floatToRawIntBits(bone.restWorldTM[k]),"owned serialized world differs node="+i);
            float[] literal={bone.restScale[0],bone.restScale[1],bone.restScale[2],bone.restQuaternion[0],bone.restQuaternion[1],
                    bone.restQuaternion[2],bone.restQuaternion[3],bone.restPosition[0],bone.restPosition[1],bone.restPosition[2]};
            for(int k=0;k<10;k++)require(Float.floatToRawIntBits(sqt[i][k])==Float.floatToRawIntBits(literal[k]),"owned serialized SQT differs node="+i);
        }
    }
    public static void beforeWorldFrame(){if(active()){drawn=false;PARTICLE_DRAWS.clear();}}
    public static void observeDraw(UnitEntity entity){if(active()&&entity.getId()==ownerId)drawn=true;}
    public static void observeParticleDraw(dev.capsulearena.vfx.ArenaEffect effect){if(active()&&effect.entityId==ownerId)PARTICLE_DRAWS.add(effect.effectId);}
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(!active()||!drawn||FRAMES.stream().filter(f->f.get("owner").getAsInt()==ownerId).count()>=3)return;
        var owner=owner();if(owner==null)return;
        try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            var dir=output.getParent().resolve(output.getFileName().toString().replace(".json",""));Files.createDirectories(dir);
            var file=dir.resolve(String.format(Locale.ROOT,"frame-%03d.png",FRAMES.size()));image.writeToFile(file);
            var gson=new GsonBuilder().create();var row=new JsonObject();row.addProperty("owner",ownerId);row.addProperty("unit",owner.getUnitId());
            row.addProperty("frame",FRAMES.size());row.addProperty("model",UnitMeshRenderer.lastRenderedModel(ownerId).toString());
            row.add("globalEffects",gson.toJsonTree(MechVfx.obsEffectSnapshot(ownerId)));row.add("actualParticleDrawIds",gson.toJsonTree(PARTICLE_DRAWS));
            row.add("camera",gson.toJsonTree(camera.getPosition()));row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));
            row.addProperty("framebuffer",root().relativize(file).toString().replace('\\','/'));FRAMES.add(row);
            artifact(file,"natural-global-model-world-frame");
        }catch(Exception error){throw new IllegalStateException("Global world framebuffer capture",error);}
    }
    private static void save(boolean passed,String error){try{
        var gson=new GsonBuilder().setPrettyPrinting().create();var row=new JsonObject();row.addProperty("scenario",SCENARIO);
        row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("capturedAtUtc",Instant.now().toString());
        row.addProperty("passed",passed);row.addProperty("error",error);row.add("cases",gson.toJsonTree(CASES));row.add("worldFrames",gson.toJsonTree(FRAMES));
        row.addProperty("scope","natural MC Global initialization for all 13 affected playable forms + actual world draws; no direct dispatch; not original first-pose/OBB/CRT/pixels");
        Files.createDirectories(output.getParent());Files.writeString(output,gson.toJson(row)+"\n");artifact(output,"natural-all-group-global-initialization-trace");
    }catch(Exception errorWriting){throw new IllegalStateException("Global trace persistence",errorWriting);}}
    private static void artifact(Path path,String kind)throws Exception{var a=new JsonObject();a.addProperty("kind",kind);
        a.addProperty("path",root().relativize(path).toString().replace('\\','/'));a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(a);}
    private static void require(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
    private static Path root(){return Path.of(System.getProperty("capsulearena.tests.projectRoot",".")).toAbsolutePath();}
}
