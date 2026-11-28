package dev.capsulearena.movement;

/**
 * The coast factor Move's updates apply to their velocity: WaitUpdate 0x6DE3E0, 0x6D79F0
 * without input (Run, Stop, the boosts), 0x6D9910 (BoostEnd, ThrustEnd), HurtUpdate 0x6D9D50,
 * TransformUpdate 0x6D9AD0, Knockdown 0x6D9F40 before its slide and KnockdownRecovery 0x6DA420.
 * Each uses 0.9 per source update or, while Jump is on the ground (+0xBC) for a unit whose dash
 * type (unit spec +0x21D) is 0, reads the terrain cell (0x4090D0) and takes 0.97 when its low
 * byte has 0x04 and 0.99 when it has 0x80 (tested last).
 */
public final class SourceTerrainCoast {
    private SourceTerrainCoast() {}

    public static FrictionModel.TerrainType type(int terrainFlags, boolean grounded, int dashTypeRaw) {
        if (!grounded || dashTypeRaw != 0) return FrictionModel.TerrainType.NORMAL;
        byte cell = (byte) terrainFlags;
        FrictionModel.TerrainType type = FrictionModel.TerrainType.NORMAL;
        if ((cell & 0x04) != 0) type = FrictionModel.TerrainType.ICE;
        if (cell < 0) type = FrictionModel.TerrainType.SOURCE_LOW_BYTE_80;
        return type;
    }
}
