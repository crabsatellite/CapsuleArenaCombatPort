package dev.capsulearena.tools.convert;

import dev.combatcontent.protocol.AudioDocument;
import dev.combatcontent.protocol.ContentId;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Offline RIFF PCM import. No resampling, mixing, trimming, gain, decoder or timeline shift. */
public final class WaveAudioConverter {
    public static final int MAX_SOURCE_BYTES = 32 * 1024 * 1024;
    public record Result(AudioDocument audio, int sourceBits, int dataOffset, int sourceDataBytes) { }
    private WaveAudioConverter() { }

    public static Result convert(ContentId id, byte[] source) {
        if (source.length < 44 || source.length > MAX_SOURCE_BYTES) throw bad("WAVE byte budget");
        var bytes = ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN);
        if (bytes.getInt(0) != 0x46464952 || bytes.getInt(8) != 0x45564157
                || Integer.toUnsignedLong(bytes.getInt(4)) + 8 != source.length) throw bad("exact RIFF/WAVE extent required");
        int offset = 12, channels = 0, rate = 0, bits = 0, dataOffset = -1, dataBytes = 0;
        boolean format = false;
        while (offset < source.length) {
            if (source.length - offset < 8) throw bad("truncated WAVE chunk header");
            int tag = bytes.getInt(offset);
            long count = Integer.toUnsignedLong(bytes.getInt(offset + 4));
            long end = offset + 8L + count, padded = end + (count & 1);
            if (padded > source.length) throw bad("WAVE chunk exceeds source");
            if (tag == 0x20746d66) {
                if (format || count < 16) throw bad("duplicate or short WAVE format");
                format = true;
                if (Short.toUnsignedInt(bytes.getShort(offset + 8)) != 1) throw bad("only integer PCM WAVE is supported");
                channels = Short.toUnsignedInt(bytes.getShort(offset + 10));
                rate = bytes.getInt(offset + 12);
                int byteRate = bytes.getInt(offset + 16), align = Short.toUnsignedInt(bytes.getShort(offset + 20));
                bits = Short.toUnsignedInt(bytes.getShort(offset + 22));
                if ((channels != 1 && channels != 2) || (bits != 8 && bits != 16) || rate < 8000 || rate > 192000
                        || align != channels * bits / 8 || byteRate != rate * align) throw bad("unsupported or inconsistent PCM layout");
            } else if (tag == 0x61746164) {
                if (dataOffset != -1) throw bad("multiple WAVE data chunks are unsupported");
                dataOffset = offset + 8;
                dataBytes = (int) count;
            }
            offset = (int) padded;
        }
        if (!format || dataOffset == -1 || dataBytes == 0 || dataBytes % (channels * bits / 8) != 0
                || (long) dataBytes * 16 / bits > AudioDocument.MAX_PCM_BYTES) throw bad("missing, partial or oversized PCM frames");
        byte[] pcm;
        if (bits == 16) pcm = Arrays.copyOfRange(source, dataOffset, dataOffset + dataBytes);
        else {
            pcm = new byte[dataBytes * 2];
            // WAVE PCM8 is unsigned. Shift by eight preserves its exact normalized value.
            for (int i = 0; i < dataBytes; i++) pcm[2 * i + 1] = (byte) (Byte.toUnsignedInt(source[dataOffset + i]) - 128);
        }
        return new Result(new AudioDocument(id, rate, channels, pcm), bits, dataOffset, dataBytes);
    }

    private static IllegalArgumentException bad(String message) { return new IllegalArgumentException(message); }
}
