package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceWeaponBank;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.combat.WeaponHitType;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/** Physical key-3 CreateFang source target-cycle, budget and VFX trace. */
public final class ArenaBareMetalRemoteMeleeTest {
    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int previousVehicleId = -1;
    private static int failures;
    private static int actorId = -1;
    private static int targetId = -1;
    private static float targetHealthBefore;
    private static boolean cycleObserved;
    private static int maximumAttacks;
    private static int sourceAttackLimit;
    private static int targetReactionBefore;
    private static boolean impactObserved;
    private static boolean originalSpVerified;
    private static int originCase;
    private static int originGeneration;
    private static int postTransformPacketSequence;
    private static int postTransformRenderedFrames;
    private static final ArenaCameraAimFixture AIM = new ArenaCameraAimFixture();
    private static SourceMouseProfile mouse;
    private static boolean lockRequested;

    private ArenaBareMetalRemoteMeleeTest() {}

    public static void resetForBatch() {
        stage=Stage.PREPARE;stageTicks=failures=maximumAttacks=originCase=originGeneration=postTransformPacketSequence=postTransformRenderedFrames=0;
        previousVehicleId=actorId=targetId=-1;targetHealthBefore=0;targetReactionBefore=0;
        cycleObserved=impactObserved=originalSpVerified=lockRequested=false;sourceAttackLimit=0;
        AIM.reset();ArenaMouseInputController.endDeterministicTest();
    }

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        stageTicks++;
        if (stageTicks > 320) {
            fail("stage timed out: " + stage);
            return finish();
        }
        return switch (stage) {
            case PREPARE -> {
                UnitEntity previous = currentMachine();
                previousVehicleId = previous == null ? -1 : previous.getId();
                PacketDistributor.sendToServer(
                        new BareMetalCombatFixturePayload("14026", "remote_melee"));
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> waitForSource();
            case WAIT_SLOT -> waitForSlot();
            case ARM_INPUT -> armInput();
            case WAIT_ACTOR -> waitForActor();
            case WAIT_IMPACT_RETURN -> waitForImpactReturn();
            case WAIT_REMOVAL -> waitForRemoval();
            case ORIGIN_PREPARE -> prepareOrigin();
            case ORIGIN_WAIT_SOURCE -> waitOriginSource();
            case ORIGIN_WAIT_SLOT -> waitOriginSlot();
            case ORIGIN_WAIT_ACTOR -> waitOriginActor();
            case ORIGIN_WAIT_TRANSFORM -> waitOriginTransform();
            case ORIGIN_WAIT_HIT -> waitOriginHit();
            case COMPLETE -> finish();
        };
    }

    private static Integer waitForSource() {
        UnitEntity owner = currentMachine();
        if (owner == null || owner.getId() == previousVehicleId
                || !owner.hasAppliedUnitDefinition() || !"14026".equals(owner.getUnitId())) return null;
        LivingEntity target = owner.level().getEntitiesOfClass(
                        LivingEntity.class, owner.getBoundingBox().inflate(128.0),
                        entity -> entity instanceof UnitEntity && entity != owner && entity.isAlive())
                .stream().findFirst().orElse(null);
        if (!(target instanceof UnitEntity targetMachine) || !targetMachine.hasAppliedUnitDefinition()) return null;
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.player.setYRot(0.0f);
        minecraft.player.setXRot(0.0f);
        owner.setYRot(0.0f);
        owner.setXRot(0.0f);
        targetId = target.getId();
        targetHealthBefore = target.getHealth();
        targetReactionBefore = targetMachine.getHitReactionSequence();
        KeyMapping key3 = minecraft.options.keyHotbarSlots[2];
        if (key3.getKey().getValue() != GLFW.GLFW_KEY_3) {
            fail("remote melee source slot lost physical key 3");
            return finish();
        }
        KeyMapping.click(key3.getKey());
        beginAim();
        advance(Stage.WAIT_SLOT);
        return null;
    }

