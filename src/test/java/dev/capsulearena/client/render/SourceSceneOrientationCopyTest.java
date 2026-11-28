package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceSceneOrientationCopyTest {
    @Test void originalCopyKeepsAllNineteenSourceWordsIncludingScale()throws Exception{
        var lines=Files.readAllLines(Path.of("build/native/scene-orientation-copy.stdout.csv"));
        assertEquals("integrity,unchangedBF5540=1",lines.get(lines.size()-2));assertEquals("complete,rows=64",lines.getLast());int count=0;
        for(var line:lines){if(!line.startsWith("copy,"))continue;var row=line.split(",");assertEquals(43,row.length);
            for(int k=0;k<19;k++)assertEquals(row[3+k],row[22+k],"source orientation word="+k);
            assertEquals(row[2],row[19]);assertEquals(row[2],row[20]);assertEquals(row[2],row[21]);
            assertEquals("1",row[41]);assertEquals("sourceUnchanged=1",row[42]);count++;}
        assertEquals(64,count);
    }
    @Test void fourActualOneWayEdgesDistinguishSourceCopyFromTargetConstructor()throws Exception{
        var map=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"transform-model-scale.json")))).getAsJsonObject();
        assertTrue(map.get("passed").getAsBoolean());assertEquals(544,map.get("directedResolvedEdges").getAsInt());
        var changed=map.getAsJsonArray("differentScaleEdges");assertEquals(4,changed.size());
        var actual=new ArrayList<String>();
        for(var row:changed){var e=row.getAsJsonObject();actual.add(e.get("source").getAsString());assertFalse(e.get("reciprocal").getAsBoolean());assertNotEquals(e.get("sourceInitializerScaleRaw").getAsFloat(),e.get("targetInitializerScaleRaw").getAsFloat());}
        assertEquals(List.of("10087","15067","15070","22032"),actual);
        var entity=Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        var commit=entity.substring(entity.indexOf("private void commitPendingTransform()"),entity.indexOf("public String getPendingTransformUnitId()"));
        assertTrue(commit.indexOf("getSourceModelBaseScaleRaw()")<commit.indexOf("entityData.set(UNIT_ID, targetUnitId)"));
        assertFalse(commit.contains("resetSourceModelBaseScale()"));
        var renderer=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("float scale = entity.getSourceModelBaseScaleBlocks()"));
        assertTrue(entity.contains("SourceModelBaseScaleRaw"));
    }
    @Test void copiedWorldRootCannotBeRecenteredToNewFormIdleInMinecraftAdapter()throws Exception {
        String entity=Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        String commit=entity.substring(entity.indexOf("private void commitPendingTransform()"),entity.indexOf("public String getPendingTransformUnitId()"));
        assertFalse(commit.contains("MC_MODEL_ORIGIN_FORM"),"R copies existing root; no new adapter origin write");
        assertTrue(entity.contains("tag.putString(\"MinecraftModelOriginForm\",getModelOriginFormId())"));
        assertTrue(entity.contains("acceptsSavedModelOrigin(savedOrigin)"));
        String renderer=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("UnitRegistry.getUnit(entity.getModelOriginFormId())"));
        assertTrue(renderer.contains("SourceModelFloorAnchor.resolve(originModel,idleReference)"));
        assertFalse(renderer.contains("ResourceLocation idleLocation=def.getAnimationLocation(AnimationSlot.WAIT_01)"));
    }
}
