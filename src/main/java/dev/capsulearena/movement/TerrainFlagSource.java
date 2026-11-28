package dev.capsulearena.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * Code-defined source terrain flags, for rules the tags and {@link TerrainRegion}s cannot
 * express. Register one with {@link SourceTerrainFlags#registerSource}; it runs on both the
 * client and the server, so it must answer from world state both sides see.
 */
@FunctionalInterface
public interface TerrainFlagSource {
    /** The flag bits (SourceTerrainFlags constants) this source adds at a position. */
    int flags(Level level, BlockPos position);
}
