package dev.capsulearena.client.hud;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import dev.capsulearena.hud.ArenaBattleHudRenderPlan;
import dev.capsulearena.hud.ArenaMiniMapTerrainPlan;

/** Client-owned dynamic terrain texture inside the authenticated CMiniMap carrier. */
final class ArenaMiniMapTerrainTexture implements AutoCloseable {
    private static final int UNLOADED_ABGR = 0xFF101810;
    private static final int SIZE = ArenaMiniMapTerrainPlan.SAMPLE_DIAMETER_BLOCKS;
    private static final int REFRESH_TICKS = 20;
    private static final int MAX_CACHED_CHUNKS = 64;
    private record Tile(long sourceTick, int[] colors) {}
    private final Long2ObjectLinkedOpenHashMap<Tile> tiles = new Long2ObjectLinkedOpenHashMap<>();
    private ClientLevel lastLevel;
    private DynamicTexture texture;
    private ResourceLocation textureLocation;
    private int lastCenterX = Integer.MIN_VALUE;
    private int lastCenterZ = Integer.MIN_VALUE;
    private float lastYaw = Float.NaN;
    private long lastUpdateGameTime = Long.MIN_VALUE;

    void render(
            GuiGraphics graphics, ClientLevel level,
            ArenaBattleHudRenderPlan.MiniMapTerrainCommand command) {
        ensureTexture();
        updateIfNeeded(level, command);
        graphics.blit(textureLocation,
                command.destinationX(), command.destinationY(),
                command.textureSize(), command.textureSize(),
                0, 0, SIZE, SIZE, SIZE, SIZE);
    }

    private void ensureTexture() {
        if (texture != null) return;
        texture = new DynamicTexture(SIZE, SIZE, true);
        texture.setFilter(true, false);
        textureLocation = Minecraft.getInstance().getTextureManager().register(
                "capsulearena_cminimap_terrain", texture);
    }

    private void updateIfNeeded(
            ClientLevel level,
            ArenaBattleHudRenderPlan.MiniMapTerrainCommand command) {
        long gameTime = level.getGameTime();
        if (lastLevel != level || gameTime < lastUpdateGameTime) {
            tiles.clear();
            lastLevel = level;
            lastUpdateGameTime = Long.MIN_VALUE;
        }
        boolean sameTransform = command.centerBlockX() == lastCenterX
                && command.centerBlockZ() == lastCenterZ
                && Float.compare(command.pilotYawDegrees(), lastYaw) == 0;
        if (sameTransform && lastUpdateGameTime != Long.MIN_VALUE
                && gameTime - lastUpdateGameTime < REFRESH_TICKS) return;

        NativeImage pixels = texture.getPixels();
        if (pixels == null) return;
        var projection = ArenaMiniMapTerrainPlan.projection(
                command.centerBlockX(), command.centerBlockZ(), command.pilotYawDegrees());
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                var sample = projection.sample(x, y);
                pixels.setPixelRGBA(x, y, colorAt(level, sample.blockX(), sample.blockZ(), gameTime));
            }
        }
        texture.upload();
        lastCenterX = command.centerBlockX();
        lastCenterZ = command.centerBlockZ();
        lastYaw = command.pilotYawDegrees();
        lastUpdateGameTime = gameTime;
    }

    private int colorAt(ClientLevel level, int x, int z, long tick) {
        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        if (!level.hasChunk(chunkX, chunkZ)) return UNLOADED_ABGR;
        long key = ChunkPos.asLong(chunkX, chunkZ);
        Tile tile = tiles.getAndMoveToLast(key);
        if (tile == null || tick - tile.sourceTick() >= REFRESH_TICKS) {
            tile = sampleTile(level, chunkX, chunkZ, tick);
            tiles.putAndMoveToLast(key, tile);
            if (tiles.size() > MAX_CACHED_CHUNKS) tiles.removeFirst();
        }
        return tile.colors()[(z & 15) * 16 + (x & 15)];
    }

    private static Tile sampleTile(ClientLevel level, int chunkX, int chunkZ, long tick) {
        int x0 = chunkX << 4;
        int z0 = chunkZ << 4;
        int[][] heights = new int[17][17];
        boolean westLoaded = level.hasChunk(chunkX - 1, chunkZ);
        boolean northLoaded = level.hasChunk(chunkX, chunkZ - 1);
        for (int z = 1; z < 17; z++) {
            for (int x = 1; x < 17; x++) {
                heights[z][x] = surface(level, x0 + x - 1, z0 + z - 1);
            }
            heights[z][0] = westLoaded ? surface(level, x0 - 1, z0 + z - 1) : heights[z][1];
        }
        for (int x = 1; x < 17; x++) {
            heights[0][x] = northLoaded ? surface(level, x0 + x - 1, z0 - 1) : heights[1][x];
        }

        int[] colors = new int[256];
        BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
        for (int z = 1; z < 17; z++) {
            for (int x = 1; x < 17; x++) {
                int y = heights[z][x];
                position.set(x0 + x - 1, y, z0 + z - 1);
                MapColor color = level.getBlockState(position).getMapColor(level, position);
                int slope = 2 * y - heights[z - 1][x] - heights[z][x - 1];
                MapColor.Brightness light = slope > 0 ? MapColor.Brightness.HIGH
                        : slope < 0 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                colors[(z - 1) * 16 + x - 1] = color == MapColor.NONE
                        ? UNLOADED_ABGR : color.calculateRGBColor(light);
            }
        }
        return new Tile(tick, colors);
    }

    private static int surface(ClientLevel level, int x, int z) {
        return level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
    }

    @Override
    public void close() {
        if (texture != null) {
            texture.close();
            texture = null;
            textureLocation = null;
        }
        lastLevel = null;
        tiles.clear();
        lastCenterX = Integer.MIN_VALUE;
        lastCenterZ = Integer.MIN_VALUE;
        lastYaw = Float.NaN;
        lastUpdateGameTime = Long.MIN_VALUE;
    }
}
