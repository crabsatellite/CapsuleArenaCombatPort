package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class SourceSpeedMultiplierRuntimeTest {
    @Test
    void leaderThresholdUsesStrictCurrentClientBranch() {
        assertEquals(1.7f, SourceSpeedMultiplierRuntime.resolve(true, 449.999f));
        assertEquals(1.2f, SourceSpeedMultiplierRuntime.resolve(true, 450.0f));
        assertEquals(1.0f, SourceSpeedMultiplierRuntime.resolve(false, 230.0f));
    }

    @Test
    void setterClampPreservesCurrentClientBoundsAndFiniteDefault() {
        assertEquals(0.7f, SourceSpeedMultiplierRuntime.clamp(-10.0f));
        assertEquals(1.7f, SourceSpeedMultiplierRuntime.clamp(10.0f));
        assertEquals(1.0f, SourceSpeedMultiplierRuntime.clamp(Float.NaN));
    }

    @Test
    void itemAndLeaderWriteOneCarrierWithoutMultiplicationOrLiveListFallback() {
        float value = SourceSpeedMultiplierRuntime.resolve(true, 230.0f);
        value = SourceSpeedMultiplierRuntime.itemEvent(value, 1.7f, true);
        assertEquals(1.7f, value); // never leader1.7 * item1.7 = 2.89
        value = SourceSpeedMultiplierRuntime.itemEvent(value, .7f, true);
        assertEquals(.7f, value);
        assertEquals(.7f, SourceSpeedMultiplierRuntime.itemEvent(value, 1f, true));
        // Removal resets even if the other non-neutral item/leader survives.
        value = SourceSpeedMultiplierRuntime.itemEvent(value, 1.7f, false);
        assertEquals(1f, value);
        value = SourceSpeedMultiplierRuntime.itemEvent(value, .7f, false);
        assertEquals(1f, value);
    }
}
