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
    void enemyMarkerUsesTheTerrainCenterScaleAndPilotHeading() {
        for (float yaw : new float[]{0, 90, 180, -90, 45}) {
            var terrain = ArenaMiniMapTerrainPlan.projection(100, -200, yaw);
            assertEquals(new ArenaMiniMapTerrainPlan.MarkerPixel(128, 128), terrain.markerPixel(100.5, -199.5));
            var heading = ArenaMiniMapTerrainPlan.heading(yaw);
            double dx = heading.worldX(0, 5);
            double dz = heading.worldZ(0, 5);
            var enemy = new ArenaBattleHudState.RadarContact(2, dx, dz, yaw, yaw,
                    ArenaRadarProjection.ContactType.ENEMY);
            var pixel = ArenaRadarProjection.projectOnTerrain(enemy, 100.5, -199.5, terrain);
            assertEquals(872, pixel.centerX(), 0.0001);
            assertEquals(144, pixel.centerY(), 0.0001);
            assertTrue(pixel.inside());
        }
    }

    @Test
    void contactsAtTerrainCornersStayOnTheirLocationsUntilTheIconReachesTheFrame() {
        var terrain = ArenaMiniMapTerrainPlan.projection(100, 200, 0);
        var corner = new ArenaBattleHudState.RadarContact(2, -28, 28, 0, 0,
                ArenaRadarProjection.ContactType.ENEMY);
        var pixel = ArenaRadarProjection.projectOnTerrain(corner, 100.5, 200.5, terrain);
        assertEquals(984, pixel.centerX(), 0.0001);
        assertEquals(52, pixel.centerY(), 0.0001);
        assertTrue(pixel.inside());
    }

    @Test
    void sampleOutsideSourceGridFailsClosed() {
        assertThrows(IllegalArgumentException.class,
                () -> ArenaMiniMapTerrainPlan.blockSample(0, 0, 0.0f, 64, 0));
    }
}
