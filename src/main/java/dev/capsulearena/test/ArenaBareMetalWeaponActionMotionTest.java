package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Reusable real-client fixture for ordinary self-model motion. Logical key3
 * and primary traverse production input/network/vehicle travel and renderer;
 * no animator seeking, forced root movement, damage or desktop input. */
public final class ArenaBareMetalWeaponActionMotionTest {
    public static final String SCENARIO="runtime_input_weapon_action_motion";
    public static final String UNIT_17026="runtime_input_owner_axis_17026";
    public static final String UNIT_17065="runtime_input_owner_axis_17065";
    public static final String UNIT_17079="runtime_input_owner_axis_17079";
    public static final String UNIT_23003="runtime_input_owner_axis_23003";
    public static final String CANNON="runtime_input_owner_axis_24794";
    public static final String UNIT_15040_DELAY="runtime_input_owner_axis_15040";
    private record Profile(String unit,int weapon,String animation,int eventCount,double raw) {}
    private static final Map<String,Profile> PROFILES=Map.of(
            SCENARIO,new Profile("24793",29317,"7375",7,-320),
            UNIT_17026,new Profile("17026",45041,"11709",10,128),
            UNIT_17065,new Profile("17065",42698,"11709",10,128),
            UNIT_17079,new Profile("17079",28362,"35786",12,115),
            UNIT_23003,new Profile("23003",45398,"33150",11,113),
            CANNON,new Profile("24794",29321,"5956",5,-75),
            UNIT_15040_DELAY,new Profile("15040",42303,"16860",0,0));
    public static boolean handles(String scenario){return PROFILES.containsKey(scenario);}
    private enum Stage { PREPARE,WAIT_SOURCE,BASELINE,VERIFY,SERVER_FENCE,COMPLETE }
    private static Stage stage=Stage.PREPARE;
    private static String scenario;
    private static Profile profile;
    private static int stageTicks,failures,sequenceBefore,ammoBefore,maxProjectiles,settled,baselineFrames;
    private static boolean rangeSeen,finished;
    private static Vec3 start=Vec3.ZERO;
    private static CompletableFuture<JsonObject> serverFence;
    private static Path output;
    private static JsonArray frames=new JsonArray(),trace=new JsonArray();
    private static JsonObject pendingDraw;
    private static List<JsonObject> artifacts=new ArrayList<>();
    private static final Map<String,List<JsonObject>> ARTIFACTS_BY_CASE=new HashMap<>();
    private static BoundedFrameArchive<com.mojang.blaze3d.platform.NativeImage> archive;
    private static CompletableFuture<Integer> archiveDrain;
    private static final Map<String,BoundedFrameArchive.Frame> ENCODED=new java.util.concurrent.ConcurrentHashMap<>();
    private static long compressedBytes;
    private static float latchedRate;
    private static String renderFailure="";
    private static String failure="";
    private static JsonArray assetsBeforeInput=new JsonArray();
    private static volatile int ownerId=-1;
    private static final List<JsonObject> BIRTHS=new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<JsonObject> RELEASES=new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<JsonObject> CPU_TIMINGS=new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<JsonObject> SOURCE_SNAPSHOTS=new java.util.concurrent.CopyOnWriteArrayList<>();
    private static boolean observes(UnitEntity owner){
        return !finished&&profile!=null&&owner.getId()==ownerId
                &&handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));
    }
    public static void observeTiming(UnitEntity owner,String stage,long started,long ended){
        if(!observes(owner))return;
        var row=new JsonObject();row.addProperty("stage",stage);row.addProperty("startedNanos",started);
        row.addProperty("client",owner.level().isClientSide);
        row.addProperty("finishedNanos",ended);row.addProperty("gameTick",owner.level().getGameTime());
        row.addProperty("entityTick",owner.tickCount);row.addProperty("state",owner.getSyncedAttackFsmState().name());
        row.addProperty("sourceUpdate",owner.getReplicatedCombatAnimationSourceUpdates());CPU_TIMINGS.add(row);
    }
    public static void observeTerrainClip(UnitEntity owner,Vec3 start,Vec3 end,long begin,long finish,int chunksBefore,int chunksAfter){
        if(!observes(owner))return;
        var row=new JsonObject();row.addProperty("stage","terrain-clip");row.addProperty("client",owner.level().isClientSide);
        row.addProperty("startedNanos",begin);row.addProperty("finishedNanos",finish);
        row.addProperty("rangeBlocks",start.distanceTo(end));row.addProperty("chunksBefore",chunksBefore);row.addProperty("chunksAfter",chunksAfter);
        row.addProperty("gameTick",owner.level().getGameTime());row.addProperty("sourceUpdate",owner.getReplicatedCombatAnimationSourceUpdates());CPU_TIMINGS.add(row);
    }
    public static void observeSourceSnapshot(UnitEntity owner,String stage){
        if(!observes(owner))return;
        var row=new JsonObject();row.addProperty("stage",stage);row.addProperty("nanoTime",System.nanoTime());
        row.addProperty("client",owner.level().isClientSide);row.addProperty("entityTick",owner.tickCount);
        row.addProperty("gameTick",owner.level().getGameTime());row.addProperty("state",owner.getSyncedAttackFsmState().name());
        row.addProperty("actionSequence",owner.getCombatActionSequence());row.addProperty("playbackSequence",owner.getCombatPlaybackSequence());
        row.add("rawSnapshot",new Gson().toJsonTree(owner.getReplicatedSourcePlaybackSnapshot()));SOURCE_SNAPSHOTS.add(row);
    }
    private static final java.util.function.Consumer<net.neoforged.neoforge.event.entity.EntityJoinLevelEvent> BIRTH=event->{
        if(finished||profile==null||!(event.getEntity() instanceof ArenaProjectileEntity projectile)
                ||!(projectile.getOwner() instanceof UnitEntity owner)||owner.getId()!=ownerId)return;
        var row=new JsonObject();row.addProperty("client",event.getLevel().isClientSide());
        row.addProperty("uuid",projectile.getUUID().toString());row.addProperty("entity",projectile.getId());
        row.addProperty("owner",ownerId);row.addProperty("weapon",projectile.getSourceWeaponId());
        row.addProperty("member",projectile.getSourceAttackMember());row.addProperty("gameTick",event.getLevel().getGameTime());
        row.add("position",new Gson().toJsonTree(projectile.position()));BIRTHS.add(row);
    };

    /** Read-only server factory observer, never substitutes a pose or a fire input. */
    public static void observeReleaseSelection(UnitEntity owner,int slot,int member,String node,
            dev.capsulearena.combat.SourceActionTiming.Message message,
            dev.capsulearena.combat.SourceOrdinaryRangedPose.Sample cpuPose,Vec3 selected){
        if(finished||profile==null||!handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))
                ||owner.getId()!=ownerId||slot!=2)return;
        var row=new JsonObject();row.addProperty("owner",ownerId);row.addProperty("form",owner.getUnitId());
        row.addProperty("member",member);row.addProperty("node",node);row.addProperty("gameTick",owner.level().getGameTime());
        row.addProperty("speedMultiplierRaw",owner.getSourceSpeedMultiplier());
        row.addProperty("serverModelUpdateAtFactory",owner.getAttackFSM().getOwnerAxisActionSourceUpdate());
        row.add("message",new Gson().toJsonTree(message));row.add("cpuPose",new Gson().toJsonTree(cpuPose));
        row.add("ownerPosition",new Gson().toJsonTree(owner.position()));row.add("selectedOrigin",new Gson().toJsonTree(selected));
        RELEASES.add(row);
    }

    private ArenaBareMetalWeaponActionMotionTest() {}
    public static void resetForBatch(){
        scenario=System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"").trim();profile=PROFILES.get(scenario);
        stage=Stage.PREPARE;stageTicks=failures=sequenceBefore=ammoBefore=maxProjectiles=settled=baselineFrames=0;
        rangeSeen=finished=false;start=Vec3.ZERO;serverFence=null;pendingDraw=null;archive=null;
        frames=new JsonArray();trace=new JsonArray();artifacts=new ArrayList<>();compressedBytes=0;renderFailure="";
        latchedRate=0;
        archiveDrain=null;ENCODED.clear();failure="";
        ownerId=-1;BIRTHS.clear();RELEASES.clear();
        CPU_TIMINGS.clear();SOURCE_SNAPSHOTS.clear();
        assetsBeforeInput=new JsonArray();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(BIRTH);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(BIRTH);
        output=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,"."),"run",(ContentIdentity.researchPrefix()+"tests"),"ordinary-axis-"+UUID.randomUUID());
    }
    public static List<JsonObject> artifacts(){return List.copyOf(artifacts);}
    public static List<JsonObject> artifacts(String scenario){return ARTIFACTS_BY_CASE.getOrDefault(scenario,List.of());}
    public static Integer tick(){
        if(archiveDrain!=null){
            if(!archiveDrain.isDone()||!archive.terminated())return null;
            try{archiveDrain.join();}catch(Throwable error){fail("archive drain "+error);}
            archiveDrain=null;return writeReceipt();
        }
        if(finished)return failures;
        if(profile==null)resetForBatch();
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.getSingleplayerServer()==null)return null;
        if(profile==null){fail("unregistered motion scenario");return finish();}
        if(++stageTicks>240){fail("stage timeout "+stage);return finish();}
        if(!renderFailure.isEmpty()){fail(renderFailure);return finish();}
        var owner=current();
        if(owner!=null&&stage.ordinal()>=Stage.BASELINE.ordinal()){
            var row=new JsonObject();row.addProperty("gameTick",mc.level.getGameTime());row.addProperty("state",owner.getSyncedAttackFsmState().name());
            row.addProperty("stage",stage.name());row.addProperty("sequence",owner.getCombatActionSequence());
            row.add("position",new Gson().toJsonTree(owner.position()));row.addProperty("events",owner.getSourceOwnerAxisMotionEventCount());
            row.addProperty("raw",owner.getSourceOwnerAxisMotionRequestedRaw());trace.add(row);
            row.addProperty("motionSourceUpdate",owner.getClientOwnerAxisMotionSourceUpdate());
            rangeSeen|=owner.getSyncedAttackFsmState()==AttackState.RANGE_ATTACK;
            if(latchedRate==0&&owner.getSyncedAttackFsmState()==AttackState.RANGE_ATTACK)
                latchedRate=owner.getSourceCombatAnimationPlaybackRate();
            maxProjectiles=Math.max(maxProjectiles,owner.level().getEntitiesOfClass(ArenaProjectileEntity.class,
                    owner.getBoundingBox().inflate(100),p->p.getOwner()==owner).size());
        }
        return switch(stage){
            case PREPARE->{PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(profile.unit(),"weapon_action_motion"));advance(Stage.WAIT_SOURCE);yield null;}
            case WAIT_SOURCE->{
                if(owner==null||!profile.unit().equals(owner.getUnitId())||stageTicks<20)yield null;
                ownerId=owner.getId();
                ArenaKeyboardFixture.tapSlot(2);if(owner.getWeaponSlot()!=2)yield null;
                var slot=owner.getAttackFSM().getWeaponSlot(2);
                if(slot.getSourceWeaponId()!=profile.weapon()||!profile.animation().equals(slot.getAnimationId("range_fire"))){fail("source slot/carrier identity");yield finish();}
                if(dev.capsulearena.client.animation.ArenaAnimationManager.getClip(ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/animations/")+profile.animation()+".ani"))==null){fail("missing literal clip prewarm");yield finish();}
                owner.setYRot(0);mc.player.setYRot(0);mc.player.setXRot(0);advance(Stage.BASELINE);yield null;
            }
            case BASELINE->{
                if(baselineFrames<2)yield null;
                for(var path:dev.capsulearena.client.MechVfx.loadedEffectSnapshot(owner.getId()).stream().map(dev.capsulearena.client.MechVfx.LoadedEffectSnapshot::path).distinct().toList()) {
                    var prepared=dev.capsulearena.vfx.ArenaEffectManager.getInstance().directAssetPreparation(path);
                    if(prepared==null)continue;
                    var asset=new JsonObject();asset.addProperty("effect",path);asset.addProperty("observedAtNanos",System.nanoTime());
                    asset.add("preparation",new Gson().toJsonTree(prepared));
                    var readyModels=new JsonArray();for(var model:prepared.meshModels())readyModels.add(dev.capsulearena.client.model.ArenaModelManager.isCached(
                            ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/models/")+model)));
                    var readyTextures=new JsonArray();for(var texture:prepared.materialTextures())readyTextures.add(dev.capsulearena.client.ArenaTextureManager.isAdmittedFromCache(ResourceLocation.parse(texture)));
                    asset.add("modelsCached",readyModels);asset.add("texturesAdmitted",readyTextures);assetsBeforeInput.add(asset);
                }
                start=owner.position();sequenceBefore=owner.getCombatActionSequence();ammoBefore=owner.getSyncedWeaponHudAmmoCurrent(2);
                ArenaRuntimeTests.pressPrimaryAttack(1);advance(Stage.VERIFY);yield null;
            }
            case VERIFY->{
                if(owner==null||!rangeSeen||owner.getCombatActionSequence()<=sequenceBefore)yield null;
                var draw=UnitMeshRenderer.lastActionDraw(owner);
                if(draw!=null&&draw.state()==AttackState.RANGE_ATTACK&&(draw.unexpectedSwapDraws()!=0||draw.rewinds()!=0
                        ||draw.firstAnimation()==null||!draw.firstAnimation().getPath().endsWith("/"+profile.animation()+".ani"))){fail("actual action swapped/rewound "+draw);yield finish();}
                if(owner.getSyncedAttackFsmState()!=AttackState.IDLE){settled=0;yield null;}
                if(++settled<8)yield null;
                var delta=owner.position().subtract(start);
                if(owner.getSourceOwnerAxisMotionEventCount()!=profile.eventCount()||Math.abs(owner.getSourceOwnerAxisMotionRequestedRaw()-profile.raw())>1e-6
                        ||Math.abs(delta.z-profile.raw()/40)>1e-4||Math.abs(delta.x)>1e-4){fail("literal motion/count or one-shot displacement differs "+delta);yield finish();}
                if(owner.getSyncedWeaponHudAmmoCurrent(2)!=ammoBefore-1){fail("one native action did not consume exactly one round");yield finish();}
                if(owner.getClientCombatOvertravelCount()!=0||owner.getClientCombatVerticalExcessCount()!=0){fail("vehicle travel double integration");yield finish();}
                if(profile.weapon()==29317&&maxProjectiles!=0){fail("evasion fabricated a projectile");yield finish();}
                if(profile.weapon()!=29317&&BIRTHS.stream().noneMatch(row->!row.get("client").getAsBoolean())){
                    fail("motion/ammo completed but no authoritative projectile was born");yield finish();}
                serverFence=new CompletableFuture<>();int id=owner.getId();var result=serverFence;
                mc.getSingleplayerServer().execute(()->{
                    try{var serverOwner=mc.getSingleplayerServer().overworld().getEntity(id);
                        if(!(serverOwner instanceof UnitEntity g))throw new IllegalStateException("server owner absent");
                        var row=new JsonObject();row.addProperty("unit",g.getUnitId());row.addProperty("sequence",g.getCombatActionSequence());
                        row.addProperty("weapon",g.getAttackFSM().getWeaponSlot(2).getSourceWeaponId());row.addProperty("state",g.getSyncedAttackFsmState().name());
                        row.add("position",new Gson().toJsonTree(g.position()));result.complete(row);
                    }catch(Throwable error){result.completeExceptionally(error);}
                });advance(Stage.SERVER_FENCE);yield null;
            }
            case SERVER_FENCE->{
                if(!serverFence.isDone())yield null;
                try{var row=serverFence.join();var pos=row.getAsJsonObject("position");
                    if(!row.get("unit").getAsString().equals(profile.unit())||row.get("weapon").getAsInt()!=profile.weapon()
                            ||Math.abs(pos.get("z").getAsDouble()-start.z-profile.raw()/40)>1e-4){fail("genuine vehicle packets did not carry the same server displacement");yield finish();}
                    row.addProperty("kind","server-fence");trace.add(row);
                }catch(Throwable error){fail("server fence "+error);yield finish();}
                advance(Stage.COMPLETE);yield null;
            }
            case COMPLETE->finish();
        };
    }
    private static boolean observing(){return !finished&&profile!=null&&stage.ordinal()>=Stage.BASELINE.ordinal()&&current()!=null;}
    public static void beforeWorldFrame(){if(observing())pendingDraw=null;}
    public static void observeDraw(UnitEntity owner,float partial){
        if(!observing()||owner!=current())return;
        var row=new JsonObject();row.addProperty("entity",owner.getId());row.addProperty("uuid",owner.getUUID().toString());
        row.addProperty("unit",owner.getUnitId());row.addProperty("stage",stage.name());row.addProperty("state",owner.getSyncedAttackFsmState().name());
        row.addProperty("sequence",owner.getCombatActionSequence());row.addProperty("gameTick",owner.level().getGameTime());row.addProperty("partialTick",partial);
        row.addProperty("nanoTime",System.nanoTime());row.addProperty("entityTick",owner.tickCount);
        row.addProperty("animation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(owner.getId())));
        row.addProperty("frame",UnitMeshRenderer.lastRenderedAnimationFrame(owner.getId()));
        row.addProperty("motionEvents",owner.getSourceOwnerAxisMotionEventCount());row.addProperty("motionRaw",owner.getSourceOwnerAxisMotionRequestedRaw());
        row.addProperty("motionSourceUpdate",owner.getClientOwnerAxisMotionSourceUpdate());
        row.addProperty("initialRate",owner.getSourceCombatAnimationPlaybackRate());
        row.addProperty("motionGeneration",owner.getOwnerAxisMotionGeneration());
        row.addProperty("recoveredMotionEvents",owner.getSourceOwnerAxisRecoveredEventCount());
        row.add("rawSnapshot",new Gson().toJsonTree(owner.getReplicatedSourcePlaybackSnapshot()));
        row.add("drawClock",new Gson().toJsonTree(UnitMeshRenderer.singleActionClock(owner)));
        row.add("position",new Gson().toJsonTree(owner.position()));pendingDraw=row;
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(!observing())return;
        if(pendingDraw==null){renderFailure="actual completed world pass omitted owner renderer";return;}
        try{
            if(archive==null)archive=new BoundedFrameArchive<>(output.resolve("world-frames.zip"),
                    image->LosslessFastPng.encodeRgba(image.getWidth(),image.getHeight(),image.getPixelsRGBA()),
                    // 64 pending frames (about one second) absorb a transient encoder stall under load.
                    600,64,128L*1024*1024,128L*1024*1024);
            String entry=String.format(Locale.ROOT,"%05d.png",frames.size());
            var png=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
            int width=png.getWidth(),height=png.getHeight();
            if(!archive.submit(png,(long)width*height*4,frame->ENCODED.put(frame.file(),frame)))
                throw new IllegalStateException("bounded actual-window frame admission refused");
            var row=pendingDraw;pendingDraw=null;row.addProperty("pngEntry",entry);
            row.addProperty("width",width);row.addProperty("height",height);row.add("camera",new Gson().toJsonTree(camera.getPosition()));
            row.add("view",new Gson().toJsonTree(view.get(new float[16])));row.add("projection",new Gson().toJsonTree(projection.get(new float[16])));frames.add(row);
            if(stage==Stage.BASELINE)baselineFrames++;
        }catch(Exception error){renderFailure="framebuffer capture "+error;}
    }
    private static UnitEntity current(){var player=Minecraft.getInstance().player;return player!=null&&player.getVehicle() instanceof UnitEntity g?g:null;}
    private static void advance(Stage next){stage=next;stageTicks=0;CapsuleArena.LOGGER.info("[Arena ordinary-axis] {} stage={}",scenario,next);}
    private static void fail(String message){if(failure.isEmpty())failure=message;failures++;CapsuleArena.LOGGER.error("[Arena ordinary-axis] {} {}",scenario,message);}
    private static String digest(byte[] bytes)throws Exception{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));}
    private static void artifact(Path path,String kind)throws Exception{
        var root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();
        var row=new JsonObject();row.addProperty("kind",kind);row.addProperty("path",root.relativize(path.toAbsolutePath().normalize()).toString().replace('\\','/'));
        row.addProperty("sha256",digest(Files.readAllBytes(path)));artifacts.add(row);
    }
    private static Integer finish(){
        if(finished)return failures;finished=true;ArenaRuntimeTests.releasePrimaryAttack();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(BIRTH);
        if(archive!=null){archiveDrain=archive.finish(()->0);return null;}
        return writeReceipt();
    }
    private static Integer writeReceipt(){
        try{Files.createDirectories(output);if(archive!=null){
                var state=archive.snapshot();compressedBytes=state.archiveBytes();
                if(!state.failure().isEmpty()||state.pending()!=0||state.pendingBytes()!=0
                        ||state.submitted()!=frames.size()||state.written()!=frames.size()||ENCODED.size()!=frames.size())
                    fail("lossless archive incomplete "+state);
                for(var value:frames){var frame=value.getAsJsonObject();var encoded=ENCODED.get(frame.get("pngEntry").getAsString());
                    frame.addProperty("pngSha256",encoded==null?"":encoded.sha256());}
                artifact(output.resolve("world-frames.zip"),"actual-ordinary-axis-window");}
            var row=new JsonObject();row.addProperty("scenario",scenario);row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            row.addProperty("passed",failures==0&&renderFailure.isEmpty());row.addProperty("renderFailure",renderFailure);row.add("profile",new Gson().toJsonTree(profile));
            row.addProperty("failure",failure);
            row.add("projectileBirths",new Gson().toJsonTree(BIRTHS));row.add("releaseSelections",new Gson().toJsonTree(RELEASES));
            row.add("cpuTimings",new Gson().toJsonTree(CPU_TIMINGS));row.add("sourceSnapshots",new Gson().toJsonTree(SOURCE_SNAPSHOTS));
            row.add("directAssetsBeforeInput",assetsBeforeInput);
            if(archive!=null)row.add("frameArchive",new Gson().toJsonTree(archive.snapshot()));
            var owner=current();if(owner!=null){row.addProperty("motionGeneration",owner.getOwnerAxisMotionGeneration());
                row.addProperty("recoveredMotionEvents",owner.getSourceOwnerAxisRecoveredEventCount());}
            row.add("start",new Gson().toJsonTree(start));row.addProperty("ammoBefore",ammoBefore);row.addProperty("maximumProjectiles",maxProjectiles);
            row.addProperty("compressedBytes",compressedBytes);row.add("trace",trace);row.add("worldFrames",frames);
            row.addProperty("initialRate",latchedRate);
            row.addProperty("scope","ordinary self-model motion, real key3/primary/vehicle packets and completed world renderer; not original scene/PCM/all-unit parity");
            Files.writeString(output.resolve("receipt.json"),new GsonBuilder().setPrettyPrinting().create().toJson(row)+"\n",StandardOpenOption.CREATE_NEW);
            artifact(output.resolve("receipt.json"),"actual-ordinary-axis-trace");
        }catch(Exception error){fail("sealing evidence "+error);}
        ARTIFACTS_BY_CASE.put(scenario,List.copyOf(artifacts));
        if(failures==0)CapsuleArena.LOGGER.info("[Arena ordinary-axis] PASS scenario={} unit={} weapon={} raw={} events={} frames={}",
                scenario,profile.unit(),profile.weapon(),profile.raw(),profile.eventCount(),frames.size());
        return failures;
    }
}
