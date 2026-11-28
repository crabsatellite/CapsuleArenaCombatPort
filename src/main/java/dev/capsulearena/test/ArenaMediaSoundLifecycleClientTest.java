package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.showcase.ArenaShowcaseRecorder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/** Natural Vulcan hold -> real network/contact/renderer/audio, observing the
 * exact media recorder without running an encoder. No synthesized sound calls,
 * filename deduplication, desktop input, or original PCM-parity claim. */
public final class ArenaMediaSoundLifecycleClientTest {
    public static final String SCENARIO="runtime_render_media_sound_lifecycle";
    private record Sample(long tick,int releases,long contacts,float hp,AttackState state){}
    private static int stage,ticks,total,generation,ownerId=-1,targetId=-1,failures;
    private static long inputTick=-1,lastFrameTick=-1;
    private static boolean done;
    private static String renderFailure="";
    private static Path output;
    private static AutoCloseable observation;
    private static CompletableFuture<Sample> pending;
    private static final List<JsonObject> ROWS=new CopyOnWriteArrayList<>(),SAMPLES=new ArrayList<>(),FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private ArenaMediaSoundLifecycleClientTest(){}
    private static Path root(){return Path.of(System.getProperty("capsulearena.tests.projectRoot",".")).toAbsolutePath().normalize();}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void resetForBatch(){
        cleanup();stage=ticks=total=generation=failures=0;ownerId=targetId=-1;inputTick=lastFrameTick=-1;
        done=false;pending=null;renderFailure="";ROWS.clear();SAMPLES.clear();FRAMES.clear();ARTIFACTS.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/media-sound-lifecycle-")+UUID.randomUUID()+".json");
    }
    public static void cleanup(){
        if(observation!=null){try{observation.close();}catch(Exception error){throw new IllegalStateException(error);}finally{observation=null;}}
        ArenaRuntimeTests.releasePrimaryAttack();
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
    }
    private static void next(int value){stage=value;ticks=0;}
    private static void require(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
    private static UnitEntity owner(){var mc=Minecraft.getInstance();return mc.player!=null&&mc.player.getVehicle() instanceof UnitEntity g
            &&g.getTestFixtureGeneration()==generation?g:null;}
    public static Integer tick(){
        if(done)return failures;
        try{
            ticks++;require(++total<=280,"media lifecycle timeout stage="+stage);
            var mc=Minecraft.getInstance();
            if(stage==0){var request=new BareMetalCombatFixturePayload("10001","beam_rifle");generation=request.generation();
                PacketDistributor.sendToServer(request);next(1);return null;}
            var own=owner();if(own==null||!own.hasAppliedUnitDefinition())return null;
            if(stage==1){
                if(ticks<16)return null;
                var victims=mc.level.getEntitiesOfClass(UnitEntity.class,own.getBoundingBox().inflate(80),g->g!=own);
                require(victims.size()==1,"fixture victim count="+victims.size());ownerId=own.getId();targetId=victims.getFirst().getId();
                mc.player.setYRot(0);mc.player.setXRot(0);own.setYRot(0);own.setXRot(0);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(2);next(2);return null;
            }
            var sample=poll(own);if(sample==null)return null;
            var row=new JsonObject();row.addProperty("clientTick",mc.level.getGameTime());row.add("server",new GsonBuilder().create().toJsonTree(sample));SAMPLES.add(row);
            if(stage==2){
                if(ticks<16||own.getWeaponSlot()!=2||sample.state()!=AttackState.IDLE||!aim(own))return null;
                if(dev.capsulearena.client.MechVfx.loadedEffectSnapshot(ownerId).isEmpty())return null;
                observation=ArenaShowcaseRecorder.beginSoundLifecycleAudit(SCENARIO,ROWS::add);
                inputTick=sample.tick();ArenaRuntimeTests.pressPrimaryAttack(40);next(3);return null;
            }
            require(renderFailure.isEmpty(),renderFailure);require(ArenaShowcaseRecorder.soundLifecycleFailure().isEmpty(),ArenaShowcaseRecorder.soundLifecycleFailure());
            long elapsed=sample.tick()-inputTick;
            if(elapsed<40)return null;
            ArenaRuntimeTests.releasePrimaryAttack();
            // Actual terminal coverage, not a timer, decides success. The
            // timeout only bounds this test; no guessed asset-duration stop.
            if(elapsed<50||sample.state()!=AttackState.IDLE||!ownVoicesTerminated())return null;
            observation.close();observation=null;validate(sample);save(true,"");cleanup();done=true;return 0;
        }catch(Throwable error){
            failures++;try{cleanup();}catch(Throwable cleanupError){error.addSuppressed(cleanupError);}
            save(false,error.toString());done=true;CapsuleArena.LOGGER.error("[Arena media lifecycle] stage={}",stage,error);return failures;
        }
    }
    private static Sample poll(UnitEntity own){
        if(pending!=null){if(!pending.isDone())return null;var sample=pending.join();pending=null;return sample;}
        pending=new CompletableFuture<>();var future=pending;var uuid=own.getUUID();int victimId=targetId;
        Minecraft.getInstance().getSingleplayerServer().execute(()->{try{
            var world=Minecraft.getInstance().getSingleplayerServer().overworld();var source=(UnitEntity)world.getEntity(uuid);
            var victim=(UnitEntity)world.getEntity(victimId);require(source!=null&&victim!=null,"lost actual server actors");
            future.complete(new Sample(world.getGameTime(),source.getWeaponSoundSequence(),source.getSourceHitConfirmationSoundSequence(),victim.getHealth(),source.getAttackFSM().getCurrentState()));
        }catch(Throwable error){future.completeExceptionally(error);}});return null;
    }
    private static boolean aim(UnitEntity own){
        var mc=Minecraft.getInstance();if(!(mc.level.getEntity(targetId) instanceof UnitEntity victim))return false;
        var p=victim.getUnitDefinition().getSourceMovementProfile();var sphere=dev.capsulearena.combat.SourceMeleeCollision.resolveTargetUnitSphere(victim.position(),p.unitScaleRaw25B(),p.unitExtentRaw31E(),p.unitCollisionCenterYRaw322());
        var camera=mc.gameRenderer.getMainCamera();var delta=sphere.center().subtract(camera.getPosition());var forward=new net.minecraft.world.phys.Vec3(camera.getLookVector());double along=delta.dot(forward);
        if(along>0&&delta.subtract(forward.scale(along)).length()<sphere.radiusBlocks()*.25)return true;
        double error=-Math.toDegrees(Math.atan2(delta.y,Math.hypot(delta.x,delta.z)))-camera.getXRot();var mouse=dev.capsulearena.client.camera.SourceMouseProfile.load();
        int dy=(int)Math.round(Math.toRadians(error)*own.getSourceCameraInputScale()*(mouse.mouseSettingRaw208()*30.0+150.0)*.75);
        ((dev.capsulearena.client.camera.SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(0,dy,1.0/60.0);return false;
    }
    private static List<JsonObject> ownPlays(){return ROWS.stream().filter(r->"play".equals(r.get("event").getAsString())&&r.has("sourceEvent")&&!r.get("sourceEvent").isJsonNull()
            &&r.getAsJsonObject("sourceEvent").has("entityId")&&r.getAsJsonObject("sourceEvent").get("entityId").getAsInt()==ownerId&&"source-OBS-3D".equals(r.get("producer").getAsString())).toList();}
    private static boolean ownVoicesTerminated(){
        var stops=new HashSet<Long>();for(var row:ROWS)if("stop".equals(row.get("event").getAsString()))stops.add(row.get("id").getAsLong());
        var plays=ownPlays();return plays.size()>=5&&plays.stream().allMatch(p->stops.contains(p.get("id").getAsLong()));
    }
    private static void validate(Sample sample){
        require(sample.releases()>=2&&sample.contacts()>=5,"natural held fire/contact missing");
        require(FRAMES.size()>=20,"actual renderer/framebuffer window missing");
        var plays=new LinkedHashMap<Long,JsonObject>();var stops=new HashMap<Long,JsonObject>();
        for(var row:ROWS){String event=row.get("event").getAsString();if(event.equals("play"))require(plays.put(row.get("id").getAsLong(),row)==null,"duplicate play id");
            if(event.equals("stop"))require(stops.put(row.get("id").getAsLong(),row)==null,"duplicate terminal id");}
        require(plays.keySet().equals(stops.keySet()),"missing/orphan terminal");
        var groups=new HashMap<String,List<JsonObject>>();
        for(var row:ownPlays())groups.computeIfAbsent(row.get("resourceIdentity").toString(),k->new ArrayList<>()).add(row);
        int restarts=0;
        for(var group:groups.values())for(int i=0;i<group.size();i++){
            var play=group.get(i);var stop=stops.get(play.get("id").getAsLong());
            require(!stop.get("reason").getAsString().equals("capture-boundary"),"owned audio has no observed real terminal");
            require(stop.get("t").getAsDouble()>=play.get("t").getAsDouble(),"terminal precedes play");
            if(i+1<group.size()){
                require(stop.get("observedNanos").getAsLong()<=group.get(i+1).get("observedNanos").getAsLong(),"same physical sample overlapped at next callback");
                if(stop.get("reason").getAsString().equals("channel-stop"))restarts++;
            }
        }
        require(restarts>=3,"same-resource actual stop/restart coverage missing: "+restarts);
    }
    public static void afterWorldFrame(){
        var mc=Minecraft.getInstance();if(done||stage!=3||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))||mc.level==null||FRAMES.size()>=180)return;
        long tick=mc.level.getGameTime();if(tick==lastFrameTick)return;lastFrameTick=tick;
        try(var image=net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())){
            var dir=output.resolveSibling(output.getFileName().toString().replace(".json",""));Files.createDirectories(dir);var path=dir.resolve(String.format(Locale.ROOT,"world-%03d.png",FRAMES.size()));image.writeToFile(path);
            var row=new JsonObject();row.addProperty("clientTick",tick);row.addProperty("owner",ownerId);row.addProperty("target",targetId);
            row.addProperty("renderedAnimationFrame",dev.capsulearena.client.renderer.UnitMeshRenderer.lastRenderedAnimationFrame(ownerId));row.addProperty("path",relative(path));FRAMES.add(row);artifact(path,"actual-media-lifecycle-world-frame");
        }catch(Exception error){renderFailure=error.toString();}
    }
    private static String relative(Path path){return root().relativize(path).toString().replace('\\','/');}
    private static void artifact(Path path,String kind)throws Exception{var row=new JsonObject();row.addProperty("path",relative(path));row.addProperty("kind",kind);row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(row);}
    private static void save(boolean passed,String error){try{
        var gson=new GsonBuilder().setPrettyPrinting().create();var row=new JsonObject();row.addProperty("scenario",SCENARIO);row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("passed",passed);row.addProperty("error",error);
        row.addProperty("owner",ownerId);row.addProperty("target",targetId);row.addProperty("inputServerTick",inputTick);row.addProperty("renderFailure",renderFailure);
        row.add("sounds",gson.toJsonTree(ROWS));row.add("samples",gson.toJsonTree(SAMPLES));row.add("frames",gson.toJsonTree(FRAMES));
        row.addProperty("claimScope","actual MC media observer lifecycle only; source callback not PCM onset; no original waveform/pixel/all-combat parity");
        Files.createDirectories(output.getParent());Files.writeString(output,gson.toJson(row)+"\n");artifact(output,"actual-media-sound-lifecycle-trace");
        CapsuleArena.LOGGER.info("[Arena media lifecycle] passed={} rows={} frames={} path={}",passed,ROWS.size(),FRAMES.size(),output);
    }catch(Exception errorWriting){throw new IllegalStateException("media lifecycle evidence failed",errorWriting);}}
}
