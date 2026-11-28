package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

/** Actual renderer calls with controlled age/partial pressure, not native
 * timing or a natural KO reproduction. Supplies no opacity/status/pose writes.
 * Images are diagnostic redraws over an existing world pass, not pixel parity. */
public final class ArenaOpacityIndexClientTest {
    public static final String SCENARIO="runtime_render_opacity_age_index";
    private static final int[] AGES={1024,1<<23,1<<24,Integer.MAX_VALUE};
    private static final float[] PARTIALS={0,.32f,.34f,.66f,.67f,.99f,1};
    private static final List<JsonObject> SAMPLES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static int stage,ticks,generation,mismatches;
    private static boolean done,ageRestored;
    private static String failure="";
    private static Path output;
    private ArenaOpacityIndexClientTest(){}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static UnitEntity owner(){var mc=Minecraft.getInstance();return mc.player!=null&&mc.player.getVehicle() instanceof UnitEntity g
            &&g.getTestFixtureGeneration()==generation?g:null;}
    public static void resetForBatch(){stage=ticks=generation=mismatches=0;done=ageRestored=false;failure="";SAMPLES.clear();ARTIFACTS.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/opacity-age-index-")+UUID.randomUUID());}
    public static void cleanup(){} // actor-local age is restored synchronously in finally
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static Integer tick(){
        if(done)return failure.isEmpty()?0:1;
        try{
            if(++ticks>160)throw new IllegalStateException("opacity age-index timeout stage="+stage);
            if(stage==0){var request=new BareMetalCombatFixturePayload("10001","visual_melee_no_target");generation=request.generation();
                PacketDistributor.sendToServer(request);stage=1;ticks=0;return null;}
            var g=owner();if(g==null||!g.hasAppliedUnitDefinition())return null;
            if(stage==1&&ticks>=16&&UnitMeshRenderer.modelOpacitySourceIndex(g)>=0){stage=2;return null;}
            if(stage==3)return finish();
        }catch(Throwable error){failure=error.toString();return finish();}
        return null;
    }
    public static void afterWorldFrame(){
        if(done||stage!=2||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var g=owner();if(g==null)return;
        int previousAge=g.tickCount;
        try{
            Files.createDirectories(output);
            for(int age:AGES){
                g.tickCount=age;
                for(float partial:PARTIALS){
                    redraw(g,partial);
                    long actual=UnitMeshRenderer.modelOpacitySourceIndex(g);
                    long expected=3L*age+(long)Math.floor(3.0*(double)partial);
                    var row=new JsonObject();row.addProperty("entity",g.getId());row.addProperty("uuid",g.getUUID().toString());
                    row.addProperty("age",age);row.addProperty("partial",partial);row.addProperty("actualSourceIndex",actual);
                    row.addProperty("expectedSourceIndex",expected);row.addProperty("matched",actual==expected);
                    row.addProperty("rootOpacity368",UnitMeshRenderer.lastRenderedHurtOpacity368(g.getId()));
                    row.add("fade388",new Gson().toJsonTree(UnitMeshRenderer.modelFadeSnapshot(g,g.getUnitId())));
                    SAMPLES.add(row);if(actual!=expected)mismatches++;
                }
                var path=output.resolve("age-"+age+".png");
                try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){image.writeToFile(path);}
                artifact(path,"actual-opacity-clock-controlled-redraw");
            }
        }catch(Throwable error){failure=error.toString();}
        finally{g.tickCount=previousAge;ageRestored=g.tickCount==previousAge;stage=3;}
    }
    private static void redraw(UnitEntity g,float partial){
        var mc=Minecraft.getInstance();var eye=mc.gameRenderer.getMainCamera().getPosition();var dispatcher=mc.getEntityRenderDispatcher();
        var buffers=mc.renderBuffers().bufferSource();
        dispatcher.render(g,net.minecraft.util.Mth.lerp(partial,g.xOld,g.getX())-eye.x,
                net.minecraft.util.Mth.lerp(partial,g.yOld,g.getY())-eye.y,
                net.minecraft.util.Mth.lerp(partial,g.zOld,g.getZ())-eye.z,
                net.minecraft.util.Mth.rotLerp(partial,g.yRotO,g.getYRot()),partial,
                new com.mojang.blaze3d.vertex.PoseStack(),buffers,dispatcher.getPackedLightCoords(g,partial));buffers.endBatch();
    }
    private static Integer finish(){
        done=true;if(failure.isEmpty()&&(mismatches!=0||SAMPLES.size()!=28||!ageRestored))
            failure="actual renderer opacity index mismatches="+mismatches+" samples="+SAMPLES.size()+" ageRestored="+ageRestored;
        try{
            Files.createDirectories(output);var row=new JsonObject();row.addProperty("scenario",SCENARIO);row.addProperty("passed",failure.isEmpty());
            row.addProperty("failure",failure);row.addProperty("mismatches",mismatches);row.addProperty("ageRestored",ageRestored);
            row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.add("samples",new Gson().toJsonTree(SAMPLES));
            row.addProperty("scope","actual renderer with synthetic age and controlled partial redraws; no supplied opacity/status/pose; not ordinary KO root cause, native clock or pixel parity");
            row.addProperty("ordinaryPersistentBlinkRootCauseProven",false);
            var path=output.resolve("trace.json");Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(row)+"\n");artifact(path,"actual-opacity-age-index-trace");
        }catch(Exception error){throw new IllegalStateException("opacity age-index evidence",error);}
        if(!failure.isEmpty())dev.capsulearena.CapsuleArena.LOGGER.error("Opacity age-index: {}",failure);
        return failure.isEmpty()?0:1;
    }
    private static void artifact(Path path,String kind)throws Exception{var row=new JsonObject();row.addProperty("kind",kind);
        row.addProperty("path",root().relativize(path).toString().replace('\\','/'));
        row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(row);}
}
