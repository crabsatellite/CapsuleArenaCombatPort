package dev.capsulearena.movement;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Literal ANI completion clock: 30 fps animation on 60 Hz source updates. */
public final class SourceMovementPhaseClock {
    private int terminal = -1;
    private double frame;

    public void reset(int terminalFrame) {
        if (terminalFrame < -1) throw new IllegalArgumentException("Invalid ANI terminal");
        terminal = terminalFrame;
        frame = 0;
    }

    public boolean bound() { return terminal >= 0; }
    public int terminal() { return terminal; }
    public double frame() { return frame; }

    public boolean advance(float liveRate) {
        if (!bound() || !Float.isFinite(liveRate) || liveRate <= 0) {
            throw new IllegalStateException("Invalid/unbound movement ANI clock");
        }
        frame += liveRate * .5;
        return frame >= terminal;
    }

    /** ANI byte +5 is the final inclusive frame, not a Minecraft duration. */
    public static int terminalFrame(byte[] header) {
        if (header.length < 13 || header[0] != 'Z' || header[1] != 'O'
                || header[2] != 'A' || header[3] != 0) {
            throw new IllegalArgumentException("Invalid movement ANI header");
        }
        int names = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt(8);
        if (names < 0 || names % 256 != 0) throw new IllegalArgumentException("Invalid ANI name table");
        return Byte.toUnsignedInt(header[5]);
    }
}
