package dev.capsulearena.movement;

import java.util.Objects;
import java.util.UUID;

/**
 * Draw-only adapter for a replicated Jump authority batch. It never advances
 * the source clock: it only preserves one real terminal history sample until
 * the renderer confirms that exact ANI/frame was drawn.
 */
public final class SourceJumpPresentationCursor {
    private SourceJumpAuthorityBatch batch;
    private SourceJumpAuthoritySnapshot pendingTerminal;
    private SourceJumpAuthoritySnapshot offered;
    private SourceJumpAuthoritySnapshot lastAcknowledged;
    private SourceJumpAuthoritySnapshot nonRetainedFloor;
    private String unit = "";
    private UUID driver;
    private long epoch = Long.MIN_VALUE;
    private int terminalFrame = -1;
    private int handledTerminalSourceStep = -1;
    private boolean terminalClosed;

    public void accept(SourceJumpAuthorityBatch next, int nextTerminalFrame) {
        Objects.requireNonNull(next, "Jump authority batch is required");
        SourceJumpAuthoritySnapshot latest = next.latest();
        if (nextTerminalFrame < -1
                || latest.available() && nextTerminalFrame < 0)
            throw new IllegalArgumentException("Jump terminal frame cannot be negative");

        boolean newAuthority = epoch == Long.MIN_VALUE
                || epoch != latest.epoch()
                || !unit.equals(latest.unit())
                || !Objects.equals(driver, latest.driver());
        if (latest.available() && !newAuthority && terminalFrame >= 0
                && terminalFrame != nextTerminalFrame) {
            throw new IllegalArgumentException(
                    "one Jump authority epoch cannot change its terminal frame");
        }
        if (latest.available()) {
            for (SourceJumpAuthoritySnapshot sample : next.samples()) {
                if (sample.available()
                        && !samePresentationAuthority(sample, latest))
                    throw new IllegalArgumentException(
                            "Jump presentation history crosses model or animation");
            }
            if (next.terminal() != null
                    && !samePresentationAuthority(next.terminal(), latest))
                throw new IllegalArgumentException(
                        "sticky Jump terminal crosses model or animation");
            if (!newAuthority && pendingTerminal != null
                    && !samePresentationAuthority(pendingTerminal, latest))
                throw new IllegalArgumentException(
                        "a pending Jump terminal must be discarded before model or animation changes");
        }

        if (newAuthority) {
            pendingTerminal = null;
            lastAcknowledged = null;
            nonRetainedFloor = null;
            handledTerminalSourceStep = -1;
            terminalClosed = false;
            unit = latest.unit();
            driver = latest.driver();
            epoch = latest.epoch();
        }
        batch = next;
        terminalFrame = nextTerminalFrame;
        offered = null;
        if (!latest.available()) {
            pendingTerminal = null;
            lastAcknowledged = null;
            nonRetainedFloor = null;
            handledTerminalSourceStep = -1;
            terminalClosed = true;
            return;
        }
        if (pendingTerminal == null && !terminalClosed) {
            for (SourceJumpAuthoritySnapshot sample : next.samples()) {
                if (naturalTerminal(sample)
                        && (lastAcknowledged == null
                        || sample.sourceStep() > lastAcknowledged.sourceStep())) {
                    pendingTerminal = sample;
                    break;
                }
            }
            if (pendingTerminal == null && next.terminal() != null
                    && naturalTerminal(next.terminal())
                    && (lastAcknowledged == null
                    || next.terminal().sourceStep()
                    > lastAcknowledged.sourceStep()))
                pendingTerminal = next.terminal();
        }
    }

