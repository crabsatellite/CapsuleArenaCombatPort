package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.MechVfx;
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
/** Real notify packets/once-per-slot flashes/expiry, paired R and no heal replay.
 * HP/SP are server arrange; no direct createEffect or client active-mask edits. */
public final class ArenaSkillFlashClientTest {
    public static final String SCENARIO="runtime_render_skill_activation_flash";
    private static final List<String> UNITS=List.of("10001","10028","22011");
    private static int index,stage,ticks,generation,failures;
    private static boolean done;
    private static Path output;
    private static ZipOutputStream archive;
    private static String frameFailure="";
    private static final List<JsonObject> FRAMES=new java.util.ArrayList<>(),ARTIFACTS=new java.util.ArrayList<>();
    private static final java.util.Set<String> PHASES=new java.util.HashSet<>();
    private static final java.util.Set<Integer> DRAW_IDS=new java.util.HashSet<>(),EVER_DRAWN=new java.util.HashSet<>();
    private static final List<JsonObject> FIRST_INITIALIZATIONS=new java.util.ArrayList<>();
    private ArenaSkillFlashClientTest(){}
    public static void resetForBatch(){cleanup();index=stage=ticks=generation=failures=0;done=false;frameFailure="";FRAMES.clear();ARTIFACTS.clear();PHASES.clear();DRAW_IDS.clear();EVER_DRAWN.clear();FIRST_INITIALIZATIONS.clear();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/skill-flash-")+UUID.randomUUID());}
    public static Integer tick(){
        if(done)return failures;
        try {
            if(++ticks>360)throw new IllegalStateException("skill flash timeout case="+index+" stage="+stage);
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            if(stage==0){var request=new BareMetalCombatFixturePayload(UNITS.get(index),"visual_melee_no_target");generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;}
            var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            var rows=MechVfx.skillFlashSnapshot(owner.getId());
            if(stage==1){if(ticks<12||!ready())return null;arrange(30,20000);next(2);return null;}
            if(stage==2){if(rows.size()<2||rows.stream().anyMatch(r->!EVER_DRAWN.contains(r.id())))return null;next(3);return null;}
            if(stage==3){if(rows.size()!=2||rows.stream().anyMatch(MechVfx.SkillFlashSnapshot::present)||!ready())return null;arrange(100,20000);next(4);return null;}
            if(stage==4){if(ticks<10||owner.getHealth()<owner.getMaxHealth()||!ready())return null;
                if(index==2){int key=dev.capsulearena.client.ClientSetup.TRANSFORM_KEY.getKey().getValue();ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_PRESS);ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_RELEASE);next(5);}else{arrange(100,0);next(6);}return null;}
            if(stage==5){if(!owner.getUnitId().equals("22012")||!owner.getTransformAnimationAction().isBlank()||!ready())return null;arrange(100,0);next(6);return null;}
            if(stage==6){if(ticks<8||owner.getSourceSp()!=0||!ready())return null;arrange(30,20000);next(7);return null;}
            if(stage==7){if(rows.size()<4||rows.stream().skip(2).anyMatch(r->!EVER_DRAWN.contains(r.id()))||!ready())return null;
                if(++index==UNITS.size())return finish();next(0);}
            return null;
        }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("[Arena skill flash] failed",e);return finish();}
    }
    private static boolean ready(){return PHASES.contains(index+":"+stage);}
    public static void observeParticleDraw(dev.capsulearena.vfx.ArenaEffect effect){
        if(done||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;var owner=current();
        if(owner!=null&&owner.getTestFixtureGeneration()==generation&&effect.entityId==owner.getId()&&MechVfx.skillFlashSnapshot(owner.getId()).stream().anyMatch(r->r.id()==effect.effectId)){
            DRAW_IDS.add(effect.effectId);
            if(EVER_DRAWN.add(effect.effectId)){
                var trace=effect.getFirstTruthUpdateSnapshot();
                if(trace==null){frameFailure="actual flash drew without source first initialization";return;}
                var row=new JsonObject();row.addProperty("case",index);row.addProperty("id",effect.effectId);row.addProperty("owner",owner.getId());row.addProperty("gameTick",owner.level().getGameTime());row.addProperty("path",effect.def.sourcePath);
                row.add("firstUpdate",new GsonBuilder().create().toJsonTree(trace));FIRST_INITIALIZATIONS.add(row);
            }
        }
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(done||stage<1||stage>7||index>=UNITS.size()||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation){DRAW_IDS.clear();return;}
        var draw=dev.capsulearena.client.renderer.UnitMeshRenderer.lastActionDraw(owner);if(draw==null||draw.renderTick()!=owner.level().getGameTime()){DRAW_IDS.clear();return;}
        try {
            if(FRAMES.size()>900)throw new IllegalStateException("bounded skill flash frame window exceeded");var flashes=MechVfx.skillFlashSnapshot(owner.getId());
            boolean qualified=owner.getTransformAnimationAction().isBlank();
            if(stage==1){if(!flashes.isEmpty())throw new IllegalStateException("AddEntity/setup replayed flash");}
            else if(stage>=2&&stage<=6){if(flashes.size()!=2)qualified=false;else{
                if(stage>=3&&stage<=6&&flashes.stream().anyMatch(MechVfx.SkillFlashSnapshot::present))qualified=false;
                if(stage==2&&flashes.stream().anyMatch(r->!EVER_DRAWN.contains(r.id())))qualified=false;
                if(stage==4&&owner.getHealth()<owner.getMaxHealth())qualified=false;
                if(stage==5&&!owner.getUnitId().equals("22012"))qualified=false;
                if(stage==6&&owner.getSourceSp()!=0)qualified=false;
            }}else if(flashes.size()!=4||flashes.stream().skip(2).anyMatch(r->!EVER_DRAWN.contains(r.id())))qualified=false;
            if(qualified)PHASES.add(index+":"+stage);
            if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip")));}
            var gson=new GsonBuilder().create();var row=new JsonObject();row.addProperty("case",index);row.addProperty("stage",stage);row.addProperty("form",owner.getUnitId());row.addProperty("gameTick",owner.level().getGameTime());
            row.addProperty("sp",owner.getSourceSp());row.addProperty("hpPercent",owner.getHealth()/owner.getMaxHealth()*100);row.addProperty("transformAction",owner.getTransformAnimationAction());row.addProperty("qualified",qualified);
            row.add("flashes",gson.toJsonTree(flashes));row.add("actualParticleDrawIds",gson.toJsonTree(DRAW_IDS.stream().sorted().toList()));DRAW_IDS.clear();
            byte[] bytes;try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){bytes=image.asByteArray();}
            String name=String.format("%04d.png",FRAMES.size());archive.putNextEntry(new ZipEntry(name));archive.write(bytes);archive.closeEntry();row.addProperty("file",name);row.addProperty("sha256",hash(bytes));
            row.add("camera",gson.toJsonTree(camera.getPosition()));row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));FRAMES.add(row);
        }catch(Exception e){frameFailure=e.toString();}
    }
    private static Integer finish(){done=true;cleanup();try{Files.createDirectories(output);var gson=new GsonBuilder().setPrettyPrinting().create();var raw=new JsonObject();
        raw.addProperty("scenario",SCENARIO);raw.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));raw.addProperty("passed",failures==0);raw.addProperty("frameFailure",frameFailure);
        raw.add("units",gson.toJsonTree(UNITS));raw.add("phases",gson.toJsonTree(PHASES.stream().sorted().toList()));raw.add("frames",gson.toJsonTree(FRAMES));
        raw.add("firstInitializations",gson.toJsonTree(FIRST_INITIALIZATIONS));
        raw.addProperty("scope","normal-world per-slot notify1, exact0256/NULL/.1/10, natural source logical expiry, no heal/R/setup replay, re-admission; item2688 caller/full Lua/native pixels OPEN");
        var receipt=output.resolve("receipt.json");Files.writeString(receipt,gson.toJson(raw)+"\n");for(var p:List.of(receipt,output.resolve("frames.zip"))){var a=new JsonObject();a.addProperty("path",root().relativize(p).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(p)));a.addProperty("kind",p.equals(receipt)?"skill-flash-trace":"skill-flash-world-frames");ARTIFACTS.add(a);}
        CapsuleArena.LOGGER.info("[Arena skill flash] passed={} phases={} frames={}",failures==0,PHASES,FRAMES.size());
    }catch(Exception e){failures++;CapsuleArena.LOGGER.error("skill flash evidence failed",e);}return failures;}
    private static void arrange(float hp,int sp){PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("skill-flash:"+hp+":"+sp));}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void cleanup(){if(archive!=null){try{archive.close();}catch(Exception e){frameFailure=e.toString();}archive=null;}}
    private static void next(int value){stage=value;ticks=0;DRAW_IDS.clear();}
    private static UnitEntity current(){var player=Minecraft.getInstance().player;return player!=null&&player.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] b)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
}
