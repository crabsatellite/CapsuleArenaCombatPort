package dev.capsulearena.movement;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SourceJumpPresentationCursorTest {
    private static final UUID PILOT =
            UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test void lateFirstPartialStillDrawsTerminalThenReleasesWithoutRollover() {
        var terminal = live("10001", PILOT, 7, 13, 12, 15, true, true);
        var promoted = live("10001", PILOT, 7, 14, 12, 15, true, true);
        var released = live("10001", PILOT, 7, 15, 12, 15, true, false);
        var cursor = new SourceJumpPresentationCursor();
        cursor.accept(SourceJumpAuthorityBatch.of(
                released, List.of(terminal, promoted, released)), 15);

        assertEquals(terminal, cursor.sample(.9f));
        cursor.acknowledge(terminal);
        assertEquals(released, cursor.sample(.34f),"first post-ack draw may already be after partial rollover");
        assertEquals(released, cursor.sample(.9f));
        assertEquals(released, cursor.sample(.34f),
                "jump_02 selection must not roll back into retained jump_01");
        assertEquals(released, cursor.sample(0.0f));
    }

    @Test void pendingTerminalSurvivesAFollowingBatchWithoutTerminalHistory() {
        var terminal = live("10001", PILOT, 7, 13, 12, 15, true, true);
        var promoted = live("10001", PILOT, 7, 14, 12, 15, true, true);
        var later = live("10001", PILOT, 7, 16, 12, 15, true, false);
        var cursor = new SourceJumpPresentationCursor();
        cursor.accept(SourceJumpAuthorityBatch.of(
                promoted, List.of(terminal, promoted)), 15);
        cursor.accept(SourceJumpAuthorityBatch.of(later, List.of(later)), 15);

        assertEquals(terminal, cursor.sample(.9f));
        cursor.acknowledge(terminal);
        assertEquals(later, cursor.sample(.9f));
    }

    @Test void stickyTerminalSurvivesCompletePacketCoalescingAndClosesOnce() {
        var terminal = live("10001", PILOT, 7, 13, 12, 15, true, true);
        var latest = live("10001", PILOT, 7, 18, 12, 15, true, false);
        var batch = new SourceJumpAuthorityBatch(
                latest, List.of(), terminal);
        var cursor = new SourceJumpPresentationCursor();
        cursor.accept(batch, 15);

        assertEquals(terminal, cursor.sample(.9f));
        cursor.acknowledge(terminal);
        assertEquals(latest, cursor.sample(.34f));
        cursor.accept(batch, 15);
        assertEquals(latest, cursor.sample(.9f),
                "an acknowledged sticky terminal must not replay");

        var discarded = new SourceJumpPresentationCursor();
        discarded.accept(batch, 15);
        assertEquals(terminal, discarded.sample(.9f));
        discarded.discardPendingTerminal();
        discarded.accept(batch, 15);
        assertEquals(latest, discarded.sample(.9f),
                "a discarded sticky terminal must not replay");
    }

    @Test void offscreenInterruptionClosesStickyTerminalUntilANewEpoch() {
        var terminal = live("10001", PILOT, 7, 13, 12, 15, true, true);
        var interrupted = live("10001", PILOT, 7, 18, 12, 15, true, false);
        var cursor = new SourceJumpPresentationCursor();
        cursor.accept(new SourceJumpAuthorityBatch(
                interrupted, List.of(), terminal), 15);

        // No sample/ack occurred: the entity was offscreen for the complete
        // attack lifecycle. Replication, not render(), must close this terminal.
        cursor.discardPendingTerminal();
        var idle = live("10001", PILOT, 7, 21, 12, 15, true, false);
        cursor.accept(new SourceJumpAuthorityBatch(
                idle, List.of(idle), terminal), 15);
        assertEquals(idle, cursor.sample(.9f),
                "returning onscreen after attack must not replay the old terminal");

        var nextTerminal = live(
                "10001", PILOT, 8, 13, 12, 15, true, true);
        cursor.accept(SourceJumpAuthorityBatch.of(
                nextTerminal, List.of(nextTerminal)), 15);
        assertEquals(nextTerminal, cursor.sample(.9f),
                "a real later Jump epoch must regain terminal presentation");
    }

    @Test void samePacketHistoryWinsBeforeStickyAndStickyMustMatchTerminalFrame() {
        var sticky = live("10001", PILOT, 7, 13, 12, 15, true, true);
        var packetTerminal = live(
                "10001", PILOT, 7, 14, 12, 15, true, true);
        var latest = live("10001", PILOT, 7, 18, 12, 15, true, false);
        var cursor = new SourceJumpPresentationCursor();
        cursor.accept(new SourceJumpAuthorityBatch(
                latest, List.of(packetTerminal), sticky), 15);
        assertEquals(packetTerminal, cursor.sample(.9f));

        var wrongFrame = live(
                "10001", PILOT, 8, 13, 12, 14, true, true);
        var nextLatest = live(
                "10001", PILOT, 8, 18, 12, 15, true, false);
        cursor.accept(new SourceJumpAuthorityBatch(
                nextLatest, List.of(), wrongFrame), 15);
        assertEquals(nextLatest, cursor.sample(.9f),
                "cursor must not manufacture a terminal from the sticky flag alone");
    }

    @Test void unavailableLatestClearsEvenAValidStickyTerminal() {
        var terminal = live("10001", PILOT, 7, 13, 12, 15, true, true);
        var unavailable = invalidated(
                "10001", PILOT, 7, 18);
        var cursor = new SourceJumpPresentationCursor();
        cursor.accept(new SourceJumpAuthorityBatch(
                unavailable, List.of(), terminal), 15);
        assertEquals(unavailable, cursor.sample(.9f));
    }

    @Test void ownerEpochUnavailableAndDiscardClearOrSuppressOldTerminal() {
        var terminal = live("10001", PILOT, 7, 13, 12, 15, true, true);
        var released = live("10001", PILOT, 7, 15, 12, 15, true, false);
        var batch = SourceJumpAuthorityBatch.of(
                released, List.of(terminal, released));
        var cursor = new SourceJumpPresentationCursor();
        cursor.accept(batch, 15);
        assertEquals(terminal, cursor.sample(.9f));
        cursor.discardPendingTerminal();
        assertEquals(released, cursor.sample(0.0f));
        cursor.accept(batch, 15);
        assertEquals(released, cursor.sample(0.0f),
                "discarded terminal must not be re-added in the same epoch");

        var nextEpoch = live("10001", PILOT, 8, 13, 12, 15, true, true);
        cursor.accept(SourceJumpAuthorityBatch.of(
                nextEpoch, List.of(nextEpoch)), 15);
        assertEquals(nextEpoch, cursor.sample(.9f));

        var otherPilot = new UUID(0, 2);
        var otherOwner = live("10002", otherPilot, 1, 13, 12, 15, true, true);
        cursor.accept(SourceJumpAuthorityBatch.of(
                otherOwner, List.of(otherOwner)), 15);
        assertEquals(otherOwner, cursor.sample(.9f));

        var unavailable = SourceJumpAuthoritySnapshot.unavailable(
                "10002", otherPilot, 1, "invalidated", 101, 21);
        cursor.accept(SourceJumpAuthorityBatch.of(unavailable, List.of()), 15);
        assertEquals(unavailable, cursor.sample(.9f));
    }

    @Test void acknowledgeRejectsWrongDomainAndUnofferedSamples() {
        var terminal = live("10001", PILOT, 7, 13, 12, 15, true, true);
        var released = live("10001", PILOT, 7, 15, 12, 15, true, false);
        var cursor = new SourceJumpPresentationCursor();
        cursor.accept(SourceJumpAuthorityBatch.of(
                released, List.of(terminal, released)), 15);

        assertThrows(IllegalStateException.class, () -> cursor.acknowledge(terminal));
        assertEquals(terminal, cursor.sample(.9f));
        assertThrows(IllegalArgumentException.class, () -> cursor.acknowledge(
                copy(terminal, "10002", PILOT, 7, "0209", "0622")));
        assertThrows(IllegalArgumentException.class, () -> cursor.acknowledge(
                copy(terminal, "10001", PILOT, 8, "0209", "0622")));
        assertThrows(IllegalArgumentException.class, () -> cursor.acknowledge(
                copy(terminal, "10001", PILOT, 7, "9999", "0622")));
        assertThrows(IllegalArgumentException.class, () -> cursor.acknowledge(
                copy(terminal, "10001", PILOT, 7, "0209", "9999")));
        assertThrows(IllegalArgumentException.class, () -> cursor.acknowledge(released));
    }

    @Test void rejectedAcceptDoesNotReplaceTheOutstandingOffer() {
        var terminal = live("10001", PILOT, 7, 13, 12, 15, true, true);
        var released = live("10001", PILOT, 7, 15, 12, 15, true, false);
        var cursor = new SourceJumpPresentationCursor();
        cursor.accept(SourceJumpAuthorityBatch.of(
                released, List.of(terminal, released)), 15);
        assertEquals(terminal, cursor.sample(.9f));

        var changedModel = copy(released, "10001", PILOT, 7, "9999", "0622");
        assertThrows(IllegalArgumentException.class, () -> cursor.accept(
                SourceJumpAuthorityBatch.of(changedModel, List.of(changedModel)), 15));
        cursor.acknowledge(terminal);
        assertEquals(released, cursor.sample(.9f));
    }

    @Test void unavailableBatchStillRejectsNonFiniteSampling() {
        var unavailable = SourceJumpAuthoritySnapshot.unavailable(
                "10001", PILOT, 7, "invalidated", 101, 21);
        var cursor = new SourceJumpPresentationCursor();
        var batch = SourceJumpAuthorityBatch.of(unavailable, List.of());
        cursor.accept(batch, -1);

        assertThrows(IllegalArgumentException.class, () -> cursor.sample(Float.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> cursor.sample(Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> cursor.accept(batch, -2));
    }

    private static SourceJumpAuthoritySnapshot live(
            String unit,
            UUID driver,
            long epoch,
            int sourceStep,
            int sourceUpdate,
            float frame,
            boolean terminal,
            boolean rawStartRetained) {
        int current = sourceStep == 13
                ? SourceJumpActionRuntime.START : SourceJumpActionRuntime.JUMP;
        int pending = sourceStep == 13
                ? SourceJumpActionRuntime.JUMP : SourceJumpActionRuntime.UNKNOWN;
        return new SourceJumpAuthoritySnapshot(
                SourceJumpAuthoritySnapshot.SCHEMA_VERSION, true,
                unit, driver, epoch, epoch, current, pending,
                "0209", "0622", sourceStep, sourceUpdate, frame, 2.64f,
                terminal, terminal ? 13 : -1, rawStartRetained,
                rawStartRetained ? epoch : 0,
                "source-jump-presentation-test", 100, 20);
    }

    private static SourceJumpAuthoritySnapshot copy(
            SourceJumpAuthoritySnapshot source,
            String unit,
            UUID driver,
            long epoch,
            String model,
            String animation) {
        return new SourceJumpAuthoritySnapshot(
                source.schemaVersion(), source.available(), unit, driver, epoch,
                epoch, source.current(), source.pending(), model, animation,
                source.sourceStep(), source.sourceUpdate(), source.frame(),
                source.rate(), source.terminalObserved(),
                source.firstTerminalSourceStep(), source.rawStartRetained(),
                source.rawStartRetained() ? epoch : 0, source.disposition(),
                source.publicationGameTick(), source.publicationEntityTick());
    }

    private static SourceJumpAuthoritySnapshot invalidated(
            String unit,
            UUID driver,
            long epoch,
            int sourceStep) {
        return new SourceJumpAuthoritySnapshot(
                SourceJumpAuthoritySnapshot.SCHEMA_VERSION, false,
                unit, driver, epoch, 0,
                SourceJumpActionRuntime.UNKNOWN, SourceJumpActionRuntime.UNKNOWN,
                "0209", "0622", sourceStep, 0, 0, 0,
                false, -1, false, 0, "invalidated", 101, 21);
    }
}
