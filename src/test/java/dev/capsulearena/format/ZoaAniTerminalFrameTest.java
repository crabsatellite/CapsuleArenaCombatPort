package dev.capsulearena.format;

import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

/** The ANI terminal frame is the int32 at bytes 5..8 (original reader 0x100224C0). */
class ZoaAniTerminalFrameTest {
    private static byte[] clip(int terminalFrame) {
        var out = ByteBuffer.allocate(13 + 256 + 168 + 12).order(ByteOrder.LITTLE_ENDIAN);
        out.put(new byte[]{'Z', 'O', 'A', 0, 3}).putInt(terminalFrame).putInt(1);   // one bone
        byte[] name = "Bip01".getBytes(StandardCharsets.UTF_16LE);
        out.put(name).position(13 + 256);
        out.position(out.position() + 168).putInt(0).putInt(0).putInt(0);         // rest pose, no keys
        return out.array();
    }

    @Test void longClipsKeepTheirFullTerminalFrame() {
        assertEquals(260, ZoaAniParser.parse(clip(260), "long.ani").getNumFrames());
        assertEquals(450, ZoaAniParser.parse(clip(450), "longer.ani").getNumFrames());
    }

    @Test void shortClipsAreUnchanged() {
        var parsed = ZoaAniParser.parse(clip(44), "short.ani");
        assertEquals(44, parsed.getNumFrames());
        assertEquals(1, parsed.getBoneCount());
    }

    @Test void terminalFramesBeyondTheFieldRangeAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> ZoaAniParser.parse(clip(1 << 24), "bad.ani"));
    }
}
