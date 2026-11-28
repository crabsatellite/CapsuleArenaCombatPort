package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.JsonParser;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaMaterial;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceNodeRenderPolicyTest {
    private SourceModelMaterialState.Material material(float[] v) {
        return SourceModelMaterialState.Material.from(new ZoaMaterial(0,
                java.util.Arrays.copyOfRange(v,0,4),java.util.Arrays.copyOfRange(v,4,8),
                java.util.Arrays.copyOfRange(v,8,12),java.util.Arrays.copyOfRange(v,12,16),v[16],""));
    }
    @Test void allSignedNativeBlendCullRowsMatchIncludingScreenOverAdditivePrecedence() throws Exception {
        var map=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"node-material-pass.json")))).getAsJsonObject();
        int rows=0;
        for(var item:map.getAsJsonArray("nativeRows")) {
            var row=item.getAsJsonObject();if(!row.get("phase").getAsString().equals("begin"))continue;
            var policy=SourceNodeRenderPolicy.fromProperties(row.get("properties").getAsInt());
            assertEquals(row.get("srcBlend").getAsInt(),policy.sourceBlendRaw());
            assertEquals(row.get("dstBlend").getAsInt(),policy.destinationBlendRaw());
            assertEquals(row.get("cull").getAsInt(),policy.cullRaw());rows++;
        }
        assertEquals(8,rows);assertEquals(SourceNodeRenderPolicy.DEFAULT,SourceNodeRenderPolicy.fromProperties(0x50));
    }
    @Test void fullNativeArithmeticPreservesEmissionPowerAndUnclampedSignedAlpha() throws Exception {
        var map=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"node-pass-source.json")))).getAsJsonObject();
        int rows=0;
        for(var item:map.getAsJsonArray("nativeArithmetic")) {
            var row=item.getAsJsonObject();float[] input=new float[17],expected=new float[17];
            for(int i=0;i<17;i++){input[i]=row.getAsJsonArray("before").get(i).getAsFloat();expected[i]=row.getAsJsonArray("after").get(i).getAsFloat();}
            var original=material(input);
            for(int flags:new int[]{4,8,12,5,9})assertArrayEquals(expected,SourceNodeRenderPolicy.fromProperties(flags).submit(original).values(),1e-7f);
            assertSame(original,SourceNodeRenderPolicy.DEFAULT.submit(original));assertArrayEquals(input,original.values(),0);rows++;
        }
        assertEquals(16,rows);
    }
    @Test void bakingRetainsLiteralFlagsAndDoesNotReclassifyV2Projectors() throws Exception {
        for(String id:new String[]{"1294","2028","3043"}) {
            byte[] bytes=Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/")+id+".mod"));
            var parsed=ZoaModParser.parse(bytes,id);var baked=new BakedArenaModel(parsed,ObsDataStore.parse(bytes,parsed.getKudizOffset()));
            for(var bone:baked.getMeshBones()) {
                var source=parsed.getBones().stream().filter(n->n.getName().equals(bone.name)).findFirst().orElseThrow();
                assertEquals(source.getSourceProperties(),bone.sourceProperties);assertEquals(source.getSourceTextureFactor(),bone.sourceTextureFactor);
                if(id.equals("3043")&&java.util.Set.of("SLD_bit1","SLD_bit2","SLD_bit3").contains(bone.name))
                    assertEquals(SourceNodeRenderPolicy.DEFAULT,SourceNodeRenderPolicy.fromProperties(bone.sourceProperties));
            }
        }
    }
}
