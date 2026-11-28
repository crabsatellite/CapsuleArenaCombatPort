package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.animation.obs.AnimEventType;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceActionControlRegistry;
import dev.capsulearena.combat.SourceActionTiming;
import dev.capsulearena.combat.SourceHardpointSnapshot;
import dev.capsulearena.combat.SourceOrdinaryRangedPose;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Real A/attack/D within one source action. Steering must not run ranged Init
 * again, seek a new clip or replay the original firing OBS program. */
public final class ArenaRangedInitClientTest {
    public static final String SCENARIO="runtime_render_ranged_init_steering";
    public static final String CONTENT_WEAPON_SCENARIO="runtime_input_content_weapon_specification";
    public static final String CONTENT_ACTOR_SCENARIO="runtime_input_content_actor_inputs";
    private static java.util.concurrent.CompletableFuture<JsonObject> contentInstall,contentFinal;
    private static JsonObject contentWeaponReceipt;
    private static net.minecraft.world.phys.Vec3 actorDriveStart;
    private static boolean actorBoostObserved;
    private static int actorDriveFrames;
    public static final String EMPTY_CONTROL_SCENARIO=
            "runtime_render_ranged_empty_control_moving_release";
    public static final String AIRBORNE_JUMP_SCENARIO=
            "runtime_render_ranged_airborne_jump_selection";
    private static String scenario=SCENARIO,weaponSoundId="";
    private static int stage,ticks,generation,sequence,failures,ammoBefore,ammoAfter,
            weaponSoundSequenceBefore,weaponSoundSequenceAfter,sourceObsEventCount,sourceObsSoundEventCount,
            ownerId,sequenceBefore,settled,jumpStartFrames,attackFrames,jumpStartOpportunityTicks;
    private static long jumpStartEpoch=Long.MIN_VALUE,jumpStartEntityTick=-1;
    private static float jumpStartMaximumFrame,jumpStartInitialRate;
    private static int jumpStartTerminalFrame;
    private static boolean done,emptyControlProfileVerified,sourceActionNoObsSoundVerified,
            sourceWeaponSoundPathVerified,jumpReleased,jumpStartSeen,jumpStartTerminalObserved,
            jumpStartExitedBeforeTerminal,airborneAtAttack;
    private static boolean coldCustomGaugeUnobserved,customGaugeSynchronized,customGaugeCleared;
    private static JsonObject synchronizedCustomGauge;
    private static dev.capsulearena.movement.SourceJumpActionRuntime.Snapshot admittedPredictedJumpAction;
    private static dev.capsulearena.movement.SourceJumpAuthoritySnapshot admittedJumpAction;
    private static int frozenInitJumpState,frozenInitTerrainFlags;
    private static String selectedSourceModel="",selectedSourceAction="",selectedAnimation="";
    private static Path output;
    private static BoundedFrameArchive<com.mojang.blaze3d.platform.NativeImage> archive;
    private static java.util.concurrent.CompletableFuture<Integer> archiveDrain;
    private static final java.util.Map<String,BoundedFrameArchive.Frame> ENCODED_FRAMES=
            new java.util.concurrent.ConcurrentHashMap<>();
    private static long captureNanos,captureMaximumNanos,archiveDrainStartedNanos,archiveDrainFinishedNanos;
    private static String frameFailure="";
    private static final List<JsonObject> FRAMES=new java.util.ArrayList<>(),ARTIFACTS=new java.util.ArrayList<>();
    private static final java.util.Set<Long> RIGHT_TICKS=new java.util.HashSet<>();
    private static final java.util.Set<Long> MATCHING_ACTION_TICKS=new java.util.HashSet<>();
    private static final java.util.Set<Integer> PROJECTILE_IDS=new java.util.HashSet<>();
    private static final List<JsonObject> AUDIO=new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<JsonObject> TRACE=new java.util.ArrayList<>();
    private static final List<JsonObject> RELEASE_SELECTIONS=new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<JsonObject> PROJECTILE_BIRTHS=new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final List<String> QUALIFICATION_FAILURES=new java.util.ArrayList<>();
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> SOUND=e->{
        if(done||!activeScenario())return;
        if(e.getSound() instanceof dev.capsulearena.client.audio.SourceObsSoundInstance s&&s.sourceEvent()!=null){
            var owner=current();if(owner==null||s.sourceEvent().entityId()!=owner.getId()||!s.sourceEvent().action().startsWith("atk"))return;
            var row=new JsonObject();row.addProperty("sound",s.getLocation().toString());row.add("sourceEvent",new GsonBuilder().create().toJsonTree(s.sourceEvent()));AUDIO.add(row);
        }
    };
    private static final java.util.function.Consumer<net.neoforged.neoforge.event.entity.EntityJoinLevelEvent> BIRTH=e->{
        if(done||(!airborneJump()&&!contentWeapon())||!activeScenario()||!(e.getEntity() instanceof ArenaProjectileEntity projectile)
                ||!(projectile.getOwner() instanceof UnitEntity owner)||ownerId<0||owner.getId()!=ownerId)return;
        if(airborneJump()&&(projectile.getSourceWeaponId()!=41002||!"10001".equals(owner.getUnitId())))return;
        var gson=new GsonBuilder().create();var row=new JsonObject();
        row.addProperty("client",e.getLevel().isClientSide());row.addProperty("entity",projectile.getId());
        row.addProperty("uuid",projectile.getUUID().toString());row.addProperty("owner",owner.getId());
        row.addProperty("weapon",projectile.getSourceWeaponId());row.addProperty("member",projectile.getSourceAttackMember());
        row.addProperty("gameTick",e.getLevel().getGameTime());row.add("position",gson.toJsonTree(projectile.position()));
        PROJECTILE_BIRTHS.add(row);
    };
    private ArenaRangedInitClientTest() { }
    public static boolean handles(String value){return SCENARIO.equals(value)||EMPTY_CONTROL_SCENARIO.equals(value)
            ||AIRBORNE_JUMP_SCENARIO.equals(value)||CONTENT_WEAPON_SCENARIO.equals(value)||CONTENT_ACTOR_SCENARIO.equals(value);}
    public static void resetForBatch(){resetForScenario(SCENARIO);}
    public static void resetForScenario(String value){
        if(!handles(value))throw new IllegalArgumentException("unsupported ranged Init scenario "+value);
        cleanup();scenario=value;stage=ticks=generation=sequence=failures=0;ammoBefore=ammoAfter=-1;
        weaponSoundSequenceBefore=weaponSoundSequenceAfter=sourceObsEventCount=sourceObsSoundEventCount=0;
        ownerId=-1;sequenceBefore=settled=jumpStartFrames=attackFrames=0;
        jumpStartEpoch=Long.MIN_VALUE;jumpStartEntityTick=-1;jumpStartMaximumFrame=jumpStartInitialRate=0;
        jumpStartTerminalFrame=-1;jumpStartOpportunityTicks=0;
        weaponSoundId="";done=false;emptyControlProfileVerified=false;sourceActionNoObsSoundVerified=false;
        sourceWeaponSoundPathVerified=false;jumpReleased=false;jumpStartSeen=false;
        jumpStartTerminalObserved=false;jumpStartExitedBeforeTerminal=false;airborneAtAttack=false;
        coldCustomGaugeUnobserved=customGaugeSynchronized=customGaugeCleared=false;synchronizedCustomGauge=null;
        admittedPredictedJumpAction=null;admittedJumpAction=null;frozenInitJumpState=frozenInitTerrainFlags=0;
        selectedSourceModel=selectedSourceAction=selectedAnimation="";frameFailure="";
        contentInstall=contentFinal=null;contentWeaponReceipt=null;
        actorDriveStart=null;actorBoostObserved=false;actorDriveFrames=0;
        captureNanos=captureMaximumNanos=archiveDrainStartedNanos=archiveDrainFinishedNanos=0;
        FRAMES.clear();ARTIFACTS.clear();RIGHT_TICKS.clear();MATCHING_ACTION_TICKS.clear();
        PROJECTILE_IDS.clear();AUDIO.clear();TRACE.clear();RELEASE_SELECTIONS.clear();PROJECTILE_BIRTHS.clear();
        QUALIFICATION_FAILURES.clear();
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/")+outputPrefix()+UUID.randomUUID());
        archive=null;archiveDrain=null;ENCODED_FRAMES.clear();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(SOUND);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(BIRTH);}
    public static Integer tick(){
        if(archiveDrain!=null){
            if(!archiveDrain.isDone()||!archive.terminated())return null;
            try{archiveDrain.join();}
            catch(Throwable e){failures++;if(frameFailure.isEmpty())frameFailure="frame archive drain: "+e;}
            archiveDrainFinishedNanos=System.nanoTime();archiveDrain=null;
            return writeReceipt();
        }
        if(done)return failures;
        return airborneJump()?tickAirborneJump():movingEmptyControl()?tickMovingEmptyControl():tickSteering();
    }
    private static Integer tickSteering(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try {
            if(++ticks>320)throw new IllegalStateException("ranged steering init timeout stage="+stage);
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            if(stage==0){var request=new BareMetalCombatFixturePayload("10058",contentActor()?"content_actor_inputs":"visual_melee_no_target");generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;}
            var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(stage==1){
                if(ticks<14||UnitMeshRenderer.lastActionDraw(owner)==null)return null;
                if(contentWeapon()){
                    ownerId=owner.getId();
                    if(contentInstall==null){
                        contentInstall=new java.util.concurrent.CompletableFuture<>();var future=contentInstall;int id=ownerId;
                        mc.getSingleplayerServer().execute(()->{
                            try {
                                var actor=(UnitEntity)mc.getSingleplayerServer().overworld().getEntity(id);
                                var fsm=actor.getAttackFSM();var slot=fsm.getWeaponSlot(0);
                                dev.combatcontent.protocol.WeaponDocument spec;
                                if(contentActor()){
                                    spec=slot.contentSpecification();
                                    if(actor.getCommonActorInputs()==null||!actor.getCommonActorInputs().id().value().equals("example:training_actor")||actor.getMaxHealth()!=420)
                                        throw new IllegalStateException("authored actor birth inputs not actually installed");
                                }else{
                                    var pack=dev.combatcontent.protocol.FolderPack.load(root().resolve("framework/content-protocol/examples/weapon-training"));
                                    spec=pack.weapons().get(new dev.combatcontent.protocol.ContentId("example:training_blaster"));
                                    slot=dev.capsulearena.combat.WeaponSlot.fromContent(spec,slot);
                                    if(!fsm.replaceWeaponSlotForExplicitProfile(0,slot)||fsm.getWeaponBank().slot(0)!=slot)throw new IllegalStateException("external slot not installed into live bank");
                                }
                                var row=new JsonObject();row.add("document",new GsonBuilder().create().toJsonTree(spec));
                                row.addProperty("serverActor",id);row.addProperty("slot",0);row.addProperty("initialAmmo",slot.getAmmoCurrent());
                                row.addProperty("sourceWeapon",slot.getSourceWeaponId());row.addProperty("onePersistentSlotOwner",true);
                                if(contentActor()){
                                    row.add("actorDocument",new GsonBuilder().create().toJsonTree(actor.getCommonActorInputs()));
                                    row.add("resolvedMotion",new GsonBuilder().create().toJsonTree(actor.getResolvedActorMotion()));
                                    row.addProperty("maximumHealth",actor.getMaxHealth());row.addProperty("baseAttack",actor.getCommonActorInputs().attack());row.addProperty("baseDefense",actor.getCommonActorInputs().defense());
                                    row.addProperty("otherSlotsDisabled",!fsm.getWeaponSlot(1).isEnabled()&&!fsm.getWeaponSlot(2).isEnabled()&&!fsm.getWeaponSlot(3).isEnabled());
                                }
                                future.complete(row);
                            }catch(Throwable error){future.completeExceptionally(error);}
                        });return null;
                    }
                    if(!contentInstall.isDone())return null;contentWeaponReceipt=contentInstall.join();
                    if(owner.getSyncedWeaponHudAmmoMax(0)!=12||owner.getSyncedWeaponHudAmmoCurrent(0)!=12)return null;
                    if(contentActor()){
                        var inputs=owner.getCommonActorInputs();var motion=owner.getResolvedActorMotion();
                        if(inputs==null||!inputs.id().value().equals("example:training_actor")||motion==null||owner.getMaxHealth()!=420)return null;
                        if(motion.runBlocksPerStep()!=1.1f||motion.boostBlocksPerStep()!=2.4f||motion.boostCapacity()!=160||!contentWeaponReceipt.get("otherSlotsDisabled").getAsBoolean())
                            throw new IllegalStateException("client/server authored motion/loadout inputs differ");
                        contentWeaponReceipt.addProperty("clientActorInputsMatch",true);
                    }
                    ammoBefore=12;
                }
                key(mc.options.keyLeft.getKey().getValue(),true);next(2);return null;
            }
            if(stage==2){
                if(owner.getVisualMovementFsmState()!=MovementState.RUN||owner.getMovementDirection()!=4||ticks<8)return null;
                ArenaRuntimeTests.pressPrimaryAttack(2);next(3);return null;
            }
            if(stage==3){
                if(owner.getSyncedAttackFsmState()!=AttackState.RANGE_ATTACK)return null;
                ArenaRuntimeTests.releasePrimaryAttack();sequence=owner.getCombatActionSequence();
                if(owner.getSourceRangedInitMovementState()!=MovementState.RUN||owner.getSourceRangedInitDirection()!=4)
                    throw new IllegalStateException("server ranged Init did not retain the accepted left RUN carrier");
                key(mc.options.keyLeft.getKey().getValue(),false);key(mc.options.keyRight.getKey().getValue(),true);next(4);return null;
            }
            if(stage==4){
                if(owner.getCombatActionSequence()!=sequence||owner.getSyncedAttackFsmState()!=AttackState.RANGE_ATTACK){
                    if(RIGHT_TICKS.size()<3)throw new IllegalStateException("source action ended without three actual right-steering draw ticks");
                    key(mc.options.keyRight.getKey().getValue(),false);
                    if(contentWeapon()){
                        if(contentFinal==null){
                            contentFinal=new java.util.concurrent.CompletableFuture<>();var future=contentFinal;int id=ownerId;
                            mc.getSingleplayerServer().execute(()->{
                                try {var actor=(UnitEntity)mc.getSingleplayerServer().overworld().getEntity(id);var fsm=actor.getAttackFSM();var slot=fsm.getWeaponSlot(0);
                                    var row=new JsonObject();row.addProperty("ammo",slot.getAmmoCurrent());row.addProperty("capacity",slot.getAmmoMax());
                                    row.addProperty("progress",slot.getReloadProgress());row.addProperty("persistentOwner",fsm.getWeaponBank().slot(0)==slot);
                                    row.addProperty("contentId",slot.contentSpecification().id().value());row.addProperty("gameTick",actor.level().getGameTime());future.complete(row);
                                }catch(Throwable error){future.completeExceptionally(error);}
                            });return null;
                        }
                        if(!contentFinal.isDone())return null;var finalState=contentFinal.join();contentWeaponReceipt.add("finalServer",finalState);
                        ammoAfter=owner.getSyncedWeaponHudAmmoCurrent(0);
                        if(ammoAfter!=finalState.get("ammo").getAsInt())return null;
                        long births=PROJECTILE_BIRTHS.stream().filter(r->!r.get("client").getAsBoolean()).count();
                        if(ammoAfter!=8||finalState.get("capacity").getAsInt()!=12||!finalState.get("persistentOwner").getAsBoolean()||births!=4)
                            throw new IllegalStateException("external capacity12/four real burst points not joined to live bank, S2C HUD and births: "+contentWeaponReceipt+" births="+births);
                        contentWeaponReceipt.addProperty("serverBirths",births);contentWeaponReceipt.addProperty("clientHudMatches",true);
                    }
                    if(contentActor()){
                        actorDriveStart=owner.position();contentFinal=null;
                        key(mc.options.keyUp.getKey().getValue(),true);next(5);return null;
                    }
                    return finish();
                }
                return null;
            }
            if(stage==5&&contentActor()){
                if(ticks==2)key(mc.options.keyUp.getKey().getValue(),false);
                if(ticks==4){key(mc.options.keyUp.getKey().getValue(),true);next(6);}return null;
            }
            if(stage==6&&contentActor()){
                actorBoostObserved|=owner.getVisualMovementFsmState()==MovementState.BOOST_DASH;
                if(ticks<32||actorDriveFrames<8)return null;
                if(contentFinal==null){
                    contentFinal=new java.util.concurrent.CompletableFuture<>();var future=contentFinal;int id=ownerId;
                    mc.getSingleplayerServer().execute(()->{
                        try{var actor=(UnitEntity)mc.getSingleplayerServer().overworld().getEntity(id);var row=new JsonObject();
                            row.add("position",new GsonBuilder().create().toJsonTree(actor.position()));row.add("resolvedMotion",new GsonBuilder().create().toJsonTree(actor.getResolvedActorMotion()));
                            row.addProperty("movement",actor.getMovementFSM().getCurrentState().name());row.addProperty("direction",actor.getMovementInputSnapshot().dashDirection);
                            row.addProperty("run",actor.getMovementFSM().getMaxRunSpeed());row.addProperty("boost",actor.getMovementFSM().getBoostDashSpeed());future.complete(row);
                        }catch(Throwable error){future.completeExceptionally(error);}
                    });return null;
                }
                if(!contentFinal.isDone())return null;var server=contentFinal.join();
                double distance=owner.position().distanceTo(actorDriveStart);
                if(!actorBoostObserved||distance<1||server.get("direction").getAsInt()!=1||server.get("boost").getAsFloat()!=2.4f||server.get("run").getAsFloat()!=1.1f)
                    throw new IllegalStateException("authored actor inputs did not drive real W/double-W/C2S boost: "+server);
                contentWeaponReceipt.add("driveServer",server);contentWeaponReceipt.addProperty("driveDistanceBlocks",distance);
                contentWeaponReceipt.addProperty("boostObserved",actorBoostObserved);contentWeaponReceipt.addProperty("driveFrames",actorDriveFrames);
                key(mc.options.keyUp.getKey().getValue(),false);return finish();
            }
            return null;
        }catch(Throwable e){failures++;frameFailure=e.toString();CapsuleArena.LOGGER.error("[Arena ranged Init steering] failed",e);return finish();}
    }
    private static Integer tickAirborneJump(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try {
            if(++ticks>360)throw new IllegalStateException("airborne ranged jump timeout stage="+stage);
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            if(stage==0){
                var request=new BareMetalCombatFixturePayload("10001","visual_melee_no_target");
                generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;
            }
            var owner=current();
            if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            ownerId=owner.getId();observeProjectiles(owner);
            if(stage>=3&&stage<=5)TRACE.add(airborneSample(owner));
            if(stage==1){
                if(ticks<14||!owner.onGround()||UnitMeshRenderer.lastActionDraw(owner)==null)return null;
                var cold=new UnitEntity(dev.capsulearena.ModEntities.UNIT_ENTITY.get(),mc.level);
                coldCustomGaugeUnobserved=!cold.getSourceCustomGaugeInputs().payloadObserved()
                        &&cold.getSourceCustomGaugeInputs().ba8()==null;
                cold.discard();
                if(!coldCustomGaugeUnobserved||!owner.getSourceCustomGaugeInputs().payloadObserved())
                    throw new IllegalStateException("client constructor and authoritative observed-empty metadata were conflated");
                PacketDistributor.sendToServer(new dev.capsulearena.network.BareMetalMovementLoadoutPayload("30190,30191,30192,30024,30025"));
                ArenaKeyboardFixture.tapSlot(1);next(2);return null;
            }
            if(stage==2){
                if(owner.getWeaponSlot()!=1||owner.getSyncedAttackFsmState()!=AttackState.IDLE)return null;
                var gauge=owner.getSourceCustomGaugeInputs();
                if(!gauge.skillIds().equals(List.of(30190,30191,30192,30024,30025)))return null;
                customGaugeSynchronized=gauge.payloadObserved()&&gauge.ba0()!=null&&gauge.ba0()==.05f
                        &&gauge.ba4()!=null&&gauge.ba4()==.1f&&gauge.ba8()!=null&&gauge.ba8()==.05f
                        &&gauge.customFeatures().query(15)==dev.capsulearena.movement.SourceGaugeRuntime.Truth.YES
                        &&gauge.customFeatures().query(16)==dev.capsulearena.movement.SourceGaugeRuntime.Truth.YES;
                if(!customGaugeSynchronized)throw new IllegalStateException("real C2S/S2C custom option payload differs");
                synchronizedCustomGauge=new GsonBuilder().create().toJsonTree(gauge).getAsJsonObject();
                var weapon=owner.getUnitDefinition().getCombatWeapon(1);
                if(weapon==null||weapon.getSourceWeaponId()!=41002
                        ||!"0209".equals(owner.getUnitDefinition().getModelId())
                        ||!"beam rifle".equals(owner.getUnitDefinition().getSourceWeaponAttachmentNodesForSlot(1).getFirst()))
                    throw new IllegalStateException("literal 10001/slot1/41002/0209/beam rifle identity drifted");
                ammoBefore=owner.getSyncedWeaponHudAmmoCurrent(1);sequenceBefore=owner.getCombatActionSequence();
                key(mc.options.keyJump.getKey().getValue(),true);next(3);return null;
            }
            if(stage==3){
                if(jumpStartSeen&&!jumpReleased){
                    key(mc.options.keyJump.getKey().getValue(),false);jumpReleased=true;
                }
                if(jumpStartSeen&&owner.onGround())
                    throw new IllegalStateException("actual Space jump landed before airborne ranged input");
                boolean literalOpportunityElapsed=jumpStartSeen&&jumpStartEntityTick>=0
                        &&owner.tickCount-jumpStartEntityTick>=jumpStartOpportunityTicks;
                if(!jumpStartSeen||(!jumpStartTerminalObserved&&!literalOpportunityElapsed))return null;
                airborneAtAttack=!owner.onGround();
                if(!airborneAtAttack)throw new IllegalStateException("literal jump Start opportunity ended after landing");
                ArenaRuntimeTests.pressPrimaryAttack(2);next(4);return null;
            }
            if(stage==4){
                if(owner.getSyncedAttackFsmState()!=AttackState.RANGE_ATTACK
                        ||owner.getCombatActionSequence()<=sequenceBefore)return null;
                ArenaRuntimeTests.releasePrimaryAttack();sequence=owner.getCombatActionSequence();
                selectedSourceModel=owner.getCombatPlaybackSourceModel();
                selectedSourceAction=owner.getCombatPlaybackSourceAction();
                selectedAnimation=owner.getCombatPlaybackAnimationId();
                admittedPredictedJumpAction=owner.getPredictedSourceJumpActionSnapshot();
                admittedJumpAction=owner.getAuthoritativeSourceJumpSnapshot();
                frozenInitJumpState=owner.getSourceRangedInitJumpState();
                frozenInitTerrainFlags=owner.getSourceRangedInitTerrainFlags();
                airborneAtAttack&=!owner.onGround();next(5);return null;
            }
            if(stage==5){
                if(owner.getCombatActionSequence()==sequence
                        &&owner.getSyncedAttackFsmState()==AttackState.RANGE_ATTACK){settled=0;return null;}
                if(++settled<4)return null;
                ammoAfter=owner.getSyncedWeaponHudAmmoCurrent(1);
                PacketDistributor.sendToServer(new dev.capsulearena.network.BareMetalMovementLoadoutPayload(""));next(6);return null;
            }
            if(stage==6){
                var gauge=owner.getSourceCustomGaugeInputs();if(!gauge.skillIds().isEmpty())return null;
                customGaugeCleared=gauge.payloadObserved()&&gauge.ba8()!=null&&gauge.ba8()==0
                        &&gauge.customFeatures().query(16)==dev.capsulearena.movement.SourceGaugeRuntime.Truth.NO;
                if(!customGaugeCleared)throw new IllegalStateException("authoritative empty metadata did not remove custom options");
                return finish();
            }
            return null;
        }catch(Throwable e){
            failures++;frameFailure=e.toString();
            CapsuleArena.LOGGER.error("[Arena airborne ranged jump] failed",e);return finish();
        }
    }
    private static Integer tickMovingEmptyControl(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try {
            if(++ticks>320)throw new IllegalStateException("empty-control moving ranged timeout stage="+stage);
            if(!frameFailure.isEmpty())throw new IllegalStateException(frameFailure);
            if(stage==0){
                var request=new BareMetalCombatFixturePayload("13028","visual_melee_no_target");
                generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;
            }
            var owner=current();
            if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            observeProjectiles(owner);
            if(stage==1){
                if(ticks<14||UnitMeshRenderer.lastActionDraw(owner)==null||!owner.onGround())return null;
                ArenaKeyboardFixture.tapSlot(2);next(2);return null;
            }
            if(stage==2){
                if(owner.getWeaponSlot()!=2||owner.getSyncedAttackFsmState()!=AttackState.IDLE)return null;
                key(mc.options.keyUp.getKey().getValue(),true);next(3);return null;
            }
            if(stage==3){
                if(owner.getVisualMovementFsmState()!=MovementState.RUN||owner.getMovementDirection()!=1||ticks<4)return null;
                ammoBefore=owner.getSyncedWeaponHudAmmoCurrent(2);
                weaponSoundSequenceBefore=owner.getWeaponSoundSequence();
                ArenaRuntimeTests.pressPrimaryAttack(2);next(4);return null;
            }
            if(stage==4){
                if(owner.getSyncedAttackFsmState()!=AttackState.RANGE_ATTACK)return null;
                ArenaRuntimeTests.releasePrimaryAttack();sequence=owner.getCombatActionSequence();
                if(owner.getSourceRangedInitMovementState()!=MovementState.RUN||owner.getSourceRangedInitDirection()!=1)
                    throw new IllegalStateException("server ranged Init did not retain the accepted forward RUN carrier");
                if(owner.getCombatActiveSlot()!=2
                        ||!"1974".equals(owner.getCombatPlaybackSourceModel())
                        ||!"atk03_run_forward".equals(owner.getCombatPlaybackSourceAction())
                        ||!"9793".equals(owner.getCombatPlaybackAnimationId())
                        ||owner.getCombatPlaybackSourceFrames()!=21)
                    throw new IllegalStateException("actual S2C playback did not bind exact 1974/atk03_run_forward/9793");
                var profile=SourceActionControlRegistry.get("1974","atk03_run_forward","9793");
                if(profile==null||!profile.controls().isEmpty()
                        ||!SourceActionControlRegistry.presentationReleaseFrames(
                                "1974","atk03_run_forward","9793").equals(List.of(5,8,11,14)))
                    throw new IllegalStateException("packaged empty-control action identity or qualified presentation candidates drifted");
                emptyControlProfileVerified=true;
                var sourceModel=ArenaModelManager.getModel(owner.getUnitDefinition().getModelLocation());
                var sourceAction=sourceModel.getObsDataStore().getAnimation("atk03_run_forward");
                if(sourceAction==null||sourceAction.getTotalEventCount()!=28)
                    throw new IllegalStateException("actual packaged moving OBS action identity drifted");
                sourceObsEventCount=sourceAction.getTotalEventCount();
                sourceObsSoundEventCount=(int)sourceAction.getEvents().values().stream().flatMap(List::stream)
                        .filter(event->event.resolvedType()==AnimEventType.SOUND).count();
                if(sourceObsSoundEventCount!=0)
                    throw new IllegalStateException("source-empty moving action unexpectedly contains OBS SOUND");
                sourceActionNoObsSoundVerified=true;
                var weapon=owner.getUnitDefinition().getCombatWeapon(2);
                if(weapon==null||weapon.getSourceWeaponId()!=41193
                        ||!"sdrs\\0160.zsd".equalsIgnoreCase(weapon.getSourceProfile().soundPath()))
                    throw new IllegalStateException("weapon 41193 literal sound-path identity drifted");
                sourceWeaponSoundPathVerified=true;next(5);return null;
            }
            if(stage==5){
                ammoAfter=owner.getSyncedWeaponHudAmmoCurrent(2);
                if(owner.getCombatActionSequence()==sequence
                        &&owner.getSyncedAttackFsmState()==AttackState.RANGE_ATTACK)return null;
                key(mc.options.keyUp.getKey().getValue(),false);return finish();
            }
            return null;
        }catch(Throwable e){
            failures++;frameFailure=e.toString();CapsuleArena.LOGGER.error("[Arena moving empty-control ranged] failed",e);return finish();
        }
    }
    /** Test-only readback of the real ordinary RangeInit factory choice. */
    public static void observeOrdinaryReleaseSelection(UnitEntity owner,int slot,int member,String node,
            SourceActionTiming.Message message,SourceOrdinaryRangedPose.Sample cpuPose,
            SourceHardpointSnapshot transportPose,net.minecraft.world.phys.Vec3 selectedOrigin){
        if(done||!airborneJump()||!activeScenario()||slot!=1||!"10001".equals(owner.getUnitId())
                ||ownerId>=0&&owner.getId()!=ownerId)return;
        var gson=new GsonBuilder().create();var row=new JsonObject();
        row.addProperty("client",owner.level().isClientSide());row.addProperty("owner",owner.getId());
        row.addProperty("form",owner.getUnitId());row.addProperty("slot",slot);row.addProperty("member",member);
        row.addProperty("node",node);row.addProperty("serverTick",owner.level().getGameTime());
        row.addProperty("sourceModel",owner.getCombatPlaybackSourceModel());
        row.addProperty("sourceAction",owner.getCombatPlaybackSourceAction());
        row.addProperty("animation",owner.getCombatPlaybackAnimationId());
        row.add("message",gson.toJsonTree(message));row.add("cpuPose",gson.toJsonTree(cpuPose));
        row.add("transportPose",gson.toJsonTree(transportPose));
        row.add("ownerPosition",gson.toJsonTree(owner.position()));
        row.add("selectedOrigin",gson.toJsonTree(selectedOrigin));RELEASE_SELECTIONS.add(row);
    }
    private static void observeJumpStart(UnitEntity owner){
        var draw=UnitMeshRenderer.lastActionDraw(owner);
        var advance=UnitMeshRenderer.lastPlaybackAdvance(owner);
        var obs=UnitMeshRenderer.lastObsDispatch(owner);
        boolean exactAnimation=draw!=null&&draw.animation()!=null&&draw.animation().getPath().endsWith("/0622.ani");
        boolean exactAction=draw!=null&&"jump_01".equals(draw.sourceAction())
                ||obs!=null&&"jump_01".equals(obs.action());
        if(exactAnimation&&exactAction&&advance!=null){
            jumpStartFrames++;
            if(!jumpStartSeen){
                jumpStartSeen=true;jumpStartEpoch=advance.epoch();jumpStartEntityTick=owner.tickCount;
                jumpStartInitialRate=advance.consumedRate()>0?advance.consumedRate():advance.nextRate();
                jumpStartTerminalFrame=advance.terminalFrame();
                float framesPerTick=dev.capsulearena.client.animation.AnimationState.FRAME_RATE_RATIO
                        *Math.max(0.0001f,jumpStartInitialRate);
                jumpStartOpportunityTicks=Math.max(1,(int)Math.ceil(
                        Math.max(0,jumpStartTerminalFrame-advance.currentFrame())/framesPerTick)+1);
            }
            if(advance.epoch()==jumpStartEpoch){
                jumpStartMaximumFrame=Math.max(jumpStartMaximumFrame,advance.currentFrame());
                jumpStartTerminalFrame=Math.max(jumpStartTerminalFrame,advance.terminalFrame());
                if(advance.wasFinished()||advance.currentFrame()+0.001f>=advance.terminalFrame())
                    jumpStartTerminalObserved=true;
            }
        }else if(jumpStartSeen&&!jumpStartTerminalObserved){
            jumpStartExitedBeforeTerminal=true;
        }
    }
    private static JsonObject airborneSample(UnitEntity owner){
        var gson=new GsonBuilder().create();var row=new JsonObject();
        row.addProperty("stage",stage);row.addProperty("stageTick",ticks);
        row.addProperty("gameTick",owner.level().getGameTime());row.addProperty("entityTick",owner.tickCount);
        row.addProperty("grounded",owner.onGround());row.addProperty("weaponSlot",owner.getWeaponSlot());
        row.addProperty("combatSlot",owner.getCombatActiveSlot());
        row.addProperty("attackState",owner.getSyncedAttackFsmState().name());
        row.addProperty("actionSequence",owner.getCombatActionSequence());
        row.addProperty("movement",owner.getVisualMovementFsmState().name());
        row.addProperty("movementDirection",owner.getMovementDirection());
        row.addProperty("physicalSpace",owner.getClientSourcePhysicalJumpHeld());
        row.addProperty("clientJumpActive",owner.isClientSourceJumpActive());
        row.addProperty("clientJumpFrames",owner.getClientSourceJumpFrames());
        row.addProperty("clientJumpStep",owner.getClientSourceVerticalStep());
        row.addProperty("sourceModel",owner.getCombatPlaybackSourceModel());
        row.addProperty("sourceAction",owner.getCombatPlaybackSourceAction());
        row.addProperty("sourceAnimation",owner.getCombatPlaybackAnimationId());
        row.addProperty("sourceFrames",owner.getCombatPlaybackSourceFrames());
        row.addProperty("sourceRangedInitJumpState",owner.getSourceRangedInitJumpState());
        row.addProperty("sourceRangedInitTerrainFlags",owner.getSourceRangedInitTerrainFlags());
        row.addProperty("sourceJumpActionState",owner.getSourceJumpActionState());
        row.addProperty("ammo",owner.getSyncedWeaponHudAmmoCurrent(1));
        row.add("position",gson.toJsonTree(owner.position()));
        row.add("actionDraw",gson.toJsonTree(UnitMeshRenderer.lastActionDraw(owner)));
        row.add("playbackAdvance",gson.toJsonTree(UnitMeshRenderer.lastPlaybackAdvance(owner)));
        row.add("singleActionClock",gson.toJsonTree(UnitMeshRenderer.singleActionClock(owner)));
        row.add("presentedJumpAction",gson.toJsonTree(UnitMeshRenderer.jumpDrawAuthority(owner)));
        row.add("modelPlayback",gson.toJsonTree(UnitMeshRenderer.modelPlaybackSnapshot(owner,owner.getUnitId())));
        row.add("obsDispatch",gson.toJsonTree(UnitMeshRenderer.lastObsDispatch(owner)));
        row.add("replicatedPlayback",gson.toJsonTree(owner.getReplicatedSourcePlaybackSnapshot()));
        var predictedJumpAction=owner.getPredictedSourceJumpActionSnapshot();
        row.add("predictedJumpAction",gson.toJsonTree(predictedJumpAction));
        row.add("authoritativeJumpAction",gson.toJsonTree(owner.getAuthoritativeSourceJumpSnapshot()));
        row.add("localJumpAction",gson.toJsonTree(predictedJumpAction));
        row.add("poseBank",gson.toJsonTree(owner.getSourceWeaponPoseBankObservation(1)));
        row.add("muzzle",gson.toJsonTree(owner.getSourceMuzzleSnapshot(1,8)));
        return row;
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        int firstStage=airborneJump()?3:movingEmptyControl()?3:2;
        int lastStage=contentActor()?6:airborneJump()?5:movingEmptyControl()?5:4;
        if(done||stage<firstStage||stage>lastStage||!activeScenario())return;
        var owner=current();if(owner==null||owner.getTestFixtureGeneration()!=generation)return;
        var draw=UnitMeshRenderer.lastActionDraw(owner);if(draw==null||draw.renderTick()!=owner.level().getGameTime())return;
        try {
            if(FRAMES.size()>=(airborneJump()?360:240))throw new IllegalStateException("bounded ranged world-frame capture exceeded");
            if(archive==null)archive=new BoundedFrameArchive<>(output.resolve("frames.zip"),
                    LosslessFastPng.profiledEncoder(com.mojang.blaze3d.platform.NativeImage::getWidth,
                            com.mojang.blaze3d.platform.NativeImage::getHeight,
                            com.mojang.blaze3d.platform.NativeImage::getPixelsRGBA),
                    airborneJump()?360:240,airborneJump()?360:240,96L*1024*1024,
                    (airborneJump()?768L:512L)*1024*1024);
            var gson=new GsonBuilder().create();var row=new JsonObject();row.add("draw",gson.toJsonTree(draw));
            row.addProperty("sequence",owner.getCombatActionSequence());row.addProperty("initMovement",owner.getSourceRangedInitMovementState().name());
            row.addProperty("initDirection",owner.getSourceRangedInitDirection());row.addProperty("liveDirection",owner.getMovementDirection());
            if(contentWeapon())row.addProperty("contentCapacity",owner.getSyncedWeaponHudAmmoMax(0));
            if(contentActor()){
                row.add("commonActor",gson.toJsonTree(owner.getCommonActorInputs()));row.add("resolvedActorMotion",gson.toJsonTree(owner.getResolvedActorMotion()));
                row.add("position",gson.toJsonTree(owner.position()));row.addProperty("maximumHealth",owner.getMaxHealth());row.addProperty("actorStage",stage);
                if(stage>=5){actorDriveFrames++;actorBoostObserved|=owner.getVisualMovementFsmState()==MovementState.BOOST_DASH;}
            }
            row.addProperty("liveMovement",owner.getVisualMovementFsmState().name());row.addProperty("serverActionUpdate",owner.getOwnerAxisActionSourceUpdate());
            row.addProperty("ammo",owner.getSyncedWeaponHudAmmoCurrent(airborneJump()?1:movingEmptyControl()?2:0));
            row.addProperty("gameTick",owner.level().getGameTime());
            row.addProperty("playbackSourceModel",owner.getCombatPlaybackSourceModel());
            row.addProperty("playbackSourceAction",owner.getCombatPlaybackSourceAction());
            row.addProperty("playbackAnimation",owner.getCombatPlaybackAnimationId());
            row.addProperty("playbackSourceFrames",owner.getCombatPlaybackSourceFrames());
            row.addProperty("sourceRangedInitJumpState",owner.getSourceRangedInitJumpState());
            row.addProperty("sourceRangedInitTerrainFlags",owner.getSourceRangedInitTerrainFlags());
            row.addProperty("sourceJumpActionState",owner.getSourceJumpActionState());
            var layers=UnitMeshRenderer.animationLayerProbe(owner);row.add("layers",gson.toJsonTree(layers));
            row.add("playbackAdvance",gson.toJsonTree(UnitMeshRenderer.lastPlaybackAdvance(owner)));
            row.add("actualFrameReceipt",gson.toJsonTree(UnitMeshRenderer.modelFrameClockProbe(owner)));
            row.add("actualPreparedLogicalPass",gson.toJsonTree(dev.capsulearena.client.MechVfx.preparedLogicalSnapshot(owner.getId())));
            row.add("actualPreparedEffects",gson.toJsonTree(dev.capsulearena.client.MechVfx.preparedLogicalEffects(owner.getId())));
            row.add("streakSubmissions",ArenaStreakSubmissionTrace.frame());
            row.add("streakRetention",ArenaStreakSubmissionTrace.retention());
            row.addProperty("sourceSwordLightPlaying",owner.isSourceSwordLightPlaying());
            row.add("singleActionClock",gson.toJsonTree(UnitMeshRenderer.singleActionClock(owner)));
            row.add("loadedAnimationAssets",gson.toJsonTree(UnitMeshRenderer.loadedAnimationAssets(owner)));
            row.add("loadedActionDisposition",gson.toJsonTree(UnitMeshRenderer.loadedActionDisposition(owner)));
            if (draw.state() == AttackState.RANGE_ATTACK && UnitMeshRenderer.singleActionClock(owner) != null
                    && UnitMeshRenderer.loadedActionDisposition(owner)
                    != dev.capsulearena.combat.SourceLoadedActionBinding.Disposition.MATCHED)
                throw new IllegalStateException("actual ordinary action clock was not qualified against its loaded MOD/ANI bytes");
            row.add("presentedJumpAction",gson.toJsonTree(UnitMeshRenderer.jumpDrawAuthority(owner)));
            row.add("modelPlayback",gson.toJsonTree(UnitMeshRenderer.modelPlaybackSnapshot(owner,owner.getUnitId())));
            row.add("obsDispatch",gson.toJsonTree(UnitMeshRenderer.lastObsDispatch(owner)));
            row.add("replicatedPlayback",gson.toJsonTree(owner.getReplicatedSourcePlaybackSnapshot()));
            var predictedJumpAction=owner.getPredictedSourceJumpActionSnapshot();
            row.add("predictedJumpAction",gson.toJsonTree(predictedJumpAction));
            row.add("authoritativeJumpAction",gson.toJsonTree(owner.getAuthoritativeSourceJumpSnapshot()));
            row.add("localJumpAction",gson.toJsonTree(predictedJumpAction));
            row.add("poseBank",gson.toJsonTree(owner.getSourceWeaponPoseBankObservation(airborneJump()?1:movingEmptyControl()?2:0)));
            row.add("muzzle",gson.toJsonTree(owner.getSourceMuzzleSnapshot(airborneJump()?1:movingEmptyControl()?2:0,8)));
            if(airborneJump()){
                observeJumpStart(owner);row.addProperty("jumpStartSeen",jumpStartSeen);
                row.addProperty("jumpStartEpoch",jumpStartEpoch);row.addProperty("jumpStartTerminalObserved",jumpStartTerminalObserved);
                row.addProperty("jumpStartExitedBeforeTerminal",jumpStartExitedBeforeTerminal);
                row.addProperty("jumpStartOpportunityTicks",jumpStartOpportunityTicks);
                row.addProperty("jumpStartOpportunityElapsed",jumpStartSeen&&jumpStartEntityTick>=0
                        &&owner.tickCount-jumpStartEntityTick>=jumpStartOpportunityTicks);
                if(stage>=4&&draw.state()==AttackState.RANGE_ATTACK){
                    attackFrames++;
                    if("0209".equals(owner.getCombatPlaybackSourceModel())
                            &&"atk02_jump".equals(owner.getCombatPlaybackSourceAction())
                            &&"2930".equals(owner.getCombatPlaybackAnimationId())
                            &&draw.animation()!=null&&draw.animation().getPath().endsWith("/2930.ani"))
                        MATCHING_ACTION_TICKS.add(draw.renderTick());
                }
            }
            long captureStarted=System.nanoTime();
            var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
            long captureFinished=System.nanoTime(),elapsed=captureFinished-captureStarted;
            captureNanos+=elapsed;captureMaximumNanos=Math.max(captureMaximumNanos,elapsed);
            String name=String.format(java.util.Locale.ROOT,"%05d.png",FRAMES.size());
            row.addProperty("file",name);row.addProperty("width",image.getWidth());row.addProperty("height",image.getHeight());
            row.addProperty("captureStartedNanos",captureStarted);row.addProperty("captureFinishedNanos",captureFinished);
            row.addProperty("captureNanos",elapsed);
            if(!archive.submit(image,(long)image.getWidth()*image.getHeight()*4,
                    frame->ENCODED_FRAMES.put(frame.file(),frame)))
                throw new IllegalStateException("bounded ranged frame archive refused a frame");
            row.add("camera",gson.toJsonTree(camera.getPosition()));
            row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));FRAMES.add(row);
            if(!airborneJump()&&!movingEmptyControl()&&stage==4&&owner.getCombatActionSequence()==sequence&&draw.state()==AttackState.RANGE_ATTACK
                    &&owner.getMovementDirection()==3&&owner.getVisualMovementFsmState()==MovementState.RUN){
                if(owner.getSourceRangedInitDirection()!=4||!draw.animation().getPath().endsWith("22424.ani")
                        ||!draw.sourceAction().equals("atk01_run_left"))throw new IllegalStateException("live steering restarted/reselected admitted ranged animation");
                if(layers==null||!layers.active()||!layers.primaryAnimation().equals("22424.ani")
                        ||!layers.secondaryAnimation().equals("22464.ani")||layers.primaryNodes()<=0||layers.secondaryNodes()<=0)
                    throw new IllegalStateException("actual source upper-left/lower-right model slots did not stay independent");
                RIGHT_TICKS.add(draw.renderTick());
            }
            if(movingEmptyControl()&&stage>=4&&draw.state()==AttackState.RANGE_ATTACK){
                // S2C can be drawn before the next fixture tick observes it.
                // Bind this read-only counter at that first actual draw; the
                // input/tick state machine still releases primary normally.
                if(sequence==0)sequence=owner.getCombatActionSequence();
                if(owner.getCombatActionSequence()!=sequence)
                    throw new IllegalStateException("empty-control draw crossed the admitted action sequence");
                if(owner.getMovementDirection()!=1||owner.getVisualMovementFsmState()!=MovementState.RUN
                        ||owner.getSourceRangedInitDirection()!=1
                        ||!draw.animation().getPath().endsWith("9793.ani")
                        ||!"atk03_run_forward".equals(draw.sourceAction())
                        ||draw.activeSlot()!=2||draw.unexpectedSwapDraws()!=0||draw.rewinds()!=0
                        ||!"1974".equals(owner.getCombatPlaybackSourceModel())
                        ||!"atk03_run_forward".equals(owner.getCombatPlaybackSourceAction())
                        ||!"9793".equals(owner.getCombatPlaybackAnimationId()))
                    throw new IllegalStateException("actual renderer did not retain exact empty-control moving action");
                var clock=UnitMeshRenderer.singleActionClock(owner);
                if(clock==null||clock.renderTick()!=draw.renderTick()||clock.sequence()!=draw.sequence()
                        ||!"9793".equals(clock.animation())
                        ||Math.abs(clock.actualFrame()-draw.frame())>1e-4
                        ||Math.abs(clock.sampledFrame()-draw.frame())>1e-4)
                    throw new IllegalStateException("empty-control raw clock observation is not bound to the actual draw");
                MATCHING_ACTION_TICKS.add(draw.renderTick());observeProjectiles(owner);
            }
        }catch(Exception e){frameFailure=e.toString();}
    }
    private static Integer finish(){
        if(movingEmptyControl()&&failures==0)try{verifyMovingEmptyControl();}
        catch(Exception e){failures++;frameFailure=e.toString();}
        if(airborneJump())verifyAirborneJump();
        done=true;cleanup();return archiveDrain==null?writeReceipt():null;
    }
    /** Only after every accepted NativeImage was encoded, archived and closed. */
    private static Integer writeReceipt(){
        try {
            long encodeNanos=0,encodeMaximumNanos=0,archiveWriteNanos=0,archiveWriteMaximumNanos=0;
            if(archive!=null){
                var state=archive.snapshot();
                if(!state.failure().isBlank()||state.pending()!=0||state.written()!=FRAMES.size()
                        ||state.submitted()!=FRAMES.size()||ENCODED_FRAMES.size()!=FRAMES.size()){
                    failures++;if(frameFailure.isEmpty())frameFailure="incomplete ranged lossless frame archive: "+state;
                }
            }
            for(var row:FRAMES){
                var encoded=ENCODED_FRAMES.get(row.get("file").getAsString());
                if(encoded==null){
                    failures++;if(frameFailure.isEmpty())frameFailure="actual ranged world frame was not archived";
                    row.addProperty("archiveFailure","missing encoded frame");continue;
                }
                long encodedNanos=encoded.pngFinishedNanos()-encoded.pngStartedNanos();
                long writtenNanos=encoded.archiveFinishedNanos()-encoded.archiveStartedNanos();
                encodeNanos+=encodedNanos;encodeMaximumNanos=Math.max(encodeMaximumNanos,encodedNanos);
                archiveWriteNanos+=writtenNanos;archiveWriteMaximumNanos=Math.max(archiveWriteMaximumNanos,writtenNanos);
                row.addProperty("sha256",encoded.sha256());
                row.addProperty("pngStartedNanos",encoded.pngStartedNanos());
                row.addProperty("pngFinishedNanos",encoded.pngFinishedNanos());
                row.addProperty("pngEncodeNanos",encodedNanos);
                row.addProperty("archiveStartedNanos",encoded.archiveStartedNanos());
                row.addProperty("archiveFinishedNanos",encoded.archiveFinishedNanos());
                row.addProperty("archiveWriteNanos",writtenNanos);
                row.addProperty("archiveWorkerThread",encoded.workerThread());
                row.addProperty("encoderQueueWaitNanos",encoded.queueWaitNanos());
                row.addProperty("encoderCpuNanos",encoded.encoderCpuNanos());
                var stages=new JsonObject();encoded.encoderStages().forEach(stages::addProperty);
                row.add("encoderStages",stages);
            }
            Files.createDirectories(output);var gson=new GsonBuilder().setPrettyPrinting().create();var r=new JsonObject();
            r.addProperty("scenario",scenario);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            if(contentWeapon())r.add("externalWeapon",contentWeaponReceipt);
            r.addProperty("passed",failures==0&&frameFailure.isEmpty());
            r.addProperty("frameFailure",frameFailure);r.addProperty("actionSequence",sequence);r.addProperty("rightSteeringTicks",RIGHT_TICKS.size());
            r.addProperty("matchingActionTicks",MATCHING_ACTION_TICKS.size());r.addProperty("ammoBefore",ammoBefore);r.addProperty("ammoAfter",ammoAfter);
            r.addProperty("emptyControlProfileVerified",emptyControlProfileVerified);r.add("projectileIds",gson.toJsonTree(PROJECTILE_IDS));
            r.addProperty("sourceActionNoObsSoundVerified",sourceActionNoObsSoundVerified);
            r.addProperty("sourceWeaponSoundPathVerified",sourceWeaponSoundPathVerified);
            r.addProperty("sourceObsEventCount",sourceObsEventCount);r.addProperty("sourceObsSoundEventCount",sourceObsSoundEventCount);
            r.addProperty("weaponSoundSequenceBefore",weaponSoundSequenceBefore);r.addProperty("weaponSoundSequenceAfter",weaponSoundSequenceAfter);
            r.add("fixedAnimationInputs",FixedAnimationInputEvidence.snapshot());
            r.addProperty("weaponSoundId",weaponSoundId);
            r.addProperty("selectedSourceModel",selectedSourceModel);r.addProperty("selectedSourceAction",selectedSourceAction);
            r.addProperty("selectedAnimation",selectedAnimation);r.addProperty("airborneAtAttack",airborneAtAttack);
            r.addProperty("coldCustomGaugeUnobserved",coldCustomGaugeUnobserved);
            r.addProperty("customGaugeSynchronized",customGaugeSynchronized);
            r.addProperty("customGaugeCleared",customGaugeCleared);r.add("synchronizedCustomGauge",synchronizedCustomGauge);
            r.addProperty("jumpStartSeen",jumpStartSeen);r.addProperty("jumpStartFrames",jumpStartFrames);
            r.addProperty("jumpStartEpoch",jumpStartEpoch);r.addProperty("jumpStartEntityTick",jumpStartEntityTick);
            r.addProperty("jumpStartInitialRate",jumpStartInitialRate);r.addProperty("jumpStartTerminalFrame",jumpStartTerminalFrame);
            r.addProperty("jumpStartMaximumFrame",jumpStartMaximumFrame);
            r.addProperty("jumpStartOpportunityTicks",jumpStartOpportunityTicks);
            r.addProperty("jumpStartTerminalObserved",jumpStartTerminalObserved);
            r.addProperty("jumpStartExitedBeforeTerminal",jumpStartExitedBeforeTerminal);
            r.addProperty("sourceRangedInitJumpState",frozenInitJumpState);
            r.addProperty("sourceRangedInitTerrainFlags",frozenInitTerrainFlags);
            r.addProperty("sourceJumpActionState",admittedJumpAction==null?0:admittedJumpAction.effectiveState());
            r.add("predictedJumpAction",gson.toJsonTree(admittedPredictedJumpAction));
            r.add("authoritativeJumpAction",gson.toJsonTree(admittedJumpAction));
            r.add("localJumpAction",gson.toJsonTree(admittedPredictedJumpAction));
            r.addProperty("expectedAirborneSelection",airborneJump()?"0209/atk02_jump/2930":"");
            r.addProperty("attackFrames",attackFrames);
            r.add("qualificationFailures",gson.toJsonTree(QUALIFICATION_FAILURES));
            r.add("trace",gson.toJsonTree(TRACE));r.add("releaseSelections",gson.toJsonTree(RELEASE_SELECTIONS));
            r.add("projectileBirths",gson.toJsonTree(PROJECTILE_BIRTHS));
            if(archive!=null)r.add("frameArchive",gson.toJsonTree(archive.snapshot()));
            var profile=new JsonObject();profile.addProperty("frameCount",FRAMES.size());
            profile.addProperty("captureNanos",captureNanos);profile.addProperty("captureMaximumNanos",captureMaximumNanos);
            profile.addProperty("pngEncodeNanos",encodeNanos);profile.addProperty("pngEncodeMaximumNanos",encodeMaximumNanos);
            profile.addProperty("archiveWriteNanos",archiveWriteNanos);
            profile.addProperty("archiveWriteMaximumNanos",archiveWriteMaximumNanos);
            profile.addProperty("drainStartedNanos",archiveDrainStartedNanos);
            profile.addProperty("drainFinishedNanos",archiveDrainFinishedNanos);
            profile.addProperty("drainNanos",archiveDrainFinishedNanos>archiveDrainStartedNanos
                    ?archiveDrainFinishedNanos-archiveDrainStartedNanos:0);
            r.add("captureProfile",profile);
            r.add("frames",gson.toJsonTree(FRAMES));r.add("actualObsAudio",gson.toJsonTree(AUDIO));
            r.addProperty("scope",airborneJump()
                    ?"physical weapon-slot2/Space/primary, server-published 10001 driver-owned jump_01/0622 Start-terminal authority and separately recorded local prediction, frozen Jump state3, actual C2S/S2C playback, CPU beam-rifle muzzle selection, projectile births, ammo and complete framebuffer window; full original caller/differential execution and original pixel/PCM parity remain OPEN"
                    :movingEmptyControl()
                    ?"physical W/key3/primary, actual C2S/S2C exact 1974/atk03_run_forward/9793, empty native factory controls, zero ammo/projectile/weapon-sound commits and zero source OBS SOUND; retained literal visual OBS and world renderer, not original pixel/PCM parity"
                    :"physical A/primary/D, actual C2S/S2C Init carriers and world renderer/audio; not native two-model-slot lower-pose or original pixel parity");
            var p=output.resolve("receipt.json");Files.writeString(p,gson.toJson(r)+"\n");
            for(var file:List.of(p,output.resolve("frames.zip")))if(Files.isRegularFile(file)){
                var a=new JsonObject();a.addProperty("path",root().relativize(file).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(file)));
                a.addProperty("kind",artifactKind(file.equals(p)));ARTIFACTS.add(a);}
            CapsuleArena.LOGGER.info("[Arena ranged Init] scenario={} passed={} rightTicks={} matchingTicks={} projectiles={} frames={}",
                    scenario,failures==0,RIGHT_TICKS.size(),MATCHING_ACTION_TICKS.size(),PROJECTILE_IDS.size(),FRAMES.size());
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("ranged Init steering evidence failed",e);}return failures;}
    public static void cleanup(){ArenaRuntimeTests.releasePrimaryAttack();net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(SOUND);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(BIRTH);
        var mc=Minecraft.getInstance();if(mc.player!=null){key(mc.options.keyLeft.getKey().getValue(),false);key(mc.options.keyRight.getKey().getValue(),false);
            key(mc.options.keyUp.getKey().getValue(),false);key(mc.options.keyJump.getKey().getValue(),false);}
        if(archive!=null&&!archive.snapshot().admissionClosed()){
            archiveDrainStartedNanos=System.nanoTime();archiveDrain=archive.finish(()->0);
        }}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static void observeProjectiles(UnitEntity owner){
        if(owner.level()==null)return;
        for(var projectile:owner.level().getEntitiesOfClass(ArenaProjectileEntity.class,owner.getBoundingBox().inflate(160),
                p->p.getOwner()==owner&&!p.isImpactOnly()&&p.getSourceWeaponId()==41193))PROJECTILE_IDS.add(projectile.getId());
    }
    private static void verifyMovingEmptyControl(){
        var owner=current();
        if(owner!=null){
            observeProjectiles(owner);ammoAfter=owner.getSyncedWeaponHudAmmoCurrent(2);
            weaponSoundSequenceAfter=owner.getWeaponSoundSequence();weaponSoundId=owner.getLastWeaponSoundId();
        }
        if(!emptyControlProfileVerified)throw new IllegalStateException("empty-control source profile was not authenticated");
        if(!sourceActionNoObsSoundVerified||sourceObsEventCount!=28||sourceObsSoundEventCount!=0)
            throw new IllegalStateException("source-empty moving OBS sound contract was not authenticated");
        if(!sourceWeaponSoundPathVerified||weaponSoundSequenceAfter!=weaponSoundSequenceBefore)
            throw new IllegalStateException("weapon 41193 borrowed weapon-sound telemetry without a native factory message");
        if(MATCHING_ACTION_TICKS.size()<3)throw new IllegalStateException("fewer than three actual exact-action renderer ticks");
        if(ammoBefore<0||ammoAfter!=ammoBefore)throw new IllegalStateException("empty native factory program committed ammo");
        if(!PROJECTILE_IDS.isEmpty()||!RELEASE_SELECTIONS.isEmpty())throw new IllegalStateException("empty native factory program created a compatibility projectile/release");
        if(!AUDIO.isEmpty())throw new IllegalStateException("source-empty moving action borrowed or synthesized an OBS audio channel");
    }
    private static void verifyAirborneJump(){
        var owner=current();
        if(owner!=null){
            observeProjectiles(owner);ammoAfter=owner.getSyncedWeaponHudAmmoCurrent(1);
        }
        qualify(jumpStartSeen&&jumpStartFrames>0,
                "actual jump_01/0622 renderer epoch was never observed");
        qualify(jumpStartTerminalObserved||owner!=null&&jumpStartEntityTick>=0
                        &&owner.tickCount-jumpStartEntityTick>=jumpStartOpportunityTicks,
                "firing began without a literal ANI/rate-derived jump_01 terminal opportunity");
        qualify(airborneAtAttack,"actual primary input was not admitted while physically airborne");
        var player=Minecraft.getInstance().player;
        qualify(admittedJumpAction!=null&&admittedJumpAction.available()
                        &&admittedJumpAction.terminalObserved()
                        &&admittedJumpAction.firstTerminalSourceStep()>0
                        &&admittedJumpAction.firstTerminalSourceStep()<=admittedJumpAction.sourceStep()
                        &&admittedJumpAction.effectiveState()==dev.capsulearena.movement.SourceJumpActionRuntime.JUMP
                        &&admittedJumpAction.epoch()>0&&admittedJumpAction.handle()==admittedJumpAction.epoch()
                        &&"10001".equals(admittedJumpAction.unit())
                        &&"0209".equals(admittedJumpAction.model())&&"0622".equals(admittedJumpAction.animation())
                        &&player!=null&&player.getUUID().equals(admittedJumpAction.driver()),
                "Range admission lacked server-published exact driver/unit/B0-owned 0209/0622 Start-terminal authority");
        qualify(frozenInitJumpState==dev.capsulearena.movement.SourceJumpActionRuntime.JUMP,
                "RangeInit did not freeze promoted source Jump state3");
        qualify("0209".equals(selectedSourceModel)
                        &&"atk02_jump".equals(selectedSourceAction)
                        &&"2930".equals(selectedAnimation),
                "actual S2C selected "+selectedSourceModel+"/"+selectedSourceAction+"/"+selectedAnimation
                        +" instead of original qualified Jump 0209/atk02_jump/2930");
        qualify(MATCHING_ACTION_TICKS.size()>=2,
                "actual renderer never retained 2930.ani on two airborne attack ticks");
        qualify(attackFrames>=2,"complete airborne firing renderer window was not captured");
        qualify(ammoBefore>=0&&ammoAfter==ammoBefore-1,
                "actual airborne primary did not consume exactly one slot1 round");
        qualify(PROJECTILE_BIRTHS.stream().anyMatch(row->!row.get("client").getAsBoolean()
                        &&row.get("weapon").getAsInt()==41002),
                "no authoritative weapon41002 projectile birth was observed");
        qualify(RELEASE_SELECTIONS.stream().anyMatch(ArenaRangedInitClientTest::qualifiedAirborneRelease),
                "CPU factory/muzzle did not select 0209/2930 member0 beam rifle");
        qualify(!jumpStartExitedBeforeTerminal,
                "OPEN source Jump producer: compatibility renderer left 0622 before its observed terminal");
    }
    private static boolean qualifiedAirborneRelease(JsonObject row){
        if(!row.has("slot")||row.get("slot").getAsInt()!=1||!row.has("member")||row.get("member").getAsInt()!=0
                ||!row.has("node")||!"beam rifle".equals(row.get("node").getAsString())
                ||!row.has("cpuPose")||row.get("cpuPose").isJsonNull()
                ||!row.has("selectedOrigin")||row.get("selectedOrigin").isJsonNull())return false;
        var pose=row.getAsJsonObject("cpuPose");
        return pose.has("form")&&"10001".equals(pose.get("form").getAsString())
                &&pose.has("model")&&"0209".equals(pose.get("model").getAsString())
                &&pose.has("animation")&&"2930".equals(pose.get("animation").getAsString());
    }
    private static void qualify(boolean condition,String message){
        if(condition)return;failures++;QUALIFICATION_FAILURES.add(message);
    }
    private static String outputPrefix(){
        return contentWeapon()?"content-weapon-":airborneJump()?"ranged-airborne-jump-":movingEmptyControl()?"ranged-empty-control-":"ranged-init-";
    }
    private static String artifactKind(boolean receipt){
        if(airborneJump())return receipt?"ranged-airborne-jump-trace":"ranged-airborne-jump-world-frames";
        if(movingEmptyControl())return receipt?"ranged-empty-control-trace":"ranged-empty-control-world-frames";
        return receipt?"ranged-init-steering-trace":"ranged-init-steering-world-frames";
    }
    private static boolean activeScenario(){return scenario.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    private static boolean movingEmptyControl(){return EMPTY_CONTROL_SCENARIO.equals(scenario);}
    private static boolean airborneJump(){return AIRBORNE_JUMP_SCENARIO.equals(scenario);}
    private static boolean contentWeapon(){return CONTENT_WEAPON_SCENARIO.equals(scenario)||contentActor();}
    private static boolean contentActor(){return CONTENT_ACTOR_SCENARIO.equals(scenario);}
    private static void key(int value,boolean down){ArenaKeyboardFixture.key(value,down?org.lwjgl.glfw.GLFW.GLFW_PRESS:org.lwjgl.glfw.GLFW.GLFW_RELEASE);}
    private static void next(int value){stage=value;ticks=0;}
    private static UnitEntity current(){var player=Minecraft.getInstance().player;return player!=null&&player.getVehicle() instanceof UnitEntity g?g:null;}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] b)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
}
