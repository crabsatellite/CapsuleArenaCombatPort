package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;
import static dev.capsulearena.movement.SourceDirectionalInput.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceDirectionalInputTest {
    private static SourceDirectionalInput.Sample poll(SourceDirectionalInput input, int tick, int keys) {
        return input.minecraftPoll(tick, (keys & FORWARD) != 0, (keys & BACKWARD) != 0,
                (keys & RIGHT) != 0, (keys & LEFT) != 0);
    }

    @Test void nativeStrictThirtySourceFrameBoundary() {
        for (int delta : new int[]{1, 2, 9, 10, 11, 100}) {
            SourceDirectionalInput input = new SourceDirectionalInput();
            assertEquals(RUN, input.sourcePoll(FORWARD, FORWARD).command());
            for (int frame = 1; frame < delta * 3; frame++) input.sourcePoll(0, 0);
            assertEquals(delta < 10 ? BOOST : RUN,
                    input.sourcePoll(FORWARD, FORWARD).command(), "source delta=" + delta * 3);
        }
    }

    @Test void minecraftNineTicksBoostsTenTicksDoesNot() {
        for (int delta : new int[]{2, 7, 8, 9, 10, 11}) {
            SourceDirectionalInput input = new SourceDirectionalInput();
            assertFalse(poll(input, 0, FORWARD).boosting());
            for (int tick = 1; tick < delta; tick++) poll(input, tick, 0);
            assertEquals(delta < 10, poll(input, delta, FORWARD).boosting(), "MC delta=" + delta);
        }
    }

    @Test void interveningPrimaryCancelsIndependentPerKeyHistory() {
        SourceDirectionalInput input = new SourceDirectionalInput();
        poll(input, 0, FORWARD); poll(input, 1, 0);
        poll(input, 2, RIGHT); poll(input, 3, 0);
        assertFalse(poll(input, 4, FORWARD).boosting());
    }

    @Test void boostRequiresRetainedPrimaryAndDoesNotBecomeDiagonal() {
        SourceDirectionalInput input = new SourceDirectionalInput();
        poll(input, 0, FORWARD); poll(input, 1, 0);
        assertTrue(poll(input, 2, FORWARD).boosting());
        assertEquals(1, poll(input, 3, FORWARD | LEFT).direction());
        assertEquals(1, poll(input, 4, FORWARD | RIGHT).direction());
        var swapped = poll(input, 5, LEFT);
        assertEquals(RUN, swapped.command());
        assertEquals(4, swapped.direction());
    }

    @Test void boostDepletionRestoresHeldDirectionAndRequiresFreshDoubleTap() {
        var input = new SourceDirectionalInput();
        poll(input, 0, FORWARD);
        poll(input, 1, 0);
        assertTrue(poll(input, 2, FORWARD).boosting());
        for (int tick = 3; tick < 12; tick++) assertTrue(poll(input, tick, FORWARD).boosting());

        input.finishDepletedBoost();
        var diagonal = poll(input, 12, FORWARD | LEFT);
        assertEquals(RUN, diagonal.command());
        assertEquals(7, diagonal.direction());
        assertFalse(poll(input, 13, FORWARD).boosting());
        poll(input, 14, 0);
        assertFalse(poll(input, 15, FORWARD).boosting());
        poll(input, 16, 0);
        assertTrue(poll(input, 17, FORWARD).boosting());
    }

    @Test void nativeHeldLoopAndDiagonalPrecedenceAreLiteral() {
        SourceDirectionalInput input = new SourceDirectionalInput();
        assertEquals(1, input.sourcePoll(FORWARD | LEFT, FORWARD | LEFT).direction());
        assertEquals(7, input.sourcePoll(0, FORWARD | LEFT | RIGHT).direction());
        assertEquals(8, input.sourcePoll(0, BACKWARD | LEFT | RIGHT).direction());
        assertEquals(2, input.sourcePoll(0, FORWARD | BACKWARD).direction());
        assertEquals(4, input.sourcePoll(0, LEFT | RIGHT).direction());
    }

    @Test void successfulSecondTapDoesNotResetTheFirstTapClock() {
        SourceDirectionalInput input = new SourceDirectionalInput();
        poll(input, 0, FORWARD);
        for (int tick = 1; tick < 9; tick++) poll(input, tick, 0);
        assertTrue(poll(input, 9, FORWARD).boosting());
        poll(input, 10, 0);
        assertFalse(poll(input, 11, FORWARD).boosting());
    }

    @Test void ownershipGapExpiresTapsAndReleasesHeldBoost() {
        SourceDirectionalInput input = new SourceDirectionalInput();
        poll(input, 0, FORWARD); poll(input, 1, 0);
        assertTrue(poll(input, 2, FORWARD).boosting());
        assertFalse(poll(input, 100, FORWARD).boosting());
    }

    @Test void malformedPollsAndDuplicateMinecraftTicksFailClosed() {
        SourceDirectionalInput input = new SourceDirectionalInput();
        assertThrows(IllegalArgumentException.class, () -> input.sourcePoll(16, 16));
        assertThrows(IllegalArgumentException.class, () -> input.sourcePoll(FORWARD, 0));
        poll(input, 10, 0);
        assertThrows(IllegalStateException.class, () -> poll(input, 10, FORWARD));
    }

    @Test void minecraftFrameRetainsPressedThenHeldDirections() {
        int[] masks = {FORWARD | LEFT, FORWARD | RIGHT, FORWARD | BACKWARD, LEFT | RIGHT, 15};
        int[] first = {1, 1, 1, 3, 1}, held = {7, 5, 2, 4, 7};
        for (int i = 0; i < masks.length; i++) {
            SourceDirectionalInput input = new SourceDirectionalInput();
            poll(input, 0, masks[i]);
            var frame = input.frameSnapshot();
            assertEquals(first[i], frame.first().direction());
            assertEquals(held[i], frame.second().direction());
            assertEquals(held[i], frame.third().direction());
            assertEquals(0, frame.first().tapAge());
            assertEquals(1, frame.second().tapAge());
            assertEquals(2, frame.third().tapAge());
            assertEquals(frame.third(), input.snapshot());
            poll(input, 1, masks[i]);
            assertEquals(held[i], input.frameSnapshot().first().direction());
        }
    }

    @Test void allSampledKeyChangesHaveOneCommandAndTwoIdenticalHeldDirections() {
        for (int before = 0; before < 16; before++) for (int after = 0; after < 16; after++) {
            SourceDirectionalInput input = new SourceDirectionalInput();
            poll(input, 0, before); poll(input, 1, after);
            var frame = input.frameSnapshot();
            assertEquals(frame.first().command(), frame.third().command());
            assertEquals(frame.second().direction(), frame.third().direction());
        }
    }

}
