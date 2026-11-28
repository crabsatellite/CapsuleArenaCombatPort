package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceCinematicParentMatrixTest {
    private float[] array(JsonObject c,String key){var a=c.getAsJsonArray(key);float[] f=new float[16];for(int i=0;i<16;i++)f[i]=a.get(i).getAsFloat();return f;}
    @Test void everyOriginalNumericalCaseMatchesAndNeitherParentingNorDetachMutatesLocal()throws Exception {
        var r=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"cinematic-parent-matrix.json")))).getAsJsonObject();
        assertEquals(256,r.get("caseCount").getAsInt());assertFalse(r.get("originalClientExecuted").getAsBoolean());
        for(var v:r.getAsJsonArray("cases")) {
            var c=v.getAsJsonObject();float[] local=array(c,"local"),before=local.clone();int phase=c.get("phase").getAsInt();
            var actual=SourceCinematicParentMatrix.resolve(local,array(c,"additional"),phase==0||phase==3?null:array(c,"parent"),c.get("enabled").getAsBoolean());
            assertArrayEquals(array(c,"render"),actual,2e-4f,c.toString());assertArrayEquals(before,local);
        }
    }
    @Test void worldAdaptersRoundTripAndParentPositionDoesNotScaleOrTeleportTheEntity(){
        float[] root=SourceCinematicParentMatrix.meshRoot(.15f,37,-5,120,45,-160);
        assertArrayEquals(root,SourceCinematicParentMatrix.toMesh(SourceCinematicParentMatrix.toNative(root)),1e-5f);
        float[] child=SourceCinematicParentMatrix.childMeshRoot(root,.2f);
        assertEquals(root[12],child[12],1e-5);assertEquals(root[13],child[13],1e-5);assertEquals(root[14],child[14],1e-5);
        for(int axis=0;axis<3;axis++){int i=axis*4;assertEquals(.2,Math.sqrt(child[i]*child[i]+child[i+1]*child[i+1]+child[i+2]*child[i+2]),1e-5);}
    }
}
