package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.client.renderer.ArenaProjectileRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

/** Additional active-main variants in the existing client/world; no OS input or extra game startup. */
public final class ArenaActiveActorClientChecks {
    public static final String STOLEN_SCENARIO = "runtime_input_funnel_steal";
    public static final String RETARGET_SCENARIO = "runtime_input_funnel_retarget";
    public static final String OBJECT_SCENARIO = "runtime_input_funnel_object";
    public static final String POST_HIT_SCENARIO = "runtime_input_funnel_post_hit";
    public static final String NORMAL_FAKE_SCENARIO = "runtime_input_funnel_normal_fake";
    private record Case(String unit, int weapon, String model, int attacks, String sound, List<Integer> frames) {}
    private static final List<Case> CASES = List.of(
            new Case("22111", 45516, "mdrs\\5798.mod", 1, "", List.of()),
            new Case("24419", 28753, "mdrs\\6552.mod", 1, "", List.of()),
            new Case("20034", 28824, "mdrs\\6563.mod", 2, "0057", List.of(7, 12)),
            new Case("10238", 29027, "mdrs\\6759.mod", 5, "0039", List.of(8, 10, 12, 14, 16)),
            new Case("10229", 28993, "mdrs\\6725.mod", 1, "0056", List.of(10)),
            new Case("11097", 45585, "mdrs\\6110.mod", 0, "", List.of()),
            new Case("20006", 45068, "mdrs\\2724.mod", 1, "0057", List.of(10)),
            new Case("10238", 29027, "mdrs\\6759.mod", 1, "0039", List.of(8)));
    private static final List<Case> RETARGET_CASES = List.of(
            new Case("20006", 45068, "mdrs\\2724.mod", 2, "0057", List.of(10, 10)),
            new Case("10238", 29027, "mdrs\\6759.mod", 5, "0039", List.of(8, 10, 12, 14, 16)));
    private static final List<Case> OBJECT_CASES = List.of(
            new Case("20006", 45068, "mdrs\\2724.mod", 1, "0057", List.of(10)),
            new Case("10238", 29027, "mdrs\\6759.mod", 1, "0039", List.of(8)));
    private static final List<Case> POST_HIT_CASES = List.of(
            new Case("20006", 45068, "mdrs\\2724.mod", 3, "0057", List.of(10, 10, 10)));
    private static final JsonArray rows = new JsonArray();
    private static JsonObject stolenObservation;
    private static JsonObject stolenStatObservation;
    private static int caseIndex, stage, ticks, generation, targetId, actorId, aimTicks;
    /** A Fang copies the owner's selected target; the pick key was pressed for this case. */
    private static boolean lockRequested;
    /** Closest approach of the tracked actor to the victim, and its last Fang state, for the report. */
    private static double closestApproach = Double.MAX_VALUE;
    private static String actorStates = "";
    private static int maximumRendered, maximumAttacks, maximumSoundEvents, soundStarts;
    private static long maximumModelDraws;
    private static float targetHealth;
    private static float originalHealth;
    private static float stolenPacketDamage;
    private static java.util.concurrent.CompletableFuture<dev.capsulearena.combat.SourceActorDamagePacket.Delivery> statPacketSample;
    private static dev.capsulearena.combat.SourceActorDamagePacket.Delivery statPacket;
    private static boolean creatorTransformRequested;
    private static boolean ownershipObserved;
    private static boolean registered, active;
    private static boolean stolenOnly, retargetOnly, objectOnly, postHitOnly, normalFakeOnly, evidenceWritten;
    private static java.util.concurrent.CompletableFuture<Integer> postHitFixture;
    private static int postHitObjectId, postHitPilotDraws, postHitObjectDraws;
    private static boolean postHitOrdinaryPreserved, postHitObjectKilled;
    private static final JsonArray postHitTrace = new JsonArray();
    private static java.util.concurrent.CompletableFuture<Integer> retargetFixture;
    private static int retargetMovingDrawTicks;
    private static int movingAfterTransferTicks, waitDrawsAfterTransfer;
    private static Vec3 transferPosition, lastMovingPosition;
    private static List<Integer> soundFrames = List.of();
    private static final Consumer<PlaySoundSourceEvent> SOUND_LISTENER = event -> {
        if (active && caseIndex < cases().size() && !cases().get(caseIndex).sound.isBlank()
                && event.getSound().getLocation().toString().equals((ContentIdentity.namespace()+":"+ContentIdentity.root()+".sfx.") + cases().get(caseIndex).sound))
            soundStarts++;
    };
    private ArenaActiveActorClientChecks() {}
    public static JsonArray observations() { return rows; }
    public static JsonObject stolenObservation() { return stolenObservation; }
    public static JsonObject stolenStatObservation() { return stolenStatObservation; }
    public static void reset() {
        if (registered) NeoForge.EVENT_BUS.unregister(SOUND_LISTENER);
        registered = active = false;
        caseIndex = stage = ticks = generation = aimTicks = 0; lockRequested = false;
        while (!rows.isEmpty()) rows.remove(rows.size() - 1);
        stolenObservation = null;
        stolenStatObservation = null;
        stolenOnly = retargetOnly = objectOnly = postHitOnly = normalFakeOnly = evidenceWritten = false;
        postHitFixture = null;
        postHitObjectId = -1;
        postHitPilotDraws = postHitObjectDraws = 0;
        postHitOrdinaryPreserved = postHitObjectKilled = false;
        while (!postHitTrace.isEmpty()) postHitTrace.remove(postHitTrace.size() - 1);
        retargetFixture = null;
        retargetMovingDrawTicks = 0;
        ArenaRuntimeTests.releasePrimaryAttack();
    }
    public static void resetStolenOnly() {
        reset();
        caseIndex = CASES.size() - 2;
        stolenOnly = true;
        dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
    }
    public static void resetRetargetOnly() {
        reset();
        retargetOnly = true;
        dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
    }
    public static void resetObjectOnly() {
        resetRetargetOnly();
        objectOnly = true;
    }
    public static void resetPostHitOnly() {
        resetRetargetOnly();
        postHitOnly = true;
    }
    public static void resetNormalFakeOnly() {
        reset(); normalFakeOnly = true;
        dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
    }
    private static List<Case> cases() { return normalFakeOnly ? List.of(CASES.get(3)) : postHitOnly ? POST_HIT_CASES : objectOnly ? OBJECT_CASES : retargetOnly ? RETARGET_CASES : CASES; }
    public static Integer tick() {
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) return null;
        if (caseIndex == cases().size()) {
            if (registered) NeoForge.EVENT_BUS.unregister(SOUND_LISTENER);
            registered = active = false;
            if (stolenOnly && !evidenceWritten) writeStolenOnlyEvidence();
            if (retargetOnly && !evidenceWritten) writeRetargetOnlyEvidence();
            if (normalFakeOnly && !evidenceWritten) writeNormalFakeEvidence();
            return 0;
        }
        var test = cases().get(caseIndex);
        boolean stolenStatCase = !retargetOnly && caseIndex == CASES.size() - 1;
        boolean stolenCase = !retargetOnly && (test.weapon == 45068 || stolenStatCase);
        if (++ticks > 280) return fail("timeout stage=" + stage + " unit=" + test.unit
                + " closestApproach=" + (closestApproach == Double.MAX_VALUE ? "none" : String.format(java.util.Locale.ROOT, "%.2f", closestApproach))
                + " actorStates=" + actorStates);
        if (stage == 0) {
            ArenaRuntimeTests.releasePrimaryAttack();
            if (!registered) { NeoForge.EVENT_BUS.addListener(SOUND_LISTENER); registered = true; }
            active = true;
            maximumRendered = maximumAttacks = maximumSoundEvents = soundStarts = aimTicks = 0; lockRequested = false;
            closestApproach = Double.MAX_VALUE; actorStates = "";
            maximumModelDraws = 0;
            soundFrames = List.of(); actorId = targetId = -1;
            ownershipObserved = false;
            movingAfterTransferTicks = waitDrawsAfterTransfer = 0;
            transferPosition = lastMovingPosition = null;
            stolenPacketDamage = 0;
            statPacketSample=null;statPacket=null;
            creatorTransformRequested=false;
            retargetFixture = null; retargetMovingDrawTicks = 0;
            // Normal Type2 reselects after every ATTACK_POINT within the
            // owner-origin 1200-source-unit sphere. The 2400-unit flight case
            // is a target-loss test, not a valid repeated-hit fixture.
            var profile = dev.capsulearena.combat.SourceFunnelActorProfile.forWeapon(test.weapon);
            // A Fang leaves its birth node first (22111's rear nodes face away from the target)
            // and must come round within its 2700-unit range, so it gets the near target as well.
            boolean fang = dev.capsulearena.combat.SourceFangActorProfile.forWeapon(test.weapon) != null;
            boolean needsNearTarget = fang || profile != null && profile.actorTypeRaw() == 2;
            var request = new BareMetalCombatFixturePayload(test.unit,
                    stolenCase ? "funnel_steal" : needsNearTarget ? "active_main_funnel" : "funnel");
            generation = request.generation(); PacketDistributor.sendToServer(request);
            next(1); return null;
        }
        if (!(minecraft.player.getVehicle() instanceof UnitEntity owner)
                || owner.getTestFixtureGeneration() != generation || !owner.hasAppliedUnitDefinition()) return null;
        if (stage == 1) {
            // The fixture's own target stands inside the <=1200 owner-origin search; an earlier
            // stage's far target can still be alive in the reused world, so take the nearest.
            var target = minecraft.level.getEntitiesOfClass(UnitEntity.class, owner.getBoundingBox().inflate(128),
                    value -> value != owner && value.isAlive() && value.hasAppliedUnitDefinition()).stream()
                    .min(java.util.Comparator.comparingDouble(value -> value.distanceToSqr(owner)));
            if (target.isEmpty() || owner.getWeaponSlot() != 0) return null;
            targetId = target.get().getId(); targetHealth = target.get().getHealth();
            originalHealth = owner.getHealth();
            minecraft.player.setYRot(0); minecraft.player.setXRot(0);
            KeyMapping.click(minecraft.options.keyHotbarSlots[2].getKey()); next(2); return null;
        }
        if (stage == 2) {
            if (owner.getWeaponSlot() != 2 || owner.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 15) return null;
            if (!(minecraft.level.getEntity(targetId) instanceof UnitEntity target)) return null;
            var camera = minecraft.gameRenderer.getMainCamera();
            Vec3 delta = target.getSourceCombatOrigin().subtract(camera.getPosition());
            float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
            float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()));
            float yawError = Mth.wrapDegrees(yaw - camera.getYRot()), pitchError = pitch - camera.getXRot();
            var profile = SourceMouseProfile.load();
            double denominator = owner.getSourceCameraInputScale() * (profile.mouseSettingRaw208() * 30.0 + 150.0);
            int dx = (int) Math.round(Math.toRadians(yawError) * denominator * .75);
            int dy = (int) Math.round(Math.toRadians(pitchError) * denominator * .75);
            ((SourceMouseTestAccess) (Object) minecraft.mouseHandler).capsulearena$injectMouseMotion(
                    dx, profile.invertMouseY() ? -dy : dy, 1.0 / 60.0);
            aimTicks = Math.abs(yawError) < .5f && Math.abs(pitchError) < .5f ? aimTicks + 1 : 0;
            if (aimTicks < 3) return null;
            // A Fang copies the selected-target handle (FSM +200); lock with the real pick key.
            if (dev.capsulearena.combat.SourceFangActorProfile.forWeapon(test.weapon) != null
                    && owner.getLockedTargetId() != targetId) {
                if (!lockRequested) {
                    KeyMapping.click(minecraft.options.keyPickItem.getKey());
                    lockRequested = true;
                }
                return null;
            }
            ArenaRuntimeTests.pressPrimaryAttack(2); next(3); return null;
        }
        if (stage == 3) {
            var found = minecraft.level.getEntitiesOfClass(ArenaProjectileEntity.class, owner.getBoundingBox().inflate(128),
                    value -> value.getOwner() == owner && !value.isImpactOnly() && value.getSourceWeaponId() == test.weapon);
            if (found.isEmpty()) return null;
            ArenaRuntimeTests.releasePrimaryAttack();
            var actor = found.getFirst(); actorId = actor.getId();
            stolenPacketDamage = actor.getPacketDamage();
            if (!actor.getProjectileModelPath().equals(test.model) || actor.getSourceActorOriginVersion() != 1)
                return fail("wrong active-main model/origin " + test.unit + " actual=" + actor.getProjectileModelPath());
            if (test.weapon == 28753 && (actor.getSourceCollisionWidthRaw() != 25 || actor.getSourceCollisionHeightRaw() != 25
                    || actor.getSourceCollisionRadiusRaw() != 0)) return fail("small Fang collision was replaced by 80-unit template");
            if (retargetOnly) {
                if (actor.getSourceFunnelAttackCount() != 0) return fail("retarget fixture missed the pre-attack deployment window");
                if (postHitOnly) arrangePostHitObject(minecraft, owner.getId(), targetId);
                else arrangeRetarget(minecraft, owner.getId(), targetId);
            }
            next(4); return null;
        }
        if (retargetOnly && retargetFixture != null) {
            if (!retargetFixture.isDone()) return null;
            targetId = retargetFixture.join();
            if (!(minecraft.level.getEntity(targetId) instanceof net.minecraft.world.entity.LivingEntity replacement)) return null;
            targetHealth = replacement.getHealth();
            retargetFixture = null;
        }
        if (postHitOnly && postHitFixture != null) {
            if (!postHitFixture.isDone()) return null;
            postHitObjectId = postHitFixture.join();
            if (minecraft.level.getEntity(postHitObjectId) == null) return null;
            postHitFixture = null;
        }
        if (!(minecraft.level.getEntity(targetId) instanceof net.minecraft.world.entity.LivingEntity victim)) return fail("lost actual victim");
        if (minecraft.level.getEntity(actorId) instanceof ArenaProjectileEntity tracked) {
            closestApproach = Math.min(closestApproach, tracked.position().distanceTo(victim.position()));
            if (tracked.getSourceFangActorProfile() != null) {
                var states = new java.util.ArrayList<String>();
                for (var state : dev.capsulearena.combat.SourceFangSteering.State.values())
                    if (tracked.hasVisitedSourceFangState(state)) states.add(state.name());
                actorStates = states + "@" + tracked.getSourceFangState();
            }
        }
        if (minecraft.level.getEntity(actorId) instanceof ArenaProjectileEntity actor) {
            if (postHitOnly) {
                var sample = new JsonObject();
                sample.addProperty("actorTick", actor.tickCount);
                sample.addProperty("attacks", actor.getSourceFunnelAttackCount());
                sample.addProperty("target", actor.getSourceFunnelTargetId());
                sample.addProperty("state", actor.getSourceFunnelRuntimeState().name());
                sample.addProperty("sourceElapsed", actor.getSyncedFunnelShootingElapsedSourceUpdates());
                sample.addProperty("action", ArenaProjectileRenderer.sourceActorDrawnAction(actorId));
                sample.addProperty("drawTick", ArenaProjectileRenderer.sourceActorModelDrawTick(actorId));
                sample.addProperty("pilotHp", victim.getHealth());
                var object = minecraft.level.getEntity(postHitObjectId);
                boolean objectDead = object instanceof net.minecraft.world.entity.LivingEntity living && !living.isAlive();
                sample.addProperty("objectDead", objectDead);
                postHitTrace.add(sample);
                if (actor.getSourceFunnelAttackCount() == 1 && actor.getSourceFunnelTargetId() == postHitObjectId
                        && actor.getSourceFunnelRuntimeState() == dev.capsulearena.combat.SourceFunnelState.SHOOTING
                        && victim.getHealth() < targetHealth)
                    postHitOrdinaryPreserved = true;
                if (actor.getSourceFunnelAttackCount() == 2 && actor.getSourceFunnelTargetId() == targetId
                        && actor.getSourceFunnelRuntimeState() == dev.capsulearena.combat.SourceFunnelState.MOVING
                        && objectDead)
                    postHitObjectKilled = true;
                if (ArenaProjectileRenderer.sourceActorModelDrawTick(actorId) >= actor.tickCount - 1
                        && ArenaProjectileRenderer.sourceActorDrawnAction(actorId).equals("funnel_wait")) {
                    if (actor.getSourceFunnelAttackCount() == 1 && actor.getSourceFunnelTargetId() == postHitObjectId) postHitObjectDraws++;
                    if (actor.getSourceFunnelAttackCount() == 2 && actor.getSourceFunnelTargetId() == targetId) postHitPilotDraws++;
                }
            }
            if (retargetOnly && actor.getSourceFunnelTargetId() == targetId
                    && actor.getSourceFunnelAttackCount() == 0
                    && actor.getSourceFunnelRuntimeState() == dev.capsulearena.combat.SourceFunnelState.MOVING
                    && ArenaProjectileRenderer.sourceActorModelDrawTick(actorId) >= actor.tickCount - 1
                    && ArenaProjectileRenderer.sourceActorDrawnAction(actorId).equals("funnel_wait"))
                retargetMovingDrawTicks++;
            if (stolenCase) {
                var target = (UnitEntity) victim;
                if (actor.isSourceFunnelStolen() && actor.getOwner() != null && actor.getOwner().getId() == targetId
                        && actor.getSourceFunnelOriginalOwnerId() == owner.getId()
                        && actor.getSourceFunnelTargetId() == owner.getId()
                        && actor.getSourceFunnelStealRequestCount() == 1
                        && actor.getSourceActorOriginVersion() == 1
                        && actor.getSourceActorOrigin().bankIndex() == 0 && actor.getSourceActorOrigin().slot() == 2)
                    ownershipObserved = true;
                if (ownershipObserved && actor.getSourceFunnelAttackCount() == 0
                        && actor.getSourceFunnelRuntimeState() == dev.capsulearena.combat.SourceFunnelState.MOVING) {
                    movingAfterTransferTicks++;
                    if (transferPosition == null) transferPosition = actor.position();
                    lastMovingPosition = actor.position();
                    if (ArenaProjectileRenderer.sourceActorModelDrawTick(actorId) >= actor.tickCount - 1
                            && ArenaProjectileRenderer.sourceActorDrawnAction(actorId).equals("funnel_wait"))
                        waitDrawsAfterTransfer++;
                }
                // In the focused stolen lane, reuse the same flight to cover
                // retained birth-bank provenance across a real physical R.
                // Other historical actor scenarios keep their original scope.
                if(stolenOnly&&!stolenStatCase&&ownershipObserved&&!creatorTransformRequested
                        &&owner.getSyncedAttackFsmState()==AttackState.IDLE){
                    int key=dev.capsulearena.client.ClientSetup.TRANSFORM_KEY.getKey().getValue();
                    ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    ArenaKeyboardFixture.key(key,org.lwjgl.glfw.GLFW.GLFW_RELEASE);creatorTransformRequested=true;
                }
            }
            maximumRendered = Math.max(maximumRendered, actor.getClientRenderedFrames());
            maximumModelDraws = Math.max(maximumModelDraws, actor.getClientSourceModelDrawCount());
            maximumAttacks = Math.max(maximumAttacks, test.sound.isBlank() && test.attacks > 0
                    ? actor.getSourceFangAttackCount() : actor.getSourceFunnelAttackCount());
            maximumSoundEvents = Math.max(maximumSoundEvents, ArenaProjectileRenderer.sourceActorSoundEvents(actorId));
            var frames = ArenaProjectileRenderer.sourceActorSoundFrames(actorId);
            if (frames.size() > soundFrames.size()) soundFrames = frames;
        }
        boolean linkedOnly = test.attacks == 0;
        if (maximumRendered < 2 || maximumModelDraws == 0
                || (!linkedOnly && (maximumAttacks < test.attacks
                    || (stolenCase ? owner.getHealth() >= originalHealth : victim.getHealth() >= targetHealth)))) return null;
        if (linkedOnly && ticks < 80) return null;
        if (linkedOnly && (maximumAttacks != 0 || victim.getHealth() != targetHealth || maximumSoundEvents != 0
                || !((UnitEntity) victim).isSourceFunnelLinkedTarget())) return fail("linked-only actor invented damage/sound or failed live link: attacks="
                        + maximumAttacks + " hp=" + victim.getHealth() + "/" + targetHealth
                        + " sounds=" + maximumSoundEvents + " linked=" + ((UnitEntity) victim).isSourceFunnelLinkedTarget());
        if (!test.sound.isBlank() && (maximumSoundEvents < test.frames.size() || soundStarts < test.frames.size()
                || !soundFrames.subList(0, test.frames.size()).equals(test.frames))) return null;
        if (stolenCase) {
            var target = (UnitEntity) victim;
            if(stolenOnly&&!stolenStatCase&&(!creatorTransformRequested||!owner.getUnitId().equals("20007")))
                return fail("real creator R did not commit while its stolen birth-bank actor remained active");
            if (!ownershipObserved || target.getSourceSpReportedPacketSequence() == 0
                    || owner.getSourceSpReceivedDamageRaw() <= 0) return null;
            if (movingAfterTransferTicks < 5 || waitDrawsAfterTransfer < 4
                    || transferPosition == null || lastMovingPosition == null
                    || transferPosition.distanceTo(lastMovingPosition) < .25)
                return fail("stolen actor reused old attack without real Moving/funnel_wait draws before retaliation");
            if (target.getHealth() != targetHealth
                    || target.getSourceSpReportedGainRaw() != target.getSourceSpReportedDamageRaw() * 1100 / 1000
                    || owner.getSourceSpReceivedGainRaw() != owner.getSourceSpReceivedDamageRaw() * 800 / 1000)
                return fail("stolen actor lost original material/recipient or harmed unit 10074 before transfer");
            if (stolenStatCase) {
                if(statPacketSample==null){
                    statPacketSample=new java.util.concurrent.CompletableFuture<>();var future=statPacketSample;int thiefId=targetId;
                    minecraft.getSingleplayerServer().execute(()->{
                        var thief=minecraft.getSingleplayerServer().overworld().getEntity(thiefId);
                        future.complete(thief instanceof UnitEntity g?g.getLastSourceActorDamagePacket():null);
                    });return null;
                }
                if(!statPacketSample.isDone())return null;
                statPacket=statPacketSample.join();
                if(statPacket==null||target.getSourceSpReportedDamageRaw()!=statPacket.reportedRaw()) {statPacketSample=null;return null;}
                if (owner.getUnitAttack() != 140 || target.getUnitAttack() != 135
                        || owner.getUnitType() != dev.capsulearena.data.UnitType.SCISSORS
                        || target.getUnitType() != dev.capsulearena.data.UnitType.ROCK
                        || owner.getSourceAffinityTypeRaw() != 4 || target.getSourceAffinityTypeRaw() != 2
                        || statPacket.originalCreatorId()!=owner.getId()||statPacket.creditedOwnerId()!=targetId
                        || statPacket.actorId()!=actorId||statPacket.weapon()!=test.weapon||statPacket.bank()!=0||statPacket.slot()!=2)
                    return fail("stolen live creator stat/type producer did not reach actual client packet");
            }
        }
        if (postHitOnly && (!postHitOrdinaryPreserved || !postHitObjectKilled
                || postHitObjectDraws < 1 || postHitPilotDraws < 1))
            return fail("post-hit transitions missing: ordinary=" + postHitOrdinaryPreserved
                    + " objectKilled=" + postHitObjectKilled + " objectDraws=" + postHitObjectDraws
                    + " pilotDraws=" + postHitPilotDraws);
        if (retargetOnly && !objectOnly && !postHitOnly && retargetMovingDrawTicks < 4)
            return fail("reacquired pilot requires fresh production funnel_wait draws before attacking");
        var row = new JsonObject();
        row.addProperty("unit", test.unit); row.addProperty("weapon", test.weapon); row.addProperty("model", test.model);
        row.addProperty("renderedFrames", maximumRendered); row.addProperty("attacks", maximumAttacks);
        row.addProperty("sourceModelDraws", maximumModelDraws);
        row.addProperty("hpBefore", targetHealth); row.addProperty("hpAfter", victim.getHealth());
        row.addProperty("sound", test.sound); row.addProperty("obsSoundEvents", maximumSoundEvents);
        row.addProperty("soundChannelStarts", soundStarts); row.addProperty("linkedOnly", linkedOnly);
        var frames = new JsonArray(); soundFrames.forEach(frames::add); row.add("soundFrames", frames);
        if (stolenCase) {
            var target = (UnitEntity) victim;
            row.addProperty("ownerTransferred", ownershipObserved);
            row.addProperty("movingAfterTransferTicks", movingAfterTransferTicks);
            row.addProperty("waitDrawsAfterTransfer", waitDrawsAfterTransfer);
            row.addProperty("movingTravelAfterTransfer", transferPosition.distanceTo(lastMovingPosition));
            row.addProperty("thiefUnit", target.getUnitId());
            row.addProperty("creatorFormAfterFlight",owner.getUnitId());
            row.addProperty("physicalCreatorRRequested",creatorTransformRequested);
            row.addProperty("victimHpBefore", originalHealth); row.addProperty("victimHpAfter", owner.getHealth());
            row.addProperty("casterReport", target.getSourceSpReportedDamageRaw());
            row.addProperty("casterGain", target.getSourceSpReportedGainRaw());
            row.addProperty("victimActual", owner.getSourceSpReceivedDamageRaw());
            row.addProperty("victimGain", owner.getSourceSpReceivedGainRaw());
            if (stolenStatCase) {
                row.addProperty("packetDamage", stolenPacketDamage);
                row.add("actualTypedPacket",new com.google.gson.Gson().toJsonTree(statPacket));
                row.addProperty("creatorAttack", owner.getUnitAttack());
                row.addProperty("thiefAttack", target.getUnitAttack());
                row.addProperty("victimDefense", owner.getUnitDefense());
                row.addProperty("creatorType", owner.getUnitType().getId());
                row.addProperty("thiefType", target.getUnitType().getId());
                row.addProperty("creatorAffinityTypeRaw", owner.getSourceAffinityTypeRaw());
                row.addProperty("thiefAffinityTypeRaw", target.getSourceAffinityTypeRaw());
                row.addProperty("victimAffinityTypeRaw", owner.getSourceAffinityTypeRaw());
                stolenStatObservation = row;
                CapsuleArena.LOGGER.info("[Arena stolen actor stat client] {}", row);
            } else {
                stolenObservation = row;
                CapsuleArena.LOGGER.info("[Arena stolen actor client] {}", row);
            }
        } else {
            if (retargetOnly) row.addProperty("retargetMovingDrawTicks", retargetMovingDrawTicks);
            if (objectOnly) row.addProperty("victimType", "minecraft:cow");
            if (postHitOnly) {
                row.addProperty("pilotId", targetId); row.addProperty("objectId", postHitObjectId);
                row.addProperty("ordinaryReceiptPreserved", postHitOrdinaryPreserved);
                row.addProperty("objectKilledPilotReacquired", postHitObjectKilled);
                row.addProperty("objectMovingDrawTicks", postHitObjectDraws);
                row.addProperty("pilotMovingDrawTicks", postHitPilotDraws);
                row.add("transitionTrace", postHitTrace.deepCopy());
            }
            rows.add(row);
            CapsuleArena.LOGGER.info(postHitOnly ? "[Arena post-hit actor client] {}" : objectOnly ? "[Arena object actor client] {}" : retargetOnly ? "[Arena retarget actor client] {}" : "[Arena active actor client] {}", row);
        }
        caseIndex++; next(0); return null;
    }
    private static void arrangePostHitObject(Minecraft minecraft, int ownerId, int pilotTargetId) {
        var future = new java.util.concurrent.CompletableFuture<Integer>();
        postHitFixture = future;
        var playerUuid = minecraft.player.getUUID();
        minecraft.getSingleplayerServer().execute(() -> {
            try {
                var player = minecraft.getSingleplayerServer().getPlayerList().getPlayer(playerUuid);
                if (player == null || !(player.getVehicle() instanceof UnitEntity owner) || owner.getId() != ownerId)
                    throw new IllegalStateException("post-hit fixture lost its real owner");
                var pilot = player.serverLevel().getEntity(pilotTargetId);
                if (!(pilot instanceof UnitEntity) || !pilot.getTags().contains("arena_bare_metal_fixture"))
                    throw new IllegalStateException("post-hit fixture requires its owned original pilot");
                // The shared flight fixture starts at 2400 source units. This
                // post-hit case needs both candidates inside the literal 1200
                // acquire sphere. Normalize the arena, never broaden that gate.
                pilot.setPos(owner.getX(), owner.getY(), owner.getZ() + 6);
                pilot.setDeltaMovement(Vec3.ZERO);
                var cow = net.minecraft.world.entity.EntityType.COW.create(player.serverLevel());
                if (cow == null) throw new IllegalStateException("post-hit object creation failed");
                // Its 65-raw speed doubles on objects. A nearby +8 berth can
                // complete within a single 20-Hz network update and has no
                // client Moving frame. +24 stays inside 1200 but exposes flight.
                cow.setNoAi(true); cow.setPos(owner.getX(), owner.getY(), owner.getZ() + 24); cow.setHealth(.25f);
                cow.addTag("arena_bare_metal_fixture");
                if (!player.serverLevel().addFreshEntity(cow)) throw new IllegalStateException("post-hit object registration failed");
                // Scene arrangement only: preserve the original pilot's HP,
                // projectile target/configuration and real input. Runtime owns every hit/retarget.
                future.complete(cow.getId());
            } catch (Throwable error) { future.completeExceptionally(error); }
        });
    }
    private static void arrangeRetarget(Minecraft minecraft, int ownerId, int lostTargetId) {
        var future = new java.util.concurrent.CompletableFuture<Integer>();
        retargetFixture = future;
        var playerUuid = minecraft.player.getUUID();
        minecraft.getSingleplayerServer().execute(() -> {
            try {
                var player = minecraft.getSingleplayerServer().getPlayerList().getPlayer(playerUuid);
                if (player == null || !(player.getVehicle() instanceof UnitEntity owner) || owner.getId() != ownerId)
                    throw new IllegalStateException("retarget fixture lost its actual pilot/owner");
                var old = player.serverLevel().getEntity(lostTargetId);
                if (!(old instanceof UnitEntity) || !old.getTags().contains("arena_bare_metal_fixture"))
                    throw new IllegalStateException("refusing to remove an unowned retarget victim");
                net.minecraft.world.entity.LivingEntity replacement = objectOnly
                        ? net.minecraft.world.entity.EntityType.COW.create(player.serverLevel())
                        : dev.capsulearena.ModEntities.UNIT_ENTITY.get().create(player.serverLevel());
                if (replacement == null) throw new IllegalStateException("retarget replacement creation failed");
                replacement.setPos(owner.getX(), owner.getY(), owner.getZ() + 6);
                if (replacement instanceof UnitEntity machine) machine.setUnitId("10001");
                else {
                    ((net.minecraft.world.entity.Mob) replacement).setNoAi(true);
                    replacement.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1000);
                    replacement.setHealth(1000);
                }
                replacement.addTag("arena_bare_metal_fixture");
                if (!player.serverLevel().addFreshEntity(replacement))
                    throw new IllegalStateException("retarget replacement world registration failed");
                old.discard();
                // Only scene arrangement: no target setter, synthetic attack,
                // projectile reconfiguration, or direct health/SP mutation.
                future.complete(replacement.getId());
            } catch (Throwable error) { future.completeExceptionally(error); }
        });
    }
    private static void writeRetargetOnlyEvidence() {
        if (rows.size() != cases().size())
            throw new IllegalStateException("retarget queue did not produce both actual actors");
        var root = new JsonObject();
        root.addProperty("schemaVersion", 1); root.addProperty("scenario", postHitOnly ? POST_HIT_SCENARIO : objectOnly ? OBJECT_SCENARIO : RETARGET_SCENARIO);
        root.addProperty("capturedAtUtc", java.time.Instant.now().toString());
        root.addProperty("passed", true); root.add("actors", rows.deepCopy());
        String slug = postHitOnly ? "funnel-post-hit" : objectOnly ? "funnel-object" : "funnel-retarget";
        String archive = "build/run-client-smoke/archive/" + slug + "-evidence-" + java.util.UUID.randomUUID() + ".json";
        root.addProperty("rawEvidencePath", archive);
        String encoded = new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n";
        try {
            var project = java.nio.file.Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, "."));
            java.nio.file.Files.createDirectories(project.resolve(archive).getParent());
            java.nio.file.Files.writeString(project.resolve(archive), encoded);
            java.nio.file.Files.writeString(project.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()) + slug + "-client.json"), encoded);
            evidenceWritten = true;
        } catch (java.io.IOException error) { throw new IllegalStateException("retarget evidence persistence failed", error); }
    }
    private static void writeStolenOnlyEvidence() {
        if (stolenObservation == null || stolenStatObservation == null)
            throw new IllegalStateException("stolen-only queue did not produce both actual actors");
        var root = new JsonObject();
        root.addProperty("schemaVersion", 1);
        root.addProperty("scenario", STOLEN_SCENARIO);
        root.addProperty("capturedAtUtc", java.time.Instant.now().toString());
        root.addProperty("passed", true);
        root.add("stolenActorFrame", stolenObservation);
        root.add("stolenStatActorFrame", stolenStatObservation);
        String archive = "build/run-client-smoke/archive/funnel-steal-evidence-"
                + java.util.UUID.randomUUID() + ".json";
        root.addProperty("rawEvidencePath", archive);
        String encoded = new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n";
        try {
            var project = java.nio.file.Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, "."));
            java.nio.file.Files.createDirectories(project.resolve(archive).getParent());
            java.nio.file.Files.writeString(project.resolve(archive), encoded);
            java.nio.file.Files.writeString(project.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"funnel-steal-phase-client.json")), encoded);
            evidenceWritten = true;
        } catch (java.io.IOException error) {
            throw new IllegalStateException("stolen-only evidence persistence failed", error);
        }
    }
    private static void writeNormalFakeEvidence() {
        if (rows.size() != 1) throw new IllegalStateException("normal fake funnel case did not complete");
        var root = new JsonObject(); root.addProperty("schemaVersion", 1);
        root.addProperty("scenario", NORMAL_FAKE_SCENARIO);
        root.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
        root.addProperty("passed", true); root.add("actors", rows);
        root.addProperty("fixtureDistanceSourceUnits", 800);
        root.addProperty("nativeReacquisitionRadiusSourceUnits", 1200);
        root.addProperty("scope", "normal-source-HP; actual input-network-renderer-audio; first fake-funnel action window; no original pixels or complete actor lifetime");
        String encoded = new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n";
        try {
            var project = java.nio.file.Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, "."));
            java.nio.file.Files.writeString(project.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"funnel-normal-fake-client.json")), encoded);
            evidenceWritten = true;
        } catch (java.io.IOException error) { throw new IllegalStateException("normal fake evidence persistence failed", error); }
    }
    private static void next(int nextStage) { stage = nextStage; ticks = 0; }
    private static int fail(String message) {
        if (postHitOnly) {
            var root = new JsonObject();
            root.addProperty("scenario", POST_HIT_SCENARIO); root.addProperty("passed", false);
            root.addProperty("failure", message); root.add("transitionTrace", postHitTrace.deepCopy());
            String archive = "build/run-client-smoke/archive/funnel-post-hit-failed-" + java.util.UUID.randomUUID() + ".json";
            try {
                var project = java.nio.file.Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, "."));
                java.nio.file.Files.createDirectories(project.resolve(archive).getParent());
                java.nio.file.Files.writeString(project.resolve(archive), new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(root));
                CapsuleArena.LOGGER.error("[Arena post-hit failure evidence] {}", archive);
            } catch (java.io.IOException error) { throw new IllegalStateException("post-hit failure evidence persistence failed", error); }
        }
        ArenaRuntimeTests.releasePrimaryAttack();
        if (registered) NeoForge.EVENT_BUS.unregister(SOUND_LISTENER);
        registered = active = false;
        CapsuleArena.LOGGER.error("[Arena active actor client] FAIL {}", message);
        return 1;
    }
}
