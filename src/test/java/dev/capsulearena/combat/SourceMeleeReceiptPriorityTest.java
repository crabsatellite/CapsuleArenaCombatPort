package dev.capsulearena.combat;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceMeleeReceiptPriorityTest {
    @Test void collisionMessageWinsWhenOneReceiptAlsoContainsContinuationMessage() {
        var messages = List.of(
                new SourceActionTiming.Message(7, 3, 0, 2),
                new SourceActionTiming.Message(7, 3, 1, 1));
        assertEquals(1, AttackFSM.selectMeleeReceiptMessage(messages));
        var decision = AttackFSM.decideMeleeReceipt(
                messages, false, true, false, 0,
                true, false, 0, 5);
        assertTrue(decision.runHitScan());
        assertFalse(decision.message2Latched(),
                "message2 is not consumed after message1 wins the receipt");
        assertFalse(decision.continueNow());
    }

    @Test void messageTwoAndEmptyReceiptRemainDistinct() {
        assertEquals(2, AttackFSM.selectMeleeReceiptMessage(List.of(
                new SourceActionTiming.Message(7, 3, 0, 2))));
        assertEquals(0, AttackFSM.selectMeleeReceiptMessage(List.of()));
    }

    @Test void noHitMessageTwoCanOpenAndConsumeTheCurrentInputInTheSameSourceUpdate() {
        var decision = AttackFSM.decideMeleeReceipt(List.of(
                        new SourceActionTiming.Message(7, 3, 0, 2)),
                false, true, false, 0,
                true, false, 0, 5);
        assertFalse(decision.runHitScan());
        assertTrue(decision.message2Latched());
        assertEquals(19, decision.continuationSourceUpdatesRemaining(),
                "BaseMelee ages the newly opened twenty-update window once");
        assertTrue(decision.continueNow());
    }

    @Test void earlyCommandIsNotBufferedUntilAWindowAppears() {
        var decision = AttackFSM.decideMeleeReceipt(
                List.of(), false, true, false, 0,
                true, false, 0, 5);
        assertEquals(0, decision.continuationSourceUpdatesRemaining());
        assertFalse(decision.continueNow());
        assertFalse(decision.release());
    }

    @Test void terminalReceiptOpensOnceThenTheClearedHandleOnlyAgesIt() {
        var terminal = AttackFSM.decideMeleeReceipt(
                List.of(), true, true, false, 0,
                false, false, 1, 5);
        assertFalse(terminal.rawHandleArmed());
        assertEquals(19, terminal.continuationSourceUpdatesRemaining());
        var repeated = AttackFSM.decideMeleeReceipt(
                List.of(), true, terminal.rawHandleArmed(),
                terminal.message2Latched(),
                terminal.continuationSourceUpdatesRemaining(),
                false, false, 1, 5);
        assertEquals(18, repeated.continuationSourceUpdatesRemaining(),
                "a repeated terminal flag cannot reopen a cleared +224 handle");
        assertFalse(repeated.continueNow());
    }

    @Test void baseExpiryAndFinalTerminalReleaseBeforeContinuation() {
        var expired = AttackFSM.decideMeleeReceipt(
                List.of(), false, false, false, 1,
                true, false, 2, 5);
        assertTrue(expired.release());
        assertFalse(expired.continueNow());
        var finalTerminal = AttackFSM.decideMeleeReceipt(
                List.of(), true, true, false, 0,
                true, false, 4, 5);
        assertTrue(finalTerminal.release());
        assertFalse(finalTerminal.continueNow());
    }
}
