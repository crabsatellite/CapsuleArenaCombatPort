package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The original loader (ZoaGraphics 0x10035DC0) never checks a read. A ZFX that ends exactly
 * before its final emitter's subdivision count loads with zeroed counts and default trailer
 * flags, which equals reading zeros; any other short file still fails.
 */
class ZfxShortReadTest {
    /** Version-5 effect with one sprite emitter whose data stops after its size keyframes. */
    private static byte[] endingBeforeSubdivisionCount(int emitterType) {
        ByteBuffer b = ByteBuffer.allocate(0x69 + 4 + 4 + 550 + 12).order(ByteOrder.LITTLE_ENDIAN);
        b.put("ZOAEFFECT".getBytes(StandardCharsets.US_ASCII)).put((byte) 0);
        b.put((byte) 0).put((byte) 5);
        b.position(0x69);
        b.putInt(0);                 // effect size keyframes
        b.putInt(1);                 // emitter count
        b.putInt(emitterType);       // emitter type, then the rest of the 550-byte block as zeros
        b.position(b.position() + 546);
        b.putInt(0).putInt(0).putInt(0); // colour times, colour vectors, size keyframes
        return b.array();
    }

    @Test void anEffectEndingBeforeTheFinalSubdivisionCountLoadsWithZeros() throws IOException {
        byte[] raw = endingBeforeSubdivisionCount(1);
        assertEquals(4 + 5 + 1 + 1, ZfxParser.nativeShortReadTail(raw, 5));
        var effect = ZfxParser.parse(new ByteArrayInputStream(raw), (ContentIdentity.root()+"/fxrs/short.zfx"));
        assertEquals(1, effect.emitters.size());
        assertEquals(ArenaEmitterDef.EmitterType.SPRITE, effect.emitters.get(0).emitterType);
    }

    @Test void otherShortFilesStillFail() {
        byte[] raw = endingBeforeSubdivisionCount(1);
        byte[] shorter = java.util.Arrays.copyOf(raw, raw.length - 2);
        assertEquals(0, ZfxParser.nativeShortReadTail(shorter, 5));
        assertThrows(Exception.class, () -> ZfxParser.parse(new ByteArrayInputStream(shorter), (ContentIdentity.root()+"/fxrs/shorter.zfx")));
        byte[] mesh = endingBeforeSubdivisionCount(2);
        assertEquals(0, ZfxParser.nativeShortReadTail(mesh, 5), "a mesh emitter's trailer defaults differ");
    }
}
