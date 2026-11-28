package dev.capsulearena.battle;

import dev.capsulearena.combat.AttackFSM;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceSpSystem;
import dev.capsulearena.combat.SourceUnitHurtState;
import dev.capsulearena.combat.SpecialAttackFamily;
import dev.capsulearena.combat.WeaponType;
import dev.capsulearena.entity.UnitEntity;
import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.TacticalAiPolicy;
import dev.combatcontent.runtime.TacticalAiPlanner;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Server-owned observations and input requests for one life of an imported-policy bot. */
final class TacticalBotBrain {
    record Observation(String policy, String policySha256, int target, boolean visible, Vec3 lastSeen,
                       String decision, int requestedSlot, long acceptedActions, int pathSearches) {}
    private record Sighting(int id, Vec3 position, Vec3 velocity, float hp, long seen) {}
    private final TacticalAiPolicy policy;
    private final String policySha256;
    private final BotNavigation navigation = new BotNavigation();
    private final Map<Integer, Sighting> memory = new HashMap<>();
    private long nextAttackAt, nextJumpAt, jumpUntil, nextTransformAt;
    private int respawn = -1, lastAction = -1, targetId = -1;
    private boolean previousJump;
    private long acceptedActions;
    private Observation observation;

    TacticalBotBrain(TacticalAiPolicy policy) {
        this.policy = policy;
        policySha256 = FolderPack.sha256(policy.document().encode());
    }
    Observation observation() { return observation; }

