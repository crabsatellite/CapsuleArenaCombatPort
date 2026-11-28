package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceUnitHurtState;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.data.AnimationSlot;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;

/** Physical unit 10001 key-1/key-2/key-4 proof for hurt states and equipment effects. */
public final class ArenaBareMetalHitReactionTest {
    public static final String RECOVERY_SCENARIO="runtime_input_recovery_five_combo";
    public static final String REACTION_SCENARIO="runtime_render_reaction_lifecycle";
    public static final String DISCRETE_SCENARIO="runtime_input_discrete_five_combo";
    public static final String TAIL_STRAFE_SCENARIO="runtime_render_knockdown_tail_strafe";
    public static final String PROTECTION_SCENARIO="runtime_input_downed_contact_protection";
    private static boolean protectionOnly;
    private static ArenaDownedAdmissionClientProbe protectionProbe;
    private static boolean tailStrafeOnly,pilotedBeforeTail;
    private static int tailTicks;
    private static volatile boolean recoveryOnly;
    private static boolean reactionOnly;
    private static boolean discreteOnly;
    private static java.nio.file.Path output;
    private static com.google.gson.JsonArray evidence;
    private static java.util.Set<Integer> renderedCombos=new java.util.HashSet<>();
    private static net.minecraft.world.phys.Vec3 recoveryStart;
    private static int recoveredStableSamples, oldOwnerId;
    private static volatile boolean finished;
    private static String renderFailure = "";
    private static com.google.gson.JsonArray worldFrames = new com.google.gson.JsonArray();
    private static com.google.gson.JsonArray attackerDraws = new com.google.gson.JsonArray();
    private static final java.util.List<com.google.gson.JsonObject> ARTIFACTS = new java.util.ArrayList<>();
    private static final java.util.List<com.google.gson.JsonObject> AUDIO_EVENTS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static java.util.zip.ZipOutputStream archive;
    private static BoundedFrameArchive<com.mojang.blaze3d.platform.NativeImage> protectionArchive;
    private static java.util.concurrent.CompletableFuture<Void> protectionDrain;
    private record ArchivedProtectionFrame(int index,BoundedFrameArchive.Frame frame){}
    private static final java.util.Queue<ArchivedProtectionFrame> PROTECTION_FRAMES=new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static int closingTicks;
    private static long captureBytes;
    private static com.google.gson.JsonObject pendingDraw;
    private static java.util.concurrent.CompletableFuture<Integer> pendingOwnerCombo;
    private static final java.util.List<com.google.gson.JsonObject> SERVER_REACTIONS=new java.util.concurrent.CopyOnWriteArrayList<>();
    private static volatile long observationEpoch;
    private record VictimObservation(long epoch,java.util.UUID victim,net.minecraft.server.MinecraftServer server){}
    private static volatile VictimObservation observedVictim;
    private static volatile String serverObservationFailure="";
    private static dev.capsulearena.combat.SourceCombatEventObservation.Subscription reactionObservation;
    private static dev.capsulearena.combat.SourceCombatEventObservation.Subscription closingObservation;
    private static java.util.concurrent.CompletableFuture<Long> observationFence;
    private static boolean closingDiagnostics;
    private static long observationFenceNanos;
    private static final java.util.function.Consumer<net.neoforged.neoforge.event.tick.EntityTickEvent.Post> HURT_OBSERVER=event->{
        var watch=observedVictim;
        if(watch!=null&&recoveryOnly&&!finished&&event.getEntity() instanceof UnitEntity g&&!g.level().isClientSide
                &&g.getUUID().equals(watch.victim())&&g.getServer()==watch.server())
        {observeServerReaction(g,"entity-tick-post",null,watch);
            if(protectionOnly&&protectionProbe!=null)protectionProbe.victimSnapshot(g);}
    };
    /** Read only on the owning server thread. Model callbacks and post-entity
     * ticks are distinct sample domains, not a fabricated complete writer log. */
    private static void observeServerReaction(UnitEntity g,String phase,dev.capsulearena.combat.SourceCombatEventObservation.Event event,VictimObservation watch){
        if(watch!=observedVictim||!recoveryOnly||finished||!g.getUUID().equals(watch.victim()))return;
        long epoch=watch.epoch();
        try{
            if(SERVER_REACTIONS.size()>=4000){if(watch==observedVictim)serverObservationFailure="bounded server reaction observation overflow";return;}
            var row=new com.google.gson.JsonObject();var gson=new com.google.gson.Gson();
            row.addProperty("observationEpoch",epoch);row.addProperty("phase",phase);row.addProperty("nanos",System.nanoTime());
            row.addProperty("entity",g.getId());row.addProperty("uuid",g.getUUID().toString());row.addProperty("unit",g.getUnitId());
            row.addProperty("gameTick",g.level().getGameTime());row.addProperty("entityTick",g.tickCount);
            row.addProperty("reactionSequence",g.getSourceReactionSequence());row.addProperty("reactionStage",g.getSourceReactionStage().name());
            row.addProperty("reactionUpdates",g.getSourceReactionUpdates());row.addProperty("reactionCounter",g.getSourceReactionOpacityCounter());
            row.addProperty("unitStatusRaw",g.getCurrentSourceUnitStatus().getSourceRaw());row.addProperty("attackState",g.getSyncedAttackFsmState().name());
            if(g.getAttackFSM()!=null)row.addProperty("actualAttackState",g.getAttackFSM().getCurrentState().name());
            row.addProperty("movementState",g.getServerSyncedMovementState());row.addProperty("movementLocked",g.isSourceReactionMovementLocked());
            row.addProperty("serverHurtStateRaw",g.getSourceServerHurtStateRaw());row.addProperty("serverHurtSinceSeconds",g.getSourceServerHurtSinceSeconds());
            row.addProperty("serverHurtNowSeconds",g.getSourceServerHurtNowSeconds());row.addProperty("serverWatchdogRecoverySequence",g.getSourceServerHurtRecoverySequence());
            var movement=g.getMovementFSM();var clock=movement==null?null:movement.getReactionClock();
            if(movement!=null){row.addProperty("actualMovementState",movement.getCurrentState().name());row.addProperty("pendingReaction",movement.hasPendingReaction());row.addProperty("requestVersion",movement.getReactionRequestVersion());
                row.addProperty("enteredRequestVersion",movement.getEnteredReactionRequestVersion());}
            if(clock!=null){row.add("actualReactionClock",gson.toJsonTree(clock.sample()));row.addProperty("statusNormalRequested",clock.statusClock().normalRequested());}
            if(event!=null){row.addProperty("sourceStep",event.sourceStep());row.addProperty("eventOrdinal",event.ordinal());row.add("sourceEvent",gson.toJsonTree(event));}
            // A stale in-flight listener may finish after case reset. Its epoch
            // remains explicit and is excluded when freezing the case artifact.
            if(watch==observedVictim&&!finished)SERVER_REACTIONS.add(row);
        }catch(Throwable error){if(watch==observedVictim)serverObservationFailure="server reaction observation: "+error;}
    }
    private static final java.util.function.Consumer<net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent> AUDIO = event -> {
        if (!recoveryOnly || finished || !(event.getSound() instanceof dev.capsulearena.client.audio.SourceObsSoundInstance sound)
                || sound.sourceEvent() == null) return;
        var row = new com.google.gson.JsonObject();
        row.addProperty("sound", sound.getLocation().toString());
        row.add("sourceEvent", new com.google.gson.Gson().toJsonTree(sound.sourceEvent()));
        row.add("channelStartObservation", new com.google.gson.Gson().toJsonTree(sound.channelStartObservation()));
        row.addProperty("channelStartNanos", System.nanoTime()); AUDIO_EVENTS.add(row);
    };
    public static java.util.List<com.google.gson.JsonObject> artifacts() { return java.util.List.copyOf(ARTIFACTS); }
    public static void cleanup() {
        // Batch exceptions/timeouts may bypass finish(). Quiesce render and
        // observation callbacks before closing archive admission on that path.
        if(protectionOnly)finished=true;
        if(protectionProbe!=null)protectionProbe.close();
        drainProtectionArchive();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(AUDIO);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(HURT_OBSERVER);
        if(reactionObservation!=null){reactionObservation.close();reactionObservation=null;}
        observedVictim=null;
        if (archive != null) try { archive.close(); } catch (Exception ignored) {} finally { archive = null; }
    }
    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static int comboStep;
    private static int targetId = -1;
    private static int reactionSequence;
    private static float resistanceTargetHealthBefore;
    private static float expectedResistanceDamage;
    private static float minimumKnockdownOpacity = Float.POSITIVE_INFINITY;
    private static float maximumKnockdownOpacity = Float.NEGATIVE_INFINITY;
    private static int knockdownOpacitySamples;

    private ArenaBareMetalHitReactionTest() {}

