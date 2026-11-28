package dev.capsulearena.combat;

import java.util.Objects;

/**
 * Server-owned original hurt-state record.
 *
 * <p>The state and its timestamp are separate source fields. Producers must
 * therefore declare timestamp ownership explicitly; changing the state never
 * invents a timestamp by itself.
 */
public final class SourceServerHurtRecord {
    public enum TimestampWrite {
        KEEP,
        WRITE_VALUE,
        CLEAR
    }

    public record Snapshot(int stateRaw, int sinceSeconds) {}

    private int stateRaw = 1;
    private int sinceSeconds;

    public SourceServerHurtRecord() {}

    public Snapshot snapshot() {
        return new Snapshot(stateRaw, sinceSeconds);
    }

    /**
     * Restores persisted or source-test bytes verbatim. Unlike active writes,
     * restore also accepts opaque native states outside the playable 1..7
     * range so the complete native watchdog corpus can be replayed.
     */
    public void restore(Snapshot snapshot) {
        Snapshot value = Objects.requireNonNull(snapshot, "snapshot");
        stateRaw = value.stateRaw();
        sinceSeconds = value.sinceSeconds();
    }

    public void writeState(int raw, TimestampWrite timestampWrite, int value) {
        if (raw < 1 || raw > 7) {
            throw new IllegalArgumentException("hurt state must be in 1..7: " + raw);
        }
        TimestampWrite write = Objects.requireNonNull(timestampWrite, "timestampWrite");
        stateRaw = raw;
        switch (write) {
            case KEEP -> {
                // The producer does not own the timestamp.
            }
            case WRITE_VALUE -> sinceSeconds = value;
            case CLEAR -> sinceSeconds = 0;
        }
    }

    /** Current-server request 0x54F: NORMAL changes +9 and preserves +0x30. */
    public void clientNormalRequest() {
        writeState(1, TimestampWrite.KEEP, 0);
    }

    public boolean consumeWatchdog(int nowSeconds) {
        if (!SourceServerHurtWatchdog.restoresNormal(stateRaw, sinceSeconds, nowSeconds)) {
            return false;
        }
        writeState(1, TimestampWrite.CLEAR, 0);
        return true;
    }
}
