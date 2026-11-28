package dev.combatcontent.protocol;

import java.nio.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AudioProtocolTest {
    @Test void pcmLayoutRoundtripsSamplesAndRefusesBadFramesWithoutAPlatformDecoder(){
        byte[] samples=ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putShort(Short.MIN_VALUE).putShort((short)-1).putShort((short)0).putShort((short)1).putShort(Short.MAX_VALUE).putShort((short)256).array();
        var asset=new AudioDocument(new ContentId("example:stereo"),44100,2,samples);var copy=AudioDocument.decode(asset.encode());assertEquals(asset,copy);assertEquals(3,copy.frames());assertArrayEquals(samples,copy.pcm());var leaked=copy.pcm();leaked[0]++;assertArrayEquals(samples,copy.pcm());
        assertThrows(IllegalArgumentException.class,()->new AudioDocument(asset.id(),44100,2,new byte[3]));var extra=Arrays.copyOf(asset.encode(),asset.encode().length+1);assertThrows(IllegalArgumentException.class,()->AudioDocument.decode(extra));var wrong=asset.encode();wrong[13]=8;assertThrows(IllegalArgumentException.class,()->AudioDocument.decode(wrong));
    }
    @Test void compositeCuesBindExactInputsAndKeepExistingAssemblyEncoding()throws Exception{
        var pack=FolderPack.load(Path.of("examples/workshop"));assertEquals(2,pack.audio().size());assertEquals(pack.audio(),PackInput.canonical(pack).load().audio());assertEquals(pack.cues(),PackInput.canonical(pack).load().cues());
        for(var cue:pack.cues().values()){assertArrayEquals(cue.encode(),FeedbackCueDocument.decode(cue.encode()).encode());assertThrows(IllegalArgumentException.class,()->cue.bind(pack.effects(),Map.of()));}
        var stereo=pack.audio().get(new ContentId("example:workshop_impact_audio"));var invalid=new FeedbackCueDocument(new ContentId("example:invalid"),.05,10,null,new FeedbackCueDocument.Sound(stereo.id(),new ContentId("core:effects"),"world_linear","nearby",1,1,0,20));assertThrows(IllegalArgumentException.class,()->invalid.bind(pack.effects(),pack.audio()));
        for(var a:pack.assemblies().values())assertArrayEquals(a.encode(),AssemblyDocument.decode(a.encode()).encode());
    }
}
