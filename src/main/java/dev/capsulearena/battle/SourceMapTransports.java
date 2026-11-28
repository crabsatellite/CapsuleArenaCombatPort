package dev.capsulearena.battle;

import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.ArenaMovementSpatialAdapter;
import dev.capsulearena.movement.SourceJumpCurve;
import dev.capsulearena.movement.SourceMapFlight;
import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.MapTransportDocument;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Map-owned oriented trigger volumes, bound to a round's world coordinates. */
public final class SourceMapTransports {
    private final List<Pad> pads;

    public record Pad(int ordinal, Vec3 center, Vec3 right, Vec3 up, Vec3 forward,
                      Vec3 half, Vec3 velocity, int updates, double unitsPerBlock) {
        boolean overlaps(UnitEntity actor) {
            return overlapsAt(actor, actor.position());
        }

        boolean overlapsAt(UnitEntity actor, Vec3 root) {
            var sphere = actor.sourceAiSceneSphere();
            if (sphere == null) return false;
            Vec3 offset = sphere.center().add(root.subtract(actor.position())).subtract(center);
            double x = Math.max(0, Math.abs(offset.dot(right)) - half.x);
            double y = Math.max(0, Math.abs(offset.dot(up)) - half.y);
            double z = Math.max(0, Math.abs(offset.dot(forward)) - half.z);
            return x * x + y * y + z * z <= (double) sphere.radiusBlocks() * sphere.radiusBlocks();
        }

        Vec3 entry(UnitEntity actor) {
            double extent = Math.abs(right.y) * half.x + Math.abs(up.y) * half.y + Math.abs(forward.y) * half.z;
            return ground(actor, center.add(0, extent + 80 / unitsPerBlock, 0),
                    center.add(0, -extent - 256 / unitsPerBlock, 0));
        }

        boolean usefulSupport(Vec3 departure, Vec3 exit, Vec3 support, double bodyRadius) {
            double extentX = Math.abs(right.x) * half.x + Math.abs(up.x) * half.y + Math.abs(forward.x) * half.z;
            double extentZ = Math.abs(right.z) * half.x + Math.abs(up.z) * half.y + Math.abs(forward.z) * half.z;
            double horizontal = exit.subtract(departure).horizontalDistance();
            return forward.y <= .5 || horizontal > Math.hypot(extentX, extentZ) + bodyRadius
                    || support.y - departure.y >= Math.max(100 / unitsPerBlock, bodyRadius * 2);
        }

        Vec3 forecast(Vec3 entry) {
            return entry.add(velocity.scale(updates * .9 + .81));
        }

    }

    record Landing(Vec3 support, SourceMapFlight.Arrival arrival, double distance) {}
    record Route(Pad pad, Vec3 entry, Landing landing) {}

    public SourceMapTransports(MapTransportDocument input, MapTransportDocument.Placement placement) {
        if (!input.id().equals(placement.transports())) throw new IllegalArgumentException("wrong map transport placement");
        var origin = new Vec3(placement.origin().get(0), placement.origin().get(1), placement.origin().get(2));
        double scale = 1.0 / placement.unitsPerBlock();
        var result = new ArrayList<Pad>();
        for (int index = 0; index < input.pads().size(); index++) {
            var row = input.pads().get(index);
            Vec3 direction = vector(row.direction());
            Vec3 forward = direction.normalize();
            Vec3 right = forward.cross(vector(row.up())).normalize();
            Vec3 up = right.cross(forward).normalize();
            Vec3 center = origin.add(vector(row.position()).scale(scale));
            Vec3 half = vector(row.halfExtents()).scale(scale);
            Vec3 velocity = direction.scale(row.speed() * scale);
            if (!finite(center) || !finite(half) || !finite(velocity)
                    || !finite(center.add(velocity.scale(301))))
                throw new IllegalArgumentException("invalid placed transport coordinates");
            result.add(new Pad(index, center, right, up, forward, half, velocity,
                    (int) Math.ceil(row.duration()), placement.unitsPerBlock()));
        }
        pads = List.copyOf(result);
    }

    List<Pad> pads() { return pads; }

    Route shorterRoute(UnitEntity actor, Vec3 goal) {
        return shorterRoute(actor, actor.position(), goal);
    }

