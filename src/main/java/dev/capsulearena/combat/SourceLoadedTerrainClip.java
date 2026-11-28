package dev.capsulearena.combat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** Minecraft scene adapter: query existing terrain, never load/generate chunks
 * during an original scene ray. Level.getBlockState synchronously asks for FULL
 * chunks; a768-block camera pick otherwise stalls an attack and loads hundreds
 * of unrelated chunks. Keep vanilla traversal, collider/interaction shapes,
 * fluids, distances and endpoints. Unavailable terrain is not an invented
 * collider; entities and projectiles retain their separate admission/lifecycle.
 * This does not claim native triangle or unloaded-world collision parity. */
public final class SourceLoadedTerrainClip {
    private SourceLoadedTerrainClip() {}

    public static BlockHitResult clip(Level level, ClipContext context) {
        if (!(level instanceof ServerLevel server)) return level.clip(context);
        if (!server.getServer().isSameThread())
            throw new IllegalStateException("combat terrain query requires its server thread");
        return new LoadedView(server).clip(context);
    }

    private static final class LoadedView implements BlockGetter {
        private final ServerLevel level;
        private int lastX=Integer.MIN_VALUE,lastZ=Integer.MIN_VALUE;
        private LevelChunk lastChunk;
        private LoadedView(ServerLevel level) { this.level=level; }
        @Nullable private LevelChunk chunk(BlockPos position) {
            int x=SectionPos.blockToSectionCoord(position.getX());
            int z=SectionPos.blockToSectionCoord(position.getZ());
            if(x!=lastX||z!=lastZ) {
                lastX=x;lastZ=z;
                lastChunk=level.getChunkSource().getChunkNow(x,z);
            }
            return lastChunk;
        }
        @Override public BlockState getBlockState(BlockPos position) {
            if(level.isOutsideBuildHeight(position))return Blocks.VOID_AIR.defaultBlockState();
            var chunk=chunk(position);
            return chunk==null?Blocks.AIR.defaultBlockState():chunk.getBlockState(position);
        }
        @Override public FluidState getFluidState(BlockPos position) {
            if(level.isOutsideBuildHeight(position))return Fluids.EMPTY.defaultFluidState();
            var chunk=chunk(position);
            return chunk==null?Fluids.EMPTY.defaultFluidState():chunk.getFluidState(position);
        }
        @Override @Nullable public BlockEntity getBlockEntity(BlockPos position) {
            if(level.isOutsideBuildHeight(position))return null;
            var chunk=chunk(position);
            // Match Level.getBlockEntity's creation policy, but only within
            // this already available chunk. Never request another FULL chunk.
            return chunk==null?null:chunk.getBlockEntity(position,LevelChunk.EntityCreationType.IMMEDIATE);
        }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }
}
