package dev.capsulearena.client.hud;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import dev.capsulearena.hud.ArenaBattleHudRenderPlan;
import dev.capsulearena.hud.ArenaMiniMapTerrainPlan;

/** Client-owned dynamic terrain texture inside the authenticated CMiniMap carrier. */
final class ArenaMiniMapTerrainTexture implements AutoCloseable {
    private static final int UNLOADED_ABGR = 0xFF101810;
    private DynamicTexture texture;
    private ResourceLocation textureLocation;
    private int lastCenterX = Integer.MIN_VALUE;
    private int lastCenterZ = Integer.MIN_VALUE;
    private float lastYaw = Float.NaN;
    private long lastUpdateGameTime = Long.MIN_VALUE;
    private ResourceLocation lastDimension;

    void render(
            GuiGraphics graphics, ClientLevel level,
            ArenaBattleHudRenderPlan.MiniMapTerrainCommand command) {
        ensureTexture();
        updateIfNeeded(level, command);
        graphics.blit(textureLocation,
                command.destinationX(), command.destinationY(),
                command.textureSize(), command.textureSize(),
                0, 0, command.textureSize(), command.textureSize(),
                command.textureSize(), command.textureSize());
    }

    private void ensureTexture() {
        if (texture != null) return;
        texture = new DynamicTexture(
                ArenaMiniMapTerrainPlan.TEXTURE_SIZE,
                ArenaMiniMapTerrainPlan.TEXTURE_SIZE, true);
        textureLocation = Minecraft.getInstance().getTextureManager().register(
                "capsulearena_cminimap_terrain", texture);
    }

    private void updateIfNeeded(
            ClientLevel level,
            ArenaBattleHudRenderPlan.MiniMapTerrainCommand command) {
        ResourceLocation dimension = level.dimension().location();
        long gameTime = level.getGameTime();
        boolean sameTransform = command.centerBlockX() == lastCenterX
                && command.centerBlockZ() == lastCenterZ
                && Float.compare(command.pilotYawDegrees(), lastYaw) == 0
                && dimension.equals(lastDimension);
        if (sameTransform && gameTime - lastUpdateGameTime < 20L) return;

        NativeImage pixels = texture.getPixels();
        if (pixels == null) return;
        BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
        for (int sampleY = 0;
             sampleY < ArenaMiniMapTerrainPlan.SAMPLE_DIAMETER_BLOCKS;
             sampleY++) {
            for (int sampleX = 0;
                 sampleX < ArenaMiniMapTerrainPlan.SAMPLE_DIAMETER_BLOCKS;
                 sampleX++) {
                var sample = ArenaMiniMapTerrainPlan.blockSample(
                        command.centerBlockX(), command.centerBlockZ(),
                        command.pilotYawDegrees(), sampleX, sampleY);
                int color = UNLOADED_ABGR;
                if (level.hasChunk(sample.blockX() >> 4, sample.blockZ() >> 4)) {
                    int surfaceY = level.getHeight(
                            Heightmap.Types.WORLD_SURFACE,
                            sample.blockX(), sample.blockZ()) - 1;
                    position.set(sample.blockX(), surfaceY, sample.blockZ());
                    MapColor mapColor = level.getBlockState(position)
                            .getMapColor(level, position);
                    if (mapColor != MapColor.NONE) {
                        color = mapColor.calculateRGBColor(
                                MapColor.Brightness.NORMAL);
                    }
                }
                int pixelX = sampleX * ArenaMiniMapTerrainPlan.PIXELS_PER_BLOCK;
                int pixelY = sampleY * ArenaMiniMapTerrainPlan.PIXELS_PER_BLOCK;
                for (int dy = 0; dy < ArenaMiniMapTerrainPlan.PIXELS_PER_BLOCK; dy++) {
                    for (int dx = 0; dx < ArenaMiniMapTerrainPlan.PIXELS_PER_BLOCK; dx++) {
                        pixels.setPixelRGBA(pixelX + dx, pixelY + dy, color);
                    }
                }
            }
        }
        texture.upload();
        lastCenterX = command.centerBlockX();
        lastCenterZ = command.centerBlockZ();
        lastYaw = command.pilotYawDegrees();
        lastDimension = dimension;
        lastUpdateGameTime = gameTime;
    }

    @Override
    public void close() {
        if (texture != null) {
            texture.close();
            texture = null;
            textureLocation = null;
        }
        lastDimension = null;
        lastCenterX = Integer.MIN_VALUE;
        lastCenterZ = Integer.MIN_VALUE;
        lastYaw = Float.NaN;
        lastUpdateGameTime = Long.MIN_VALUE;
    }
}
