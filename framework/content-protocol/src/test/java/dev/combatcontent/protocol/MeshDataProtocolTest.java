package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.nio.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MeshDataProtocolTest {
    @Test void rawStoredBuffersRangesAndFiniteChannelsRoundTripWithoutNormalizationAndRejectBrokenWire(){
        var id=new ContentId("author:mesh");int[] colour=MeshDataDocument.words(new float[]{-0f,2,.3f,.4f,.1f,.2f,.3f,.4f,1,1,1,1,.2f,.3f,.4f,.5f,32});
        int[] vertices=MeshDataDocument.words(new float[]{-0f,0,0,0,0,2,.25f,.5f,1,0,0,0,0,2,1,0,0,1,0,0,0,2,0,1});
        var mesh=new MeshDataDocument.Mesh(MeshDataDocument.Layout.POSITION_NORMAL_UV,vertices,new int[]{0,1,2},List.of(new MeshDataDocument.Range(0,1,0),new MeshDataDocument.Range(-1,0,-1)));
        var doc=new MeshDataDocument(id,List.of(new MeshDataDocument.Surface("surface",new ContentId("author:paint"),colour)),List.of(new MeshDataDocument.Node("root",MeshDataDocument.words(new float[]{1,1,1,-1,-1,-1}),mesh)));
        byte[] bytes=doc.encode();var decoded=MeshDataDocument.decode(bytes);assertArrayEquals(bytes,decoded.encode());assertEquals(0x80000000,decoded.surfaces().getFirst().channels()[0]);assertEquals(Float.floatToRawIntBits(2),decoded.nodes().getFirst().mesh().vertexWords()[5]);
        vertices[0]=123;var exposed=decoded.nodes().getFirst().mesh().vertexWords();exposed[0]=123;assertEquals(0x80000000,decoded.nodes().getFirst().mesh().vertexWords()[0]);
        assertThrows(IllegalArgumentException.class,()->MeshDataDocument.decode(Arrays.copyOf(bytes,bytes.length-1)));assertThrows(IllegalArgumentException.class,()->MeshDataDocument.decode(Arrays.copyOf(bytes,bytes.length+1)));
        byte[] count=bytes.clone();ByteBuffer.wrap(count).putInt(8+2+id.value().getBytes(java.nio.charset.StandardCharsets.UTF_8).length,4097);assertThrows(IllegalArgumentException.class,()->MeshDataDocument.decode(count));
        assertThrows(IllegalArgumentException.class,()->new MeshDataDocument.Mesh(MeshDataDocument.Layout.POSITION_NORMAL,new int[5],new int[]{0,1,2},List.of()));
        int[] bad=colour.clone();bad[0]=0x7fc00000;assertThrows(IllegalArgumentException.class,()->new MeshDataDocument.Surface("invalid",null,bad));
        assertThrows(IllegalArgumentException.class,()->new MeshDataDocument.Mesh(mesh.layout(),mesh.vertexWords(),mesh.indices(),List.of(new MeshDataDocument.Range(1,1,0))));
    }
}