    PracticeBotPlanner.Plan plan(UnitEntity actor, Collection<UnitEntity> roster, SourceAiMatchController match) {
        long now = actor.level().getGameTime() * 50;
        if (respawn != actor.getSourceRespawnSequence()) {
            respawn = actor.getSourceRespawnSequence();
            lastAction = actor.getCombatActionSequence(); nextAttackAt = nextJumpAt = jumpUntil = nextTransformAt = 0;
            previousJump = false; memory.clear(); navigation.clear(); targetId = -1;
        }
        var attack = actor.getSyncedAttackFsmState();
        if (actor.getCombatActionSequence() != lastAction) {
            lastAction = actor.getCombatActionSequence();
            if (ordinaryAttack(attack)) {
                acceptedActions++;
                nextAttackAt = now + policy.attackIntervalMs();
            }
        }
        if (actor.isSourceReactionMovementLocked() || actor.isSourceKnockdownAttackBlocked()
                || attack == AttackState.SPECIAL_HURT || !actor.getTransformAnimationAction().isBlank()) {
            navigation.clear(); previousJump = false;
            return record(PracticeBotPlanner.Plan.NEUTRAL, null, false, "action-owner");
        }
        var weapons = weapons(actor);
        var candidates = new ArrayList<TacticalAiPlanner.Target>();
        var visibleActors = new HashMap<Integer, UnitEntity>();
        for (var target : roster) {
            if (target == actor || !target.isAlive() || target.isSourceRespawning() || !match.acceptsCombatTarget(actor, target)) {
                memory.remove(target.getId());
                continue;
            }
            if (protectedTarget(target)) { memory.remove(target.getId()); continue; }
            double sight = dev.capsulearena.combat.SourceMeleeTrackingRuntime.acquisitionRangeBlocks(
                    actor.getUnitDefinition().getSourceSightRaw(),actor.getSourceSightRangeAdditionRaw());
            double reach = weapons.stream().mapToDouble(TacticalAiPlanner.Weapon::range).max().orElse(0);
            boolean visible = actor.distanceToSqr(target) <= Math.max(sight,reach) * Math.max(sight,reach)
                    && actor.hasLineOfSight(target);
            if (visible) {
                memory.put(target.getId(), new Sighting(target.getId(), target.position(), target.getDeltaMovement(), target.getHealth(), now));
                visibleActors.put(target.getId(), target);
            }
            var sighting = memory.get(target.getId());
            if (sighting != null && now - sighting.seen() <= policy.memoryMs())
                candidates.add(new TacticalAiPlanner.Target(target.getId(), actor.position().distanceTo(sighting.position()),
                        sighting.hp(), visible, false));
        }
        memory.values().removeIf(s -> now - s.seen() > policy.memoryMs());
        var target = TacticalAiPlanner.target(policy, candidates, weapons);
        boolean visible = target != null;
        if (target == null) target = candidates.stream().filter(t -> t.id() == targetId).findFirst().orElse(null);
        if (target == null) {
            targetId = -1; previousJump = false;
            var anchors = match.explorationAnchors(actor);
            var destination = anchors.stream().filter(p -> p.distanceToSqr(actor.position()) > 4)
                    .min(Comparator.comparingDouble(actor.position()::distanceToSqr)).orElse(null);
            if (destination != null)
                return move(actor, new Sighting(-1,destination,Vec3.ZERO,0,now),false,null,now,"explore");
            navigation.clear();
            return record(PracticeBotPlanner.Plan.NEUTRAL, null, false, "no-observed-target");
        }
        targetId = target.id();
        var sighting = memory.get(targetId);
        var liveTarget = visibleActors.get(targetId);
        var selected = TacticalAiPlanner.weapon(policy, target, actor.getWeaponSlot(), weapons);
        if (selected == null) {
            return move(actor, sighting, false, null, now, "reload-reposition");
        }
        boolean busy = attack != AttackState.IDLE && attack != AttackState.WEAPON_CHANGE;
        if (AttackFSM.isSpecialState(attack)) return record(PracticeBotPlanner.Plan.NEUTRAL, sighting, visible, "active-attack");
        if (attack == AttackState.LOCK_ON || attack == AttackState.MELEE_TRACKING || attack == AttackState.MELEE_ATTACK)
            return record(new PracticeBotPlanner.Plan(actor.getAttackFSM().getActiveSlot(),0,false,visible),
                    sighting,visible,"active-melee");
        if (visible) aim(actor, liveTarget, sighting, selected);
        if (visible && !busy && policy.transform() && now >= nextTransformAt && shouldTransform(actor, target, selected)) {
            nextTransformAt = now + 500;
            if (actor.requestTransform()) {
                navigation.clear();
                return record(PracticeBotPlanner.Plan.NEUTRAL, sighting, true, "transform-request");
            }
        }
        double distance = target.distance();
        var special = weapons.stream().filter(w -> w.slot() == 3 && w.ready() && distance <= w.range()).findFirst().orElse(null);
        boolean pressure = liveTarget != null && (liveTarget.getSyncedAttackFsmState() == AttackState.MELEE_TRACKING
                || liveTarget.getSyncedAttackFsmState() == AttackState.MELEE_ATTACK);
        if (visible && !busy && special != null && !policy.specials().equals("never")
                && (pressure || policy.specials().equals("opportunity") && liveTarget.isSourceReactionMovementLocked())
                && selected.damage() < target.hp() && actor.getSourceSp() >= SourceSpSystem.SPECIAL_REQUIRED_SP) {
            return record(new PracticeBotPlanner.Plan(3, 0, false, actor.getWeaponSlot() == 3), sighting, true, "special-request");
        }
        boolean firing = visible && target.distance() <= selected.range() && selected.ready()
                && (busy || now >= nextAttackAt) && actor.getWeaponSlot() == selected.slot();
        if (!visible || target.distance() > selected.range())
            return move(actor, sighting, visible, selected, now, "pursuit");
        float forward = target.distance() < selected.range() * policy.retreatFraction() && !selected.melee() ? -1 : 0;
        float strafe = 0;
        boolean threat = pressure || liveTarget != null && ordinaryAttack(liveTarget.getSyncedAttackFsmState());
        if (!selected.melee() && (selected.movingShot() || !firing) && (policy.strafe() || policy.evade() && threat))
            strafe = (now / policy.strafeSwitchMs() + actor.getId()) % 2 == 0 ? 1 : -1;
        boolean boost = policy.evade() && threat && strafe != 0
                && actor.getBoostGauge() > actor.getBoostSystem().getMaxBoost() * policy.boostReserve();
        if (policy.jump() && boost && actor.onGround() && now >= nextJumpAt) {
            jumpUntil = now + policy.jumpMs(); nextJumpAt = now + policy.jumpCooldownMs();
        }
        boolean jump = now < jumpUntil && boost;
        if ((forward != 0 || strafe != 0) && !safeDirection(actor, forward, strafe)) {
            strafe = -strafe;
            if (!safeDirection(actor, forward, strafe)) { forward = 0; strafe = 0; boost = false; jump = false; }
        }
        if (firing && !selected.movingShot()) { forward = 0; strafe = 0; boost = false; jump = false; }
        var plan = new PracticeBotPlanner.Plan(selected.slot(), forward, boost, firing, strafe, jump, jump && !previousJump);
        previousJump = jump;
        return record(plan, sighting, true, firing ? "attack" : "position");
    }

