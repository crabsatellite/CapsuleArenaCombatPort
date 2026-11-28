package dev.capsulearena.battle;

import dev.capsulearena.entity.UnitEntity;
import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.MapSpaceDocument;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** World placement of a flat authored space floor and its position-dependent movement flags. */
public final class SourceMapSpace {
    private final MapSpaceDocument data;
    private final Vec3 origin;
    private final double unitsPerBlock, floorY;

    public SourceMapSpace(MapSpaceDocument data, MapSpaceDocument.Placement placement) {
        if (!data.id().equals(placement.space())) throw new IllegalArgumentException("wrong space map data");
        this.data = data;
        origin = new Vec3(placement.origin().get(0), placement.origin().get(1), placement.origin().get(2));
        unitsPerBlock = placement.unitsPerBlock();
        floorY = origin.y + data.floorY() / unitsPerBlock;
        if (!Double.isFinite(floorY)
                || !ordered(origin.x,data.terrainHalfX()/unitsPerBlock)
                || !ordered(origin.z,data.terrainHalfZ()/unitsPerBlock)
                || !ordered(origin.x,data.playHalfX()/unitsPerBlock)
                || !ordered(origin.z,data.playHalfZ()/unitsPerBlock))
            throw new IllegalArgumentException("invalid placed space map bounds");
    }

    private static boolean ordered(double center,double halfExtent) {
        double min=center-halfExtent,max=center+halfExtent;
        return Double.isFinite(min) && Double.isFinite(max) && min<center && center<max;
    }

    public int terrainFlags(Vec3 world) {
        return data.flagsAt((float)((world.x-origin.x)*unitsPerBlock),
                (float)((world.z-origin.z)*unitsPerBlock));
    }

    boolean insidePlay(Vec3 position) {
        return inside(position, data.playHalfX(), data.playHalfZ());
    }

    boolean reachesFloor(UnitEntity actor) {
        return actor.getBoundingBox().minY <= floorY
                && inside(actor.position(), data.terrainHalfX(), data.terrainHalfZ());
    }

    private boolean inside(Vec3 p, double halfX, double halfZ) {
        double x = (p.x-origin.x)*unitsPerBlock, z = (p.z-origin.z)*unitsPerBlock;
        return x >= -halfX && x < halfX && z >= -halfZ && z < halfZ;
    }

    double stepCell() { return 100 / unitsPerBlock; }

    boolean clearAirEdge(UnitEntity actor, Vec3 from, Vec3 to) {
        if (!insidePlay(from) || !insidePlay(to) || from.y != to.y || from.distanceTo(to) > 1000 / unitsPerBlock)
            return false;
        var body = actor.getBoundingBox().move(from.subtract(actor.position()));
        if (body.minY <= floorY || actor.blocksSourceMapHazard(from,to)) return false;
        Vec3 travel=to.subtract(from);
        var swept=body.expandTowards(travel);
        var level=actor.level();
        if (!level.getWorldBorder().isWithinBounds(swept)
                || !level.hasChunksAt(BlockPos.containing(swept.minX,swept.minY,swept.minZ),
                    BlockPos.containing(swept.maxX,swept.maxY,swept.maxZ))) return false;
        for (var shape : level.getBlockCollisions(actor,swept)) {
            for (AABB box : shape.toAabbs()) {
                var envelope=box.inflate(body.getXsize()/2,body.getYsize()/2,body.getZsize()/2);
                if (box.intersects(body) || box.intersects(body.move(travel))
                        || envelope.clip(body.getCenter(),body.getCenter().add(travel)).isPresent()) return false;
            }
        }
        return true;
    }

    static SourceMapSpace configured(ServerLevel level) {
        String root=System.getProperty("capsulearena.battleMapPacks","");
        if (root.isBlank()) return null;
        try {
            var documents=FolderPack.load(Path.of(root)).hostData();
            SourceMapSpace found=null;
            for (var document:documents.values()) {
                if (!document.profile().equals(MapSpaceDocument.PLACEMENT)) continue;
                var placement=MapSpaceDocument.decodePlacement(document);
                if (!level.dimension().location().equals(ResourceLocation.parse(placement.dimension().value()))) continue;
                var source=documents.get(placement.space());
                if (found!=null || source==null)
                    throw new IllegalArgumentException("unresolved or ambiguous space map placement");
                found=new SourceMapSpace(MapSpaceDocument.decode(source),placement);
            }
            return found;
        } catch (IOException error) {
            throw new IllegalStateException("cannot load configured space map",error);
        }
    }
}
