package dev.capsulearena.battle;

import dev.capsulearena.combat.AttackFSM;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceShieldHitResolver;
import dev.capsulearena.combat.WeaponHitType;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.ArenaMovementSpatialAdapter;
import dev.capsulearena.movement.MovementState;
import dev.combatcontent.runtime.DefensiveAiTactics;
import dev.combatcontent.runtime.DefensiveAiTactics.*;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Uses observed combat threats, current shield data and ordinary movement admission. */
final class ScriptBotDefence {
    private static final double UNITS = ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    private final BotNavigation navigation = new BotNavigation(true);
    private final List<Threat> threats = new ArrayList<>();
    private Vector shieldThreat;
    private int incomingType;
    private boolean hitKnown;
    private double shieldDistance;
    private Vector episodeAnchor;
    private long episodeAt, turnedAt = -1, repathAt;
    private Facing facing;
    private Vec3 goal;
    private boolean routeRefused;

    void observe(UnitEntity actor, Collection<UnitEntity> roster, SourceAiMatchController match, long now) {
        threats.clear();
        shieldThreat = null;
        shieldDistance = Double.POSITIVE_INFINITY;
        var origin = sourcePoint(actor.position());
        double range = 0;
        for (int i=0; i<3; i++) {
            var slot=actor.getAttackFSM().getWeaponSlot(i);
            if (slot!=null && slot.isEnabled()) range=Math.max(range,actor.getSourceEffectiveWeaponRange(slot)*UNITS);
        }
        for (var enemy : roster) {
            if (enemy==actor || !match.acceptsCombatTarget(actor,enemy)
                    || !enemy.isAlive() || enemy.isSourceRespawning() || !actor.canAiObserveTarget(enemy)) continue;
            var fsm=enemy.getAttackFSM();
            var attack=fsm.getCurrentState();
            boolean melee=attack==AttackState.MELEE_ATTACK || attack==AttackState.MELEE_TRACKING || attack==AttackState.LOCK_ON;
            int target=melee?fsm.getMeleeTargetId():enemy.getLockedTargetId();
            boolean engaged=!ScriptBotDriver.protectedTarget(enemy) && target==actor.getId()
                    && (melee || fsm.isEffectiveSourceOrdinaryRange());
            Vector point=sourcePoint(enemy.position());
            double distance=point.subtract(origin).length();
            if (!engaged && distance>range) continue;
            boolean closeMelee=engaged && melee && distance<600;
            var weapon=fsm.getWeaponSlot(fsm.getActiveSlot());
            var hit=weapon==null?WeaponHitType.UNKNOWN:weapon.getHitType();
            add(point,origin,closeMelee?1.8f:engaged?1.2f:1f,closeMelee,hit!=WeaponHitType.UNKNOWN,hit.getSourceRaw());
        }
        for (var received : actor.getAiCombatReceipts().incoming()) {
            boolean protectedAttacker=roster.stream().anyMatch(enemy->enemy.getUUID().equals(received.attackerIdentity())
                    && ScriptBotDriver.protectedTarget(enemy));
            var p=received.point();
            add(sourcePoint(new Vec3(p.x(),p.y(),p.z())),origin,protectedAttacker?1f:received.melee()?1.8f:1.2f,
                    received.melee()&&!protectedAttacker,received.hitKnown(),received.hitType());
        }
        facing=DefensiveAiTactics.facing(origin,heading(actor),threats);
        if (episodeAnchor!=null && now-episodeAt>1000) episodeAnchor=null;
        if (!facing.valid() || facing.rearRisk()<=.9 && facing.rearExposure()<=.00001) {
            goal=null;
            navigation.clear();
        }
    }

    private void add(Vector point,Vector origin,float weight,boolean melee,boolean known,int type) {
        double distance=point.subtract(origin).length();
        if (!point.finite() || !Double.isFinite(distance) || distance<1) return;
        if (threats.size()<32) threats.add(new Threat(point,weight));
        if (melee && distance<shieldDistance) {
            shieldDistance=distance;
            shieldThreat=point;
            incomingType=type;
            hitKnown=known;
        }
    }

