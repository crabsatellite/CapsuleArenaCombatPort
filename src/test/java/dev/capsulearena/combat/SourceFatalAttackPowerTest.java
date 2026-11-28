package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SourceFatalAttackPowerTest {
    @Test
    void aNonFeatureContributionIsLatentUntilTheActiveBankEnablesIt() {
        var background = SourceFatalAttackPower.NONE.accumulate(false, 120);
        assertFalse(background.active());
        assertEquals(1f, background.multiplier());

        var active = background.accumulate(true, 150);
        assertTrue(active.active());
        assertEquals(1.75f, active.multiplier());
        assertEquals(175, active.effectivePercent());
        assertEquals(1751, SourceSpecialStrikePacket.awakened(1001, active.multiplier()));
    }

    @Test
    void clampEachSignedAdditionBeforeTheNextContribution() {
        var full = SourceFatalAttackPower.NONE.accumulate(true, 220);
        assertEquals(1.5f, full.accumulate(false, -25).multiplier());
        assertEquals(0f, full.accumulate(false, -200).multiplier());
        assertEquals(1.5f, SourceFatalAttackPower.NONE.accumulate(true, 150).multiplier());
    }
}
