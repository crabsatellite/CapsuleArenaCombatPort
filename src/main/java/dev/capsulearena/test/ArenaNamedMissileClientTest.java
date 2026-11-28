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
import dev.capsulearena.combat.SourceWeaponContactStatus;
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

/** Natural named-missile terminal windows; no damage/ammo/actor-state/expiry helper. */
public final class ArenaNamedMissileClientTest {
    public static final String BOOM="runtime_input_named_boomerang_hit";
    public static final String CHAIN="runtime_input_named_chain_hit";
    public static final String LINEAR="runtime_input_named_anchor_hit";
    public static final String MISS="runtime_input_named_boomerang_miss";
    private static final java.util.Map<String,List<JsonObject>> ARTIFACTS=new HashMap<>();
    private static String scenario,unit;
    private static int weapon,slot,stage,ticks,failures,generation,targetId,actorId,ammoBefore,minimumAmmo,aimTicks;
    private static int modelDraws,actionDraws,soundBefore,activeSounds,primarySounds,explosionSounds;
    private static final List<Long> primarySoundNanos = new java.util.ArrayList<>();
    private static final List<Long> primarySoundGameTicks = new java.util.ArrayList<>();
    private static final java.util.Queue<JsonObject> primarySoundAudio = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static List<Integer> expectedPrimarySoundFrames = List.of();
    private static int ownerId = -1;
    private static long explosionSoundTick=-1L, impactObservationTick=-1L;
    private static Vec3 explosionSoundPosition=Vec3.ZERO, impactObservationPosition=Vec3.ZERO;
    private static int victimHurtSounds, initialVictimReactionSequence;
    private static JsonArray audioRows;
    private static String expectedPrimarySoundPath() {
        // The named missile's actual producer is the carrier ANI/OBS SOUND
        // action, not the weapon GDT soundPath. Current source carriers emit
        // 0153 for the boomerang family and 0147 for chain/anchor.
        return BOOM.equals(scenario) || MISS.equals(scenario)
                ? (ContentIdentity.root()+".sfx.0153") : (ContentIdentity.root()+".sfx.0147");
    }
    /**
     * The source 2215.mod atk02_stay OBS timeline has three distinct SOUND
     * events for the unit 15017 boomerang (source frames 10, 12 and 14).  The
     * chain/anchor carrier has one at source frame 20. This is separate from the
     * weapon action sequence, which must still advance exactly once per input.
     */
    private static int expectedPrimarySoundEvents() {
        return expectedPrimarySoundFrames.size();
    }
    private static boolean done,impactSeen,clientDamageSeen,contactCaptured;
    private static SourceMouseProfile mouse;
    private static JsonArray rows;
    private static Path output;
    private static CompletableFuture<Sample> pending;
    private static CompletableFuture<Void> offAxisArrangement;
    private static volatile ArenaProjectileEntity serverActor;
    private static final java.util.Queue<net.minecraft.client.resources.sounds.SoundInstance> SOUNDS=new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> AUDIO=event->{
        if(handles(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")) &&event.getSound().getLocation().getNamespace().equals(ContentIdentity.namespace())) {
            SOUNDS.add(event.getSound());
            String path=event.getSound().getLocation().getPath();
            var mc=Minecraft.getInstance();
            var provenance = event.getSound() instanceof dev.capsulearena.client.audio.SourceObsSoundInstance obs
                    ? obs.sourceEvent() : null;
            boolean victimObs=false;
            if(targetId>=0 && mc.level!=null
                    && provenance != null && provenance.entityId() == targetId
                    && provenance.producer().equals("victim-hurt-obs")
                    && mc.level.getEntity(targetId) instanceof UnitEntity victim) {
                victimHurtSounds++;
                victimObs=true;
                var row=new JsonObject();row.addProperty("tick",mc.level.getGameTime());
                row.addProperty("sound",path);row.addProperty("victim",victim.getId());
                row.addProperty("reactionSequence",victim.getHitReactionSequence());
                row.addProperty("state",victim.getSyncedAttackFsmState().name());
                row.add("sourceEvent",new GsonBuilder().create().toJsonTree(provenance));
                audioRows.add(row);
            }
            // Channel metadata distinguishes the true source owner from other
            // entities playing the same sound; a matching sound ID alone is weak.
            if(!victimObs && path.equals(expectedPrimarySoundPath())) {
                primarySounds++;
                primarySoundNanos.add(System.nanoTime());
                primarySoundGameTicks.add(mc.level == null ? -1L : mc.level.getGameTime());
                var row = new JsonObject();
                row.addProperty("channelStartNanos",System.nanoTime());
                row.addProperty("channelStartTick",mc.level == null ? -1L : mc.level.getGameTime());
                row.addProperty("sound",path);
                row.add("sourceEvent",new GsonBuilder().create().toJsonTree(provenance));
                row.add("position",new GsonBuilder().create().toJsonTree(new Vec3(
                        event.getSound().getX(),event.getSound().getY(),event.getSound().getZ())));
                if (event.getSound() instanceof dev.capsulearena.client.audio.SourceObsSoundInstance obs) {
                    row.add("resourceIdentity", new GsonBuilder().create().toJsonTree(obs.resourceIdentity()));
                    row.addProperty("sampleSlotIndex", obs.sampleSlotIndex());
                    row.addProperty("previousVoicePlayingAtStart", obs.previousVoicePlayingAtStart());
                    row.addProperty("retired", obs.retired());
                }
                primarySoundAudio.add(row);
            }
            if(path.equals((ContentIdentity.root()+".sfx.0196"))) {
                explosionSounds++;
                explosionSoundTick = Minecraft.getInstance().level == null
                        ? -1L : Minecraft.getInstance().level.getGameTime();
                explosionSoundPosition = new Vec3(event.getSound().getX(),
                        event.getSound().getY(), event.getSound().getZ());
            }
        }
    };
    private ArenaNamedMissileClientTest() {}
    private static boolean unlockedOffAxis() {
        return BOOM.equals(scenario) && Boolean.getBoolean("capsulearena.tests.unlockedHoming");
    }
    public static boolean handles(String s){return List.of(BOOM,CHAIN,LINEAR,MISS).contains(s);}
    public static List<JsonObject> artifacts(String s){return ARTIFACTS.getOrDefault(s,List.of());}
    public static void resetForScenario(String s){
        if(!handles(s))throw new IllegalArgumentException(s);scenario=s;
        unit=CHAIN.equals(s)?"17025":LINEAR.equals(s)?"15103":"15017";
        weapon=CHAIN.equals(s)?45038:LINEAR.equals(s)?28783:45002;slot=LINEAR.equals(s)?2:1;
        stage=ticks=failures=modelDraws=actionDraws=activeSounds=aimTicks=primarySounds=explosionSounds=0;targetId=actorId=-1;
        primarySoundNanos.clear();primarySoundGameTicks.clear();
        primarySoundAudio.clear();expectedPrimarySoundFrames=List.of();ownerId=-1;
        done=impactSeen=clientDamageSeen=contactCaptured=false;pending=null;serverActor=null;rows=new JsonArray();SOUNDS.clear();ARTIFACTS.remove(s);
        offAxisArrangement = null;
        explosionSoundTick=impactObservationTick=-1L;
        victimHurtSounds=0;initialVictimReactionSequence=-1;audioRows=new JsonArray();
        explosionSoundPosition=impactObservationPosition=Vec3.ZERO;
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/named-missile-")+UUID.randomUUID());mouse=SourceMouseProfile.load();
        ArenaMouseInputController.beginDeterministicTest(mouse);net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(AUDIO);
    }
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try {
            if(++ticks>180)throw new IllegalStateException("named missile timeout stage="+stage);
            var owner=current();
            if(stage==0){var request=new BareMetalCombatFixturePayload(unit,MISS.equals(scenario)?"named_missile_miss":"named_missile_hit");
                generation=request.generation();PacketDistributor.sendToServer(request);next(1);return null;}
            if(owner==null||owner.getTestFixtureGeneration()!=generation||!owner.hasAppliedUnitDefinition())return null;
            if(stage==1){
                var targets=mc.level.getEntitiesOfClass(UnitEntity.class,owner.getBoundingBox().inflate(60),g->g!=owner&&g.isAlive()&&g.hasAppliedUnitDefinition());
                if(!MISS.equals(scenario)) {if(targets.size()!=1||targets.getFirst().getHealth()!=480)return null;targetId=targets.getFirst().getId();}
                else if(!targets.isEmpty())throw new IllegalStateException("miss scene contains a target");
                if (unlockedOffAxis()) {
                    if (offAxisArrangement == null)
                        offAxisArrangement = ArenaBareMetalHomingMissileTest.placeOffAxisTarget(mc, owner.getId(), targetId, 32);
                    if (!offAxisArrangement.isDone()) return null;
                    offAxisArrangement.join();
                    if (Math.abs(targets.getFirst().getX() - owner.getX()) <= 8) return null;
                }
                ArenaKeyboardFixture.tapSlot(slot);next(2);return null;
            }
            if(stage==2){
                if(owner.getWeaponSlot()!=slot||owner.getSyncedAttackFsmState()!=AttackState.IDLE||ticks<15)return null;
                var weaponSlot = owner.getAttackFSM().getWeaponSlot(slot);
                if(weaponSlot.getSourceWeaponId()!=weapon)throw new IllegalStateException("named weapon mismatch");
                var profile = weaponSlot.getSourceProfile();
                if (profile.hurtTypeRaw() != 0 || profile.stunBaseRaw() != 0 || profile.stunFinalRaw() != 0
                        || SourceWeaponContactStatus.hurtOverride(profile.specialFeatureId()))
                    throw new IllegalStateException("named missile fixture requires a zero-hurt contact");
                ownerId=owner.getId();
                if(expectedPrimarySoundFrames.isEmpty()) {
                    var definition=owner.getUnitDefinition();
                    var sourceWeapon=definition.getCombatWeapon(slot);
                    var sourceAction=dev.capsulearena.client.model.ArenaModelManager.getModel(definition.getModelLocation())
                            .getObsDataStore().getAnimation(sourceWeapon.getSourceObsAction("range_fire"));
                    expectedPrimarySoundFrames=sourceAction.getEvents().entrySet().stream()
                            .flatMap(entry -> entry.getValue().stream().filter(e ->
                                    e.resolvedType()==dev.capsulearena.animation.obs.AnimEventType.SOUND
                                    && dev.capsulearena.animation.obs.ObsEventProcessor.soundEventIdFromPath(
                                            sourceAction.getResourcePath(e.resourceSlotIndex())).equals(expectedPrimarySoundPath()))
                                    .map(e -> entry.getKey())).toList();
                    if(expectedPrimarySoundFrames.isEmpty())throw new IllegalStateException("source carrier has no expected SOUND markers");
                }
                var camera=mc.gameRenderer.getMainCamera();
                var target=targetId<0?null:(UnitEntity)mc.level.getEntity(targetId);
                Vec3 aim=target==null||unlockedOffAxis()?owner.getSourceCombatOrigin().add(0,0,50):target.getSourceCombatOrigin();
                Vec3 delta=aim.subtract(camera.getPosition());
                float yaw=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z)),pitch=(float)-Math.toDegrees(Math.atan2(delta.y,delta.horizontalDistance()));
                float ye=Mth.wrapDegrees(yaw-camera.getYRot()),pe=pitch-camera.getXRot();
                double denominator=owner.getSourceCameraInputScale()*(mouse.mouseSettingRaw208()*30+150);
                int dx=(int)Math.round(Math.toRadians(ye)*denominator*.75),dy=(int)Math.round(Math.toRadians(pe)*denominator*.75);
                ((SourceMouseTestAccess)(Object)mc.mouseHandler).capsulearena$injectMouseMotion(dx,mouse.invertMouseY()?-dy:dy,1.0/60);
                aimTicks=Math.abs(ye)<.5 &&Math.abs(pe)<.5?aimTicks+1:0;if(aimTicks<3)return null;
                if (target != null) initialVictimReactionSequence = target.getSourceReactionSequence();
                if (unlockedOffAxis() && mc.options.keyUse.isDown())
                    throw new IllegalStateException("off-axis boomerang probe must leave right-click released");
                ammoBefore=minimumAmmo=owner.getSyncedWeaponHudAmmoCurrent(slot);soundBefore=owner.getWeaponSoundSequence();
                ArenaRuntimeTests.pressPrimaryAttack(2);next(3);return null;
            }
            if(stage==3||stage==4){
                var draw=UnitMeshRenderer.lastActionDraw(owner);if(draw!=null&&draw.state()==AttackState.RANGE_ATTACK)actionDraws++;
                minimumAmmo=Math.min(minimumAmmo,owner.getSyncedWeaponHudAmmoCurrent(slot));
                var actors=mc.level.getEntitiesOfClass(ArenaProjectileEntity.class,owner.getBoundingBox().inflate(100),a->a.getOwner()==owner&&!a.isImpactOnly()&&a.getSourceWeaponId()==weapon);
                if(stage==3 &&!actors.isEmpty()) {
                    ArenaRuntimeTests.releasePrimaryAttack();if(actors.size()!=1)throw new IllegalStateException("one input must create one named missile");
                    actorId=actors.getFirst().getId();next(4);
                }
                if(stage==3)return null;
                var actor=mc.level.getEntity(actorId) instanceof ArenaProjectileEntity a?a:null;
                if(actor!=null) {
                    modelDraws=Math.max(modelDraws,(int)actor.getClientSourceModelDrawCount());
                    if(actor.isReturning())throw new IllegalStateException("S2C installed unsupported return");
                }
                var target=targetId<0?null:mc.level.getEntity(targetId) instanceof UnitEntity g?g:null;
                clientDamageSeen|=target!=null&&target.getHealth()<480;
                var sample=poll();if(sample==null)return null;
                if (unlockedOffAxis() && sample.moving() && sample.target()!=targetId)
                    throw new IllegalStateException("off-axis boomerang did not bind the acquired target: " + sample);
                var row=new JsonObject();row.addProperty("tick",sample.tick());row.addProperty("actorTick",sample.actorTick());
                row.addProperty("moving",sample.moving());row.addProperty("returning",sample.returning());row.addProperty("removed",sample.removed());
                row.addProperty("impactTarget",sample.impactTarget());row.addProperty("hp",sample.hp());row.addProperty("hitWeapon",sample.hitWeapon());
                row.addProperty("target",sample.target());row.addProperty("remainingLife",sample.life());row.addProperty("distance",sample.distance());
                row.addProperty("victimHurtCommandRaw", sample.hurtCommandRaw());
                row.addProperty("victimReactionSequence", sample.victimReactionSequence());
                row.add("position",new GsonBuilder().create().toJsonTree(sample.position()));row.add("velocity",new GsonBuilder().create().toJsonTree(sample.velocity()));rows.add(row);
                if(sample.returning()||sample.target()==owner.getId())throw new IllegalStateException("server retargeted owner");
                if(sample.impactTarget()==targetId &&targetId>=0) {
                    if(!impactSeen) {
                        impactObservationTick=sample.tick();
                        impactObservationPosition=sample.position();
                    }
                    impactSeen=true;if(sample.moving()||sample.velocity().lengthSqr()!=0)throw new IllegalStateException("contact didn't stop flight");
                }
                if (impactSeen && clientDamageSeen && !contactCaptured) {
                    ArenaEvidenceCapture.still(scenario + "-contact");
                    contactCaptured = true;
                }
                if(sample.removed()&&actor==null) {
                    boolean miss=MISS.equals(scenario);
                    // Binary vtable E6C678+1C binds 64C660 to CItem(type20).
                    // Named missiles bind E6C804/E6C9BC and must never inherit
                    // that unrelated item's hardcoded 0196 destruction sound.
                    if(explosionSounds!=0)
                        throw new IllegalStateException("named missile inherited CItem 0196 audio count="+explosionSounds);
                    if(modelDraws<1||actionDraws<1||primarySounds!=expectedPrimarySoundEvents()
                            || minimumAmmo!=ammoBefore-1||owner.getWeaponSoundSequence()<=soundBefore)
                        throw new IllegalStateException("named missile input/model/action/ammo/source-sound evidence absent; expected="
                                + expectedPrimarySoundEvents() + " actual=" + primarySounds);
                    if(miss) {
                        float range=owner.getAttackFSM().getWeaponSlot(slot).range;
                        if(sample.hp()!=0||sample.impactTarget()!=-1||sample.distance()<range-2||sample.target()!=-1)
                            throw new IllegalStateException("empty-scene missile did not naturally exhaust range: "+sample);
                    } else {
                        if (!impactSeen || !clientDamageSeen || !(sample.hp()>0 && sample.hp()<480) || sample.hitWeapon()!=weapon)
                            throw new IllegalStateException("normal HP target terminal not observed");
                        if (sample.hurtCommandRaw()!=0 || sample.victimReactionSequence()!=initialVictimReactionSequence)
                            throw new IllegalStateException("zero-hurt contact started a server reaction: " + sample);
                    }
                    next(5);
                }
                return null;
            }
            if(stage==5){
                if(!MISS.equals(scenario)) {
                    if(!(mc.level.getEntity(targetId) instanceof UnitEntity victim))
                        throw new IllegalStateException("normal source HP victim vanished before reaction recovery");
                    if (victimHurtSounds != 0 || victim.getSourceReactionSequence() != initialVictimReactionSequence)
                        throw new IllegalStateException("zero-hurt contact started a client reaction: " + audioRows);
                    var draw=UnitMeshRenderer.lastActionDraw(victim);
                    if(victim.getSyncedAttackFsmState()!=AttackState.IDLE
                            ||victim.getMovementState()==UnitEntity.STATE_HURT
                            ||victim.getMovementState()==UnitEntity.STATE_KNOCKDOWN
                            ||draw==null||draw.sourceAction()==null
                            ||draw.sourceAction().startsWith("hurt_")
                            ||draw.sourceAction().startsWith("knockdown"))return null;
                }
                if(explosionSounds!=0)throw new IllegalStateException("CItem audio leaked after missile removal");
                var observedFrames=primarySoundAudio.stream().map(row -> {
                    if(!row.has("sourceEvent")||row.get("sourceEvent").isJsonNull())
                        throw new IllegalStateException("fire channel has no actual OBS producer");
                    var p=row.getAsJsonObject("sourceEvent");
                    int frame=p.get("sourceFrame").getAsInt();
                    if(p.get("entityId").getAsInt()!=ownerId||!p.get("producer").getAsString().equals("attack-obs")
                            ||p.get("previousFrame").getAsInt()>=frame||p.get("currentFrame").getAsInt()<frame)
                        throw new IllegalStateException("wrong fire producer/crossed frame window: "+row);
                    return frame;
                }).toList();
                if(!observedFrames.equals(expectedPrimarySoundFrames))
                    throw new IllegalStateException("actual channel source frames differ: "+observedFrames+" expected="+expectedPrimarySoundFrames);
                SOUNDS.forEach(mc.getSoundManager()::stop);activeSounds=(int)SOUNDS.stream().filter(mc.getSoundManager()::isActive).count();
                if(activeSounds!=0)return null;return finish();}
            return null;
        }catch(Throwable e){failures++;CapsuleArena.LOGGER.error("[Arena named missile] failed {}",scenario,e);ArenaRuntimeTests.releasePrimaryAttack();SOUNDS.forEach(mc.getSoundManager()::stop);return finish();}
    }
    private static Sample poll(){
        if(pending==null){var mc=Minecraft.getInstance();var player=mc.player.getUUID();pending=new CompletableFuture<>();var future=pending;
            mc.getSingleplayerServer().execute(()->{try {
                var p=mc.getSingleplayerServer().getPlayerList().getPlayer(player);
                if(serverActor==null)serverActor=(ArenaProjectileEntity)p.serverLevel().getEntity(actorId);
                if(serverActor==null)throw new IllegalStateException("server missile vanished before observation");
                var a=serverActor;var target=targetId<0?null:(UnitEntity)p.serverLevel().getEntity(targetId);
                var saved=new net.minecraft.nbt.CompoundTag();a.saveWithoutId(saved);
                future.complete(new Sample(p.serverLevel().getGameTime(),a.tickCount,a.isMovingDelivery(),a.isReturning(),a.isRemoved(),a.getImpactTargetId(),
                    a.getSourceFunnelTargetId(),a.getLifeTicks(),saved.getFloat("DistanceTravelled"),a.position(),a.getDeltaMovement(),target==null?0:target.getHealth(),target==null?-1:target.getLastHitWeaponId(),
                    target==null?-1:target.getMovementFSM().getReactionCommandTypeRaw(),
                    target==null?-1:target.getSourceReactionSequence()));
            }catch(Throwable e){future.completeExceptionally(e);}});return null;}
        if(!pending.isDone())return null;var result=pending.join();pending=null;return result;
    }
    private static Integer finish(){
        done=true;ArenaRuntimeTests.releasePrimaryAttack();ArenaMouseInputController.endDeterministicTest();net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(AUDIO);
        try {
            Files.createDirectories(output);var r=new JsonObject();r.addProperty("schemaVersion",1);r.addProperty("scenario",scenario);
            r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));r.addProperty("capturedAtUtc",Instant.now().toString());r.addProperty("passed",failures==0);
            r.addProperty("unit",unit);r.addProperty("weapon",weapon);r.addProperty("slot",slot);r.addProperty("actor",actorId);
            r.addProperty("owner",ownerId);r.addProperty("target",targetId);
            r.addProperty("initialTargetHp",targetId<0?0:480);r.addProperty("sourceModelDraws",modelDraws);r.addProperty("ownerActionDraws",actionDraws);
            r.addProperty("ammoBefore",ammoBefore);r.addProperty("minimumAmmo",minimumAmmo);r.addProperty("impactSeen",impactSeen);
            r.addProperty("clientDamageSeen",clientDamageSeen);r.addProperty("activeOwnedSoundsAfterReset",activeSounds);r.add("trace",rows);
            r.addProperty("primarySoundEvents",primarySounds);r.addProperty("explosionSoundEvents",explosionSounds);
            r.addProperty("expectedPrimarySound", expectedPrimarySoundPath());
            r.addProperty("expectedPrimarySoundEvents", expectedPrimarySoundEvents());
            r.add("expectedPrimarySoundFrames",new GsonBuilder().create().toJsonTree(expectedPrimarySoundFrames));
            r.add("sourcePrimarySoundFrames", new GsonBuilder().create().toJsonTree(primarySoundAudio.stream()
                    .filter(row -> row.has("sourceEvent")&&!row.get("sourceEvent").isJsonNull())
                    .map(row -> row.getAsJsonObject("sourceEvent").get("sourceFrame").getAsInt()).toList()));
            var channels=new JsonArray();primarySoundAudio.forEach(channels::add);r.add("primarySoundAudio",channels);
            r.addProperty("audioDispatchPolicy","immediate-ordered-crossed-OBS-window-no-future-wall-clock-delay");
            r.add("primarySoundGameTicks", new GsonBuilder().create().toJsonTree(primarySoundGameTicks));
            r.add("primarySoundNanos", new GsonBuilder().create().toJsonTree(primarySoundNanos));
            long minGap=0L;
            for(int index=1;index<primarySoundNanos.size();index++) {
                long gap=primarySoundNanos.get(index)-primarySoundNanos.get(index-1);
                minGap=index==1?gap:Math.min(minGap,gap);
            }
            r.addProperty("primarySoundMinGapNanos",minGap);
            r.addProperty("audioOwnership","CItem-0196-is-not-CMissile-contact-E6C678-vs-E6C804");
            r.addProperty("victimHurtSoundEvents",victimHurtSounds);r.add("victimHurtAudio",audioRows);
            r.addProperty("explosionSoundTick",explosionSoundTick);
            r.addProperty("impactObservationTick",impactObservationTick);
            r.add("explosionSoundPosition",new GsonBuilder().create().toJsonTree(explosionSoundPosition));
            r.add("impactObservationPosition",new GsonBuilder().create().toJsonTree(impactObservationPosition));
            r.addProperty("soundSequenceDelta",current().getWeaponSoundSequence()-soundBefore);
            r.addProperty("inputScope","actual-KeyboardHandler-slot; actual-MouseHandler-aim; synthetic-KeyMapping-attack; real-C2S-S2C");
            r.addProperty("fixtureScope","normal-source-HP480-target-at1200-source-units-or-empty-scene; no-damage-ammo-state-budget-or-expiry-helper");
            r.addProperty("scope","named-factory-hit-and-range-terminal; real-model-action-and-sound; not-original-pixels-exact-native-retention-all-units-or-PvP");
            var path=output.resolve("receipt.json");Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n");
            var a=new JsonObject();a.addProperty("path",root().relativize(path).toString().replace('\\','/'));a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.put(scenario,List.of(a));
            if(failures==0)CapsuleArena.LOGGER.info("[Arena named missile] PASS scenario={} actual-terminal-without-fabricated-return",scenario);
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("named missile evidence failed",e);}
        return failures;
    }
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static UnitEntity current(){return Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g?g:null;}
    private static void next(int n){stage=n;ticks=0;}
    private record Sample(long tick,int actorTick,boolean moving,boolean returning,boolean removed,int impactTarget,int target,int life,float distance,Vec3 position,Vec3 velocity,float hp,int hitWeapon,
                          int hurtCommandRaw,int victimReactionSequence){}
}
