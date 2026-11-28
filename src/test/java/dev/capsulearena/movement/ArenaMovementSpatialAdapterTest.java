package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArenaMovementSpatialAdapterTest {
    @Test
    void unit10001SourceInputsUseTheMinecraftPlayScaleInsteadOfLiteralCopying() {
        assertEquals(0.1345f,
                ArenaMovementSpatialAdapter.inputPerMinecraftTick(1.79333319f),
                0.000001f);
        assertEquals(0.3225f,
                ArenaMovementSpatialAdapter.inputPerMinecraftTick(4.29999966f),
                0.000001f);
        assertEquals(0.3625f,
                ArenaMovementSpatialAdapter.inputPerMinecraftTick(4.83333295f),
                0.000001f);
    }

    @Test
    void adapterRoundTripsTheSourceAnimationMagnitude() {
        float source = 2.641326f;
        float minecraft = ArenaMovementSpatialAdapter.inputPerMinecraftTick(source);
        assertEquals(source,
                ArenaMovementSpatialAdapter.sourceUnitsPerFrame(minecraft),
                0.000001f);
    }
}
