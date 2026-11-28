package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance;
import dev.capsulearena.combat.*;
import dev.capsulearena.entity.*;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.zip.*;

/** Actual local input -> literal Lua Multi -> two recipient scene/renderer/audio paths. */
public final class ArenaRangedMultiClientTest {
    public static final String SCENARIO="runtime_render_ranged_multi";
    private record Case(String unit,int slot,boolean pierce,boolean shield) {}
    private static final List<Case> CASES=List.of(new Case("10030",2,true,false),new Case("10101",1,false,false),new Case("10030",2,true,true));
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().create();
    private static int phase,stage,ticks,ownerId=-1,generation,failures;
    private static boolean done,recording,drawn,sawAction,seedReady;
    private static String renderFailure="";
    private static Path output;
    private static ZipOutputStream zip;
    private static long bytes;
    private static final List<JsonObject> BIRTHS=new CopyOnWriteArrayList<>(),AUDIO=new CopyOnWriteArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final List<JsonObject> SERVER_WORDS=new CopyOnWriteArrayList<>(),RECEIVED_WORDS=new ArrayList<>();
    private static final List<JsonObject> RECEIVER_PACKETS=new CopyOnWriteArrayList<>();
    private static JsonArray phases=new JsonArray(),frames=new JsonArray(),samples=new JsonArray();
    private static JsonObject baseline;
    private static CompletableFuture<JsonObject> pending;
    private static final Set<Integer> particles=new HashSet<>();
    private static final Consumer<EntityJoinLevelEvent> BIRTH=e->{
        if(!recording||done||e.getLevel().isClientSide()||!(e.getEntity() instanceof ArenaProjectileEntity p)
                ||!(p.getOwner() instanceof UnitEntity g)||g.getId()!=ownerId||!p.isSourceMultiFactory())return;
        var row=new JsonObject();row.addProperty("uuid",p.getUUID().toString());row.addProperty("id",p.getId());
        row.addProperty("factory",g.getSourceMultiFactoryCount());row.addProperty("message",g.getSourceRangedScriptInvocationCount());
        row.addProperty("member",p.getSourceAttackMember());row.addProperty("impactOnly",p.isImpactOnly());row.addProperty("target",p.getImpactTargetId());
        row.addProperty("weapon",p.getSourceWeaponId());row.addProperty("impactScale",p.getImpactScaleRaw());row.addProperty("moving",p.isMovingDelivery());
        row.add("shotKey",GSON.toJsonTree(p.getOrdinaryShotKey()));row.add("contactKey",GSON.toJsonTree(p.getOrdinaryContactKey()));
        row.add("start",GSON.toJsonTree(p.position()));row.add("end",GSON.toJsonTree(p.getBeamEnd()));
        row.add("request",GSON.toJsonTree(g.getSourceRangedScriptDispatchRequest()));row.addProperty("cameraSnapshot",g.sourceRangedScriptDispatchUsedCamera());BIRTHS.add(row);
    };
    private static final Consumer<PlaySoundSourceEvent> CHANNEL=e->{
        if(!recording||done)return;
        var row=new JsonObject();
        if(e.getSound() instanceof SourceHitConfirmationSoundInstance s&&s.sourceEvent().contact().ownerId()==ownerId) {
            row.addProperty("kind","confirmation");row.add("source",GSON.toJsonTree(s.sourceEvent()));
        }else if(e.getSound() instanceof SourceObsSoundInstance s&&s.sourceEvent()!=null) {
            var mc=Minecraft.getInstance();var entity=mc.level==null?null:mc.level.getEntity(s.sourceEvent().entityId());
            if(!(entity instanceof UnitEntity))return;
            row.addProperty("kind",s.sourceEvent().entityId()==ownerId?"owner":"victim");
            row.add("source",GSON.toJsonTree(s.sourceEvent()));row.add("channel",GSON.toJsonTree(s.channelStartObservation()));
            row.addProperty("playing",s.channelPlayingOnAudioThread());
        }else return;
        AUDIO.add(row);
    };
    public static void resetForBatch() {
        cleanup();phase=stage=ticks=failures=0;ownerId=-1;done=recording=drawn=sawAction=false;renderFailure="";
        phases=new JsonArray();frames=new JsonArray();samples=new JsonArray();BIRTHS.clear();AUDIO.clear();ARTIFACTS.clear();baseline=null;pending=null;zip=null;bytes=0;
        SERVER_WORDS.clear();RECEIVED_WORDS.clear();
        RECEIVER_PACKETS.clear();
        seedReady=false;
        output=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/multi-")+UUID.randomUUID());
        NeoForge.EVENT_BUS.addListener(BIRTH);NeoForge.EVENT_BUS.addListener(CHANNEL);
    }
    public static void cleanup(){recording=false;ArenaRuntimeTests.releasePrimaryAttack();NeoForge.EVENT_BUS.unregister(BIRTH);NeoForge.EVENT_BUS.unregister(CHANNEL);
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static void next(int value){stage=value;ticks=0;}
    private static UnitEntity owner(){var mc=Minecraft.getInstance();return mc.player!=null&&mc.player.getVehicle() instanceof UnitEntity g&&g.getTestFixtureGeneration()==generation?g:null;}
    private static List<UnitEntity> victims(UnitEntity g) {return g.level().getEntitiesOfClass(UnitEntity.class,g.getBoundingBox().inflate(80),v->v!=g).stream().sorted(Comparator.comparingDouble(v->v.distanceToSqr(g))).toList();}
    public static Integer tick() {
        if(done)return failures;var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.getSingleplayerServer()==null)return null;
        try {
            if(++ticks>400||!renderFailure.isEmpty())throw new IllegalStateException("Multi stage"+phase+":"+stage+" "+renderFailure);
            var c=CASES.get(phase);
            if(stage==0){
                var pixelOutput=output.resolve("phase-"+phase+"-impact");Files.createDirectories(pixelOutput);
                ArenaImpactClientChecks.reset("impact_multi_"+phase);ArenaImpactClientChecks.setOutput(pixelOutput);
                var wordOutput=output.resolve("phase-"+phase+"-words");Files.createDirectories(wordOutput);ArenaHitWordClientChecks.begin(wordOutput);
                var request=new BareMetalCombatFixturePayload(c.unit(),c.shield()?"source_multi_shield_pair":"source_multi_pair");generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;}
            var g=owner();if(g==null||!g.hasAppliedUnitDefinition())return null;ownerId=g.getId();
            if(stage==1) {
                if(ticks<20||victims(g).size()!=2)return null;
                mc.player.setYRot(0);mc.player.setXRot(0);g.setYRot(0);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(c.slot());next(2);return null;
            }
            var sample=poll(g,c.slot());if(sample==null)return null;
            if(stage==3) {
                if(sample.has("seeded"))seedReady=true;else samples.add(sample);
                if(!seedReady||frames.size()<2)return null;ArenaRuntimeTests.pressPrimaryAttack(c.slot());next(4);return null;
            }
            samples.add(sample);
            if(stage==2) {
                if(ticks<16||g.getWeaponSlot()!=c.slot()||!sample.get("state").getAsString().equals("IDLE")||!aim(g))return null;
                var nodes=MechVfx.getWeaponMembers(g,c.slot());if(nodes.isEmpty())return null;
                baseline=sample;recording=true;
                // A declared CRT seed is a test input, not a forced damage/
                // word helper. It gives opposite first two scalar selectors;
                // both remain actual production calls through the real RNG.
                var future=new CompletableFuture<JsonObject>();pending=future;int id=ownerId;
                mc.getSingleplayerServer().execute(()->{try{var sg=(UnitEntity)mc.getSingleplayerServer().overworld().getEntity(id);
                    require(sg.setSourceAttackRandomSeedForTest(1),"bounded source CRT input refused");var ack=new JsonObject();ack.addProperty("seeded",true);future.complete(ack);
                    // The old pair faced AWAY (direction class2), which owns
                    // Critical regardless of99C. Inspect ordinary HIT/Smash
                    // on a declared front-facing fixture, not by overriding
                    // the source direction classifier or word selector.
                    for(var target:victims(sg)){target.setYRot(180);target.yRotO=180;}
                }catch(Throwable e){future.completeExceptionally(e);}});next(3);return null;
            }
            sawAction|=sample.get("state").getAsString().equals("RANGE_ATTACK");
            if(!sawAction||!sample.get("state").getAsString().equals("IDLE")||ticks<65)return null;
            int factories=sample.get("factories").getAsInt();require(factories>0&&factories==sample.get("multiFactories").getAsInt(),"specialized actual Lua factories absent");
            require(sample.get("victimHits").getAsInt()==factories*(c.pierce()?2:1),"Multi actual two/one-target counts differ "+sample);
            require(sample.get("reports").getAsInt()-baseline.get("reports").getAsInt()==factories,"one list report per factory required");
            require(sample.get("confirmations").getAsInt()==0&&AUDIO.stream().noneMatch(r->r.get("kind").getAsString().equals("confirmation")),"Multi targetNULL must not invent C4B500 channels");
            var initial=baseline.getAsJsonArray("victims");var end=sample.getAsJsonArray("victims");
            require(end.get(0).getAsJsonObject().get("hp").getAsFloat()<initial.get(0).getAsJsonObject().get("hp").getAsFloat(),"near recipient damage absent");
            require(c.pierce()?end.get(1).getAsJsonObject().get("hp").getAsFloat()<initial.get(1).getAsJsonObject().get("hp").getAsFloat():
                    end.get(1).getAsJsonObject().get("hp").getAsFloat()==initial.get(1).getAsJsonObject().get("hp").getAsFloat(),"far damage must follow pierce flag");
            require(AUDIO.stream().anyMatch(r->r.get("kind").getAsString().equals("victim")),"victim actual OBS channel absent");
            require(SERVER_WORDS.size()==sample.get("victimHits").getAsInt()&&RECEIVED_WORDS.size()==SERVER_WORDS.size(),"each recipient has one owned word payload");
            for(var birth:BIRTHS){
                require(!birth.get("shotKey").isJsonNull(),"actual Multi factory release identity absent");
                boolean ownsContact=birth.get("impactOnly").getAsBoolean()||!c.pierce();
                var contact=birth.get("contactKey");
                require(ownsContact?!contact.isJsonNull():contact.isJsonNull(),"Multi endpoint/per-recipient impact ownership differs");
                if(ownsContact)require(RECEIVED_WORDS.stream().anyMatch(word->contact.equals(word.get("contactKey"))),
                        "actual Multi impact and word do not share a contact");
            }
            require(!c.pierce()||c.shield()||SERVER_WORDS.stream().map(r->r.get("gridId").getAsInt()).distinct().count()>1,
                    "opposite scalar recipients must not all borrow the last target's word");
            require(ArenaHitWordClientChecks.passed(),"owned words must contribute actual pixels through their complete native phase window");
            if(c.shield()) {
                var packets=sample.getAsJsonArray("lastPackets");require(packets.size()==2,"actual shield/next target packet list absent");
                var first=packets.get(0).getAsJsonObject();var second=packets.get(1).getAsJsonObject();
                require(first.get("guard").getAsBoolean()&&first.get("shieldType").getAsInt()==3&&first.get("shieldRate").getAsInt()==65,
                        "actual source shield flags differ");
                require(first.get("reportedRaw").getAsInt()==first.get("predictedRaw").getAsInt()*45/100
                        &&second.get("carryBefore").getAsLong()==first.get("reportedRaw").getAsLong(),"actual percentage/carry not consumed");
            }
            var wordPixels=ArenaHitWordClientChecks.frames();ArenaHitWordClientChecks.end();
            for(var value:wordPixels)for(String key:List.of("before","after")) {
                var a=value.getAsJsonObject().getAsJsonObject(key).deepCopy();a.addProperty("kind","multi-owned-word-framebuffer");ARTIFACTS.add(a);
            }
            var pixels=ArenaImpactClientChecks.finish();require(pixels.get("passed").getAsBoolean(),"natural Multi impact actual-emitter pixels absent "+pixels);
            for(var a:ArenaImpactClientChecks.artifacts()){var item=a.deepCopy();item.addProperty("kind","multi-actual-impact-framebuffer");ARTIFACTS.add(item);}
            var row=new JsonObject();row.add("case",GSON.toJsonTree(c));row.add("baseline",baseline);row.add("final",sample);
            row.add("births",GSON.toJsonTree(BIRTHS));row.add("audio",GSON.toJsonTree(AUDIO));row.add("samples",samples);row.add("worldFrames",frames);row.add("impactPixels",pixels);phases.add(row);
            row.add("serverWords",GSON.toJsonTree(SERVER_WORDS));row.add("receivedWords",GSON.toJsonTree(RECEIVED_WORDS));
            row.add("ownedWordPixels",wordPixels);
            row.add("receiverPackets",GSON.toJsonTree(RECEIVER_PACKETS));
            recording=false;ArenaRuntimeTests.releasePrimaryAttack();dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
            if(++phase==CASES.size())return finish();BIRTHS.clear();AUDIO.clear();SERVER_WORDS.clear();RECEIVED_WORDS.clear();RECEIVER_PACKETS.clear();frames=new JsonArray();samples=new JsonArray();baseline=null;pending=null;sawAction=seedReady=false;next(0);return null;
        }catch(Throwable e){failures++;renderFailure=e.toString();return finish();}
    }
    private static JsonObject poll(UnitEntity g,int slot) {
        if(pending!=null){if(!pending.isDone())return null;var value=pending.join();pending=null;return value;}
        pending=new CompletableFuture<>();var future=pending;int id=g.getId();var server=Minecraft.getInstance().getSingleplayerServer();
        server.execute(()->{try{var entity=(UnitEntity)server.overworld().getEntity(id);var row=new JsonObject();row.addProperty("state",entity.getAttackFSM().getCurrentState().name());
            row.addProperty("ammo",entity.getAttackFSM().getWeaponSlot(slot).getAmmoCurrent());row.addProperty("messages",entity.getSourceRangedScriptInvocationCount());
            row.addProperty("factories",entity.getSourceRangedScriptFactoryCount());row.addProperty("multiFactories",entity.getSourceMultiFactoryCount());row.addProperty("victimHits",entity.getSourceMultiVictimCount());
            row.addProperty("reports",entity.getSourceSpReportedPacketSequence());row.addProperty("confirmations",entity.getSourceHitConfirmationSoundSequence());row.addProperty("tick",entity.level().getGameTime());
            row.add("lastPackets",GSON.toJsonTree(entity.getSourceMultiLastPackets()));
            var targets=new JsonArray();for(var v:victims(entity)){var r=new JsonObject();r.addProperty("id",v.getId());r.addProperty("hp",v.getHealth());r.addProperty("reaction",v.getHitReactionSequence());r.addProperty("shield",v.getAttackFSM().getGuardSystem().getGuardHp());targets.add(r);}row.add("victims",targets);future.complete(row);
        }catch(Throwable e){future.completeExceptionally(e);}});return null;
    }
    private static boolean aim(UnitEntity g) {
        var mc=Minecraft.getInstance();var target=victims(g).getFirst();var profile=target.getUnitDefinition().getSourceMovementProfile();
        var sphere=SourceMeleeCollision.resolveTargetUnitSphere(target.position(),profile.unitScaleRaw25B(),profile.unitExtentRaw31E(),profile.unitCollisionCenterYRaw322());
        var camera=mc.gameRenderer.getMainCamera();var delta=sphere.center().subtract(camera.getPosition());var forward=new Vec3(camera.getLookVector());double along=delta.dot(forward);
        if(along>0&&delta.subtract(forward.scale(along)).length()<sphere.radiusBlocks()*.15)return true;
        double desired=-Math.toDegrees(Math.atan2(delta.y,Math.hypot(delta.x,delta.z)));var mouse=dev.capsulearena.client.camera.SourceMouseProfile.load();
        int dy=(int)Math.round(Math.toRadians(desired-camera.getXRot())*g.getSourceCameraInputScale()*(mouse.mouseSettingRaw208()*30+150)*.75);
        ((dev.capsulearena.client.camera.SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(0,dy,1.0/60);return false;
    }
    private static boolean active(){return recording&&!done&&SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    public static void observeServerWord(int owner,int target,SourceAttackFeedback feedback,int mode,boolean guard,float weak,int word) {
        if(!active()||owner!=ownerId)return;var row=new JsonObject();row.addProperty("target",target);row.addProperty("randomRaw",feedback.randomRaw());
        row.addProperty("scalar",feedback.appliedScalar());row.addProperty("mode",mode);row.addProperty("guard",guard);row.addProperty("weak",weak);row.addProperty("gridId",word);SERVER_WORDS.add(row);
    }
    public static void observeReceivedWord(dev.capsulearena.network.HitWordPayload payload) {
        if(active()&&payload.ownerId()==ownerId)RECEIVED_WORDS.add(GSON.toJsonTree(payload).getAsJsonObject());
    }
    public static void observeReceiverPacket(int owner,int target,SourceRangedMultiPacket.Delivery packet,float hpBefore,float hpAfter,
            float shieldBefore,float shieldAfter,int range) {
        if(!active()||owner!=ownerId)return;var row=new JsonObject();row.addProperty("target",target);row.add("packet",GSON.toJsonTree(packet));
        row.addProperty("hpBefore",hpBefore);row.addProperty("hpAfter",hpAfter);row.addProperty("shieldBefore",shieldBefore);row.addProperty("shieldAfter",shieldAfter);
        row.addProperty("range",range);RECEIVER_PACKETS.add(row);
    }
    public static void beforeWorldFrame(){if(active()){drawn=false;particles.clear();}}
    public static void observeDraw(UnitEntity g){if(active()&&g.getId()==ownerId)drawn=true;}
    public static void observeParticleDraw(dev.capsulearena.vfx.ArenaEffect effect){if(active())particles.add(effect.effectId);}
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection) {
        if(!active()||!drawn)return;var g=owner();if(g==null)return;
        try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            var png=image.asByteArray();bytes+=png.length;if(bytes>256L*1024*1024||frames.size()>400)throw new IllegalStateException("bounded Multi compressed capture");
            if(zip==null){Files.createDirectories(output);zip=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip"),StandardOpenOption.CREATE_NEW));zip.setLevel(0);}
            String name=String.format(Locale.ROOT,"phase-%02d-frame-%04d.png",phase,frames.size());zip.putNextEntry(new ZipEntry(name));zip.write(png);zip.closeEntry();
            var row=new JsonObject();row.addProperty("png",name);row.addProperty("sha256",sha(png));row.addProperty("width",image.getWidth());row.addProperty("height",image.getHeight());
            row.addProperty("tick",g.level().getGameTime());row.addProperty("state",g.getSyncedAttackFsmState().name());row.addProperty("animation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(ownerId)));
            row.addProperty("sourceFrame",UnitMeshRenderer.lastRenderedAnimationFrame(ownerId));row.add("view",GSON.toJsonTree(view.get(new float[16])));row.add("projection",GSON.toJsonTree(projection.get(new float[16])));
            row.add("nodes",GSON.toJsonTree(MechVfx.getWeaponMembers(g,CASES.get(phase).slot())));row.add("particles",GSON.toJsonTree(particles));
            row.add("actualWordDraws",GSON.toJsonTree(dev.capsulearena.client.hud.ArenaHitWordRenderer.lastDraws()));
            var rays=new JsonArray();for(var p:Minecraft.getInstance().level.getEntitiesOfClass(ArenaProjectileEntity.class,g.getBoundingBox().inflate(180),v->v.getOwner()==g&&v.isSourceMultiFactory())) {
                var r=new JsonObject();r.addProperty("uuid",p.getUUID().toString());r.addProperty("traceEffect",p.getClientMuzzleEffectId());r.addProperty("impactEffect",p.getClientImpactEffectId());r.addProperty("impactOnly",p.isImpactOnly());
                r.add("shotKey",GSON.toJsonTree(p.getOrdinaryShotKey()));r.add("contactKey",GSON.toJsonTree(p.getOrdinaryContactKey()));rays.add(r);
            }row.add("rays",rays);frames.add(row);
        }catch(Exception e){renderFailure=e.toString();}
    }
    private static String sha(byte[] bytes)throws Exception{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));}
    private static Integer finish() {
        done=true;cleanup();try{Files.createDirectories(output);if(zip!=null){zip.close();zip=null;artifact(output.resolve("frames.zip"),"multi-actual-window");}
            var row=new JsonObject();row.addProperty("scenario",SCENARIO);row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("passed",failures==0&&phase==CASES.size());
            row.addProperty("error",renderFailure);row.add("phases",phases);row.add("failureFrames",frames);row.add("failureSamples",samples);row.add("failureBirths",GSON.toJsonTree(BIRTHS));
            row.add("finalImpactPixels",ArenaImpactClientChecks.finish());
            row.add("failureServerWords",GSON.toJsonTree(SERVER_WORDS));row.add("failureReceivedWords",GSON.toJsonTree(RECEIVED_WORDS));row.add("failureAudio",GSON.toJsonTree(AUDIO));
            row.add("failureWordPixels",ArenaHitWordClientChecks.frames());ArenaHitWordClientChecks.end();
            row.add("failureReceiverPackets",GSON.toJsonTree(RECEIVER_PACKETS));
            Files.writeString(output.resolve("receipt.json"),GSON.toJson(row)+"\n",StandardOpenOption.CREATE_NEW);artifact(output.resolve("receipt.json"),"multi-actual-trace");
        }catch(Exception e){failures++;}return failures;
    }
    private static void artifact(Path file,String kind)throws Exception {var row=new JsonObject();row.addProperty("path",Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().relativize(file).toString().replace('\\','/'));
        row.addProperty("kind",kind);row.addProperty("sha256",sha(Files.readAllBytes(file)));ARTIFACTS.add(row);}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
}