    private static void beginAim() {
        if (mouse == null) mouse = SourceMouseProfile.load();
        ArenaMouseInputController.beginDeterministicTest(mouse);
        AIM.reset();
        lockRequested = false;
    }

    /** A Fang copies the owner's selected-target handle (FSM +200); a reticle ray alone selects
     * nothing. Aim the actual camera at the target and lock it with the real pick key, as a
     * player does. True once the owner's lock is the target. */
    private static boolean aimAndLock(UnitEntity owner) {
        if (!(Minecraft.getInstance().level.getEntity(targetId) instanceof UnitEntity target)) return false;
        if (!AIM.step(owner, target.getSourceCombatOrigin(), mouse)) return false;
        if (owner.getLockedTargetId() == targetId) return true;
        if (!lockRequested) {
            Minecraft.getInstance().options.keyUse.setDown(true);
            lockRequested = true;
        }
        return false;
    }

    private static Integer waitForSlot() {
        UnitEntity owner = currentMachine();
        if (owner != null && owner.getWeaponSlot() == 2) advance(Stage.ARM_INPUT);
        return null;
    }

    private static Integer armInput() {
        if (stageTicks < 20) return null;
        UnitEntity owner = currentMachine();
        if (owner == null || !aimAndLock(owner)) return null;
        ArenaRuntimeTests.pressPrimaryAttack();
        advance(Stage.WAIT_ACTOR);
        return null;
    }

