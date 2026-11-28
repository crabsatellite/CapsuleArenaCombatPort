package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.*;
import dev.capsulearena.entity.*;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Actual keys, renderer-owned poses, normal C2S, world factory births, contact
 * packets/channels and completed-world framebuffers. Never inject a pose,
 * damage, animation, projectile or renderer draw to make this case pass. */
public final class ArenaRangedLuaClientTest {
    public static final String MISSILES="runtime_render_ranged_lua_missiles",PRIMARY="runtime_render_ranged_lua_primary";
    public static final String CAMERA_LIMITS="runtime_render_ranged_lua_camera_limits";
    private record Case(String unit,int slot,int messages,int factories) {}
    private record Sample(long tick,AttackState state,int ammo,int messages,int factories,int combo,int reports,long confirmations,float victimHp) {}
    private static final Gson GSON=new GsonBuilder().setPrettyPrinting().create();
    private static List<Case> cases;
    private static final List<JsonObject> PHASES=new ArrayList<>(),ARTIFACTS=new CopyOnWriteArrayList<>(),FRAMES=new ArrayList<>(),SAMPLES=new ArrayList<>();
    private record Capture(com.mojang.blaze3d.platform.NativeImage image,Path file) implements AutoCloseable {
        public void close(){image.close();}
    }
    private static BoundedFrameArchive<Capture> archive;
    private static CompletableFuture<Integer> archiveDrain;
    private static final Map<String,List<JsonObject>> SAVED_ARTIFACTS=new HashMap<>();
    private static final List<JsonObject> BIRTHS=new CopyOnWriteArrayList<>(),CHANNELS=new CopyOnWriteArrayList<>();
    private static final Set<Integer> PARTICLES=new HashSet<>();
    private static volatile boolean recording,done;
    private static int phase,stage,ticks,generation,ownerId=-1,targetId=-1,initialAmmo,initialReports,failures;
    private static long inputTick;
    private static float initialHp;
    private static boolean drawn,sawAction;
    private static String scenario,renderFailure="";
    private static String failureToSeal="";
    private static Path output;
    private static CompletableFuture<Sample> pending;
    private static final Consumer<EntityJoinLevelEvent> BIRTH=event->{
        if(!recording||done||event.getLevel().isClientSide()||!(event.getEntity() instanceof ArenaProjectileEntity p)
                ||!(p.getOwner() instanceof UnitEntity g)||g.getId()!=ownerId)return;
        var row=new JsonObject();row.addProperty("uuid",p.getUUID().toString());row.addProperty("tick",g.level().getGameTime());
        row.addProperty("member",p.getSourceAttackMember());row.addProperty("visualOnly",p.isSourceVisualOnly());
        row.addProperty("message",g.getSourceRangedScriptInvocationCount());row.addProperty("combo",g.getSourceRangedScriptCombo());
        row.add("scriptRequest",GSON.toJsonTree(g.getSourceRangedScriptDispatchRequest()));
        row.addProperty("actualCameraSnapshot",g.sourceRangedScriptDispatchUsedCamera());
        row.add("cameraSnapshot",GSON.toJsonTree(g.getRangedScriptCameraSnapshot()));
        row.addProperty("moving",p.isMovingDelivery());
        row.add("start",GSON.toJsonTree(p.isMovingDelivery()?p.position():p.getSourceTraceStart()));
        row.add("velocity",GSON.toJsonTree(p.getDeltaMovement()));
        if(!p.isMovingDelivery())row.add("end",GSON.toJsonTree(p.getSourceTraceEnd()));
        row.add("ownerPosition",GSON.toJsonTree(g.position()));
        row.add("networkPose",GSON.toJsonTree(g.getSourceWeaponMemberSnapshot(cases.get(phase).slot(),p.getSourceAttackMember(),8)));
        BIRTHS.add(row);
    };
    private static final Consumer<PlaySoundSourceEvent> AUDIO=event->{
        if(!recording||done)return;var row=new JsonObject();
        if(event.getSound() instanceof SourceObsSoundInstance s && s.sourceEvent()!=null
                && (s.sourceEvent().entityId()==ownerId||s.sourceEvent().entityId()==targetId)) {
            row.addProperty("kind",s.sourceEvent().producer());row.add("sourceEvent",GSON.toJsonTree(s.sourceEvent()));
            row.add("start",GSON.toJsonTree(s.channelStartObservation()));row.addProperty("playing",s.channelPlayingOnAudioThread());
        } else if(event.getSound() instanceof SourceHitConfirmationSoundInstance s && s.sourceEvent().contact().ownerId()==ownerId) {
            row.addProperty("kind","confirmation");row.add("sourceEvent",GSON.toJsonTree(s.sourceEvent()));
            row.add("start",GSON.toJsonTree(s.channelStartObservation()));row.addProperty("playing",s.channelPlayingOnAudioThread());
            row.addProperty("handle",s.handle());row.addProperty("slot",s.sampleSlotIndex());
        } else return;
        row.addProperty("observedNanos",System.nanoTime());CHANNELS.add(row);
    };
    private ArenaRangedLuaClientTest() {}
    public static boolean handles(String name){return MISSILES.equals(name)||PRIMARY.equals(name)||CAMERA_LIMITS.equals(name);}
    public static List<JsonObject> artifacts(String id){return SAVED_ARTIFACTS.getOrDefault(id,List.of());}
    public static void resetForScenario(String name){
        cleanup();scenario=name;cases=CAMERA_LIMITS.equals(name)?List.of(new Case("10007",2,1,2),new Case("10007",2,1,2)):
                MISSILES.equals(name)?List.of(new Case("10006",1,2,2),new Case("10007",2,1,2))
                :List.of(new Case("11012",1,3,3));
        if(MISSILES.equals(name))SAVED_ARTIFACTS.clear();
        PHASES.clear();ARTIFACTS.clear();BIRTHS.clear();CHANNELS.clear();FRAMES.clear();SAMPLES.clear();PARTICLES.clear();
        recording=done=drawn=sawAction=false;phase=stage=ticks=failures=0;ownerId=targetId=-1;pending=null;renderFailure="";failureToSeal="";
        if(archive!=null&&!archive.terminated())throw new IllegalStateException("previous Lua frame worker not drained");
        archive=null;archiveDrain=null;
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/ranged-lua-")+UUID.randomUUID()+".json");
        NeoForge.EVENT_BUS.addListener(BIRTH);NeoForge.EVENT_BUS.addListener(AUDIO);
    }
    public static void cleanup(){recording=false;ArenaRuntimeTests.releasePrimaryAttack();NeoForge.EVENT_BUS.unregister(BIRTH);NeoForge.EVENT_BUS.unregister(AUDIO);
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();}
    private static void next(int value){stage=value;ticks=0;}
    private static UnitEntity owner(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g&&g.getTestFixtureGeneration()==generation?g:null;}
    public static Integer tick(){
        if(done){
            if(!failureToSeal.isEmpty()){
                Integer drained=drainFrames();if(drained==null)return null;
                save(false,failureToSeal);failureToSeal="";
            }
            return failures;
        }
        try {
            if(!renderFailure.isBlank())throw new IllegalStateException(renderFailure);
            if(++ticks>420)throw new IllegalStateException("ranged Lua client timeout phase="+phase+" stage="+stage);
            var c=cases.get(phase);
            if(stage==0){var request=new BareMetalCombatFixturePayload(c.unit(),"beam_rifle");generation=request.generation();
                PacketDistributor.sendToServer(request);next(1);return null;}
            var g=owner();if(g==null||!g.hasAppliedUnitDefinition())return null;ownerId=g.getId();
            if(stage==1){
                if(ticks<16||!c.unit().equals(UnitMeshRenderer.lastResolvedBodyUnit(ownerId)))return null;
                var mc=Minecraft.getInstance();var targets=mc.level.getEntitiesOfClass(UnitEntity.class,g.getBoundingBox().inflate(90),v->v!=g);
                require(targets.size()==1,"actual fixture target count");targetId=targets.getFirst().getId();
                mc.player.setYRot(0);mc.player.setXRot(0);g.setYRot(0);g.setXRot(0);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(c.slot());next(2);return null;
            }
            var sample=poll(g,c.slot());if(sample==null)return null;
            var row=new JsonObject();row.add("server",GSON.toJsonTree(sample));SAMPLES.add(row);
            if(stage==2){
                if(ticks<16||g.getWeaponSlot()!=c.slot()||sample.state()!=AttackState.IDLE||!aim(g))return null;
                var expected=g.getUnitDefinition().getSourceWeaponSampleNodesForSlot(c.slot());var nodes=MechVfx.getWeaponMembers(g,c.slot());
                require(!nodes.isEmpty()&&nodes.stream().allMatch(n->expected.get(n.memberIndex()).equals(n.nodeName())),"actual script query bank absent/wrong");
                initialAmmo=sample.ammo();initialReports=sample.reports();initialHp=sample.victimHp();inputTick=sample.tick();
                var folder=output.getParent().resolve(output.getFileName().toString().replace(".json",""));
                archive=new BoundedFrameArchive<>(folder.resolve("phase-"+phase+".zip"),capture->{
                    var image=capture.image();var bytes=LosslessFastPng.encodeRgba(image.getWidth(),image.getHeight(),image.getPixelsRGBA());
                    Files.createDirectories(capture.file().getParent());Files.write(capture.file(),bytes);return bytes;
                },1500,8,32L*1024*1024,256L*1024*1024);archiveDrain=null;
                recording=true;ArenaRuntimeTests.pressPrimaryAttack(c.slot());next(3);return null;
            }
            sawAction|=sample.state()==AttackState.RANGE_ATTACK;
            if(!sawAction||sample.state()!=AttackState.IDLE||sample.tick()-inputTick<60)return null;
            require(sample.messages()==c.messages()&&sample.factories()==c.factories()&&BIRTHS.size()==c.factories(),"actual Lua invocation/factory counts "+sample);
            int minimumAmmo=SAMPLES.stream().mapToInt(s->s.getAsJsonObject("server").get("ammo").getAsInt()).min().orElseThrow();
            // The60-tick flight/contact window legitimately includes automatic
            // source reload. Observe the actual debit minimum, not final ammo.
            require(initialAmmo-minimumAmmo==c.messages(),"source message cost became factory cost");
            if(CAMERA_LIMITS.equals(scenario)){
                require(sample.reports()==initialReports&&sample.victimHp()==initialHp&&sample.confirmations()==0,"camera-limit miss invented living damage/feedback "+sample);
            }else{
                require(sample.reports()-initialReports==c.factories()&&sample.victimHp()<initialHp,"actual scripted contacts missing/duplicated "+sample);
                require(sample.confirmations()==c.factories(),"actual local hit confirmation count differs");
            }
            var wanted=new ArrayList<Integer>();for(int i=0;i<c.factories();i++)wanted.add(i);
            require(BIRTHS.stream().map(b->b.get("member").getAsInt()).sorted().toList().equals(wanted),"script branch exact members differ");
            for(var birth:BIRTHS){
                require(!birth.get("visualOnly").getAsBoolean(),"Lua primary/missile became a secondary visual");
                require(birth.get("actualCameraSnapshot").getAsBoolean()&&birth.get("scriptRequest").isJsonObject(),"source factory used a no-camera compatibility scene");
                require(birth.get("networkPose").isJsonObject(),"actual factory did not receive its own exact renderer/network pose");
                var pose=birth.getAsJsonObject("networkPose");var origin=birth.getAsJsonObject("ownerPosition");var start=birth.getAsJsonObject("start");
                for(String axis:List.of("x","y","z"))require(Math.abs(start.get(axis).getAsDouble()-origin.get(axis).getAsDouble()-pose.get(axis).getAsDouble())<1e-4,"birth ignored exact script node "+axis);
            }
            require(FRAMES.size()>=12,"real completed-world frames absent");
            require(CHANNELS.stream().filter(ch->ch.get("kind").getAsString().equals("confirmation")).count()==(CAMERA_LIMITS.equals(scenario)?0:c.factories()),"actual confirmation channels absent/duplicated");
            if(archiveDrain==null){recording=false;archiveDrain=archive.finish(()->0);return null;}
            if(!archiveDrain.isDone()||!archive.terminated())return null;
            archiveDrain.join();var stored=archive.snapshot();
            require(stored.failure().isEmpty()&&stored.pending()==0&&stored.pendingBytes()==0&&stored.submitted()==FRAMES.size()&&stored.written()==FRAMES.size(),"Lua lossless frame archive did not drain "+stored);
            var result=new JsonObject();result.add("case",GSON.toJsonTree(c));result.addProperty("inputTick",inputTick);
            result.addProperty("initialAmmo",initialAmmo);result.addProperty("initialReports",initialReports);result.addProperty("initialHp",initialHp);
            if(CAMERA_LIMITS.equals(scenario))result.addProperty("inputPitchLimit",phase==0?
                    dev.capsulearena.client.camera.SourceCameraInputKernel.PITCH_MIN:dev.capsulearena.client.camera.SourceCameraInputKernel.PITCH_MAX);
            result.add("frameArchive",GSON.toJsonTree(stored));
            result.add("births",GSON.toJsonTree(BIRTHS));result.add("samples",GSON.toJsonTree(SAMPLES));result.add("worldFrames",GSON.toJsonTree(FRAMES));result.add("actualChannels",GSON.toJsonTree(CHANNELS));PHASES.add(result);
            recording=false;ArenaRuntimeTests.releasePrimaryAttack();dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
            if(++phase<cases.size()){BIRTHS.clear();CHANNELS.clear();FRAMES.clear();SAMPLES.clear();sawAction=false;pending=null;next(0);return null;}
            save(true,"");cleanup();done=true;return 0;
        }catch(Throwable error){failures++;failureToSeal=error.toString();cleanup();done=true;return null;}
    }
    private static Sample poll(UnitEntity g,int slot){
        if(pending!=null){if(!pending.isDone())return null;var value=pending.join();pending=null;return value;}
        pending=new CompletableFuture<>();var future=pending;UUID uuid=g.getUUID();int victim=targetId;var server=Minecraft.getInstance().getSingleplayerServer();
        server.execute(()->{try{var entity=(UnitEntity)server.overworld().getEntity(uuid);var target=(UnitEntity)server.overworld().getEntity(victim);var attack=entity.getAttackFSM();
            future.complete(new Sample(entity.level().getGameTime(),attack.getCurrentState(),attack.getWeaponSlot(slot).getAmmoCurrent(),
                    entity.getSourceRangedScriptInvocationCount(),entity.getSourceRangedScriptFactoryCount(),entity.getSourceRangedScriptCombo(),entity.getSourceSpReportedPacketSequence(),
                    entity.getSourceHitConfirmationSoundSequence(),target.getHealth()));}catch(Throwable e){future.completeExceptionally(e);}});return null;
    }
    private static boolean aim(UnitEntity g){
        var mc=Minecraft.getInstance();if(!(mc.level.getEntity(targetId) instanceof UnitEntity target))return false;
        if(CAMERA_LIMITS.equals(scenario)){
            float limit=phase==0?dev.capsulearena.client.camera.SourceCameraInputKernel.PITCH_MIN:dev.capsulearena.client.camera.SourceCameraInputKernel.PITCH_MAX;
            if(dev.capsulearena.client.camera.ArenaMouseInputController.ownsOrientation(g)
                    &&Float.floatToIntBits(dev.capsulearena.client.camera.ArenaMouseInputController.pitch())==Float.floatToIntBits(limit))return true;
            ((dev.capsulearena.client.camera.SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(0,phase==0?-4096:4096,1.0/60);
            return false; // Original input limits; never force an unreachable +/-90 camera.
        }
        var p=target.getUnitDefinition().getSourceMovementProfile();var sphere=SourceMeleeCollision.resolveTargetUnitSphere(target.position(),p.unitScaleRaw25B(),p.unitExtentRaw31E(),p.unitCollisionCenterYRaw322());
        var camera=mc.gameRenderer.getMainCamera();var delta=sphere.center().subtract(camera.getPosition());var forward=new Vec3(camera.getLookVector());double along=delta.dot(forward);
        if(along>0&&delta.subtract(forward.scale(along)).length()<sphere.radiusBlocks()*.2)return true;
        double desired=-Math.toDegrees(Math.atan2(delta.y,Math.hypot(delta.x,delta.z)));var mouse=dev.capsulearena.client.camera.SourceMouseProfile.load();
        int dy=(int)Math.round(Math.toRadians(desired-camera.getXRot())*g.getSourceCameraInputScale()*(mouse.mouseSettingRaw208()*30+150)*.75);
        ((dev.capsulearena.client.camera.SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(0,dy,1.0/60);return false;
    }
    private static boolean active(){return recording&&!done&&handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    public static void beforeWorldFrame(){if(active()){drawn=false;PARTICLES.clear();}}
    public static void observeDraw(UnitEntity g){if(active()&&g.getId()==ownerId)drawn=true;}
    public static void observeParticleDraw(dev.capsulearena.vfx.ArenaEffect effect){if(active())PARTICLES.add(effect.effectId);}
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(!active()||!drawn)return;var g=owner();if(g==null)return;
        com.mojang.blaze3d.platform.NativeImage image=null;boolean transferred=false;
        try{
            image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
            var dir=output.getParent().resolve(output.getFileName().toString().replace(".json",""));
            var file=dir.resolve(String.format(Locale.ROOT,"phase-%02d-frame-%04d.png",phase,FRAMES.size()));
            var row=new JsonObject();row.addProperty("frame",FRAMES.size());row.addProperty("tick",g.level().getGameTime());row.addProperty("body",UnitMeshRenderer.lastResolvedBodyUnit(ownerId));
            row.addProperty("sourceFrame",UnitMeshRenderer.lastRenderedAnimationFrame(ownerId));row.add("rendererNodes",GSON.toJsonTree(MechVfx.getWeaponMembers(g,cases.get(phase).slot())));
            row.add("camera",GSON.toJsonTree(camera.getPosition()));row.add("particles",GSON.toJsonTree(PARTICLES));
            row.addProperty("sourceInputPitch",dev.capsulearena.client.camera.ArenaMouseInputController.pitch());
            row.add("cameraForward",GSON.toJsonTree(new Vec3(camera.getLookVector())));
            row.add("cameraRight",GSON.toJsonTree(new Vec3(new org.joml.Vector3f(1,0,0).rotate(camera.rotation()))));
            row.add("cameraUp",GSON.toJsonTree(new Vec3(new org.joml.Vector3f(0,1,0).rotate(camera.rotation()))));
            var rays=new JsonArray();for(var projectile:Minecraft.getInstance().level.getEntitiesOfClass(ArenaProjectileEntity.class,g.getBoundingBox().inflate(180),p->p.getOwner()==g)){
                var ray=new JsonObject();ray.addProperty("uuid",projectile.getUUID().toString());ray.addProperty("member",projectile.getSourceAttackMember());
                ray.addProperty("muzzleEffect",projectile.getClientMuzzleEffectId());ray.addProperty("impactEffect",projectile.getClientImpactEffectId());rays.add(ray);}
            row.add("clientRays",rays);row.add("view",GSON.toJsonTree(view.get(new float[16])));row.add("projection",GSON.toJsonTree(projection.get(new float[16])));
            row.addProperty("framebuffer",root().relativize(file).toString().replace('\\','/'));
            transferred=true;
            boolean admitted=archive.submit(new Capture(image,file),(long)image.getWidth()*image.getHeight()*image.format().components(),f->{
                row.addProperty("framebufferSha256",f.sha256());row.addProperty("archiveFile",f.file());row.addProperty("workerThread",f.workerThread());
                row.addProperty("pngStartedNanos",f.pngStartedNanos());row.addProperty("pngFinishedNanos",f.pngFinishedNanos());
                var a=new JsonObject();a.addProperty("kind","ranged-lua-completed-world-frame");a.addProperty("path",root().relativize(file).toString().replace('\\','/'));a.addProperty("sha256",f.sha256());ARTIFACTS.add(a);
            });
            if(!admitted)throw new IllegalStateException(archive.snapshot().failure());FRAMES.add(row);
        }catch(Exception e){renderFailure=e.toString();}
        finally{if(image!=null&&!transferred)image.close();}
    }
    /** Also drains failure windows before owned reset/next case. Never joins on render. */
    public static Integer drainFrames(){
        if(archive==null)return 0;
        if(archiveDrain==null){recording=false;archiveDrain=archive.finish(()->0);}
        if(!archiveDrain.isDone()||!archive.terminated())return null;
        try{archiveDrain.join();return archive.snapshot().failure().isEmpty()?0:1;}catch(Exception error){return 1;}
    }
    private static void save(boolean passed,String error){
        try{var row=new JsonObject();row.addProperty("scenario",scenario);row.addProperty("passed",passed);row.addProperty("error",error);
            row.addProperty("capturedAtUtc",Instant.now().toString());row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            row.addProperty("initialAmmo",initialAmmo);row.addProperty("inputTick",inputTick);row.addProperty("currentPhase",phase);
            row.add("phases",GSON.toJsonTree(PHASES));row.add("failureBirths",GSON.toJsonTree(BIRTHS));row.add("failureSamples",GSON.toJsonTree(SAMPLES));row.add("failureFrames",GSON.toJsonTree(FRAMES));
            row.add("failureChannels",GSON.toJsonTree(CHANNELS));row.addProperty("scope","actual ordinary Lua/key/network/pose/factory/contact/channel/world-frame representatives; specialized factories/scoped/NPC/native scene and all-unit pixels remain open");
            Files.createDirectories(output.getParent());Files.writeString(output,GSON.toJson(row)+"\n");artifact(output,"ranged-lua-natural-client-trace");
            SAVED_ARTIFACTS.put(scenario,List.copyOf(ARTIFACTS));
        }catch(Exception e){throw new IllegalStateException("ranged Lua evidence persistence",e);}
    }
    private static void artifact(Path file,String kind)throws Exception{var row=new JsonObject();row.addProperty("kind",kind);
        row.addProperty("path",root().relativize(file).toString().replace('\\','/'));row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))));ARTIFACTS.add(row);}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    private static Path root(){return Path.of(System.getProperty("capsulearena.tests.projectRoot",".")).toAbsolutePath();}
}
