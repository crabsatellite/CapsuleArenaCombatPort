package dev.capsulearena.format;

import dev.capsulearena.content.ContentIdentity;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static org.junit.jupiter.api.Assertions.*;
class ZoaFractionalMaterialTest {
    private byte[] model(String id)throws Exception{return Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/")+id+".mod"));}
    @Test void unit22059KeepsLastFractionalMaterialAndItsRealMesh()throws Exception {
        var m=ZoaModParser.parse(model("4062"),"4062.mod");
        assertEquals(15,m.getMaterials().size());assertEquals(.3f,m.getMaterials().get(13).diffuseA(),1e-6);
        var arm=m.getBones().stream().filter(b->b.getName().equals("R03_GNSR02_A")).findFirst().orElseThrow();
        assertTrue(arm.hasMesh());assertTrue(java.util.Arrays.stream(arm.getMesh().getMatGroups()).anyMatch(g->g.materialId()==13));
    }
    @Test void fractionalAlphaDoesNotShiftUnit22045GeometryCursor()throws Exception {
        var m=ZoaModParser.parse(model("3999"),"3999.mod");
        assertEquals(15,m.getMaterials().size());assertEquals(.5f,m.getMaterials().get(11).diffuseA(),1e-6);
        assertTrue(m.getBones().stream().anyMatch(b->b.getName().equals("lens")&&b.hasMesh()));
    }
    @Test void zeroAndLowMaterialAlphaRemainValidData()throws Exception {
        for(float alpha:new float[]{0,.05f}){
            byte[] bytes=model("4062");var b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            int offset=25+b.getInt(12)+b.getInt(16)+13*580+12;b.putFloat(offset,alpha);
            var m=ZoaModParser.parse(bytes,"controlled-4062.mod");assertEquals(15,m.getMaterials().size());
            assertEquals(alpha,m.getMaterials().get(13).diffuseA(),0);
        }
    }
}
