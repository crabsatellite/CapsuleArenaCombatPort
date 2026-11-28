package dev.capsulearena.client.model;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import dev.capsulearena.client.animation.SourceAniCurveInputs.ByteResources;
import dev.capsulearena.data.SourceAssetIdentity;
import dev.capsulearena.format.*;
import dev.capsulearena.animation.obs.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.util.*;
import java.nio.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelInputsTest {
    private static byte[] modelBytes(boolean uv){
        int width=uv?8:6;var b=ByteBuffer.allocate(25+256+580+274+16+3*width*4+6+24+8).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(4).putInt(0x00414f5a).put((byte)5).putInt(1).putInt(1).putInt(0).putInt(1);b.put("Exact Mesh".getBytes(java.nio.charset.StandardCharsets.UTF_16LE));b.position(25+256);
        for(float v:new float[]{.2f,.3f,.4f,.8f,.1f,.2f,.3f,.4f,1,1,1,1,.4f,.3f,.2f,.1f,32})b.putFloat(v);int text=b.position();b.put("Txrs\\test.txr".getBytes(java.nio.charset.StandardCharsets.UTF_16LE));b.put(text+100,(byte)42);b.position(text+512);
        b.put((byte)1).put((byte)(uv?2:1)).putInt(8).putInt(0x12345678);for(float v:matrix())b.putFloat(v);for(float v:new float[]{1,1,1,0,0,0,1,-0f,2,3})b.putFloat(v);var world=matrix();world[12]=7;for(float v:world)b.putFloat(v);for(int i=0;i<16;i++)b.putInt(i==11?0xffffffff:Float.floatToRawIntBits(matrix()[i]));b.putInt(0).putInt(-1);for(float v:new float[]{-1,-2,-3,4,5,6})b.putFloat(v);
        b.putInt(3).putInt(1).putInt(2).putInt(0);for(int i=0;i<3;i++){float[] v={i,0,0,0,0,2,.25f,.5f};for(int j=0;j<width;j++)b.putFloat(v[j]);}b.putShort((short)0).putShort((short)1).putShort((short)2);b.putInt(0).putInt(1).putInt(0).putInt(-1).putInt(0).putInt(-1);b.putLong(0);return b.array();
    }
    @Test void completeInputsProjectEveryGeometryByteAndConsumeNoRawDecoderWhileBadInputsNeverFallBack()throws Exception{
        for(boolean uv:List.of(false,true)){
            byte[] bytes=modelBytes(uv);var original=ZoaModParser.parse(bytes,"authored.mod");var p=SourceModelGeometryProjection.inputs(bytes,original,new ContentId("author:rig"),new ContentId("author:model"));byte[] rig=p.rig().encode(),geometry=p.geometry().encode(),binding=p.binding();
            var row=new JsonObject();row.addProperty("sourceResource","fixture:authored.mod");row.addProperty("sourceSha256",FolderPack.sha256(bytes));row.addProperty("rigResource","author:rig.json");row.addProperty("rigSha256",FolderPack.sha256(rig));row.addProperty("rig",p.rig().id().value());row.addProperty("model",p.rig().model().value());row.addProperty("geometryResource","author:mesh.ccmd");row.addProperty("geometrySha256",FolderPack.sha256(geometry));row.addProperty("bindingResource","author:binding.json");row.addProperty("bindingSha256",FolderPack.sha256(binding));var rows=new JsonArray();rows.add(row);var index=new JsonObject();index.addProperty("schemaVersion",2);index.add("mappings",rows);
            var files=new HashMap<String,byte[]>();files.put((ContentIdentity.namespace()+":model-rig-inputs.json"),index.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));files.put("author:rig.json",rig);files.put("author:mesh.ccmd",geometry);files.put("author:binding.json",binding);ByteResources provider=key->Optional.ofNullable(files.get(key)).map(ByteArrayInputStream::new);var session=new SourceModelInputs.Session();long before=ZoaModParser.decoderCallsOnThisThread();var decoded=session.decode(provider,"fixture:authored.mod",bytes,"authored.mod",0);
            assertEquals(before,ZoaModParser.decoderCallsOnThisThread());assertEquals(0,decoded.decoderCalls());assertFalse(decoded.provenance().originalGeometryDecoded());assertNotNull(decoded.provenance().geometry());assertNotNull(decoded.provenance().binding());assertEquals(original.getKudizOffset(),decoded.data().getKudizOffset());assertEquals("Exact Mesh",decoded.data().getBones().getFirst().getName());assertEquals(8,decoded.data().getBones().getFirst().getSourceProperties());assertArrayEquals(original.getBones().getFirst().getMesh().getIndices(),decoded.data().getBones().getFirst().getMesh().getIndices());assertArrayEquals(original.getMaterials().getFirst().diffuse(),decoded.data().getMaterials().getFirst().diffuse());assertEquals(0xffffffff,Float.floatToRawIntBits(decoded.data().getBones().getFirst().getOffsetTM()[11]));
            var reconstructed=SourceModelGeometryProjection.materialize(p.rig(),MeshDataDocument.decode(geometry),binding,"authored.mod");assertArrayEquals(Arrays.copyOf(bytes,original.getKudizOffset()),reconstructed.sourcePrefix());
            var program=SourcePresentationProjection.capture(ObsDataStore.parse(bytes,original.getKudizOffset()),new ContentId("author:program"),p.rig().model());byte[] programBytes=program.program().encode();row.addProperty("programResource","author:program.json");row.addProperty("programSha256",FolderPack.sha256(programBytes));row.addProperty("programBindingResource","author:program-binding.json");row.addProperty("programBindingSha256",FolderPack.sha256(program.binding()));row.addProperty("programId",program.program().id().value());index.addProperty("schemaVersion",3);files.put((ContentIdentity.namespace()+":model-rig-inputs.json"),index.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));files.put("author:program.json",programBytes);files.put("author:program-binding.json",program.binding());long obsBefore=ObsDataStore.decoderCallsOnThisThread();var fully=new SourceModelInputs.Session().decode(provider,"fixture:authored.mod",bytes,"authored.mod",0);assertEquals(obsBefore,ObsDataStore.decoderCallsOnThisThread());assertEquals(0,fully.decoderCalls());assertEquals(0,fully.obsDecoderCalls());assertFalse(fully.provenance().program().originalObsDecoded());assertEquals(program.sourceApiSha256(),fully.provenance().program().sourceApiSha256());
            files.put("author:program.json",new byte[]{0});assertThrows(IllegalArgumentException.class,()->new SourceModelInputs.Session().decode(provider,"fixture:authored.mod",bytes,"authored.mod",0));assertEquals(obsBefore,ObsDataStore.decoderCallsOnThisThread());assertEquals(before,ZoaModParser.decoderCallsOnThisThread());files.put("author:program.json",programBytes);
            files.put("author:mesh.ccmd",new byte[]{0});assertThrows(IllegalArgumentException.class,()->session.decode(provider,"fixture:authored.mod",bytes,"authored.mod",0));assertEquals(before,ZoaModParser.decoderCallsOnThisThread());
            files.put("author:mesh.ccmd",geometry);var changed=JsonParser.parseString(new String(binding,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();var node=changed.getAsJsonArray("nodes").get(0).getAsJsonObject();byte[] header=Base64.getDecoder().decode(node.get("header").getAsString());header[2]^=1;node.addProperty("header",Base64.getEncoder().encodeToString(header));byte[] changedBinding=changed.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);files.put("author:binding.json",changedBinding);row.addProperty("bindingSha256",FolderPack.sha256(changedBinding));files.put((ContentIdentity.namespace()+":model-rig-inputs.json"),index.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));assertThrows(IllegalArgumentException.class,()->new SourceModelInputs.Session().decode(provider,"fixture:authored.mod",bytes,"authored.mod",0));assertEquals(before,ZoaModParser.decoderCallsOnThisThread());
            var raw=new SourceModelInputs.Session().decode(ByteResources.EMPTY,"fixture:authored.mod",bytes,"authored.mod",0);assertEquals(1,raw.decoderCalls());assertNull(raw.provenance());
        }
    }
    private static float[] matrix(){float[] m=new float[16];for(int i=0;i<16;i++)m[i]=ModelDocument.IDENTITY.get(i);return m;}
    private static ZoaModFile source(){var local=matrix();local[12]=-0f;var inverse=matrix();inverse[3]=Float.intBitsToFloat(0xffffffff);
        return new ZoaModFile("authored.mod",List.of(),List.of(new ZoaBone(0,"Exact Case",1,ZoaBone.CLASS_DUMMY,false,new float[]{-0f,2,3},new float[]{0,0,0,1},new float[]{1,1,1},local,matrix(),inverse,null),new ZoaBone(1,"Later",-1,ZoaBone.CLASS_DUMMY,false,new float[]{0,0,0},new float[]{0,0,0,1},new float[]{1,1,1},matrix(),matrix(),matrix(),null)),2,0,123);}
    @Test void actualInputSuppliesNewReferencesWhileHashWordAndProviderRefusalsNeverBorrowOldData()throws Exception{
        var source=source();var identity=SourceAssetIdentity.loadedBytes("fixture:authored.mod",new byte[]{1,2,3},7);var rig=SourceModelRigProjection.document(source,new ContentId("author:rig"),new ContentId("author:model"));byte[] bytes=rig.encode();
        var row=new JsonObject();row.addProperty("sourceResource",identity.resource());row.addProperty("sourceSha256",identity.sha256());row.addProperty("rigResource","author:rig.json");row.addProperty("rigSha256",FolderPack.sha256(bytes));row.addProperty("rig",rig.id().value());row.addProperty("model",rig.model().value());
        var rows=new JsonArray();rows.add(row);var index=new JsonObject();index.addProperty("schemaVersion",1);index.add("mappings",rows);
        var files=new HashMap<String,byte[]>();files.put((ContentIdentity.namespace()+":model-rig-inputs.json"),index.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));files.put("author:rig.json",bytes);
        ByteResources provider=key->Optional.ofNullable(files.get(key)).map(ByteArrayInputStream::new);var session=new SourceModelInputs.Session();var selected=session.select(provider,identity,source);
        assertNotNull(selected);assertNotSame(source.getBones().getFirst(),selected.data().getBones().getFirst());assertNotSame(source.getBones().getFirst().getLocalTM(),selected.data().getBones().getFirst().getLocalTM());assertEquals(1,selected.data().getBones().getFirst().getParentId());assertEquals("Exact Case",selected.data().getBones().getFirst().getName());assertEquals(123,selected.data().getKudizOffset());
        assertEquals(0xffffffff,Float.floatToRawIntBits(selected.data().getBones().getFirst().getOffsetTM()[3]));assertEquals(identity,selected.provenance().original());assertEquals(FolderPack.sha256(bytes),selected.provenance().rig().sha256());
        assertNull(session.select(ByteResources.EMPTY,identity,source));assertNotNull(session.select(provider,identity,source));
        assertThrows(IllegalArgumentException.class,()->session.select(provider,SourceAssetIdentity.loadedBytes(identity.resource(),new byte[]{9},7),source));
        files.put("author:rig.json",new byte[]{0});assertThrows(IllegalArgumentException.class,()->session.select(provider,identity,source));
        var altered=new ArrayList<>(rig.nodes());var n=altered.getFirst();var pos=new ArrayList<>(n.translationReference());pos.set(1,"00000000");altered.set(0,new ModelRigDocument.Node(n.id(),n.parent(),n.localReference(),n.modelReference(),n.inverseBindReference(),n.scaleReference(),n.rotationReference(),pos));
        assertThrows(IllegalArgumentException.class,()->SourceModelRigProjection.materialize(source,new ModelRigDocument(rig.id(),rig.model(),altered)));
    }
}
