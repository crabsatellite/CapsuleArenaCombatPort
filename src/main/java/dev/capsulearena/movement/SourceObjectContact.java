package dev.capsulearena.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;

/**
 * Unit +0xD8C, contact with a scene object. The original keeps terrain (the TRN height grid)
 * apart from scene objects (meshes): its contact pass 0x6D0670 sets +0xD8C when the unit lands
 * within 10 units of an object's top or a 40-unit downward probe (0xBF97D0) hits object
 * geometry. Minecraft has no such split, so a map declares its objects: blocks in the tag
 * {@code <namespace>:scene_object_terrain} are objects and every other block is terrain.
 * With 40 source units to a block, contact is an object block within one block below the
 * unit's feet.
 */
public final class SourceObjectContact {
    public static final double PROBE_BLOCKS = 1.0;

    private SourceObjectContact() {}

    /** Whether the block at a position is a declared scene object. */
    public static boolean isObjectBlock(Level level, BlockPos position) {
        return level.getBlockState(position).is(Tags.OBJECT_BLOCKS);
    }

    public static boolean at(Level level, AABB unitBox) {
        if (level == null || unitBox == null) return false;
        var tag = Tags.OBJECT_BLOCKS;
        int minX = Mth.floor(unitBox.minX), maxX = Mth.floor(unitBox.maxX - 1.0E-7);
        int minZ = Mth.floor(unitBox.minZ), maxZ = Mth.floor(unitBox.maxZ - 1.0E-7);
        int minY = Mth.floor(unitBox.minY - PROBE_BLOCKS), maxY = Mth.floor(unitBox.minY);
        var cursor = new BlockPos.MutableBlockPos();
        for (int x = minX; x <= maxX; x++)
            for (int z = minZ; z <= maxZ; z++)
                for (int y = minY; y <= maxY; y++) {
                    cursor.set(x, y, z);
                    var state = level.getBlockState(cursor);
                    if (state.is(tag) && !state.getCollisionShape(level, cursor).isEmpty()) return true;
                }
        return false;
    }

    /** Defers the registry key until the adapter is sampled, as SourceTerrainFlags does. */
    private static final class Tags {
        private static final TagKey<Block> OBJECT_BLOCKS = TagKey.create(Registries.BLOCK,
                ResourceLocation.fromNamespaceAndPath(dev.capsulearena.CapsuleArena.MODID, "scene_object_terrain"));

        private Tags() {}
    }
}
