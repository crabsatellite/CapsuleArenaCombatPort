package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.zip.*;

/** Actual RUSH key4/primary, repeated contacts and every produced world frame. */
public final class ArenaRushPulseClientTest {
    public static final String UNIT_15018="runtime_input_rush_pulses_15018";
    public static final String UNIT_22055="runtime_input_rush_pulses_22055";
    public static final String UNIT_17029="runtime_input_rush_pulses_17029";
    public static final String UNIT_25011="runtime_input_rush_pulses_25011";
    public static boolean handles(String id){return UNIT_15018.equals(id)||UNIT_22055.equals(id)||UNIT_17029.equals(id)||UNIT_25011.equals(id);}
    private static String scenario,unit;
    private static int stage,ticks,totalTicks,failures,ownerId,targetId,sequenceBefore,settled;
    private static float beforeHp;
    private static JsonObject slotIdentity=new JsonObject();
    private static boolean started,finished;
    private static boolean slotRequested;
    private static net.minecraft.world.level.GameType originalMode;
    private static UUID modeOwner;
    private static boolean modeOwned;
    private static CompletableFuture<Void> modeRestore;
    private static Path output;
    private static JsonArray frames=new JsonArray(),trace=new JsonArray(),serverTrace=new JsonArray();
    private static JsonObject pending,pendingVictim;
    private static CompletableFuture<JsonObject> sample;
    private static final Set<Integer> PARTICLE_DRAWS=new LinkedHashSet<>();
    private static final List<JsonObject> CHANNELS=new CopyOnWriteArrayList<>();
    private static final Consumer<PlaySoundSourceEvent> AUDIO=event->{
        if(finished||stage<2)return;
        var row=new JsonObject();var gson=new Gson();
        if(event.getSound() instanceof SourceObsSoundInstance sound&&sound.sourceEvent()!=null
                &&(sound.sourceEvent().entityId()==ownerId||sound.sourceEvent().entityId()==targetId)){
            row.addProperty("kind","obs");row.add("sourceEvent",gson.toJsonTree(sound.sourceEvent()));
            row.add("channelStartObservation",gson.toJsonTree(sound.channelStartObservation()));
        }else if(event.getSound() instanceof SourceHitConfirmationSoundInstance sound
                &&sound.sourceEvent().contact().ownerId()==ownerId){
            row.addProperty("kind","confirmation");row.add("sourceEvent",gson.toJsonTree(sound.sourceEvent()));
            row.add("channelStartObservation",gson.toJsonTree(sound.channelStartObservation()));
        }else return;
        row.addProperty("sound",event.getSound().getLocation().toString());
        row.addProperty("channelPlaying",event.getChannel().playing());CHANNELS.add(row);
    };
    private static ZipOutputStream archive;
    private static long bytes;
    private static String renderFailure="";
    private static final Map<String,List<JsonObject>> ARTIFACTS=new HashMap<>();
    public static void resetForBatch(){
        cleanup();
        scenario=System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"");
        unit=UNIT_17029.equals(scenario)?"17029":UNIT_25011.equals(scenario)?"25011":UNIT_15018.equals(scenario)?"15018":"22055";
        stage=ticks=totalTicks=failures=settled=0;ownerId=targetId=-1;sequenceBefore=0;beforeHp=0;started=finished=slotRequested=false;pending=pendingVictim=null;
        frames=new JsonArray();trace=new JsonArray();serverTrace=new JsonArray();slotIdentity=new JsonObject();sample=null;archive=null;bytes=0;renderFailure="";
        var mc=Minecraft.getInstance();originalMode=mc.gameMode==null?null:mc.gameMode.getPlayerMode();modeRestore=null;
        modeOwner=mc.player==null?null:mc.player.getUUID();modeOwned=false;
        PARTICLE_DRAWS.clear();CHANNELS.clear();NeoForge.EVENT_BUS.addListener(AUDIO);
        output=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,"."),"run",(ContentIdentity.researchPrefix()+"tests"),"rush-pulses-"+UUID.randomUUID());
    }
    public static void cleanup(){NeoForge.EVENT_BUS.unregister(AUDIO);}
    /** Also used by the batch reset after a scenario exception bypasses finish(). */
    public static void restoreOwnedPlayerMode(net.minecraft.server.level.ServerPlayer player){
        if(modeOwned&&originalMode!=null&&player.getUUID().equals(modeOwner))player.setGameMode(originalMode);
    }
    public static String playerModeCleanupLeak(Minecraft mc){
        if(!modeOwned)return "";
        if(mc.player==null||!mc.player.getUUID().equals(modeOwner)||mc.gameMode==null
                ||mc.gameMode.getPlayerMode()!=originalMode)return "Rush fixture retained changed player mode";
        modeOwned=false;return "";
    }
    public static List<JsonObject> artifacts(String id){return ARTIFACTS.getOrDefault(id,List.of());}
    private static UnitEntity owner(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    private static UnitEntity target(){var level=Minecraft.getInstance().level;return level!=null&&level.getEntity(targetId) instanceof UnitEntity g?g:null;}
    public static Integer tick(){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.getSingleplayerServer()==null)return null;
        if(finished)return finish();
        if(scenario==null)resetForBatch();if(++totalTicks>320){fail("total timeout");return finish();}ticks++;
        if(!renderFailure.isEmpty()){fail(renderFailure);return finish();}
        var own=owner();var victim=target();
        if(stage==0){
            if(!UNIT_22055.equals(scenario)){
                if(originalMode==null||modeOwner==null){fail("original player mode unavailable");return finish();}
                modeOwned=true;
            }
            PacketDistributor.sendToServer(new BareMetalCombatFixturePayload(unit,UNIT_22055.equals(scenario)?"server_rush":"default_rush"));stage=1;ticks=0;return null;
        }
        if(stage==1){
            if(own==null||!unit.equals(own.getUnitId())||ticks<20)return null;
            if(!slotRequested){
                // Reuse the established bare-metal Rush key4 click queue once;
                // don't repeatedly dispatch same-callback press/release while waiting.
                net.minecraft.client.KeyMapping.click(mc.options.keyHotbarSlots[3].getKey());
                slotRequested=true;return null;
            }
            if(own.getWeaponSlot()!=3)return null;
            ownerId=own.getId();victim=own.level().getEntitiesOfClass(UnitEntity.class,own.getBoundingBox().inflate(30),g->g!=own).stream().findFirst().orElse(null);
            if(victim==null){fail("actual fixture victim missing");return finish();}targetId=victim.getId();beforeHp=victim.getHealth();
            var slot=own.getAttackFSM().getWeaponSlot(3);
            var profile=slot.getSourceProfile();
            slotIdentity.addProperty("profile",own.getActiveCombatProfileId());slotIdentity.addProperty("weapon",slot.getSourceWeaponId());
            slotIdentity.addProperty("inputGameMode",mc.gameMode.getPlayerMode().getName());
            slotIdentity.addProperty("damage",slot.baseDamage);slotIdentity.addProperty("claim",profile.claimStatus());
            slotIdentity.addProperty("forwardRaw",profile.collisionWidthRaw());slotIdentity.addProperty("verticalRaw",profile.collisionHeightRaw());
            slotIdentity.addProperty("radiusRaw",profile.collisionRadiusRaw());
            if(!slot.hasAttributedSourceRushMotion() || !UNIT_22055.equals(scenario)
                    && !"current-client".equals(own.getActiveCombatProfileId())){
                fail("actual owning paired source assignment is not admitted");return finish();
            }
            if(UNIT_15018.equals(scenario)&&(!"current-client".equals(own.getActiveCombatProfileId())
                    ||slot.getSourceWeaponId()!=46042||slot.baseDamage!=260.0f
                    ||!profile.claimStatus().equals("source-literal-runtime-adapter-open")
                    ||profile.collisionWidthRaw()!=30||profile.collisionHeightRaw()!=60||profile.collisionRadiusRaw()!=70)){
                fail("default unit 15018 profile/stat/query geometry changed");return finish();
            }
            for(var name:List.of("sp_rush","sp_rush_combo"))if(dev.capsulearena.client.animation.ArenaAnimationManager.getClip(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/animations/")+slot.getAnimationId(name)+".ani"))==null){fail("source clip prewarm");return finish();}
            own.setYRot(0);mc.player.setYRot(0);mc.player.setXRot(0);stage=2;ticks=0;return null;
        }
        if(own==null||victim==null){fail("owned actor lost");return finish();}
        if(sample!=null&&sample.isDone()){
            try{serverTrace.add(sample.join());}catch(Exception e){fail("authoritative server sample "+e);return finish();}
            sample=null;
        }
        if(sample==null){
            var next=new CompletableFuture<JsonObject>();sample=next;int oid=ownerId,tid=targetId;
            mc.getSingleplayerServer().execute(()->{
                try{
                    var level=mc.getSingleplayerServer().overworld();
                    if(!(level.getEntity(oid) instanceof UnitEntity source)||!(level.getEntity(tid) instanceof UnitEntity hit))
                        throw new IllegalStateException("server-owned Rush actors missing");
                    var s=new JsonObject();s.addProperty("gameTick",level.getGameTime());s.addProperty("owner",oid);s.addProperty("target",tid);
                    s.addProperty("state",source.getAttackFSM().getCurrentState().name());s.addProperty("sourceUpdate",source.getOwnerAxisActionSourceUpdate());
                    s.addProperty("profile",source.getActiveCombatProfileId());
                    s.addProperty("queries",source.getRushDamagePulseCount());s.addProperty("hits",source.getRushDamageHitCount());s.addProperty("finish",source.getRushFinishQueryCount());
                    s.addProperty("confirmationSounds",source.getSourceHitConfirmationSoundSequence());
                    s.addProperty("victimHp",hit.getHealth());s.addProperty("victimReaction",hit.getHitReactionSequence());
                    s.addProperty("victimStatus",hit.getCurrentSourceUnitStatus().name());s.add("position",new Gson().toJsonTree(source.position()));
                    var impacts=new JsonArray();
                    for(var carrier:level.getEntitiesOfClass(ArenaProjectileEntity.class,source.getBoundingBox().inflate(40),
                            p->p.getOwner()==source&&p.isImpactOnly())){
                        var impact=new JsonObject();impact.addProperty("carrier",carrier.getId());
                        impact.addProperty("path",carrier.getImpactEffectPath());impact.addProperty("rawScale",carrier.getImpactScaleRaw());
                        impacts.add(impact);
                    }
                    s.add("impacts",impacts);next.complete(s);
                }catch(Throwable e){next.completeExceptionally(e);}
            });
        }
        var row=new JsonObject();row.addProperty("gameTick",mc.level.getGameTime());row.addProperty("state",own.getSyncedAttackFsmState().name());
        row.addProperty("queries",own.getRushDamagePulseCount());row.addProperty("hits",own.getRushDamageHitCount());row.addProperty("finish",own.getRushFinishQueryCount());
        row.addProperty("victimHp",victim.getHealth());row.addProperty("victimReaction",victim.getHitReactionSequence());row.addProperty("victimStatus",victim.getCurrentSourceUnitStatus().name());
        row.add("position",new Gson().toJsonTree(own.position()));trace.add(row);
        if(stage==2){
            if(frames.size()<2||serverTrace.isEmpty())return null;
            var baseline=serverTrace.get(serverTrace.size()-1).getAsJsonObject();
            if(Math.abs(victim.getHealth()-baseline.get("victimHp").getAsFloat())>.001){fail("initial client/server health metadata differs");return finish();}
            beforeHp=victim.getHealth();sequenceBefore=own.getCombatActionSequence();ArenaRuntimeTests.pressPrimaryAttack(1);stage=3;ticks=0;return null;
        }
        started|=own.getCombatActionSequence()>sequenceBefore&&own.getSyncedAttackFsmState()==AttackState.SPECIAL_RUSH_COMBO;
        if(started&&own.getSyncedAttackFsmState()==AttackState.IDLE){
            if(++settled<8)return null;
            if(own.getRushDamagePulseCount()!=20||own.getRushFinishQueryCount()!=1||own.getRushDamageHitCount()<3||victim.getHealth()>=beforeHp){
                fail("literal20queries/finish/repeated natural victim contacts absent");return finish();}
            if(UNIT_15018.equals(scenario)){
            int accepted=0;float previousHp=beforeHp;int previousReaction=0,previousQuery=0;
            var seenCarriers=new HashSet<Integer>();var birthsByQuery=new HashMap<Integer,Integer>();
            var contactCarriers=new LinkedHashMap<Integer,Integer>();
            for(var element:serverTrace){
                var sampleRow=element.getAsJsonObject();float hp=sampleRow.get("victimHp").getAsFloat();
                int reaction=sampleRow.get("victimReaction").getAsInt(),query=sampleRow.get("queries").getAsInt();
                var births=new ArrayList<Integer>();
                for(var item:sampleRow.getAsJsonArray("impacts")){
                    int carrier=item.getAsJsonObject().get("carrier").getAsInt();if(seenCarriers.add(carrier))births.add(carrier);
                }
                if(sampleRow.get("finish").getAsInt()==0&&!births.isEmpty()){
                    if(query-previousQuery>1||births.size()!=1||birthsByQuery.putIfAbsent(query,births.getFirst())!=null){
                        fail("impact birth lacks one nonterminal source query");return finish();
                    }
                }
                if(sampleRow.get("finish").getAsInt()==0&&hp<previousHp-.0001f&&reaction>previousReaction){
                    if(reaction!=previousReaction+1||query-previousQuery>1||!birthsByQuery.containsKey(query)){
                        fail("ambiguous/skipped accepted contact to impact birth;do not borrow another pulse's carrier");return finish();
                    }
                    accepted++;contactCarriers.put(query,birthsByQuery.get(query));
                }
                previousHp=hp;previousReaction=reaction;previousQuery=query;
            }
            var submitted=new HashSet<Integer>();
            for(var element:frames)for(var item:element.getAsJsonObject().getAsJsonArray("impacts")){
                var impact=item.getAsJsonObject();if(!impact.get("submitted").getAsBoolean())continue;
                if(!impact.get("path").getAsString().replace('\\','/').equalsIgnoreCase("fxrs/0334.zfx")
                        ||Math.abs(impact.get("rawScale").getAsFloat()-.3f)>.00001f){fail("submitted impact identity/scale");return finish();}
                var scale=impact.getAsJsonObject("attachmentScale");
                for(var axis:List.of("x","y","z"))if(Math.abs(scale.get(axis).getAsDouble()-.3)>.00001){fail("impact attachment scale");return finish();}
                submitted.add(impact.get("carrier").getAsInt());
            }
            if(accepted<3||!submitted.containsAll(contactCarriers.values())){fail("accepted nonterminal contacts missing their own submitted impact carriers");return finish();}
            }
            return finish();
        }
        settled=0;
        return null;
    }
    private static boolean observing(){return !finished&&stage>=2&&owner()!=null;}
    public static void beforeWorldFrame(){if(observing()){pending=pendingVictim=null;PARTICLE_DRAWS.clear();}}
    public static void observeParticleDraw(dev.capsulearena.vfx.ArenaEffect effect){if(observing())PARTICLE_DRAWS.add(effect.effectId);}
    public static void observeDraw(UnitEntity entity,float partial){
        if(!observing()||(entity.getId()!=ownerId&&entity.getId()!=targetId))return;
        var row=new JsonObject();row.addProperty("unit",entity.getUnitId());row.addProperty("uuid",entity.getUUID().toString());
        row.addProperty("state",entity.getSyncedAttackFsmState().name());row.addProperty("epoch",entity.getCombatActionSequence());
        row.addProperty("gameTick",entity.level().getGameTime());row.addProperty("partialTick",partial);row.addProperty("sourceUpdate",entity.getOwnerAxisActionSourceUpdate());
        row.addProperty("animation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(entity.getId())));
        row.addProperty("frame",UnitMeshRenderer.lastRenderedAnimationFrame(entity.getId()));row.addProperty("rate",UnitMeshRenderer.lastRenderedAnimationRate(entity.getId()));
        row.add("position",new Gson().toJsonTree(entity.position()));row.addProperty("queries",entity.getRushDamagePulseCount());row.addProperty("hits",entity.getRushDamageHitCount());
        row.addProperty("finish",entity.getRushFinishQueryCount());row.addProperty("victimReaction",entity.getHitReactionSequence());
        row.addProperty("victimStatus",entity.getCurrentSourceUnitStatus().name());
        if(entity.getId()==ownerId)pending=row;else pendingVictim=row;
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(!observing())return;if(pending==null){renderFailure="completed world omitted owner renderer";return;}
        try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            var png=image.asByteArray();bytes+=png.length;if(frames.size()>=900||bytes>192L*1024*1024)throw new IllegalStateException("bounded compressed world capture");
            if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip"),StandardOpenOption.CREATE_NEW));archive.setLevel(0);}
            var name=String.format(Locale.ROOT,"frame-%04d.png",frames.size());archive.putNextEntry(new ZipEntry(name));archive.write(png);archive.closeEntry();
            var row=pending;pending=null;row.addProperty("pngEntry",name);row.addProperty("pngSha256",sha(png));row.addProperty("width",image.getWidth());row.addProperty("height",image.getHeight());
            row.addProperty("stage",stage);if(pendingVictim!=null)row.add("victimDraw",pendingVictim);
            var impacts=new JsonArray();var owner=owner();
            for(var carrier:owner.level().getEntitiesOfClass(ArenaProjectileEntity.class,owner.getBoundingBox().inflate(40),
                    p->p.getOwner()==owner&&p.isImpactOnly())){
                var effect=dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(carrier.getClientImpactEffectId());
                if(effect==null)continue;
                var e=new JsonObject();e.addProperty("carrier",carrier.getId());e.addProperty("effect",effect.effectId);
                e.addProperty("path",carrier.getImpactEffectPath());e.addProperty("rawScale",carrier.getImpactScaleRaw());
                e.add("position",new Gson().toJsonTree(carrier.position()));
                e.add("attachmentScale",new Gson().toJsonTree(effect.getSourceAttachmentScale()));
                e.addProperty("submitted",PARTICLE_DRAWS.contains(effect.effectId));impacts.add(e);
            }
            row.add("impacts",impacts);
            row.add("camera",new Gson().toJsonTree(camera.getPosition()));row.add("view",new Gson().toJsonTree(view.get(new float[16])));row.add("projection",new Gson().toJsonTree(projection.get(new float[16])));frames.add(row);
        }catch(Exception e){renderFailure="framebuffer "+e;}
    }
    private static String sha(byte[] data)throws Exception{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data));}
    private static void fail(String message){failures++;CapsuleArena.LOGGER.error("[Arena rush-pulses] {} {}",scenario,message);}
    private static Integer finish(){
        finished=true;ArenaRuntimeTests.releasePrimaryAttack();var arts=new ArrayList<JsonObject>();
        cleanup();
        var current=Minecraft.getInstance();
        if(modeOwned&&originalMode!=null&&current.player!=null&&current.getSingleplayerServer()!=null){
            if(modeRestore==null){
                modeRestore=new CompletableFuture<>();var restore=modeRestore;var uuid=current.player.getUUID();
                current.getSingleplayerServer().execute(()->{
                    try{var pilot=current.getSingleplayerServer().getPlayerList().getPlayer(uuid);
                        if(pilot==null)throw new IllegalStateException("owned fixture player absent during mode restoration");
                        restoreOwnedPlayerMode(pilot);restore.complete(null);
                    }catch(Throwable error){restore.completeExceptionally(error);}
                });return null;
            }
            if(!modeRestore.isDone())return null;
            try{modeRestore.join();}catch(Exception error){fail("game mode restoration:"+error);}
            if(!modeRestore.isCompletedExceptionally()&&current.gameMode.getPlayerMode()!=originalMode)return null;
        }
        try{Files.createDirectories(output);if(archive!=null){archive.close();archive=null;arts.add(artifact(output.resolve("frames.zip"),"actual-rush-pulse-window"));}
            var row=new JsonObject();row.addProperty("scenario",scenario);row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("passed",failures==0);
            row.addProperty("unit",unit);row.addProperty("owner",ownerId);row.addProperty("target",targetId);row.addProperty("beforeHp",beforeHp);
            row.add("slotIdentity",slotIdentity);
            row.addProperty("finishedStage",stage);row.addProperty("stageTicks",ticks);
            var mc=Minecraft.getInstance();var pilotOwner=owner();
            row.addProperty("screen",mc.screen==null?"":mc.screen.getClass().getName());
            row.addProperty("selectedInventorySlot",mc.player==null?-1:mc.player.getInventory().selected);
            row.addProperty("observedOwner",pilotOwner==null?-1:pilotOwner.getId());
            row.addProperty("observedUnit",pilotOwner==null?"":pilotOwner.getUnitId());
            row.addProperty("observedWeaponSlot",pilotOwner==null?-1:pilotOwner.getWeaponSlot());
            row.addProperty("modeBefore",originalMode==null?"unknown":originalMode.getName());
            row.addProperty("modeAfter",mc.gameMode==null?"unknown":mc.gameMode.getPlayerMode().getName());
            row.addProperty("renderFailure",renderFailure);row.addProperty("compressedBytes",bytes);row.add("worldFrames",frames);row.add("trace",trace);
            row.add("serverTrace",serverTrace);row.add("actualChannels",new Gson().toJsonTree(CHANNELS));
            Files.writeString(output.resolve("receipt.json"),new GsonBuilder().setPrettyPrinting().create().toJson(row)+"\n",StandardOpenOption.CREATE_NEW);arts.add(artifact(output.resolve("receipt.json"),"actual-rush-pulse-trace"));
        }catch(Exception e){fail("seal "+e);}ARTIFACTS.put(scenario,List.copyOf(arts));
        if(failures==0)CapsuleArena.LOGGER.info("[Arena rush-pulses] PASS {} frames={} twentyQueries=true repeatedContacts=true",scenario,frames.size());return failures;
    }
    private static JsonObject artifact(Path path,String kind)throws Exception{
        var root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();var row=new JsonObject();
        row.addProperty("path",root.relativize(path.toAbsolutePath().normalize()).toString().replace('\\','/'));row.addProperty("kind",kind);row.addProperty("sha256",sha(Files.readAllBytes(path)));return row;
    }
}
