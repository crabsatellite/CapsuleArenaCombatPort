package dev.capsulearena.battle;

import dev.capsulearena.entity.UnitEntity;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;

/** Uses Minecraft's map collision and path search, while the combat movement FSM owns travel. */
final class BotNavigation {
    static final double DIRECT_SWEEP_LIMIT = 4;
    private final boolean loadedTerrainOnly;
    private Path path;
    private SpacePathSearch airPath;
    private Vec3 destination;
    private long replanAt;
    private int searches;

    BotNavigation() { this(false); }
    BotNavigation(boolean loadedTerrainOnly) { this.loadedTerrainOnly=loadedTerrainOnly; }

    Vec3 waypoint(UnitEntity actor, Vec3 goal, long now, int repathMs) {
        return waypoint(actor,goal,now,repathMs,false);
    }

    Vec3 completeWaypoint(UnitEntity actor, Vec3 goal, long now, int repathMs) {
        return waypoint(actor,goal,now,repathMs,true);
    }

    private Vec3 waypoint(UnitEntity actor, Vec3 goal, long now, int repathMs,boolean requireComplete) {
        var space=actor.sourceMapSpace();
        if (space==null) return groundWaypoint(actor,goal,now,repathMs,requireComplete);
        if (!space.insidePlay(actor.position()) || !space.insidePlay(goal)) {
            airPath=null;
            return null;
        }
        if (actor.onGround()) {
            var supported=groundWaypoint(actor,goal,now,repathMs,true);
            if (supported!=null && space.insidePlay(supported)) {
                airPath=null;
                return supported;
            }
        }
        Vec3 origin=actor.position();
        Vec3 planarGoal=new Vec3(goal.x,origin.y,goal.z);
        if (origin.distanceTo(planarGoal)<=space.stepCell()*4 && space.clearAirEdge(actor,origin,planarGoal)) {
            airPath=null;
            return planarGoal;
        }
        if (airPath==null || !airPath.targets(goal)) airPath=new SpacePathSearch(space,origin,planarGoal);
        Vec3 next=airPath.next(actor);
        boolean planning=airPath.pending();
        if (next==null && !planning) airPath=null;
        return requireComplete && planning ? null : next;
    }

    private Vec3 groundWaypoint(UnitEntity actor, Vec3 goal, long now, int repathMs, boolean requireComplete) {
        if (safeStep(actor, goal,DIRECT_SWEEP_LIMIT,loadedTerrainOnly)) {
            path = null;
            return goal;
        }
        // A navigation search can stop at its local follow radius. For a distant objective,
        // use an observed supported step toward it before attempting an obstacle detour.
        var from = actor.position();
        var offset = goal.subtract(from);
        double distance = offset.horizontalDistance();
        if (!requireComplete && actor.onGround() && Math.abs(offset.y) <= .6
                && distance > Math.max(DIRECT_SWEEP_LIMIT, actor.getAttributeValue(Attributes.FOLLOW_RANGE))) {
            var next = from.add(offset.scale(DIRECT_SWEEP_LIMIT / distance));
            if (safeStep(actor, from, next, DIRECT_SWEEP_LIMIT + 1e-7, true, true)) return next;
        }
        if (destination == null || destination.distanceToSqr(goal) > 4 || now >= replanAt) {
            destination = goal;
            replanAt = now + repathMs;
            searches++;
            path = actor.getNavigation().createPath(BlockPos.containing(goal), 0);
        }
        if (path == null || requireComplete && !path.canReach()) return null;
        while (!path.isDone() && path.getNextEntityPos(actor).subtract(actor.position()).horizontalDistanceSqr() < .5)
            path.advance();
        if (path.isDone()) return null;
        var next = path.getNextEntityPos(actor);
        return actor.blocksSourceMapHazard(actor.position(), next) ? null : next;
    }

    /** Bounded short sweep. Every sample needs collision-free volume, world bounds and support. */
    static boolean safeStep(UnitEntity actor, Vec3 destination) {
        return safeStep(actor,destination,DIRECT_SWEEP_LIMIT,false);
    }

