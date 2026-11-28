package dev.capsulearena.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;

/**
 * Minecraft adapter for the original water volumes and their depth classifier.
 *
 * <p>The original loads water volumes from the map's object file. Every unit update, the
 * contact pass keeps a volume whose box overlaps the unit and whose top is at or above the unit
 * position, and measures {@code depth = |surface - terrainHeight(x, z)|}: below the table's deep
 * water depth the unit is in shallow water, otherwise in deep water.</p>
 *
 * <p>Minecraft has no water objects, so water is declared through the fluid tag
 * {@code <namespace>:environment_water} (all water by default). A volume is a column of
 * those fluid cells overlapping the unit's box; its surface is the top of the column, and
 * the terrain height is the collision top of the first solid block below the surface at the
 * unit position.</p>
 */
public final class SourceWaterVolumes {
    public static final int NONE = 0;
    public static final int SHALLOW = 1;
    public static final int DEEP = 2;
    public static final TagKey<Fluid> WATER = TagKey.create(Registries.FLUID,
            ResourceLocation.fromNamespaceAndPath(dev.capsulearena.CapsuleArena.MODID, "environment_water"));

    /** A unit's water: whether a volume holds it, how deep the volume is there, and its surface. */
    public record Sample(boolean inside, int depthState, double surfaceY) {
        public static final Sample DRY = new Sample(false, NONE, Double.NaN);
    }

    private SourceWaterVolumes() {}

    /** The water a unit with this box stands in; {@code deepDepthRaw} is in source units. */
    public static Sample sample(Level level, AABB box, double deepDepthRaw) {
        if (level == null || box == null) return Sample.DRY;
        int minX = Mth.floor(box.minX), maxX = Mth.ceil(box.maxX) - 1;
        int minY = Mth.floor(box.minY), maxY = Mth.ceil(box.maxY) - 1;
        int minZ = Mth.floor(box.minZ), maxZ = Mth.ceil(box.maxZ) - 1;
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
        BlockPos highest = null;
        for (int y = maxY; y >= minY && highest == null; y--) {
            for (int x = minX; x <= maxX && highest == null; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    cell.set(x, y, z);
                    FluidState fluid = level.getFluidState(cell);
                    // The volume's top must be at or above the unit position.
                    if (!fluid.is(WATER) || y + fluid.getHeight(level, cell) < box.minY) continue;
                    highest = cell.immutable();
                    break;
                }
            }
        }
        if (highest == null) return Sample.DRY;
        double surface = surface(level, highest);
        double depth = Math.abs(surface - terrainHeight(level, box.getCenter().x, surface, box.getCenter().z))
                * ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        return new Sample(true, depth < deepDepthRaw ? SHALLOW : DEEP, surface);
    }

    /** The top of the water column that holds this cell. */
    static double surface(Level level, BlockPos water) {
        BlockPos.MutableBlockPos cell = water.mutable();
        while (cell.getY() + 1 < level.getMaxBuildHeight()
                && level.getFluidState(cell.above()).is(WATER)) cell.move(0, 1, 0);
        return cell.getY() + level.getFluidState(cell).getHeight(level, cell);
    }

    /** The collision top of the first solid block at or below {@code from} in this column. */
    static double terrainHeight(Level level, double x, double from, double z) {
        BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos(Mth.floor(x), Mth.floor(from), Mth.floor(z));
        while (cell.getY() >= level.getMinBuildHeight()) {
            var shape = level.getBlockState(cell).getCollisionShape(level, cell);
            if (!shape.isEmpty()) return cell.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
            cell.move(0, -1, 0);
        }
        return level.getMinBuildHeight();
    }
}
