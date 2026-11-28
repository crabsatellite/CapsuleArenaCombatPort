package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.vfx.SourceWeaponVisibility;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Natural key3/throw/key2 path and all produced world passes. No model flag,
 * animation, ammo or damage injection; hidden desktop input is never touched. */
public final class ArenaUnit11063VisibilityClientTest {
    public static final String SCENARIO="runtime_render_unit11063_throw_visibility";
    private static int stage,ticks,totalTicks,ownerId=-1,failures,baselineFrames,settled,ammoBefore;
    private static boolean done,sawAction;
    private static String renderFailure="";
    private static Path output;
    private static JsonObject pending;
    private static JsonArray frames=new JsonArray();
    private static ZipOutputStream archive;
    private static long bytes;
    private static final List<JsonObject> ARTIFACTS=new ArrayList<>();
    public static void resetForBatch(){
        stage=ticks=totalTicks=failures=baselineFrames=settled=0;ownerId=-1;ammoBefore=0;done=sawAction=false;
        renderFailure="";pending=null;frames=new JsonArray();archive=null;bytes=0;ARTIFACTS.clear();
        output=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,"."),"run",(ContentIdentity.researchPrefix()+"tests"),"unit11063-visibility-"+UUID.randomUUID());
    }
    private static UnitEntity owner(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    public static boolean observes(UnitEntity g){return !done&&stage>=2&&g.getId()==ownerId
            &&SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static Integer tick(){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.getSingleplayerServer()==null)return null;
        if(done)return failures;if(++totalTicks>300){fail("natural visibility timeout stage="+stage);return finish();}ticks++;
        if(!renderFailure.isEmpty()){fail(renderFailure);return finish();}
        var g=owner();
        if(stage==0){PacketDistributor.sendToServer(new BareMetalCombatFixturePayload("11063","named_missile_miss"));stage=1;ticks=0;return null;}
        if(stage==1){
            if(g==null||!g.getUnitId().equals("11063")||!g.hasAppliedUnitDefinition()||ticks<18)return null;
            ArenaKeyboardFixture.tapSlot(2);if(g.getWeaponSlot()!=2||g.getSyncedAttackFsmState()!=AttackState.IDLE)return null;
            ownerId=g.getId();ammoBefore=g.getSyncedWeaponHudAmmoCurrent(2);
            if(dev.capsulearena.client.animation.ArenaAnimationManager.getClip(net.minecraft.resources.ResourceLocation.parse(("capsulearena:"+ContentIdentity.root()+"/animations/36700.ani")))==null){fail("missing source throw ANI");return finish();}
            stage=2;ticks=0;return null;
        }
        if(g==null||g.getId()!=ownerId){fail("source actor replaced");return finish();}
        if(stage==2){if(baselineFrames<2)return null;ArenaRuntimeTests.pressPrimaryAttack(1);stage=3;ticks=0;return null;}
        if(stage==3){
            sawAction|=g.getSyncedAttackFsmState()==AttackState.RANGE_ATTACK;
            if(!sawAction||g.getSyncedAttackFsmState()!=AttackState.IDLE){settled=0;return null;}
            if(++settled<8)return null;
            if(g.getSyncedWeaponHudAmmoCurrent(2)>=ammoBefore){fail("natural throw did not spend source ammo");return finish();}
            ArenaKeyboardFixture.tapSlot(1);stage=4;ticks=settled=0;return null;
        }
        if(stage==4){
            if(g.getWeaponSlot()!=1||g.getSyncedAttackFsmState()!=AttackState.IDLE){settled=0;return null;}
            if(++settled<8)return null;return finish();
        }
        return null;
    }
    public static void beforeWorldFrame(){if(owner()!=null&&observes(owner()))pending=null;}
    public static void observe(UnitEntity g,List<String> submitted,BakedArenaModel model,SourceWeaponVisibility.Mask mask){
        if(!observes(g))return;
        var row=new JsonObject();row.addProperty("stage",stage);row.addProperty("owner",ownerId);row.addProperty("uuid",g.getUUID().toString());
        row.addProperty("gameTick",g.level().getGameTime());row.addProperty("unit",g.getUnitId());row.addProperty("slot",g.getWeaponSlot());
        row.addProperty("state",g.getSyncedAttackFsmState().name());row.addProperty("animation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(ownerId)));
        row.addProperty("frame",UnitMeshRenderer.lastRenderedAnimationFrame(ownerId));row.addProperty("ammo",g.getSyncedWeaponHudAmmoCurrent(2));
        var flags=new JsonObject();for(String name:List.of("BS","BR","BS01","BS02")){
            var node=model.getSourceNodeByExactName(name);if(node==null){renderFailure="literal source node missing "+name;return;}
            flags.addProperty(name,mask.nodeVisible(model.sourceIndex(node)));
        }
        row.add("flags",flags);row.add("submitted",new Gson().toJsonTree(submitted));pending=row;
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        var g=owner();if(g==null||!observes(g))return;
        if(pending==null){renderFailure="actual world pass omitted source renderer";return;}
        try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            byte[] png=image.asByteArray();bytes+=png.length;if(frames.size()>=600||bytes>128L*1024*1024)throw new IllegalStateException("bounded compressed unit 11063 window");
            if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip"),StandardOpenOption.CREATE_NEW));archive.setLevel(0);}
            String entry=String.format(Locale.ROOT,"frame-%04d.png",frames.size());archive.putNextEntry(new ZipEntry(entry));archive.write(png);archive.closeEntry();
            var row=pending;pending=null;row.addProperty("pngEntry",entry);row.addProperty("pngSha256",sha(png));row.addProperty("width",image.getWidth());row.addProperty("height",image.getHeight());
            row.add("view",new Gson().toJsonTree(view.get(new float[16])));row.add("projection",new Gson().toJsonTree(projection.get(new float[16])));frames.add(row);
            if(stage==2)baselineFrames++;
        }catch(Exception e){renderFailure="framebuffer "+e;}
    }
    private static void fail(String why){failures++;CapsuleArena.LOGGER.error("[Arena unit 11063 visibility] {}",why);}
    private static String sha(byte[] data)throws Exception{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data));}
    private static void artifact(Path path,String kind)throws Exception{
        var row=new JsonObject();var root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();
        row.addProperty("path",root.relativize(path.toAbsolutePath().normalize()).toString().replace('\\','/'));row.addProperty("kind",kind);row.addProperty("sha256",sha(Files.readAllBytes(path)));ARTIFACTS.add(row);
    }
    private static Integer finish(){
        done=true;ArenaRuntimeTests.releasePrimaryAttack();
        try{Files.createDirectories(output);if(archive!=null){archive.close();archive=null;artifact(output.resolve("frames.zip"),"actual-unit11063-visibility-window");}
            var row=new JsonObject();row.addProperty("scenario",SCENARIO);row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            row.addProperty("passed",failures==0);row.addProperty("renderFailure",renderFailure);row.addProperty("ammoBefore",ammoBefore);row.add("worldFrames",frames);
            Files.writeString(output.resolve("receipt.json"),new GsonBuilder().setPrettyPrinting().create().toJson(row)+"\n",StandardOpenOption.CREATE_NEW);
            artifact(output.resolve("receipt.json"),"actual-unit11063-visibility-trace");
        }catch(Exception e){fail("seal "+e);}
        if(failures==0)CapsuleArena.LOGGER.info("[Arena unit 11063 visibility] PASS actual-window frames={}",frames.size());return failures;
    }
}
