package dev.capsulearena.client.hud;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import dev.capsulearena.hud.ArenaBattleHudRenderPlan;
import dev.capsulearena.hud.ArenaMiniMapTerrainPlan;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import org.joml.Matrix4f;

/** Client-owned dynamic terrain texture inside the authenticated CMiniMap carrier. */
final class ArenaMiniMapTerrainTexture implements AutoCloseable {
    private static final int UNLOADED_ABGR = 0xFF101810;
    // A square larger than the viewport's diagonal covers its corners at any yaw.
    private static final int SIZE = 92;
    private static final int DETAIL = ArenaMiniMapTerrainMaterial.PIXELS_PER_BLOCK;
    private static final int RASTER = SIZE * DETAIL;
    private static final int COLORS_PER_BLOCK = ArenaMiniMapTerrainMaterial.COLOR_COUNT;
    private static final int REFRESH_TICKS = 20;
    private static final int MAX_CACHED_CHUNKS = 64;
    private static final int MAX_CACHED_MATERIALS = 512;
    private static final int CHUNK_SAMPLES_PER_TICK = 6;
    private static final int WATER_DEPTH_LIMIT = 8;
    private static final int TRANSPARENT_SURFACE_LIMIT = 16;
    private record Tile(long sourceTick, int[] colors) {}
    private final Long2ObjectLinkedOpenHashMap<Tile> tiles = new Long2ObjectLinkedOpenHashMap<>();
    private final ArenaPilotMapTiles external = new ArenaPilotMapTiles();
    private final LinkedHashMap<BlockState, ArenaMiniMapTerrainMaterial> materials =
            new LinkedHashMap<>(16, 0.75f, true);
    private ClientLevel lastLevel;
    private DynamicTexture texture;
    private ResourceLocation textureLocation;
    private int lastCenterX = Integer.MIN_VALUE;
    private int lastCenterZ = Integer.MIN_VALUE;
    private long lastPollGameTime = Long.MIN_VALUE;
    private long lastUploadGameTime = Long.MIN_VALUE;
    private boolean pendingSamples;
    private boolean externalTileDrawn;

    void render(
            GuiGraphics graphics, ClientLevel level,
            ArenaBattleHudRenderPlan.MiniMapTerrainCommand command) {
        ensureTexture();
        updateIfNeeded(level, command);
        drawRotatedTile(graphics, command);
    }