    private PracticeBotPlanner.Plan move(UnitEntity actor, Sighting target, boolean visible,
                                          TacticalAiPlanner.Weapon weapon, long now, String reason) {
        var waypoint = navigation.waypoint(actor, target.position(), now, policy.repathMs());
        if (waypoint == null) return record(PracticeBotPlanner.Plan.NEUTRAL, target, visible, "route-unavailable");
        var direction = waypoint.subtract(actor.position());
        float yaw = (float)Math.toRadians(actor.getYRot());
        double forward = -Math.sin(yaw) * direction.x + Math.cos(yaw) * direction.z;
        double left = Math.cos(yaw) * direction.x + Math.sin(yaw) * direction.z;
        // Relative input keeps the threat in front while following a lateral path.
        float inputForward = Math.abs(forward) >= Math.abs(left) * .5 ? Math.signum((float)forward) : 0;
        float inputStrafe = Math.abs(left) >= Math.abs(forward) * .5 ? Math.signum((float)left) : 0;
        boolean boost = actor.position().distanceTo(target.position()) > 4
                && actor.getBoostGauge() > actor.getBoostSystem().getMaxBoost() * policy.boostReserve();
        boolean jump = direction.y > .5 && actor.onGround() && now >= nextJumpAt;
        if (jump) { jumpUntil = now + policy.jumpMs(); nextJumpAt = now + policy.jumpCooldownMs(); }
        boolean jumping = jump || now < jumpUntil;
        var plan = new PracticeBotPlanner.Plan(weapon == null ? -1 : weapon.slot(), inputForward, boost, false,
                inputStrafe, jumping, jumping && !previousJump);
        previousJump = jumping;
        return record(plan, target, visible, reason);
    }

    private static boolean safeDirection(UnitEntity actor, float forward, float strafe) {
        float yaw = (float)Math.toRadians(actor.getYRot());
        Vec3 direction = new Vec3(-Math.sin(yaw) * forward + Math.cos(yaw) * strafe,
                0, Math.cos(yaw) * forward + Math.sin(yaw) * strafe);
        return BotNavigation.safeStep(actor, actor.position().add(direction.normalize().scale(1.5)));
    }

