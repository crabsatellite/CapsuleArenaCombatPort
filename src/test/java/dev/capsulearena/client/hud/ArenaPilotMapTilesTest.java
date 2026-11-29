package dev.capsulearena.client.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArenaPilotMapTilesTest {
    @Test
    void chunkBoundsCoverTheCompleteRasterAcrossZero() {
        var bounds = ArenaPilotMapTiles.Region.forRaster(-11, -18, 92);
        assertEquals(-1, bounds.minChunkX());
        assertEquals(-2, bounds.minChunkZ());
        assertEquals(5, bounds.maxChunkX());
        assertEquals(4, bounds.maxChunkZ());
        assertEquals(java.util.List.of(
                new ArenaPilotMapTiles.Region(-1, -2, -1, -1),
                new ArenaPilotMapTiles.Region(0, -2, 5, -1),
                new ArenaPilotMapTiles.Region(-1, 0, -1, 4),
                new ArenaPilotMapTiles.Region(0, 0, 5, 4)), bounds.splitAt(32));
    }

    @Test
    void northUpTilesUseTheRequestedWorldBoundsAndPreserveTransparency() {
        var bounds = new ArenaPilotMapTiles.Region(-2, 1, -1, 1);
        var tile = new ArenaPilotMapTiles.Tile(bounds, 2, 2,
                new int[]{0xFF001122, 0xFF003344, 0, 0xFF005566}, false);
        assertEquals(0xFF001122, tile.colorAt(-31.5, 16.5));
        assertEquals(0xFF003344, tile.colorAt(-0.5, 16.5));
        assertEquals(0, tile.colorAt(-31.5, 30.5));
        assertEquals(0xFF005566, tile.colorAt(-0.5, 30.5));
        assertEquals(0, tile.colorAt(0.0, 30.5));
    }

    @Test
    void aligningTheRequestDoesNotChangeItsSouthEastLimit() {
        var requested = new ArenaPilotMapTiles.Region(-3, 34, -1, 39);
        assertEquals(new ArenaPilotMapTiles.Region(-32, 32, -1, 39), requested.alignedStart(32));
    }
}
