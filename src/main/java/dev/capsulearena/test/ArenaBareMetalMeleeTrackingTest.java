package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;

/** Physical key-1 normal melee lock/tracking trace in an integrated client. */
public final class ArenaBareMetalMeleeTrackingTest {
    public static final String SHEATH_SCENARIO="runtime_input_world_melee_sheath";
    private static boolean sheathOnly;
    private static boolean timingOnly;
    private static float sheathTargetHealth;
    private static int sheathAmmo;
    private static net.minecraft.world.phys.Vec3 sheathWalkStart;
    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static net.minecraft.world.phys.Vec3 startPosition;
    private static final String[] FIXTURES = {"normal_melee", "normal_melee_side", "normal_melee_back", "normal_melee_above", "normal_melee_unit"};
    private static int fixtureIndex;
    private static int previousOwnerId = -1;
    private static int trackedTargetId = -1;
    private static boolean impactObserved;
    private static boolean damageObserved;
    private static boolean approachObserved;
    private static boolean soundObserved;
    private static boolean hitSoundObserved;
    private static long hitSoundTick = -1L;
    private static long impactTick = -1L;
    private static long damageTick = -1L;
    private static int hitSoundSequenceBefore;
    private static int reactionSequenceBefore;
    private static boolean attackPastTrackingObserved;
    private static boolean verticalApproachObserved;
    private static boolean targetReactionLogged;
    private static boolean steeringRequested, steeringObserved;
    private static float headingBeforeSteer;
    private static int swingSteerSequence;
    private static float swingYawBefore;
    private static boolean swingSteeringObserved;

    private ArenaBareMetalMeleeTrackingTest() {}

    public static void resetForScenario(String scenario) {
        sheathOnly=SHEATH_SCENARIO.equals(scenario);stage=Stage.PREPARE;stageTicks=failures=fixtureIndex=0;
        timingOnly=ArenaMeleeTimingClientTrace.handles(scenario);
        if(timingOnly){fixtureIndex=FIXTURES.length-1;ArenaMeleeTimingClientTrace.begin(scenario);}
        else ArenaMeleeTimingClientTrace.cleanup();
        previousOwnerId=trackedTargetId=-1;impactObserved=damageObserved=approachObserved=soundObserved=hitSoundObserved=attackPastTrackingObserved=verticalApproachObserved=false;
        hitSoundTick=impactTick=damageTick=-1L;hitSoundSequenceBefore=0;reactionSequenceBefore=0;targetReactionLogged=false;
        steeringRequested = steeringObserved = false;
        swingSteerSequence = -1;
        swingSteeringObserved = false;
    }

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        if(timingOnly&&ArenaMeleeTimingClientTrace.finishing())return ArenaMeleeTimingClientTrace.finish(failures);
        if(timingOnly)ArenaMeleeTimingClientTrace.track(currentMachine());
        stageTicks++;
        if (stageTicks > 240) {
            fail("stage timed out: " + stage);
            return finish();
        }
        return switch (stage) {
            case PREPARE -> {
                previousOwnerId = currentMachine() != null ? currentMachine().getId() : -1;
                PacketDistributor.sendToServer(
                        new BareMetalCombatFixturePayload("10001", sheathOnly?"beam_rifle":FIXTURES[fixtureIndex]));
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> {
                UnitEntity entity = currentMachine();
                if (entity != null && entity.getId() != previousOwnerId && "10001".equals(entity.getUnitId())) {
                    startPosition = entity.position();
                    minecraft.player.setYRot(0);
                    minecraft.player.setXRot(0);
                    if (FIXTURES[fixtureIndex].equals("normal_melee_back")) {
                        // A target behind the body is ineligible even with lock held.
                        minecraft.options.keyUse.setDown(true);
                    }
                    pressOriginalKey1();
                    advance(Stage.WAIT_SLOT);
                }
                yield null;
            }
            case WAIT_SLOT -> {
                UnitEntity entity = currentMachine();
                if (entity != null && entity.getWeaponSlot() == 0) advance(Stage.ARM_INPUT);
                yield null;
            }
            case ARM_INPUT -> {
                if (stageTicks >= 20) {
                    if(timingOnly&&!ArenaMeleeTimingClientTrace.ready())yield null;
                    var pilot=currentMachine();
                    var victims=minecraft.level.getEntitiesOfClass(UnitEntity.class,pilot.getBoundingBox().inflate(20),g->g!=pilot);
                    reactionSequenceBefore=victims.size()==1?victims.getFirst().getHitReactionSequence():0;
                    if(timingOnly)ArenaMeleeTimingClientTrace.beforeInput();
                    ArenaRuntimeTests.pressPrimaryAttack();
                    advance(Stage.WAIT_RESULT);
                }
                yield null;
            }
            case WAIT_RESULT -> waitForResult();
            case WAIT_SHEATH -> waitForSheath();
            case WALK_AFTER_SHEATH -> walkAfterSheath();
            case COMPLETE -> {
                CapsuleArena.LOGGER.info("[ArenaBareMetalMeleeTrackingTest] PASS bearingCase={}", FIXTURES[fixtureIndex]);
                if (++fixtureIndex < FIXTURES.length) {
                    trackedTargetId = -1;
                    impactObserved = damageObserved = approachObserved = soundObserved = hitSoundObserved
                            = attackPastTrackingObserved = false;
                    hitSoundTick = impactTick = damageTick = -1L;
                    reactionSequenceBefore = 0;
                    verticalApproachObserved = false;
                    advance(Stage.PREPARE);
                    yield null;
                }
                yield finish();
            }
        };
    }

