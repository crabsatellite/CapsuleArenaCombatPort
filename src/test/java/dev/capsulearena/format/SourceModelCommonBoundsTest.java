package dev.capsulearena.format;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelCommonBoundsTest {
    private static float[] words(JsonArray values) {
        float[] result=new float[values.size()];for(int i=0;i<result.length;i++)result[i]=values.get(i).getAsFloat();return result;
    }
    private static void same(float[] expected,float[] actual,String label) {
        assertEquals(expected.length,actual.length);
        for(int i=0;i<expected.length;i++)assertEquals(expected[i],actual[i],Math.max(.0002f,Math.ulp(expected[i])*8),label+" word"+i);
    }
    @Test void entireCurrentSerializedModelDomainMatchesUnchangedOriginalCommonBoundsAndFallback()throws Exception {
        var report=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"model-common-bounds.json")))).getAsJsonObject();
        int models=0,fallbacks=0;
        for(var item:report.getAsJsonArray("cases")) {
            var row=item.getAsJsonObject();String model=row.get("model").getAsString();if(model.startsWith("control-"))continue;
            byte[] data=Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models"),model));
            assertEquals(report.getAsJsonObject("modelSha256").get(model).getAsString(),HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)));
            var parsed=ZoaModParser.parse(data,model);var bounds=parsed.getSourceCommonBounds();
            assertEquals(row.get("nodeCount").getAsInt(),parsed.getBones().size());
            assertEquals(row.get("includedNodeCount").getAsInt(),parsed.getBones().stream().filter(b->b.getSourceNodeType()!=0).count());
            same(words(row.getAsJsonArray("commonBounds")),bounds.words(),model+" original common");
            for(var f:row.getAsJsonArray("fallbacks")) {
                var p=f.getAsJsonObject();same(words(p.getAsJsonArray("point")),SourceModelCommonBounds.fallbackPoint(bounds,words(p.getAsJsonArray("origin")),p.get("scale").getAsFloat()),model+"6703D0");fallbacks++;
            }
            models++;
        }
        assertEquals(1654,models);assertEquals(9924,fallbacks);
        System.out.println("SOURCE_MODEL_COMMON_BOUNDS models="+models+" fallbacks="+fallbacks+" originalWholeModelParity=false");
    }
    @Test void producerControlsKeepNodeTypeAdmissionNegativeMaxAndInvertedSentinelsLiteral() {
        var normal=new SourceModelCommonBounds.Bounds(-2,-10,-4,6,30,12);
        var matrix=new float[]{-2,.5f,0,0,.25f,1,0,0,0,.75f,3,0,120,-45,5,1};
        var transformed=SourceModelCommonBounds.transform(normal,matrix);
        same(new float[]{105.5f,-59,-7,131.5f,-3,41},transformed.words(),"reflected/sheared static box");
        var negative=new SourceModelCommonBounds.Bounds(-2,-30,-4,6,-10,12);
        assertEquals(290,SourceModelCommonBounds.fallbackPoint(negative,new float[]{120,320,880},6)[1]);
        same(new float[]{-1e6f,-1e6f,-1e6f,1e6f,1e6f,1e6f},SourceModelCommonBounds.transform(SourceModelCommonBounds.Bounds.initial(),
                new float[]{1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1}).words(),"inverted serialized sentinel");
        assertEquals(SourceModelCommonBounds.Bounds.initial(),SourceModelCommonBounds.fromNodes(List.of()));
    }
}
