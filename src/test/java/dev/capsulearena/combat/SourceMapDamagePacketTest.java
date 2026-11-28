package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class SourceMapDamagePacketTest {
    @Test void twoDrawsAndIntermediateIntegerAreNotOneFullDamageOrOneScalar() {
        var low=SourceMapDamagePacket.resolve(6000,0,0,1,false,false,false);
        assertEquals(257,low.targetInteger());assertEquals(231,low.packetInteger());
        var high=SourceMapDamagePacket.resolve(6000,32767,32767,1,false,false,false);
        assertEquals(328,high.targetInteger());assertEquals(377,high.packetInteger());
        assertTrue(high.packetInteger()<6000/10);
    }
    @Test void maximizerOnlyOverridesSecondDrawAndDoesNotEraseTargetRandom() {
        var low=SourceMapDamagePacket.resolve(6000,0,32767,1,false,true,false);
        var high=SourceMapDamagePacket.resolve(6000,32767,0,1,false,true,false);
        assertEquals(295,low.packetInteger());assertEquals(377,high.packetInteger());
    }
    @Test void fatalAndTargetProtectionAreBeforeReceiverIntegerNotAfterPacketInteger() {
        var p=SourceMapDamagePacket.resolve(6000,0,0,1.5f,true,false,false);
        assertEquals(308,p.targetInteger());assertEquals(277,p.packetInteger());
    }
    @Test void nativeMinimumAndPlayerVersusNpcCapsAreRetained() {
        assertEquals(10,SourceMapDamagePacket.resolve(0,0,0,1,false,false,false).packetInteger());
        assertEquals(10000,SourceMapDamagePacket.resolve(6000000,32767,32767,1,false,false,false).packetInteger());
        assertEquals(100000,SourceMapDamagePacket.resolve(6000000,32767,32767,1,false,false,true).packetInteger());
        assertThrows(IllegalArgumentException.class,()->SourceMapDamagePacket.resolve(6000,-1,0,1,false,false,false));
    }
}
