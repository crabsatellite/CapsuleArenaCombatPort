package dev.capsulearena.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class ScopeOverlayClockTest {
    @Test
    void engagementAndReleaseApplyEachBoundaryOnce() {
        var clock = new ScopeOverlayClock(new ScopeOverlayClock.Profile(4, 1, 1.5f, .5f, .5f, 3.5f));

        assertEquals(4f, clock.advance(false));
        assertEquals(4f, clock.advance(true));
        assertEquals(2.5f, clock.advance(true));
        assertEquals(1.75f, clock.advance(true));
        assertEquals(1.5f, clock.advance(true));
        assertEquals(1.5f, clock.advance(true));
        assertEquals(1.5f, clock.advance(false));
        assertEquals(2.75f, clock.advance(true));
        assertEquals(3.375f, clock.advance(true));
        assertEquals(4f, clock.advance(true));
        assertEquals(4f, clock.advance(true));
        assertEquals(2.5f, clock.advance(true));
    }

    @Test
    void rejectsTransitionThatCannotReachItsCompletionThreshold() {
        assertThrows(IllegalArgumentException.class,
                () -> new ScopeOverlayClock.Profile(4, 1, 1.5f, .5f, .5f, 4));
        assertThrows(IllegalArgumentException.class,
                () -> new ScopeOverlayClock.Profile(4, 1, 1.5f, .5f, 0, 3.5f));
    }
}
