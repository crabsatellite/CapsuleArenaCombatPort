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
        var center = ArenaMiniMapTerrainPlan.blockSample(100, 200, 0.0f, 32, 32);
        var ahead = ArenaMiniMapTerrainPlan.blockSample(100, 200, 0.0f, 32, 31);
        var right = ArenaMiniMapTerrainPlan.blockSample(100, 200, 0.0f, 33, 32);
        assertEquals(new ArenaMiniMapTerrainPlan.BlockSample(100, 200), center);
        assertTrue(ahead.blockZ() > center.blockZ());
        assertTrue(right.blockX() < center.blockX());
    }

    @Test
    void rotatingTerrainMatchesTheRadarAtCardinalAndDiagonalHeadings() {
        for (float yaw : new float[]{0.0f, 45.0f, 90.0f, 180.0f, -90.0f}) {
            double angle = Math.toRadians(ArenaMiniMapTerrainPlan.terrainRotationDegrees(yaw));
            var heading = ArenaMiniMapTerrainPlan.heading(yaw);
            assertEquals(Math.cos(angle), heading.right(1, 0), 1e-6);
            assertEquals(Math.sin(angle), -heading.forward(1, 0), 1e-6);
            assertEquals(-Math.sin(angle), heading.right(0, 1), 1e-6);
            assertEquals(Math.cos(angle), -heading.forward(0, 1), 1e-6);
        }
    }

    @Test
    void sampleOutsideSourceGridFailsClosed() {
        assertThrows(IllegalArgumentException.class,
                () -> ArenaMiniMapTerrainPlan.blockSample(0, 0, 0.0f, 64, 0));
    }
}