    Route shorterRoute(UnitEntity actor, Vec3 start, Vec3 goal) {
        var sphere = actor.sourceAiSceneSphere();
        if (sphere == null) return null;
        var supports = new ArrayList<Vec3>();
        var entries = new ArrayList<Vec3>();
        for (Pad pad : pads) {
            Vec3 entry = pad.entry(actor);
            entries.add(entry);
            if (entry != null && !supports.contains(entry)) supports.add(entry);
        }

        var clearanceCosts = new HashMap<Vec3, HashMap<Vec3, Double>>();
        double bestCost = groundDistance(actor, start, goal, clearanceCosts);
        var routes = new ArrayList<TransportLeg>();
        for (int ordinal = 0; ordinal < pads.size() && routes.size() < 64; ordinal++) {
            Pad pad = pads.get(ordinal);
            Vec3 entry = entries.get(ordinal);
            if (entry == null || !pad.overlapsAt(actor, entry)) continue;
            double flightCost = (pad.updates() * 10.0 + 50) / pad.unitsPerBlock();
            if (start.distanceTo(entry) + flightCost >= bestCost) continue;
            Vec3 exit = pad.forecast(entry);
            if (!corridor(actor, entry, exit)) continue;

            var direct = directLanding(actor, pad, entry, exit, sphere.radiusBlocks());
            if (direct != null) routes.add(new TransportLeg(new Route(pad, entry, direct), flightCost));
            for (Vec3 support : supports) {
                if (routes.size() == 64) break;
                if (direct != null && direct.support().distanceToSqr(support) <= 1e-8) continue;
                var landing = steeredLanding(actor, pad, entry, exit, support, sphere.radiusBlocks());
                if (landing != null)
                    routes.add(new TransportLeg(new Route(pad, entry, landing), flightCost + landing.distance()));
            }
        }

        double[] distances = new double[routes.size()];
        java.util.Arrays.fill(distances, Double.POSITIVE_INFINITY);
        Route[] firstRoutes = new Route[routes.size()];
        var queue = new java.util.PriorityQueue<TransportVisit>();
        for (int i = 0; i < routes.size(); i++) {
            var leg = routes.get(i);
            double cost = groundDistance(actor, start, leg.route().entry(), clearanceCosts) + leg.cost();
            if (cost < bestCost) {
                distances[i] = cost;
                firstRoutes[i] = leg.route();
                queue.add(new TransportVisit(i, cost));
            }
        }

        Route best = null;
        while (!queue.isEmpty()) {
            var visit = queue.remove();
            if (visit.cost() >= bestCost) break;
            if (visit.cost() != distances[visit.index()]) continue;
            var support = routes.get(visit.index()).route().landing().support();
            double complete = visit.cost() + groundDistance(actor, support, goal, clearanceCosts);
            if (complete < bestCost) {
                bestCost = complete;
                best = firstRoutes[visit.index()];
            }
            for (int i = 0; i < routes.size(); i++) {
                var next = routes.get(i);
                if (visit.cost() + support.distanceTo(next.route().entry()) + next.cost() >= Math.min(distances[i], bestCost))
                    continue;
                double cost = visit.cost() + groundDistance(actor, support, next.route().entry(), clearanceCosts) + next.cost();
                if (cost < Math.min(distances[i], bestCost)) {
                    distances[i] = cost;
                    firstRoutes[i] = firstRoutes[visit.index()];
                    queue.add(new TransportVisit(i, cost));
                }
            }
        }
        return best;
    }

    private record TransportLeg(Route route, double cost) {}

    private record TransportVisit(int index, double cost) implements Comparable<TransportVisit> {
        @Override
        public int compareTo(TransportVisit other) {
            int order = Double.compare(cost, other.cost);
            return order != 0 ? order : Integer.compare(index, other.index);
        }
    }

    private static double groundDistance(UnitEntity actor, Vec3 from, Vec3 to,
            HashMap<Vec3, HashMap<Vec3, Double>> distances) {
        return distances.computeIfAbsent(from, ignored -> new HashMap<>())
                .computeIfAbsent(to, point -> BotNavigation.supportedDistance(actor, from, point));
    }

    Landing recheckDeparture(UnitEntity actor, Route route) {
        var sphere = actor.sourceAiSceneSphere();
        Vec3 departure = actor.position();
        Pad pad = route.pad();
        Vec3 exit = pad.forecast(departure);
        if (sphere == null || !corridor(actor, departure, exit)) return null;
        if (route.landing().arrival() == null)
            return directLanding(actor, pad, departure, exit, sphere.radiusBlocks());
        Vec3 support = route.landing().support();
        double unit = 1 / pad.unitsPerBlock();
        Vec3 observed = ground(actor, support.add(0, unit, 0), support.add(0, -unit, 0));
        return observed == null || observed.distanceToSqr(support) > 1e-8 ? null
                : steeredLanding(actor, pad, departure, exit, observed, sphere.radiusBlocks());
    }

