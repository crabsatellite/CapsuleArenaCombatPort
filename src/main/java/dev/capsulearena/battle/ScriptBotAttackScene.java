package dev.capsulearena.battle;

import dev.capsulearena.combat.SourceLoadedTerrainClip;
import dev.capsulearena.combat.SourceRangedAimRuntime;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.ArenaMovementSpatialAdapter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;

/** Scene query for actor scripts. Match collision ownership stays with the normal combat consumers. */
final class ScriptBotAttackScene {
    enum Result { CLEAR, BLOCKED, REPOSITION }
    private static final double UNITS=ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;

    private ScriptBotAttackScene() {}

    static Result observe(UnitEntity actor, UnitEntity target, Collection<UnitEntity> roster,
                          SourceAiMatchController match, boolean ranged, boolean targetBound) {
        var owner=actor.sourceAiSceneSphere();
        var victim=target.sourceAiSceneSphere();
        if (owner==null || victim==null) return Result.BLOCKED;

        Vec3 rootOffset=target.position().subtract(actor.position());
        if (owner.intersects(victim)) {
            double angle=Math.acos(rootOffset.normalize().y);
            if (angle<.5 || angle>2.5) return Result.REPOSITION;
        }

        Vec3 start=owner.center();
        if (ranged) {
            start=actor.sourceAiRangedProbeAnchor();
            if (start==null) return Result.BLOCKED;
            if (!targetBound) start=start.add(unlockedOffset(actor));
        }
        Vec3 end=victim.center();
        Vec3 segment=end.subtract(start);
        double length=segment.length();
        if (length==0 || segment.dot(rootOffset)<0) return Result.CLEAR;

        var terrain=SourceLoadedTerrainClip.clip(actor.level(),
                new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,actor));
        if (terrain.getType()!=HitResult.Type.MISS && terrain.getLocation().distanceToSqr(start)<length*length)
            return Result.BLOCKED;

        var origin=vector(start);
        var direction=vector(segment.scale(1/length));
        for (var unit : roster) {
            if (unit==actor || unit==target || unit.isRemoved() || !unit.isAlive() || unit.isSourceRespawning()
                    || ranged && match.areAllied(actor,unit)) continue;
            var bounds=unit.sourceAiSceneSphere();
            if (bounds==null) continue;
            double entry=SourceRangedAimRuntime.sphereHitDistance(origin,direction,vector(bounds.center()),bounds.radiusBlocks());
            if (entry>=0 && entry<length) return Result.BLOCKED;
        }
        return Result.CLEAR;
    }

    private static Vec3 unlockedOffset(UnitEntity actor) {
        double pitch=Math.toRadians(actor.getXRot());
        double y=(230*Math.cos(pitch)+250*Math.sin(pitch))/UNITS;
        double z=(230*Math.sin(pitch)-250*Math.cos(pitch))/UNITS;
        return Vec3.directionFromRotation(0,actor.getYRot()).scale(z).add(0,y,0);
    }

    private static SourceRangedAimRuntime.Vec3 vector(Vec3 value) {
        return new SourceRangedAimRuntime.Vec3(value.x,value.y,value.z);
    }
}
