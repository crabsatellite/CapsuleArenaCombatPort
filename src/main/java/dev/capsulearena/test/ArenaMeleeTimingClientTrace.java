package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.SourceCombatEventObservation;
import dev.capsulearena.entity.UnitEntity;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Passive correlation around the unchanged natural melee driver and <=1tick
 * gate. Captures do not seek clocks, preload assets or synthesize audio/hits. */
public final class ArenaMeleeTimingClientTrace {
    public static final String SCENARIO="runtime_input_melee_timing_unit";
    public static final String REPEAT=SCENARIO+"_repeat";
    private static final Gson GSON=new GsonBuilder().serializeNulls().create();
    private static final java.util.Queue<JsonObject> EVENTS=new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final java.util.concurrent.atomic.AtomicInteger EVENT_COUNT=new java.util.concurrent.atomic.AtomicInteger();
    private static final List<JsonObject> FRAMES=new CopyOnWriteArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static SourceCombatEventObservation.Subscription observation;
    private static AutoCloseable audioLifecycle;
    private static BoundedFrameArchive<com.mojang.blaze3d.platform.NativeImage> archive;
    private static CompletableFuture<Integer> seal;
    private static volatile int ownerId=-1,targetId=-1;
    private static final Set<Integer> NETWORK_CARRIERS=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static UUID ownerUuid,targetUuid;
    private static float targetInitialHp;
    private static volatile boolean active,finishing;
    private static volatile String failure="";
    private static int submitted,driverFailures;
    private static long channelWaitUntil;
    private static Path output;
    private static String scenario;
    private static final Consumer<PlaySoundSourceEvent> AUDIO=event->{
        if(!active)return;
        try {
        JsonObject row=new JsonObject();
        if(event.getSound() instanceof SourceObsSoundInstance sound){
            var source=sound.sourceEvent();if(source==null||source.entityId()!=ownerId&&source.entityId()!=targetId)return;
            row.addProperty("kind","obs-channel-start");row.add("sourceEvent",GSON.toJsonTree(source));
            row.add("channelFence",GSON.toJsonTree(sound.channelStartObservation()));
            row.add("hostRejection",GSON.toJsonTree(sound.hostRejectionObservation()));
            row.add("resource",GSON.toJsonTree(sound.resourceIdentity()));row.addProperty("poolSlot",sound.sampleSlotIndex());
        }else if(event.getSound() instanceof SourceHitConfirmationSoundInstance sound){
            var source=sound.sourceEvent();if(source.contact().ownerId()!=ownerId)return;
            row.addProperty("kind","confirmation-channel-start");row.add("sourceEvent",GSON.toJsonTree(source));
            row.add("channelFence",GSON.toJsonTree(sound.channelStartObservation()));
            row.add("hostRejection",GSON.toJsonTree(sound.hostRejectionObservation()));
            row.addProperty("handle",sound.handle());row.addProperty("poolSlot",sound.sampleSlotIndex());
        }else return;
        row.addProperty("observedNanos",System.nanoTime());row.addProperty("thread",Thread.currentThread().getName());add(row);
        }catch(RuntimeException error){failure="audio observer: "+error;}
    };
    private static final Consumer<RenderLevelStageEvent> RENDER=event->{
        if(active&&event.getStage()==RenderLevelStageEvent.Stage.AFTER_LEVEL)frame(event);
    };
    private ArenaMeleeTimingClientTrace(){}
    public static boolean handles(String id){return SCENARIO.equals(id)||REPEAT.equals(id);}
    public static void begin(String id){
        cleanup();scenario=id;EVENTS.clear();EVENT_COUNT.set(0);FRAMES.clear();ARTIFACTS.clear();failure="";submitted=driverFailures=0;
        NETWORK_CARRIERS.clear();
        ownerId=targetId=-1;ownerUuid=targetUuid=null;targetInitialHp=0;active=true;finishing=false;seal=null;
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/melee-timing-")+UUID.randomUUID());
        archive=new BoundedFrameArchive<>(output.resolve("frames.zip"),com.mojang.blaze3d.platform.NativeImage::asByteArray,
                16,8,16L*1024*1024,32L*1024*1024);
        observation=SourceCombatEventObservation.observe(ArenaMeleeTimingClientTrace::source);
        NeoForge.EVENT_BUS.addListener(AUDIO);NeoForge.EVENT_BUS.addListener(RENDER);
        audioLifecycle=dev.capsulearena.showcase.ArenaShowcaseRecorder.beginSoundLifecycleAudit(id,row->{
            if(!active)return;var copy=row.deepCopy();copy.addProperty("kind","sound-lifecycle");add(copy);
        });
    }
    private static void add(JsonObject row){if(EVENT_COUNT.incrementAndGet()>20000){failure="bounded observation overflow";return;}EVENTS.add(row);}
    /** Existing Connection.channelRead0 observer, before main-thread handoff.
     * Only immutable packet values are read here; no ClientLevel access. */
    public static void networkPacket(net.minecraft.network.protocol.Packet<?> packet,long arrivedNanos){
        if(!active)return;
        try{networkPacketObserved(packet,arrivedNanos);}catch(RuntimeException error){failure="network observer: "+error;}
    }
    private static void networkPacketObserved(net.minecraft.network.protocol.Packet<?> packet,long arrivedNanos){
        if(packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle){
            for(var child:bundle.subPackets())networkPacket(child,arrivedNanos);return;
        }
        var row=new JsonObject();
        if(packet instanceof net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket metadata){
            boolean selected=metadata.id()==ownerId||metadata.id()==targetId||NETWORK_CARRIERS.contains(metadata.id())
                    ||metadata.packedItems().stream().anyMatch(value->value.value() instanceof String text&&text.startsWith("ordinary-contact-v1|"));
            if(!selected)return;
            row.addProperty("kind","network-metadata-arrived");row.addProperty("entityId",metadata.id());
            var values=new com.google.gson.JsonArray();
            for(var value:metadata.packedItems()){
                var item=new JsonObject();item.addProperty("id",value.id());item.addProperty("value",String.valueOf(value.value()));values.add(item);
            }
            row.add("values",values);
        }else if(packet instanceof net.minecraft.network.protocol.game.ClientboundAddEntityPacket added
                &&added.getType()==dev.capsulearena.ModEntities.PROJECTILE.get()){
            NETWORK_CARRIERS.add(added.getId());row.addProperty("kind","network-carrier-added");row.addProperty("entityId",added.getId());
            row.addProperty("entityUuid",added.getUUID().toString());row.addProperty("x",added.getX());row.addProperty("y",added.getY());row.addProperty("z",added.getZ());
        }else if(packet instanceof net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket custom
                &&custom.payload() instanceof dev.capsulearena.network.HitConfirmationSoundPayload payload&&payload.ownerId()==ownerId){
            row.addProperty("kind","network-confirmation-arrived");row.add("payload",GSON.toJsonTree(payload));
        }else return;
        row.addProperty("nanos",arrivedNanos);row.addProperty("thread",Thread.currentThread().getName());add(row);
    }
    private static void source(SourceCombatEventObservation.Event event){
        if(!active)return;
        var row=new JsonObject();row.addProperty("kind","source-stage");row.addProperty("ordinal",event.ordinal());
        row.addProperty("nanos",event.nanos());row.addProperty("thread",event.thread());row.addProperty("side",event.side());row.addProperty("stage",event.stage());
        row.add("subject",GSON.toJsonTree(event.subject()));row.add("contact",GSON.toJsonTree(event.contact()));
        row.addProperty("gameTick",event.gameTick());row.addProperty("entityTick",event.entityTick());row.addProperty("sourceStep",event.sourceStep());
        row.add("values",GSON.toJsonTree(event.values()));row.addProperty("resourceIdentityTag",event.resourceIdentity()==null?0:System.identityHashCode(event.resourceIdentity()));add(row);
        if(event.stage().equals("client-impact-effect-created")&&event.resourceIdentity()!=null)
            observation.watchEffect(((Number)event.values().get("effectId")).intValue(),event.resourceIdentity());
    }
    public static void track(UnitEntity owner){
        if(!active||owner==null)return;var mc=Minecraft.getInstance();if(mc.level==null)return;
        if(ownerUuid==null){ownerId=owner.getId();ownerUuid=owner.getUUID();observation.watch(ownerUuid);}
        if(!ownerUuid.equals(owner.getUUID())){failure="owned pilot replaced inside one timing case";return;}
        if(targetUuid==null){
            var targets=mc.level.getEntitiesOfClass(UnitEntity.class,owner.getBoundingBox().inflate(20),g->g!=owner);
            if(targets.size()!=1)return;
            var target=targets.getFirst();targetId=target.getId();targetUuid=target.getUUID();targetInitialHp=target.getHealth();observation.watch(targetUuid);
        }
        var row=new JsonObject();row.addProperty("kind","client-tick-poll");row.addProperty("nanos",System.nanoTime());row.addProperty("gameTick",mc.level.getGameTime());
        row.addProperty("owner",ownerId);row.addProperty("target",targetId);
        if(mc.level.getEntity(targetId) instanceof UnitEntity target){
            row.addProperty("targetHp",target.getHealth());row.addProperty("reactionSequence",target.getSourceReactionSequence());
            row.addProperty("hitSequence",target.getHitReactionSequence());row.add("contact",GSON.toJsonTree(target.getOrdinaryReactionContact()));
        }
        add(row);
    }
    public static boolean ready(){return ownerUuid!=null&&targetUuid!=null;}
    public static void beforeInput(){
        var mc=Minecraft.getInstance();if(!active||mc.level==null)return;
        if(mc.level.getEntity(targetId) instanceof UnitEntity target)targetInitialHp=target.getHealth();
        var row=new JsonObject();row.addProperty("kind","input-before");row.addProperty("nanos",System.nanoTime());row.addProperty("gameTick",mc.level.getGameTime());
        row.addProperty("targetHpBaseline",targetInitialHp);
        row.add("decodedAudioBuffers",GSON.toJsonTree(dev.capsulearena.client.audio.SourceAudioBufferWarmup.snapshot()));add(row);
    }
    private static void frame(RenderLevelStageEvent event){
        var mc=Minecraft.getInstance();if(mc.level==null||!(mc.level.getEntity(targetId) instanceof UnitEntity target))return;
        if(target.getHealth()>=targetInitialHp&&target.getSourceReactionSequence()==0||submitted>=16)return;
        try{
            long before=System.nanoTime();var pixels=net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget());long after=System.nanoTime();
            var row=new JsonObject();row.addProperty("gameTick",mc.level.getGameTime());row.addProperty("readbackBeforeNanos",before);row.addProperty("readbackAfterNanos",after);
            row.addProperty("targetHp",target.getHealth());row.addProperty("reactionSequence",target.getSourceReactionSequence());
            row.add("contact",GSON.toJsonTree(target.getOrdinaryReactionContact()));row.add("targetDraw",GSON.toJsonTree(UnitMeshRenderer.lastActionDraw(target)));
            row.add("obsQuery",GSON.toJsonTree(UnitMeshRenderer.lastObsFrameQuery(target)));row.add("camera",GSON.toJsonTree(event.getCamera().getPosition()));
            row.addProperty("width",pixels.getWidth());row.addProperty("height",pixels.getHeight());submitted++;
            if(!archive.submit(pixels,(long)pixels.getWidth()*pixels.getHeight()*4,encoded->{
                row.add("archive",GSON.toJsonTree(encoded));FRAMES.add(row);
            }))failure="bounded frame admission failed";
        }catch(Throwable error){failure=error.toString();}
    }
    public static boolean finishing(){return finishing;}
    private static boolean runningFence(JsonObject row){
        if(!row.has("channelFence")||!row.get("channelFence").isJsonObject()
                ||row.has("hostRejection")&&!row.get("hostRejection").isJsonNull())return false;
        var fence=row.getAsJsonObject("channelFence");
        return fence.has("retiredAtCallback")&&fence.has("playbackRunningAfterFence")&&fence.has("predecessorPlaying")
                &&!fence.get("retiredAtCallback").getAsBoolean()&&fence.get("playbackRunningAfterFence").getAsBoolean()
                &&!fence.get("predecessorPlaying").getAsBoolean();
    }
    private static boolean correlatedChannels(){
        // Existence alone is not enough: both real audio producers must carry
        // the exact ordinary contact recorded by the server, not another hit.
        for(var contactRow:EVENTS){
            if(!contactRow.has("stage")||!contactRow.get("stage").getAsString().equals("server-contact-result")
                    ||!contactRow.has("contact")||!contactRow.get("contact").isJsonObject())continue;
            var key=contactRow.get("contact");
            boolean victim=false,confirmation=false;
            for(var row:EVENTS){
                if(!runningFence(row)||!row.has("kind"))continue;
                var event=row.getAsJsonObject("sourceEvent");
                if(row.get("kind").getAsString().equals("obs-channel-start")){
                    victim|=event.get("entityId").getAsInt()==targetId
                            &&event.get("producer").getAsString().equals("victim-hurt-obs")
                            &&key.equals(event.get("ordinaryContact"));
                }else if(row.get("kind").getAsString().equals("confirmation-channel-start")){
                    var payload=event.getAsJsonObject("contact");
                    confirmation|=payload.get("targetId").getAsInt()==targetId&&key.equals(payload.get("contactKey"));
                }
            }
            if(victim&&confirmation)return true;
        }
        return false;
    }
    public static Integer finish(int failures){
        if(!finishing){
            finishing=true;driverFailures=failures;
            channelWaitUntil=Minecraft.getInstance().level.getGameTime()+40;
        }
        if(seal==null){
            boolean sameContactChannels=correlatedChannels();
            if(!sameContactChannels&&Minecraft.getInstance().level.getGameTime()<channelWaitUntil)return null;
            if(!sameContactChannels)failure="same-contact actual victim/confirmation channel fence missing";
            active=false;
            NeoForge.EVENT_BUS.unregister(AUDIO);NeoForge.EVENT_BUS.unregister(RENDER);
            int observerFailures=observation==null?0:observation.failures();
            if(observation!=null){observation.close();observation=null;}
            if(observerFailures!=0)failure="source observer callback failed "+observerFailures;
            if(audioLifecycle!=null)try{audioLifecycle.close();}catch(Exception error){failure=error.toString();}finally{audioLifecycle=null;}
            seal=archive.finish(()->{
                if(!archive.snapshot().failure().isEmpty())failure=archive.snapshot().failure();
                if(FRAMES.size()!=submitted||FRAMES.isEmpty())failure="actual framebuffer capture incomplete";
                Files.createDirectories(output);var report=new JsonObject();
                report.addProperty("scenario",scenario);report.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
                report.addProperty("scope","one natural unit 10001 melee contact; original <=1tick gate unchanged; event capture is not timing acceptance");
                report.addProperty("driverFailures",driverFailures);report.addProperty("passed",driverFailures==0&&failure.isEmpty());
                report.addProperty("captureFailure",failure);report.addProperty("sameJvmMonotonicClockOnly",true);
                report.addProperty("rawPacketArrivalObserved",false);
                report.addProperty("decodedPacketDeliveryObserved",EVENTS.stream().anyMatch(row->row.has("kind")&&row.get("kind").getAsString().equals("network-metadata-arrived")));
                report.addProperty("packetObservationBoundary","Connection.channelRead0 decoded packet delivery before main-thread handoff; no socket-byte or decode-start timestamps");
                report.addProperty("sameContactValidChannelFences",sameContactChannels);
                report.addProperty("playerGo",false);report.addProperty("originalParity",false);report.addProperty("sourceStepZeroMeansOutsideObservedSourcePhase",true);
                report.addProperty("frameReadbacksCanPerturbCadence",true);report.addProperty("unperturbedLatencyProof",false);
                report.add("ownerUuid",GSON.toJsonTree(ownerUuid));report.add("targetUuid",GSON.toJsonTree(targetUuid));
                report.add("events",GSON.toJsonTree(EVENTS));report.add("frames",GSON.toJsonTree(FRAMES));report.add("frameArchive",GSON.toJsonTree(archive.snapshot()));
                var receipt=output.resolve("receipt.json");Files.writeString(receipt,new GsonBuilder().setPrettyPrinting().serializeNulls().create().toJson(report));
                ARTIFACTS.add(artifact("melee-timing-contact-trace",receipt));
                if(Files.exists(output.resolve("frames.zip")))ARTIFACTS.add(artifact("melee-timing-actual-world-frames",output.resolve("frames.zip")));
                return driverFailures+(failure.isEmpty()?0:1);
            });
        }
        if(!seal.isDone()||!archive.terminated())return null;
        try{return seal.join();}catch(RuntimeException error){failure=error.toString();return Math.max(1,driverFailures);}
    }
    public static void cleanup(){
        active=false;NeoForge.EVENT_BUS.unregister(AUDIO);NeoForge.EVENT_BUS.unregister(RENDER);
        if(observation!=null){observation.close();observation=null;}
        if(audioLifecycle!=null)try{audioLifecycle.close();}catch(Exception error){throw new IllegalStateException(error);}finally{audioLifecycle=null;}
        if(archive!=null&&!archive.snapshot().admissionClosed()){
            failure="scenario reset before observation drain";
            seal=archive.finish(()->1);
        }
    }
    public static boolean cleanupIncomplete(){return archive!=null&&!archive.terminated();}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static JsonObject artifact(String kind,Path path)throws Exception{
        var row=new JsonObject();row.addProperty("kind",kind);row.addProperty("path",root().relativize(path).toString().replace('\\','/'));
        row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));return row;
    }
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
}
