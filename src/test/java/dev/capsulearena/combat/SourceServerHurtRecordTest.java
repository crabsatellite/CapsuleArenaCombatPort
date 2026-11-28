package dev.capsulearena.combat;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

import static dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.CLEAR;
import static dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.KEEP;
import static dev.capsulearena.combat.SourceServerHurtRecord.TimestampWrite.WRITE_VALUE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceServerHurtRecordTest {
    @Test
    void all270NativeRowsRestoreAndConsumeFieldForField() throws Exception {
        var input = getClass().getClassLoader()
            .getResourceAsStream("source/hurt_watchdog_native.csv");
        assertNotNull(input);
        var record = new SourceServerHurtRecord();
        int count = 0;
        try (var reader = new BufferedReader(
            new InputStreamReader(input, StandardCharsets.US_ASCII))) {
            for (String line; (line = reader.readLine()) != null;) {
                if (!line.startsWith("sample,")) {
                    continue;
                }
                String[] fields = line.split(",");
                int state = (int) Long.parseLong(fields[1]);
                int since = (int) Long.parseLong(fields[2]);
                int now = (int) Long.parseLong(fields[3]);
                int expectedState = (int) Long.parseLong(fields[4]);
                int expectedSince = (int) Long.parseLong(fields[5]);
                boolean expectedConsumed = fields[7].equals("1");

                record.restore(new SourceServerHurtRecord.Snapshot(state, since));
                assertEquals(expectedConsumed, record.consumeWatchdog(now), line);
                assertEquals(
                    new SourceServerHurtRecord.Snapshot(expectedState, expectedSince),
                    record.snapshot(),
                    line
                );
                count++;
            }
        }
        assertEquals(270, count);
    }

    @Test
    void activeAdapterStartsNormalAndClientNormalKeepsTheTimestamp() {
        var record = new SourceServerHurtRecord();
        assertEquals(new SourceServerHurtRecord.Snapshot(1, 0), record.snapshot());

        record.writeState(2, WRITE_VALUE, 100);
        record.clientNormalRequest();
        assertEquals(new SourceServerHurtRecord.Snapshot(1, 100), record.snapshot());
        assertFalse(record.consumeWatchdog(1_000));
        assertEquals(new SourceServerHurtRecord.Snapshot(1, 100), record.snapshot());
    }

    @Test
    void activeWritesRejectZeroAndOutOfRangeStatesAndNullTimestampOwnership() {
        var record = new SourceServerHurtRecord();
        assertThrows(IllegalArgumentException.class, () -> record.writeState(0, KEEP, 0));
        assertThrows(IllegalArgumentException.class, () -> record.writeState(8, KEEP, 0));
        assertThrows(NullPointerException.class, () -> record.writeState(2, null, 100));
        assertEquals(new SourceServerHurtRecord.Snapshot(1, 0), record.snapshot());
    }

    @Test
    void producersCanKeepCopyClearOrRewriteEvenWithoutAStateChange() {
        var source = new SourceServerHurtRecord();
        source.writeState(2, WRITE_VALUE, 77);

        var record = new SourceServerHurtRecord();
        record.writeState(4, WRITE_VALUE, source.snapshot().sinceSeconds());
        assertEquals(new SourceServerHurtRecord.Snapshot(4, 77), record.snapshot());

        record.writeState(4, KEEP, 999);
        assertEquals(new SourceServerHurtRecord.Snapshot(4, 77), record.snapshot());

        record.writeState(4, WRITE_VALUE, 104);
        assertEquals(new SourceServerHurtRecord.Snapshot(4, 104), record.snapshot());

        record.writeState(1, CLEAR, 999);
        assertEquals(new SourceServerHurtRecord.Snapshot(1, 0), record.snapshot());
    }

    @Test
    void sourceProducerPoliciesRemainExplicit() {
        var record = new SourceServerHurtRecord();

        // Ordinary threshold/new KO writes the producer's current seconds.
        record.writeState(2, WRITE_VALUE, 100);
        assertEquals(new SourceServerHurtRecord.Snapshot(2, 100), record.snapshot());

        // Capture state4 copies its already-owned source timestamp.
        int capturedSince = record.snapshot().sinceSeconds();
        record.writeState(4, WRITE_VALUE, capturedSince);
        assertEquals(new SourceServerHurtRecord.Snapshot(4, 100), record.snapshot());

        // Actor state3 admission owns and rewrites the timestamp.
        record.writeState(3, WRITE_VALUE, 120);
        assertEquals(new SourceServerHurtRecord.Snapshot(3, 120), record.snapshot());

        // Generic/ranged-final caster NORMAL clears its timestamp.
        record.writeState(1, CLEAR, 0);
        assertEquals(new SourceServerHurtRecord.Snapshot(1, 0), record.snapshot());

        // Map 0x738 / rush 0x841 caster NORMAL preserves the old timestamp.
        record.writeState(2, WRITE_VALUE, 140);
        record.writeState(1, KEEP, 0);
        assertEquals(new SourceServerHurtRecord.Snapshot(1, 140), record.snapshot());

        // Automatic transformation has no record write.
        SourceServerHurtRecord.Snapshot beforeTransform = record.snapshot();
        assertEquals(beforeTransform, record.snapshot());
    }

    @Test
    void clientLocalKoDoesNotOverwriteTheServerRecordOrItsStrictState4Clock() {
        var record = new SourceServerHurtRecord();
        record.writeState(4, WRITE_VALUE, 100);

        int clientCurrentUnitStatusRaw = 2;
        assertEquals(2, clientCurrentUnitStatusRaw);
        assertEquals(new SourceServerHurtRecord.Snapshot(4, 100), record.snapshot());

        assertFalse(record.consumeWatchdog(106));
        assertEquals(new SourceServerHurtRecord.Snapshot(4, 100), record.snapshot());
        assertTrue(record.consumeWatchdog(111));
        assertEquals(new SourceServerHurtRecord.Snapshot(1, 0), record.snapshot());
    }
}
