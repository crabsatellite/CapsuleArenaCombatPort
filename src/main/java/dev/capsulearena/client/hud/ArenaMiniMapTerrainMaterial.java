package dev.capsulearena.client.hud;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import java.util.Arrays;

/** Small palette sampled from the active resource pack's upward-facing block sprite. */
record ArenaMiniMapTerrainMaterial(int[] colors, int tintIndex) {
    static final int PIXELS_PER_BLOCK = 2;
    static final int COLOR_COUNT = PIXELS_PER_BLOCK * PIXELS_PER_BLOCK;
    private static final int GRID_LIMIT = 8;
    private static final ArenaMiniMapTerrainMaterial FALLBACK = new ArenaMiniMapTerrainMaterial(new int[COLOR_COUNT], -1);

    static ArenaMiniMapTerrainMaterial sample(BlockState state) {
        var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        var random = RandomSource.create(0);
        var quads = model.getQuads(state, Direction.UP, random);
        var face = quads.isEmpty()
                ? model.getQuads(state, null, random).stream().filter(quad -> quad.getDirection() == Direction.UP)
                        .findFirst().orElse(null)
                : quads.getFirst();
        return face == null ? FALLBACK : palette(face);
    }

    private static ArenaMiniMapTerrainMaterial palette(BakedQuad face) {
        var sprite = face.getSprite().contents();
        var image = sprite.getOriginalImage();
        int[] colors = new int[COLOR_COUNT];
        if (face.isTinted()) {
            // A single material color avoids repeating high-frequency noise across large foliage and grass areas.
            Arrays.fill(colors, average(image, 0, 0, sprite.width(), sprite.height()));
            return new ArenaMiniMapTerrainMaterial(colors, face.getTintIndex());
        }
        for (int z = 0; z < PIXELS_PER_BLOCK; z++) {
            for (int x = 0; x < PIXELS_PER_BLOCK; x++) {
                int left = x * sprite.width() / PIXELS_PER_BLOCK;
                int top = z * sprite.height() / PIXELS_PER_BLOCK;
                int right = (x + 1) * sprite.width() / PIXELS_PER_BLOCK;
                int bottom = (z + 1) * sprite.height() / PIXELS_PER_BLOCK;
                colors[z * PIXELS_PER_BLOCK + x] = average(image, left, top, right, bottom);
            }
        }
        return new ArenaMiniMapTerrainMaterial(colors, -1);
    }

    private static int average(NativeImage image, int left, int top, int right, int bottom) {
        int width = Math.max(1, right - left);
        int height = Math.max(1, bottom - top);
        int sampleX = Math.min(width, GRID_LIMIT);
        int sampleY = Math.min(height, GRID_LIMIT);
        int alpha = 0;
        int red = 0;
        int green = 0;
        int blue = 0;
        for (int z = 0; z < sampleY; z++) {
            for (int x = 0; x < sampleX; x++) {
                int pixel = image.getPixelRGBA(left + (2 * x + 1) * width / (2 * sampleX),
                        top + (2 * z + 1) * height / (2 * sampleY));
                int opacity = pixel >>> 24;
                alpha += opacity;
                red += opacity * (pixel & 0xFF);
                green += opacity * (pixel >>> 8 & 0xFF);
                blue += opacity * (pixel >>> 16 & 0xFF);
            }
        }
        if (alpha < sampleX * sampleY * 64) return 0;
        return 0xFF000000 | (blue / alpha) << 16 | (green / alpha) << 8 | (red / alpha);
    }
}
