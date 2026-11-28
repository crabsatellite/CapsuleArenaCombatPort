package dev.capsulearena.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ArenaMiniMapTerrainPlanTest {
    @Test
    void sourceCarrierUsesExplicitSixtyFourBlockMinecraftAdapter() {
        assertEquals(256, ArenaMiniMapTerrainPlan.TEXTURE_SIZE);
        assertEquals(64, ArenaMiniMapTerrainPlan.SAMPLE_DIAMETER_BLOCKS);
        assertEquals(4, ArenaMiniMapTerrainPlan.PIXELS_PER_BLOCK);
        assertEquals(744, ArenaMiniMapTerrainPlan.DESTINATION_X);
        assertEquals(36, ArenaMiniMapTerrainPlan.DESTINATION_Y);
    }

    @Test
    void zeroYawKeepsMinecraftPositiveZAtTheTopOfTheMap() {
        var center = ArenaMiniMapTerrainPlan.blockSample(100, 200, 0.0f, 32, 31);
        var ahead = ArenaMiniMapTerrainPlan.blockSample(100, 200, 0.0f, 32, 30);
        var right = ArenaMiniMapTerrainPlan.blockSample(100, 200, 0.0f, 33, 31);
        assertEquals(new ArenaMiniMapTerrainPlan.BlockSample(100, 200), center);
        assertTrue(ahead.blockZ() > center.blockZ());
        assertTrue(right.blockX() > center.blockX());
    }

    @Test
    void yawBucketingMakesTerrainRefreshDeterministic() {
        assertEquals(0.0f, ArenaMiniMapTerrainPlan.bucketYaw(2.49f));
        assertEquals(5.0f, ArenaMiniMapTerrainPlan.bucketYaw(2.51f));
        assertEquals(-90.0f, ArenaMiniMapTerrainPlan.bucketYaw(-91.0f));
    }

    @Test
    void sampleOutsideSourceGridFailsClosed() {
        assertThrows(IllegalArgumentException.class,
                () -> ArenaMiniMapTerrainPlan.blockSample(0, 0, 0.0f, 64, 0));
    }
}