    private static Integer waitForResult() {
        Minecraft minecraft = Minecraft.getInstance();
        UnitEntity entity = currentMachine();
        if (entity == null || minecraft.level == null) return null;
        if (FIXTURES[fixtureIndex].equals("normal_melee_back") && !sheathOnly && !timingOnly) {
            if (entity.getLockedTargetId() >= 0 || entity.getMeleeTargetId() >= 0
                    || entity.getSyncedAttackFsmState() == AttackState.LOCK_ON
                    || entity.getSyncedAttackFsmState() == AttackState.MELEE_TRACKING) {
                fail("held lock acquired a target behind the body");
                minecraft.options.keyUse.setDown(false);
                return finish();
            }
            if (entity.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK) {
                minecraft.options.keyUse.setDown(false);
                advance(Stage.COMPLETE);
            }
            return null;
        }
        boolean steeringCase = fixtureIndex == 0 && !sheathOnly && !timingOnly;
        if (steeringCase && entity.getSyncedAttackFsmState() == AttackState.MELEE_TRACKING) {
            if (!steeringRequested) {
                headingBeforeSteer = entity.getYRot();
                ((dev.capsulearena.client.camera.SourceMouseTestAccess) (Object) minecraft.mouseHandler)
                        .capsulearena$injectMouseMotion(12, 0, 1.0 / 30.0);
                steeringRequested = true;
            } else if (Math.abs(net.minecraft.util.Mth.wrapDegrees(entity.getYRot() - headingBeforeSteer)) > 0.05f) {
                steeringObserved = true;
            }
        }
        int targetId = entity.getMeleeTargetId();
        if (targetId >= 0) trackedTargetId = targetId;
        Entity targetEntity = minecraft.level.getEntity(trackedTargetId);
        ArenaProjectileEntity impactEnvelope = minecraft.level.getEntitiesOfClass(
                        ArenaProjectileEntity.class, entity.getBoundingBox().inflate(20.0),
                        projectile -> projectile.isImpactOnly()
                                && projectile.getSourceWeaponId() == 41001
                                && projectile.getImpactTargetId() == trackedTargetId)
                .stream().findFirst().orElse(null);
        var impactEffect = impactEnvelope != null
                ? dev.capsulearena.vfx.ArenaEffectManager.getInstance()
                        .getEffect(impactEnvelope.getClientImpactEffectId())
                : null;
        if (impactEffect != null && impactEffect.def.sourcePath.endsWith("0033.zfx")) {
            impactObserved = true;
            if (impactTick < 0) impactTick = minecraft.level.getGameTime();
        }
        damageObserved |= targetEntity instanceof LivingEntity target
                && target.getHealth() < target.getMaxHealth();
        if (damageObserved && damageTick < 0) damageTick = minecraft.level.getGameTime();
        if (steeringCase && damageObserved && entity.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK
                && entity.getMeleeTargetId() >= 0) {
            if (swingSteerSequence < 0) {
                swingSteerSequence = entity.getCombatActionSequence();
                swingYawBefore = entity.getYRot();
                ((dev.capsulearena.client.camera.SourceMouseTestAccess) (Object) minecraft.mouseHandler)
                        .capsulearena$injectMouseMotion(12, 0, 1.0 / 30.0);
                return null;
            }
            if (swingSteerSequence == entity.getCombatActionSequence() && !swingSteeringObserved) {
                float delta = net.minecraft.util.Mth.wrapDegrees(entity.getYRot() - swingYawBefore);
                if (Math.abs(delta) > 0.05f) {
                    swingSteeringObserved = true;
                    CapsuleArena.LOGGER.info("[Arena mid-swing steering] target={} sequence={} bodyDelta={} damageBeforeInput=true",
                            entity.getMeleeTargetId(), swingSteerSequence, delta);
                }
            }
        }
        if(sheathOnly && damageObserved && entity.getSyncedAttackFsmState()==AttackState.MELEE_ATTACK) {
            sheathTargetHealth=((LivingEntity)targetEntity).getHealth();
            sheathAmmo=entity.getSyncedWeaponHudAmmoCurrent(1);
            ArenaRuntimeTests.releasePrimaryAttack();
            // Real KeyboardHandler -> vanilla carried-slot packet -> server
            // AttackFSM -> replicated weapon/state. No direct select/cancel.
            ArenaKeyboardFixture.tapSlot(1);
            CapsuleArena.LOGGER.info("[Arena world sheath] contact-before-key2 target={} hp={} slot={} state={} ammo={}",
                    trackedTargetId,sheathTargetHealth,entity.getWeaponSlot(),entity.getSyncedAttackFsmState(),sheathAmmo);
            advance(Stage.WAIT_SHEATH);return null;
        }
        approachObserved |= entity.position().distanceTo(startPosition) > 0.5;
        verticalApproachObserved |= entity.getY() > startPosition.y + 0.5;
        if (entity.getClientCombatOvertravelCount() != 0) {
            fail("client melee prediction applied a source displacement more than once");
            return finish();
        }
        if (FIXTURES[fixtureIndex].equals("normal_melee_above")
                && entity.getClientCombatVerticalExcessCount() != 0) {
            fail("vertical tracking displacement leaked into subsequent vanilla inertia");
            return finish();
        }
        soundObserved |= entity.getLastWeaponSoundId().equals((ContentIdentity.root()+".sfx.0020"))
                && entity.getWeaponSoundSequence() >= 1;
        if (targetEntity instanceof UnitEntity victim) {
            if (!targetReactionLogged && victim.getHitReactionSequence() > reactionSequenceBefore) {
                targetReactionLogged = true;
                var draw = dev.capsulearena.client.renderer.UnitMeshRenderer.lastActionDraw(victim);
                CapsuleArena.LOGGER.info("[Arena melee reaction arrival] target={} clientTick={} reactionSeq={} state={} token={} action={} draw={}",
                        victim.getId(), minecraft.level.getGameTime(), victim.getHitReactionSequence(),
                        victim.getSyncedAttackFsmState(), victim.getCombatAnimationToken(), victim.getCombatAnimationId(), draw);
            }
            if (stageTicks % 20 == 0) {
                var targetDraw = dev.capsulearena.client.renderer.UnitMeshRenderer.lastActionDraw(victim);
                CapsuleArena.LOGGER.info("[Arena melee hurt OBS] target={} reactionSeq={} state={} token={} action={} obsSeq={} obsId={} obsProducer={} obsTick={}",
                        victim.getId(), victim.getHitReactionSequence(), victim.getSyncedAttackFsmState(), victim.getCombatAnimationToken(),
                        victim.getCombatAnimationId(),
                        dev.capsulearena.animation.obs.ObsEventProcessor.soundSequence(victim.getId()),
                        dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundId(victim.getId()),
                        dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundProducer(victim.getId()),
                        dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundTick(victim.getId()));
                if (targetDraw != null) {
                    CapsuleArena.LOGGER.info("[Arena melee hurt OBS draw] target={} drawState={} drawAction={} frame={} tick={}",
                            victim.getId(), targetDraw.state(), targetDraw.sourceAction(), targetDraw.frame(), targetDraw.renderTick());
                }
            }
            hitSoundObserved |= dev.capsulearena.animation.obs.ObsEventProcessor.soundSequence(victim.getId()) >= 1
                    && (ContentIdentity.root()+".sfx.0020").equals(
                    dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundId(victim.getId()))
                    && damageObserved;
            long targetSoundTick = dev.capsulearena.animation.obs.ObsEventProcessor.lastSoundTick(victim.getId());
            if (hitSoundObserved && hitSoundTick < 0) hitSoundTick = targetSoundTick;
        } else {
            // Vanilla mobs have no original hurt ANI/OBS producer. Their own
            // Minecraft hurt channel is outside this source-mech audio gate.
            hitSoundObserved |= damageObserved;
            if (hitSoundObserved && hitSoundTick < 0)
                hitSoundTick = damageTick >= 0 ? damageTick : minecraft.level.getGameTime();
        }
        attackPastTrackingObserved |= entity.getSyncedAttackFsmState() != AttackState.LOCK_ON
                && entity.getSyncedAttackFsmState() != AttackState.MELEE_TRACKING
                && soundObserved && hitSoundObserved;
        if (stageTicks % 20 == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalMeleeTrackingTest] sample target={} damage={} approach={} fireSound={} hitSound={} hitTick={} impactTick={} damageTick={} pastTracking={} impact={} state={}",
                    trackedTargetId, damageObserved, approachObserved, soundObserved, hitSoundObserved,
                    hitSoundTick, impactTick, damageTick, attackPastTrackingObserved, impactObserved,
                    entity.getSyncedAttackFsmState());
        }
        boolean sameSourceTick = hitSoundTick >= 0 && impactTick >= 0 && damageTick >= 0
                && Math.max(Math.abs(hitSoundTick-impactTick),Math.abs(hitSoundTick-damageTick)) <= 1;
        if (damageObserved && approachObserved && soundObserved && hitSoundObserved
                && attackPastTrackingObserved && impactObserved
                && sameSourceTick
                && (!FIXTURES[fixtureIndex].equals("normal_melee_above") || verticalApproachObserved)) {
            if (steeringCase && !steeringObserved) {
                fail("mouse motion did not steer the unit while it was in the tracking loop");
                return finish();
            }
            if (steeringCase && !swingSteeringObserved) {
                if (entity.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK
                        && (swingSteerSequence < 0 || swingSteerSequence == entity.getCombatActionSequence())) return null;
                fail("mouse motion did not steer the body during the same swing after its first hit");
                return finish();
            }
            advance(Stage.COMPLETE);
        }
        return null;
    }

    private static void pressOriginalKey1() {
        Minecraft minecraft = Minecraft.getInstance();
        KeyMapping key1 = minecraft.options.keyHotbarSlots[0];
        if (key1.getKey().getValue() != GLFW.GLFW_KEY_1) {
            fail("registered hotbar slot 1 is not physical key 1");
            return;
        }
        KeyMapping.click(key1.getKey());
    }

    private static Integer waitForSheath() {
        var owner=currentMachine();var mc=Minecraft.getInstance();
        if(owner==null || owner.getWeaponSlot()!=1 || owner.getSyncedAttackFsmState()!=AttackState.IDLE || owner.isAttackMovementLocked())return null;
        if(!(mc.level.getEntity(trackedTargetId) instanceof LivingEntity target)
                || target.getHealth()!=sheathTargetHealth || owner.getSyncedWeaponHudAmmoCurrent(1)!=sheathAmmo) {
            fail("sheath introduced an extra hit or ranged ammo consumption");return finish();
        }
        sheathWalkStart=owner.position();mc.options.keyUp.setDown(true);advance(Stage.WALK_AFTER_SHEATH);return null;
    }

    private static Integer walkAfterSheath() {
        var owner=currentMachine();var mc=Minecraft.getInstance();if(owner==null)return null;
        if(stageTicks<8)return null;mc.options.keyUp.setDown(false);
        double distance=owner.position().subtract(sheathWalkStart).horizontalDistance();
        if(distance<.4 || owner.isAttackMovementLocked() || owner.getWeaponSlot()!=1
                || owner.getSyncedWeaponHudAmmoCurrent(1)!=sheathAmmo
                || !(mc.level.getEntity(trackedTargetId) instanceof LivingEntity target) || target.getHealth()!=sheathTargetHealth) {
            fail("actual post-sheath W movement or no-extra-contact/ammo gate failed distance="+distance);return finish();
        }
        CapsuleArena.LOGGER.info("[Arena world sheath] PASS actual-key2-C2S-S2C contactHp={} selected=1 noExtraHit=true noAmmo=true unlocked=true postWDistance={}",sheathTargetHealth,distance);
        return finish();
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalMeleeTrackingTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalMeleeTrackingTest] {}", message);
    }

    private static Integer finish() {
        ArenaRuntimeTests.releasePrimaryAttack();Minecraft.getInstance().options.keyUp.setDown(false);
        if(timingOnly)return ArenaMeleeTimingClientTrace.finish(failures);
        if (failures == 0) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalMeleeTrackingTest] PASS physical key 1 + attack -> lock/track/hit sync");
        }
        return failures;
    }

    private enum Stage { PREPARE, WAIT_SOURCE, WAIT_SLOT, ARM_INPUT, WAIT_RESULT, WAIT_SHEATH, WALK_AFTER_SHEATH, COMPLETE }
}
