package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SourceOwnerAxisMotionLedgerTest {
    private static final SourceOwnerAxisMotionLedger.Context CONTEXT =
            new SourceOwnerAxisMotionLedger.Context("11037", 2, "stay2");
    private static SourceOwnerAxisMotionLedger.Event event(int generation, int update, int ordinal) {
        return new SourceOwnerAxisMotionLedger.Event(generation, CONTEXT,
                new SourceActionTiming.Motion(update, ordinal + 1, ordinal, 15, 17),
                new SourceOwnerAxisMotionLedger.Displacement(0, 0, 17.0 / 40), true, -1, null);
    }

    @Test void lateSnapshotRecoversHistoryOnlyAfterMetadataAndNeverReplaysIt() {
        var ledger = new SourceOwnerAxisMotionLedger();
        var first = event(2, 1, 0); var second = event(2, 2, 1);
        ledger.offer(second); ledger.offer(first);
        assertTrue(ledger.drain(1, "11037").isEmpty());
        assertEquals(List.of(first, second), ledger.drain(2, "11037"));
        ledger.offer(first); ledger.offer(second);
        assertTrue(ledger.drain(2, "11037").isEmpty());
        assertNull(ledger.predict(second));
    }

    @Test void predictionsAndRetimedConfirmationsUseControlIdentityNotLatestRateHistory() {
        var ledger = new SourceOwnerAxisMotionLedger();
        assertNotNull(ledger.predict(event(1, 3, 0)));
        ledger.offer(event(1, 5, 0)); // missed external rate writer changed crossing update
        assertTrue(ledger.drain(1, "11037").isEmpty());
        assertNull(ledger.predict(event(1, 6, 0)));
        assertNotNull(ledger.predict(event(1, 7, 1)));
    }

    @Test void bufferedProducerVectorWinsOverLatePilotYawAndDoesNotRunOnNetworkOffer() {
        var ledger = new SourceOwnerAxisMotionLedger();
        var source = event(1, 1, 0);
        var turned = new SourceOwnerAxisMotionLedger.Event(1, CONTEXT, source.motion(),
                new SourceOwnerAxisMotionLedger.Displacement(17.0 / 40, 0, 0), true, -1, null);
        ledger.offer(source);
        assertSame(source, ledger.predict(turned));
        assertTrue(ledger.drain(1, "11037").isEmpty());
    }

    @Test void differentRawGenerationRepeatsTheLiteralControlButRetentionDoesNot() {
        var ledger = new SourceOwnerAxisMotionLedger();
        assertNotNull(ledger.predict(event(1, 1, 0)));
        assertNull(ledger.predict(event(1, 1, 0)));
        assertNotNull(ledger.predict(event(2, 1, 0)));
    }

    @Test void ownershipLossOrInterruptionCannotResurrectOnRemount() {
        var ledger = new SourceOwnerAxisMotionLedger();
        ledger.offer(event(2, 1, 0));
        ledger.retireThrough(2);
        ledger.offer(event(2, 2, 1));
        assertNull(ledger.predict(event(2, 2, 1)));
        assertTrue(ledger.drain(2, "11037").isEmpty());
        ledger.offer(event(3, 1, 0));
        assertEquals(1, ledger.drain(3, "11037").size());
    }

    @Test void watermarkPreventsReplayAfterBoundedGenerationEviction() {
        var ledger = new SourceOwnerAxisMotionLedger();
        for (int generation = 1; generation <= 40; generation++)
            assertNotNull(ledger.predict(event(generation, 1, 0)));
        ledger.offer(event(1, 1, 0));
        assertNull(ledger.predict(event(1, 1, 0)));
        assertTrue(ledger.drain(40, "11037").isEmpty());
    }

    @Test void formMismatchDoesNotMoveAndConflictingControlOrContextIsRejected() {
        var ledger = new SourceOwnerAxisMotionLedger();
        ledger.offer(event(1, 1, 0));
        assertTrue(ledger.drain(1, "10001").isEmpty());
        var wrongContext = new SourceOwnerAxisMotionLedger.Context("10001", 0, "stay1");
        assertThrows(IllegalArgumentException.class, () -> ledger.offer(
                new SourceOwnerAxisMotionLedger.Event(1, wrongContext, event(1, 1, 0).motion(),
                        event(1, 1, 0).displacement(), true, -1, null)));
        assertThrows(IllegalArgumentException.class, () -> ledger.offer(
                new SourceOwnerAxisMotionLedger.Event(1, CONTEXT,
                        new SourceActionTiming.Motion(1, 1, 0, 15, 23),
                        event(1, 1, 0).displacement(), true, -1, null)));
    }

    @Test void malformedGenerationMotionAndTargetAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> event(0, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> event(1, 0, 0));
        assertThrows(IllegalArgumentException.class, () ->
                new SourceOwnerAxisMotionLedger.Displacement(Double.NaN, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new SourceOwnerAxisMotionLedger.Event(
                1, CONTEXT, event(1, 1, 0).motion(), event(1, 1, 0).displacement(), true, -1, UUID.randomUUID()));
    }
}
