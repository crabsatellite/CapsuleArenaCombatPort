package dev.capsulearena.combat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link ComboTracker} — explicit source-receipt advancement,
 * reset, bounds, and animation suffix lookup.
 */
class ComboTrackerTest {

    private final ComboTracker tracker = new ComboTracker();

    // =========================================================================
    // Initial state
    // =========================================================================

    @Test
    @DisplayName("Initial combo index is 0")
    void initialComboZero() {
        assertEquals(0, tracker.getCurrentCombo());
    }

    @Nested
    @DisplayName("Source receipt advancement")
    class SourceReceiptAdvanceTests {

        @Test
        @DisplayName("New chain starts at stay1")
        void beginChain() {
            int result = tracker.beginChain(3);
            assertEquals(0, result, "First attack should be combo index 0 (stay1)");
            assertEquals(0, tracker.getCurrentCombo());
        }

        @Test
        @DisplayName("Admitted continuation goes to stay2")
        void secondAction() {
            tracker.beginChain(3);
            int result = tracker.continueFromSourceReceipt(3);
            assertEquals(1, result);
            assertEquals(1, tracker.getCurrentCombo());
        }

        @Test
        @DisplayName("Two admitted continuations reach stay3")
        void thirdAction() {
            tracker.beginChain(3);
            tracker.continueFromSourceReceipt(3);
            int result = tracker.continueFromSourceReceipt(3);
            assertEquals(2, result);
            assertEquals(2, tracker.getCurrentCombo());
        }

        @Test
        @DisplayName("Continuation after final source action fails closed")
        void finalActionCannotContinue() {
            tracker.beginChain(3);
            tracker.continueFromSourceReceipt(3);
            tracker.continueFromSourceReceipt(3);
            assertThrows(IllegalStateException.class,
                    () -> tracker.continueFromSourceReceipt(3));
        }

        @Test
        @DisplayName("Source combo bounds are validated")
        void sourceBounds() {
            assertThrows(IllegalArgumentException.class, () -> tracker.beginChain(0));
            assertThrows(IllegalArgumentException.class, () -> tracker.beginChain(6));
        }
    }

    // =========================================================================
    // Reset
    // =========================================================================

    @Test
    @DisplayName("reset clears combo and timer")
    void resetClearsState() {
        tracker.beginChain(3);
        tracker.continueFromSourceReceipt(3);
        tracker.continueFromSourceReceipt(3);

        tracker.reset();
        assertEquals(0, tracker.getCurrentCombo());
    }

    @Test
    @DisplayName("begin after reset returns stay1")
    void beginAfterReset() {
        tracker.beginChain(3);
        tracker.continueFromSourceReceipt(3);
        tracker.continueFromSourceReceipt(3);
        tracker.reset();

        int result = tracker.beginChain(3);
        assertEquals(0, result, "After reset, a new chain should start at stay1");
    }

    // =========================================================================
    // getAnimationSuffix
    // =========================================================================

    @Nested
    @DisplayName("getAnimationSuffix")
    class AnimationSuffixTests {

        @Test
        @DisplayName("Combo 0 -> 'stay1'")
        void stay1() {
            assertEquals("stay1", tracker.getAnimationSuffix());
        }

        @Test
        @DisplayName("Combo 1 -> 'stay2'")
        void stay2() {
            tracker.beginChain(3);
            tracker.continueFromSourceReceipt(3);
            assertEquals("stay2", tracker.getAnimationSuffix());
        }

        @Test
        @DisplayName("Combo 2 -> 'stay3'")
        void stay3() {
            tracker.beginChain(3);
            tracker.continueFromSourceReceipt(3);
            tracker.continueFromSourceReceipt(3);
            assertEquals("stay3", tracker.getAnimationSuffix());
        }

        @Test
        @DisplayName("Source five-action chain reaches 'stay5'")
        void stay5() {
            tracker.beginChain(5);
            tracker.continueFromSourceReceipt(5);
            tracker.continueFromSourceReceipt(5);
            tracker.continueFromSourceReceipt(5);
            tracker.continueFromSourceReceipt(5);
            assertEquals("stay5", tracker.getAnimationSuffix());
        }
    }
}
