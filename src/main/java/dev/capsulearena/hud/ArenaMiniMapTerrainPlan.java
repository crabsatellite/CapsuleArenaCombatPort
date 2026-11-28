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
    public static final float YAW_BUCKET_DEGREES = 5.0f;

    private ArenaMiniMapTerrainPlan() {}

    public static float bucketYaw(float yawDegrees) {
        return Math.round(yawDegrees / YAW_BUCKET_DEGREES)
                * YAW_BUCKET_DEGREES;
    }

    /** Maps a source-map sample cell to the nearest Minecraft surface column. */
    public static BlockSample blockSample(
            int centerBlockX, int centerBlockZ, float pilotYawDegrees,
            int sampleX, int sampleY) {
        if (sampleX < 0 || sampleX >= SAMPLE_DIAMETER_BLOCKS
                || sampleY < 0 || sampleY >= SAMPLE_DIAMETER_BLOCKS) {
            throw new IllegalArgumentException(
                    "sample outside CMiniMap grid: " + sampleX + "," + sampleY);
        }
        double yaw = Math.toRadians(bucketYaw(pilotYawDegrees));
        double right = sampleX - SAMPLE_DIAMETER_BLOCKS / 2.0 + 0.5;
        double forward = SAMPLE_DIAMETER_BLOCKS / 2.0 - sampleY - 0.5;
        double worldX = centerBlockX
                + right * Math.cos(yaw) - forward * Math.sin(yaw);
        double worldZ = centerBlockZ
                + right * Math.sin(yaw) + forward * Math.cos(yaw);
        return new BlockSample((int) Math.floor(worldX), (int) Math.floor(worldZ));
    }

    public record BlockSample(int blockX, int blockZ) {}
}
