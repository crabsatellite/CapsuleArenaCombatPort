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
import dev.capsulearena.combat.SourceFunnelState;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.client.renderer.ArenaProjectileRenderer;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.BareMetalMovementLoadoutPayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.util.concurrent.CompletableFuture;

/** Actual launch -> scene target loss -> native Ready -> new pilot acquisition. */
public final class ArenaFunnelReadyClientTest {
    public static final String SCENARIO="runtime_input_funnel_ready_reacquire";
    private static int stage,ticks,failures,generation,ownerId,actorId,ammoBefore,aimTicks,activeSounds;
    private static volatile int targetId,replacementId,lossAttacks;
    private static int readyStartActorTick,readySamples,reacquireWaitDraws,newAttackDraws;
    private static boolean done;
    private static volatile ArenaProjectileEntity serverActor;
    private static CompletableFuture<Sample> pending;
    private static JsonArray trace;
    private static Path output;
    private static SourceMouseProfile mouse;
    private static final ArrayList<JsonObject> ARTIFACTS=new ArrayList<>();
    private static final java.util.Queue<net.minecraft.client.resources.sounds.SoundInstance> SOUNDS=new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> AUDIO=e->{
        if(active() &&e.getSound().getLocation().getNamespace().equals(ContentIdentity.namespace()))SOUNDS.add(e.getSound());
    };
    private ArenaFunnelReadyClientTest() {}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void resetForBatch(){
        stage=ticks=failures=aimTicks=activeSounds=readySamples=reacquireWaitDraws=newAttackDraws=0;
        ownerId=actorId=targetId=replacementId=-1;lossAttacks=0;readyStartActorTick=-1;done=false;pending=null;serverActor=null;
        trace=new JsonArray();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/funnel-ready-")+UUID.randomUUID());ARTIFACTS.clear();SOUNDS.clear();
        mouse=SourceMouseProfile.load();ArenaMouseInputController.beginDeterministicTest(mouse);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(AUDIO);
    }
    /** Scene arrangement only; never changes actor target, state, damage or RNG. */
    public static void arrange(UnitEntity owner,String request){
        if(owner.getId()!=ownerId ||!ArenaTestFixtures.owns(owner))throw new IllegalStateException("foreign Ready scene owner");
        var level=owner.level();
        if(request.equals("funnel-ready:loss")){
            var a=level.getEntity(actorId);var target=level.getEntity(targetId);
            if(!(a instanceof ArenaProjectileEntity actor) ||actor.getOwner()!=owner ||!ArenaTestFixtures.owns(actor)
                    ||!(target instanceof UnitEntity) ||!ArenaTestFixtures.owns(target))throw new IllegalStateException("Ready loss needs owned actual actor/pilot");
            lossAttacks=actor.getSourceFunnelAttackCount();target.discard();
        }else if(request.equals("funnel-ready:new-target")){
            var target=dev.capsulearena.ModEntities.UNIT_ENTITY.get().create(level);if(target==null)throw new IllegalStateException("Ready replacement creation");
            target.setUnitId("10001");target.setPos(owner.getX(),owner.getY(),owner.getZ()+20);
            target.addTag(ArenaTestFixtures.TAG);
            if(!level.addFreshEntity(target))throw new IllegalStateException("Ready replacement registration");
            replacementId=target.getId();
        }
    }
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try {
            if(++ticks>360)throw new IllegalStateException("Ready scene timeout stage="+stage);
            var owner=current();
            if(stage==0){var req=new BareMetalCombatFixturePayload("10238","funnel_lifecycle");generation=req.generation();PacketDistributor.sendToServer(req);next(1);return null;}
            if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(stage==1){
                var target=mc.level.getEntitiesOfClass(UnitEntity.class,owner.getBoundingBox().inflate(40),g->g!=owner&&g.isAlive()&&g.hasAppliedUnitDefinition()).stream().findFirst();
                if(target.isEmpty()||target.get().getHealth()!=480)return null;
                ownerId=owner.getId();targetId=target.get().getId();ArenaKeyboardFixture.tapSlot(2);next(2);return null;
            }
            if(stage==2){
                if(owner.getWeaponSlot()!=2||owner.getSyncedAttackFsmState()!=AttackState.IDLE||ticks<15)return null;
                var target=(UnitEntity)mc.level.getEntity(targetId);var camera=mc.gameRenderer.getMainCamera();
                Vec3 d=target.getSourceCombatOrigin().subtract(camera.getPosition());
                float yaw=(float)Math.toDegrees(Math.atan2(-d.x,d.z)),pitch=(float)-Math.toDegrees(Math.atan2(d.y,d.horizontalDistance()));
                float dyaw=Mth.wrapDegrees(yaw-camera.getYRot()),dpitch=pitch-camera.getXRot();
                double denominator=owner.getSourceCameraInputScale()*(mouse.mouseSettingRaw208()*30+150);
                int dx=(int)Math.round(Math.toRadians(dyaw)*denominator*.75),dy=(int)Math.round(Math.toRadians(dpitch)*denominator*.75);
                ((SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(dx,mouse.invertMouseY()?-dy:dy,1.0/60);
                aimTicks=Math.abs(dyaw)<.5&&Math.abs(dpitch)<.5?aimTicks+1:0;if(aimTicks<3)return null;
                ammoBefore=owner.getSyncedWeaponHudAmmoCurrent(2);ArenaRuntimeTests.pressPrimaryAttack(2);next(3);return null;
            }
            if(stage==3){
                var actors=mc.level.getEntitiesOfClass(ArenaProjectileEntity.class,owner.getBoundingBox().inflate(100),a->a.getOwner()==owner&&!a.isImpactOnly()&&a.getSourceWeaponId()==29027);
                if(actors.isEmpty())return null;ArenaRuntimeTests.releasePrimaryAttack();
                if(actors.size()!=1)throw new IllegalStateException("Ready test requires one actor");
                if(owner.getSyncedWeaponHudAmmoCurrent(2)!=ammoBefore-1)return null;
                actorId=actors.getFirst().getId();next(4);return null;
            }
            var sample=poll();if(sample==null)return null;
            record(sample);
            if(stage==4 &&sample.attacks()>0){PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("funnel-ready:loss"));next(5);return null;}
            if(stage==5){
                var clientActor=mc.level.getEntity(actorId) instanceof ArenaProjectileEntity a?a:null;
                if(sample.state()!=SourceFunnelState.READY ||sample.target()!=-1||clientActor==null||clientActor.getSourceFunnelRuntimeState()!=SourceFunnelState.READY)return null;
                if(sample.visible()||sample.tails()||clientActor.isSourceFunnelModelVisible()||clientActor.isSourceFunnelSwordLightPlaying())throw new IllegalStateException("native Ready must hide model and stop trails");
                if(sample.attacks()!=lossAttacks)throw new IllegalStateException("Ready invented attack while no target");
                readySamples++;if(readyStartActorTick<0)readyStartActorTick=sample.actorTick();
                if(sample.actorTick()-readyStartActorTick>=20){PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("funnel-ready:new-target"));next(6);}return null;
            }
            if(stage==6){
                var a=mc.level.getEntity(actorId) instanceof ArenaProjectileEntity p?p:null;
                if(a==null||replacementId<0||sample.target()!=replacementId)return null;
                if(ArenaProjectileRenderer.sourceActorModelDrawTick(actorId)>=a.tickCount-1
                        &&ArenaProjectileRenderer.sourceActorDrawnAction(actorId).equals("funnel_wait"))reacquireWaitDraws++;
                if(sample.attacks()>lossAttacks &&sample.targetHp()<480 &&sample.targetHp()>0){next(7);}return null;
            }
            if(stage==7){
                var a=mc.level.getEntity(actorId) instanceof ArenaProjectileEntity p?p:null;
                if(a==null)return null;
                if(ArenaProjectileRenderer.sourceActorDrawnAction(actorId).equals("funnel_atk"))newAttackDraws++;
                if(newAttackDraws<2||reacquireWaitDraws<2)return null;
                SOUNDS.forEach(mc.getSoundManager()::stop);activeSounds=(int)SOUNDS.stream().filter(mc.getSoundManager()::isActive).count();
                if(activeSounds!=0)return null;return finish();
            }
            return null;
        }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("[Arena funnel Ready] failed",e);ArenaRuntimeTests.releasePrimaryAttack();SOUNDS.forEach(mc.getSoundManager()::stop);return finish();}
    }
    private static Sample poll(){
        if(pending==null){pending=new CompletableFuture<>();var future=pending;var mc=Minecraft.getInstance();var player=mc.player.getUUID();
            mc.getSingleplayerServer().execute(()->{try{
                var p=mc.getSingleplayerServer().getPlayerList().getPlayer(player);var level=p.serverLevel();
                if(serverActor==null)serverActor=(ArenaProjectileEntity)level.getEntity(actorId);var a=serverActor;
                if(a==null||a.isRemoved())throw new IllegalStateException("Ready actual actor disappeared");
                var target=level.getEntity(a.getSourceFunnelTargetId()) instanceof UnitEntity g?g:null;
                future.complete(new Sample(a.tickCount,a.getSourceFunnelRuntimeState(),a.getSourceFunnelTargetId(),a.getSourceFunnelAttackCount(),
                    a.getFunnelStateRemainingSourceUpdates(),a.getFunnelWaypointCount(),a.isSourceFunnelModelVisible(),a.isSourceFunnelSwordLightPlaying(),target==null?0:target.getHealth()));
            }catch(Throwable e){future.completeExceptionally(e);}});return null;}
        if(!pending.isDone())return null;var s=pending.join();pending=null;return s;
    }
    private static void record(Sample s){var row=new JsonObject();row.addProperty("stage",stage);row.addProperty("actorTick",s.actorTick());
        row.addProperty("state",s.state().name());row.addProperty("target",s.target());row.addProperty("attacks",s.attacks());row.addProperty("clock",s.clock());
        row.addProperty("acquireCount",s.acquireCount());row.addProperty("modelVisible",s.visible());row.addProperty("tailsPlaying",s.tails());row.addProperty("targetHp",s.targetHp());trace.add(row);}
    private static Integer finish(){
        done=true;ArenaRuntimeTests.releasePrimaryAttack();ArenaMouseInputController.endDeterministicTest();net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(AUDIO);
        try {Files.createDirectories(output);var r=new JsonObject();r.addProperty("schemaVersion",1);r.addProperty("scenario",SCENARIO);
            r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.addProperty("capturedAtUtc",Instant.now().toString());r.addProperty("passed",failures==0);
            r.addProperty("actorId",actorId);r.addProperty("lossTargetId",targetId);r.addProperty("replacementId",replacementId);r.addProperty("lossAttackCount",lossAttacks);
            r.addProperty("readySamples",readySamples);r.addProperty("reacquireWaitDraws",reacquireWaitDraws);r.addProperty("newAttackDraws",newAttackDraws);
            r.addProperty("activeOwnedSoundsAfterReset",activeSounds);r.add("trace",trace);
            r.addProperty("scope","normalHP480; real-key3-mouse-attack-C2S-S2C; target-loss/new-target-scene-arrange-only; same-actor-native-Ready-and-natural-reacquire; not-original-axis-pixels-or-PvP");
            var path=output.resolve("receipt.json");Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n");var a=new JsonObject();
            a.addProperty("path",root().relativize(path).toString().replace('\\','/'));a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(a);
            if(failures==0)CapsuleArena.LOGGER.info("[Arena funnel Ready] PASS sameActor={} heldReady={} naturalNewTarget={} resumed-model-and-damage",actorId,readySamples,replacementId);
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("Ready evidence failed",e);}return failures;
    }
    private static boolean active(){return SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    private static UnitEntity current(){return Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static void next(int n){stage=n;ticks=0;}
    private record Sample(int actorTick,SourceFunnelState state,int target,int attacks,int clock,int acquireCount,boolean visible,boolean tails,float targetHp){}
}
