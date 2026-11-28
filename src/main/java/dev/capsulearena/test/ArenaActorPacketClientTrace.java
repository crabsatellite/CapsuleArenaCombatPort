package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.combat.SourceActorDamagePacket;
import dev.capsulearena.combat.SourceAttackFeedback;
import dev.capsulearena.combat.WeaponSlot;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.HitWordPayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CompletableFuture;

/** Read-only observers on existing natural actor scenarios. Never creates a hit,
 * consumes RNG, changes a pose, plays a sound or extends an effect lifetime. */
public final class ArenaActorPacketClientTrace {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<String,List<JsonObject>> ARTIFACTS = new java.util.HashMap<>();
    private static final List<JsonObject> BIRTHS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> COMPUTED = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> CONTACTS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> CHANNELS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> OBS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> SERVER_WORDS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> RECEIVED_WORDS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> SERVER_CONFIRMATIONS = new CopyOnWriteArrayList<>(), RECEIVED_CONFIRMATIONS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> NETWORK_CONFIRMATIONS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> SERVER_TRACES=new CopyOnWriteArrayList<>(),RECEIVED_TRACES=new CopyOnWriteArrayList<>();
    private static final List<JsonObject> IMPACT_BIRTHS=new CopyOnWriteArrayList<>(),CREATED_IMPACTS=new CopyOnWriteArrayList<>();
    private static final List<JsonObject> DECAL_BIRTHS=new CopyOnWriteArrayList<>();
    private static final Map<Integer,Long> receivedConfirmationSequence = new java.util.concurrent.ConcurrentHashMap<>();
    private static final List<JsonObject> FRAMES = new java.util.ArrayList<>();
    private static volatile boolean active;
    private static String scenario = "", frameFailure = "";
    private static Path output;
    private static BoundedFrameArchive<com.mojang.blaze3d.platform.NativeImage> archive;
    private static CompletableFuture<Integer> finishFuture;
    private static final java.util.function.Consumer<net.neoforged.neoforge.event.entity.EntityJoinLevelEvent> BIRTH = e -> {
        if (!active || e.getLevel().isClientSide() || !(e.getEntity() instanceof ArenaProjectileEntity a)
                || !(a.getOwner() instanceof UnitEntity owner) || !owned(owner)) return;
        if(a.isImpactOnly()){
            if(a.getActorContactKey()!=null||a.getActorShotKey()!=null){var r=new JsonObject();r.add("contactKey",GSON.toJsonTree(a.getActorContactKey()));r.add("shotKey",GSON.toJsonTree(a.getActorShotKey()));
                r.addProperty("entityUuid",a.getUUID().toString());r.addProperty("path",a.getImpactEffectPath());
                r.addProperty("scaleRaw",a.getImpactScaleRaw());r.addProperty("rayImpact",a.isContinuingRayImpact());
                r.add("rayStart",GSON.toJsonTree(a.getSourceTraceStart()));r.add("rayEnd",GSON.toJsonTree(a.getSourceTraceEnd()));
                r.add("contactPosition",GSON.toJsonTree(a.position()));
                r.addProperty("terrainContact",a.hasSourceRayTerrainContact());
                r.addProperty("decalTexture",a.getProjectileTexturePath());
                r.addProperty("decalScaleRaw",a.getProjectileVisualScaleRaw());
                r.addProperty("decalLifetimeMsRaw",a.getProjectileVisualLifetimeMsRaw());
                r.addProperty("decalAlphaIn",a.getProjectileVisualFlag42Raw());
                r.addProperty("decalAlphaOut",a.getProjectileVisualFlag43Raw());
                r.addProperty("targetId",a.getImpactTargetId());IMPACT_BIRTHS.add(r);}return;
        }
        if(a.getSourceActorOriginVersion()!=1)return;
        var row = new JsonObject(); row.addProperty("actor",a.getId()); row.addProperty("creator",owner.getId());
        row.addProperty("creatorForm",owner.getUnitId()); row.addProperty("weapon",a.getSourceWeaponId());
        row.addProperty("actorUuid",a.getUUID().toString());
        row.addProperty("impactEffectPath",a.getImpactEffectPath());
        row.addProperty("impactScaleRaw",a.getImpactScaleRaw());
        row.add("origin",GSON.toJsonTree(a.getSourceActorOrigin())); row.addProperty("delivery",a.getDeliveryKind().name());
        row.addProperty("serverTick",e.getLevel().getGameTime()); BIRTHS.add(row);
    };
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> AUDIO = e -> {
        if (!active) return;
        if (e.getSound() instanceof SourceHitConfirmationSoundInstance sound) {
            var row = new JsonObject(); row.addProperty("sound",sound.getLocation().toString());
            row.add("sourceEvent",GSON.toJsonTree(sound.sourceEvent()));
            row.add("channelStartObservation",GSON.toJsonTree(sound.channelStartObservation()));
            row.addProperty("relative",sound.isRelative()); row.addProperty("requestedGain",sound.getVolume());
            row.addProperty("handle",sound.handle()); row.addProperty("sampleSlotIndex",sound.sampleSlotIndex());
            row.addProperty("channelStartNanos",System.nanoTime()); CHANNELS.add(row);
        } else if (e.getSound() instanceof SourceObsSoundInstance sound && sound.sourceEvent()!=null) {
            var row=new JsonObject(); row.addProperty("sound",sound.getLocation().toString());
            row.add("sourceEvent",GSON.toJsonTree(sound.sourceEvent()));
            row.add("channelStartObservation",GSON.toJsonTree(sound.channelStartObservation()));
            row.addProperty("channelStartNanos",System.nanoTime()); OBS.add(row);
        }
    };
    private ArenaActorPacketClientTrace() { }
    public static boolean handles(String id) {
        return ArenaFunnelLifecycleClientTest.NORMAL.equals(id) || ArenaFangLifecycleClientTest.THREE.equals(id)
                || ArenaActiveActorClientChecks.STOLEN_SCENARIO.equals(id)
                ||ArenaFunnelLifecycleClientTest.UNIT_11018.equals(id)||ArenaFunnelLifecycleClientTest.UNIT_11087.equals(id)
                ||ArenaFunnelLifecycleClientTest.staticCase(id);
    }
    private static boolean owned(UnitEntity g) { return g.getTags().contains(ArenaTestFixtures.TAG); }
    public static void begin(String id) {
        cleanup();
        if(archive!=null&&!archive.terminated())throw new IllegalStateException("previous actor archive has not drained");
        archive=null;finishFuture=null;if(!handles(id)) return;
        scenario=id; frameFailure="";
        BIRTHS.clear(); COMPUTED.clear(); CONTACTS.clear(); CHANNELS.clear(); OBS.clear();
        SERVER_WORDS.clear(); RECEIVED_WORDS.clear(); FRAMES.clear(); ARTIFACTS.remove(id);
        SERVER_CONFIRMATIONS.clear();RECEIVED_CONFIRMATIONS.clear();receivedConfirmationSequence.clear();
        NETWORK_CONFIRMATIONS.clear();
        SERVER_TRACES.clear();RECEIVED_TRACES.clear();IMPACT_BIRTHS.clear();CREATED_IMPACTS.clear();
        DECAL_BIRTHS.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/actor-packets-")+UUID.randomUUID());
        archive=new BoundedFrameArchive<>(output.resolve("frames.zip"),image->LosslessFastPng.encodeRgba(image.getWidth(),image.getHeight(),image.getPixelsRGBA()),
                1500,8,32L*1024*1024,256L*1024*1024);active=true;
        NeoForge.EVENT_BUS.addListener(BIRTH); NeoForge.EVENT_BUS.addListener(AUDIO);
    }
    public static void computed(UnitEntity creator,LivingEntity target,WeaponSlot slot,
            SourceActorDamagePacket.Delivery packet,Vec3 position,Vec3 facing,
            int seedBefore,int seedAfter,long sequenceBefore,long sequenceAfter) {
        if(!active||!owned(creator)) return;
        var row=new JsonObject(); row.add("packet",GSON.toJsonTree(packet));
        row.addProperty("creatorForm",creator.getUnitId()); row.addProperty("creatorAttack",creator.getUnitAttack());
        row.add("creatorCS",GSON.toJsonTree(creator.getSourceCustomMovementSkillIds()));
        row.addProperty("creatorAffinity",creator.getSourceAffinityTypeRaw()); row.addProperty("target",target.getId());
        row.addProperty("targetUuid",target.getUUID().toString());
        row.addProperty("targetDefense",target instanceof UnitEntity g?g.getUnitDefense():0);
        row.addProperty("targetAffinity",target instanceof UnitEntity g?g.getSourceAffinityTypeRaw():0);
        if(target instanceof UnitEntity g&&g.getAttackFSM()!=null){
            row.addProperty("targetForm",g.getUnitId());row.addProperty("targetSlot",g.getWeaponSlot());
            row.addProperty("targetGuarding",g.getAttackFSM().getGuardSystem().isGuarding());
            row.add("targetGuardProfile",GSON.toJsonTree(g.getAttackFSM().getGuardSystem().getSourceProfile()));
        }
        row.add("resistance",GSON.toJsonTree(target instanceof UnitEntity g?g.getSourceUnitSkillResistance():null));
        row.addProperty("hitType",slot.getHitType().getSourceRaw()); row.addProperty("rangeType",slot.getSourceProfile().rangeTypeRaw());
        row.addProperty("seedBefore",seedBefore); row.addProperty("seedAfter",seedAfter);
        row.addProperty("sequenceBefore",sequenceBefore); row.addProperty("sequenceAfter",sequenceAfter);
        row.add("actorPosition",GSON.toJsonTree(position)); row.add("actorFacing",GSON.toJsonTree(facing));
        row.add("targetPosition",GSON.toJsonTree(target.position()));
        row.add("targetFacing",GSON.toJsonTree(Vec3.directionFromRotation(0,target.getYRot())));
        row.addProperty("serverTick",creator.level().getGameTime()); row.addProperty("nanoTime",System.nanoTime()); COMPUTED.add(row);
    }
    public static void received(UnitEntity credited,LivingEntity target,SourceActorDamagePacket.Delivery packet,
            float hpBefore,float hpAfter,float shieldBefore,float shieldAfter) {
        if(!active||!owned(credited)) return;
        var row=new JsonObject(); row.add("packet",GSON.toJsonTree(packet));
        row.addProperty("owner",credited.getId()); row.addProperty("target",target.getId());
        row.addProperty("hpBefore",hpBefore); row.addProperty("hpAfter",hpAfter);
        row.addProperty("shieldBefore",shieldBefore); row.addProperty("shieldAfter",shieldAfter);
        row.addProperty("serverTick",credited.level().getGameTime()); row.addProperty("nanoTime",System.nanoTime()); CONTACTS.add(row);
    }
    public static void serverWord(int owner,int target,SourceAttackFeedback feedback,int mode,boolean guard,float affinity,int word,long confirmationSequence,
            dev.capsulearena.combat.ContactIdentity contactKey) {
        if(!active) return; var row=new JsonObject(); row.addProperty("owner",owner); row.addProperty("target",target);
        row.addProperty("mode",mode); row.addProperty("guard",guard); row.addProperty("affinity",affinity);
        row.addProperty("word",word); row.add("feedback",GSON.toJsonTree(feedback));
        row.addProperty("confirmationSequence",confirmationSequence);row.addProperty("nanoTime",System.nanoTime());SERVER_WORDS.add(row);
        row.add("contactKey",GSON.toJsonTree(contactKey));
    }
    public static void serverTrace(dev.capsulearena.network.ActorContactTracePayload p,ArenaProjectileEntity actor){if(active){var r=new JsonObject();r.add("payload",GSON.toJsonTree(p));
        r.add("factory",GSON.toJsonTree(actor.getCurrentFunnelRayFactory()));
        var plan=actor.getLastFunnelAttackPlan();if(plan!=null){r.addProperty("function",plan.function());r.addProperty("executedInstructions",plan.executedInstructions());}
        r.addProperty("invocation",actor.getSourceFunnelScriptInvocationCount());r.addProperty("sourceUpdate",actor.getFunnelShootingElapsedSourceUpdates());
        r.addProperty("creatorAimCamera",actor.sourceFunnelCreatorAimUsedCamera());r.add("actorPosition",GSON.toJsonTree(actor.position()));
        r.add("creatorAimRight",GSON.toJsonTree(actor.getFunnelCreatorAimRight()));
        SERVER_TRACES.add(r);}}
    public static void receivedTrace(dev.capsulearena.network.ActorContactTracePayload p,int effectId){if(active){var r=new JsonObject();r.add("payload",GSON.toJsonTree(p));r.addProperty("effectId",effectId);RECEIVED_TRACES.add(r);}}
    public static void createdImpact(ArenaProjectileEntity entity,int effectId){if(active){var r=new JsonObject();r.add("contactKey",GSON.toJsonTree(entity.getActorContactKey()));
        r.add("shotKey",GSON.toJsonTree(entity.getActorShotKey()));
        r.addProperty("entityUuid",entity.getUUID().toString());r.addProperty("effectId",effectId);
        var effect=dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(effectId);if(effect!=null){r.add("actualPosition",GSON.toJsonTree(effect.getPosition()));
            r.add("actualSourceScale",GSON.toJsonTree(effect.getSourceAttachmentScale()));}
        CREATED_IMPACTS.add(r);}}
    public static void createdDecal(ArenaProjectileEntity entity,dev.capsulearena.client.render.SourceTerrainDecalRuntime.Decal decal){
        if(!active)return;var r=new JsonObject();r.addProperty("producer",entity.getUUID().toString());
        r.add("shotKey",GSON.toJsonTree(entity.getActorShotKey()));r.add("decal",GSON.toJsonTree(decal));DECAL_BIRTHS.add(r);
    }
    public static void serverConfirmation(dev.capsulearena.network.HitConfirmationSoundPayload p) {
        if(!active)return;var row=new JsonObject();row.add("payload",GSON.toJsonTree(p));row.addProperty("nanoTime",System.nanoTime());SERVER_CONFIRMATIONS.add(row);
    }
    public static void receivedConfirmation(dev.capsulearena.network.HitConfirmationSoundPayload p) {
        if(!active)return;receivedConfirmationSequence.put(p.ownerId(),p.sequence());
        var row=new JsonObject();row.add("payload",GSON.toJsonTree(p));row.addProperty("nanoTime",System.nanoTime());RECEIVED_CONFIRMATIONS.add(row);
    }
    /** Called on the actual Connection channel delivery thread, including a
     * bundle envelope. Never reads Minecraft world or touches game state. */
    public static void networkPacket(net.minecraft.network.protocol.Packet<?> packet,long arrivedAtNanos) {
        if(!active)return;
        if(packet instanceof net.minecraft.network.protocol.BundlePacket<?> bundle) {
            for(var child:bundle.subPackets())networkPacket(child,arrivedAtNanos);
        } else if(packet instanceof net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket custom
                &&custom.payload() instanceof dev.capsulearena.network.HitConfirmationSoundPayload p) {
            var row=new JsonObject();row.add("payload",GSON.toJsonTree(p));row.addProperty("nanoTime",arrivedAtNanos);
            row.addProperty("thread",Thread.currentThread().getName());NETWORK_CONFIRMATIONS.add(row);
        }
    }
    public static void receivedWord(HitWordPayload p) {
        if(!active) return; var row=new JsonObject(); row.add("payload",GSON.toJsonTree(p));
        row.addProperty("confirmationSequence",receivedConfirmationSequence.getOrDefault(p.ownerId(),0L));
        row.addProperty("nanoTime",System.nanoTime()); RECEIVED_WORDS.add(row);
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection) {
        if(!active||BIRTHS.isEmpty()||!frameFailure.isEmpty()) return;
        com.mojang.blaze3d.platform.NativeImage image=null;boolean transferred=false;
        try {
            var mc=Minecraft.getInstance();long started=System.nanoTime();
            image=net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget());long readback=System.nanoTime();
            // Freeze semantic/render metadata on this actual frame. The worker
            // never reads game state, only its exclusively owned image/row.
            var row=new JsonObject();var renderFinished=new CompletableFuture<Long>();
            row.addProperty("gameTick",mc.level.getGameTime());row.addProperty("nanoTime",System.nanoTime());
            row.addProperty("captureStartedNanos",started);row.addProperty("readbackFinishedNanos",readback);
            row.addProperty("observedContacts",CONTACTS.size());row.addProperty("receivedWords",RECEIVED_WORDS.size());
            row.add("actualWordDraws",GSON.toJsonTree(dev.capsulearena.client.hud.ArenaHitWordRenderer.lastDraws()));
            if(ArenaFunnelLifecycleClientTest.staticCase(scenario))row.add("actualDecalDraws",GSON.toJsonTree(dev.capsulearena.client.render.SourceTerrainDecalRuntime.lastDraws()));
            row.add("camera",GSON.toJsonTree(camera.getPosition()));row.add("view",GSON.toJsonTree(view.get(new float[16])));
            row.add("projection",GSON.toJsonTree(projection.get(new float[16])));
            row.addProperty("queuedAtNanos",System.nanoTime());
            transferred=true;
            boolean admitted=archive.submit(image,(long)image.getWidth()*image.getHeight()*image.format().components(),f->{
                row.addProperty("file",f.file());row.addProperty("sha256",f.sha256());
                row.addProperty("pngStartedNanos",f.pngStartedNanos());row.addProperty("pngFinishedNanos",f.pngFinishedNanos());
                row.addProperty("archiveStartedNanos",f.archiveStartedNanos());row.addProperty("archiveFinishedNanos",f.archiveFinishedNanos());
                row.addProperty("workerThread",f.workerThread());
                row.addProperty("renderCaptureFinishedNanos",renderFinished.join());
            });
            renderFinished.complete(System.nanoTime());
            if(!admitted)throw new IllegalStateException(archive.snapshot().failure());FRAMES.add(row);
        }catch(Exception e){frameFailure=e.toString();}
        finally{if(image!=null&&!transferred)image.close();}
    }
    /** Null until every image, ZIP and receipt has been sealed off-render. */
    public static Integer finish(int runnerFailures) {
        if(finishFuture!=null) {
            if(!finishFuture.isDone()||!archive.terminated())return null;
            try{return finishFuture.join();}catch(Exception error){CapsuleArena.LOGGER.error("actor archive drain failed",error);return 1;}
        }
        if(!active)return 0;
        stopObservation();finishFuture=archive.finish(()->seal(runnerFailures));return null;
    }
    private static int seal(int runnerFailures) {
        boolean staticCase=ArenaFunnelLifecycleClientTest.staticCase(scenario);
        String error=frameFailure;
        if(error.isEmpty()&&(COMPUTED.size()!=CONTACTS.size()||FRAMES.isEmpty()
                ||(!staticCase&&CONTACTS.isEmpty())||(staticCase&&SERVER_TRACES.isEmpty())))error="missing actual actor packet/HP/frame observations";
        if(error.isEmpty()&&staticCase&&(!CONTACTS.isEmpty()||!COMPUTED.isEmpty()||!SERVER_WORDS.isEmpty()||!RECEIVED_WORDS.isEmpty()
                ||!SERVER_CONFIRMATIONS.isEmpty()||!RECEIVED_CONFIRMATIONS.isEmpty()||!NETWORK_CONFIRMATIONS.isEmpty()||!CHANNELS.isEmpty()))
            error="static ray manufactured living damage/word/contact sound";
        var archiveState=archive.snapshot();
        if(error.isEmpty()&&(!archiveState.failure().isEmpty()||archiveState.pending()!=0||archiveState.pendingBytes()!=0
                ||archiveState.submitted()!=FRAMES.size()||archiveState.written()!=FRAMES.size()))error="actor archive drain failed: "+archiveState;
        // Original actor+FSM B2C remains the creator, independently of the
        // server's stolen-pilot HP/SP attribution. This is deliberately not
        // satisfied by a thief channel or by an OBS firing/hurt sound.
        if(error.isEmpty()&&CHANNELS.size()!=CONTACTS.size())error="actual creator confirmation channels missing/duplicated: "+CHANNELS.size()+"/"+CONTACTS.size();
        try {
            Files.createDirectories(output);var receipt=new JsonObject();receipt.addProperty("schemaVersion",1);
            receipt.addProperty("scenario",scenario);receipt.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("capturedAtUtc",Instant.now().toString());receipt.addProperty("passed",runnerFailures==0&&error.isEmpty());receipt.addProperty("error",error);
            receipt.addProperty("feedbackOrderVersion",1);
            receipt.addProperty("contactIdentityVersion",1);
            receipt.addProperty("shotIdentityVersion",1);
            receipt.add("serverTraces",GSON.toJsonTree(SERVER_TRACES));receipt.add("receivedTraces",GSON.toJsonTree(RECEIVED_TRACES));
            receipt.add("impactBirths",GSON.toJsonTree(IMPACT_BIRTHS));receipt.add("createdImpacts",GSON.toJsonTree(CREATED_IMPACTS));
            receipt.add("createdDecals",GSON.toJsonTree(DECAL_BIRTHS));
            receipt.addProperty("latencyObservationVersion",3);
            receipt.add("frameArchive",GSON.toJsonTree(archiveState));
            receipt.addProperty("frameEncoding","lossless-rgba8-sub-zlib-speed1");
            receipt.addProperty("frameArchivePendingLimit",8);receipt.addProperty("frameArchivePendingByteLimit",32L*1024*1024);
            receipt.addProperty("frameArchiveByteLimit",256L*1024*1024);
            receipt.add("births",GSON.toJsonTree(BIRTHS));receipt.add("computed",GSON.toJsonTree(COMPUTED));receipt.add("contacts",GSON.toJsonTree(CONTACTS));
            receipt.add("actual2dChannels",GSON.toJsonTree(CHANNELS));receipt.add("actualObsChannels",GSON.toJsonTree(OBS));
            receipt.add("serverWords",GSON.toJsonTree(SERVER_WORDS));receipt.add("receivedWords",GSON.toJsonTree(RECEIVED_WORDS));receipt.add("worldFrames",GSON.toJsonTree(FRAMES));
            receipt.add("serverConfirmations",GSON.toJsonTree(SERVER_CONFIRMATIONS));receipt.add("receivedConfirmations",GSON.toJsonTree(RECEIVED_CONFIRMATIONS));
            receipt.add("networkConfirmations",GSON.toJsonTree(NETWORK_CONFIRMATIONS));
            receipt.addProperty("scope","read-only natural actor packet/HP/feedback/actual OpenAL channel/world framebuffer; not native prediction, PCM, all-unit or connected-PvP parity");
            var path=output.resolve("receipt.json");Files.writeString(path,GSON.toJson(receipt)+"\n");
            var artifacts=new java.util.ArrayList<JsonObject>();for(var p:List.of(path,output.resolve("frames.zip")))if(Files.isRegularFile(p)){
                var a=new JsonObject();a.addProperty("path",root().relativize(p).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(p)));
                a.addProperty("kind",p.equals(path)?"natural-actor-packet-audio-trace":"natural-actor-world-frames");artifacts.add(a);}
            ARTIFACTS.put(scenario,List.copyOf(artifacts));
            CapsuleArena.LOGGER.info("[Arena actor packets] scenario={} packets={} actual2D={} frames={} error={}",scenario,CONTACTS.size(),CHANNELS.size(),FRAMES.size(),error);
        }catch(Exception e){CapsuleArena.LOGGER.error("actor packet evidence failed",e);return 1;}
        return error.isEmpty()?0:1;
    }
    public static List<JsonObject> artifacts(String id){return ARTIFACTS.getOrDefault(id,List.of());}
    public static JsonObject lastComputed(int actorId){return COMPUTED.stream()
            .filter(row -> row.getAsJsonObject("packet").get("actorId").getAsInt()==actorId).reduce((a,b)->b).orElse(null);}
    private static void stopObservation(){active=false;NeoForge.EVENT_BUS.unregister(BIRTH);NeoForge.EVENT_BUS.unregister(AUDIO);}
    public static void cleanup(){stopObservation();
        if(archive!=null&&!archive.snapshot().admissionClosed())finishFuture=archive.finish(()->0);}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}
