package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.client.render.SourceModelMaterialState;
import dev.capsulearena.client.render.SourceSkillMaterialState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.BareMetalMovementLoadoutPayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Real Type2 admission/heal-latch/SP-release and physical R on a reciprocal
 * units 22011/22012 pair. HP/SP are declared server arrange only; never material writes. */
public final class ArenaSkillMaterialClientTest {
    public static final String SCENARIO="runtime_render_skill_material_lifecycle";
    private static int stage,ticks,generation,failures;
    private static boolean done;
    private static Path output;
    private static ZipOutputStream archive;
    private static String frameFailure="";
    private static final List<JsonObject> FRAMES=new java.util.ArrayList<>(),ARTIFACTS=new java.util.ArrayList<>(),DRAWS=new java.util.ArrayList<>();
    private static final java.util.Set<Integer> PHASES=new java.util.HashSet<>();
    private static SourceModelMaterialState.Material baseline;
    private ArenaSkillMaterialClientTest() { }
    public static void resetForBatch(){cleanup();stage=ticks=generation=failures=0;done=false;frameFailure="";baseline=null;
        FRAMES.clear();ARTIFACTS.clear();DRAWS.clear();PHASES.clear();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/skill-material-")+UUID.randomUUID());}
    public static Integer tick(){
        if(done)return failures;
        try {
            if(++ticks>320)throw new IllegalStateException("skill material timeout stage="+stage);
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            if(stage==0){var request=new BareMetalCombatFixturePayload("22011","visual_melee_no_target");generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;}
            var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(stage==1){if(ticks<16||!PHASES.contains(1))return null;arrange(50,20000);next(2);return null;}
            if(stage==2){if(ticks<8||!owner.isSourceUnitSkillActive(70075)||!PHASES.contains(2))return null;
                // Production R edge; no direct form/model replacement.
                int key=dev.capsulearena.client.ClientSetup.TRANSFORM_KEY.getKey().getValue();
                ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_PRESS);ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_RELEASE);next(3);return null;}
            if(stage==3){if(!owner.getUnitId().equals("22012")||!owner.getTransformAnimationAction().isBlank()||!PHASES.contains(3))return null;arrange(100,20000);next(4);return null;}
            if(stage==4){if(ticks<8||Math.abs(owner.getHealth()/owner.getMaxHealth()*100-100)>.01||!PHASES.contains(4))return null;arrange(100,19999);next(5);return null;}
            if(stage==5){if(ticks<8||owner.isSourceUnitSkillActive(70075)||!PHASES.contains(5))return null;return finish();}
            return null;
        }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("[Arena skill material] failed",e);return finish();}
    }
    public static void observeDraw(UnitEntity owner,String node,int index,SourceModelMaterialState.Material original,SourceModelMaterialState.Material drawn){
        if(done||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))||owner.getTestFixtureGeneration()!=generation||index!=1)return;
        var r=new JsonObject();var gson=new GsonBuilder().create();r.addProperty("node",node);r.addProperty("index",index);
        r.add("original",gson.toJsonTree(original));r.add("draw",gson.toJsonTree(drawn));DRAWS.add(r);
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(done||stage<1||stage>5||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation)return;
        var draw=UnitMeshRenderer.lastActionDraw(owner);if(draw==null||draw.renderTick()!=owner.level().getGameTime())return;
        try {
            if(FRAMES.size()>=360)throw new IllegalStateException("bounded skill-material frame window exceeded");
            var banks=UnitMeshRenderer.modelAppearanceSnapshot(owner,1);var active=UnitMeshRenderer.materialSnapshot(owner,1,false);
            if(active==null||banks.size()!=2)return;
            if(stage==1&&baseline==null&&!owner.isSourceUnitSkillActive(70075))baseline=active;
            boolean expectedActive=(stage==2||stage==3||stage==4)&&owner.isSourceUnitSkillActive(70075);
            boolean expectedReleased=stage==5&&!owner.isSourceUnitSkillActive(70075)&&owner.getSourceSp()==19999;
            boolean phaseReady=stage==1&&baseline!=null||expectedActive||expectedReleased;
            if(phaseReady&&owner.getTransformAnimationAction().isBlank()){
                if(expectedActive){
                    for(var bank:banks)if(!bank.original().emissive().equals(SourceSkillMaterialState.EMISSION))throw new IllegalStateException("Type2 emission absent from active or parked bank");
                    if(DRAWS.stream().noneMatch(r->r.getAsJsonObject("draw").getAsJsonObject("emissive").get("r").getAsFloat()==.6f))
                        throw new IllegalStateException("Type2 emission did not reach actual material draw submission");
                }
                if(expectedReleased)for(var bank:banks){
                    if(!bank.original().equals(bank.baseline()))throw new IllegalStateException("Type2 SP release did not restore full native baseline in both banks");
                }
                if(stage==3&&!owner.getUnitId().equals("22012"))phaseReady=false;
                if(stage==4&&owner.getHealth()<owner.getMaxHealth())phaseReady=false;
                if(phaseReady)PHASES.add(stage);
            }
            if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip")));}
            var gson=new GsonBuilder().create();var row=new JsonObject();row.addProperty("stage",stage);row.addProperty("form",owner.getUnitId());
            row.addProperty("skillActive",owner.isSourceUnitSkillActive(70075));row.addProperty("sp",owner.getSourceSp());row.addProperty("hpPercent",owner.getHealth()/owner.getMaxHealth()*100);
            row.addProperty("gameTick",owner.level().getGameTime());row.addProperty("transformAction",owner.getTransformAnimationAction());row.add("banks",gson.toJsonTree(banks));
            row.add("submissions",gson.toJsonTree(DRAWS));DRAWS.clear();row.add("actionDraw",gson.toJsonTree(draw));
            byte[] bytes;try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){bytes=image.asByteArray();}
            String name=String.format("%04d.png",FRAMES.size());archive.putNextEntry(new ZipEntry(name));archive.write(bytes);archive.closeEntry();row.addProperty("file",name);row.addProperty("sha256",hash(bytes));
            row.add("camera",gson.toJsonTree(camera.getPosition()));row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));FRAMES.add(row);
        }catch(Exception e){frameFailure=e.toString();}
    }
    private static Integer finish(){done=true;cleanup();
        try {
            Files.createDirectories(output);var gson=new GsonBuilder().setPrettyPrinting().create();var r=new JsonObject();
            r.addProperty("scenario",SCENARIO);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.addProperty("passed",failures==0);r.addProperty("frameFailure",frameFailure);
            r.add("phases",gson.toJsonTree(PHASES.stream().sorted().toList()));r.add("frames",gson.toJsonTree(FRAMES));r.add("baseline",gson.toJsonTree(baseline));
            r.addProperty("scope","declared server HP/SP arrange, physical R, actual S2C activation/model banks/material draw/world frames; not all71units, all skill ZFX/native pixels");
            var p=output.resolve("receipt.json");Files.writeString(p,gson.toJson(r)+"\n");
            for(var file:List.of(p,output.resolve("frames.zip")))if(Files.isRegularFile(file)){
                var a=new JsonObject();a.addProperty("path",root().relativize(file).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(file)));a.addProperty("kind",file.equals(p)?"skill-material-trace":"skill-material-world-frames");ARTIFACTS.add(a);}
            CapsuleArena.LOGGER.info("[Arena skill material] passed={} phases={} frames={}",failures==0,PHASES,FRAMES.size());
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("skill material evidence failed",e);}return failures;}
    public static void arrange(float hp,int sp){PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("skill-material:"+hp+":"+sp));}
    public static void cleanup(){if(archive!=null){try{archive.close();}catch(Exception e){frameFailure=e.toString();}archive=null;}}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static void next(int value){stage=value;ticks=0;}
    private static UnitEntity current(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}
