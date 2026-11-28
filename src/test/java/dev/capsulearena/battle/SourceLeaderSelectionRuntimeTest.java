package dev.capsulearena.battle;

import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class SourceLeaderSelectionRuntimeTest {
    private final UUID first = UUID.randomUUID(), second = UUID.randomUUID(), old = UUID.randomUUID();
    private SourceLeaderSelectionRuntime.Candidate row(int slot, UUID id, int bank, int weight, long hp) {
        return new SourceLeaderSelectionRuntime.Candidate(slot, id, 2, bank, weight, hp, 1001);
    }
    @Test void literalPrefixEqualityAndSlotOrderNotUniformChoice() {
        var rows = List.of(row(7, second, 0, 1000, 100), row(1, first, 0, 1000, 200));
        var boundary = SourceLeaderSelectionRuntime.select(rows, 2, 2, null, () -> 1000);
        assertEquals(first, boundary.pilot()); assertEquals(700, boundary.hp());
        assertEquals(second, SourceLeaderSelectionRuntime.select(rows, 2, 2, null, () -> 1001).pilot());
        assertEquals(second, SourceLeaderSelectionRuntime.select(rows, 2, 2, first, () -> 0).pilot());
    }
    @Test void singleMemberKeepsDeadMarkWithoutRevivingOrConsumingRng() {
        var calls = new AtomicInteger(); var rows = List.of(row(2, first, 0, 1000, 0));
        var choice = SourceLeaderSelectionRuntime.select(rows, 2, 1, first, () -> { calls.incrementAndGet(); return 0; });
        assertEquals(first, choice.pilot()); assertEquals(0, choice.hp()); assertFalse(choice.healed()); assertEquals(0, calls.get());
        assertNull(SourceLeaderSelectionRuntime.select(rows, 2, 0, null, () -> 0));
    }
    @Test void alivePreferenceDeadFallbackInvalidBankAndWordWrapAreNotCollapsed() {
        var alive = row(3, first, 0, 1000, 1000); var dead = row(1, second, 0, 1000, 0);
        assertEquals(first, SourceLeaderSelectionRuntime.select(List.of(dead, alive), 2, 2, null, () -> 0).pilot());
        var fallback = SourceLeaderSelectionRuntime.select(List.of(dead), 2, 2, old, () -> 7);
        assertEquals(second, fallback.pilot()); assertTrue(fallback.usedDeadFallback()); assertFalse(fallback.healed());
        var invalid = row(0, old, 4, 65535, 0);
        // Total wraps 65535+1000=999; invalid contributes prefix but cannot commit.
        assertEquals(second, SourceLeaderSelectionRuntime.select(List.of(invalid, dead), 2, 2, null, () -> 999).pilot());
        assertNull(SourceLeaderSelectionRuntime.select(List.of(invalid), 2, 2, null, () -> 1));
        assertThrows(IllegalArgumentException.class, () -> SourceLeaderSelectionRuntime.select(List.of(alive), 2, 2, null, () -> 32768));
    }
}
