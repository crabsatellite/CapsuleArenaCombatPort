package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** CUnitAttackFSM +0x88C..+0x898: equip 0x692FD0, 6B6570's item block, factory 0x644F6C / 0x6A3BE1. */
class SourceItemSlotClockTest {
    @Test void equipLeavesOneChargeAndNoCooldown() {
        var clock = new SourceItemSlotClock();
        clock.equip();
        assertEquals(1, clock.charge());
        assertEquals(0, clock.cooldown());
        assertTrue(clock.ready());
    }

    @Test void consumeSpendsTheChargeAndStartsTheWeaponCooldown() {
        var clock = new SourceItemSlotClock();
        clock.equip();
        clock.consume(2, 1800);
        assertEquals(0, clock.charge());
        assertEquals(1800, clock.cooldown());
        assertFalse(clock.ready());
        clock.consume(2, 900);                  // a second factory: charge stays clamped at 0
        assertEquals(0, clock.charge());
        assertEquals(900, clock.cooldown());
    }

    @Test void theCooldownCountsDownAndTheChargeRefillsAtTheReloadTime() {
        var clock = new SourceItemSlotClock();
        clock.equip();
        clock.consume(2, 3);
        for (int update = 0; update < 3; update++) {
            assertFalse(clock.ready());
            clock.update(5);
        }
        assertTrue(clock.ready());
        assertEquals(0, clock.charge());
        clock.update(5);
        clock.update(5);                        // the fifth update reaches +0x7E 5
        assertEquals(1, clock.charge());
        assertEquals(0f, clock.recharge());
        clock.update(5);                        // full: no accumulation
        assertEquals(0f, clock.recharge());
        assertEquals(0, clock.cooldown());
    }

    @Test void aShortCooldownLetsTheItemBeUsedBeforeItsChargeReturns() {
        // 51015-style weapon: +0x7E 60, +0x82 0 — the cooldown, not the charge, gates use.
        var clock = new SourceItemSlotClock();
        clock.equip();
        clock.consume(3, 0);
        assertTrue(clock.ready());
        assertEquals(0, clock.charge());
    }

    @Test void invalidSavedStateKeepsTheEquippedClock() {
        var clock = new SourceItemSlotClock();
        clock.equip();
        clock.restore((short) -1, 0f, (short) 5);
        assertEquals(1, clock.charge());
        clock.restore((short) 0, 12f, (short) 7);
        assertEquals(0, clock.charge());
        assertEquals(12f, clock.recharge());
        assertEquals(7, clock.cooldown());
    }
}