    private void aim(UnitEntity actor, UnitEntity target, Sighting sighting, TacticalAiPlanner.Weapon weapon) {
        Vec3 point = target.getBoundingBox().getCenter();
        // Predict only physical missiles/projectiles with an observed speed.
        var profile = actor.getAttackFSM().getWeaponSlot(weapon.slot()).getSourceProfile();
        double speed = profile.speedRateRaw() * 60.0 / dev.capsulearena.movement.ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        var delivery = actor.getAttackFSM().getWeaponSlot(weapon.slot()).getDeliveryKind();
        boolean physical = delivery == dev.capsulearena.combat.WeaponDeliveryKind.LINEAR_UNGUIDED_PROJECTILE
                || delivery == dev.capsulearena.combat.WeaponDeliveryKind.PHYSICAL_RANGED
                || delivery == dev.capsulearena.combat.WeaponDeliveryKind.RAPID_BALLISTIC;
        if (policy.predict() && physical && speed > 0) {
            double seconds = Math.min(policy.maxLeadMs() / 1000.0, actor.position().distanceTo(point) / speed);
            point = point.add(sighting.velocity().scale(seconds * 20));
        }
        Vec3 ray = point.subtract(actor.getEyePosition());
        actor.setYRot((float)Math.toDegrees(Math.atan2(-ray.x, ray.z)));
        actor.setXRot((float)-Math.toDegrees(Math.atan2(ray.y, ray.horizontalDistance())));
        actor.yBodyRot = actor.yHeadRot = actor.getYRot();
    }

    private static boolean shouldTransform(UnitEntity actor, TacticalAiPlanner.Target target, TacticalAiPlanner.Weapon current) {
        if (current.ready() && target.distance() <= current.range()) return false;
        var definition = actor.getUnitDefinition();
        var edge = definition == null ? null : definition.getTransformation();
        var other = edge == null ? null : dev.capsulearena.data.UnitRegistry.getUnit(edge.getTargetUnitId());
        if (other == null || dev.capsulearena.combat.SourceStageRules.managed(actor.getUnitId())) return false;
        var bank = actor.getSourceWeaponBank(other.getUnitId());
        if (bank == null) return false;
        for (int slot = 0; slot < 3; slot++) {
            var weapon = bank.slot(slot);
            if (weapon != null && weapon.isEnabled() && weapon.hasAmmo() && bank.cooldown(slot) == 0
                    && target.distance() <= weapon.range
                    && (!weapon.weaponType.isMelee() || target.distance() <= weapon.range * .9)) return true;
        }
        return false;
    }

    private static List<TacticalAiPlanner.Weapon> weapons(UnitEntity actor) {
        var result = new ArrayList<TacticalAiPlanner.Weapon>();
        for (int slot = 0; slot < 4; slot++) {
            var weapon = actor.getAttackFSM().getWeaponSlot(slot);
            float range = weapon == null ? 0 : actor.getSourceEffectiveWeaponRange(weapon);
            if (weapon == null || !weapon.isEnabled() || !(range > 0)) continue;
            boolean special = weapon.getSpecialAttackFamily() != SpecialAttackFamily.NONE;
            boolean ammunition = weapon.hasAmmo() && (!special || actor.getSourceSp() >= SourceSpSystem.SPECIAL_REQUIRED_SP);
            result.add(new TacticalAiPlanner.Weapon(slot, weapon.weaponType.isMelee() || weapon.weaponType == WeaponType.RUSH,
                    weapon.getSourceProfile().movingShot() != 0, range, weapon.baseDamage,
                    weapon.cooldownTicks * 50.0, ammunition, ammunition && actor.getAttackFSM().getCooldownTimer(slot) == 0));
        }
        return result;
    }

    private static boolean protectedTarget(UnitEntity target) {
        var status = target.getCurrentSourceUnitStatus();
        return target.isInvulnerable() || status == SourceUnitHurtState.KNOCKDOWN
                || target.getSyncedAttackFsmState() == AttackState.SPECIAL_HURT;
    }
    private static boolean ordinaryAttack(AttackState state) {
        return state == AttackState.RANGE_ATTACK || state == AttackState.SNIPER_ATTACK
                || state == AttackState.MELEE_ATTACK || state == AttackState.MELEE_TRACKING;
    }
    private PracticeBotPlanner.Plan record(PracticeBotPlanner.Plan plan, Sighting target, boolean visible, String reason) {
        observation = new Observation(policy.id().value(), policySha256, target == null ? -1 : target.id(),
                visible, target == null ? null : target.position(), reason, plan.slot(), acceptedActions, navigation.searches());
        return plan;
    }
}