    Vec3 relocate(UnitEntity actor,int difficulty,long now,boolean available,boolean recovering) {
        routeRefused=false;
        if(!available || recovering || facing==null || !facing.valid()
                || facing.rearRisk()<=.9 && facing.rearExposure()<=.00001) {
            goal=null;
            navigation.clear();
            return null;
        }
        var current=sourcePoint(actor.position());
        if (episodeAnchor==null) episodeAnchor=current;
        episodeAt=now;
        float radius=difficulty==2?1200:480;
        if (now>=repathAt) {
            var selected=DefensiveAiTactics.position(current,heading(actor),threats,240);
            // Compare alternatives and turn from the live pose observed this frame.
            // The proposed position supplies a destination for the route search.
            if (!selected.relocate() || Math.hypot(current.x()-episodeAnchor.x(),current.z()-episodeAnchor.z())>=radius) {
                clearRoute();
                return null;
            }
            var destination=DefensiveAiTactics.clampToEpisode(selected.destination(),episodeAnchor,radius);
            if (Math.hypot(destination.x()-current.x(),destination.z()-current.z())<25) {
                clearRoute();
                return null;
            }
            repathAt=now+650;
            Vec3 waypoint=admitRoute(actor,destination,now);
            if(waypoint!=null)return waypoint;
            for(var alternative:DefensiveAiTactics.routeAlternatives(current,episodeAnchor,radius,facing,threats,destination)){
                waypoint=admitRoute(actor,alternative,now);
                if(waypoint!=null)return waypoint;
            }
            clearRoute();
            routeRefused=true;
            return null;
        }
        if(goal==null)return null;
        Vec3 waypoint=navigation.completeWaypoint(actor,goal,now,650);
        if(waypoint==null){
            clearRoute();
            // A previously owned route may retry when its path is depleted.
            repathAt=now;
        }
        return waypoint;
    }

    private Vec3 admitRoute(UnitEntity actor,Vector destination,long now) {
        Vec3 candidate=new Vec3(destination.x()/UNITS,actor.getY(),destination.z()/UNITS);
        if(!actor.level().hasChunkAt(net.minecraft.core.BlockPos.containing(candidate))
                || !actor.level().getWorldBorder().isWithinBounds(net.minecraft.core.BlockPos.containing(candidate)))
            return null;
        navigation.clear();
        Vec3 waypoint=navigation.completeWaypoint(actor,candidate,now,650);
        if(waypoint!=null)goal=candidate;
        return waypoint;
    }

    private void clearRoute(){goal=null;navigation.clear();}

    boolean moving() { return goal!=null; }
    boolean routeRefused() { return routeRefused; }
    boolean pressured() { return shieldThreat!=null; }

    boolean face(UnitEntity actor, int difficulty, long now, boolean moving, boolean cueOrNewStrike) {
        if (facing==null || !facing.valid() || cueOrNewStrike || !mayTurn(actor)) return false;
        var current=heading(actor);
        Vector desired=facing.direction();
        if (difficulty==2 && shieldThreat!=null && (!moving || actor.isSourceReactionMovementLocked())) {
            var guard=actor.getAttackFSM().getGuardSystem();
            var profile=guard.getSourceProfile();
            int mode=profile.directionModeForWeaponSlot(actor.getWeaponSlot()), mask=0;
            for(int face=1; face<=4; face++)
                if(SourceShieldHitResolver.directionModeAccepts(mode,face))mask|=1<<(face-1);
            boolean intact=mask!=0 && guard.getGuardHp()>0 && guard.getMaxGuardHp()>0 && profile.capacityRaw()>0;
            desired=DefensiveAiTactics.shieldFacing(sourcePoint(actor.position()),current,facing,threats,shieldThreat,
                    new Shield(intact,mask,profile.shieldTypeRaw()),hitKnown,incomingType);
        }
        float delta=DefensiveAiTactics.turnDegrees(current,desired,900,turnedAt<0?16:now-turnedAt);
        turnedAt=now;
        actor.setYRot(Mth.wrapDegrees(actor.getYRot()-delta));
        actor.yBodyRot=actor.yHeadRot=actor.getYRot();
        return true;
    }

    private static boolean mayTurn(UnitEntity actor) {
        var fsm=actor.getAttackFSM();
        var attack=fsm.getCurrentState();
        if(AttackFSM.isSpecialState(attack) || attack==AttackState.SPECIAL_HURT
                || actor.isSourceKnockdownAttackBlocked() || !actor.getTransformAnimationAction().isBlank())return false;
        boolean melee=attack==AttackState.MELEE_ATTACK || attack==AttackState.LOCK_ON || attack==AttackState.MELEE_TRACKING;
        if (melee && !actor.isSourceReactionMovementLocked())return false;
        var move=actor.getMovementFSM();
        for(MovementState state : new MovementState[]{MovementState.KNOCKDOWN,MovementState.KNOCK_UP,
                MovementState.KNOCKDOWN_RECOVERY,MovementState.TRANSFORM,MovementState.APPEAR,MovementState.DEATH,
                MovementState.BURROW,MovementState.HIDE})
            if(move.getCurrentState()==state || move.getPendingSourceState()==state)return false;
        return true;
    }

    private static Vector sourcePoint(Vec3 point) {
        return new Vector((float)(point.x*UNITS),(float)(point.y*UNITS),(float)(point.z*UNITS));
    }
    private static Vector heading(UnitEntity actor) {
        var v=Vec3.directionFromRotation(0,actor.getYRot());
        return new Vector((float)v.x,0,(float)v.z);
    }
}
