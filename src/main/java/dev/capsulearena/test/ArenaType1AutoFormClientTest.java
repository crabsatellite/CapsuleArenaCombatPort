package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceCinematicTerminalMessage;
import dev.capsulearena.combat.SourceUnitHurtState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

/** Actual KeyMapping/hotbar callback -> C2S -> contact/SP -> auto form -> real
 * special/completion -> return. Setup is allowed to arrange HP/SP; act never
 * writes HP/SP/form/attack state/audio or calls a transform/hit producer. */
public final class ArenaType1AutoFormClientTest {
    public static final String SCENARIO="runtime_input_type1_auto_form";
    private record Sample(long tick,String unit,String modelOrigin,boolean serverBank,boolean modelBank,
            int notifySequence,String notifyTarget,int notifyMode,boolean deferred,String transformAction,
            int transformUpdates,String carrier,int sp,int selectedSlot,AttackState state,
            SourceUnitHurtState status,String specialPhase,int specialConsume,int specialBefore,int specialAfter,
            int reportedPackets,int reportedDamage,int reportedGain,float hp,float targetHp,
            int cinematicUpdate,boolean finalSubmitted,int finalSourceUpdate,int serverHurtRaw,
            int serverHurtSince,int serverHurtNow,int serverHurtRecoverySequence,
            SourceCinematicTerminalMessage.Resolution terminalResolution){}
    private record Setup(long tick,String unit,int sequence,int sp,float hp,float maximum){}
    private static final List<Sample> SERVER=new CopyOnWriteArrayList<>();
    private static final List<JsonObject> INPUTS=new ArrayList<>(),FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private record PendingImage(Path path,com.mojang.blaze3d.platform.NativeImage pixels){}
    private static final List<PendingImage> IMAGES=new ArrayList<>();
    private static final List<JsonObject> REPLICATION=new ArrayList<>();
    private static int stage,ticks,total,generation,ownerId=-1,targetId=-1,failures;
    private static int serverCursor;
    private static long ordinaryInputServerTick=-1,specialInputServerTick=-1;
    private static long message5ServerTick=-1;
    private static float ordinaryTargetBefore=Float.NaN,ordinaryTargetAfter=Float.NaN;
    private static float specialCaptureHp=Float.NaN,specialFinalHp=Float.NaN;
    private static boolean message5Seen,normalReplaySeen;
    private static SourceCinematicTerminalMessage.Resolution terminalResolution;
    private static SourceCinematicTerminalMessage.Event terminalEvent;
    private static volatile UUID observedOwner;
    private static volatile boolean collecting;
    private static boolean registered,done;
    private static volatile String renderFailure="";
    private static Path output;
    private static long lastCapturedTick=-1;
    private static String lastCaptureAction="";
    private static CameraType oldCamera;
    private static CompletableFuture<Setup> setup;
    private static final Consumer<ServerTickEvent.Post> OBSERVER=event->{
        if(!collecting||observedOwner==null)return;
        var level=event.getServer().overworld();
        if(!(level.getEntity(observedOwner) instanceof UnitEntity g)||g.getTestFixtureGeneration()!=generation)return;
        if(SERVER.size()>=650){renderFailure="bounded server observation overflow";return;}
        var target=level.getEntity(targetId);
        SERVER.add(new Sample(level.getGameTime(),g.getUnitId(),g.getModelOriginFormId(),g.isSourceServerAlternateForm(),g.isSourceAlternateCombatMode(),
            g.getSourceAutoFormSequence(),g.getSourceAutoFormTarget(),g.getSourceTransformNotifyMode(),g.isSourceTransformDeferred(),g.getTransformAnimationAction(),
            g.getTransformSourceUpdates(),g.getTransformVisualUnitId(),g.getSourceSp(),g.getWeaponSlot(),g.getAttackFSM().getCurrentState(),g.getCurrentSourceUnitStatus(),
            g.getSpecialAttackPhase().name(),g.getSpecialSpConsumeSequence(),g.getLastSpecialSpBefore(),g.getLastSpecialSpAfter(),
            g.getSourceSpReportedPacketSequence(),g.getSourceSpReportedDamageRaw(),g.getSourceSpReportedGainRaw(),g.getHealth(),
             target instanceof net.minecraft.world.entity.LivingEntity living?living.getHealth():0,
             g.getAttackFSM().getSourceCinematicUpdate(),g.isSourceCinematicFinalSubmitted(),
             g.getSourceCinematicFinalSourceUpdate(),g.getSourceServerHurtStateRaw(),
             g.getSourceServerHurtSinceSeconds(),g.getSourceServerHurtNowSeconds(),
             g.getSourceServerHurtRecoverySequence(),g.getAttackFSM().getCinematicTerminalMessages()));
    };
    private ArenaType1AutoFormClientTest(){}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void resetForBatch(){
        cleanup();stage=ticks=total=generation=failures=serverCursor=0;ownerId=targetId=-1;done=false;renderFailure="";setup=null;
        ordinaryInputServerTick=specialInputServerTick=message5ServerTick=-1;
        ordinaryTargetBefore=ordinaryTargetAfter=specialCaptureHp=specialFinalHp=Float.NaN;
        message5Seen=normalReplaySeen=false;terminalResolution=null;terminalEvent=null;
        lastCapturedTick=-1;lastCaptureAction="";SERVER.clear();INPUTS.clear();FRAMES.clear();ARTIFACTS.clear();REPLICATION.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/type1-auto-form-")+UUID.randomUUID()+".json");
    }
    public static void cleanup(){
        collecting=false;observedOwner=null;
        if(registered){NeoForge.EVENT_BUS.unregister(OBSERVER);registered=false;}
        ArenaRuntimeTests.releasePrimaryAttack();
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
        for(var image:IMAGES)image.pixels().close();IMAGES.clear();
        if(oldCamera!=null){Minecraft.getInstance().options.setCameraType(oldCamera);oldCamera=null;}
    }
    private static void next(int value){stage=value;ticks=0;}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    private static UnitEntity owner(){var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g&&g.getTestFixtureGeneration()==generation?g:null;}
    private static Sample latest(){return SERVER.isEmpty()?null:SERVER.getLast();}
    private static void input(String kind,Sample sample){var row=new JsonObject();row.addProperty("kind",kind);row.addProperty("clientTick",Minecraft.getInstance().level.getGameTime());row.addProperty("serverTick",sample.tick());INPUTS.add(row);}
    public static Integer tick(){
        if(done)return failures;
        try{
            require(++total<=620,"Type1 natural input timeout stage="+stage+" sample="+latest());ticks++;
            require(renderFailure.isEmpty(),renderFailure);
            var mc=Minecraft.getInstance();
            if(stage==0){var request=new BareMetalCombatFixturePayload("17017","beam_rifle");generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;}
            var g=owner();if(g==null||!g.hasAppliedUnitDefinition())return null;
            if(stage==1){
                if(ticks<16)return null;
                var targets=mc.level.getEntitiesOfClass(UnitEntity.class,g.getBoundingBox().inflate(80),x->x!=g);
                require(targets.size()==1,"ambiguous owned fixture targets="+targets.size());
                ownerId=g.getId();targetId=targets.getFirst().getId();observedOwner=g.getUUID();
                oldCamera=mc.options.getCameraType();mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                mc.player.setYRot(0);mc.player.setXRot(0);g.setYRot(0);g.setXRot(0);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(dev.capsulearena.client.camera.SourceMouseProfile.load());
                NeoForge.EVENT_BUS.addListener(OBSERVER);registered=true;collecting=true;
                setup=new CompletableFuture<>();var future=setup;var uuid=g.getUUID();
                mc.getSingleplayerServer().execute(()->{try{
                    var source=(UnitEntity)mc.getSingleplayerServer().overworld().getEntity(uuid);
                    require(source!=null&&source.getTestFixtureGeneration()==generation,"lost setup actor");
                    source.setHealth(source.getMaxHealth());source.setSourceSpForTest(29999);source.setHealth(source.getMaxHealth()*.4f);
                    future.complete(new Setup(source.level().getGameTime(),source.getUnitId(),source.getSourceAutoFormSequence(),source.getSourceSp(),source.getHealth(),source.getMaxHealth()));
                }catch(Throwable error){future.completeExceptionally(error);}});
                ArenaKeyboardFixture.tapSlot(1);next(2);return null;
            }
            var sample=latest();if(sample==null)return null;
            if(stage==2){
                if(!setup.isDone())return null;var arranged=setup.join();
                require(arranged.unit().equals("17017")&&arranged.sequence()==0&&arranged.sp()==29999,"setup emitted an automatic edge");
                if(ticks<16||g.getWeaponSlot()!=1||sample.selectedSlot()!=1||sample.state()!=AttackState.IDLE||!aim(g))return null;
                require(g.getUnitId().equals("17017")&&sample.notifySequence()==0&&sample.sp()==29999,"HP/getter alone transformed before actual input");
                require(sample.hp()<arranged.maximum()*.5f,"setup HP not source threshold eligible");
                ordinaryInputServerTick=sample.tick();ordinaryTargetBefore=sample.targetHp();
                input("ordinary-held-primary-KeyMapping-C2S",sample);ArenaRuntimeTests.pressPrimaryAttack(4);next(3);return null;
            }
            if(stage==3){
                if(ticks>=5)ArenaRuntimeTests.releasePrimaryAttack();
                require(sample.notifySequence()<=1,"duplicate automatic enter before special input");
                if(sample.notifySequence()!=1||!sample.unit().equals("17018")||!g.getUnitId().equals("17018")||!g.getTransformAnimationAction().isBlank()||sample.state()!=AttackState.IDLE)return null;
                require(sample.serverBank()&&sample.modelBank()&&sample.sp()==30000&&sample.reportedPackets()>0,"entry did not follow a real ordinary hit/SP clamp");
                require(sample.targetHp()<ordinaryTargetBefore-1.0E-4f,"ordinary SP-awarding contact did not first lower fixture target HP");
                ordinaryTargetAfter=sample.targetHp();
                require(hasFrame("change_ma"),"no actual entry-animation renderer/framebuffer witness");
                input("special-hotbar-key4",sample);ArenaKeyboardFixture.tapSlot(3);next(4);return null;
            }
            if(stage==4){
                if(ticks<8||g.getWeaponSlot()!=3||sample.selectedSlot()!=3||sample.state()!=AttackState.IDLE||!aim(g))return null;
                require(Math.abs(sample.targetHp()-ordinaryTargetAfter)<1.0E-4f,"fixture target changed between ordinary contact and special input");
                specialInputServerTick=sample.tick();specialCaptureHp=sample.targetHp();
                serverCursor=0;
                while(serverCursor<SERVER.size()
                        &&SERVER.get(serverCursor).tick()<specialInputServerTick)
                    serverCursor++;
                input("special-held-primary-KeyMapping-C2S",sample);ArenaRuntimeTests.pressPrimaryAttack(2);next(5);return null;
            }
            if(stage==5){
                if(ticks>=3)ArenaRuntimeTests.releasePrimaryAttack();
                consumeStage5Samples();
                sample=latest();require(sample!=null,"Type1 server trace disappeared");
                if(sample.notifySequence()!=2||!sample.unit().equals("17017")||!g.getUnitId().equals("17017")||!g.getTransformAnimationAction().isBlank()||sample.state()!=AttackState.IDLE)return null;
                require(message5Seen&&normalReplaySeen,"settled base arrived without message5/deferred NORMAL replay sequence");
                require(sample.sp()==0&&!sample.serverBank()&&!sample.modelBank()&&sample.specialConsume()==1,"real special settlement/return differs");
                require(SERVER.stream().anyMatch(s->s.status()==SourceUnitHurtState.SPECIAL&&s.sp()==20000),"real SPECIAL/accepted -10000 not observed");
                require(SERVER.stream().anyMatch(s->s.notifySequence()==2&&!s.serverBank()&&s.modelBank()&&s.transformAction().equals("change_ms")),"server-before-model delayed return window missing");
                require(hasFrame("change_ms"),"no actual return-animation renderer/framebuffer witness");
                require(SERVER.stream().allMatch(s->s.modelOrigin().equals("17017")),"constructor model lineage changed");
                next(6);return null;
            }
            if(stage==6){
                consumeStage5Samples();
                sample=latest();require(sample!=null,"Type1 server trace disappeared");
                // A terminal2094 ANI frame is not yet evidence that the normal
                // 2001 body/texture was actually drawn after its handoff.
                if(ticks<4||FRAMES.stream().filter(r->r.has("settledBase")&&r.get("settledBase").getAsBoolean()).map(r->r.get("clientTick").getAsLong()).distinct().count()<2)return null;
                require(sample.unit().equals("17017")&&sample.sp()==0&&sample.state()==AttackState.IDLE,"settled base state changed unexpectedly");
                save(true,"");cleanup();done=true;return 0;
            }
            return null;
        }catch(Throwable error){failures++;save(false,error.toString());cleanup();done=true;CapsuleArena.LOGGER.error("[Arena Type1 client] stage={}",stage,error);return failures;}
    }
    private static void consumeStage5Samples(){
        while(serverCursor<SERVER.size()){
            var sample=SERVER.get(serverCursor++);
            if(sample.tick()<specialInputServerTick)continue;
            require(sample.notifySequence()<=2,"duplicate return notification");
            if(!sample.finalSubmitted()){
                require(!message5Seen,
                        "cinematic final latch disappeared after message5");
                require(sample.sp()!=0&&sample.notifySequence()!=2,
                        "SP/return notification settled before real cinematic message5");
                require(Math.abs(sample.targetHp()-specialCaptureHp)<1.0E-4f,
                        "special capture changed HP before real cinematic message5");
                continue;
            }
            if(!message5Seen){
                require(sample.finalSourceUpdate()>=0
                                && sample.cinematicUpdate()>=sample.finalSourceUpdate(),
                        "real cinematic final did not retain its reached source update");
                require(sample.sp()==0&&sample.notifySequence()==2
                                && !sample.serverBank()&&sample.modelBank(),
                        "real message5 did not settle SP0/notify2/server-before-model bank");
                require(sample.unit().equals("17018")
                                && sample.status()==SourceUnitHurtState.SPECIAL
                                && sample.deferred(),
                        "message5 return was not deferred while the caster remained SPECIAL");
                require(sample.transformAction().isBlank(),
                        "message5 incorrectly began the visual return before NORMAL replay");
                require(sample.serverHurtRaw()==1
                                && sample.serverHurtSince()==0,
                        "message5 did not restore the caster server raw1/time0");
                require(sample.targetHp()<specialCaptureHp-1.0E-4f,
                        "real cinematic message5 did not lower fixture target HP");
                require(countTargetHpDropsSince(specialInputServerTick)==1
                                && countTargetHpIncreasesSince(
                                specialInputServerTick)==0,
                        "special target HP did not fall exactly once at the observed message5 boundary");
                terminalResolution=sample.terminalResolution();
                require(terminalResolution!=null
                                && terminalResolution.supported(),
                        "17018/model2094/weapon43189 terminal message resolution is unsupported");
                terminalEvent=terminalResolution.events().stream()
                        .filter(event->event.sourceUpdate()
                                ==sample.finalSourceUpdate())
                        .findFirst().orElse(null);
                require(terminalEvent!=null,
                        "submitted cinematic final source update has no literal terminal message identity");
                specialFinalHp=sample.targetHp();
                message5ServerTick=sample.tick();
                message5Seen=true;
            }else{
                require(sample.finalSourceUpdate()
                                ==terminalEvent.sourceUpdate(),
                        "cinematic final source-update latch changed");
                require(Math.abs(sample.targetHp()-specialFinalHp)<1.0E-4f,
                        "cinematic tail/session end repeated target HP settlement");
                require(countTargetHpDropsSince(specialInputServerTick)==1
                                && countTargetHpIncreasesSince(
                                specialInputServerTick)==0,
                        "special target HP settlement repeated or healed after message5");
            }
            if(message5Seen&&!normalReplaySeen
                    && sample.status()==SourceUnitHurtState.NORMAL){
                require(sample.tick()>message5ServerTick,
                        "NORMAL replay did not follow the message5 sample");
                require(sample.notifySequence()==2&&sample.sp()==0
                                && !sample.serverBank()&&sample.modelBank(),
                        "NORMAL replay lost the message5 settlement/bank boundary");
                require(!sample.deferred()
                                && sample.transformAction().equals("change_ms"),
                        "NORMAL did not consume deferred notification into the real return action");
                normalReplaySeen=true;
            }
        }
    }
    private static int countTargetHpDropsSince(long firstTick){
        float previous=Float.NaN;int drops=0;
        for(var row:SERVER){
            if(row.tick()<firstTick)continue;
            if(Float.isFinite(previous)&&row.targetHp()<previous-1.0E-4f)drops++;
            previous=row.targetHp();
        }
        return drops;
    }
    private static int countTargetHpIncreasesSince(long firstTick){
        float previous=Float.NaN;int increases=0;
        for(var row:SERVER){
            if(row.tick()<firstTick)continue;
            if(Float.isFinite(previous)
                    && row.targetHp()>previous+1.0E-4f)increases++;
            previous=row.targetHp();
        }
        return increases;
    }
    private static void addFinite(JsonObject object,String key,float value){
        if(Float.isFinite(value))object.addProperty(key,value);
        else object.add(key,com.google.gson.JsonNull.INSTANCE);
    }
    private static boolean hasFrame(String action){return FRAMES.stream().anyMatch(r->r.get("transformAction").getAsString().equals(action)&&r.get("drawAnimation").getAsString().equals((ContentIdentity.namespace()+":"+ContentIdentity.root()+"/animations/17700.ani")));}
    public static void observeReplication(UnitEntity g){
        if(!collecting||g.getId()!=ownerId||g.getTestFixtureGeneration()!=generation||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var row=new JsonObject();row.addProperty("clientTick",g.level().getGameTime());row.addProperty("entityTick",g.tickCount);
        row.addProperty("unit",g.getUnitId());row.addProperty("notifySequence",g.getSourceAutoFormSequence());row.addProperty("transformAction",g.getTransformAnimationAction());
        row.addProperty("sourceUpdates",g.getTransformSourceUpdates());row.addProperty("startTick",g.getTransformSourceStartTick());row.addProperty("rate",g.getTransformSourceInitialRate());
        if(REPLICATION.size()<2400)REPLICATION.add(row);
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
    public static void afterWorldFrame(){
        var mc=Minecraft.getInstance();if(done||stage<2||stage>6||mc.level==null||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var g=owner();if(g==null)return;var draw=UnitMeshRenderer.lastActionDraw(g);if(draw==null||draw.renderTick()!=mc.level.getGameTime())return;
        String action=g.getTransformAnimationAction();long tick=mc.level.getGameTime();
        boolean settled=stage==6&&action.isBlank()&&g.getUnitId().equals("17017")&&"17017".equals(UnitMeshRenderer.lastResolvedBodyUnit(ownerId))
                &&String.valueOf(UnitMeshRenderer.lastRenderedModel(ownerId)).equals((ContentIdentity.namespace()+":"+ContentIdentity.root()+"/models/2001.mod"));
        if(action.isBlank()&&tick==lastCapturedTick)return;
        if(action.isBlank()&&!settled&&tick%8!=0&&action.equals(lastCaptureAction))return;
        try{
            require(FRAMES.size()<180,"bounded Type1 framebuffer overflow");
            var dir=output.resolveSibling(output.getFileName().toString().replace(".json",""));Files.createDirectories(dir);var file=dir.resolve(String.format(Locale.ROOT,"world-%03d.png",FRAMES.size()));
            // GPU readback is real, but PNG compression/disk writes are outside
            // the short animation window. Otherwise the observer can consume
            // most of a6-frame transform merely encoding an earlier frame.
            IMAGES.add(new PendingImage(file,net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())));
            var row=new JsonObject();row.addProperty("clientTick",tick);row.addProperty("stage",stage);row.addProperty("unit",g.getUnitId());row.addProperty("model",g.getUnitDefinition().getModelId());
            row.addProperty("modelOrigin",g.getModelOriginFormId());row.addProperty("transformAction",action);row.addProperty("sourceUnit",g.getTransformSourceUnitId());row.addProperty("carrier",g.getTransformVisualUnitId());
            row.addProperty("sourceUpdates",g.getTransformSourceUpdates());row.addProperty("modelBank",g.isSourceAlternateCombatMode());row.addProperty("serverBank",g.isSourceServerAlternateForm());
            row.addProperty("notifySequence",g.getSourceAutoFormSequence());row.addProperty("drawAnimation",draw.animation()==null?"":draw.animation().toString());row.addProperty("drawFrame",draw.frame());
            row.addProperty("sourceAction",draw.sourceAction());row.addProperty("path",relative(file));
            row.addProperty("settledBase",settled);
            row.addProperty("resolvedBody",UnitMeshRenderer.lastResolvedBodyUnit(ownerId));
            row.addProperty("renderedModel",String.valueOf(UnitMeshRenderer.lastRenderedModel(ownerId)));
            row.addProperty("initialRate",g.getTransformSourceInitialRate());
            row.add("automaticDrawClock",new GsonBuilder().create().toJsonTree(g.getLastSourceAutoFormDraw()));
            row.add("draw",new GsonBuilder().create().toJsonTree(draw));row.add("ownedEffects",new GsonBuilder().create().toJsonTree(dev.capsulearena.client.MechVfx.loadedEffectSnapshot(ownerId)));
            FRAMES.add(row);lastCapturedTick=tick;lastCaptureAction=action;
            if(!action.isBlank())require(hasFrame(action),"transform metadata not joined to actual17700 ANI draw");
        }catch(Throwable error){renderFailure=error.toString();}
    }
    private static String relative(Path p){return root().relativize(p).toString().replace('\\','/');}
    private static void artifact(Path p,String kind)throws Exception{var row=new JsonObject();row.addProperty("path",relative(p));row.addProperty("kind",kind);row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))));ARTIFACTS.add(row);}
    private static void save(boolean passed,String error){try{
        for(var image:IMAGES){try{image.pixels().writeToFile(image.path());artifact(image.path(),"actual-type1-world-framebuffer");}finally{image.pixels().close();}}IMAGES.clear();
        var gson=new GsonBuilder().setPrettyPrinting().serializeNulls().create();var row=new JsonObject();row.addProperty("scenario",SCENARIO);row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
        row.addProperty("passed",passed);row.addProperty("error",error);row.addProperty("owner",ownerId);row.addProperty("target",targetId);row.addProperty("generation",generation);row.addProperty("renderFailure",renderFailure);
        row.add("setup",setup!=null&&setup.isDone()&&!setup.isCompletedExceptionally()?gson.toJsonTree(setup.join()):null);
        row.add("inputs",gson.toJsonTree(INPUTS));row.add("serverSamples",gson.toJsonTree(SERVER));row.add("worldFrames",gson.toJsonTree(FRAMES));row.add("replicatedSnapshots",gson.toJsonTree(REPLICATION));
        var settlement=new JsonObject();settlement.addProperty("ordinaryInputServerTick",ordinaryInputServerTick);addFinite(settlement,"ordinaryTargetBefore",ordinaryTargetBefore);
        addFinite(settlement,"ordinaryTargetAfter",ordinaryTargetAfter);settlement.addProperty("specialInputServerTick",specialInputServerTick);
        addFinite(settlement,"specialCaptureHp",specialCaptureHp);addFinite(settlement,"specialFinalHp",specialFinalHp);
        settlement.addProperty("specialTargetHpDrops",specialInputServerTick<0?0:countTargetHpDropsSince(specialInputServerTick));
        settlement.addProperty("specialTargetHpIncreases",specialInputServerTick<0?0:countTargetHpIncreasesSince(specialInputServerTick));
        settlement.addProperty("message5ServerTick",message5ServerTick);
        settlement.addProperty("message5Seen",message5Seen);settlement.addProperty("normalReplaySeen",normalReplaySeen);
        settlement.add("terminalResolution",gson.toJsonTree(terminalResolution));settlement.add("terminalEvent",gson.toJsonTree(terminalEvent));
        row.add("message5Settlement",settlement);
        row.addProperty("claimScope","actual MC natural KeyMapping/C2S ordinary contact, SP, Type1 transform, special message5 settlement/deferred NORMAL replay and renderer for17017-17018; owner HP/SP and fixture-owned target arrangement are synthetic setup; no original pixels/PCM, all44 client or full combat parity");
        Files.createDirectories(output.getParent());Files.writeString(output,gson.toJson(row)+"\n");artifact(output,"type1-natural-input-trace");
        CapsuleArena.LOGGER.info("[Arena Type1 client] passed={} serverRows={} frames={} path={}",passed,SERVER.size(),FRAMES.size(),output);
    }catch(Exception errorWriting){throw new IllegalStateException("Type1 evidence write failed",errorWriting);}}
}
