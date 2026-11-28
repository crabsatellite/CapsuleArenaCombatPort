package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class SourceTerrainCoastTest {
    @Test void groundedUnitsWithDashTypeZeroReadTheCellsLowByte() {
        assertEquals(FrictionModel.TerrainType.ICE, SourceTerrainCoast.type(0x0004, true, 0));
        assertEquals(FrictionModel.TerrainType.SOURCE_LOW_BYTE_80, SourceTerrainCoast.type(0x0084, true, 0));
        assertEquals(FrictionModel.TerrainType.NORMAL, SourceTerrainCoast.type(0x0500, true, 0));
        assertEquals(FrictionModel.TerrainType.NORMAL, SourceTerrainCoast.type(0, true, 0));
    }

    @Test void airborneUnitsAndDashTypeOneKeepTheNormalCoast() {
        assertEquals(FrictionModel.TerrainType.NORMAL, SourceTerrainCoast.type(0x0004, false, 0));
        assertEquals(FrictionModel.TerrainType.NORMAL, SourceTerrainCoast.type(0x0004, true, 1));
    }
}
