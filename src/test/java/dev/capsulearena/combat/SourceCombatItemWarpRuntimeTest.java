package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SourceCombatItemWarpRuntimeTest {
    @Test
    void normalAndSideModesPreserveTheServerModuloRules() {
        assertEquals(5, SourceCombatItemWarpRuntime.selectSourceSlot(17, 0, 1));
        assertEquals(7, SourceCombatItemWarpRuntime.selectSourceSlot(32_767, 0, 1));
        assertEquals(0, SourceCombatItemWarpRuntime.selectSourceSlot(8, 5, 1));
        assertEquals(1, SourceCombatItemWarpRuntime.selectSourceSlot(9, 8, 1));
        assertEquals(2, SourceCombatItemWarpRuntime.selectSourceSlot(8, 10, 2));
        assertEquals(3, SourceCombatItemWarpRuntime.selectSourceSlot(9, 10, 2));
        assertThrows(IllegalArgumentException.class,
                () -> SourceCombatItemWarpRuntime.selectSourceSlot(1, 5, 0));
    }

    @Test
    void minecraftAdapterKeepsAllTwelveSlotsOnOneGlobalAxisRing() {
        for (int slot = 0; slot < SourceCombatItemWarpRuntime.NORMAL_SLOT_COUNT; slot++) {
            SourceCombatItemWarpRuntime.HorizontalOffset offset =
                    SourceCombatItemWarpRuntime.minecraftOffset(slot);
            assertEquals(SourceCombatItemWarpRuntime.MINECRAFT_RING_RADIUS_BLOCKS,
                    offset.length(), 1.0e-9);
        }
    }

    @Test
    void serverStreamUsesTheExactVcCrtRawCarrier() {
        UUID session = UUID.randomUUID();
        SourceCombatItemWarpRuntime.seedSessionForTest(session, 1);
        SourceCombatItemWarpRuntime.Sample sample =
                SourceCombatItemWarpRuntime.nextNormalSlot(session);
        assertEquals(41, sample.rawRand());
        assertEquals(5, sample.sourceSlot());
        SourceCombatItemWarpRuntime.clearSession(session);
    }
}