    private static Landing directLanding(UnitEntity actor, Pad pad, Vec3 departure, Vec3 exit, double radius) {
        Vec3 support = ground(actor, exit.add(0, 80 / pad.unitsPerBlock(), 0),
                exit.add(0, -4096 / pad.unitsPerBlock(), 0));
        return support != null && support.y <= exit.y + 1e-5 && pad.usefulSupport(departure, exit, support, radius)
                && corridor(actor, exit, support) ? new Landing(support, null, exit.distanceTo(support)) : null;
    }

    private static Landing steeredLanding(UnitEntity actor, Pad pad, Vec3 departure, Vec3 exit, Vec3 support, double radius) {
        float runStep = ArenaMovementSpatialAdapter.sourceUnitsPerFrame(actor.getMovementFSM().getMaxRunSpeed());
        float gravity = actor.getSourceGravityScale();
        if (!pad.usefulSupport(departure, exit, support, radius)
                || !SourceJumpCurve.usesDefaultTransportGravity(Integer.parseInt(actor.getUnitId()), actor.getSourceTransformIndexRaw())
                || !Float.isFinite(runStep) || runStep <= 0 || !Float.isFinite(gravity) || gravity <= 0) return null;
        var profile = new SourceMapFlight.LandingProfile(runStep, gravity, pad.unitsPerBlock());
        var arrival = SourceMapFlight.forecastArrival(exit, pad.velocity(), support, profile,
                Math.max(25 / pad.unitsPerBlock(), radius), (from, to) ->
                        ordinaryGravity(actor, from) && ordinaryGravity(actor, to) && corridor(actor, from, to));
        return arrival == null ? null : new Landing(support, arrival, arrival.updates() * runStep / pad.unitsPerBlock());
    }

    private static boolean ordinaryGravity(UnitEntity actor, Vec3 point) {
        return (actor.sourceTerrainFlagsAt(point) & 0x1500) == 0;
    }

    static SourceMapTransports configured(ServerLevel level) {
        String packRoot = System.getProperty("capsulearena.battleMapPacks", "");
        if (packRoot.isBlank()) return null;
        try {
            var pack = FolderPack.load(Path.of(packRoot));
            SourceMapTransports result = null;
            for (var doc : pack.hostData().values()) {
                if (!doc.profile().equals(MapTransportDocument.PLACEMENT)) continue;
                var placement = MapTransportDocument.decodePlacement(doc);
                if (!level.dimension().location().equals(ResourceLocation.parse(placement.dimension().value()))) continue;
                var transports = pack.hostData().get(placement.transports());
                if (result != null || transports == null)
                    throw new IllegalArgumentException("ambiguous or missing map transport placement");
                result = new SourceMapTransports(MapTransportDocument.decode(transports), placement);
            }
            return result;
        } catch (IOException failure) {
            throw new IllegalStateException("cannot load configured map transports", failure);
        }
    }

    static Vec3 ground(UnitEntity unit, Vec3 top, Vec3 bottom) {
        var level = unit.level();
        if (!level.hasChunkAt(BlockPos.containing(top))) return null;
        var ray = dev.capsulearena.combat.SourceLoadedTerrainClip.clip(level,
                new ClipContext(top, bottom, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, unit));
        if (ray.getType() == HitResult.Type.MISS) return null;
        Vec3 point = ray.getLocation().add(0, 1e-6, 0);
        return clear(unit, unit.getBoundingBox().move(point.subtract(unit.position()))) ? point : null;
    }

    static boolean corridor(UnitEntity unit, Vec3 start, Vec3 end) {
        if (unit.blocksSourceMapHazard(start, end)) return false;
        Vec3 delta = end.subtract(start);
        int count = Math.max(1, (int) Math.ceil(delta.length() * 2));
        if (count > 2048) return false;
        AABB base = unit.getBoundingBox().move(start.subtract(unit.position()));
        for (int step = 1; step <= count; step++)
            if (!clear(unit, base.move(delta.scale((double) step / count)))) return false;
        return true;
    }

    static boolean clear(UnitEntity unit, AABB box) {
        var level = unit.level();
        return level.hasChunksAt(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))
                && level.getWorldBorder().isWithinBounds(box) && level.noCollision(unit, box);
    }

    private static Vec3 vector(List<Float> row) {
        return new Vec3(row.get(0), row.get(1), row.get(2));
    }

    private static boolean finite(Vec3 v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }
}
