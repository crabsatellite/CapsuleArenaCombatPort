package dev.capsulearena.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ArenaRespawnSelectionPlanTest {
    @Test
    void currentSameEntityRepairCannotInventSourceSpawnPoints() {
        var plan = ArenaRespawnSelectionPlan.currentMinecraftMode(true, 2);
        assertFalse(plan.available());
        assertEquals(0, plan.pointCount());
        assertEquals(-1, plan.selectedIndex());
        assertEquals(-1, plan.teamRaw());
        assertEquals(0x06A1, plan.sourcePacketId());
        assertEquals(2, plan.respawnSequence());
        assertEquals("same-entity-repair-no-map-team-spawn-list", plan.status());
    }

    @Test
    void nonRespawnStateRemainsExplicitlyUnavailable() {
        assertEquals("not-in-source-respawn-selection-state",
                ArenaRespawnSelectionPlan.currentMinecraftMode(false, 0).status());
    }
}
