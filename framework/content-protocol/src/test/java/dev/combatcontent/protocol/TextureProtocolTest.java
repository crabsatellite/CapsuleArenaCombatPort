package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TextureProtocolTest {
    @TempDir Path directory;
    private static TextureDocument texture(){return new TextureDocument(new ContentId("example:paint"),2,2,"nearest","clamp","repeat",
            new byte[]{(byte)240,30,50,(byte)255,20,(byte)200,40,0,30,70,(byte)230,(byte)128,(byte)230,(byte)210,40,64});}
    @Test void byteExactRgbaRoundtripDoesNotPremultiplyFlipOrExposeMutableData(){
        var t=texture();assertEquals(t,TextureDocument.decode(t.encode()));assertEquals(0xf01e32ff,t.rgba8(0,0));assertEquals(0x14c82800,t.rgba8(1,0));
        byte[] copy=t.rgba();copy[0]=0;assertEquals(0xf01e32ff,t.rgba8(0,0));
        var changed=t.encode();changed[changed.length-1]=0;assertEquals(64,t.rgba8(1,1)&255);
        assertEquals("repeat",TextureDocument.decode(t.encode()).wrapV());
    }
    @Test void headerVersionsCountsSamplingTruncationAndTrailingDataFailBeforeAllocation(){
        var t=texture();
        for(int at:new int[]{0,4,16,17,18,19}){byte[] bytes=t.encode();bytes[at]=(byte)99;assertThrows(IllegalArgumentException.class,()->TextureDocument.decode(bytes));}
        for(int value:new int[]{0,-1,Integer.MAX_VALUE,4097}){byte[] bytes=t.encode();ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(8,value);assertThrows(IllegalArgumentException.class,()->TextureDocument.decode(bytes));}
        assertThrows(IllegalArgumentException.class,()->TextureDocument.decode(Arrays.copyOf(t.encode(),t.encode().length-1)));
        assertThrows(IllegalArgumentException.class,()->TextureDocument.decode(Arrays.copyOf(t.encode(),t.encode().length+1)));
        assertThrows(IllegalArgumentException.class,()->new TextureDocument(t.id(),4096,4096,"nearest","clamp","clamp",new byte[0]));
    }
    @Test void explicitHashAndCompleteOrderIndependentModelTextureLinking()throws Exception{
        var t=texture();var original=ModelCodec.decode(Files.readAllBytes(Path.of("examples/articulated-probe/models/probe.cmodel.json")));
        var mats=new ArrayList<>(original.materials());var m=mats.getFirst();mats.set(0,new ModelDocument.Material(m.id(),t.id(),m.color(),m.emissive(),m.alphaMode(),m.alphaCutoff(),m.doubleSided()));
        var model=new ModelDocument(original.id(),original.nodes(),mats,original.meshes(),original.sockets());byte[] a=ModelCodec.encode(model),b=t.encode();
        Files.write(directory.resolve("model.json"),a);Files.write(directory.resolve("paint.ctex"),b);
        var entries=List.of(new PackManifest.Entry(model.id(),"model","model.json",FolderPack.sha256(a)),new PackManifest.Entry(t.id(),"texture","paint.ctex",FolderPack.sha256(b)));
        var pack=new PackManifest(new ContentId("example:painted"),"LicenseRef-Private-Original-Example",entries);Files.write(directory.resolve("pack.json"),pack.encode());
        assertEquals(t,FolderPack.load(directory).textures().get(t.id()));
        assertThrows(IllegalArgumentException.class,()->new FolderPack(pack,Map.of(model.id(),model),Map.of(),Map.of(),Map.of()));
        b[b.length-1]^=1;Files.write(directory.resolve("paint.ctex"),b);assertThrows(java.io.IOException.class,()->FolderPack.load(directory));
    }
}
