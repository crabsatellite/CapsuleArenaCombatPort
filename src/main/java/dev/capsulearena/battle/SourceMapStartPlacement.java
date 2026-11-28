package dev.capsulearena.battle;

import dev.combatcontent.protocol.MapStartPlacementDocument;
import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.MapStartPosesDocument;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Operator-selected placement of imported poses into one Minecraft dimension. */
public record SourceMapStartPlacement(MapStartPosesDocument poses, Vec3 origin, double unitsPerBlock) {
    public record Destination(Vec3 position, float yaw, float pitch) {}

    public SourceMapStartPlacement {
        Objects.requireNonNull(poses);
        Objects.requireNonNull(origin);
        if (!finite(origin) || !Double.isFinite(unitsPerBlock) || unitsPerBlock <= 0)
            throw new IllegalArgumentException("invalid map start placement");
        for (var row : poses.slots()) {
            var coords = row.position();
            if (!finite(origin.add(coords.get(0) / unitsPerBlock, coords.get(1) / unitsPerBlock,
                    coords.get(2) / unitsPerBlock))) throw new IllegalArgumentException("invalid placed map start");
        }
    }

    public Destination destination(int slot) {
        var row = poses.slots().get(slot);
        var point = row.position();
        var facing = row.direction();
        var position = origin.add(point.get(0) / unitsPerBlock, point.get(1) / unitsPerBlock, point.get(2) / unitsPerBlock);
        float yaw = (float) Math.toDegrees(Math.atan2(-facing.get(0), facing.get(2)));
        float pitch = (float) -Math.toDegrees(Math.atan2(facing.get(1), Math.hypot(facing.get(0), facing.get(2))));
        return new Destination(position, yaw, pitch);
    }

    public static SourceMapStartPlacement configured(ServerLevel level) {
        String packRoot = System.getProperty("capsulearena.battleMapPacks", "");
        if (packRoot.isBlank()) return null;
        try {
            var pack = FolderPack.load(Path.of(packRoot));
            SourceMapStartPlacement result = null;
            for (var entry : pack.hostData().values()) {
                if (!entry.profile().equals(MapStartPlacementDocument.PROFILE)) continue;
                var row = MapStartPlacementDocument.decode(entry);
                if (!level.dimension().location().equals(ResourceLocation.parse(row.dimension().value()))) continue;
                var source = pack.hostData().get(row.poses());
                if (result != null || source == null)
                    throw new IllegalArgumentException("ambiguous or missing map placement");
                var coords = row.origin();
                result = new SourceMapStartPlacement(MapStartPosesDocument.decode(source),
                        new Vec3(coords.get(0), coords.get(1), coords.get(2)), row.unitsPerBlock());
            }
            return result;
        } catch (IOException failure) {
            throw new IllegalStateException("cannot load configured battle map pack", failure);
        }
    }

    private static boolean finite(Vec3 value) {
        return Double.isFinite(value.x) && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
}
