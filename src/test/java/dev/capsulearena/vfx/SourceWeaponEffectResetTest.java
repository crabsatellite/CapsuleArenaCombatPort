package dev.capsulearena.vfx;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class SourceWeaponEffectResetTest {
    @Test void exactNodeDoesNotNormalizeNamesOrMatchDescendants() {
        assertTrue(SourceWeaponEffectReset.matches("beam sword"));
        for (String node : new String[]{"beamsword", "Beam Sword", "beam sword ", "beam sword_01", "BS"})
            assertFalse(SourceWeaponEffectReset.matches(node));
        assertFalse(SourceWeaponEffectReset.matches(null));
    }
    @Test void counterRetainsCoalescedRoundTripsButDoesNotReplayOnNewModel() {
        var cursor = new SourceWeaponEffectReset();
        var calls = new AtomicInteger();
        cursor.consume(9, calls::incrementAndGet);
        assertEquals(0, calls.get());
        cursor.consume(12, calls::incrementAndGet);
        assertEquals(3, calls.get());
        cursor.consume(12, calls::incrementAndGet);
        assertEquals(3, calls.get());
        new SourceWeaponEffectReset().consume(12, calls::incrementAndGet);
        assertEquals(3, calls.get());
        assertThrows(IllegalArgumentException.class, () -> cursor.consume(11, calls::incrementAndGet));
    }
    @Test void changesThisClientAlreadyMadeResetNothingAndDoNotCarryOver() {
        var cursor = new SourceWeaponEffectReset();
        var calls = new AtomicInteger();
        cursor.consume(4, calls::incrementAndGet);
        cursor.absorb(1);
        cursor.consume(5, calls::incrementAndGet);
        assertEquals(0, calls.get(), "a replicated change this client's role already made is a same-slot call here");
        cursor.absorb(1);
        cursor.consume(5, calls::incrementAndGet);
        cursor.consume(6, calls::incrementAndGet);
        assertEquals(1, calls.get(), "an absorption without a matching change does not swallow a later one");
        assertThrows(IllegalArgumentException.class, () -> cursor.absorb(-1));
    }
    @Test void failedConsumerDoesNotAcknowledgeAnUnappliedReset() {
        var cursor = new SourceWeaponEffectReset();
        cursor.consume(1, () -> fail("new-model baseline must not reset"));
        assertThrows(IllegalStateException.class,
                () -> cursor.consume(2, () -> { throw new IllegalStateException("reset failure"); }));
        var calls = new AtomicInteger();
        cursor.consume(2, calls::incrementAndGet);
        assertEquals(1, calls.get());
    }
}