    private static Integer waitForActor() {
        UnitEntity owner = currentMachine();
        if (owner == null) return null;
        List<ArenaProjectileEntity> actors = actors(owner);
        if (actors.size() != 3 || actors.stream().anyMatch(a->a.getClientRenderedFrames()<2)) return null;
        ArenaProjectileEntity actor = actors.stream().min(java.util.Comparator.comparingInt(ArenaProjectileEntity::getId)).orElseThrow();
        if (actor.getDeliveryKind() != WeaponDeliveryKind.REMOTE_MELEE) {
            fail("CreateFang actor lost source remote-melee identity");
            return finish();
        }
        if (!owner.getLastRemoteMeleeNode().equals("missile03")
                || owner.getActiveRemoteMeleeCount() != 3
                || !owner.getLastWeaponSoundId().equals((ContentIdentity.root()+".sfx.0020"))) {
            // Actor spawn and owner telemetry arrive in different entity packets.
            // Require all source fields, but wait for their bounded synchronization.
            if (stageTicks % 20 == 0) CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalRemoteMeleeTest] owner-sync node={} count={} sound={}",
                    owner.getLastRemoteMeleeNode(), owner.getActiveRemoteMeleeCount(), owner.getLastWeaponSoundId());
            return null;
        }
        actorId = actor.getId();
        sourceAttackLimit = actor.getSourceFangActorProfile().attackLimit();
        advance(Stage.WAIT_IMPACT_RETURN);
        return null;
    }

    private static Integer waitForImpactReturn() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity owner = currentMachine();
        LivingEntity target = minecraft.level.getEntity(targetId) instanceof LivingEntity living
                ? living : null;
        if (owner == null || target == null) return null;
        if (minecraft.level.getEntity(actorId) instanceof ArenaProjectileEntity actor) {
            maximumAttacks = Math.max(maximumAttacks, actor.getSourceFangAttackCount());
            cycleObserved |= actor.hasVisitedSourceFangState(dev.capsulearena.combat.SourceFangSteering.State.DELAY)
                    && actor.hasVisitedSourceFangState(dev.capsulearena.combat.SourceFangSteering.State.TURN)
                    && actor.hasVisitedSourceFangState(dev.capsulearena.combat.SourceFangSteering.State.FORWARD)
                    && actor.hasVisitedSourceFangState(dev.capsulearena.combat.SourceFangSteering.State.FIND);
        }
        for (var impact : minecraft.level.getEntitiesOfClass(ArenaProjectileEntity.class,
                target.getBoundingBox().inflate(8.0), value -> value.isImpactOnly()
                        && value.getOwner() == owner && value.getSourceWeaponId() == 42957
                        && value.getImpactTargetId() == targetId)) {
            var effect = dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(impact.getClientImpactEffectId());
            impactObserved |= effect != null && effect.def.sourcePath.endsWith("0033.zfx");
        }
        if (target.getHealth() < targetHealthBefore
                && target instanceof UnitEntity targetMachine
                && targetMachine.getLastHitWeaponId() == 42957
                && targetMachine.getLastHitType() == WeaponHitType.MELEE_PHYSICAL
                && targetMachine.getLastImpactEffectPath().equals("Fxrs\\0033.zfx")
                && sourceAttackLimit == 4 && cycleObserved && impactObserved
                && (maximumAttacks > sourceAttackLimit
                    || targetMachine.getHitReactionSequence() - targetReactionBefore > sourceAttackLimit)) {
            CapsuleArena.LOGGER.info("[ArenaBareMetalRemoteMeleeTest] source Delay/Turn/Forward/Find cycle exhausted strict >4 attack budget");
            advance(Stage.WAIT_REMOVAL);
        }
        if (stageTicks % 40 == 0) {
            CapsuleArena.LOGGER.info("[ArenaBareMetalRemoteMeleeTest] cycle probe health={}/{} attacks={} limit={} cycle={} impact={} reactions={}",
                    target.getHealth(), targetHealthBefore, maximumAttacks, sourceAttackLimit, cycleObserved, impactObserved,
                    ((UnitEntity) target).getHitReactionSequence() - targetReactionBefore);
        }
        return null;
    }

    private static Integer waitForRemoval() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity owner = currentMachine();
        if (owner != null && minecraft.level.getEntity(actorId) == null
                && owner.getActiveRemoteMeleeCount() == 0) {
            verifyOriginalSp();
            if (failures != 0) return finish();
            advance(Stage.ORIGIN_PREPARE);
        }
        return null;
    }

    private static String originUnit() { return originCase == 0 ? "20006" : "11079"; }
    private static String originForm() { return originCase == 0 ? "20007" : "11080"; }
    private static int originWeapon() { return originCase == 0 ? 45068 : 42970; }
    private static Integer prepareOrigin() {
        var previous = currentMachine();
        previousVehicleId = previous == null ? -1 : previous.getId();
        var fixture = new BareMetalCombatFixturePayload(originUnit(), originCase == 0 ? "funnel" : "remote_melee");
        originGeneration = fixture.generation();
        PacketDistributor.sendToServer(fixture);
        advance(Stage.ORIGIN_WAIT_SOURCE);
        return null;
    }
    private static Integer waitOriginSource() {
        var owner = currentMachine();
        if (owner == null || owner.getId() == previousVehicleId || !owner.hasAppliedUnitDefinition()
                || !owner.getUnitId().equals(originUnit()) || owner.getTestFixtureGeneration() != originGeneration)
            return null;
        var target = owner.level().getEntitiesOfClass(UnitEntity.class, owner.getBoundingBox().inflate(128),
                value -> value != owner && value.isAlive() && value.hasAppliedUnitDefinition()
                ).stream().findFirst();
        if (target.isEmpty()) return null;
        targetId = target.get().getId(); targetHealthBefore = target.get().getHealth();
        targetReactionBefore = target.get().getHitReactionSequence();
        // The real funnel/muzzle query and the Fang's selected target admit the fixture victim:
        // the camera aims at it and the pick key locks it before the press.
        if (Minecraft.getInstance().options.keyHotbarSlots[2].getKey().getValue() != GLFW.GLFW_KEY_3
                || ClientSetup.TRANSFORM_KEY.getKey().getValue() != GLFW.GLFW_KEY_R) {
            fail("autonomous origin test lost physical 3/R bindings"); return finish();
        }
        KeyMapping.click(Minecraft.getInstance().options.keyHotbarSlots[2].getKey());
        beginAim();
        advance(Stage.ORIGIN_WAIT_SLOT);
        return null;
    }
    private static Integer waitOriginSlot() {
        var owner = currentMachine();
        if (owner == null || owner.getWeaponSlot() != 2 || owner.getSyncedAttackFsmState() != AttackState.IDLE
                || stageTicks < 20 || !aimAndLock(owner)) return null;
        ArenaRuntimeTests.pressPrimaryAttack();
        advance(Stage.ORIGIN_WAIT_ACTOR);
        return null;
    }
    private static Integer waitOriginActor() {
        var owner = currentMachine();
        if (owner == null) return null;
        var actors = owner.level().getEntitiesOfClass(ArenaProjectileEntity.class, owner.getBoundingBox().inflate(128),
                value -> value.getOwner() == owner && !value.isImpactOnly() && value.getSourceWeaponId() == originWeapon());
        if (actors.size() != (originCase==0?1:3) || actors.stream().anyMatch(a->a.getClientRenderedFrames()<2)
                || owner.getSyncedAttackFsmState() != AttackState.IDLE || owner.getSourceTransformLocalReadyTicks() < 9
                || !owner.getMovementFSM().getCurrentState().canTransitionTo(dev.capsulearena.movement.MovementState.TRANSFORM))
            return null;
        var actor = actors.stream().min(java.util.Comparator.comparingInt(ArenaProjectileEntity::getId)).orElseThrow();
        if ((originCase == 0 ? actor.getSourceFunnelActorProfile() == null : actor.getSourceFangActorProfile() == null)
                || actor.getSourceActorOriginVersion() != 1
                || !actor.getSourceActorOrigin().equals(new SourceWeaponBank.ActorOrigin(0, 2, originWeapon()))) {
            fail("actual entity metadata lost autonomous birth bank/slot/id"); return finish();
        }
        actorId = actor.getId();
        KeyMapping.click(ClientSetup.TRANSFORM_KEY.getKey());
        advance(Stage.ORIGIN_WAIT_TRANSFORM);
        return null;
    }
    private static Integer waitOriginTransform() {
        var owner = currentMachine();
        if (owner == null || !owner.getUnitId().equals(originForm()) || !owner.hasAppliedUnitDefinition()) return null;
        if (Minecraft.getInstance().level.getEntity(targetId) instanceof UnitEntity victim) {
            // The actor is born before the 3/R transform, but its first source
            // attack is after the transform.  Re-anchor HP/reaction baselines
            // at that exact boundary so earlier fixture traffic cannot be
            // mistaken for the post-transform hit.
            targetHealthBefore = victim.getHealth();
            targetReactionBefore = victim.getHitReactionSequence();
        }
        postTransformPacketSequence = owner.getSourceSpReportedPacketSequence();
        postTransformRenderedFrames = Minecraft.getInstance().level.getEntity(actorId) instanceof ArenaProjectileEntity actor
                ? actor.getClientRenderedFrames() : 0;
        advance(Stage.ORIGIN_WAIT_HIT);
        return null;
    }
    private static Integer waitOriginHit() {
        var owner = currentMachine();
        var level = Minecraft.getInstance().level;
        if (owner == null || !(level.getEntity(targetId) instanceof UnitEntity victim)
                || !(level.getEntity(actorId) instanceof ArenaProjectileEntity actor)) return null;
        boolean sourceVictimContact = victim.getHitReactionSequence() > targetReactionBefore
                && victim.getLastHitWeaponId() == originWeapon()
                && victim.getSourceSpReceivedDamageRaw() > 0;
        if (owner.getSourceSpReportedPacketSequence() <= postTransformPacketSequence
                || actor.getClientRenderedFrames() <= postTransformRenderedFrames || !sourceVictimContact)
            return null;
        if (!owner.getUnitId().equals(originForm()) || owner.getAttackFSM().getWeaponSlot(2).isEnabled()
                || actor.getSourceActorOriginVersion() != 1
                || !actor.getSourceActorOrigin().equals(new SourceWeaponBank.ActorOrigin(0, 2, originWeapon()))
                || victim.getLastHitWeaponId() != originWeapon() || owner.getSourceSpReportedDamageRaw() <= 0
                || owner.getSourceSpReportedGainRaw() != owner.getSourceSpReportedDamageRaw() * 1100 / 1000
                || owner.getSourceSp() <= 0 || victim.getSourceSpReceivedDamageRaw() <= 0 || victim.getSourceSp() <= 0) {
            fail("post-R autonomous hit lost original bank or synchronized A2A SP"); return finish();
        }
        CapsuleArena.LOGGER.info("[Arena actor origin client] unit={} form={} weapon={} bank=0 slot=2 version=1 preSequence={} hitSequence={} postRenderFrames={} casterReport={} casterGain={} victimActual={} victimGain={}",
                originUnit(), originForm(), originWeapon(), postTransformPacketSequence, owner.getSourceSpReportedPacketSequence(),
                actor.getClientRenderedFrames() - postTransformRenderedFrames, owner.getSourceSpReportedDamageRaw(),
                owner.getSourceSpReportedGainRaw(), victim.getSourceSpReceivedDamageRaw(), victim.getSourceSpReceivedGainRaw());
        if (++originCase < 2) advance(Stage.ORIGIN_PREPARE);
        else advance(Stage.COMPLETE);
        return null;
    }

    private static List<ArenaProjectileEntity> actors(UnitEntity owner) {
        return owner.level().getEntitiesOfClass(
                ArenaProjectileEntity.class, owner.getBoundingBox().inflate(128.0),
                actor -> !actor.isImpactOnly() && actor.getOwner() == owner && actor.getSourceWeaponId() == 42957);
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalRemoteMeleeTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalRemoteMeleeTest] {}", message);
    }

    private static void verifyOriginalSp() {
        if (failures == 0 && !originalSpVerified) {
            var owner = currentMachine();
            var target = Minecraft.getInstance().level.getEntity(targetId);
            if (owner == null || !(target instanceof UnitEntity victim)
                    || owner.getSourceSpReportedDamageRaw() <= 0
                    || owner.getSourceSpReportedGainRaw() != owner.getSourceSpReportedDamageRaw() * 1100 / 1000
                    || owner.getSourceSp() <= 0 || victim.getSourceSpReceivedDamageRaw() <= 0
                    || victim.getSourceSp() <= 0 || victim.getLastSourceSpMode3BonusRaw() != 0) {
                fail("missing synchronized A2A caster/victim SP after live Fang contacts");
            } else {
                CapsuleArena.LOGGER.info("[Arena actor SP client] family=fang casterReport={} casterGain={} casterSp={} victimActual={} victimGain={} victimSp={}",
                        owner.getSourceSpReportedDamageRaw(), owner.getSourceSpReportedGainRaw(), owner.getSourceSp(),
                        victim.getSourceSpReceivedDamageRaw(), victim.getSourceSpReceivedGainRaw(), victim.getSourceSp());
                originalSpVerified = true;
            }
        }
    }

    private static Integer finish() {
        Minecraft.getInstance().options.keyUse.setDown(false);
        ArenaMouseInputController.endDeterministicTest();
        if (failures == 0 && (!originalSpVerified || originCase != 2)) fail("autonomous origin cases did not complete");
        if (failures == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalRemoteMeleeTest] PASS key 3 CreateFang node/target-cycles/hits/VFX/source-budget-disposal and 3/R birth-bank contacts");
        }
        return failures;
    }

    private enum Stage {
        PREPARE, WAIT_SOURCE, WAIT_SLOT, ARM_INPUT,
        WAIT_ACTOR, WAIT_IMPACT_RETURN, WAIT_REMOVAL, ORIGIN_PREPARE, ORIGIN_WAIT_SOURCE,
        ORIGIN_WAIT_SLOT, ORIGIN_WAIT_ACTOR, ORIGIN_WAIT_TRANSFORM, ORIGIN_WAIT_HIT, COMPLETE
    }
}