    public static void resetForBatch() {
        cleanup(); finished = false; renderFailure = ""; captureBytes = 0; pendingDraw = null; pendingOwnerCombo = null;
        pendingServerPacketCheck = null;
        if(protectionCleanupIncomplete())throw new IllegalStateException("protection fixture restore is still pending");
        protectionArchive=null;protectionDrain=null;PROTECTION_FRAMES.clear();closingTicks=0;
        protectionProbe=null;protectionOnly=PROTECTION_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));
        observationEpoch++;observedVictim=null;
        closingObservation=null;observationFence=null;closingDiagnostics=false;observationFenceNanos=0;
        SERVER_REACTIONS.clear();serverObservationFailure="";
        worldFrames = new com.google.gson.JsonArray(); attackerDraws = new com.google.gson.JsonArray(); AUDIO_EVENTS.clear(); ARTIFACTS.clear();
        reactionOnly=REACTION_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));
        discreteOnly=DISCRETE_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));
        tailStrafeOnly=TAIL_STRAFE_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));
        reactionOnly|=tailStrafeOnly||protectionOnly;tailTicks=0;pilotedBeforeTail=false;
        recoveryOnly=reactionOnly||discreteOnly||RECOVERY_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));
        output=java.nio.file.Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,"."))
                .resolve(("run/"+ContentIdentity.researchPrefix()+"tests/recovery-five-")+java.util.UUID.randomUUID());
        evidence=new com.google.gson.JsonArray();renderedCombos=new java.util.HashSet<>();
        recoveredStableSamples=0;recoveryStart=null;oldOwnerId=-1;
        stage = Stage.PREPARE;
        stageTicks = 0;
        failures = 0;
        comboStep = 0;
        targetId = -1;
        reactionSequence = 0;
        resistanceTargetHealthBefore = 0.0f;
        expectedResistanceDamage = 0.0f;
        minimumKnockdownOpacity = Float.POSITIVE_INFINITY;
        maximumKnockdownOpacity = Float.NEGATIVE_INFINITY;
        knockdownOpacitySamples = 0;
        if (recoveryOnly) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(AUDIO);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(HURT_OBSERVER);
            reactionObservation=dev.capsulearena.combat.SourceCombatEventObservation.observe(event->{
                var watch=observedVictim;var server=watch==null?null:watch.server();
                if(!recoveryOnly||finished||!"server".equals(event.side())||server==null||!server.isSameThread())return;
                var actor=server.overworld().getEntity(event.subject());
                if(actor instanceof UnitEntity g&&g.getUUID().equals(watch.victim()))observeServerReaction(g,event.stage(),event,watch);
            });
        }
    }

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        if(closingDiagnostics)return finish();
        if(protectionOnly&&protectionProbe!=null)protectionProbe.drive();
        stageTicks++;
        // Stop acting immediately; count this diagnostic failure once, only
        // after the server fence has drained all admitted callbacks.
        if(!serverObservationFailure.isEmpty())return finish();
        if (!renderFailure.isBlank()) { fail(renderFailure); return finish(); }
        if(recoveryOnly && !protectionOnly && currentMachine()!=null && stage==Stage.WAIT_CONTACT){
            var g=currentMachine();var draw=UnitMeshRenderer.lastActionDraw(g);
            if(draw!=null && draw.state()==AttackState.MELEE_ATTACK
                    &&g.getCombatComboIndex()==comboStep &&renderedCombos.add(comboStep)){
                recordFrame(g,"combo-"+(comboStep+1));
            }
        }
        if (stageTicks % 40 == 0) {
            UnitEntity owner = currentMachine();
            UnitEntity target = target();
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHitReactionTest] observe stage={} ownerState={} ownerPos={} "
                            + "target={} targetPos={} sequence={}",
                    stage,
                    owner != null ? owner.getSyncedAttackFsmState() : null,
                    owner != null ? owner.position() : null,
                    target != null ? target.getUnitId() : null,
                    target != null ? target.position() : null,
                    target != null ? target.getHitReactionSequence() : -1);
        }
        if (stageTicks > 260) {
            fail("stage timed out: " + stage + " comboStep=" + comboStep);
            return finish();
        }
        return switch (stage) {
            case PREPARE -> {
                PacketDistributor.sendToServer(
                        new BareMetalCombatFixturePayload("10001", "hit_reaction"));
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> waitForSource();
            case WAIT_SLOT -> waitForSlot();
            case ARM_FIRST_INPUT -> armFirstInput();
            case WAIT_CONTACT -> waitForContact();
            case WAIT_CONTINUATION -> waitForContinuation();
            case WAIT_KNOCKDOWN_RENDER -> waitForKnockdownRender();
            case WAIT_RECOVERED -> waitRecovered();
            case WAIT_PROTECTION_RESULT -> waitProtectionResult();
            case WAIT_DISMOUNT -> waitDismount();
            case WAIT_RECOVERY_PILOT -> waitRecoveryPilot();
            case RECOVERY_STRAFE -> recoveryStrafe();
            case TAIL_STRAFE -> tailStrafe();
            case PREPARE_LARGE -> prepareLargeTarget();
            case WAIT_LARGE_SOURCE -> waitForLargeSource();
            case WAIT_LARGE_SLOT -> waitForLargeSlot();
            case ARM_LARGE_INPUT -> armLargeInput();
            case WAIT_LARGE_CONTACT -> waitForLargeContact();
            case PREPARE_SKILL -> prepareSkillTarget();
            case WAIT_SKILL_SOURCE -> waitForSkillSource();
            case WAIT_SKILL_SLOT -> waitForSkillSlot();
            case ARM_SKILL_INPUT -> armSkillInput();
            case WAIT_SKILL_CONTACT -> waitForSkillContact();
            case PREPARE_RESISTANCE -> prepareResistanceTarget();
            case WAIT_RESISTANCE_SOURCE -> waitForResistanceSource();
            case WAIT_RESISTANCE_SLOT -> waitForResistanceSlot();
            case ARM_RESISTANCE_INPUT -> armResistanceInput();
            case WAIT_RESISTANCE_CONTACT -> waitForResistanceContact();
            case PREPARE_EQUIPMENT -> prepareEquipmentTarget();
            case WAIT_EQUIPMENT_SOURCE -> waitForEquipmentSource();
            case WAIT_EQUIPMENT_SLOT -> waitForEquipmentSlot();
            case ARM_EQUIPMENT_INPUT -> armEquipmentInput();
            case WAIT_EQUIPMENT_CONTACT -> waitForEquipmentContact();
            case PREPARE_CRITICAL -> prepareCriticalTarget();
            case WAIT_CRITICAL_SOURCE -> waitForCriticalSource();
            case WAIT_CRITICAL_SLOT -> waitForCriticalSlot();
            case ARM_CRITICAL_INPUT -> armCriticalInput();
            case WAIT_CRITICAL_CONTACT -> waitForCriticalContact();
            case PREPARE_VACCINE -> prepareVaccineTarget();
            case WAIT_VACCINE_SOURCE -> waitForVaccineSource();
            case PREPARE_FEATURE8 -> prepareFeatureEightTarget();
            case WAIT_FEATURE8_SOURCE -> waitForFeatureEightSource();
            case WAIT_FEATURE8_SLOT -> waitForFeatureEightSlot();
            case ARM_FEATURE8_INPUT -> armFeatureEightInput();
            case WAIT_FEATURE8_CONTACT -> waitForFeatureEightContact();
            case PREPARE_FEATURE13 -> prepareFeatureThirteenTarget();
            case WAIT_FEATURE13_SOURCE -> waitForFeatureThirteenSource();
            case WAIT_FEATURE13_SLOT -> waitForFeatureThirteenSlot();
            case ARM_FEATURE13_INPUT -> armFeatureThirteenInput();
            case WAIT_FEATURE13_CONTACT -> waitForFeatureThirteenContact();
            case PREPARE_FEATURE17 -> prepareFeatureSeventeenRespawn();
            case WAIT_FEATURE17_SOURCE -> waitForFeatureSeventeenSource();
            case WAIT_FEATURE17_COMPLETE -> waitForFeatureSeventeenComplete();
            case COMPLETE -> finish();
        };
    }

    private static Integer waitForSource() {
        if (stageTicks < 20) return null;
        UnitEntity owner = currentMachine();
        UnitEntity target = findTarget(owner);
        if (owner == null || target == null || !"10001".equals(owner.getUnitId())) return null;
        Minecraft minecraft = Minecraft.getInstance();
        KeyMapping key1 = minecraft.options.keyHotbarSlots[0];
        if (key1.getKey().getValue() != GLFW.GLFW_KEY_1) {
            fail("registered hotbar slot 1 is not physical key 1");
            return finish();
        }
        targetId = target.getId();
        if(protectionOnly){
            if(protectionProbe==null)protectionProbe=new ArenaDownedAdmissionClientProbe(minecraft.getSingleplayerServer(),
                    owner.getUUID(),target.getUUID(),minecraft.player.getUUID(),message->serverObservationFailure=message);
            if(!protectionProbe.inputReady())return null;
        }
        if(recoveryOnly&&reactionObservation!=null){observedVictim=new VictimObservation(observationEpoch,target.getUUID(),Minecraft.getInstance().getSingleplayerServer());reactionObservation.watch(observedVictim.victim());}
        if(protectionOnly)ArenaKeyboardFixture.tapSlot(0);else KeyMapping.click(key1.getKey());
        advance(Stage.WAIT_SLOT);
        return null;
    }

    private static Integer waitForSlot() {
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getWeaponSlot() == 0) {
            if (recoveryOnly) {
                // Immutable source clips are an expensive fixture, not action
                // state. Parse all five before input so first-use IO/binding
                // does not consume the short second swing's render window.
                var slot=owner.getAttackFSM().getWeaponSlot(0);
                for(int action=1;action<=5;action++) {
                    String ani=slot.getAnimationId("stay"+action);
                    if(ani==null||dev.capsulearena.client.animation.ArenaAnimationManager.getClip(
                            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/animations/")+ani+".ani"))==null) {
                        fail("literal attacking clip prewarm missing stay"+action); return finish();
                    }
                }
            }
            advance(Stage.ARM_FIRST_INPUT);
        }
        return null;
    }

    private static Integer armFirstInput() {
        if (stageTicks >= 20) {
            if (recoveryOnly && !discreteOnly) ArenaRuntimeTests.pressPrimaryAttack(protectionOnly?240:100);
            else clickPhysicalAttack();
            UnitEntity target = target();
            reactionSequence = target != null ? target.getHitReactionSequence() : 0;
            advance(Stage.WAIT_CONTACT);
        }
        return null;
    }

    private static Integer waitForContact() {
        if (recoveryOnly && !discreteOnly&&!protectionOnly) pollAdmittedFinalCombo();
        if (recoveryOnly && !protectionOnly&&currentMachine() != null
                && currentMachine().getSyncedAttackFsmState() == AttackState.MELEE_ATTACK
                && currentMachine().getCombatComboIndex() == 4) ArenaRuntimeTests.releasePrimaryAttack();
        UnitEntity target = target();
        if (target == null || target.getHitReactionSequence() <= reactionSequence) return null;
        // Tail-only gate follows the authenticated victim sequence, not the
        // number of client tick samples. S2C may batch two short contacts;
        // never relabel the final strike as an earlier observed ordinal.
        if(tailStrafeOnly||protectionOnly){
            int actual=target.getHitReactionSequence();
            if(actual<1||actual>5){fail("tail fixture has unexpected real contact sequence "+actual);return finish();}
            comboStep=actual-1;
        }
        SourceUnitHurtState expected = comboStep == 4
                ? SourceUnitHurtState.KNOCKDOWN : SourceUnitHurtState.NORMAL;
        var source = currentMachine().getAttackFSM().getWeaponSlot(0).getSourceProfile();
        // All recovery variants now drive the literal five-action combo.
        // 6B1CF0's final contact publishes StunFinal, not StunBase. The old
        // reactionOnly exception belonged to a discarded restarted-contact
        // fixture, and mistook its ordinal for the actual last action.
        int expectedStun = comboStep == 4 ? source.stunFinalRaw() : source.stunBaseRaw();
        AttackState expectedAttackState = comboStep == 4
                ? AttackState.KNOCKDOWN : AttackState.HURT_FLINCH;
        if (target.getLastUnitHurtState() != expected) {
            fail("combo " + (comboStep + 1) + " hurt state expected=" + expected
                    + " actual=" + target.getLastUnitHurtState());
        }
        if (target.getLastStunAppliedRaw() != expectedStun) {
            fail("combo " + (comboStep + 1) + " applied stun expected=" + expectedStun
                    + " actual=" + target.getLastStunAppliedRaw());
        }
        if (target.getSyncedAttackFsmState() != expectedAttackState) {
            fail("combo " + (comboStep + 1) + " target FSM expected=" + expectedAttackState
                    + " actual=" + target.getSyncedAttackFsmState());
        }
        if(recoveryOnly){
            var row=new com.google.gson.JsonObject();row.addProperty("kind","contact");
            row.addProperty("combo",comboStep);row.addProperty("reaction",target.getHitReactionSequence());
            row.addProperty("hp",target.getHealth());row.addProperty("status",target.getLastUnitHurtState().name());
            row.addProperty("stunAppliedRaw",target.getLastStunAppliedRaw());
            row.addProperty("expectedStunRaw",expectedStun);
            var owner = currentMachine();
            if (owner != null) {
                row.add("attackerPosition",new com.google.gson.Gson().toJsonTree(owner.position()));
                row.addProperty("ownerMotionEvents",owner.getSourceMeleeOwnerMotionEventCount());
                row.addProperty("ownerMotionRequestedRaw",owner.getSourceMeleeOwnerMotionRequestedRaw());
            }
            row.add("targetPosition",new com.google.gson.Gson().toJsonTree(target.position()));
            row.addProperty("tick",target.tickCount);evidence.add(row);
        }
        if (failures != 0) {
            advance(Stage.COMPLETE);
        } else if (comboStep == 4) {
            if(!protectionOnly)ArenaRuntimeTests.releasePrimaryAttack();
            advance(protectionOnly?Stage.WAIT_PROTECTION_RESULT:Stage.WAIT_KNOCKDOWN_RENDER);
        } else {
            comboStep++;
            if (recoveryOnly && !discreteOnly) {
                // The recovery/render gate shares the already proven natural
                // held-five path. Discrete click chaining under real target
                // displacement is a distinct open gameplay regression, not
                // something this lifecycle gate silently certifies.
                reactionSequence = target.getHitReactionSequence();
                advance(Stage.WAIT_CONTACT);
            } else advance(Stage.WAIT_CONTINUATION);
        }
        return null;
    }

    private static void pollAdmittedFinalCombo() {
        // Same immutable server observation used by the contact-audio gate.
        // The client S2C snapshot can skip a short final action while encoding
        // framebuffers; it is not authority to keep the physical button held.
        if (pendingOwnerCombo != null) {
            if (!pendingOwnerCombo.isDone()) return;
            if (pendingOwnerCombo.join() == 4) ArenaRuntimeTests.releasePrimaryAttack();
            pendingOwnerCombo = null;
        }
        var owner = currentMachine(); if (owner == null) return;
        var uuid = owner.getUUID(); var server = Minecraft.getInstance().getSingleplayerServer();
        var result = new java.util.concurrent.CompletableFuture<Integer>(); pendingOwnerCombo = result;
        server.execute(() -> {
            var actor = server.overworld().getEntity(uuid);
            result.complete(actor instanceof UnitEntity g && g.getAttackFSM().getCurrentState() == AttackState.MELEE_ATTACK
                    ? g.getAttackFSM().getComboTracker().getCurrentCombo() : -1);
        });
    }

    private static Integer waitForKnockdownRender() {
        UnitEntity target = target();
        if (target == null) return null;
        AnimationSlot rendered = UnitMeshRenderer.lastRenderedAnimationSlot(target.getId());
        float factor368 = UnitMeshRenderer.lastRenderedHurtOpacity368(target.getId());
        if (Float.isFinite(factor368)) {
            minimumKnockdownOpacity = Math.min(minimumKnockdownOpacity, factor368);
            maximumKnockdownOpacity = Math.max(maximumKnockdownOpacity, factor368);
            knockdownOpacitySamples++;
        }
        if (target.isSourceKnockdownBackSelected()
                && rendered == AnimationSlot.KNOCKDOWN_BACK
                && knockdownOpacitySamples >= 5
                && minimumKnockdownOpacity <= 0.125f
                && maximumKnockdownOpacity >= 0.875f) {
            if (!target.isAttackMovementLocked()
                    || target.getServerSyncedMovementState() != UnitEntity.STATE_KNOCKDOWN) {
                fail("knockdown must lock WASD movement while retaining rider-facing control: attackLock="
                        + target.isAttackMovementLocked() + " movementState="
                        + target.getServerSyncedMovementState());
                return finish();
            }
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHitReactionTest] target={} direction=behind renderedSlot={} CModel+368 triangle={}..{} samples={}",
                    target.getId(), rendered.getId(), minimumKnockdownOpacity,
                    maximumKnockdownOpacity, knockdownOpacitySamples);
            if(recoveryOnly){
                recordFrame(target,"knockdown");
                if(tailStrafeOnly){
                    oldOwnerId=currentMachine().getId();
                    ArenaKeyboardFixture.key(dev.capsulearena.client.ClientSetup.DISMOUNT_KEY.getKey().getValue(),GLFW.GLFW_PRESS);
                    advance(Stage.WAIT_DISMOUNT);
                }else advance(Stage.WAIT_RECOVERED);
            }
            else advance(Stage.PREPARE_LARGE);
        }
        return null;
    }

    private static Integer prepareLargeTarget() {
        PacketDistributor.sendToServer(
                new BareMetalCombatFixturePayload("10001", "hit_reaction_large"));
        targetId = -1;
        advance(Stage.WAIT_LARGE_SOURCE);
        return null;
    }

    private static Integer waitForLargeSource() {
        if (stageTicks < 20) return null;
        UnitEntity owner = currentMachine();
        UnitEntity target = findTarget(owner);
        if (owner == null || target == null || !"10043".equals(target.getUnitId())) return null;
        targetId = target.getId();
        KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[0].getKey());
        advance(Stage.WAIT_LARGE_SLOT);
        return null;
    }

    private static Integer waitForLargeSlot() {
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getWeaponSlot() == 0) advance(Stage.ARM_LARGE_INPUT);
        return null;
    }

    private static Integer armLargeInput() {
        if (stageTicks >= 20) {
            UnitEntity target = target();
            reactionSequence = target != null ? target.getHitReactionSequence() : 0;
            clickPhysicalAttack();
            advance(Stage.WAIT_LARGE_CONTACT);
        }
        return null;
    }

    private static Integer waitForLargeContact() {
        UnitEntity target = target();
        if (target == null || target.getHitReactionSequence() <= reactionSequence) return null;
        int sourceClass = target.getUnitDefinition() != null
                ? target.getUnitDefinition().getStunScaleClassRaw() : -1;
        if (sourceClass != 2
                || target.getLastStunBaseRaw() != 200
                || target.getLastStunAppliedRaw() != 100) {
            fail("large-unit source class2 did not truncate StunBase 200 to 100: class="
                    + sourceClass
                    + " base=" + target.getLastStunBaseRaw()
                    + " applied=" + target.getLastStunAppliedRaw()
                    + " state=" + target.getLastUnitHurtState());
        } else {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHitReactionTest] target={} unit=10043 stunClass=2 raw=200 applied=100",
                    target.getId());
        }
        advance(Stage.PREPARE_SKILL);
        return null;
    }

    private static Integer prepareSkillTarget() {
        PacketDistributor.sendToServer(
                new BareMetalCombatFixturePayload("10001", "hit_reaction_skill"));
        targetId = -1;
        advance(Stage.WAIT_SKILL_SOURCE);
        return null;
    }

    private static Integer waitForSkillSource() {
        if (stageTicks < 20) return null;
        UnitEntity owner = currentMachine();
        UnitEntity target = findTarget(owner);
        if (owner == null || target == null || !"17017".equals(target.getUnitId())) return null;
        targetId = target.getId();
        if (Math.abs(target.getSourceDynamicStunMultiplier() - 0.9f) > 0.0001f) {
            fail("skill 70053 did not activate at 80 percent HP: multiplier="
                    + target.getSourceDynamicStunMultiplier()
                    + " health=" + target.getHealth() + "/" + target.getMaxHealth());
            return finish();
        }
        KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[0].getKey());
        advance(Stage.WAIT_SKILL_SLOT);
        return null;
    }

    private static Integer waitForSkillSlot() {
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getWeaponSlot() == 0) advance(Stage.ARM_SKILL_INPUT);
        return null;
    }

    private static Integer armSkillInput() {
        if (stageTicks >= 20) {
            UnitEntity target = target();
            reactionSequence = target != null ? target.getHitReactionSequence() : 0;
            clickPhysicalAttack();
            advance(Stage.WAIT_SKILL_CONTACT);
        }
        return null;
    }

    private static Integer waitForSkillContact() {
        UnitEntity target = target();
        if (target == null || target.getHitReactionSequence() <= reactionSequence) return null;
        if (target.getLastStunBaseRaw() != 200
                || target.getLastStunAppliedRaw() != 180
                || Math.abs(target.getSourceDynamicStunMultiplier() - 0.9f) > 0.0001f) {
            fail("source skill did not truncate StunBase 200 by CUnit+0xCC4 0.9: base="
                    + target.getLastStunBaseRaw()
                    + " applied=" + target.getLastStunAppliedRaw()
                    + " multiplier=" + target.getSourceDynamicStunMultiplier());
        } else {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHitReactionTest] target={} unit=17017 skill=70053 hpPercent=80 CUnit+0xCC4=0.9 raw=200 applied=180",
                    target.getId());
        }
        advance(Stage.PREPARE_RESISTANCE);
        return null;
    }

    private static Integer prepareResistanceTarget() {
        PacketDistributor.sendToServer(
                new BareMetalCombatFixturePayload("10001", "hit_reaction_resistance"));
        targetId = -1;
        advance(Stage.WAIT_RESISTANCE_SOURCE);
        return null;
    }

    private static Integer waitForResistanceSource() {
        if (stageTicks < 20) return null;
        UnitEntity owner = currentMachine();
        UnitEntity target = findTarget(owner);
        if (owner == null || target == null || !"15006".equals(target.getUnitId())) return null;
        if (Minecraft.getInstance().options.keyHotbarSlots[1].getKey().getValue()
                != GLFW.GLFW_KEY_2) {
            fail("registered hotbar slot 2 is not physical key 2");
            return finish();
        }
        float multiplier = target.getSourceDamageResistanceMultiplier(
                dev.capsulearena.combat.WeaponHitType.BEAM_ENERGY,
                dev.capsulearena.combat.WeaponType.RANGE, 0);
        if (Math.abs(multiplier - 0.55f) > 0.0001f) {
            fail("current skill 70008 did not produce beam multiplier 0.55: "
                    + multiplier);
            return finish();
        }
        resistanceTargetHealthBefore = target.getHealth();
        targetId = target.getId();
        KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[1].getKey());
        advance(Stage.WAIT_RESISTANCE_SLOT);
        return null;
    }

    private static Integer waitForResistanceSlot() {
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getWeaponSlot() == 1) {
            advance(Stage.ARM_RESISTANCE_INPUT);
        }
        return null;
    }

    private static Integer armResistanceInput() {
        if (stageTicks >= 20) {
            UnitEntity target = target();
            reactionSequence = target != null ? target.getHitReactionSequence() : 0;
            clickPhysicalAttack();
            advance(Stage.WAIT_RESISTANCE_CONTACT);
        }
        return null;
    }

    private static Integer waitForResistanceContact() {
        UnitEntity owner = currentMachine();
        UnitEntity target = target();
        if (owner == null || target == null || target.getHitReactionSequence() <= reactionSequence) return null;
        float actualDamage = resistanceTargetHealthBefore - target.getHealth();
        String packetFailure = serverNormalPacketCheck(owner, target, 1, actualDamage);
        if (packetFailure == null) return null;
        if (!packetFailure.isEmpty()) {
            fail("skill 70008 live beam packet mismatch: " + packetFailure);
        } else {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHitReactionTest] target={} unit=15006 skill=70008 HitType=3 RangeType=2 multiplier=0.55 damage={} expected={}",
                    target.getId(), actualDamage, expectedResistanceDamage);
        }
        advance(Stage.PREPARE_EQUIPMENT);
        return null;
    }

    private static Integer prepareEquipmentTarget() {
        PacketDistributor.sendToServer(
                new BareMetalCombatFixturePayload("10001", "hit_reaction_equipment"));
        targetId = -1;
        advance(Stage.WAIT_EQUIPMENT_SOURCE);
        return null;
    }

    private static Integer waitForEquipmentSource() {
        if (stageTicks < 20) return null;
        UnitEntity owner = currentMachine();
        UnitEntity target = findTarget(owner);
        if (owner == null || target == null || !"10001".equals(target.getUnitId())) return null;
        float multiplier = target.getSourceDamageResistanceMultiplier(
                dev.capsulearena.combat.WeaponHitType.BEAM_ENERGY,
                dev.capsulearena.combat.WeaponType.RANGE, 0);
        if (target.getSourceEquipmentSkillId() != 75006
                || Math.abs(multiplier - 0.5f) > 0.0001f) {
            fail("CUnit+0xAC8 equipment skill 75006 did not produce beam multiplier 0.5: id="
                    + target.getSourceEquipmentSkillId() + " multiplier=" + multiplier);
            return finish();
        }
        resistanceTargetHealthBefore = target.getHealth();
        targetId = target.getId();
        KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[1].getKey());
        advance(Stage.WAIT_EQUIPMENT_SLOT);
        return null;
    }

    private static Integer waitForEquipmentSlot() {
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getWeaponSlot() == 1) {
            advance(Stage.ARM_EQUIPMENT_INPUT);
        }
        return null;
    }

    private static Integer armEquipmentInput() {
        if (stageTicks >= 20) {
            UnitEntity target = target();
            reactionSequence = target != null ? target.getHitReactionSequence() : 0;
            clickPhysicalAttack();
            advance(Stage.WAIT_EQUIPMENT_CONTACT);
        }
        return null;
    }

    private static Integer waitForEquipmentContact() {
        UnitEntity owner = currentMachine();
        UnitEntity target = target();
        if (owner == null || target == null || target.getHitReactionSequence() <= reactionSequence) return null;
        float actualDamage = resistanceTargetHealthBefore - target.getHealth();
        String packetFailure = serverNormalPacketCheck(owner, target, 1, actualDamage);
        if (packetFailure == null) return null;
        if (!packetFailure.isEmpty()) {
            fail("equipment skill 75006 live beam packet mismatch: " + packetFailure);
        } else {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHitReactionTest] target={} unit=10001 equipmentSkill=75006 CUnit+0xAC8 HitType=3 RangeType=2 multiplier=0.5 damage={} expected={}",
                    target.getId(), actualDamage, expectedResistanceDamage);
        }
        advance(Stage.PREPARE_CRITICAL);
        return null;
    }

    private static Integer prepareCriticalTarget() {
        PacketDistributor.sendToServer(
                new BareMetalCombatFixturePayload(
                        "10001", "hit_reaction_equipment_critical"));
        targetId = -1;
        advance(Stage.WAIT_CRITICAL_SOURCE);
        return null;
    }

    private static Integer waitForCriticalSource() {
        if (stageTicks < 20) return null;
        UnitEntity owner = currentMachine();
        UnitEntity target = findTarget(owner);
        if (owner == null || target == null
                || owner.getSourceEquipmentSkillId() != 75003) return null;
        // 6B2680 consumes Feature 16 (CC8/CCC) on melee deliveries only: fire the melee weapon.
        resistanceTargetHealthBefore = target.getHealth();
        targetId = target.getId();
        KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[0].getKey());
        advance(Stage.WAIT_CRITICAL_SLOT);
        return null;
    }

    private static Integer waitForCriticalSlot() {
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getWeaponSlot() == 0) {
            advance(Stage.ARM_CRITICAL_INPUT);
        }
        return null;
    }

    private static Integer armCriticalInput() {
        if (stageTicks >= 20) {
            UnitEntity target = target();
            reactionSequence = target != null ? target.getHitReactionSequence() : 0;
            clickPhysicalAttack();
            advance(Stage.WAIT_CRITICAL_CONTACT);
        }
        return null;
    }

    private static Integer waitForCriticalContact() {
        UnitEntity owner = currentMachine();
        UnitEntity target = target();
        if (owner == null || target == null
                || target.getHitReactionSequence() <= reactionSequence) return null;
        float actualDamage = resistanceTargetHealthBefore - target.getHealth();
        // The packet before Feature 16 is the ordinary D3D24 finish of the target integer; the
        // critical adds (int)(packet * activeResult * 0.01) at roll 19 (fixture).
        int predicted = dev.capsulearena.combat.SourceNormalDamagePacket.finish(
                owner.getLastAttackPacketDamageBefore(),
                dev.capsulearena.combat.SourceAttackRandom.scalarFromRaw(owner.getLastAttackRandomRaw()),
                1, owner.getLastSniperManualModeRaw(), 1, false,
                dev.capsulearena.combat.SourceNormalDamagePacket.Precision.D3D24);
        int reported = dev.capsulearena.combat.SourceEquipmentSkillRegistry.resolveAttackPacketDamage(
                75003, owner.getHealth(), owner.getMaxHealth(), predicted, 19).packetDamageAfter();
        expectedResistanceDamage = dev.capsulearena.data.ArenaStatAdapter.toMinecraftDamage(reported);
        if (Math.abs(actualDamage - expectedResistanceDamage) > 0.05f
                || !owner.wasLastEquipmentAttackCritical()
                || owner.getLastEquipmentPacketDamageBefore() != predicted
                || owner.getLastEquipmentPacketDamageAfter() != reported) {
            fail("equipment fighting-technique critical mismatch: actual=" + actualDamage
                    + " expected=" + expectedResistanceDamage
                    + " critical=" + owner.wasLastEquipmentAttackCritical()
                    + " packet=" + owner.getLastEquipmentPacketDamageBefore()
                    + "->" + owner.getLastEquipmentPacketDamageAfter());
        } else {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHitReactionTest] attacker={} equipmentSkill=75003 Feature=16 roll=19 chance=20 packet={}+trunc({}*0.25)={} damage={} expected={}",
                    owner.getId(), predicted, predicted, reported, actualDamage, expectedResistanceDamage);
        }
        advance(Stage.PREPARE_VACCINE);
        return null;
    }

    private static Integer prepareVaccineTarget() {
        PacketDistributor.sendToServer(
                new BareMetalCombatFixturePayload(
                        "10001", "hit_reaction_equipment_vaccine"));
        targetId = -1;
        advance(Stage.WAIT_VACCINE_SOURCE);
        return null;
    }

    private static Integer waitForVaccineSource() {
        if (stageTicks < 20) return null;
        UnitEntity owner = currentMachine();
        UnitEntity target = findTarget(owner);
        if (owner == null || target == null
                || target.getSourceEquipmentSkillId() != 75001) return null;
        targetId = target.getId();
        if (!target.getSourceActiveStatusSkillIds().isEmpty()
                || target.getVaccineCleanseSequence() != 1
                || target.getLastVaccineCleansedCount() != 2
                || target.getUnitDefense() != 120) {
            fail("Feature14 V Vaccine sync mismatch: active="
                    + target.getSourceActiveStatusSkillIds()
                    + " sequence=" + target.getVaccineCleanseSequence()
                    + " removed=" + target.getLastVaccineCleansedCount()
                    + " defense=" + target.getUnitDefense());
        } else {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHitReactionTest] target={} equipmentSkill=75001 Feature=14 sourceFlag=Type13+0x210==1 removed=2 active=[] defense=120",
                    target.getId());
        }
        advance(Stage.PREPARE_FEATURE8);
        return null;
    }

    private static Integer prepareFeatureEightTarget() {
        PacketDistributor.sendToServer(
                new BareMetalCombatFixturePayload(
                        "10001", "hit_reaction_equipment_feature8"));
        targetId = -1;
        advance(Stage.WAIT_FEATURE8_SOURCE);
        return null;
    }

    private static Integer waitForFeatureEightSource() {
        if (stageTicks < 20) return null;
        UnitEntity owner = currentMachine();
        UnitEntity target = findTarget(owner);
        if (owner == null || target == null
                || owner.getSourceEquipmentSkillId() != 75007) return null;
        resistanceTargetHealthBefore = target.getHealth();
        targetId = target.getId();
        KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[1].getKey());
        advance(Stage.WAIT_FEATURE8_SLOT);
        return null;
    }

    private static Integer waitForFeatureEightSlot() {
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getWeaponSlot() == 1) {
            advance(Stage.ARM_FEATURE8_INPUT);
        }
        return null;
    }

    private static Integer armFeatureEightInput() {
        if (stageTicks >= 20) {
            UnitEntity target = target();
            reactionSequence = target != null ? target.getHitReactionSequence() : 0;
            clickPhysicalAttack();
            advance(Stage.WAIT_FEATURE8_CONTACT);
        }
        return null;
    }

    private static Integer waitForFeatureEightContact() {
        UnitEntity owner = currentMachine();
        UnitEntity target = target();
        if (owner == null || target == null
                || target.getHitReactionSequence() <= reactionSequence) return null;
        float actualDamage = resistanceTargetHealthBefore - target.getHealth();
        // The maximized packet is the ordinary D3D24 finish with float32(1.15): 1100 -> 1265.
        int maximized = dev.capsulearena.combat.SourceNormalDamagePacket.finish(
                owner.getLastAttackPacketDamageBefore(), Float.intBitsToFloat(0x3F933333), 1, 0, 1, false,
                dev.capsulearena.combat.SourceNormalDamagePacket.Precision.D3D24);
        expectedResistanceDamage = dev.capsulearena.data.ArenaStatAdapter.toMinecraftDamage(maximized);
        if (Math.abs(actualDamage - expectedResistanceDamage) > 0.05f
                || !owner.wasLastAttackMaximized()
                || owner.getLastAttackRandomRaw() != 41
                || Float.floatToRawIntBits(owner.getLastAttackAppliedScalar())
                != 0x3F933333
                || owner.getLastAttackPacketDamageBefore() <= 0
                || owner.getLastAttackPacketDamageAfter() != maximized) {
            fail("Feature8 maximum packet mismatch: actual=" + actualDamage
                    + " expected=" + expectedResistanceDamage
                    + " raw=" + owner.getLastAttackRandomRaw()
                    + " scalar=" + owner.getLastAttackAppliedScalar()
                    + " packet=" + owner.getLastAttackPacketDamageBefore()
                    + "->" + owner.getLastAttackPacketDamageAfter());
        } else {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHitReactionTest] attacker={} equipmentSkill=75007 Feature=8 hpPercent=50 vcRand=41 scalar=float32(1.15) packet=D3D24(1100*float32(1.15))=1265 damage={} expected={}",
                    owner.getId(), actualDamage, expectedResistanceDamage);
        }
        advance(Stage.PREPARE_FEATURE13);
        return null;
    }

    private static Integer prepareFeatureThirteenTarget() {
        PacketDistributor.sendToServer(
                new BareMetalCombatFixturePayload(
                        "10001", "hit_reaction_equipment_feature13"));
        targetId = -1;
        advance(Stage.WAIT_FEATURE13_SOURCE);
        return null;
    }

    private static Integer waitForFeatureThirteenSource() {
        if (stageTicks < 20) return null;
        UnitEntity owner = currentMachine();
        UnitEntity target = findTarget(owner);
        if (owner == null || target == null
                || owner.getSourceEquipmentSkillId() != 75005) return null;
        KeyMapping key4 = Minecraft.getInstance().options.keyHotbarSlots[3];
        if (key4.getKey().getValue() != GLFW.GLFW_KEY_4) {
            fail("registered hotbar slot 4 is not physical key 4");
            return finish();
        }
        resistanceTargetHealthBefore = target.getHealth();
        targetId = target.getId();
        KeyMapping.click(key4.getKey());
        advance(Stage.WAIT_FEATURE13_SLOT);
        return null;
    }

    private static Integer waitForFeatureThirteenSlot() {
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getWeaponSlot() == 3) {
            advance(Stage.ARM_FEATURE13_INPUT);
        }
        return null;
    }

    private static Integer armFeatureThirteenInput() {
        if (stageTicks >= 20) {
            UnitEntity target = target();
            reactionSequence = target != null ? target.getHitReactionSequence() : 0;
            clickPhysicalAttack();
            advance(Stage.WAIT_FEATURE13_CONTACT);
        }
        return null;
    }

    private static Integer waitForFeatureThirteenContact() {
        UnitEntity owner = currentMachine();
        UnitEntity target = target();
        if (owner == null || target == null
                || target.getHitReactionSequence() <= reactionSequence) return null;
        float actualDamage = resistanceTargetHealthBefore - target.getHealth();
        expectedResistanceDamage = expectedLiveMeleeDamage(owner, target,
                owner.getLastFatalAttackPacketDamageAfter());
        if (Math.abs(actualDamage - expectedResistanceDamage) > 0.05f
                || !owner.wasLastFatalAttackAwakened()
                || owner.getLastFatalAttackPowerRaw() != 150
                || Float.floatToRawIntBits(owner.getLastFatalAttackMultiplier())
                != 0x3FC00000
                || owner.getLastFatalAttackPacketDamageBefore() <= 0
                || owner.getLastFatalAttackPacketDamageAfter()
                != dev.capsulearena.combat.SourceAttackRandom.truncatePacketDamage(
                        owner.getLastFatalAttackPacketDamageBefore(), 1.5f)) {
            fail("Feature13 fatal packet mismatch: actual=" + actualDamage
                    + " expected=" + expectedResistanceDamage
                    + " raw=" + owner.getLastFatalAttackPowerRaw()
                    + " multiplier=" + owner.getLastFatalAttackMultiplier()
                    + " packet=" + owner.getLastFatalAttackPacketDamageBefore()
                    + "->" + owner.getLastFatalAttackPacketDamageAfter());
        } else {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHitReactionTest] attacker={} equipmentSkill=75005 Feature=13 hpPercent=35 source+0x158=150 CUnit+0xCA8=1.5 packet=trunc(5500*1.5)=8250 damage={} expected={}",
                    owner.getId(), actualDamage, expectedResistanceDamage);
        }
        advance(Stage.PREPARE_FEATURE17);
        return null;
    }

    private static Integer prepareFeatureSeventeenRespawn() {
        PacketDistributor.sendToServer(
                new BareMetalCombatFixturePayload(
                        "10001", "hit_reaction_equipment_feature17"));
        targetId = -1;
        advance(Stage.WAIT_FEATURE17_SOURCE);
        return null;
    }

    private static Integer waitForFeatureSeventeenSource() {
        UnitEntity owner = currentMachine();
        if (owner == null || owner.getSourceEquipmentSkillId() != 75008
                || !owner.isSourceRespawning()) return null;
        if (owner.getSourceRespawnTotalTicks() <= 80
                || owner.getSourceRespawnTotalTicks() > 100
                || owner.getSourceRespawnReductionTicks() != 40
                || owner.getSourceRespawnRemainingTicks() <= 0
                || owner.getSourceRespawnRemainingTicks() >= 100
                || owner.getSourceRespawnSequence() != 1
                || owner.getHealth() != 0.0f) {
            fail("Feature17 respawn countdown mismatch: total="
                    + owner.getSourceRespawnTotalTicks()
                    + " reduction=" + owner.getSourceRespawnReductionTicks()
                    + " remaining=" + owner.getSourceRespawnRemainingTicks()
                    + " sequence=" + owner.getSourceRespawnSequence()
                    + " health=" + owner.getHealth());
            return finish();
        }
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalHitReactionTest] attacker={} equipmentSkill=75008 Feature=17 ActiveResult=2 BattlePilot+0x1CD8=2 base=7s reduction=2s total=100ticks remaining={}",
                owner.getId(), owner.getSourceRespawnRemainingTicks());
        advance(Stage.WAIT_FEATURE17_COMPLETE);
        return null;
    }

    private static Integer waitForFeatureSeventeenComplete() {
        UnitEntity owner = currentMachine();
        if (owner == null || owner.isSourceRespawning()) return null;
        if (!owner.isAlive()
                || Math.abs(owner.getHealth() - owner.getMaxHealth()) > 0.0001f
                || owner.getSourceEquipmentSkillId() != 75008
                || owner.getSourceRespawnRemainingTicks() != 0
                || owner.getSourceRespawnSequence() != 1) {
            fail("Feature17 respawn completion mismatch: alive=" + owner.isAlive()
                    + " health=" + owner.getHealth() + "/" + owner.getMaxHealth()
                    + " equipment=" + owner.getSourceEquipmentSkillId()
                    + " remaining=" + owner.getSourceRespawnRemainingTicks()
                    + " sequence=" + owner.getSourceRespawnSequence());
        } else {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHitReactionTest] attacker={} equipmentSkill=75008 Feature=17 respawnComplete=true health={} totalTicks=100",
                    owner.getId(), owner.getHealth());
        }
        advance(Stage.COMPLETE);
        return null;
    }

    private static Integer waitForContinuation() {
        UnitEntity owner = currentMachine();
        UnitEntity target = target();
        if (owner == null || target == null) return null;
        // The native continuation interval stays inside MeleeAttack; it does
        // not enter the removed synthetic recovery state between contacts.
        if (owner.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK
                && owner.getCombatComboIndex() == comboStep - 1
                && owner.getSyncedMeleeContinuationTicks() > 0) {
            reactionSequence = target.getHitReactionSequence();
            clickPhysicalAttack();
            advance(Stage.WAIT_CONTACT);
        }
        return null;
    }

    private static Integer waitRecovered(){
        var victim=target();
        if(victim==null)return null;
        if(victim.getSyncedAttackFsmState()!=AttackState.IDLE
                ||victim.getServerSyncedMovementState()==UnitEntity.STATE_KNOCKDOWN)return null;
        // Native 6D8040 unlocks at ANI completion, THEN leaves a 60-update
        // triangle tail. IDLE does not promise opacity one yet.
        if (victim.getSourceReactionStage() == dev.capsulearena.combat.SourceReactionTimeline.Stage.TAIL) return null;
        if (worldFrames.isEmpty()) return null;
        var rendered = worldFrames.get(worldFrames.size()-1).getAsJsonObject();
        if (rendered.get("epoch").getAsInt() != victim.getSourceReactionSequence()
                || !rendered.get("status").getAsString().equals(victim.getCurrentSourceUnitStatus().name())
                || !rendered.get("stage").getAsString().equals(victim.getSourceReactionStage().name())) return null;
        float opacity=UnitMeshRenderer.lastRenderedHurtOpacity368(victim.getId());
        if(victim.getCurrentSourceUnitStatus()!=SourceUnitHurtState.NORMAL ||Math.abs(opacity-1)>1e-6f){
            fail("natural recovery retained source status/opacity: "+victim.getCurrentSourceUnitStatus()+"/"+opacity);return finish();
        }
        if(++recoveredStableSamples<8)return null;
        recordFrame(victim,"recovered");oldOwnerId=currentMachine().getId();
        ArenaKeyboardFixture.key(dev.capsulearena.client.ClientSetup.DISMOUNT_KEY.getKey().getValue(),GLFW.GLFW_PRESS);
        advance(Stage.WAIT_DISMOUNT);return null;
    }
    private static Integer waitProtectionResult(){
        if(protectionProbe==null||!protectionProbe.ready())return null;
        var phases=worldFrames.asList().stream().map(v->v.getAsJsonObject()).filter(f->f.get("epoch").getAsInt()==protectionProbe.protectedEpoch())
                .map(f->f.get("stage").getAsString()).collect(java.util.stream.Collectors.toSet());
        if(!phases.containsAll(java.util.Set.of("FALLING","HELD","GETUP","TAIL")))return null;
        if(worldFrames.asList().stream().noneMatch(v->protectionProbe.isFirstResumedFrame(v.getAsJsonObject())))return null;
        if(++recoveredStableSamples<8)return null;
        recordFrame(target(),"protection-ended-physical-hit-resumed");return finish();
    }
    public static boolean protectionCleanupIncomplete(){return protectionProbe!=null&&protectionProbe.cleanupIncomplete()
            ||protectionArchive!=null&&(protectionDrain==null||!protectionDrain.isDone()||!protectionArchive.terminated());}
    public static void restoreProtectionOwnedState(net.minecraft.server.level.ServerPlayer player){
        if(protectionProbe!=null)protectionProbe.restoreOwnedState(player);
    }
    public static String protectionModeCleanupLeak(Minecraft mc){return protectionProbe==null?"":protectionProbe.restorationLeak(mc);}
    private static Integer waitDismount(){
        if(currentMachine()!=null)return null;
        ArenaKeyboardFixture.key(dev.capsulearena.client.ClientSetup.DISMOUNT_KEY.getKey().getValue(),GLFW.GLFW_RELEASE);
        var mc=Minecraft.getInstance();var victim=target();if(victim==null){fail("victim removed");return finish();}
        // Target was genuinely displaced by hits. Walk into vanilla interaction
        // range first; do not assume the original static fixture is still nearby.
        advance(Stage.WAIT_RECOVERY_PILOT);return null;
    }
    private static Integer waitRecoveryPilot(){
        var victim=currentMachine();
        if (victim == null) {
            var mc = Minecraft.getInstance(); var target = target(); if (target == null) return null;
            var offset = target.position().subtract(mc.player.position());
            mc.player.setYRot((float)Math.toDegrees(Math.atan2(-offset.x,offset.z)));
            if (offset.horizontalDistance() > 2.5) {
                ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(),GLFW.GLFW_PRESS);
            } else {
                ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(),GLFW.GLFW_RELEASE);
                if (stageTicks % 5 == 0) mc.gameMode.interact(mc.player,target,net.minecraft.world.InteractionHand.MAIN_HAND);
            }
            return null;
        }
        if(victim.getId()==oldOwnerId||victim.getId()!=targetId)return null;
        ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyUp.getKey().getValue(),GLFW.GLFW_RELEASE);
        if(stageTicks<8)return null;
        recoveryStart=victim.position();
        ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyLeft.getKey().getValue(),GLFW.GLFW_PRESS);
        if(tailStrafeOnly){
            if(!victim.isSourceReactionMovementLocked()){fail("victim mounted only after locked reaction window");return finish();}
            pilotedBeforeTail=true;advance(Stage.TAIL_STRAFE);return null;
        }
        advance(Stage.RECOVERY_STRAFE);return null;
    }
    private static Integer recoveryStrafe(){
        var victim=currentMachine();if(victim==null||victim.getId()!=targetId){fail("recovered pilot lost");return finish();}
        if(victim.getCurrentSourceUnitStatus()!=SourceUnitHurtState.NORMAL
                ||Math.abs(UnitMeshRenderer.lastRenderedHurtOpacity368(victim.getId())-1)>1e-6f){
            fail("recovered piloted mech keeps blinking");return finish();
        }
        if(stageTicks==8){recordFrame(victim,"left");ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyLeft.getKey().getValue(),GLFW.GLFW_RELEASE);
            ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyRight.getKey().getValue(),GLFW.GLFW_PRESS);}
        if(stageTicks==16)recordFrame(victim,"right");
        if(stageTicks<18)return null;
        ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyRight.getKey().getValue(),GLFW.GLFW_RELEASE);
        if(victim.position().distanceTo(recoveryStart)<.15 || !reactionOnly && renderedCombos.size()!=5){
            fail("five source action draws/recovered actual strafe incomplete: "+renderedCombos);return finish();
        }
        return finish();
    }
    private static Integer tailStrafe(){
        var victim=currentMachine();
        if(victim==null||victim.getId()!=targetId){fail("tail fixture lost actual victim pilot");return finish();}
        var phase=victim.getSourceReactionStage();
        if(victim.isSourceReactionMovementLocked()){
            if(victim.getServerSyncedMovementState()==UnitEntity.STATE_WALK){fail("locked down/get-up entered player RUN");return finish();}
            return null;
        }
        if(phase==dev.capsulearena.combat.SourceReactionTimeline.Stage.TAIL){
            if(++tailTicks==6){
                ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyLeft.getKey().getValue(),GLFW.GLFW_RELEASE);
                ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyRight.getKey().getValue(),GLFW.GLFW_PRESS);
            }
            return null;
        }
        if(phase!=dev.capsulearena.combat.SourceReactionTimeline.Stage.DONE)return null;
        ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyLeft.getKey().getValue(),GLFW.GLFW_RELEASE);
        ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyRight.getKey().getValue(),GLFW.GLFW_RELEASE);
        if(tailTicks<8||!pilotedBeforeTail){fail("actual tail input window absent");return finish();}
        if(victim.getCurrentSourceUnitStatus()!=SourceUnitHurtState.NORMAL
                ||Math.abs(UnitMeshRenderer.lastRenderedHurtOpacity368(victim.getId())-1)>1e-6f)return null;
        if(++recoveredStableSamples<8)return null;
        for(String direction:new String[]{"left","right"}){
            long draws=worldFrames.asList().stream().map(v->v.getAsJsonObject()).filter(f->
                    f.get("stage").getAsString().equals("TAIL")&&f.get("piloted").getAsBoolean()
                    &&f.get("driverDirection").getAsString().equals(direction)
                    &&f.get("slot").getAsString().equals(direction.equals("left")?"RUN_LEFT":"RUN_RIGHT")
                    &&f.get("opacity368").getAsFloat()>.01f&&f.get("opacity368").getAsFloat()<.99999f).count();
            if(draws<2){fail("blinking tail lacks real directional RUN draws: "+direction);return finish();}
        }
        return finish();
    }
    private static void recordFrame(UnitEntity g,String phase){
        try(var img=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            java.nio.file.Files.createDirectories(output);var path=output.resolve(phase+".png");img.writeToFile(path);
            var row=new com.google.gson.JsonObject();row.addProperty("phase",phase);row.addProperty("tick",g.tickCount);
            row.addProperty("unit",g.getUnitId());row.addProperty("animation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(g.getId())));
            row.addProperty("slot",String.valueOf(UnitMeshRenderer.lastRenderedAnimationSlot(g.getId())));
            row.addProperty("factor368",UnitMeshRenderer.lastRenderedHurtOpacity368(g.getId()));
            row.addProperty("framebuffer",path.toAbsolutePath().toString());
            row.addProperty("sha256",java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(path))));evidence.add(row);
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("recovery frame capture",e);}
    }

    private static boolean observesWindow() {
        return recoveryOnly && !finished && target() != null && target().getSourceReactionSequence() > 0;
    }
    public static void beforeWorldFrame() { if (observesWindow()) pendingDraw = null; }
    public static void observeReactionDraw(UnitEntity unit, float partialTick,dev.capsulearena.client.animation.AnimationBinding binding) {
        if (recoveryOnly && !finished && currentMachine() != null && unit.getId() == currentMachine().getId()
                && unit.getId() != targetId && unit.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK) {
            // Actual renderer invocation, independent of the delayed victim
            // contact poll and its expected comboStep.
            renderedCombos.add(unit.getCombatComboIndex());
            var draw = new com.google.gson.JsonObject();
            draw.addProperty("entity",unit.getId());draw.addProperty("uuid",unit.getUUID().toString());
            draw.addProperty("combo",unit.getCombatComboIndex());draw.addProperty("actionSequence",unit.getCombatActionSequence());
            draw.addProperty("sourceFrame",UnitMeshRenderer.lastRenderedAnimationFrame(unit.getId()));
            draw.addProperty("animation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(unit.getId())));
            draw.addProperty("gameTick",unit.level().getGameTime());draw.addProperty("partialTick",partialTick);
            draw.add("position",new com.google.gson.Gson().toJsonTree(unit.position()));
            draw.addProperty("ownerMotionEvents",unit.getSourceMeleeOwnerMotionEventCount());
            draw.addProperty("ownerMotionRequestedRaw",unit.getSourceMeleeOwnerMotionRequestedRaw());
            attackerDraws.add(draw);
        }
        if (!observesWindow() || unit.getId() != targetId) return;
        var row = new com.google.gson.JsonObject(); var gson = new com.google.gson.Gson();
        row.addProperty("entity", targetId); row.addProperty("uuid", unit.getUUID().toString());
        row.addProperty("unit", unit.getUnitId()); row.addProperty("sourceUnit", unit.getSourceReactionUnit());
        row.addProperty("action", unit.getSourceReactionAction()); row.addProperty("epoch", unit.getSourceReactionSequence());
        row.addProperty("clockStartTick", unit.getSourceReactionStartTick()); row.addProperty("gameTick", unit.level().getGameTime());
        row.addProperty("partialTick", partialTick); row.addProperty("resumeUpdate", unit.getSourceReactionResumeUpdate());
        row.addProperty("serverUpdates", unit.getSourceReactionUpdates()); row.addProperty("serverFrame", unit.getSourceReactionFrame());
        row.addProperty("clockDomain","replicated-reaction-source-updates");
        row.addProperty("piloted",currentMachine()!=null&&currentMachine().getId()==targetId);
        row.addProperty("driverDirection",Minecraft.getInstance().options.keyLeft.isDown()?"left":Minecraft.getInstance().options.keyRight.isDown()?"right":"none");
        row.addProperty("movementState",unit.getServerSyncedMovementState());
        if(tailStrafeOnly&&binding!=null){
            var limbs=new com.google.gson.JsonObject();
            for(String name:new String[]{"BipL12","BipR12"}){
                var matrix=binding.getCorrectedWorldTM(name);
                if(matrix==null){renderFailure="actual unit 10001 leg not bound: "+name;return;}
                limbs.add(name,gson.toJsonTree(matrix.clone()));
            }
            row.add("legModelMatrices",limbs);
        }
        row.addProperty("stage", unit.getSourceReactionStage().name()); row.addProperty("status", unit.getCurrentSourceUnitStatus().name());
        row.addProperty("hp",unit.getHealth());
        if(protectionOnly){row.addProperty("shield",unit.getAttackFSM().getGuardSystem().getGuardHp());row.addProperty("hitSequence",unit.getHitReactionSequence());}
        row.addProperty("statusRaw",unit.getCurrentSourceUnitStatus().getSourceRaw());row.addProperty("opacityCounter",unit.getSourceReactionOpacityCounter());
        row.addProperty("attackState",unit.getSyncedAttackFsmState().name());row.addProperty("visualMovementState",unit.getVisualMovementFsmState().name());
        row.addProperty("movementDirection",unit.getMovementDirection());row.addProperty("coarseMovementState",unit.getMovementState());
        row.addProperty("opacity388",UnitMeshRenderer.lastRenderedStealthAlpha(targetId));
        row.addProperty("distanceOpacity",UnitMeshRenderer.lastRenderedDistanceOpacityEc(targetId));
        row.addProperty("submittedModelOpacity",UnitMeshRenderer.lastRenderedModelOpacity(targetId));
        if(!protectionOnly)row.add("fade",gson.toJsonTree(UnitMeshRenderer.modelFadeSnapshot(unit,unit.getUnitId())));
        row.addProperty("movementLocked", unit.isAttackMovementLocked()); row.addProperty("scenarioStage", stage.name());
        row.addProperty("animation", String.valueOf(UnitMeshRenderer.lastRenderedAnimation(targetId)));
        row.addProperty("slot", String.valueOf(UnitMeshRenderer.lastRenderedAnimationSlot(targetId)));
        row.addProperty("sourceFrame", UnitMeshRenderer.lastRenderedAnimationFrame(targetId));
        row.addProperty("opacity368", UnitMeshRenderer.lastRenderedHurtOpacity368(targetId));
        row.add("position", gson.toJsonTree(unit.position()));
        if(!protectionOnly)row.add("playback", gson.toJsonTree(UnitMeshRenderer.modelPlaybackSnapshot(unit, unit.getUnitId())));
        pendingDraw = row;
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera, org.joml.Matrix4f view, org.joml.Matrix4f projection) {
        if (!observesWindow()) return;
        if (pendingDraw == null) { renderFailure = "actual reaction world pass omitted victim renderer"; return; }
        if(protectionOnly){captureProtectionFrame(camera,view,projection);return;}
        try (var image = net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            if (worldFrames.size() >= 1200) throw new IllegalStateException("reaction window frame bound");
            byte[] png = image.asByteArray(); captureBytes += png.length;
            if (captureBytes > 256L * 1024 * 1024) throw new IllegalStateException("compressed reaction window exceeds 256MiB");
            if (archive == null) {
                java.nio.file.Files.createDirectories(output);
                archive = new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(output.resolve("world-frames.zip"),
                        java.nio.file.StandardOpenOption.CREATE_NEW)); archive.setLevel(0);
            }
            String entry = String.format(java.util.Locale.ROOT, "frame-%04d.png", worldFrames.size());
            archive.putNextEntry(new java.util.zip.ZipEntry(entry)); archive.write(png); archive.closeEntry();
            var row = pendingDraw; pendingDraw = null;
            var victim=target();
            if(victim!=null)row.add("reactionJournalCapture",new com.google.gson.GsonBuilder().serializeNulls().create()
                    .toJsonTree(dev.capsulearena.client.SourceReactionClientRuntime.captureDiagnostic(victim)));
            row.addProperty("pngEntry", entry); row.addProperty("pngSha256", digest(png));
            row.addProperty("width", image.getWidth()); row.addProperty("height", image.getHeight());
            row.add("camera", new com.google.gson.Gson().toJsonTree(camera.getPosition()));
            row.add("view", new com.google.gson.Gson().toJsonTree(view.get(new float[16])));
            row.add("projection", new com.google.gson.Gson().toJsonTree(projection.get(new float[16])));
            worldFrames.add(row);
        } catch (Exception error) { renderFailure = "actual reaction framebuffer: " + error; }
    }
    private static void captureProtectionFrame(net.minecraft.client.Camera camera,org.joml.Matrix4f view,org.joml.Matrix4f projection){
        com.mojang.blaze3d.platform.NativeImage image=null;
        try{
            if(worldFrames.size()>=1200)throw new IllegalStateException("reaction window frame bound");
            image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
            var row=pendingDraw;pendingDraw=null;
            row.addProperty("capturedNanos",System.nanoTime());row.addProperty("width",image.getWidth());row.addProperty("height",image.getHeight());
            var gson=new com.google.gson.Gson();row.add("camera",gson.toJsonTree(camera.getPosition()));
            row.add("view",gson.toJsonTree(view.get(new float[16])));row.add("projection",gson.toJsonTree(projection.get(new float[16])));
            // This admission fixture retains real pose/HP/camera/pixels, not the
            // unrelated full transport journal on each render-thread frame.
            if(protectionArchive==null)protectionArchive=new BoundedFrameArchive<>(output.resolve("world-frames.zip"),
                    LosslessFastPng.profiledEncoder(com.mojang.blaze3d.platform.NativeImage::getWidth,
                            com.mojang.blaze3d.platform.NativeImage::getHeight,com.mojang.blaze3d.platform.NativeImage::getPixelsRGBA),
                    1200,48,224L*1024*1024,256L*1024*1024);
            int index=worldFrames.size();long rawBytes=(long)image.getWidth()*image.getHeight()*4;
            var owned=image;image=null; // submit owns the image even on refusal.
            if(!protectionArchive.submit(owned,rawBytes,frame->PROTECTION_FRAMES.add(new ArchivedProtectionFrame(index,frame))))
                throw new IllegalStateException("bounded protection frame archive refused real frame");
            worldFrames.add(row);
        }catch(Exception error){renderFailure="actual protection framebuffer: "+error;}
        finally{if(image!=null)image.close();}
    }
    private static void drainProtectionArchive(){
        if(protectionArchive!=null&&protectionDrain==null)protectionDrain=protectionArchive.finish(()->null);
    }
    private static String digest(byte[] bytes) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    private static void artifact(java.nio.file.Path path, String kind) throws Exception {
        var row = new com.google.gson.JsonObject(); row.addProperty("kind", kind);
        row.addProperty("path", java.nio.file.Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath()
                .normalize().relativize(path.toAbsolutePath().normalize()).toString().replace('\\', '/'));
        row.addProperty("sha256", digest(java.nio.file.Files.readAllBytes(path))); ARTIFACTS.add(row);
    }

    private static void clickPhysicalAttack() {
        Minecraft minecraft = Minecraft.getInstance();
        // One logical down/up pulse observes one contact. A held four-tick
        // press can legitimately auto-continue into the next source combo.
        ArenaRuntimeTests.pressPrimaryAttack(1);
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null
                && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static UnitEntity findTarget(UnitEntity owner) {
        if (owner == null) return null;
        return owner.level().getEntitiesOfClass(
                        UnitEntity.class, owner.getBoundingBox().inflate(20.0),
                        entity -> entity != owner && entity.isAlive())
                .stream().findFirst().orElse(null);
    }

    private static UnitEntity target() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || targetId < 0) return null;
        return minecraft.level.getEntity(targetId) instanceof UnitEntity machine ? machine : null;
    }

    private static java.util.concurrent.CompletableFuture<String> pendingServerPacketCheck;

    /**
     * The ordinary packet the server delivered for this hit, against the source arithmetic: the
     * D3D24 target value from the live attack, defence, affinity and the target's resolved skill
     * resistance (which must lower it), finish() of its integer with the packet's own scalar and
     * mode, and an HP loss equal to the reported packet. Returns null while the server-thread check
     * is pending, "" when it holds, else the mismatch.
     */
    private static String serverNormalPacketCheck(UnitEntity owner, UnitEntity target, int slotIndex, float hpLoss) {
        if (pendingServerPacketCheck == null) {
            var server = Minecraft.getInstance().getSingleplayerServer();
            var ownerUuid = owner.getUUID();
            var targetUuid = target.getUUID();
            var result = new java.util.concurrent.CompletableFuture<String>();
            pendingServerPacketCheck = result;
            server.execute(() -> {
                try {
                    if (!(server.overworld().getEntity(ownerUuid) instanceof UnitEntity a)
                            || !(server.overworld().getEntity(targetUuid) instanceof UnitEntity t)) {
                        result.complete("server units unavailable");
                        return;
                    }
                    var d = a.getLastSourceNormalDamagePacket();
                    if (d == null || a.getLastSourceNormalDamagePacketTargetId() != t.getId()) {
                        result.complete("no server packet for this target");
                        return;
                    }
                    var slot = a.getAttackFSM().getWeaponSlot(slotIndex);
                    var precision = dev.capsulearena.combat.SourceNormalDamagePacket.Precision.D3D24;
                    float resisted = dev.capsulearena.combat.SourceNormalDamagePacket.targetFloat(d.basisRaw(),
                            a.getUnitAttack(), t.getUnitDefense(), a.getSourceDamageAffinity(t),
                            t.getSourceUnitSkillResistance(), slot.getHitType().getSourceRaw(),
                            slot.getSourceProfile().rangeTypeRaw(), d.effectiveBeamPierce(), precision);
                    float neutral = dev.capsulearena.combat.SourceNormalDamagePacket.targetFloat(d.basisRaw(),
                            a.getUnitAttack(), t.getUnitDefense(), a.getSourceDamageAffinity(t),
                            dev.capsulearena.combat.SourceUnitSkillModifier.resolveSelected(java.util.List.of()),
                            slot.getHitType().getSourceRaw(), slot.getSourceProfile().rangeTypeRaw(),
                            d.effectiveBeamPierce(), precision);
                    int predicted = dev.capsulearena.combat.SourceNormalDamagePacket.finish((int) resisted,
                            d.scalar(), 1, d.mode(), 1, false, precision);
                    float expectedLoss = dev.capsulearena.data.ArenaStatAdapter.toMinecraftDamage(d.reportedRaw());
                    if (Float.floatToRawIntBits(resisted) != Float.floatToRawIntBits(d.targetFloat())
                            || (int) resisted != d.targetInteger())
                        result.complete("target value " + d.targetFloat() + " != source " + resisted);
                    else if (!(resisted < neutral))
                        result.complete("resistance did not lower the target value: " + resisted + " vs " + neutral);
                    else if (predicted != d.predictedRaw())
                        result.complete("packet " + d.predictedRaw() + " != finish " + predicted);
                    else if (Math.abs(hpLoss - expectedLoss) > 0.05f)
                        result.complete("hp loss " + hpLoss + " != reported packet " + d.reportedRaw() + " -> " + expectedLoss);
                    else result.complete("");
                } catch (Throwable error) {
                    result.complete("server packet check failed: " + error);
                }
            });
            return null;
        }
        if (!pendingServerPacketCheck.isDone()) return null;
        String outcome = pendingServerPacketCheck.join();
        pendingServerPacketCheck = null;
        if (outcome.isEmpty()) expectedResistanceDamage = hpLoss;
        return outcome;
    }

    private static float expectedLiveMeleeDamage(
            UnitEntity owner, UnitEntity target, int packetAfter) {
        return dev.capsulearena.combat.ArenaDamageFormula.compute(
                dev.capsulearena.data.ArenaStatAdapter.toMinecraftDamage(packetAfter),
                owner.getUnitAttack(), target.getUnitDefense(),
                owner.getSourceDamageAffinity(target));
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalHitReactionTest] stage={} comboStep={}", next, comboStep);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalHitReactionTest] {}", message);
    }

    private static Integer finish() {
        if(recoveryOnly){
            if(!closingDiagnostics){
                finished=true;closingDiagnostics=true;
                ArenaRuntimeTests.releasePrimaryAttack();
                ArenaKeyboardFixture.key(dev.capsulearena.client.ClientSetup.DISMOUNT_KEY.getKey().getValue(),GLFW.GLFW_RELEASE);
                ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyLeft.getKey().getValue(),GLFW.GLFW_RELEASE);
                ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyRight.getKey().getValue(),GLFW.GLFW_RELEASE);
                ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyUp.getKey().getValue(),GLFW.GLFW_RELEASE);
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(AUDIO);
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(HURT_OBSERVER);
                if(protectionProbe!=null)protectionProbe.close();
                drainProtectionArchive();
                closingObservation=reactionObservation;
                if(reactionObservation!=null){reactionObservation.close();reactionObservation=null;}
                // Keep the exact watched receipt until the server barrier:
                // failures from already-admitted callbacks must stay visible.
                var fence=new java.util.concurrent.CompletableFuture<Long>();observationFence=fence;
                var server=Minecraft.getInstance().getSingleplayerServer();
                if(server==null)fence.completeExceptionally(new IllegalStateException("diagnostic server disappeared before close fence"));
                else server.execute(()->fence.complete(System.nanoTime()));
                return null;
            }
            if(!observationFence.isDone())return null;
            if(protectionOnly){
                closingTicks++;
                if(protectionDrain!=null&&(!protectionDrain.isDone()||!protectionArchive.terminated()))return null;
                if(protectionProbe!=null&&!protectionProbe.restorationLeak(Minecraft.getInstance()).isEmpty()){
                    if(!protectionProbe.restorationFailed()&&closingTicks<200)return null;
                    fail("protection restore did not complete: "+protectionProbe.restorationLeak(Minecraft.getInstance()));
                }
                if(protectionArchive!=null){
                    var snapshot=protectionArchive.snapshot();captureBytes=snapshot.archiveBytes();
                    if(protectionDrain.isCompletedExceptionally()||!snapshot.failure().isEmpty()||snapshot.written()!=worldFrames.size())
                        fail("protection frame archive incomplete: "+snapshot);
                    ArchivedProtectionFrame item;
                    while((item=PROTECTION_FRAMES.poll())!=null){
                        var row=worldFrames.get(item.index()).getAsJsonObject();var frame=item.frame();
                        row.addProperty("pngEntry",frame.file());row.addProperty("pngSha256",frame.sha256());
                        row.add("archiveTiming",new com.google.gson.Gson().toJsonTree(frame));
                    }
                }
            }
            try{observationFenceNanos=observationFence.join();}catch(RuntimeException failure){fail("server diagnostic close fence failed: "+failure);}
            if(closingObservation!=null&&closingObservation.failures()!=0)fail("passive reaction observer delivery failed: "+closingObservation.failures());
            if(!serverObservationFailure.isEmpty())fail(serverObservationFailure);
            try{java.nio.file.Files.createDirectories(output);var root=new com.google.gson.JsonObject();
                root.addProperty("scenario",protectionOnly?PROTECTION_SCENARIO:tailStrafeOnly?TAIL_STRAFE_SCENARIO:discreteOnly?DISCRETE_SCENARIO:reactionOnly?REACTION_SCENARIO:RECOVERY_SCENARIO);root.addProperty("passed",failures==0);
                root.addProperty("pilotedBeforeTail",pilotedBeforeTail);root.addProperty("tailInputTicks",tailTicks);
                root.addProperty("discreteInput",discreteOnly);
                root.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
                if(protectionOnly&&protectionProbe!=null)root.add("downedAdmission",protectionProbe.report());
                root.addProperty("scope",protectionOnly?"physical held-melee across natural protection and NORMAL, real NPC map contact, actual rendered world window; no original pixel/PCM or Rush admission claim":tailStrafeOnly?
                        "natural final knockdown and actual locked getup/blinking-tail strafe; not complete five-contact/swing presentation or original pixels/PCM":reactionOnly?
                        "five natural contacts and accumulated KO, every actual reaction frame and actual victim sound channels, genuine victim remount/strafe; not five unique attacking swings, original pixels or PCM":
                        "five literal attacking actions and StunFinal on the fifth, five actual contacts, same-ANI KO recovery, genuine remount/strafe; not original pixels or PCM");root.add("evidence",evidence);
                root.add("observedAttackerComboIndices",new com.google.gson.Gson().toJsonTree(renderedCombos));
                root.add("attackerActionDraws",attackerDraws);
                root.add("worldFrames",worldFrames); root.add("actualAudioChannels",new com.google.gson.Gson().toJsonTree(AUDIO_EVENTS));
                var serverRows=SERVER_REACTIONS.stream().filter(row->row.get("observationEpoch").getAsLong()==observationEpoch).toList();
                root.add("serverReactionObservations",new com.google.gson.Gson().toJsonTree(serverRows));
                root.addProperty("serverObservationFailure",serverObservationFailure);
                root.addProperty("serverObserverFenceCompleted",observationFence.isDone()&&!observationFence.isCompletedExceptionally());
                root.addProperty("serverObserverFenceNanos",observationFenceNanos);
                root.addProperty("sourceObserverDeliveryFailures",closingObservation==null?0:closingObservation.failures());
                root.addProperty("serverObservationDomain","passive existing source callback and EntityTickEvent.Post snapshots; no status/clock/damage writes; not every native writer");
                root.addProperty("ordinaryPersistentBlinkRootCauseProven",false);
                root.addProperty("renderFailure",renderFailure); root.addProperty("compressedBytes",captureBytes);
                if(protectionArchive!=null){
                    root.add("frameArchive",new com.google.gson.Gson().toJsonTree(protectionArchive.snapshot()));
                    artifact(output.resolve("world-frames.zip"),"actual-reaction-world-window");
                }
                if (archive != null) { archive.close(); archive = null; artifact(output.resolve("world-frames.zip"),"actual-reaction-world-window"); }
                java.nio.file.Files.writeString(output.resolve("receipt.json"),new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(root)+"\n");
                artifact(output.resolve("receipt.json"),"actual-reaction-lifecycle-trace");
            }catch(Exception e){failures++;CapsuleArena.LOGGER.error("recovery trace",e);}
            cleanup();
            closingObservation=null;
            if(failures==0){
                if(protectionOnly)CapsuleArena.LOGGER.info("[Arena downed admission] PASS physicalHeldMelee=true realMapContact=true normalAfterTail=true evidence={}",output);
                else CapsuleArena.LOGGER.info("[Arena reaction lifecycle] PASS fiveContacts=5 observedAttackerCombos={} opaqueRecovery=true actualVictimRemountAndStrafe=true fiveUniqueAttackingSwingsClaim={} evidence={}",renderedCombos,!reactionOnly,output);
            }
            return failures;
        }
        if (failures == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHitReactionTest] PASS physical keys 1/2/4 hurt states + CModel+0x368 knockdown triangle + CUnit+0xCC4 stun + unit/equipment resistance + Feature16 integer critical + Feature14 V Vaccine sync + Feature8 maximum packet + Feature13 fatal packet + Feature17 7s-to-5s respawn");
        }
        return failures;
    }

    private enum Stage {
        PREPARE, WAIT_SOURCE, WAIT_SLOT, ARM_FIRST_INPUT,
        WAIT_CONTACT, WAIT_CONTINUATION, WAIT_KNOCKDOWN_RENDER,
        WAIT_RECOVERED, WAIT_PROTECTION_RESULT, WAIT_DISMOUNT, WAIT_RECOVERY_PILOT, RECOVERY_STRAFE,
        TAIL_STRAFE,
        PREPARE_LARGE, WAIT_LARGE_SOURCE, WAIT_LARGE_SLOT,
        ARM_LARGE_INPUT, WAIT_LARGE_CONTACT,
        PREPARE_SKILL, WAIT_SKILL_SOURCE, WAIT_SKILL_SLOT,
        ARM_SKILL_INPUT, WAIT_SKILL_CONTACT,
        PREPARE_RESISTANCE, WAIT_RESISTANCE_SOURCE, WAIT_RESISTANCE_SLOT,
        ARM_RESISTANCE_INPUT, WAIT_RESISTANCE_CONTACT,
        PREPARE_EQUIPMENT, WAIT_EQUIPMENT_SOURCE, WAIT_EQUIPMENT_SLOT,
        ARM_EQUIPMENT_INPUT, WAIT_EQUIPMENT_CONTACT,
        PREPARE_CRITICAL, WAIT_CRITICAL_SOURCE, WAIT_CRITICAL_SLOT,
        ARM_CRITICAL_INPUT, WAIT_CRITICAL_CONTACT,
        PREPARE_VACCINE, WAIT_VACCINE_SOURCE,
        PREPARE_FEATURE8, WAIT_FEATURE8_SOURCE, WAIT_FEATURE8_SLOT,
        ARM_FEATURE8_INPUT, WAIT_FEATURE8_CONTACT,
        PREPARE_FEATURE13, WAIT_FEATURE13_SOURCE, WAIT_FEATURE13_SLOT,
        ARM_FEATURE13_INPUT, WAIT_FEATURE13_CONTACT,
        PREPARE_FEATURE17, WAIT_FEATURE17_SOURCE, WAIT_FEATURE17_COMPLETE, COMPLETE
    }
}
