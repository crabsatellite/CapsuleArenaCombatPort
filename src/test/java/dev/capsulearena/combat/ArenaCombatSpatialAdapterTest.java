package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ArenaCombatSpatialAdapterTest {
    @Test
    void sourceRangePreservesLiteralWeaponOrdering() {
        assertEquals(20.0f, ArenaCombatSpatialAdapter.toMinecraftRange(800), 0.000001f);
        assertEquals(30.0f, ArenaCombatSpatialAdapter.toMinecraftRange(1200), 0.000001f);
        assertEquals(70.0f, ArenaCombatSpatialAdapter.toMinecraftRange(2800), 0.000001f);
        assertEquals(87.5f, ArenaCombatSpatialAdapter.toMinecraftRange(3500), 0.000001f);
        assertEquals(105.0f, ArenaCombatSpatialAdapter.toMinecraftRange(4200), 0.000001f);
    }

    @Test
    void negativeSourceRangeFailsClosed() {
        assertThrows(IllegalArgumentException.class,
                () -> ArenaCombatSpatialAdapter.toMinecraftRange(-1));
    }

    @Test
    void cmissileSpeedConsumesThreeSourceUpdatesPerMinecraftTick() {
        assertEquals(0.075f,
                ArenaCombatSpatialAdapter.toMinecraftProjectileSpeed(1), 0.000001f);
        assertEquals(4.5f,
                ArenaCombatSpatialAdapter.toMinecraftProjectileSpeed(60), 0.000001f);
        assertEquals(10.5f,
                ArenaCombatSpatialAdapter.toMinecraftProjectileSpeed(140), 0.000001f);
        assertEquals(9.0f,
                ArenaCombatSpatialAdapter.toMinecraftProjectileSpeedWithAddition(
                        60, 60), 0.000001f);
        assertEquals(0.0f,
                ArenaCombatSpatialAdapter.toMinecraftProjectileSpeedWithAddition(
                        60, -60), 0.000001f);
        assertEquals(20,
                ArenaCombatSpatialAdapter.projectileTravelTicks(3500, 60));
        assertEquals(12,
                ArenaCombatSpatialAdapter.projectileTravelTicks(3000, 90));
        assertEquals(20,
                ArenaCombatSpatialAdapter.projectileTravelTicks(87.5f, 4.5f));
        assertThrows(IllegalArgumentException.class,
                () -> ArenaCombatSpatialAdapter.toMinecraftProjectileSpeed(0));
    }

    @Test
    void projectileCollisionExtentsShareTheDeclaredSourceWorldScale() {
        assertEquals(0.75f,
                ArenaCombatSpatialAdapter.toMinecraftProjectileCollisionHalfExtent(60.0f),
                0.000001f);
        assertEquals(1.25f,
                ArenaCombatSpatialAdapter.toMinecraftProjectileCollisionHalfExtent(100.0f),
                0.000001f);
        assertEquals(0.0f,
                ArenaCombatSpatialAdapter.toMinecraftProjectileCollisionHalfExtent(0.0f),
                0.000001f);
        assertThrows(IllegalArgumentException.class,
                () -> ArenaCombatSpatialAdapter
                        .toMinecraftProjectileCollisionHalfExtent(Float.NaN));
    }

    @Test
    void rangeAndSplashShareModelMovementAndCameraWorldCoordinates() {
        float world=dev.capsulearena.movement.ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        assertEquals(world,ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK);
        float modelHeightRaw=20.24832f*6.0f;
        assertEquals(2800.0f/modelHeightRaw,
                ArenaCombatSpatialAdapter.toMinecraftRange(2800)/(modelHeightRaw/world),1e-5f);
        assertEquals(300.0f/modelHeightRaw,
                SourceSpecialControlRuntime.splashRadiusBlocks(300)/(modelHeightRaw/world),1e-5f);
    }
}
