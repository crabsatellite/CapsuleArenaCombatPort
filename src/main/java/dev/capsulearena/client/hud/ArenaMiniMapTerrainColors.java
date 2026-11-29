package dev.capsulearena.client.hud;

/** NativeImage colors for terrain light and water depth. */
final class ArenaMiniMapTerrainColors {
    private ArenaMiniMapTerrainColors() {}

    static int fromRgb(int rgb) {
        return 0xFF000000 | (rgb & 0xFF) << 16 | (rgb & 0xFF00) | (rgb >>> 16 & 0xFF);
    }

    static int terrain(int abgr, int riseFromNorth, int riseFromWest) {
        int slope = Math.clamp(2 * riseFromNorth + riseFromWest, -9, 9);
        return shade(abgr, 224 + slope * 7);
    }

    static int water(int rgb, int depth) {
        return shade(fromRgb(rgb), 270 - Math.clamp(depth, 1, 8) * 11);
    }

    static int tint(int abgr, int rgb) {
        int red = (abgr & 0xFF) * (rgb >>> 16 & 0xFF) / 255;
        int green = (abgr >>> 8 & 0xFF) * (rgb >>> 8 & 0xFF) / 255;
        int blue = (abgr >>> 16 & 0xFF) * (rgb & 0xFF) / 255;
        return 0xFF000000 | blue << 16 | green << 8 | red;
    }

    private static int shade(int abgr, int light) {
        int red = Math.min(255, (abgr & 0xFF) * light / 256);
        int green = Math.min(255, (abgr >>> 8 & 0xFF) * light / 256);
        int blue = Math.min(255, (abgr >>> 16 & 0xFF) * light / 256);
        return 0xFF000000 | blue << 16 | green << 8 | red;
    }
}
