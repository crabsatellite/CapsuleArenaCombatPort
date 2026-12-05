package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SourceFormRouteObservationTest {
    @Test
    void startsTheTimerOnEachObservedFormAndRoom() {
        var input = new SourceFormRouteObservation();
        var world = new Object();
        var bank = new Object();
        input.observe(world, "room", "10001", bank, 200_000, 0, i -> null);
        assertFalse(input.elapsed(30_000, 30_000_000_000L));
        assertTrue(input.elapsed(30_000, 30_000_200_000L));
        input.observe(world, "room", "10002", bank, 30_001_000_000L, 0, i -> null);
        assertFalse(input.elapsed(30_000, 30_001_000_000L));
        input.observe(world, "next", "10002", bank, 60_001_000_000L, 0, i -> null);
        assertFalse(input.elapsed(30_000, 60_001_000_000L));
        input.clear();
        assertFalse(input.elapsed(30_000, 90_001_000_000L));
    }

    @Test
    void retainsOnlyAnActualSelectedMagazineDebitWithinItsLifetime() {
        var input = new SourceFormRouteObservation();
        var world = new Object();
        var bank = new Object();
        assertEquals(0, input.observe(world, "room", "10001", bank, 100, 2,
                i -> new SourceFormRouteObservation.Magazine(i + 1, 4)));
        assertEquals(0, input.observe(world, "room", "10001", bank, 110, 1,
                i -> new SourceFormRouteObservation.Magazine(i + 1, i == 2 ? 3 : 4)));
        int slot = input.observe(world, "room", "10001", bank, 120, 2,
                i -> new SourceFormRouteObservation.Magazine(i + 1, i == 2 ? 2 : 4));
        assertEquals(3, slot);
        input.retainWeapon(slot, 120);
        input.retainWeapon(1, 130);
        assertFalse(input.hasWeapon(1, 130));
        assertTrue(input.hasWeapon(3, 8_000_000_120L));
        assertFalse(input.hasWeapon(3, 8_000_000_121L));
        assertEquals(0, input.observe(world, "room", "10001", new Object(), 140, 2,
                i -> new SourceFormRouteObservation.Magazine(i + 1, 0)));
        assertFalse(input.hasWeapon(3, 140));
    }
}
