package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceCombatItemHealthRuntimeTest {
    @Test
    void currentServerRoundsPercentAgainstSourceMaximumBeforeMinecraftConversion() {
        var sixty = SourceCombatItemHealthRuntime.resolve(460.0f, 60);
        assertEquals(11_500, sixty.sourceMaximumHealth());
        assertEquals(6_900, sixty.sourceRecovery());
        assertEquals(276.0f, sixty.minecraftRecovery(), 0.00001f);

        var diagnostic = SourceCombatItemHealthRuntime.resolve(460.0f, 1_024);
        assertEquals(117_760, diagnostic.sourceRecovery());
        assertEquals(4_710.4f, diagnostic.minecraftRecovery(), 0.001f);
        assertTrue(diagnostic.minecraftRecovery() > 460.0f);
    }
}
