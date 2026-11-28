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
import dev.capsulearena.combat.SourceFunnelState;
import dev.capsulearena.combat.SourceFunnelActorProfile;
import dev.capsulearena.client.renderer.ArenaProjectileRenderer;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.Path;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.UUID;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.util.concurrent.CompletableFuture;

/** Complete source-budget actor windows with natural HP and genuine deployment input. */
public final class ArenaFunnelLifecycleClientTest {
    public static final String NORMAL="runtime_input_funnel_lifecycle_normal";
    public static final String MULTI="runtime_input_funnel_lifecycle_multi";
    public static final String UNIT_11018="runtime_input_funnel_custom_unit11018";
    public static final String UNIT_11087="runtime_input_funnel_custom_unit11087";
    public static final String STATIC="runtime_input_funnel_static_decal";
    public static final String STATIC_EMPTY="runtime_input_funnel_static_no_decal";
    public static boolean staticCase(String s){return STATIC.equals(s)||STATIC_EMPTY.equals(s);}
    private static final java.util.Map<net.minecraft.core.BlockPos,net.minecraft.world.level.block.state.BlockState> WALLS=new java.util.LinkedHashMap<>();
    private static final java.util.Map<UUID,Integer> BARRIERS=new java.util.HashMap<>();
    private static final java.util.Map<UUID,net.minecraft.core.BlockPos> ACTIVE_BARRIER_BLOCKS=new java.util.HashMap<>();
    private static volatile int staticWalls;
    private static volatile String barrierFailure="";
    private static final java.util.function.Consumer<net.neoforged.neoforge.event.tick.LevelTickEvent.Pre> TERRAIN=e->{
        if(!barrierFailure.isEmpty())return;
        try{placeSourceBarrier(e);}catch(Exception error){barrierFailure=error.toString();CapsuleArena.LOGGER.error("static fixture failed; report through scenario, not server crash",error);}
    };
    private static void placeSourceBarrier(net.neoforged.neoforge.event.tick.LevelTickEvent.Pre e){
        if(!staticCase(scenario)||e.getLevel().isClientSide())return;
        var level=(net.minecraft.server.level.ServerLevel)e.getLevel();
        for(var a:new ArrayList<>(serverActors.values())){
            if(a.level()!=level)continue; // LevelTick fires independently for each dimension.
            int wave=a.getSourceFunnelAttackCount();
            int arranged=BARRIERS.getOrDefault(a.getUUID(),-1);
            if(arranged>=0&&wave>arranged){
                var old=ACTIVE_BARRIER_BLOCKS.remove(a.getUUID());
                if(old!=null){var prior=WALLS.get(old);if(prior==null)throw new IllegalStateException("static barrier ownership lost");
                    if(!level.getBlockState(old).is(net.minecraft.world.level.block.Blocks.STONE))throw new IllegalStateException("static barrier was externally changed");
                    level.setBlockAndUpdate(old,prior);WALLS.remove(old);}
            }
            if(a.isRemoved()||wave>=budget||a.getSourceFunnelRuntimeState()!=SourceFunnelState.SHOOTING
                    ||!a.isSourceFunnelDirectionLocked()||BARRIERS.getOrDefault(a.getUUID(),-1)==wave)continue;
            // The same Shooting action retains its post-point tail. A budget
            // increment alone is not entry into the next firing window.
            var action=profile.actionForFunnelId(a.getSourceFunnelId());
            if(action.attackFrames().isEmpty()||a.getFunnelShootingElapsedSourceUpdates()>=action.sourceUpdatesAt(0))continue;
            var owner=a.getOwner() instanceof UnitEntity g?g:null;if(owner==null)continue;
            var start=a.getSourceFunnelRayOrigin();if(start==null)continue;
            var ray=owner.traceSourceActorRay(owner,a.getSourceActorOrigin(),start,a.getSourceModelForward(),profile.rangeRaw());
            if(ray==null)continue;
            if(ray.terrainImpact()){BARRIERS.put(a.getUUID(),wave);continue;}
            if(ray.target()==null)continue;
            var pos=net.minecraft.core.BlockPos.containing(start.lerp(ray.endpoint(),.3));
            WALLS.putIfAbsent(pos,level.getBlockState(pos));
            level.setBlockAndUpdate(pos,net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            var blocked=owner.traceSourceActorRay(owner,a.getSourceActorOrigin(),start,a.getSourceModelForward(),profile.rangeRaw());
            if(blocked!=null&&blocked.target()==null&&blocked.terrainImpact()){
                BARRIERS.put(a.getUUID(),wave);ACTIVE_BARRIER_BLOCKS.put(a.getUUID(),pos);staticWalls++;
            }
        }
    }
    private static final java.util.Map<String,List<JsonObject>> ARTIFACTS=new HashMap<>();
    private static String scenario,unit;
    private static int weapon,budget,stage,ticks,failures,generation,targetId,actorId,ammoBefore,aimTicks;
    private static int expectedActors;
    private static int deploymentInputs;
    private static boolean secondDeploymentPending;
    private static int secondDeploymentTick;
    private static final java.util.Set<Integer> actorIds=new java.util.LinkedHashSet<>();
    private static final java.util.Map<Integer,ArenaProjectileEntity> serverActors=new HashMap<>();
    private static final java.util.Map<Integer,Integer> attacksByActor=new HashMap<>();
    private static final java.util.Map<Integer,Vec3> positionsByActor=new HashMap<>();
    private static int waitDraws,attackDraws,soundEvents,activeSounds,maximumObservedAttacks;
    private static boolean done;
    private static SourceMouseProfile mouse;
    private static float targetInitialHp;
    private static SourceFunnelActorProfile profile;
    private static Vec3 previousPosition;
    private static double travel;
    private static final ArrayList<Vec3> firingPositions=new ArrayList<>();
    private static JsonArray rows;
    private static Path output;
    private static CompletableFuture<Sample> pending;
    private static volatile ArenaProjectileEntity serverActor;
    private static List<Integer> soundFrames;
    private static final java.util.Queue<net.minecraft.client.resources.sounds.SoundInstance> SOUNDS=new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> AUDIO=event->{
        if(handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")) &&event.getSound().getLocation().getNamespace().equals(ContentIdentity.namespace()))SOUNDS.add(event.getSound());
    };
    private ArenaFunnelLifecycleClientTest() {}
    public static boolean handles(String s){return NORMAL.equals(s)||MULTI.equals(s)||UNIT_11018.equals(s)||UNIT_11087.equals(s)||staticCase(s);}
    public static List<JsonObject> artifacts(String s){return ARTIFACTS.getOrDefault(s,List.of());}
    public static void resetForScenario(String s){
        if(!handles(s))throw new IllegalArgumentException(s);scenario=s;
        unit=STATIC.equals(s)?"14006":STATIC_EMPTY.equals(s)?"14004":UNIT_11018.equals(s)?"11018":UNIT_11087.equals(s)?"11087":NORMAL.equals(s)?"14004":"10238";
        weapon=STATIC.equals(s)?42084:STATIC_EMPTY.equals(s)?42072:UNIT_11018.equals(s)?42057:UNIT_11087.equals(s)?28397:NORMAL.equals(s)?42072:29027;
        expectedActors=UNIT_11018.equals(s)||UNIT_11087.equals(s)?2:1;
        profile=SourceFunnelActorProfile.forWeapon(weapon);budget=profile.attackLimit()*expectedActors;
        stage=ticks=failures=waitDraws=attackDraws=soundEvents=activeSounds=maximumObservedAttacks=aimTicks=0;
        targetId=actorId=-1;done=false;pending=null;serverActor=null;previousPosition=null;travel=0;
        actorIds.clear();serverActors.clear();attacksByActor.clear();positionsByActor.clear();
        if(!WALLS.isEmpty())throw new IllegalStateException("previous static fixture blocks were not restored");
        BARRIERS.clear();ACTIVE_BARRIER_BLOCKS.clear();staticWalls=0;barrierFailure="";
        deploymentInputs=0;secondDeploymentPending=false;secondDeploymentTick=-1;
        rows=new JsonArray();firingPositions.clear();soundFrames=List.of();SOUNDS.clear();ARTIFACTS.remove(s);
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/funnel-lifecycle-")+UUID.randomUUID());mouse=SourceMouseProfile.load();
        ArenaMouseInputController.beginDeterministicTest(mouse);net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(AUDIO);
        if(staticCase(s))net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(TERRAIN);
    }
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try {
            if(!barrierFailure.isEmpty())throw new IllegalStateException(barrierFailure);
            if(++ticks>700)throw new IllegalStateException("funnel full lifecycle timeout stage="+stage);
            var owner=current();
            if(stage==0){var request=new BareMetalCombatFixturePayload(unit,"funnel_lifecycle");generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;}
            if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(stage==1){
                var target=mc.level.getEntitiesOfClass(UnitEntity.class,owner.getBoundingBox().inflate(40),g->g!=owner&&g.isAlive()&&g.hasAppliedUnitDefinition()).stream().findFirst();
                if(target.isEmpty()||target.get().getHealth()!=480)return null;
                targetId=target.get().getId();targetInitialHp=target.get().getHealth();ArenaKeyboardFixture.tapSlot(2);next(2);return null;
            }
            if(stage==2){
                if(owner.getWeaponSlot()!=2||owner.getSyncedAttackFsmState()!=AttackState.IDLE||ticks<15)return null;
                if(owner.getAttackFSM().getWeaponSlot(2).getSourceWeaponId()!=weapon)throw new IllegalStateException("source actor weapon mismatch");
                var target=(UnitEntity)mc.level.getEntity(targetId);var camera=mc.gameRenderer.getMainCamera();
                Vec3 delta=target.getSourceCombatOrigin().subtract(camera.getPosition());
                float yaw=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z)),pitch=(float)-Math.toDegrees(Math.atan2(delta.y,delta.horizontalDistance()));
                float yawError=Mth.wrapDegrees(yaw-camera.getYRot()),pitchError=pitch-camera.getXRot();
                double denominator=owner.getSourceCameraInputScale()*(mouse.mouseSettingRaw208()*30+150);
                int dx=(int)Math.round(Math.toRadians(yawError)*denominator*.75),dy=(int)Math.round(Math.toRadians(pitchError)*denominator*.75);
                ((SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(dx,mouse.invertMouseY()?-dy:dy,1.0/60);
                aimTicks=Math.abs(yawError)<.5 &&Math.abs(pitchError)<.5?aimTicks+1:0;if(aimTicks<3)return null;
                ammoBefore=owner.getSyncedWeaponHudAmmoCurrent(2);ArenaRuntimeTests.pressPrimaryAttack(2);deploymentInputs++;next(3);return null;
            }
            if(stage==3){
                var found=mc.level.getEntitiesOfClass(ArenaProjectileEntity.class,owner.getBoundingBox().inflate(100),a->a.getOwner()==owner&&!a.isImpactOnly()&&a.getSourceWeaponId()==weapon);
                if(found.isEmpty())return null;ArenaRuntimeTests.releasePrimaryAttack();
                if(found.size()!=1)throw new IllegalStateException("one input must deploy one source actor; got="+found.size());
                // Actor spawn and owner's dirty ammo snapshot are separate
                // packets. Observe their joint fence, not their delivery order.
                if(owner.getSyncedWeaponHudAmmoCurrent(2)!=ammoBefore-1) {
                    if(ticks<20)return null;
                    throw new IllegalStateException("one input must spend one round; before="+ammoBefore+" after="+owner.getSyncedWeaponHudAmmoCurrent(2));
                }
                actorId=found.getFirst().getId();found.forEach(a->actorIds.add(a.getId()));next(4);return null;
            }
            if(stage==4){
                if(expectedActors>1&&actorIds.size()<expectedActors) {
                    if(secondDeploymentPending&&ticks-secondDeploymentTick>60)throw new IllegalStateException("second source deployment was not admitted after a ready HUD cooldown/one remaining round");
                    var live=mc.level.getEntitiesOfClass(ArenaProjectileEntity.class,owner.getBoundingBox().inflate(100),a->a.getOwner()==owner&&!a.isImpactOnly()&&a.getSourceWeaponId()==weapon);
                    var nextActor=live.stream().filter(a->!actorIds.contains(a.getId())).findFirst();
                    if(nextActor.isPresent()) {
                        if(!secondDeploymentPending||owner.getSyncedWeaponHudAmmoCurrent(2)!=ammoBefore-2)return null;
                        actorIds.add(nextActor.get().getId());secondDeploymentPending=false;ArenaRuntimeTests.releasePrimaryAttack();
                    } else if(!secondDeploymentPending&&ticks>8&&owner.getSyncedAttackFsmState()==AttackState.IDLE
                            &&owner.getSyncedWeaponHudCooldownCurrent(2)==0&&owner.getSyncedWeaponHudAmmoCurrent(2)==ammoBefore-1) {
                        ArenaRuntimeTests.pressPrimaryAttack(2);deploymentInputs++;secondDeploymentPending=true;secondDeploymentTick=ticks;
                    }
                }
                boolean allClientRemoved=true;
                for(int id:actorIds){
                  var actor=mc.level.getEntity(id) instanceof ArenaProjectileEntity a?a:null;
                  if(actor!=null){allClientRemoved=false;
                    if(actor.isSourceFakeFunnelProxy())throw new IllegalStateException("normal actors cannot be special fake proxies");
                    var action=ArenaProjectileRenderer.sourceActorDrawnAction(id);
                    if(ArenaProjectileRenderer.sourceActorModelDrawTick(id)>=0){if(action.equals("funnel_wait"))waitDraws++;if(action.equals("funnel_atk"))attackDraws++;}
                    if(actor.getClientSourceModelDrawCount()>0 && Math.abs(
                            ArenaProjectileRenderer.lastSubmittedModelScale(id)-profile.scaleRaw()/40f)>1e-6f)
                        throw new IllegalStateException("actual actor mesh scale does not preserve source raw/40");
                    var frames=ArenaProjectileRenderer.sourceActorSoundFrames(id);
                    if(expectedActors==1){soundEvents=Math.max(soundEvents,ArenaProjectileRenderer.sourceActorSoundEvents(id));if(frames.size()>soundFrames.size())soundFrames=frames;}
                    var previous=positionsByActor.put(id,actor.position());if(previous!=null)travel+=actor.position().distanceTo(previous);
                    if(actor.getSourceFunnelAttackCount()>attacksByActor.getOrDefault(id,0)){attacksByActor.put(id,actor.getSourceFunnelAttackCount());firingPositions.add(actor.getSourceTraceStart());}
                  }
                }
                var sample=poll();if(sample==null)return null;
                var row=new JsonObject();row.addProperty("tick",sample.tick());row.addProperty("actorTick",sample.actorTick());row.addProperty("state",sample.state().name());
                row.addProperty("attacks",sample.attacks());row.addProperty("remaining",sample.remaining());row.addProperty("hp",sample.hp());
                row.addProperty("removed",sample.removed());row.addProperty("ownerActive",sample.ownerActive());
                row.addProperty("visited",sample.visited());row.add("position",new GsonBuilder().create().toJsonTree(sample.position()));rows.add(row);
                if(sample.attacks()>budget)throw new IllegalStateException("actor exceeded source attack budget");
                if(sample.removed() &&allClientRemoved &&sample.ownerActive()==0&&actorIds.size()==expectedActors){
                    int required=(1<<SourceFunnelState.MOVING.sourceIndex())|(1<<SourceFunnelState.SHOOTING.sourceIndex())|(1<<SourceFunnelState.MISSION_COMPLETE.sourceIndex());
                    if(sample.attacks()!=budget ||(sample.visited()&required)!=required||(staticCase(scenario)?sample.hp()!=targetInitialHp:sample.hp()>=targetInitialHp)
                            ||sample.hp()<=0||waitDraws<2||attackDraws<2||travel<1||firingPositions.size()<3||expectedActors==1&&soundEvents<budget
                            ||staticCase(scenario)&&staticWalls<1)
                        throw new IllegalStateException("incomplete natural actor mission: attacks="+sample.attacks()+" hp="+sample.hp()+" wait="+waitDraws+" atk="+attackDraws+" sounds="+soundEvents);
                    next(5);
                }
                return null;
            }
            if(stage==5){
                SOUNDS.forEach(mc.getSoundManager()::stop);activeSounds=(int)SOUNDS.stream().filter(mc.getSoundManager()::isActive).count();
                if(activeSounds!=0)return null;return finish();
            }
            return null;
        }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("[Arena funnel lifecycle] failed {}",scenario,e);ArenaRuntimeTests.releasePrimaryAttack();SOUNDS.forEach(mc.getSoundManager()::stop);return finish();}
    }
    private static Sample poll(){
        if(pending==null){var mc=Minecraft.getInstance();var player=mc.player.getUUID();pending=new CompletableFuture<>();var future=pending;
            mc.getSingleplayerServer().execute(()->{try {
                var p=mc.getSingleplayerServer().getPlayerList().getPlayer(player);var owner=(UnitEntity)p.getVehicle();
                if(serverActor==null)serverActor=(ArenaProjectileEntity)p.serverLevel().getEntity(actorId);
                if(serverActor==null)throw new IllegalStateException("server actor vanished before observation");
                for(int id:actorIds)if(!serverActors.containsKey(id)){
                    var entity=p.serverLevel().getEntity(id);if(!(entity instanceof ArenaProjectileEntity a))throw new IllegalStateException("source actor missing before observation "+id);serverActors.put(id,a);
                }
                var a=serverActor;var target=(UnitEntity)p.serverLevel().getEntity(targetId);
                int visited=0,attacks=0,remaining=0;boolean removed=true;
                for(var actor:serverActors.values()){
                    attacks+=actor.getSourceFunnelAttackCount();remaining+=actor.getFunnelStateRemainingSourceUpdates();removed&=actor.isRemoved();
                    for(var state:SourceFunnelState.values())if(actor.hasVisitedSourceFunnelState(state))visited|=1<<state.sourceIndex();
                    if(!actor.getSourceFunnelRayPoseFailure().isEmpty())throw new IllegalStateException(actor.getSourceFunnelRayPoseFailure());
                }
                future.complete(new Sample(p.serverLevel().getGameTime(),a.tickCount,a.getSourceFunnelRuntimeState(),attacks,
                    remaining,a.position(),target==null?0:target.getHealth(),removed,owner.getActiveFunnelCount(),visited));
            }catch(Throwable e){future.completeExceptionally(e);}});return null;}
        if(!pending.isDone())return null;var result=pending.join();pending=null;return result;
    }
    private static Integer finish(){
        done=true;ArenaRuntimeTests.releasePrimaryAttack();ArenaMouseInputController.endDeterministicTest();net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(AUDIO);
        try {
            Files.createDirectories(output);var r=new JsonObject();r.addProperty("schemaVersion",1);r.addProperty("scenario",scenario);
            r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.addProperty("capturedAtUtc",Instant.now().toString());r.addProperty("passed",failures==0);
            r.addProperty("unit",unit);r.addProperty("weapon",weapon);r.addProperty("budget",budget);r.addProperty("actor",actorId);
            r.addProperty("actorCount",expectedActors);r.add("actors",new GsonBuilder().create().toJsonTree(actorIds));
            r.addProperty("actualDeploymentInputs",deploymentInputs);
            r.addProperty("callback",profile.rangedScriptFunction());
            r.addProperty("sourceRayFactoryCount",serverActors.values().stream().mapToInt(ArenaProjectileEntity::getSourceFunnelRayFactoryCount).sum());
            r.addProperty("staticCollisionWalls",staticWalls);
            r.addProperty("initialTargetHp",targetInitialHp);r.addProperty("waitModelDraws",waitDraws);r.addProperty("attackModelDraws",attackDraws);
            r.addProperty("actualSoundEvents",soundEvents);r.add("actualSoundFrames",new GsonBuilder().create().toJsonTree(soundFrames));
            r.addProperty("travelBlocks",travel);r.add("firingPositions",new GsonBuilder().create().toJsonTree(firingPositions));r.add("trace",rows);
            r.addProperty("activeOwnedSoundsAfterReset",activeSounds);
            r.addProperty("inputScope","actual-KeyboardHandler-key3; actual-MouseHandler-aim; synthetic-KeyMapping-attack; real-C2S-S2C");
            r.addProperty("fixtureScope","one-normal-source-HP480-world-target-at800-source-units; no-invulnerability-damage-budget-state-or-reload-helper");
            r.addProperty("scope","normal-Type1-or-Type2-complete-source-budget-mission; real-model-action-and-audio; not-original-pixels-all-units-or-PvP");
            var path=output.resolve("receipt.json");Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n");
            var a=new JsonObject();a.addProperty("path",root().relativize(path).toString().replace('\\','/'));a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.put(scenario,List.of(a));
            if(failures==0)CapsuleArena.LOGGER.info("[Arena funnel lifecycle] PASS scenario={} completeBudget={} sameWorldTargetHP480 real-model-and-sounds",scenario,budget);
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("funnel lifecycle evidence failed",e);}
        return failures;
    }
    /** Also used on observer failure/reset; unregister only this scenario's listener and voices. */
    public static void cleanup(){
        ArenaRuntimeTests.releasePrimaryAttack();ArenaMouseInputController.endDeterministicTest();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(AUDIO);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(TERRAIN);
        var mc=Minecraft.getInstance();SOUNDS.forEach(mc.getSoundManager()::stop);
    }
    /** Server-thread reset, also used after failure. Restore only exact owned stone edits. */
    public static void restoreOwnedTerrain(net.minecraft.server.level.ServerLevel level){
        for(var e:WALLS.entrySet()){
            if(!level.getBlockState(e.getKey()).is(net.minecraft.world.level.block.Blocks.STONE))
                throw new IllegalStateException("owned static fixture block changed unexpectedly "+e.getKey());
            level.setBlockAndUpdate(e.getKey(),e.getValue());
        }
        WALLS.clear();BARRIERS.clear();ACTIVE_BARRIER_BLOCKS.clear();
    }
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static UnitEntity current(){return Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g?g:null;}
    private static void next(int n){stage=n;ticks=0;}
    private record Sample(long tick,int actorTick,SourceFunnelState state,int attacks,int remaining,Vec3 position,float hp,boolean removed,int ownerActive,int visited){}
}
