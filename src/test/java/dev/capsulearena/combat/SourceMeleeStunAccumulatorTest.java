package dev.capsulearena.combat;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SourceMeleeStunAccumulatorTest {
    @Test
    void interruptedComboCarriesVictimStunIntoLaterHits() {
        var first = SourceMeleeStunAccumulator.apply(0, 200);
        var second = SourceMeleeStunAccumulator.apply(first.nextRaw(), 200);
        var third = SourceMeleeStunAccumulator.apply(second.nextRaw(), 200);
        var fourth = SourceMeleeStunAccumulator.apply(third.nextRaw(), 200);
        assertFalse(first.knockdown());
        assertEquals(800, fourth.nextRaw());

        var later = SourceMeleeStunAccumulator.apply(fourth.nextRaw(), 200);
        assertTrue(later.knockdown(), "the next hit must promote at 1000, even after a pause");
        assertEquals(0, later.nextRaw(), "the native accumulator clears on promotion");
    }

    @Test
    void exactThresholdIsTheRecoveredStrictGreaterThan999Rule() {
        var result = SourceMeleeStunAccumulator.apply(800, 200);
        assertTrue(result.knockdown());
        assertEquals(SourceMeleeStunAccumulator.KNOCKDOWN_THRESHOLD_RAW,
                result.previousRaw() + result.appliedRaw());
    }

    @Test
    void negativeOrMissingStunCannotCreateKnockdown() {
        var result = SourceMeleeStunAccumulator.apply(900, -1);
        assertFalse(result.knockdown());
        assertEquals(900, result.nextRaw());
    }
}
