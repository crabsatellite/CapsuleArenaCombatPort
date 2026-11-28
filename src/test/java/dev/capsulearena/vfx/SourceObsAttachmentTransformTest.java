package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceObsAttachmentTransformTest {
    @Test void actualOriginalDispatcherMatricesMatchRawAxesAndSignedScale() throws Exception {
        var root=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"obs-attachment-transform.json")))).getAsJsonObject();
        assertFalse(root.get("originalPixelParity").getAsBoolean());
        int samples=0;
        for(var element:root.getAsJsonArray("matrices")) {
            var row=element.getAsJsonObject();
            var rotation=row.getAsJsonArray("rotation");var scale=row.getAsJsonArray("scale");
            var nativeMatrix=row.getAsJsonArray("localMatrix");
            for(int axis=0;axis<3;axis++) {
                var actual=SourceObsAttachmentTransform.transform(
                    axis==0?scale.get(0).getAsFloat():0,axis==1?scale.get(1).getAsFloat():0,axis==2?scale.get(2).getAsFloat():0,
                    rotation.get(0).getAsFloat(),rotation.get(1).getAsFloat(),rotation.get(2).getAsFloat());
                String label="case="+row.get("case")+" axis="+axis;
                assertEquals(nativeMatrix.get(axis*4).getAsFloat(),actual.x(),2e-6,label);
                assertEquals(nativeMatrix.get(axis*4+1).getAsFloat(),actual.y(),2e-6,label);
                assertEquals(nativeMatrix.get(axis*4+2).getAsFloat(),actual.z(),2e-6,label);
            }
            samples++;
        }
        assertEquals(24,samples);
    }

    @Test void productionDelegatesToRawKernelNotReflectedMeshRotation() throws Exception {
        var source=Files.readString(Path.of("src/main/java/dev/capsulearena/vfx/ArenaEffect.java"));
        assertTrue(source.contains("SourceObsAttachmentTransform.transform(scaledX, scaledY, scaledZ"));
        assertFalse(source.contains("SourceMeshParticleRenderState.meshRotation("));
        assertTrue(source.contains("this.sourceAttachmentScale = cleanScale"));
        var vector=SourceObsAttachmentTransform.transform(0,1,0,-90,0,0);
        assertEquals(0,vector.x(),1e-6); assertEquals(0,vector.y(),1e-6);
        assertEquals(-1,vector.z(),1e-6); // Reflection is AFTER this raw result.
    }
}
