package dev.capsulearena.format;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.client.model.BakedArenaModel;
import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import static org.junit.jupiter.api.Assertions.*;

class ZoaModelHeaderTest {
    private static final Path MODELS=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models"));
    @Test void allSourceHeadersAndMaterialWordsMatchOriginalNativeReadWithoutNameCap() throws Exception {
        var oracle=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"model-header.json")))).getAsJsonObject();
        int models=0,materials=0,words=0;
        var bakeErrors=new java.util.ArrayList<String>();
        for(var item:oracle.getAsJsonArray("nativeRows")) {
            var row=item.getAsJsonObject();String filename=row.get("model").getAsString();
            if(filename.startsWith("control-"))continue;
            byte[] bytes=Files.readAllBytes(MODELS.resolve(filename));
            assertEquals(oracle.getAsJsonObject("modelSha256").get(filename).getAsString(),
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)),filename);
            var parsed=ZoaModParser.parse(bytes,filename);var raw=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            var stream=oracle.getAsJsonObject("geometryControlFlow").getAsJsonObject("models").getAsJsonObject(filename);
            assertEquals(stream.get("kudizOffset").getAsInt(),parsed.getKudizOffset(),filename+" exact sequential source stream");
            int count=row.get("materialCount").getAsInt();assertEquals(count,parsed.getMaterials().size(),filename);
            assertEquals(row.get("meshCount").getAsInt(),parsed.getMeshCount(),filename+" source mesh count");
            int table=25+256*(row.get("nameCount").getAsInt()+row.get("boneNameCount").getAsInt());
            for(int i=0;i<count;i++) {
                var m=parsed.getMaterials().get(i);assertEquals(i,m.index());
                float[][] colours={m.diffuse(),m.ambient(),m.specular(),m.emissive()};
                for(int n=0;n<17;n++) {
                    float value=n==16?m.specularPower():colours[n/4][n%4];
                    assertEquals(raw.getInt(table+i*580+n*4),Float.floatToRawIntBits(value),filename+":"+i+":"+n);words++;
                }
            }
            try {
                var baked=new BakedArenaModel(parsed,ObsDataStore.parse(bytes,parsed.getKudizOffset()));
                assertEquals(count,baked.getSourceMaterials().size(),filename+" baked literal table");
            } catch(IllegalArgumentException error) {
                bakeErrors.add(filename+" base="+count+" offset="+parsed.getKudizOffset()+" "+error.getMessage());
            }
            models++;materials+=count;
        }
        assertEquals(1643,models);
        System.out.printf("SOURCE_MODEL_HEADER_CORPUS models=%d materials=%d floatWords=%d nativeBlockRows=1648 originalVisualParity=false%n",models,materials,words);
        assertTrue(bakeErrors.isEmpty(),"source baked-material errors="+bakeErrors);
    }
    @Test void literal0506Retains18MaterialsDespiteOnlyTwoNames() throws Exception {
        byte[] bytes=Files.readAllBytes(MODELS.resolve("0506.mod"));var raw=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(18,raw.getInt(9));assertEquals(2,raw.getInt(13));
        var parsed=ZoaModParser.parse(bytes,"0506.mod");assertEquals(18,parsed.getMaterials().size());
        assertEquals("Txrs\\0601.txr",parsed.getMaterials().get(1).texturePath());
        assertEquals(1f,parsed.getMaterials().get(17).diffuseR(),0);
        assertEquals(12617,parsed.getKudizOffset());
        var baked=new BakedArenaModel(parsed,ObsDataStore.parse(bytes,parsed.getKudizOffset()));
        assertEquals(18,baked.getSourceMaterials().size());assertFalse(baked.getMeshBones().isEmpty());
    }
    @Test void rawColourAndUnusedStringPaddingCannotTruncateTheCountedTable() throws Exception {
        byte[] bytes=Files.readAllBytes(MODELS.resolve("0506.mod"));var raw=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int table=25+256*raw.getInt(13);raw.putFloat(table,2f);raw.putFloat(table+12,-.25f);
        // Material0 has an empty path. Native string ends at first NUL; bytes
        // beyond that terminator are not an object marker/table-length producer.
        raw.putShort(table+68+20,(short)'Q');
        var parsed=ZoaModParser.parse(bytes,"controlled-0506.mod");
        assertEquals(18,parsed.getMaterials().size());assertEquals(2f,parsed.getMaterials().get(0).diffuseR(),0);
        assertEquals(-.25f,parsed.getMaterials().get(0).diffuseA(),0);assertEquals("",parsed.getMaterials().get(0).texturePath());
        assertEquals(12617,parsed.getKudizOffset());
    }
    @Test void literal4585CountsNonUvMeshPayloadAndReachesTheRealKudizBoundary() throws Exception {
        byte[] bytes=Files.readAllBytes(MODELS.resolve("4585.mod"));var parsed=ZoaModParser.parse(bytes,"4585.mod");
        assertEquals(491777,parsed.getKudizOffset());assertEquals(109,parsed.getBones().size());
        assertEquals(28,parsed.getBones().stream().filter(b->b.hasMesh()&&b.getMesh().getSourceVertexStride()==24).count());
        for(var bone:parsed.getBones())if(bone.hasMesh()&&bone.getMesh().getSourceVertexStride()==24)
            for(var v:bone.getMesh().getVertices()){assertEquals(0f,v.u(),0);assertEquals(0f,v.v(),0);}
        var obs=ObsDataStore.parse(bytes,parsed.getKudizOffset());assertEquals(15,obs.getMaterialCount());
        assertEquals(71,obs.getAnimations().size());
        var baked=new BakedArenaModel(parsed,obs);assertEquals(15,baked.getSourceMaterials().size());
    }
    @Test void malformedNegativeOrOversizedHeaderCountsFailClosedWithoutScanningOrAllocation() throws Exception {
        for(int field:new int[]{9,13,17,21}) {
            byte[] bytes=Files.readAllBytes(MODELS.resolve("0506.mod"));
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(field,-1);
            assertThrows(IllegalArgumentException.class,()->ZoaModParser.parse(bytes,"negative-count.mod"));
        }
        for(int field:new int[]{9,13,17}) {
            byte[] bytes=Files.readAllBytes(MODELS.resolve("0506.mod"));
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(field,Integer.MAX_VALUE);
            assertThrows(IllegalArgumentException.class,()->ZoaModParser.parse(bytes,"oversized-count.mod"));
        }
        assertThrows(IllegalArgumentException.class,()->ZoaModParser.parse(new byte[24],"truncated-header.mod"));
        byte[] mismatch=Files.readAllBytes(MODELS.resolve("0506.mod"));
        var unchanged=ZoaModParser.parse(mismatch,"0506.mod");
        ByteBuffer.wrap(mismatch).order(ByteOrder.LITTLE_ENDIAN).putInt(21,0);
        // zoa_graphics.dll!10021B40 retains this summary separately and reads
        // the object stream by nameCount. Changing only the summary must not
        // change the consumed mesh payload or its exact OBS boundary.
        var parsed=ZoaModParser.parse(mismatch,"mesh-count-summary.mod");
        assertEquals(unchanged.getMeshCount(),parsed.getMeshCount());
        assertEquals(unchanged.getBones().size(),parsed.getBones().size());
        assertEquals(unchanged.getKudizOffset(),parsed.getKudizOffset());
    }
}
