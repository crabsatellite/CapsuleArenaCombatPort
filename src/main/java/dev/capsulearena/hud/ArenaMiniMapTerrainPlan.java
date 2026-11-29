package dev.capsulearena.hud;

/**
 * Explicit cross-engine adapter from the source CMiniMap 256x256 map carrier
 * to a 64x64-block Minecraft terrain sample centered on the pilot.
 */
public final class ArenaMiniMapTerrainPlan {
    public static final int TEXTURE_SIZE = 256;
    public static final int SAMPLE_DIAMETER_BLOCKS = 64;
    public static final int PIXELS_PER_BLOCK =
            TEXTURE_SIZE / SAMPLE_DIAMETER_BLOCKS;
    public static final int DESTINATION_X = 744;
    public static final int DESTINATION_Y = 36;
    private ArenaMiniMapTerrainPlan() {}

    public static float terrainRotationDegrees(float yawDegrees) {
        return 180.0f - yawDegrees;
    }

    /** Maps a source-map sample cell to the nearest Minecraft surface column. */
    public static BlockSample blockSample(
            int centerBlockX, int centerBlockZ, float pilotYawDegrees,
            int sampleX, int sampleY) {
        return projection(centerBlockX, centerBlockZ, pilotYawDegrees).sample(sampleX, sampleY);
    }

    public static Projection projection(int centerBlockX, int centerBlockZ, float pilotYawDegrees) {
        return new Projection(centerBlockX, centerBlockZ, heading(pilotYawDegrees));
    }

    static Heading heading(float yawDegrees) {
        double yaw = Math.toRadians(yawDegrees);
        return new Heading(Math.sin(yaw), Math.cos(yaw));
    }

    // Minecraft looks along +Z at zero yaw. The pilot's right is then -X.
    record Heading(double sin, double cos) {
        double right(double x, double z) { return -x * cos - z * sin; }
        double forward(double x, double z) { return -x * sin + z * cos; }
        double worldX(double right, double forward) { return -right * cos - forward * sin; }
        double worldZ(double right, double forward) { return -right * sin + forward * cos; }
    }

    public record Projection(int centerBlockX, int centerBlockZ, Heading heading) {
        /** World position in the same local pixel coordinates as the drawn terrain. */
        public MarkerPixel markerPixel(double worldX, double worldZ) {
            double x = worldX - centerBlockX - 0.5;
            double z = worldZ - centerBlockZ - 0.5;
            float center = TEXTURE_SIZE * 0.5f;
            return new MarkerPixel(center + (float) heading.right(x, z) * PIXELS_PER_BLOCK,
                    center - (float) heading.forward(x, z) * PIXELS_PER_BLOCK);
        }

        public BlockSample sample(int sampleX, int sampleY) {
            if (sampleX < 0 || sampleX >= SAMPLE_DIAMETER_BLOCKS
                    || sampleY < 0 || sampleY >= SAMPLE_DIAMETER_BLOCKS) {
                throw new IllegalArgumentException("sample outside CMiniMap grid: " + sampleX + "," + sampleY);
            }
            double right = sampleX - SAMPLE_DIAMETER_BLOCKS / 2.0 + 0.5;
            double forward = SAMPLE_DIAMETER_BLOCKS / 2.0 - sampleY - 0.5;
            double worldX = centerBlockX + 0.5 + heading.worldX(right, forward);
            double worldZ = centerBlockZ + 0.5 + heading.worldZ(right, forward);
            return new BlockSample((int) Math.floor(worldX), (int) Math.floor(worldZ));
        }
    }

    public record MarkerPixel(float x, float y) {}

    public record BlockSample(int blockX, int blockZ) {}
}
