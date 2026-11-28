package dev.capsulearena.movement;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceJumpAuthorityBatchTest {
    private static final UUID PILOT =
            UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test void threePostJumpSamplesPreserveTerminalForPresentation() {
        var terminal = live(13, 12, 15.0f, true, true, 7);
        var promoted = live(14, 12, 15.0f, true, true, 7);
        var released = live(15, 0, 0.0f, true, false, 0);
        var latest = live(15, 0, 0.0f, true, false, 0);
        var batch = SourceJumpAuthorityBatch.of(
                latest, List.of(terminal, promoted, released));

        assertSameState(terminal, batch.presentation(-1.0f));
        assertSameState(terminal, batch.presentation(0.32f));
        assertSameState(promoted, batch.presentation(0.34f));
        assertSameState(released, batch.presentation(0.67f));
        assertSameState(released, batch.presentation(0.999f));
        assertSameState(latest, batch.presentation(1.0f));
        assertThrows(IllegalArgumentException.class,
                () -> batch.presentation(Float.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> batch.presentation(Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class,
                () -> batch.presentation(Float.NEGATIVE_INFINITY));
    }

    @Test void emptyHistoryPresentsLatestWithoutPrediction() {
        var latest = live(15, 0, 0.0f, true, false, 0);
        var batch = SourceJumpAuthorityBatch.of(latest, List.of());
        assertEquals(latest, batch.presentation(0.0f));
        assertEquals(latest, batch.presentation(0.5f));
        assertEquals(latest, batch.presentation(1.0f));
    }

    @Test void boundedJsonRoundTripsThroughStrictSnapshotDecoder() {
        var terminal = withPublication(
                live(13, 12, 15.0f, true, true, 7), 99, 19);
        var latest = live(15, 0, 0.0f, true, false, 0);
        var batch = SourceJumpAuthorityBatch.of(latest,
                List.of(live(13, 12, 15.0f, true, true, 7),
                        live(14, 12, 15.0f, true, true, 7), latest),
                terminal);
        String encoded = batch.encode();
        assertTrue(encoded.getBytes(StandardCharsets.UTF_8).length
                <= SourceJumpAuthorityBatch.MAX_SERIALIZED_BYTES);
        assertEquals(batch, SourceJumpAuthorityBatch.decode(encoded));
        assertEquals(terminal, SourceJumpAuthorityBatch.decode(encoded).terminal());

        String unknownLatestField = encoded.replaceFirst(
                "\"latest\":\\{", "\"latest\":{\"unknown\":1,");
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthorityBatch.decode(unknownLatestField));
    }

    @Test void stickyTerminalIsRealHistoryButNeedNotSharePublicationTick() {
        var latest = live(18, 12, 15.0f, true, false, 0);
        var terminal = withPublication(
                live(13, 12, 15.0f, true, true, 7), 97, 17);
        var batch = new SourceJumpAuthorityBatch(latest, List.of(), terminal);
        assertEquals(terminal, batch.terminal());
        assertEquals(latest, batch.presentation(0.5f));
        assertNull(new SourceJumpAuthorityBatch(latest, List.of()).terminal());
    }

    @Test void stickyTerminalRejectsInventedOrCrossedHistory() {
        var latest = live(18, 12, 15.0f, true, false, 0);
        var terminal = live(13, 12, 15.0f, true, true, 7);
        assertThrows(IllegalArgumentException.class,
                () -> new SourceJumpAuthorityBatch(
                        latest, List.of(),
                        withOwner(terminal, "10002", PILOT, 7)));
        assertThrows(IllegalArgumentException.class,
                () -> new SourceJumpAuthorityBatch(
                        latest, List.of(),
                        withOwner(terminal, "10001", PILOT, 8)));
        assertThrows(IllegalArgumentException.class,
                () -> new SourceJumpAuthorityBatch(
                        latest, List.of(),
                        withPresentation(terminal, "9999", "0622")));
        assertThrows(IllegalArgumentException.class,
                () -> new SourceJumpAuthorityBatch(
                        latest, List.of(),
                        withPresentation(terminal, "0209", "9999")));
        assertThrows(IllegalArgumentException.class,
                () -> new SourceJumpAuthorityBatch(
                        latest, List.of(),
                        live(15, 0, 0.0f, true, false, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> new SourceJumpAuthorityBatch(
                        latest, List.of(),
                        live(12, 12, 14.0f, false, true, 7)));
        assertThrows(IllegalArgumentException.class,
                () -> new SourceJumpAuthorityBatch(
                        latest, List.of(),
                        live(19, 12, 15.0f, true, true, 7)));
        var unavailable = unavailable(18, 7);
        assertThrows(IllegalArgumentException.class,
                () -> new SourceJumpAuthorityBatch(
                        unavailable, List.of(), unavailable));
    }

    @Test void rejectsCrossedIdentityEpochPublicationAndOrdering() {
        var latest = live(15, 0, 0.0f, true, false, 0);
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthorityBatch.of(
                        latest, List.of(withOwner(live(14, 12, 15.0f, true, true, 7),
                                "10002", PILOT, 7))));
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthorityBatch.of(
                        latest, List.of(withOwner(live(14, 12, 15.0f, true, true, 7),
                                "10001", PILOT, 8))));
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthorityBatch.of(
                        latest, List.of(withPublication(
                                live(14, 12, 15.0f, true, true, 7), 101, 20))));
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthorityBatch.of(
                        latest, List.of(
                                live(14, 12, 15.0f, true, true, 7),
                                live(13, 12, 15.0f, true, true, 7))));
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthorityBatch.of(
                        latest, List.of(live(16, 1, 1.0f, true, false, 0))));
    }

    @Test void unavailableSamplesRemainLegalOnlyInsideTheSameAuthority() {
        var terminal = live(13, 12, 15.0f, true, true, 7);
        var unavailable = unavailable(13, 7);
        var batch = SourceJumpAuthorityBatch.of(
                unavailable, List.of(terminal));
        assertTrue(batch.samples().getFirst().available());
        assertEquals(unavailable, batch.presentation(0.0f));
        assertEquals(unavailable, batch.presentation(0.5f));
        assertEquals(unavailable, batch.presentation(1.0f));

        var unavailableHistory = SourceJumpAuthorityBatch.of(
                unavailable, List.of(unavailable));
        assertFalse(unavailableHistory.samples().getFirst().available());

        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthorityBatch.of(
                        unavailable,
                        List.of(withOwner(unavailable, "10002", PILOT, 7))));
    }

    @Test void decoderRejectsOversizeUnknownCoercedAndExcessHistory() {
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthorityBatch.decode(
                        "x".repeat(SourceJumpAuthorityBatch.MAX_SERIALIZED_BYTES + 1)));
        String encoded = SourceJumpAuthorityBatch.of(
                live(15, 0, 0.0f, true, false, 0), List.of()).encode();
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthorityBatch.decode(
                        encoded.substring(0, encoded.length() - 1) + ",\"unknown\":1}"));
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthorityBatch.decode(
                        encoded.replace("\"schemaVersion\":2",
                                "\"schemaVersion\":\"2\"")));
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthorityBatch.decode(
                        encoded.replace("\"terminal\":null",
                                "\"terminal\":0")));
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthorityBatch.of(
                        live(15, 0, 0.0f, true, false, 0),
                        List.of(
                                live(12, 12, 14.0f, false, true, 7),
                                live(13, 12, 15.0f, true, true, 7),
                                live(14, 12, 15.0f, true, true, 7),
                                live(15, 0, 0.0f, true, false, 0))));
    }

    private static SourceJumpAuthoritySnapshot live(
            int sourceStep,
            int sourceUpdate,
            float frame,
            boolean terminal,
            boolean rawStartRetained,
            long dispatchHandle) {
        int current = sourceStep == 13
                ? SourceJumpActionRuntime.START : SourceJumpActionRuntime.JUMP;
        int pending = sourceStep == 13
                ? SourceJumpActionRuntime.JUMP : SourceJumpActionRuntime.UNKNOWN;
        return new SourceJumpAuthoritySnapshot(
                SourceJumpAuthoritySnapshot.SCHEMA_VERSION, true,
                "10001", PILOT, 7, 7, current, pending,
                "0209", "0622", sourceStep, sourceUpdate, frame, 2.64f,
                terminal, terminal ? 13 : -1, rawStartRetained, dispatchHandle,
                "source-jump-authority-sample", 100, 20);
    }

    private static SourceJumpAuthoritySnapshot unavailable(
            int sourceStep,
            long epoch) {
        return new SourceJumpAuthoritySnapshot(
                SourceJumpAuthoritySnapshot.SCHEMA_VERSION, false,
                "10001", PILOT, epoch, 0,
                SourceJumpActionRuntime.UNKNOWN, SourceJumpActionRuntime.UNKNOWN,
                "", "", sourceStep, 0, 0, 0, false, -1, false, 0,
                "source-jump-unavailable", 100, 20);
    }

    private static SourceJumpAuthoritySnapshot withOwner(
            SourceJumpAuthoritySnapshot source,
            String unit,
            UUID driver,
            long epoch) {
        return new SourceJumpAuthoritySnapshot(
                source.schemaVersion(), source.available(), unit, driver, epoch,
                source.handle(), source.current(), source.pending(), source.model(),
                source.animation(), source.sourceStep(), source.sourceUpdate(),
                source.frame(), source.rate(), source.terminalObserved(),
                source.firstTerminalSourceStep(), source.rawStartRetained(),
                source.dispatchHandle(), source.disposition(),
                source.publicationGameTick(), source.publicationEntityTick());
    }

    private static SourceJumpAuthoritySnapshot withPublication(
            SourceJumpAuthoritySnapshot source,
            long gameTick,
            int entityTick) {
        return new SourceJumpAuthoritySnapshot(
                source.schemaVersion(), source.available(), source.unit(),
                source.driver(), source.epoch(), source.handle(), source.current(),
                source.pending(), source.model(), source.animation(),
                source.sourceStep(), source.sourceUpdate(), source.frame(),
                source.rate(), source.terminalObserved(),
                source.firstTerminalSourceStep(), source.rawStartRetained(),
                source.dispatchHandle(), source.disposition(), gameTick, entityTick);
    }

    private static SourceJumpAuthoritySnapshot withPresentation(
            SourceJumpAuthoritySnapshot source,
            String model,
            String animation) {
        return new SourceJumpAuthoritySnapshot(
                source.schemaVersion(), source.available(), source.unit(),
                source.driver(), source.epoch(), source.handle(), source.current(),
                source.pending(), model, animation, source.sourceStep(),
                source.sourceUpdate(), source.frame(), source.rate(),
                source.terminalObserved(), source.firstTerminalSourceStep(),
                source.rawStartRetained(), source.dispatchHandle(),
                source.disposition(), source.publicationGameTick(),
                source.publicationEntityTick());
    }

    private static void assertSameState(
            SourceJumpAuthoritySnapshot expected,
            SourceJumpAuthoritySnapshot actual) {
        assertEquals(expected, actual);
    }
}