    public SourceJumpAuthoritySnapshot sample(float partialTick) {
        if (batch == null)
            throw new IllegalStateException("no Jump authority batch was accepted");
        if (!Float.isFinite(partialTick))
            throw new IllegalArgumentException(
                    "Jump presentation partial tick must be finite");
        SourceJumpAuthoritySnapshot latest = batch.latest();
        if (!latest.available()) {
            offered = null;
            return latest;
        }

        SourceJumpAuthoritySnapshot selected = batch.presentation(partialTick);
        if (lastAcknowledged != null
                && samePresentationAuthority(selected, lastAcknowledged)
                && selected.sourceStep() < lastAcknowledged.sourceStep())
            selected = lastAcknowledged;
        if (pendingTerminal != null
                && samePresentationAuthority(selected, pendingTerminal)
                && selected.sourceStep() >= pendingTerminal.sourceStep())
            selected = pendingTerminal;
        else {
            if (nonRetainedFloor != null
                    && samePresentationAuthority(selected, nonRetainedFloor)
                    && selected.sourceStep() < nonRetainedFloor.sourceStep())
                selected = nonRetainedFloor;
            else if (terminalClosed && handledTerminalSourceStep >= 0
                    && samePresentationAuthority(selected, latest)
                    && selected.sourceStep() <= handledTerminalSourceStep
                    && latest.sourceStep() > handledTerminalSourceStep)
                selected = latest;
        }
        if (!selected.rawStartRetained()
                && (nonRetainedFloor == null
                || !samePresentationAuthority(selected, nonRetainedFloor)
                || selected.sourceStep() >= nonRetainedFloor.sourceStep()))
            nonRetainedFloor = selected;

        offered = selected.available() ? selected : null;
        return selected;
    }

    public void acknowledge(SourceJumpAuthoritySnapshot drawn) {
        Objects.requireNonNull(drawn, "drawn Jump snapshot is required");
        if (!drawn.available())
            throw new IllegalArgumentException("an unavailable Jump snapshot cannot be drawn");
        if (offered == null)
            throw new IllegalStateException("no Jump presentation sample was offered");
        if (!unit.equals(drawn.unit()) || !Objects.equals(driver, drawn.driver())
                || epoch != drawn.epoch())
            throw new IllegalArgumentException("drawn Jump snapshot has the wrong owner or epoch");
        if (!offered.model().equals(drawn.model())
                || !offered.animation().equals(drawn.animation()))
            throw new IllegalArgumentException("drawn Jump snapshot has the wrong model or animation");
        if (!offered.equals(drawn))
            throw new IllegalArgumentException("drawn Jump snapshot was not the offered sample");
        if (lastAcknowledged != null
                && sameAuthority(drawn, lastAcknowledged)
                && drawn.sourceStep() < lastAcknowledged.sourceStep())
            throw new IllegalArgumentException("drawn Jump snapshot regresses the acknowledged source step");

        lastAcknowledged = drawn;
        if (pendingTerminal != null && pendingTerminal.equals(drawn)
                || naturalTerminal(drawn)) {
            pendingTerminal = null;
            terminalClosed = true;
            handledTerminalSourceStep = Math.max(
                    handledTerminalSourceStep, drawn.sourceStep());
            // Closing a terminal must fence the whole retained portion, even
            // when the next actual draw is after partialTick rollover and no
            // intervening sample(.9) ever selected the release.
            var latest=batch.latest();
            if(latest.available()&&!latest.rawStartRetained()
                    &&samePresentationAuthority(drawn,latest)
                    &&latest.sourceStep()>drawn.sourceStep())nonRetainedFloor=latest;
        }
        offered = null;
    }

    public void discardPendingTerminal() {
        terminalClosed = true;
        if (pendingTerminal != null) {
            handledTerminalSourceStep = Math.max(
                    handledTerminalSourceStep, pendingTerminal.sourceStep());
            if (pendingTerminal.equals(offered)) offered = null;
            pendingTerminal = null;
        }
    }

    private boolean naturalTerminal(SourceJumpAuthoritySnapshot snapshot) {
        return snapshot.available()
                && snapshot.rawStartRetained()
                && snapshot.terminalObserved()
                && Float.compare(snapshot.frame(), terminalFrame) == 0;
    }

    private static boolean sameAuthority(
            SourceJumpAuthoritySnapshot left,
            SourceJumpAuthoritySnapshot right) {
        return left.epoch() == right.epoch()
                && left.unit().equals(right.unit())
                && Objects.equals(left.driver(), right.driver());
    }

    private static boolean samePresentationAuthority(
            SourceJumpAuthoritySnapshot left,
            SourceJumpAuthoritySnapshot right) {
        return sameAuthority(left, right)
                && left.model().equals(right.model())
                && left.animation().equals(right.animation());
    }
}