    static boolean safeStep(UnitEntity actor, Vec3 destination,double maximumSpan) {
        return safeStep(actor,destination,maximumSpan,true);
    }

    private static boolean safeStep(UnitEntity actor, Vec3 destination,double maximumSpan,boolean loadedTerrainOnly) {
        var space=actor.sourceMapSpace();
        var from=actor.position();
        if (space!=null) {
            if (!space.insidePlay(from) || !space.insidePlay(destination)) return false;
            if (!actor.onGround())
                return from.distanceTo(destination)<=maximumSpan && space.clearAirEdge(actor,from,destination);
        }
        return safeStep(actor, from, destination, maximumSpan, loadedTerrainOnly, actor.onGround());
    }

    /** Probe from an authored landing without moving the live actor or its navigation cursor. */
    static double supportedDistance(UnitEntity actor, Vec3 from, Vec3 goal) {
        if (safeStep(actor, from, goal, DIRECT_SWEEP_LIMIT, true, true)) return from.distanceTo(goal);
        var level = actor.level();
        var start = BlockPos.containing(from);
        var target = BlockPos.containing(goal);
        if (!level.hasChunkAt(start) || !level.hasChunkAt(target)
                || !level.getWorldBorder().isWithinBounds(target)) return Double.POSITIVE_INFINITY;
        float range = (float) actor.getAttributeValue(Attributes.FOLLOW_RANGE);
        if (from.distanceTo(goal) > range) return Double.POSITIVE_INFINITY;
        int radius = (int)(range + 8);
        var region = new PathNavigationRegion(level, start.offset(-radius, -radius, -radius),
                start.offset(radius, radius, radius));
        var evaluator = new WalkNodeEvaluator() {
            @Override public Node getStart() { return getStartNode(start); }
        };
        var path = new PathFinder(evaluator, (int)(range * 16))
                .findPath(region, actor, Set.of(target), range, 0, 1);
        if (path == null || !path.canReach()) return Double.POSITIVE_INFINITY;
        Vec3 previous = from;
        double distance = 0;
        for (int index = 0; index < path.getNodeCount(); index++) {
            Vec3 next = path.getEntityPosAtNode(actor, index);
            var position = BlockPos.containing(next);
            if (!level.hasChunkAt(position) || !level.getWorldBorder().isWithinBounds(position)
                    || actor.blocksSourceMapHazard(previous, next)) return Double.POSITIVE_INFINITY;
            distance += previous.distanceTo(next);
            previous = next;
        }
        return actor.blocksSourceMapHazard(previous, goal)
                ? Double.POSITIVE_INFINITY : distance + previous.distanceTo(goal);
    }

    private static boolean safeStep(UnitEntity actor, Vec3 from, Vec3 destination, double maximumSpan,
                                    boolean loadedTerrainOnly, boolean requireSupport) {
        Vec3 delta = destination.subtract(from);
        double length = delta.horizontalDistance();
        if (length > maximumSpan || Math.abs(delta.y) > .6 || actor.blocksSourceMapHazard(from, destination))
            return false;
        int steps = Math.max(1, (int)Math.ceil(length * 2));
        var level = actor.level();
        var startBox = actor.getBoundingBox().move(from.subtract(actor.position()));
        for (int i = 1; i <= steps; i++) {
            var box = startBox.move(delta.scale((double)i / steps));
            if (loadedTerrainOnly && !level.hasChunksAt(BlockPos.containing(box.minX,box.minY-1.1,box.minZ),
                    BlockPos.containing(box.maxX,box.maxY,box.maxZ))) return false;
            if (!level.getWorldBorder().isWithinBounds(box) || !level.noCollision(actor, box)
                    || requireSupport && level.noCollision(actor, box.move(0, -1.1, 0))) return false;
            var feet = BlockPos.containing(box.getCenter().x, box.minY - .1, box.getCenter().z);
            if (!level.getFluidState(feet).isEmpty()) return false;
        }
        return true;
    }
    int searches() { return searches; }
    boolean routePlanning() { return airPath!=null && airPath.pending(); }

    void clear() { path = null; airPath = null; destination = null; replanAt = 0; }
}
