package dev.capsulearena.movement;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceJumpAuthoritySnapshotTest {
    private static final UUID PILOT =
            UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test void completeRuntimeStateRoundTripsAsOneBoundedPublication() {
        var runtime = new SourceJumpActionRuntime.Snapshot(
                7, 7, SourceJumpActionRuntime.START, SourceJumpActionRuntime.JUMP,
                "10001", PILOT, "0209", "0622", 12, 15, 2.64f,
                true, "source-jump-matching-Start-terminal", 13, 7, true, 12);
        var authority = SourceJumpAuthoritySnapshot.fromRuntime(runtime, 1359774, 23);
        String encoded = authority.encode();
        assertTrue(encoded.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                <= SourceJumpAuthoritySnapshot.MAX_SERIALIZED_BYTES);
        assertEquals(authority, SourceJumpAuthoritySnapshot.decode(encoded));
        assertEquals(12, authority.firstTerminalSourceStep());
        assertEquals(SourceJumpActionRuntime.JUMP, authority.effectiveState());
    }

    @Test void landingAndTheStateItRequestsPublishAsTheirOwnEpoch() {
        var landing = new SourceJumpActionRuntime.Snapshot(
                9, 9, SourceJumpActionRuntime.LANDING, 0,
                "10001", PILOT, "0209", "0624", 3, 3, 1f,
                false, "source-jump-landing", 20, 9, false, -1);
        var requested = new SourceJumpActionRuntime.Snapshot(
                9, 9, SourceJumpActionRuntime.LANDING, SourceJumpActionRuntime.GROUND,
                "10001", PILOT, "0209", "0624", 12, 12, 1f,
                false, "source-jump-landing-receipt", 29, 9, false, -1);
        for (var runtime : new SourceJumpActionRuntime.Snapshot[]{landing, requested}) {
            var authority = SourceJumpAuthoritySnapshot.fromRuntime(runtime, 1359790, 30);
            assertTrue(authority.available());
            assertEquals(runtime.effectiveState(), authority.effectiveState());
            assertEquals(authority, SourceJumpAuthoritySnapshot.decode(authority.encode()));
        }
        assertThrows(IllegalArgumentException.class, () -> SourceJumpAuthoritySnapshot.fromRuntime(
                new SourceJumpActionRuntime.Snapshot(9, 9, SourceJumpActionRuntime.LANDING, 0,
                        "10001", PILOT, "0209", "0624", 3, 3, 1f,
                        true, "source-jump-landing", 20, 9, false, 12), 1359790, 30),
                "a Start terminal is not published with the landing");
    }

    @Test void boundUnavailablePublicationClearsWithoutBorrowingPredictedState() {
        var unavailable = SourceJumpAuthoritySnapshot.unavailable(
                "10001", PILOT, 8, "owner-lost", 1359780, 29);
        assertFalse(unavailable.available());
        assertEquals(SourceJumpActionRuntime.UNKNOWN, unavailable.effectiveState());
        assertTrue(unavailable.boundTo("10001", PILOT));
        assertEquals(unavailable, SourceJumpAuthoritySnapshot.decode(unavailable.encode()));
    }

    @Test void queuedStartIsAvailableBeforeTheRawStartHandleIsRetained() {
        var queued = new SourceJumpActionRuntime.Snapshot(
                7, 7, SourceJumpActionRuntime.UNKNOWN, SourceJumpActionRuntime.START,
                "10001", PILOT, "0209", "0622", 0, 0, 2.64f,
                false, "source-jump-Start-queued", 0, 7, false, -1);
        var authority = SourceJumpAuthoritySnapshot.fromRuntime(queued, 100, 20);
        assertTrue(authority.available());
        assertFalse(authority.rawStartRetained());
        assertEquals(SourceJumpActionRuntime.START, authority.effectiveState());
    }

    @Test void boundRuntimeUnavailableSupportsLookupMissAndInvalidationShapes() {
        var lookupMiss = new SourceJumpActionRuntime.Snapshot(
                3, 0, 0, 0, "10001", PILOT, "", "",
                0, 0, 0, false, "lookup-miss", 0, 0, false, -1);
        var invalidated = new SourceJumpActionRuntime.Snapshot(
                4, 0, 0, 0, "10001", PILOT, "0209", "0622",
                0, 0, 0, false, "owner-lost", 13, 0, false, -1);
        var missingAuthority = SourceJumpAuthoritySnapshot.fromRuntime(lookupMiss, 100, 20);
        var invalidatedAuthority = SourceJumpAuthoritySnapshot.fromRuntime(invalidated, 101, 21);
        assertFalse(missingAuthority.available());
        assertFalse(invalidatedAuthority.available());
        assertEquals(13, invalidatedAuthority.sourceStep());
        assertEquals(0, invalidatedAuthority.sourceUpdate());
        assertEquals(invalidatedAuthority,
                SourceJumpAuthoritySnapshot.decode(invalidatedAuthority.encode()));
    }

    @Test void cacheRejectsOwnerMismatchAndAllOlderAuthorityAxes() {
        var previous = live(8, 8, 10, 9, 100, 20);
        assertEquals(SourceJumpAuthoritySnapshot.CacheStatus.OWNER_MISMATCH,
                live(9, 9, 11, 10, 101, 21)
                        .validateForCache(previous, "10002", PILOT).status());
        assertEquals(SourceJumpAuthoritySnapshot.CacheStatus.STALE_PUBLICATION,
                live(9, 9, 11, 10, 99, 21)
                        .validateForCache(previous, "10001", PILOT).status());
        assertEquals(SourceJumpAuthoritySnapshot.CacheStatus.STALE_EPOCH,
                live(7, 7, 11, 10, 101, 21)
                        .validateForCache(previous, "10001", PILOT).status());
        assertEquals(SourceJumpAuthoritySnapshot.CacheStatus.STALE_SOURCE_STEP,
                live(8, 8, 9, 9, 101, 21)
                        .validateForCache(previous, "10001", PILOT).status());
        assertEquals(SourceJumpAuthoritySnapshot.CacheStatus.STALE_SOURCE_UPDATE,
                live(8, 8, 11, 8, 101, 21)
                        .validateForCache(previous, "10001", PILOT).status());
    }

    @Test void sameTickLaterSourceStepIsAnOrderedPublicationNotAConflict() {
        var previous = live(8, 8, 10, 9, 100, 20);
        var laterStep = live(8, 8, 11, 10, 100, 20);
        var accepted = laterStep.validateForCache(previous, "10001", PILOT);
        assertTrue(accepted.accepted());
        assertTrue(accepted.replace());

        var invalidated = SourceJumpAuthoritySnapshot.fromRuntime(
                new SourceJumpActionRuntime.Snapshot(
                        8, 0, 0, 0, "10001", PILOT, "0209", "0622",
                        0, 0, 0, false, "owner-lost", 12, 0, false, -1),
                100, 20);
        var cleared = invalidated.validateForCache(laterStep, "10001", PILOT);
        assertTrue(cleared.accepted());
        assertTrue(cleared.replace());
    }

    @Test void duplicateIsIdempotentAndNewerUnavailableCanReplaceTheCache() {
        var previous = live(8, 8, 10, 9, 100, 20);
        var duplicate = previous.validateForCache(previous, "10001", PILOT);
        assertTrue(duplicate.accepted());
        assertFalse(duplicate.replace());
        assertEquals(SourceJumpAuthoritySnapshot.CacheStatus.DUPLICATE, duplicate.status());

        var unavailable = SourceJumpAuthoritySnapshot.unavailable(
                "10001", PILOT, 8, "authoritative-invalidated", 101, 21);
        var clear = unavailable.validateForCache(previous, "10001", PILOT);
        assertTrue(clear.accepted());
        assertTrue(clear.replace());
    }

    @Test void decoderRejectsOversizedUnknownAndCoercedFields() {
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthoritySnapshot.decode("x".repeat(
                        SourceJumpAuthoritySnapshot.MAX_SERIALIZED_BYTES + 1)));
        String encoded = live(8, 8, 10, 9, 100, 20).encode();
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthoritySnapshot.decode(
                        encoded.substring(0, encoded.length() - 1) + ",\"unknown\":1}"));
        assertThrows(IllegalArgumentException.class,
                () -> SourceJumpAuthoritySnapshot.decode(
                        encoded.replace("\"sourceStep\":10", "\"sourceStep\":\"10\"")));
    }

    @Test void invalidTerminalAndUnavailableClocksAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new SourceJumpAuthoritySnapshot(
                1, true, "10001", PILOT, 1, 1,
                SourceJumpActionRuntime.START, SourceJumpActionRuntime.UNKNOWN,
                "0209", "0622", 10, 9, 12, 2.64f,
                true, -1, true, 1, "bad-terminal", 100, 20));
        assertThrows(IllegalArgumentException.class, () -> new SourceJumpAuthoritySnapshot(
                1, false, "10001", PILOT, 1, 1,
                0, 0, "", "", 0, 0, 0, 0,
                false, -1, false, 0, "borrowed-clock", 100, 20));
    }

    private static SourceJumpAuthoritySnapshot live(
            long epoch,
            long handle,
            int sourceStep,
            int sourceUpdate,
            long gameTick,
            int entityTick) {
        return new SourceJumpAuthoritySnapshot(
                SourceJumpAuthoritySnapshot.SCHEMA_VERSION, true,
                "10001", PILOT, epoch, handle,
                SourceJumpActionRuntime.START, SourceJumpActionRuntime.UNKNOWN,
                "0209", "0622", sourceStep, sourceUpdate,
                11.88f, 2.64f, false, -1, true, handle,
                "source-jump-Start-admitted", gameTick, entityTick);
    }
}
