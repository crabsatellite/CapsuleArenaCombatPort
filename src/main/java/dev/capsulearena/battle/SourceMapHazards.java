package dev.capsulearena.battle;

import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.MapHazardsDocument;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The same placed volumes serve the AI sweep and the server's environmental defeat check. */
public final class SourceMapHazards {
    private final List<AABB> zones;

    public SourceMapHazards(MapHazardsDocument input, MapHazardsDocument.Placement placement) {
        if (!input.id().equals(placement.hazards())) throw new IllegalArgumentException("wrong map hazard data");
        var origin = vector(placement.origin());
        double scale = 1.0 / placement.unitsPerBlock();
        zones = input.zones().stream().map(zone -> {
            var min = origin.add(vector(zone.min()).scale(scale));
            var max = origin.add(vector(zone.max()).scale(scale));
            if (!finite(min) || !finite(max) || min.x >= max.x || min.y >= max.y || min.z >= max.z)
                throw new IllegalArgumentException("invalid placed hazard bounds");
            return new AABB(min, max);
        }).toList();
    }

    boolean touches(AABB body) {
        return zones.stream().anyMatch(zone -> intersects(zone, body));
    }

    /** Permit evacuation from an existing overlap. A new or continuing overlap blocks the edge. */
    boolean blocks(AABB body, Vec3 displacement) {
        var end = body.move(displacement);
        var center = body.getCenter();
        for (var zone : zones) {
            if (intersects(zone, end)) return true;
            if (intersects(zone, body)) continue;
            var expanded = zone.inflate(body.getXsize() / 2, body.getYsize() / 2, body.getZsize() / 2);
            if (clips(center, displacement, expanded)) return true;
        }
        return false;
    }

    private static boolean intersects(AABB left, AABB right) {
        return left.minX <= right.maxX && left.maxX >= right.minX
                && left.minY <= right.maxY && left.maxY >= right.minY
                && left.minZ <= right.maxZ && left.maxZ >= right.minZ;
    }

    private static boolean clips(Vec3 start, Vec3 displacement, AABB volume) {
        double enter = 0;
        double leave = 1;
        for (var axis : Direction.Axis.values()) {
            double from = start.get(axis);
            double step = displacement.get(axis);
            double min = volume.min(axis);
            double max = volume.max(axis);
            if (step == 0) {
                if (from < min || from > max) return false;
                continue;
            }
            double a = (min - from) / step;
            double b = (max - from) / step;
            enter = Math.max(enter, Math.min(a, b));
            leave = Math.min(leave, Math.max(a, b));
            if (enter > leave) return false;
        }
        return true;
    }

    static SourceMapHazards configured(ServerLevel level) {
        String root = System.getProperty("capsulearena.battleMapPacks", "");
        if (root.isBlank()) return null;
        try {
            var pack = FolderPack.load(Path.of(root));
            var documents = pack.hostData();
            SourceMapHazards result = null;
            for (var document : documents.values()) {
                if (!document.profile().equals(MapHazardsDocument.PLACEMENT)) continue;
                var placement = MapHazardsDocument.decodePlacement(document);
                if (!level.dimension().location().equals(ResourceLocation.parse(placement.dimension().value()))) continue;
                var source = documents.get(placement.hazards());
                if (result != null || source == null)
                    throw new IllegalArgumentException("unresolved or ambiguous map hazard placement");
                result = new SourceMapHazards(MapHazardsDocument.decode(source), placement);
            }
            return result;
        } catch (IOException failure) {
            throw new IllegalStateException("cannot load configured map hazards", failure);
        }
    }

    private static Vec3 vector(List<Double> point) {
        return new Vec3(point.get(0), point.get(1), point.get(2));
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
}
