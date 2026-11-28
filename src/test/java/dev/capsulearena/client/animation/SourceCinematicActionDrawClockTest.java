package dev.capsulearena.client.animation;

import dev.capsulearena.combat.SourceActionTiming;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The model draw holds the selected-action age within one cinematic epoch and action. */
class SourceCinematicActionDrawClockTest {
    private static final String FORM = "10112";
    private static final String ANIMATION = "2931";
    private static final SourceActionTiming.Profile PROFILE =
            new SourceActionTiming.Profile("0209", "atk03_stay", ANIMATION, List.of());
    private static final SourceActionTiming.Plan PLAN = SourceActionTiming.resolveSampled(PROFILE, 16, 1.3f);

    private static SourceCinematicActionDrawClock.Sample held(SourceActionDrawClock hold, long epoch, int action,
                                                              int age, float partialTick) {
        return SourceCinematicActionDrawClock.projectHeld(hold, FORM, epoch, ANIMATION, PROFILE, action, PLAN,
                age, partialTick);
    }

    private static SourceCinematicActionDrawClock.Sample unheld(int action, int age, float partialTick) {
        return SourceCinematicActionDrawClock.project(PROFILE, action, PLAN, age, partialTick);
    }

    @Test
    void partialTickRolloverBeforeTheNextClockSnapshotCannotRewindTheDraw() {
        var hold = new SourceActionDrawClock();
        var late = held(hold, 7, 2, 2, 0.9f);
        assertEquals(unheld(2, 2, 0.9f), late, "the first draw is the unheld projection");
        assertTrue(unheld(2, 2, 0.1f).frame() < late.frame(),
                "fixture: without the hold the rolled-over partial tick rewinds");
        assertEquals(late, held(hold, 7, 2, 2, 0.1f), "same clock snapshot, later client tick: held");
        // One client tick is three source updates.
        assertTrue(held(hold, 7, 2, 5, 0.2f).frame() > late.frame(), "the next snapshot advances");
    }

    @Test
    void aNewActionOrCinematicEpochStartsItsOwnDraw() {
        var hold = new SourceActionDrawClock();
        held(hold, 7, 2, 6, 0.9f);
        assertEquals(unheld(3, 0, 0.0f), held(hold, 7, 3, 0, 0.0f),
                "the next selected action does not inherit the previous action's age");
        held(hold, 7, 3, 6, 0.9f);
        assertEquals(unheld(3, 0, 0.0f), held(hold, 8, 3, 0, 0.0f),
                "a new cinematic does not inherit the previous cinematic's age");
    }
}
