package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceFangSteering;
import dev.capsulearena.combat.SourceFangActorProfile;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.Path;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.HashMap;
import java.util.UUID;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.util.concurrent.CompletableFuture;

/** One source action's complete actor group and independent scene-basis window. */
public final class ArenaFangLifecycleClientTest {
    public static final String FIVE="runtime_input_fang_lifecycle_five";
    public static final String THREE="runtime_input_fang_lifecycle_three";
    private static final java.util.Map<String,List<JsonObject>> ARTIFACTS=new HashMap<>();
    private static String scenario,unit;
    private static int weapon,stage,ticks,failures,generation,targetId,actorId,ammoBefore,minimumAmmo,aimTicks;
    private static int modelDraws,actionDraws,soundBefore,activeSounds,primarySounds,heldRollDraws;
    private static boolean lockRequested;
    private static final JsonArray AUDIO_ROWS=new JsonArray();
    private static boolean done,clientDamageSeen;
    private static SourceFangActorProfile profile;
    private static SourceMouseProfile mouse;
    private static JsonArray rows;
    private static Path output;
    private static CompletableFuture<Sample> pending;
    private static volatile ArenaProjectileEntity serverActor;
    private static final List<ArenaProjectileEntity> SERVER_ACTORS=new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final java.util.Map<Integer,String> BIRTH_NODES=new java.util.concurrent.ConcurrentHashMap<>();
    private static JsonArray worldFrames;
    private static BoundedFrameArchive<com.mojang.blaze3d.platform.NativeImage> frameArchive;
    private static CompletableFuture<Integer> archiveFinish;
    private static long lastCapturedTick;
    private static int finalSoundSequenceDelta;
    private static String frameFailure;
    private static final java.util.function.Consumer<net.neoforged.neoforge.event.entity.EntityJoinLevelEvent> BIRTH=event->{
        if(done||!handles(scenario)||event.getLevel().isClientSide()
                ||!(event.getEntity() instanceof ArenaProjectileEntity a)||a.isImpactOnly()||a.getSourceWeaponId()!=weapon
                ||!(a.getOwner() instanceof UnitEntity owner)||owner.getTestFixtureGeneration()!=generation)return;
        var request=owner.getSourceRangedScriptDispatchRequest();
        if(request==null||!request.api().equals("CreateFang"))return;
        BIRTH_NODES.put(a.getId(),request.node());SERVER_ACTORS.add(a);
    };
    private static final java.util.Queue<net.minecraft.client.resources.sounds.SoundInstance> SOUNDS=new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> AUDIO=event->{
        if(!done&&handles(scenario)&&event.getSound().getLocation().getNamespace().equals(ContentIdentity.namespace())) {
            SOUNDS.add(event.getSound());
            if(event.getSound() instanceof dev.capsulearena.client.audio.SourceObsSoundInstance obs && obs.sourceEvent()!=null) {
                var owner=current();var source=obs.sourceEvent();
                if(owner!=null && source.entityId()==owner.getId() && source.action().startsWith("atk")) {
                    primarySounds++;var row=new JsonObject();row.addProperty("sound",event.getSound().getLocation().toString());
                    row.add("sourceEvent",new GsonBuilder().create().toJsonTree(source));synchronized(AUDIO_ROWS){AUDIO_ROWS.add(row);}
                }
            }
        }
    };
    private ArenaFangLifecycleClientTest() {}
    public static boolean handles(String s){return FIVE.equals(s)||THREE.equals(s);}
    public static List<JsonObject> artifacts(String s){return ARTIFACTS.getOrDefault(s,List.of());}
    public static void resetForScenario(String s){
        if(frameArchive!=null&&!frameArchive.terminated())throw new IllegalStateException("previous Fang archive has not drained");
        if(!handles(s))throw new IllegalArgumentException(s);scenario=s;unit=FIVE.equals(s)?"14026":"22093";
        weapon=FIVE.equals(s)?42957:45419;profile=SourceFangActorProfile.forWeapon(weapon);
        stage=ticks=failures=modelDraws=actionDraws=activeSounds=aimTicks=primarySounds=heldRollDraws=0;
        targetId=actorId=-1;done=clientDamageSeen=false;pending=null;serverActor=null;rows=new JsonArray();SOUNDS.clear();ARTIFACTS.remove(s);
        lockRequested=false; synchronized(AUDIO_ROWS){while(!AUDIO_ROWS.isEmpty())AUDIO_ROWS.remove(0);}
        SERVER_ACTORS.clear();BIRTH_NODES.clear();worldFrames=new JsonArray();archiveFinish=null;frameFailure="";
        lastCapturedTick=Long.MIN_VALUE;
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/fang-lifecycle-")+UUID.randomUUID());mouse=SourceMouseProfile.load();
        frameArchive=new BoundedFrameArchive<>(output.resolve("frames.zip"),image->LosslessFastPng.encodeRgba(image.getWidth(),image.getHeight(),image.getPixelsRGBA()),
                1800,24,32L*1024*1024,256L*1024*1024);
        ArenaMouseInputController.beginDeterministicTest(mouse);net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(AUDIO);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(BIRTH);
    }
    public static Integer tick(){
        if(done){
            if(archiveFinish==null||!archiveFinish.isDone()||!frameArchive.terminated())return null;
            try{return archiveFinish.join();}catch(Exception e){CapsuleArena.LOGGER.error("Fang archive seal failed",e);return failures+1;}
        }
        var mc=Minecraft.getInstance();
        try {
            if(++ticks>700)throw new IllegalStateException("fang complete lifecycle timeout stage="+stage);
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            var owner=current();
            if(stage==0){var request=new BareMetalCombatFixturePayload(unit,"fang_lifecycle");generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;}
            if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(stage==1){
                var targets=mc.level.getEntitiesOfClass(UnitEntity.class,owner.getBoundingBox().inflate(60),g->g!=owner&&g.isAlive()&&g.hasAppliedUnitDefinition());
                if(targets.size()!=1||targets.getFirst().getHealth()!=480)return null;targetId=targets.getFirst().getId();
                ArenaKeyboardFixture.tapSlot(2);next(2);return null;
            }
            if(stage==2){
                if(owner.getWeaponSlot()!=2||owner.getSyncedAttackFsmState()!=AttackState.IDLE||ticks<15)return null;
                if(owner.getAttackFSM().getWeaponSlot(2).getSourceWeaponId()!=weapon)throw new IllegalStateException("Fang source weapon mismatch");
                var camera=mc.gameRenderer.getMainCamera();var target=(UnitEntity)mc.level.getEntity(targetId);
                Vec3 delta=target.getSourceCombatOrigin().subtract(camera.getPosition());
                float yaw=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z)),pitch=(float)-Math.toDegrees(Math.atan2(delta.y,delta.horizontalDistance()));
                float ye=Mth.wrapDegrees(yaw-camera.getYRot()),pe=pitch-camera.getXRot();
                double denominator=owner.getSourceCameraInputScale()*(mouse.mouseSettingRaw208()*30+150);
                int dx=(int)Math.round(Math.toRadians(ye)*denominator*.75),dy=(int)Math.round(Math.toRadians(pe)*denominator*.75);
                ((SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(dx,mouse.invertMouseY()?-dy:dy,1.0/60);
                aimTicks=Math.abs(ye)<.5&&Math.abs(pe)<.5?aimTicks+1:0;if(aimTicks<3)return null;
                // Native097A copies the selected FSM+200 handle. A reticle
                // ray alone is not the explicit MC selected-target input.
                // Use the regular held-lock input to select the native target.
                if(owner.getLockedTargetId()!=targetId){
                    if(!lockRequested){mc.options.keyUse.setDown(true);lockRequested=true;}
                    return null;
                }
                ammoBefore=minimumAmmo=owner.getSyncedWeaponHudAmmoCurrent(2);soundBefore=owner.getWeaponSoundSequence();
                ArenaRuntimeTests.pressPrimaryAttack(2);next(3);return null;
            }
            if(stage==3||stage==4){
                var draw=UnitMeshRenderer.lastActionDraw(owner);if(draw!=null&&draw.state()==AttackState.RANGE_ATTACK)actionDraws++;
                minimumAmmo=Math.min(minimumAmmo,owner.getSyncedWeaponHudAmmoCurrent(2));
                var actors=mc.level.getEntitiesOfClass(ArenaProjectileEntity.class,owner.getBoundingBox().inflate(100),a->a.getOwner()==owner&&!a.isImpactOnly()&&a.getSourceWeaponId()==weapon);
                if(stage==3&&!actors.isEmpty()) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    actorId=actors.stream().mapToInt(ArenaProjectileEntity::getId).min().orElseThrow();next(4);
                }
                if(stage==3)return null;
                // The release messages for one volley span multiple ticks.
                if(SERVER_ACTORS.size()==expectedActors())mc.options.keyUse.setDown(false);
                var actor=mc.level.getEntity(actorId) instanceof ArenaProjectileEntity a?a:null;
                if(actor!=null) {
                    modelDraws=Math.max(modelDraws,(int)actor.getClientSourceModelDrawCount());
                    if(actor.getClientSourceModelDrawCount()>0&&actor.isSourceFangHoldingPosition()&&actor.getSourceFangRollRadians()>0)heldRollDraws++;
                    if(actor.isReturning()||!actor.getProjectileModelPath().equals(profile.modelPath()))throw new IllegalStateException("source Fang model/FSM identity lost");
                }
                var target=mc.level.getEntity(targetId) instanceof UnitEntity g?g:null;clientDamageSeen|=target!=null&&target.getHealth()<480;
                var s=poll();if(s==null)return null;
                var r=new JsonObject();r.addProperty("tick",s.tick());r.addProperty("actorTick",s.actorTick());r.addProperty("state",s.state().name());
                r.addProperty("attacks",s.attacks());r.addProperty("contacts",s.contacts());r.addProperty("removed",s.removed());r.addProperty("ownerActive",s.ownerActive());
                r.addProperty("hp",s.hp());r.addProperty("hitWeapon",s.hitWeapon());r.addProperty("visited",s.visited());r.addProperty("hold",s.hold());r.addProperty("roll",s.roll());
                r.addProperty("turnRemaining",s.turnRemaining());r.addProperty("delayPrimary",s.delayPrimary());r.addProperty("delaySecondary",s.delaySecondary());
                r.addProperty("waypointIndex",s.waypointIndex());r.add("position",new GsonBuilder().create().toJsonTree(s.position()));r.add("actors",s.actors());rows.add(r);
                if(s.attacks()>profile.attackLimit()+1)throw new IllegalStateException("Fang exceeded strict native attack limit");
                if(s.removed()&&actor==null&&s.ownerActive()==0&&owner.getSyncedAttackFsmState()==AttackState.IDLE) {
                    // The async server terminal may arrive before the final
                    // completed-world render fence. Keep the unchanged 60-frame
                    // gate and capture the natural empty/word tail; never extend
                    // actor/effect lifetime or fail solely on delivery order.
                    if(worldFrames.size()<60)return null;
                    int mask=0;for(var state:List.of(SourceFangSteering.State.FIRST,SourceFangSteering.State.DELAY,SourceFangSteering.State.TURN,SourceFangSteering.State.FORWARD,SourceFangSteering.State.FIND))mask|=1<<state.sourceIndex();
                    if(s.attacks()!=profile.attackLimit()+1||(s.visited()&mask)!=mask||!clientDamageSeen||!(s.hp()>0&&s.hp()<480)||s.hitWeapon()!=weapon
                            ||modelDraws<1||actionDraws<1||heldRollDraws<2||primarySounds<expectedActors()||minimumAmmo!=ammoBefore-expectedActors()
                            ||SERVER_ACTORS.size()!=expectedActors()||worldFrames.size()<60||owner.getWeaponSoundSequence()<=soundBefore)
                        throw new IllegalStateException("incomplete natural Fang mission: "+s+" model="+modelDraws+" action="+actionDraws+" hold="+heldRollDraws+" sounds="+primarySounds);
                    for(var a:s.actors()) {
                        var row=a.getAsJsonObject();
                        if(!row.get("removed").getAsBoolean()||row.get("attacks").getAsInt()!=profile.attackLimit()+1)
                            throw new IllegalStateException("each natural source actor must exhaust its own strict budget: "+row);
                    }
                    next(5);
                }
                return null;
            }
            if(stage==5){SOUNDS.forEach(mc.getSoundManager()::stop);activeSounds=(int)SOUNDS.stream().filter(mc.getSoundManager()::isActive).count();
                if(activeSounds!=0)return null;return finish();}
            return null;
        }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("[Arena Fang lifecycle] failed {}",scenario,e);ArenaRuntimeTests.releasePrimaryAttack();SOUNDS.forEach(mc.getSoundManager()::stop);return finish();}
    }
    private static Sample poll(){
        if(pending==null){var mc=Minecraft.getInstance();var player=mc.player.getUUID();pending=new CompletableFuture<>();var future=pending;
            mc.getSingleplayerServer().execute(()->{try {
                var p=mc.getSingleplayerServer().getPlayerList().getPlayer(player);var owner=(UnitEntity)p.getVehicle();
                if(serverActor==null)serverActor=(ArenaProjectileEntity)p.serverLevel().getEntity(actorId);
                if(serverActor==null)throw new IllegalStateException("server Fang vanished before observation");
                var a=serverActor;var target=(UnitEntity)p.serverLevel().getEntity(targetId);int visited=0;
                for(var state:SourceFangSteering.State.values())if(a.hasVisitedSourceFangState(state))visited|=1<<state.sourceIndex();
                var group=new JsonArray();for(var entry:SERVER_ACTORS){var r=new JsonObject();
                    r.addProperty("id",entry.getId());r.addProperty("node",BIRTH_NODES.get(entry.getId()));r.addProperty("fangId",entry.getSourceFangId());
                    r.addProperty("model",entry.getProjectileModelPath());r.addProperty("state",entry.getSourceFangState().name());
                    r.addProperty("attacks",entry.getSourceFangAttackCount());r.addProperty("removed",entry.isRemoved());r.addProperty("basisReady",entry.hasSourceFangModelBasis());
                    r.add("forward",new GsonBuilder().create().toJsonTree(entry.getSourceModelForward()));r.add("secondary",new GsonBuilder().create().toJsonTree(entry.getSourceModelSecondary()));group.add(r);}
                future.complete(new Sample(p.serverLevel().getGameTime(),a.tickCount,a.getSourceFangState(),a.getSourceFangAttackCount(),a.getSourceFangContactCount(),
                    a.isRemoved(),owner.getActiveRemoteMeleeCount(),target==null?0:target.getHealth(),target==null?-1:target.getLastHitWeaponId(),visited,
                    a.isSourceFangHoldingPosition(),a.getSourceFangRollRadians(),a.getFangTurnRemainingUpdates(),a.getFangDelayPrimaryRemainingRaw(),a.getFangDelaySecondaryRemainingRaw(),a.getFangWaypointIndex(),a.position(),group));
            }catch(Throwable e){future.completeExceptionally(e);}});return null;}
        if(!pending.isDone())return null;var result=pending.join();pending=null;return result;
    }
    private static Integer finish(){
        done=true;finalSoundSequenceDelta=current()==null?0:current().getWeaponSoundSequence()-soundBefore;
        stopObservation();archiveFinish=frameArchive.finish(ArenaFangLifecycleClientTest::seal);return null;
    }
    private static int seal(){
        var archiveState=frameArchive.snapshot();
        if(!archiveState.failure().isEmpty()||archiveState.pending()!=0||archiveState.pendingBytes()!=0
                ||archiveState.submitted()!=worldFrames.size()||archiveState.written()!=worldFrames.size()) {
            frameFailure="Fang archive drain failed: "+archiveState;failures++;
        }
        try {
            Files.createDirectories(output);var r=new JsonObject();r.addProperty("schemaVersion",1);r.addProperty("scenario",scenario);
            r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.addProperty("capturedAtUtc",Instant.now().toString());r.addProperty("passed",failures==0);
            r.addProperty("unit",unit);r.addProperty("weapon",weapon);r.addProperty("attackLimit",profile.attackLimit());r.addProperty("actor",actorId);
            r.addProperty("initialTargetHp",480);r.addProperty("sourceModelDraws",modelDraws);r.addProperty("ownerActionDraws",actionDraws);r.addProperty("heldRollDraws",heldRollDraws);
            r.addProperty("ammoBefore",ammoBefore);r.addProperty("minimumAmmo",minimumAmmo);r.addProperty("primarySoundEvents",primarySounds);r.addProperty("soundSequenceDelta",finalSoundSequenceDelta);
            r.addProperty("clientDamageSeen",clientDamageSeen);r.addProperty("activeOwnedSoundsAfterReset",activeSounds);r.add("trace",rows);
            r.addProperty("expectedActors",expectedActors());r.addProperty("worldFrameCount",worldFrames.size());r.add("worldFrames",worldFrames);
            r.addProperty("frameFailure",frameFailure);
            r.add("frameArchive",new GsonBuilder().create().toJsonTree(archiveState));
            r.addProperty("frameEncoding","lossless-rgba8-sub-zlib-speed1");
            synchronized(AUDIO_ROWS){r.add("actualCreatorObsAudio",AUDIO_ROWS.deepCopy());}
            r.addProperty("inputScope","actual-KeyboardHandler-key3; actual-MouseHandler-aim; held-use through final actor release; real-C2S-S2C");
            r.addProperty("fixtureScope","one-normal-HP480-target-at800-source-units; no-damage-ammo-state-budget-expiry-or-reload-helper");
            r.addProperty("scope","source-action-actor-group-natural-strict-budget-and-independent-scene-basis; actual-world-framebuffer-and-audio; not-original-full-FSM-pixels-PCM-all-actors-or-PvP");
            var path=output.resolve("receipt.json");Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n");
            var artifacts=new java.util.ArrayList<JsonObject>();for(var file:List.of(path,output.resolve("frames.zip")))if(Files.isRegularFile(file)){
                var a=new JsonObject();a.addProperty("path",root().relativize(file).toString().replace('\\','/'));a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))));artifacts.add(a);}
            ARTIFACTS.put(scenario,List.copyOf(artifacts));
            if(failures==0)CapsuleArena.LOGGER.info("[Arena Fang lifecycle] PASS scenario={} nativeStrictBudget={}",scenario,profile.attackLimit()+1);
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("Fang lifecycle evidence failed",e);}
        return failures;
    }
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static UnitEntity current(){return Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g?g:null;}
    private static void next(int n){stage=n;ticks=0;}
    private static int expectedActors(){return FIVE.equals(scenario)?3:2;}
    private static void stopObservation(){Minecraft.getInstance().options.keyUse.setDown(false);ArenaRuntimeTests.releasePrimaryAttack();ArenaMouseInputController.endDeterministicTest();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(AUDIO);net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(BIRTH);}
    public static void cleanup(){stopObservation();
        if(frameArchive!=null&&!frameArchive.snapshot().admissionClosed()){done=true;archiveFinish=frameArchive.finish(()->failures);}}
    public static ArenaCreateFangClientTest.DiagnosticView cameraView(float partial){
        if(done||!handles(scenario)||stage!=4)return null;
        var owner=current();if(owner==null||owner.getSyncedAttackFsmState()!=AttackState.IDLE)return null;
        var low=owner.getSourceCombatOrigin();var high=low;
        for(var server:SERVER_ACTORS)if(Minecraft.getInstance().level.getEntity(server.getId()) instanceof ArenaProjectileEntity a){var v=a.getPosition(partial);
            low=new Vec3(Math.min(low.x,v.x),Math.min(low.y,v.y),Math.min(low.z,v.z));high=new Vec3(Math.max(high.x,v.x),Math.max(high.y,v.y),Math.max(high.z,v.z));}
        if(Minecraft.getInstance().level.getEntity(targetId) instanceof UnitEntity target){var v=target.getSourceCombatOrigin();
            low=new Vec3(Math.min(low.x,v.x),Math.min(low.y,v.y),Math.min(low.z,v.z));high=new Vec3(Math.max(high.x,v.x),Math.max(high.y,v.y),Math.max(high.z,v.z));}
        var center=low.add(high).scale(.5);double distance=dev.capsulearena.client.camera.DiagnosticCameraFit.sphereDistance(high.distanceTo(low)*.5+4,
                dev.capsulearena.client.camera.ArenaCameraController.fov(partial),2.5);
        var pos=center.add(new Vec3(1,.65,-1).normalize().scale(distance));var direction=center.subtract(pos);
        return new ArenaCreateFangClientTest.DiagnosticView(pos,(float)Math.toDegrees(Math.atan2(-direction.x,direction.z)),
                (float)-Math.toDegrees(Math.atan2(direction.y,direction.horizontalDistance())));
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        if(done||stage<3||stage>4||!handles(scenario))return;
        long tick=Minecraft.getInstance().level.getGameTime();
        if(tick==lastCapturedTick)return;
        // Sample the rendered frame once per combat tick so the encoder is not
        // fed multiple identical simulation steps at the display frame rate.
        lastCapturedTick=tick;
        com.mojang.blaze3d.platform.NativeImage image=null;boolean transferred=false;
        try {
            image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
            var row=new JsonObject();row.addProperty("tick",tick);
            row.addProperty("width",image.getWidth());row.addProperty("height",image.getHeight());
            row.addProperty("diagnosticObserver",cameraView(0)!=null);var gson=new GsonBuilder().create();row.add("camera",gson.toJsonTree(camera.getPosition()));
            row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));
            var actors=new JsonArray();for(var server:SERVER_ACTORS)if(Minecraft.getInstance().level.getEntity(server.getId()) instanceof ArenaProjectileEntity a){
                var draw=dev.capsulearena.client.renderer.ArenaProjectileRenderer.lastModelOrientationDraw(a.getId());if(draw==null||draw.tick()!=a.tickCount)continue;
                var sample=new JsonObject();sample.addProperty("id",a.getId());sample.addProperty("node",BIRTH_NODES.get(a.getId()));sample.addProperty("state",a.getSourceFangState().name());
                sample.addProperty("fangId",a.getSourceFangId());sample.addProperty("roll",a.getSourceFangRollRadians());sample.addProperty("model",a.getProjectileModelPath());sample.addProperty("scale",dev.capsulearena.client.renderer.ArenaProjectileRenderer.modelScaleFor(a));
                sample.add("forward",gson.toJsonTree(a.getSourceModelForward()));sample.add("secondary",gson.toJsonTree(a.getSourceModelSecondary()));sample.add("right",gson.toJsonTree(a.getSourceFangModelRight()));sample.add("draw",gson.toJsonTree(draw));actors.add(sample);}
            row.add("actualActorDraws",actors);
            transferred=true;
            boolean admitted=frameArchive.submit(image,(long)image.getWidth()*image.getHeight()*image.format().components(),f->{
                row.addProperty("pngEntry",f.file());row.addProperty("pngSha256",f.sha256());
            });
            if(!admitted)throw new IllegalStateException(frameArchive.snapshot().failure());worldFrames.add(row);
        }catch(Exception e){frameFailure="Fang framebuffer "+e;}
        finally{if(image!=null&&!transferred)image.close();}
    }
    private record Sample(long tick,int actorTick,SourceFangSteering.State state,int attacks,int contacts,boolean removed,int ownerActive,float hp,int hitWeapon,
                          int visited,boolean hold,float roll,int turnRemaining,float delayPrimary,float delaySecondary,int waypointIndex,Vec3 position,JsonArray actors){}
}
