package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import net.minecraft.client.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.*;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.ModEntities;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.*;
import dev.capsulearena.data.ArenaStatAdapter;
import dev.capsulearena.entity.*;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;

/** Synthetic initial HP/SP/arena only. Local missile uses real KeyMapping/C2S;
 * one scripted opponent action emits the two authored mega01/mega02 damaging
 * members, never direct damage/KO.
 * STALL additionally blocks ONLY this integrated server for6500ms at a proven
 * pending-KO boundary. That fault case is NOT ordinary natural-blink proof. */
public final class ArenaNaturalKoTransformClientTest {
    public static final String NATURAL="runtime_input_natural_ko_auto_form";
    public static final String STALL="runtime_input_pending_ko_stall_auto_form";
    public static boolean handles(String s){return NATURAL.equals(s)||STALL.equals(s);}
    private static final Gson GSON=new GsonBuilder().serializeNulls().setPrettyPrinting().create();
    private record Watch(long epoch,UUID owner,UUID target,UUID enemy,net.minecraft.server.MinecraftServer server){}
    private static volatile Watch watch;
    private static long epoch;
    private static volatile JsonObject latest;
    private static final List<JsonObject> SERVER=new CopyOnWriteArrayList<>(),EVENTS=new CopyOnWriteArrayList<>(),INCOMING=new CopyOnWriteArrayList<>(),INPUTS=new ArrayList<>(),FRAMES=new ArrayList<>(),FAULT_WAIT_FRAMES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final List<OrdinaryContactKey> INCOMING_KEYS=new CopyOnWriteArrayList<>();
    private static final Map<String,BoundedFrameArchive.Frame> ENCODED=new ConcurrentHashMap<>();
    private static volatile String serverFailure="";
    private static volatile long launchNanos,koEntryNanos,outgoingContactNanos,outgoingAfterSpNanos,outgoingResultNanos,automaticNanos;
    private static volatile int koEntrySp=-1,contactBeforeSp=-1,contactAfterSp=-1;
    private static volatile OrdinaryContactKey observedContact,enteredKoContact;
    private static volatile boolean outgoingResultAdmitted;
    private static volatile float outgoingHpBefore=Float.NaN,outgoingHpAfter=Float.NaN;
    private static volatile boolean observing,faultApplied,detachedObserved;
    private static volatile long faultStartedNanos,faultFinishedNanos;
    private static volatile JsonObject faultBefore,faultAfter;
    private static volatile JsonArray firstObservedFlights;
    private static String scenario,failure="";
    private static int stage,ticks,total,generation,ownerId=-1,targetId=-1,stable,strideTicks,lockRequestedTick;
    private static boolean lockRequested;
    private static boolean registered,closing,done;
    private static long closeFenceNanos;
    private static CompletableFuture<JsonObject> setup;
    private static CompletableFuture<Void> action;
    private static CompletableFuture<Long> closeFence;
    private static CompletableFuture<Integer> archiveDrain;
    private static SourceCombatEventObservation.Subscription subscription,closedSubscription;
    private static BoundedFrameArchive<com.mojang.blaze3d.platform.NativeImage> archive;
    private static Path output;
    private static CameraType oldCamera;
    private static Vec3 strafeStart,strafeMidpoint,leftDisplacement,rightDisplacement;
    private static JsonObject setupReceipt,authenticatedLock;
    private static final Consumer<ServerTickEvent.Post> POST=event->{
        var w=watch;if(!observing||w==null||event.getServer()!=w.server())return;
        try{
            var g=actor(w.owner(),w);if(g==null)return;
            var row=snapshot(g,w,"server-tick-post");
            if(SERVER.size()>=1800)throw new IllegalStateException("server snapshot bound");
            if(w!=watch)return;SERVER.add(row);latest=row;
            if(automaticNanos==0&&g.getSourceAutoFormSequence()>0)automaticNanos=System.nanoTime();
        }catch(Throwable e){serverFailure=e.toString();}
    };
    /** Explicit test fault action, deliberately separate from passive readers. */
    private static final Consumer<EntityTickEvent.Post> STALL_ACTION=event->{
        var w=watch;
        if(!observing||w==null||!STALL.equals(scenario)||faultApplied||event.getEntity().level().isClientSide
                ||event.getEntity().getServer()!=w.server()||!event.getEntity().getUUID().equals(w.enemy())
                ||event.getEntity()!=actor(w.enemy(),w))return;
        try{
            var g=actor(w.owner(),w);if(g==null||g.getSourceServerHurtStateRaw()!=2||!g.getMovementFSM().hasPendingReaction()
                    ||g.getMovementFSM().getReactionRequestVersion()<=g.getMovementFSM().getEnteredReactionRequestVersion())return;
            require(launchNanos>0,"fault refused without a real pre-KO missile");
            faultApplied=true;faultBefore=snapshot(g,w,"fault-action-before-owned-server-stall");faultStartedNanos=System.nanoTime();
            long until=faultStartedNanos+6_500_000_000L;
            while(System.nanoTime()<until){java.util.concurrent.locks.LockSupport.parkNanos(until-System.nanoTime());
                if(Thread.currentThread().isInterrupted())throw new IllegalStateException("owned-server fault interrupted");}
            faultFinishedNanos=System.nanoTime();faultAfter=snapshot(g,w,"fault-action-after-owned-server-stall");
        }catch(Throwable e){serverFailure=e.toString();}
    };
    private ArenaNaturalKoTransformClientTest(){}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static UnitEntity owner(){var mc=Minecraft.getInstance();return mc.player!=null&&mc.player.getVehicle() instanceof UnitEntity g
            &&g.getTestFixtureGeneration()==generation?g:null;}
    private static UnitEntity actor(UUID id,Watch w){var e=w.server().overworld().getEntity(id);return e instanceof UnitEntity g?g:null;}
    private static void require(boolean b,String s){if(!b)throw new IllegalStateException(s);}
    private static int i(JsonObject r,String key){return r.get(key).getAsInt();}
    private static String s(JsonObject r,String key){return r.get(key).getAsString();}
    private static JsonObject snapshot(UnitEntity g,Watch w,String phase){
        var row=new JsonObject();row.addProperty("epoch",w.epoch());row.addProperty("uuid",g.getUUID().toString());row.addProperty("phase",phase);
        row.addProperty("nanos",System.nanoTime());row.addProperty("tick",g.level().getGameTime());row.addProperty("entityTick",g.tickCount);
        row.addProperty("unit",g.getUnitId());row.addProperty("origin",g.getModelOriginFormId());row.addProperty("hp",g.getHealth());row.addProperty("sp",g.getSourceSp());
        row.addProperty("status",g.getCurrentSourceUnitStatus().getSourceRaw());row.addProperty("recordRaw",g.getSourceServerHurtStateRaw());
        row.addProperty("recordSince",g.getSourceServerHurtSinceSeconds());row.addProperty("recordNow",g.getSourceServerHurtNowSeconds());row.addProperty("recoverySequence",g.getSourceServerHurtRecoverySequence());
        row.addProperty("reactionStage",g.getSourceReactionStage().name());row.addProperty("counter",g.getSourceReactionOpacityCounter());
        row.addProperty("hitSequence",g.getHitReactionSequence());row.addProperty("stun",g.getSourceMeleeStunAccumulatedRaw());
        row.addProperty("lastStunAppliedRaw",g.getLastStunAppliedRaw());
        row.addProperty("lockedTarget",g.getLockedTargetId());var locked=g.level().getEntity(g.getLockedTargetId());
        row.addProperty("lockedTargetUuid",locked==null?null:locked.getUUID().toString());
        row.addProperty("selected",g.getWeaponSlot());row.addProperty("attack",g.getAttackFSM().getCurrentState().name());
        row.addProperty("movement",g.getMovementFSM().getCurrentState().name());row.addProperty("pending",g.getMovementFSM().hasPendingReaction());
        row.addProperty("requestVersion",g.getMovementFSM().getReactionRequestVersion());row.addProperty("enteredVersion",g.getMovementFSM().getEnteredReactionRequestVersion());
        row.add("clock",GSON.toJsonTree(g.getMovementFSM().getReactionClock()==null?null:g.getMovementFSM().getReactionClock().sample()));
        row.addProperty("autoSequence",g.getSourceAutoFormSequence());row.addProperty("transformAction",g.getTransformAnimationAction());
        row.addProperty("receivedGain",g.getSourceSpReceivedGainRaw());row.addProperty("receivedDamage",g.getSourceSpReceivedDamageRaw());
        row.addProperty("reportedSequence",g.getSourceSpReportedPacketSequence());row.addProperty("reportedGain",g.getSourceSpReportedGainRaw());
        row.add("packet",GSON.toJsonTree(g.getLastSourceNormalDamagePacket()));row.add("position",GSON.toJsonTree(g.position()));
        var enemy=actor(w.enemy(),w);row.addProperty("enemyReady",enemy!=null&&enemy.getWeaponSlot()==2&&enemy.getAttackFSM().getCurrentState()==AttackState.IDLE);
        if(enemy!=null){row.add("enemyPacket",GSON.toJsonTree(enemy.getLastSourceNormalDamagePacket()));row.addProperty("enemyAmmo",enemy.getAttackFSM().getWeaponSlot(2).getAmmoCurrent());}
        var target=actor(w.target(),w);row.addProperty("targetHp",target==null?-1:target.getHealth());
        var flights=g.level().getEntitiesOfClass(ArenaProjectileEntity.class,g.getBoundingBox().inflate(100),p->p.getOwner()==g&&p.getSourceWeaponId()==29036&&p.isMovingDelivery()&&p.getImpactTargetId()<0);
        row.addProperty("missiles",flights.size());var ids=new JsonArray();
        for(var p:flights){var x=new JsonObject();x.addProperty("uuid",p.getUUID().toString());x.addProperty("entity",p.getId());x.add("shot",GSON.toJsonTree(p.getOrdinaryShotKey()));
            // The existing getter reads the common TARGET_ID field, also
            // used by non-funnel homing deliveries. Observation only.
            int deliveryTarget=p.getSourceFunnelTargetId();var targetActor=g.level().getEntity(deliveryTarget);
            x.addProperty("deliveryTarget",deliveryTarget);x.addProperty("deliveryTargetUuid",targetActor==null?null:targetActor.getUUID().toString());
            x.addProperty("farTargetAuthenticated",targetActor!=null&&w.target().equals(targetActor.getUUID()));ids.add(x);}
        row.add("missileIdentities",ids);
        if(w==watch&&launchNanos==0&&!flights.isEmpty()){firstObservedFlights=ids.deepCopy();launchNanos=System.nanoTime();}
        if(w==watch&&g.getSourceAutoFormSequence()>0&&g.getSourceReactionStage()==SourceReactionTimeline.Stage.DETACHED)detachedObserved=true;
        return row;
    }
    private static void observe(SourceCombatEventObservation.Event event){
        var w=watch;if(!observing||w==null||!"server".equals(event.side())||!w.server().isSameThread())return;
        boolean incoming=w.enemy().equals(event.subject())&&event.stage().equals("server-contact-result")
                &&event.contact()!=null&&event.contact().shot().weaponId()==45433&&event.contact().targetUuid().equals(w.owner());
        if(!w.owner().equals(event.subject())&&!incoming)return;
        try{
            var g=actor(w.owner(),w);if(g==null)return;
            var row=snapshot(g,w,event.stage());row.add("event",GSON.toJsonTree(event));
            if(EVENTS.size()>=5000)throw new IllegalStateException("source event bound");
            if(w!=watch)return;EVENTS.add(row);
            if(koEntryNanos==0&&event.stage().equals("server-reaction-move-entry")&&g.getCurrentSourceUnitStatus()==SourceUnitHurtState.KNOCKDOWN){
                koEntrySp=g.getSourceSp();enteredKoContact=event.contact();koEntryNanos=System.nanoTime();
            }
            if(incoming){INCOMING_KEYS.add(event.contact());INCOMING.add(row.deepCopy());}
            boolean exactContact=event.contact()!=null&&event.contact().shot().weaponId()==29036&&event.contact().targetUuid().equals(w.target());
            if(exactContact&&event.stage().equals("server-ordinary-contact-before-sp")&&outgoingContactNanos==0){
                observedContact=event.contact();contactBeforeSp=((Number)event.values().get("spBefore")).intValue();outgoingContactNanos=System.nanoTime();
            }
            if(exactContact&&event.contact().equals(observedContact)&&event.stage().equals("server-ordinary-contact-after-sp")&&outgoingAfterSpNanos==0){
                require(contactBeforeSp==((Number)event.values().get("spBefore")).intValue(),"contact SP receipt does not pair");
                contactAfterSp=((Number)event.values().get("spAfter")).intValue();outgoingAfterSpNanos=System.nanoTime();
            }
            if(exactContact&&event.contact().equals(observedContact)&&event.stage().equals("server-contact-result")&&outgoingResultNanos==0){
                outgoingResultAdmitted=Boolean.TRUE.equals(event.values().get("damageAdmitted"));
                outgoingHpBefore=((Number)event.values().get("targetHpBefore")).floatValue();outgoingHpAfter=((Number)event.values().get("targetHpAfter")).floatValue();
                outgoingResultNanos=System.nanoTime();
            }
            if(automaticNanos==0&&g.getSourceAutoFormSequence()>0)automaticNanos=System.nanoTime();
        }catch(Throwable e){if(w==watch)serverFailure=e.toString();}
    }
    public static void resetForBatch(){
        cleanup();epoch++;watch=null;latest=null;serverFailure=failure="";launchNanos=koEntryNanos=outgoingContactNanos=outgoingAfterSpNanos=outgoingResultNanos=automaticNanos=0;
        koEntrySp=contactBeforeSp=contactAfterSp=-1;observedContact=enteredKoContact=null;
        outgoingResultAdmitted=false;outgoingHpBefore=outgoingHpAfter=Float.NaN;
        faultApplied=detachedObserved=false;faultStartedNanos=faultFinishedNanos=closeFenceNanos=0;faultBefore=faultAfter=null;
        stage=ticks=total=generation=stable=strideTicks=lockRequestedTick=0;ownerId=targetId=-1;closing=done=lockRequested=false;
        setup=null;action=null;closeFence=null;archiveDrain=null;archive=null;closedSubscription=null;strafeStart=strafeMidpoint=leftDisplacement=rightDisplacement=null;setupReceipt=null;
        authenticatedLock=null;firstObservedFlights=null;
        SERVER.clear();EVENTS.clear();INCOMING.clear();INCOMING_KEYS.clear();INPUTS.clear();FRAMES.clear();FAULT_WAIT_FRAMES.clear();ARTIFACTS.clear();ENCODED.clear();
        scenario=System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"");output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/natural-ko-form-")+UUID.randomUUID());
    }
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static boolean cleanupIncomplete(){return archive!=null&&!archive.terminated()||closeFence!=null&&!closeFence.isDone();}
    public static void cleanup(){
        observing=false;NeoForge.EVENT_BUS.unregister(POST);NeoForge.EVENT_BUS.unregister(STALL_ACTION);registered=false;
        if(subscription!=null){closedSubscription=subscription;subscription.close();subscription=null;}
        ArenaRuntimeTests.releasePrimaryAttack();var mc=Minecraft.getInstance();
        ArenaKeyboardFixture.key(mc.options.keyLeft.getKey().getValue(),GLFW.GLFW_RELEASE);ArenaKeyboardFixture.key(mc.options.keyRight.getKey().getValue(),GLFW.GLFW_RELEASE);
        if(lockRequested)while(mc.options.keyPickItem.consumeClick()){}
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
        if(oldCamera!=null){mc.options.setCameraType(oldCamera);oldCamera=null;}
        if(archive!=null&&archiveDrain==null)archiveDrain=archive.finish(()->0);
    }
    private static void next(int value){stage=value;ticks=0;}
    private static void requireIncomingContacts(){
        var w=watch;require(w!=null&&INCOMING.size()==2&&INCOMING_KEYS.size()==2,"one public action did not yield exactly two incoming results");
        for(int member=0;member<2;member++){
            var key=INCOMING_KEYS.get(member);var row=INCOMING.get(member);var values=row.getAsJsonObject("event").getAsJsonObject("values");
            require(key.shot().ownerUuid().equals(w.enemy())&&key.targetUuid().equals(w.owner())&&key.shot().weaponId()==45433
                    &&key.shot().origin()==OrdinaryShotKey.Origin.DELIVERY&&key.shot().memberIndex()==member&&key.ordinal()==1,
                    "incoming result is not the exact authored muzzle member");
            require(values.get("damageAdmitted").getAsBoolean()&&values.get("targetHpAfter").getAsFloat()<values.get("targetHpBefore").getAsFloat(),
                    "incoming member did not admit actual HP damage");
            require(i(row,"lastStunAppliedRaw")==500&&i(row,"stun")== (member==0?500:0)&&i(row,"hitSequence")==member+1,
                    "incoming members did not each apply stun500 with genuine threshold reset");
            require(row.get("nanos").getAsLong()>launchNanos&&row.get("nanos").getAsLong()<koEntryNanos,
                    "incoming member result did not lie between actual missile flight and KO entry");
        }
        var first=INCOMING_KEYS.getFirst();var second=INCOMING_KEYS.getLast();
        require(first.shot().actionSequence()>0&&first.shot().actionSequence()==second.shot().actionSequence()
                &&!first.shot().releaseUuid().equals(second.shot().releaseUuid())&&second.equals(enteredKoContact),
                "incoming releases did not share one action with distinct authored deliveries/second-member KO");
    }
    private static int direction(UnitEntity attacker,UnitEntity victim){
        Vec3 a=attacker.getLookAngle(),v=victim.getLookAngle();
        return SourceShieldHitResolver.classify(new SourceShieldHitResolver.Vector3(v.x,0,v.z),new SourceShieldHitResolver.Vector3(a.x,0,a.z),
                new SourceShieldHitResolver.Vector3(victim.getX(),victim.getY(),victim.getZ()),new SourceShieldHitResolver.Vector3(attacker.getX(),attacker.getY(),attacker.getZ()));
    }
    private static NaturalKoSpBudget.Packet packet(UnitEntity from,UnitEntity to,int slot,int direction){
        var weapon=from.getAttackFSM().getWeaponSlot(slot);var p=weapon.getSourceProfile();
        require(from.getSourceEquipmentSkillId()==0&&from.getSourceCustomMovementSkillIds().isEmpty()&&to.getSourceCustomMovementSkillIds().isEmpty(),"budget requires ordinary empty equipment/CS");
        require(from.getSourceAttackSkillModifiers(slot).damageAddRaw()==0&&to.getSourceUnitSpCase3BonusRaw()==0&&!to.isSourceUnitSkillActive(70011),"budget modifier/SP branch changed");
        int mode=SourceEquipmentSkillRegistry.resolveSniperManualPacketDamage(0,from.getHealth(),from.getMaxHealth(),0,false,true,direction).modeRaw();
        return new NaturalKoSpBudget.Packet(ArenaStatAdapter.toSourceDamage(weapon.getDamageForCombo(0)),from.getUnitAttack(),to.getUnitDefense(),from.getSourceDamageAffinity(to),
                to.getSourceUnitSkillResistance(),weapon.getHitType().getSourceRaw(),p.rangeTypeRaw(),p.pierceRate(),mode);
    }
    private static void aimEnemy(UnitEntity enemy,UnitEntity own){
        var p=own.getUnitDefinition().getSourceMovementProfile();var sphere=SourceMeleeCollision.resolveTargetUnitSphere(own.position(),p.unitScaleRaw25B(),p.unitExtentRaw31E(),p.unitCollisionCenterYRaw322());
        var d=sphere.center().subtract(enemy.getEyePosition());enemy.setYRot((float)Math.toDegrees(Math.atan2(-d.x,d.z)));
        enemy.setXRot((float)-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z))));
    }
    private static void requestEnemyAttack(String phase){
        var w=watch;require(w!=null,"missing exact scene");var future=new CompletableFuture<Void>();action=future;
        w.server().execute(()->{try{var own=actor(w.owner(),w);var enemy=actor(w.enemy(),w);require(own!=null&&enemy!=null&&w==watch,"lost source scene");
            aimEnemy(enemy,own);require(direction(enemy,own)==1,"opponent no longer source CLASS1");
            require(enemy.getWeaponSlot()==2&&enemy.getAttackFSM().getCurrentState()==AttackState.IDLE,"opponent not ready for literal queued shot");
            enemy.getAttackFSM().tryAttack(2);future.complete(null);
        }catch(Throwable e){future.completeExceptionally(e);}});
        var row=new JsonObject();row.addProperty("phase",phase);row.addProperty("driver","scripted-opponent-public-tryAttack-not-direct-hit");row.addProperty("nanos",System.nanoTime());INPUTS.add(row);
    }
    private static boolean aimLocal(UnitEntity own){
        var mc=Minecraft.getInstance();if(!(mc.level.getEntity(targetId) instanceof UnitEntity victim))return false;
        var p=victim.getUnitDefinition().getSourceMovementProfile();var sphere=SourceMeleeCollision.resolveTargetUnitSphere(victim.position(),p.unitScaleRaw25B(),p.unitExtentRaw31E(),p.unitCollisionCenterYRaw322());
        var camera=mc.gameRenderer.getMainCamera();var d=sphere.center().subtract(camera.getPosition());var forward=new Vec3(camera.getLookVector());double along=d.dot(forward);
        if(along>0&&d.subtract(forward.scale(along)).length()<sphere.radiusBlocks()*.25)return true;
        double yaw=Math.toDegrees(Math.atan2(-d.x,d.z)),pitch=-Math.toDegrees(Math.atan2(d.y,Math.hypot(d.x,d.z)));
        var mouse=dev.capsulearena.client.camera.SourceMouseProfile.load();double scale=own.getSourceCameraInputScale()*(mouse.mouseSettingRaw208()*30.0+150.0)*.75;
        int dx=(int)Math.round(Math.toRadians(net.minecraft.util.Mth.wrapDegrees((float)(yaw-camera.getYRot())))*scale);
        int dy=(int)Math.round(Math.toRadians(pitch-camera.getXRot())*scale);
        ((dev.capsulearena.client.camera.SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(dx,dy,1.0/60.0);return false;
    }
    public static Integer tick(){
        if(done)return failure.isEmpty()?0:1;
        if(closing)return finish();
        try{
            require(++total<1100,"natural KO/form timeout stage="+stage+" latest="+latest);ticks++;
            require(failure.isEmpty(),failure);
            require(serverFailure.isEmpty(),serverFailure);if(action!=null){if(!action.isDone())return null;action.join();action=null;}
            var mc=Minecraft.getInstance();
            if(stage==0){var request=new BareMetalCombatFixturePayload("10242","homing_missile");generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;}
            var own=owner();if(own==null||!own.hasAppliedUnitDefinition())return null;
            if(stage==1&&ticks>=16){
                var targets=mc.level.getEntitiesOfClass(UnitEntity.class,own.getBoundingBox().inflate(100),g->g!=own);
                require(targets.size()==1,"ambiguous original missile target");targetId=targets.getFirst().getId();ownerId=own.getId();
                oldCamera=mc.options.getCameraType();mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(dev.capsulearena.client.camera.SourceMouseProfile.load());
                subscription=SourceCombatEventObservation.observe(ArenaNaturalKoTransformClientTest::observe);
                NeoForge.EVENT_BUS.addListener(POST);NeoForge.EVENT_BUS.addListener(STALL_ACTION);registered=true;
                var future=new CompletableFuture<JsonObject>();setup=future;UUID uuid=own.getUUID(),targetUuid=targets.getFirst().getUUID();
                mc.getSingleplayerServer().execute(()->{try{
                    var server=mc.getSingleplayerServer();var level=server.overworld();var g=(UnitEntity)level.getEntity(uuid);var target=(UnitEntity)level.getEntity(targetUuid);
                    ArenaTestFixtures.requireDedicatedWorld(level);
                    require(g!=null&&target!=null&&ArenaTestFixtures.owns(g)&&ArenaTestFixtures.owns(target),"lost owned source fixture");
                    var enemy=ModEntities.UNIT_ENTITY.get().create(level);require(enemy!=null,"enemy factory refused");enemy.setUnitId("20028");
                    enemy.setPos(g.getX()+8,g.getY(),g.getZ()+20);enemy.addTag(ArenaTestFixtures.TAG);enemy.setNoAi(true);enemy.setNoGravity(false);
                    require(level.addFreshEntity(enemy),"enemy scene admission refused");aimEnemy(enemy,g);
                    g.setHealth(g.getMaxHealth()*.6f);target.setNoGravity(false);
                    require(direction(enemy,g)==1&&direction(g,target)==2,"source geometry classifier changed");
                    require(!SourceShieldHitResolver.passiveShieldAccepts(g.getAttackFSM().getGuardSystem().getSourceProfile(),2,1,WeaponHitType.BEAM_ENERGY),"unexpected incoming passive shield");
                    require(!SourceShieldHitResolver.passiveShieldAccepts(target.getAttackFSM().getGuardSystem().getSourceProfile(),target.getWeaponSlot(),2,WeaponHitType.PROJECTILE_PHYSICAL),"unexpected target passive shield");
                    require(g.resolveSourceTargetStun(500)==500,"source stun500 does not reach the common accumulator unchanged");
                    var budget=NaturalKoSpBudget.resolve(packet(enemy,g,2,1),packet(g,target,2,2),10000);
                    g.setSourceSpForTest(budget.initialSp());enemy.getAttackFSM().trySelectWeapon(2);
                    var w=new Watch(epoch,g.getUUID(),targetUuid,enemy.getUUID(),server);watch=w;subscription.watch(g.getUUID());subscription.watch(enemy.getUUID());observing=true;
                    var result=new JsonObject();result.add("budget",GSON.toJsonTree(budget));result.addProperty("syntheticInitialHpSp",true);result.addProperty("hp",g.getHealth());result.addProperty("sp",g.getSourceSp());
                    result.addProperty("incomingDirection",direction(enemy,g));result.addProperty("outgoingDirection",direction(g,target));result.addProperty("tick",level.getGameTime());future.complete(result);
                }catch(Throwable e){future.completeExceptionally(e);}});
                ArenaKeyboardFixture.tapSlot(2);next(2);return null;
            }
            // Setup can fail before it enables observers, so do not wait for
            // a snapshot that this failure can never produce.
            if(setup!=null&&setup.isDone())setupReceipt=setup.join();
            var sample=latest;if(sample==null)return null;
            if(stage==2){if(!setup.isDone())return null;setupReceipt=setup.join();
                if(i(sample,"selected")!=2||!s(sample,"attack").equals("IDLE")||!sample.get("enemyReady").getAsBoolean()||ticks<12||!aimLocal(own))return null;
                require(i(sample,"hitSequence")==0&&i(sample,"stun")==0&&i(sample,"status")==1&&i(sample,"autoSequence")==0,
                        "incoming contacts preceded the real missile launch");
                var w=watch;require(w!=null,"missing exact far-target watch");
                if(!lockRequested){
                    require(own.getLockedTargetId()<0&&i(sample,"lockedTarget")<0,"unexpected pre-existing fixture lock");
                    var lock=new JsonObject();lock.addProperty("phase","local-real-keyPickItem-lock-C2S");lock.addProperty("nanos",System.nanoTime());
                    lock.addProperty("wantedTargetId",targetId);lock.addProperty("wantedTargetUuid",w.target().toString());INPUTS.add(lock);
                    KeyMapping.click(mc.options.keyPickItem.getKey());lockRequested=true;lockRequestedTick=total;return null;
                }
                require(total-lockRequestedTick<80,"real lock C2S/S2C setup acknowledgement timeout");
                if(own.getLockedTargetId()<0||i(sample,"lockedTarget")<0)return null;
                var locked=mc.level.getEntity(own.getLockedTargetId());
                require(own.getLockedTargetId()==targetId&&i(sample,"lockedTarget")==targetId&&locked!=null&&w.target().equals(locked.getUUID())
                        &&s(sample,"lockedTargetUuid").equals(w.target().toString()),"real lock did not acknowledge exact watched far target");
                authenticatedLock=new JsonObject();authenticatedLock.addProperty("nanos",System.nanoTime());authenticatedLock.addProperty("targetId",targetId);
                authenticatedLock.addProperty("targetUuid",locked.getUUID().toString());authenticatedLock.add("serverSnapshot",sample.deepCopy());
                var row=new JsonObject();row.addProperty("phase","local-real-key3-primary-C2S");row.addProperty("nanos",System.nanoTime());row.add("before",sample.deepCopy());INPUTS.add(row);
                ArenaRuntimeTests.pressPrimaryAttack(4);next(4);return null;
            }
            if(stage==4){
                if(ticks>=5)ArenaRuntimeTests.releasePrimaryAttack();
                require(ticks<80,"real moving weapon29036 launch was not observed within setup budget");
                require(outgoingContactNanos==0,"missile contacted before an entered enemy KO; fixture ordering not reproduced");
                if(i(sample,"missiles")<=0)return null;
                require(firstObservedFlights!=null&&!firstObservedFlights.isEmpty(),"missing first observed flight identity");
                for(var flight:firstObservedFlights)require(flight.getAsJsonObject().get("farTargetAuthenticated").getAsBoolean(),"first homing delivery did not own the watched far target");
                for(var flight:sample.getAsJsonArray("missileIdentities"))require(flight.getAsJsonObject().get("farTargetAuthenticated").getAsBoolean(),"moving homing delivery target drifted before enemy action");
                // 45433 has one authored frame10 message1, with TWO damaging
                // muzzle members mega01/mega02. It is one public action, not
                // a one-contact prime followed by a second action.
                requestEnemyAttack("one-real-dual-muzzle-action-crosses-stun1000");next(5);return null;
            }
            if(stage==5){
                ArenaRuntimeTests.releasePrimaryAttack();
                if(i(sample,"autoSequence")>0){require(launchNanos>0&&koEntryNanos>launchNanos&&outgoingContactNanos>koEntryNanos,"automatic form did not follow actual entered KO then delayed contact");
                    require(automaticNanos>=outgoingContactNanos,"automatic notification predates exact delayed contact");
                    require(koEntrySp<10000&&contactBeforeSp<10000&&contactBeforeSp>=0&&contactAfterSp>=10000&&outgoingAfterSpNanos>outgoingContactNanos,
                            "SP did not cross the threshold at the paired delayed contact");
                    require(outgoingResultNanos>=outgoingAfterSpNanos&&outgoingResultAdmitted&&outgoingHpAfter<outgoingHpBefore,
                            "paired delayed contact did not complete admitted recipient HP damage after SP");}
                if(!s(sample,"unit").equals("10243")||!own.getUnitId().equals("10243")||!own.getTransformAnimationAction().isBlank())return null;
                requireIncomingContacts();
                require(i(sample,"autoSequence")==1&&detachedObserved&&!own.isSourceReactionMovementLocked(),"automatic form did not retire real falling/held owner");
                if(STALL.equals(scenario))require(faultApplied,"fault boundary was never admitted");
                strafeStart=own.position();ArenaKeyboardFixture.key(mc.options.keyLeft.getKey().getValue(),GLFW.GLFW_PRESS);next(6);return null;
            }
            if(stage==6){
                if(++strideTicks==10){strafeMidpoint=own.position();leftDisplacement=strafeMidpoint.subtract(strafeStart);
                    require(leftDisplacement.horizontalDistance()>.15,"actual left input did not move");
                    ArenaKeyboardFixture.key(mc.options.keyLeft.getKey().getValue(),GLFW.GLFW_RELEASE);ArenaKeyboardFixture.key(mc.options.keyRight.getKey().getValue(),GLFW.GLFW_PRESS);}
                if(strideTicks<20)return null;ArenaKeyboardFixture.key(mc.options.keyRight.getKey().getValue(),GLFW.GLFW_RELEASE);
                rightDisplacement=own.position().subtract(strafeMidpoint);
                require(rightDisplacement.horizontalDistance()>.15&&leftDisplacement.x*rightDisplacement.x+leftDisplacement.z*rightDisplacement.z<0,
                        "actual right input did not produce opposite horizontal displacement");next(7);return null;
            }
            if(stage==7){
                if(i(sample,"recordRaw")==1&&i(sample,"recordSince")==0&&i(sample,"recoverySequence")>0&&i(sample,"status")==2&&s(sample,"reactionStage").equals("DETACHED")){
                    if(++stable>=16)throw new IllegalStateException("persistent status2/DETACHED after actual watchdog cleared server record; controlledFault="+STALL.equals(scenario));
                    return null;
                }
                if(i(sample,"status")!=1||own.getCurrentSourceUnitStatus()!=SourceUnitHurtState.NORMAL||Math.abs(UnitMeshRenderer.lastRenderedHurtOpacity368(ownerId)-1)>1e-6f){stable=0;return null;}
                require(s(sample,"unit").equals("10243")&&i(sample,"recordRaw")==1&&i(sample,"recoverySequence")>0,"natural detached recovery did not use actual watchdog NORMAL");
                if(++stable<12)return null;
                for(String d:new String[]{"left","right"}){
                    var draws=FRAMES.stream().filter(f->f.get("input").getAsString().equals(d)&&f.get("slot").getAsString().equals(d.equals("left")?"RUN_LEFT":"RUN_RIGHT")
                            &&f.get("status").getAsInt()==2&&f.get("opacity368").getAsFloat()>.01f&&f.get("opacity368").getAsFloat()<.99999f).toList();
                    require(draws.size()>=2&&draws.stream().map(f->f.get("frame").getAsFloat()).distinct().count()>1,
                            "actual blinking form strafe lacks advancing directional animation: "+d);
                }
                return finish();
            }
        }catch(Throwable e){if(failure.isEmpty())failure=e.toString();return finish();}
        return null;
    }
    public static void afterWorldFrame(){
        if(!observing||closing||!handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        var g=owner();var w=watch;if(g==null||w==null||!g.getUUID().equals(w.owner()))return;var clock=UnitMeshRenderer.modelFrameClockProbe(g);
        if(clock==null||clock.hostFrame()!=UnitMeshRenderer.worldModelFrameSerial())return;
        try{
            require(FRAMES.size()+FAULT_WAIT_FRAMES.size()<1400,"actual world-frame bound");
            if(archive==null)archive=new BoundedFrameArchive<>(output.resolve("world-frames.zip"),
                    LosslessFastPng.profiledEncoder(com.mojang.blaze3d.platform.NativeImage::getWidth,
                            com.mojang.blaze3d.platform.NativeImage::getHeight,com.mojang.blaze3d.platform.NativeImage::getPixelsRGBA),
                    1400,128,224L*1024*1024,256L*1024*1024);
            var row=new JsonObject();row.addProperty("epoch",w.epoch());row.addProperty("uuid",g.getUUID().toString());row.addProperty("entity",g.getId());
            row.addProperty("nanos",System.nanoTime());row.addProperty("worldFrame",clock.hostFrame());
            row.addProperty("tick",g.level().getGameTime());row.addProperty("unit",g.getUnitId());row.addProperty("status",g.getCurrentSourceUnitStatus().getSourceRaw());
            row.addProperty("reactionStage",g.getSourceReactionStage().name());row.addProperty("counter",g.getSourceReactionOpacityCounter());row.addProperty("stage",stage);
            row.addProperty("input",Minecraft.getInstance().options.keyLeft.isDown()?"left":Minecraft.getInstance().options.keyRight.isDown()?"right":"none");
            row.addProperty("slot",String.valueOf(UnitMeshRenderer.lastRenderedAnimationSlot(ownerId)));row.addProperty("frame",UnitMeshRenderer.lastRenderedAnimationFrame(ownerId));
            row.addProperty("opacity368",UnitMeshRenderer.lastRenderedHurtOpacity368(ownerId));row.addProperty("opacity388",UnitMeshRenderer.lastRenderedStealthAlpha(ownerId));
            row.addProperty("resolvedBody",UnitMeshRenderer.lastResolvedBodyUnit(ownerId));row.add("position",GSON.toJsonTree(g.position()));row.add("playback",GSON.toJsonTree(UnitMeshRenderer.lastPlaybackAdvance(g)));
            // Omit PNG encoding ONLY in the interior of the explicit injected
            // pre-KO wait. The stall lasts at least6500ms; this500..5500ms
            // subset cannot contain entered KO. Keep every model-frame row,
            // plus dense PNGs at both fault edges and every post-KO frame.
            long captureNanos=row.get("nanos").getAsLong(),faultAge=captureNanos-faultStartedNanos;
            if(STALL.equals(scenario)&&faultApplied&&faultStartedNanos>0&&faultFinishedNanos==0&&koEntryNanos==0
                    &&faultAge>=500_000_000L&&faultAge<5_500_000_000L){
                row.addProperty("captureDisposition","declared-pre-ko-fault-interior-telemetry-only");
                row.addProperty("faultStartObservedNanos",faultStartedNanos);row.addProperty("koEntryObservedNanos",koEntryNanos);
                FAULT_WAIT_FRAMES.add(row);return;
            }
            row.addProperty("pngEntry",String.format(Locale.ROOT,"%05d.png",FRAMES.size()));
            var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
            if(image.getWidth()!=854||image.getHeight()!=480){image.close();throw new IllegalStateException("actual framebuffer must remain854x480");}
            row.addProperty("width",image.getWidth());row.addProperty("height",image.getHeight());
            require(archive.submit(image,(long)image.getWidth()*image.getHeight()*4,f->ENCODED.put(f.file(),f)),"archive refused actual world frame");FRAMES.add(row);
        }catch(Throwable e){if(failure.isEmpty())failure="actual world capture: "+e;}
    }
    private static Integer finish(){
        if(!closing){closing=true;cleanup();var future=new CompletableFuture<Long>();closeFence=future;
            var server=Minecraft.getInstance().getSingleplayerServer();if(server==null)future.completeExceptionally(new IllegalStateException("server disappeared before observation drain"));else server.execute(()->future.complete(System.nanoTime()));return null;}
        if(!closeFence.isDone()||archiveDrain!=null&&(!archiveDrain.isDone()||!archive.terminated()))return null;
        try{
            closeFenceNanos=closeFence.join();if(archiveDrain!=null)archiveDrain.join();
            require(serverFailure.isEmpty(),serverFailure);require(closedSubscription==null||closedSubscription.failures()==0,"source observer delivery failure");
            if(archive!=null){var state=archive.snapshot();
                // Accepted prefix evidence must retain its hashes/profiling
                // even when a later admission fails. This never clears that
                // failure or upgrades an incomplete capture to PASS.
                for(var frame:FRAMES){var encoded=ENCODED.get(frame.get("pngEntry").getAsString());
                    require(encoded!=null,"accepted frame callback missing");frame.addProperty("pngSha256",encoded.sha256());
                    frame.add("encoding",GSON.toJsonTree(encoded));}
                require(state.failure().isEmpty()&&state.pending()==0&&state.submitted()==FRAMES.size()&&state.written()==FRAMES.size()&&ENCODED.size()==FRAMES.size(),"incomplete bounded archive: "+state);}
        }catch(Throwable e){if(failure.isEmpty())failure="diagnostic drain: "+e;}
        try{if(archive!=null){require(Files.isRegularFile(output.resolve("world-frames.zip")),"drained frame archive file is missing");
                artifact(output.resolve("world-frames.zip"),"actual-natural-ko-world-window");}}
        catch(Throwable e){if(failure.isEmpty())failure="frame artifact persistence: "+e;}
        try{
            Files.createDirectories(output);
            var row=new JsonObject();row.addProperty("scenario",scenario);row.addProperty("passed",failure.isEmpty());row.addProperty("failure",failure);row.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            var w=watch;if(w!=null){row.addProperty("caseEpoch",w.epoch());row.addProperty("ownerUuid",w.owner().toString());row.addProperty("targetUuid",w.target().toString());row.addProperty("enemyUuid",w.enemy().toString());}
            row.addProperty("scope","synthetic initial HP/SP/arena; actual local KeyMapping/C2S missile, scripted opponent public FSM shots/collisions, actual SP/KO/automatic form/render; optional owned-server6500ms fault; not original pixels/PCM or ordinary-blink causal proof");
            row.add("setup",setupReceipt);row.add("inputs",GSON.toJsonTree(INPUTS));row.add("serverSamples",GSON.toJsonTree(SERVER));row.add("sourceEvents",GSON.toJsonTree(EVENTS));row.add("worldFrames",GSON.toJsonTree(FRAMES));
            row.add("authenticatedLock",authenticatedLock);row.add("firstObservedFlights",firstObservedFlights);
            row.add("faultWaitWorldFrames",GSON.toJsonTree(FAULT_WAIT_FRAMES));
            row.addProperty("capturePolicy","dense-png-except-declared500to5500ms-interior-of-owned6500ms-pre-ko-fault; every-model-frame-telemetry-retained");
            row.add("incomingContacts",GSON.toJsonTree(INCOMING));row.add("koEntryContact",GSON.toJsonTree(enteredKoContact));
            row.addProperty("expectedFramebufferWidth",854);row.addProperty("expectedFramebufferHeight",480);
            row.addProperty("launchNanos",launchNanos);row.addProperty("koEntryNanos",koEntryNanos);row.addProperty("outgoingContactNanos",outgoingContactNanos);row.addProperty("automaticNanos",automaticNanos);
            row.addProperty("outgoingAfterSpNanos",outgoingAfterSpNanos);row.addProperty("outgoingResultNanos",outgoingResultNanos);
            row.addProperty("outgoingResultAdmitted",outgoingResultAdmitted);
            if(Float.isFinite(outgoingHpBefore))row.addProperty("outgoingHpBefore",outgoingHpBefore);else row.add("outgoingHpBefore",JsonNull.INSTANCE);
            if(Float.isFinite(outgoingHpAfter))row.addProperty("outgoingHpAfter",outgoingHpAfter);else row.add("outgoingHpAfter",JsonNull.INSTANCE);
            row.addProperty("koEntrySp",koEntrySp);row.addProperty("contactBeforeSp",contactBeforeSp);row.addProperty("contactAfterSp",contactAfterSp);row.add("contactKey",GSON.toJsonTree(observedContact));
            row.add("leftDisplacement",GSON.toJsonTree(leftDisplacement));row.add("rightDisplacement",GSON.toJsonTree(rightDisplacement));
            row.addProperty("detachedObserved",detachedObserved);
            row.addProperty("controlledServerFault",STALL.equals(scenario));row.addProperty("faultApplied",faultApplied);row.addProperty("faultStartedNanos",faultStartedNanos);row.addProperty("faultFinishedNanos",faultFinishedNanos);row.add("faultBefore",faultBefore);row.add("faultAfter",faultAfter);
            row.addProperty("serverCloseFenceNanos",closeFenceNanos);row.addProperty("serverObserverFailure",serverFailure);row.addProperty("sourceObserverFailures",closedSubscription==null?0:closedSubscription.failures());
            row.addProperty("ordinaryPersistentBlinkRootCauseProven",false);row.addProperty("allKnownBugsClosed",false);row.addProperty("fullVideoDelivered",false);
            if(archive!=null)row.add("archive",GSON.toJsonTree(archive.snapshot()));var path=output.resolve("receipt.json");Files.writeString(path,GSON.toJson(row)+"\n",StandardOpenOption.CREATE_NEW);artifact(path,"actual-natural-ko-transform-trace");
        }catch(Throwable e){if(failure.isEmpty())failure="evidence persistence: "+e;}
        done=true;watch=null;return failure.isEmpty()?0:1;
    }
    private static void artifact(Path path,String kind)throws Exception{var row=new JsonObject();row.addProperty("path",root().relativize(path).toString().replace('\\','/'));row.addProperty("kind",kind);
        row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(row);}
}
