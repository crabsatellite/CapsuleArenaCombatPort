package dev.capsulearena.client.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaMiniMapTerrainColorsTest {
    @Test
    void theWaterSurfaceKeepsItsBiomeColorAndDepthDarkensIt() {
        int rgb = 0x1234A0;
        assertEquals(0xFFA03412, ArenaMiniMapTerrainColors.fromRgb(rgb));
        int shallow = ArenaMiniMapTerrainColors.water(rgb, 1);
        int deep = ArenaMiniMapTerrainColors.water(rgb, 8);
        assertTrue((shallow >>> 16 & 0xFF) > (deep >>> 16 & 0xFF));
        assertEquals(deep, ArenaMiniMapTerrainColors.water(rgb, 64));
    }

    @Test
    void isolatedRidgesHaveDirectionalReliefAndFlatSurfacesKeepTheirHue() {
        int stone = ArenaMiniMapTerrainColors.fromRgb(0x808080);
        int flat = ArenaMiniMapTerrainColors.terrain(stone, 0, 0) & 0xFF;
        assertTrue((ArenaMiniMapTerrainColors.terrain(stone, 2, 0) & 0xFF) > flat);
        assertTrue((ArenaMiniMapTerrainColors.terrain(stone, -2, 0) & 0xFF) < flat);
        assertTrue((ArenaMiniMapTerrainColors.terrain(stone, 2, 0) & 0xFF)
                > (ArenaMiniMapTerrainColors.terrain(stone, 0, 2) & 0xFF));
    }
}