    private void drawRotatedTile(GuiGraphics graphics, ArenaBattleHudRenderPlan.MiniMapTerrainCommand command) {
        // One rectangular draw. Rotating the sampling coordinates avoids a scissor pass and preserves the cached terrain.
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, textureLocation);
        var quad = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        Matrix4f pose = graphics.pose().last().pose();
        double inverse = Math.toRadians(-ArenaMiniMapTerrainPlan.terrainRotationDegrees(command.pilotYawDegrees()));
        float sin = (float) Math.sin(inverse);
        float cos = (float) Math.cos(inverse);
        float extent = ArenaMiniMapTerrainPlan.SAMPLE_DIAMETER_BLOCKS / (2.0f * SIZE);
        float left = command.destinationX();
        float top = command.destinationY();
        float right = left + command.textureSize();
        float bottom = top + command.textureSize();
        vertex(quad, pose, left, top, -extent, -extent, sin, cos);
        vertex(quad, pose, left, bottom, -extent, extent, sin, cos);
        vertex(quad, pose, right, bottom, extent, extent, sin, cos);
        vertex(quad, pose, right, top, extent, -extent, sin, cos);
        BufferUploader.drawWithShader(quad.buildOrThrow());
    }

    private static void vertex(BufferBuilder quad, Matrix4f pose, float x, float y,
            float mapX, float mapY, float sin, float cos) {
        float center = 0.5f + 0.5f / SIZE;
        quad.addVertex(pose, x, y, 0).setUv(center + mapX * cos - mapY * sin,
                center + mapX * sin + mapY * cos);
    }

    private void ensureTexture() {
        if (texture != null) return;
        texture = new DynamicTexture(RASTER, RASTER, true);
        texture.setFilter(false, false);
        textureLocation = Minecraft.getInstance().getTextureManager().register(
                "capsulearena_cminimap_terrain", texture);
    }

    private void updateIfNeeded(
            ClientLevel level,
            ArenaBattleHudRenderPlan.MiniMapTerrainCommand command) {
        long gameTime = level.getGameTime();
        if (lastLevel != level || gameTime < lastPollGameTime) {
            clearSamples();
            lastLevel = level;
        }
        // A poll does not always lead to a texture upload. Keep the refresh
        // deadline separate from the once-per-tick poll.
        if (gameTime == lastPollGameTime) return;
        lastPollGameTime = gameTime;
        int firstX = command.centerBlockX() - SIZE / 2;
        int firstZ = command.centerBlockZ() - SIZE / 2;
        boolean externalChanged = external.update(level.dimension(), firstX, firstZ, SIZE, gameTime);
        boolean sameCenter = command.centerBlockX() == lastCenterX && command.centerBlockZ() == lastCenterZ;
        if (sameCenter && !pendingSamples && !externalChanged && lastUploadGameTime != Long.MIN_VALUE
                && gameTime - lastUploadGameTime < REFRESH_TICKS) return;

        NativeImage pixels = texture.getPixels();
        if (pixels == null) return;
        if (!external.fullyMapped()) {
            updateRaster(level, pixels, firstX, firstZ, gameTime);
        } else {
            pendingSamples = false;
        }
        externalTileDrawn = false;
        for (var tile : external.tiles()) {
            externalTileDrawn |= applyExternalTile(pixels, tile, firstX, firstZ);
        }
        texture.upload();
        lastCenterX = command.centerBlockX();
        lastCenterZ = command.centerBlockZ();
        lastUploadGameTime = gameTime;
    }

    private static boolean applyExternalTile(NativeImage pixels, ArenaPilotMapTiles.Tile tile, int firstX, int firstZ) {
        var region = tile.region();
        int left = Math.max(0, ((region.minChunkX() << 4) - firstX) * DETAIL);
        int top = Math.max(0, ((region.minChunkZ() << 4) - firstZ) * DETAIL);
        int right = Math.min(RASTER, (((region.maxChunkX() + 1) << 4) - firstX) * DETAIL);
        int bottom = Math.min(RASTER, (((region.maxChunkZ() + 1) << 4) - firstZ) * DETAIL);
        boolean filled = false;
        for (int z = top; z < bottom; z++) {
            for (int x = left; x < right; x++) {
                int color = tile.colorAt(firstX + (x + 0.5) / DETAIL, firstZ + (z + 0.5) / DETAIL);
                if (color >>> 24 >= 128) {
                    pixels.setPixelRGBA(x, z, color | 0xFF000000);
                    filled = true;
                }
            }
        }
        return filled;
    }

    private void updateRaster(ClientLevel level, NativeImage pixels, int firstX, int firstZ, long tick) {
        int minX = firstX >> 4;
        int minZ = firstZ >> 4;
        int maxX = (firstX + SIZE - 1) >> 4;
        int maxZ = (firstZ + SIZE - 1) >> 4;
        int centerX = (firstX + SIZE / 2) >> 4;
        int centerZ = (firstZ + SIZE / 2) >> 4;
        var chunks = new ArrayList<ChunkPos>();
        for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) chunks.add(new ChunkPos(x, z));
        }
        chunks.sort(Comparator.comparingInt(pos -> Math.abs(pos.x - centerX) + Math.abs(pos.z - centerZ)));
        int budget = CHUNK_SAMPLES_PER_TICK;
        pendingSamples = false;
        for (var chunk : chunks) {
            Tile tile = null;
            if (level.hasChunk(chunk.x, chunk.z)) {
                long key = chunk.toLong();
                tile = tiles.getAndMoveToLast(key);
                if (tile == null || tick - tile.sourceTick() >= REFRESH_TICKS) {
                    if (budget > 0) {
                        tile = sampleTile(level, chunk.x, chunk.z, tick);
                        tiles.putAndMoveToLast(key, tile);
                        if (tiles.size() > MAX_CACHED_CHUNKS) tiles.removeFirst();
                        budget--;
                    } else {
                        pendingSamples = true;
                    }
                }
            }
            writeTile(pixels, tile, chunk, firstX, firstZ);
        }
    }

    private static void writeTile(NativeImage pixels, Tile tile, ChunkPos chunk, int firstX, int firstZ) {
        int left = Math.max(firstX, chunk.getMinBlockX());
        int top = Math.max(firstZ, chunk.getMinBlockZ());
        int right = Math.min(firstX + SIZE, chunk.getMaxBlockX() + 1);
        int bottom = Math.min(firstZ + SIZE, chunk.getMaxBlockZ() + 1);
        for (int z = top; z < bottom; z++) {
            for (int x = left; x < right; x++) {
                int offset = ((z & 15) * 16 + (x & 15)) * COLORS_PER_BLOCK;
                for (int i = 0; i < COLORS_PER_BLOCK; i++) {
                    pixels.setPixelRGBA((x - firstX) * DETAIL + i % DETAIL, (z - firstZ) * DETAIL + i / DETAIL,
                            tile == null ? UNLOADED_ABGR : tile.colors()[offset + i]);
                }
            }
        }
    }

    private Tile sampleTile(ClientLevel level, int chunkX, int chunkZ, long tick) {
        int x0 = chunkX << 4;
        int z0 = chunkZ << 4;
        int[][] heights = new int[17][17];
        var position = new BlockPos.MutableBlockPos();
        boolean westLoaded = level.hasChunk(chunkX - 1, chunkZ);
        boolean northLoaded = level.hasChunk(chunkX, chunkZ - 1);
        for (int z = 1; z < 17; z++) {
            for (int x = 1; x < 17; x++) {
                heights[z][x] = surface(level, position, x0 + x - 1, z0 + z - 1);
            }
            heights[z][0] = westLoaded ? surface(level, position, x0 - 1, z0 + z - 1) : heights[z][1];
        }
        for (int x = 1; x < 17; x++) {
            heights[0][x] = northLoaded ? surface(level, position, x0 + x - 1, z0 - 1) : heights[1][x];
        }

        int[] colors = new int[256 * COLORS_PER_BLOCK];
        for (int z = 1; z < 17; z++) {
            for (int x = 1; x < 17; x++) {
                int y = heights[z][x];
                position.set(x0 + x - 1, y, z0 + z - 1);
                int offset = ((z - 1) * 16 + x - 1) * COLORS_PER_BLOCK;
                writeSurfaceColors(level, position, y - heights[z - 1][x],
                        y - heights[z][x - 1], colors, offset);
            }
        }
        return new Tile(tick, colors);
    }

    private static int surface(ClientLevel level, BlockPos.MutableBlockPos pos, int x, int z) {
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        int bottom = Math.max(level.getMinBuildHeight(), top - TRANSPARENT_SURFACE_LIMIT);
        for (int y = top; y > bottom; y--) {
            pos.set(x, y, z);
            if (level.getBlockState(pos).getMapColor(level, pos) != MapColor.NONE) return y;
        }
        return Math.min(top, bottom);
    }

    private void writeSurfaceColors(ClientLevel level, BlockPos.MutableBlockPos pos, int riseNorth, int riseWest,
            int[] colors, int offset) {
        BlockState state = level.getBlockState(pos);
        MapColor color = state.getMapColor(level, pos);
        if (color == MapColor.NONE) {
            Arrays.fill(colors, offset, offset + COLORS_PER_BLOCK, UNLOADED_ABGR);
            return;
        }
        if (color == MapColor.WATER && state.getFluidState().is(FluidTags.WATER)) {
            int rgb = BiomeColors.getAverageWaterColor(level, pos);
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            int depth = 1;
            while (depth < WATER_DEPTH_LIMIT && y - depth >= level.getMinBuildHeight()
                    && level.getFluidState(pos.set(x, y - depth, z)).is(FluidTags.WATER)) {
                depth++;
            }
            Arrays.fill(colors, offset, offset + COLORS_PER_BLOCK, ArenaMiniMapTerrainColors.water(rgb, depth));
            return;
        }
        int fallback = color.calculateRGBColor(MapColor.Brightness.HIGH);
        var material = materials.computeIfAbsent(state, ArenaMiniMapTerrainMaterial::sample);
        if (materials.size() > MAX_CACHED_MATERIALS) materials.pollFirstEntry();
        int tint = material.tintIndex() < 0 ? -1
                : Minecraft.getInstance().getBlockColors().getColor(state, level, pos, material.tintIndex());
        for (int i = 0; i < COLORS_PER_BLOCK; i++) {
            int base = material.colors()[i];
            if (base == 0) base = fallback;
            else if (tint != -1) base = ArenaMiniMapTerrainColors.tint(base, tint);
            colors[offset + i] = ArenaMiniMapTerrainColors.terrain(base, riseNorth, riseWest);
        }
    }

    @Override
    public void close() {
        if (!hasResources()) return;
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(textureLocation);
            texture = null;
            textureLocation = null;
        }
        lastLevel = null;
        lastCenterX = Integer.MIN_VALUE;
        lastCenterZ = Integer.MIN_VALUE;
        clearSamples();
    }

    boolean hasResources() {
        return texture != null || !tiles.isEmpty() || !materials.isEmpty() || external.hasResources();
    }

    boolean displaysExternalTile() {
        return externalTileDrawn;
    }

    int externalTileCount() {
        return external.tiles().size();
    }

    void clearSamples() {
        tiles.clear();
        materials.clear();
        external.close();
        lastPollGameTime = Long.MIN_VALUE;
        lastUploadGameTime = Long.MIN_VALUE;
        pendingSamples = false;
        externalTileDrawn = false;
    }
}
