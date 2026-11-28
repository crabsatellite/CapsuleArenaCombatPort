package dev.capsulearena.vfx;

import dev.capsulearena.content.EngineResourcesFixture;
import dev.capsulearena.content.SourceEngineResources;
import dev.capsulearena.movement.SourceTerrainFlags;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SourceTerrainBoostVfxRuntimeTest {
    private static final SourceEngineResources.Table R = EngineResourcesFixture.TABLE;
    private static final SourceTerrainBoostVfxRuntime.Profile ORDINARY_FORWARD = SourceTerrainBoostVfxRuntime.ORDINARY_FORWARD.profile(R);
    private static final SourceTerrainBoostVfxRuntime.Profile SPECIAL_FORWARD = SourceTerrainBoostVfxRuntime.SPECIAL_FORWARD.profile(R);
    private static final SourceTerrainBoostVfxRuntime.Profile SPECIAL_RIGHT = SourceTerrainBoostVfxRuntime.SPECIAL_RIGHT.profile(R);
    private static final SourceTerrainBoostVfxRuntime.Profile SPECIAL_LEFT = SourceTerrainBoostVfxRuntime.SPECIAL_LEFT.profile(R);

    @Test
    void fixedLevelThreeKeepsOrdinary0143Disabled() {
        assertEquals(List.of(), SourceTerrainBoostVfxRuntime.select(R,
                SourceTerrainFlags.FLIGHT, 1,
                SourceTerrainBoostVfxRuntime.MINECRAFT_SOURCE_EFFECT_LEVEL));
        assertEquals(List.of(SPECIAL_FORWARD),
                SourceTerrainBoostVfxRuntime.select(R,
                        SourceTerrainFlags.FLIGHT | SourceTerrainFlags.FALLING_SPACE,
                        1, SourceTerrainBoostVfxRuntime.MINECRAFT_SOURCE_EFFECT_LEVEL));
    }

    @Test
    void raw1800UsesTheOpposingSceneOffsetsForSideBoosts() {
        assertEquals(List.of(SPECIAL_RIGHT),
                SourceTerrainBoostVfxRuntime.select(R, SourceTerrainFlags.REENTRY, 3, 3));
        assertEquals(List.of(SPECIAL_LEFT),
                SourceTerrainBoostVfxRuntime.select(R, SourceTerrainFlags.FALLING_SPACE, 4, 3));
        assertEquals(-14.0f, SPECIAL_RIGHT.localXRaw());
        assertEquals(14.0f, SPECIAL_LEFT.localXRaw());
        assertEquals("effects/special-right.zfx", SPECIAL_RIGHT.effectPath());
        assertEquals("NULL", SPECIAL_RIGHT.nodeName());
    }

    @Test
    void strictGreaterThanThreeGateRemainsIndependent() {
        assertEquals(List.of(SPECIAL_FORWARD, ORDINARY_FORWARD),
                SourceTerrainBoostVfxRuntime.select(R, SourceTerrainFlags.REENTRY, 1, 4));
        assertEquals(List.of(), SourceTerrainBoostVfxRuntime.select(R,
                SourceTerrainFlags.REENTRY, 2, 4));
    }
}
