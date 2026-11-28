package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;

import com.google.gson.JsonParser;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.animation.obs.ObsEventProcessor;
import dev.capsulearena.animation.obs.AnimEventDef;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaMaterial;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelMaterialStateTest {
    @Test void hurtOpacityDoesNotInventAMinecraftRedOverlay() throws Exception {
        String renderer=java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        int start=renderer.indexOf("int overlay = OverlayTexture.NO_OVERLAY;");
        int end=renderer.indexOf("// Cache per-texture RenderTypes",start);
        String selection=renderer.substring(start,end);
        assertFalse(selection.contains("entity.hurtTime"),"vanilla hurtTime is not a source material/tint producer");
        assertFalse(selection.contains("OverlayTexture.v(true)"),"do not fabricate an additive red hurt overlay");
    }
    private static SourceModelMaterialState.Material material(float[] v) {
        return SourceModelMaterialState.Material.from(new ZoaMaterial(0,
                java.util.Arrays.copyOfRange(v,0,4),java.util.Arrays.copyOfRange(v,4,8),
                java.util.Arrays.copyOfRange(v,8,12),java.util.Arrays.copyOfRange(v,12,16),v[16],""));
    }
    private static float[] floats(com.google.gson.JsonArray values) {
        float[] result=new float[values.size()];for(int i=0;i<result.length;i++)result[i]=values.get(i).getAsFloat();return result;
    }
    @Test void actualObsHandlerMatchesNativeSelfWritesAndLeavesChildEventsInert() throws Exception {
        var oracle=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"obs-material.json")))).getAsJsonObject();
        var states=new SourceModelMaterialState[1];int[] calls={0};
        ObsEventProcessor.INSTANCE.setRuntimeBridge(new ObsEventProcessor.RuntimeBridge() {
            @Override public void applyMaterial(dev.capsulearena.entity.UnitEntity entity,int index,int channel,
                                                 float r,float g,float b,float a,float power) {
                assertNull(entity);calls[0]++;assertTrue(states[0].write(index,channel,
                        new SourceModelMaterialState.Colour(r,g,b,a),power));
            }
        });
        try {
            for(var element:oracle.getAsJsonArray("nativeEvents")) {
                var row=element.getAsJsonObject();float[] before=new float[17],draw=new float[17];
                for(int i=0;i<17;i++){before[i]=.01f*(i+1);draw[i]=.5f+.01f*i;}
                states[0]=new SourceModelMaterialState(java.util.Collections.nCopies(11,material(before)),
                        java.util.Collections.nCopies(11,material(draw)));
                var b=java.nio.ByteBuffer.allocate(AnimEventDef.STRUCT_SIZE).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                int resource=row.get("resourceIndex").getAsInt(),index=row.get("materialIndex").getAsInt();
                b.putInt(0,resource);b.putInt(4,1);b.putFloat(8,123);b.putFloat(12,index);
                b.putFloat(16,row.get("channel").getAsInt());b.putFloat(20,7.25f);
                b.putFloat(24,.4f);b.putFloat(28,.2f);b.putFloat(32,.3f);b.putFloat(36,.5f);
                calls[0]=0;ObsEventProcessor.INSTANCE.handleMaterial(null,AnimEventDef.parse(b,0));
                assertEquals(resource<0?1:0,calls[0]);
                assertArrayEquals(resource<0?floats(row.getAsJsonArray("original")):before,
                        states[0].original(index).values(),2e-7f);
                assertArrayEquals(draw,states[0].draw(index).values(),0);
            }
        } finally { ObsEventProcessor.INSTANCE.setRuntimeBridge(null); }
    }
    @Test void allCurrentNativeDrawRowsMatchWithoutCopyingPowerOrEmissiveAlpha() throws Exception {
        var oracle=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"obs-material.json")))).getAsJsonObject();
        assertEquals(192,oracle.get("currentRowCount").getAsInt());
        for(var element:oracle.getAsJsonArray("currentRows")) {
            var row=element.getAsJsonObject();
            float[] supplied=floats(row.getAsJsonArray("suppliedOriginal"));
            var state=new SourceModelMaterialState(List.of(material(supplied)),
                    List.of(material(floats(row.getAsJsonArray("initialDraw")))));
            float ec=row.get("factorEC").getAsFloat(),hurt=row.get("factor368").getAsFloat();
            state.synchronizeDraw(ec,hurt,row.get("factor388").getAsFloat(),.7f,.8f,.9f);
            assertArrayEquals(floats(row.getAsJsonArray("draw")),state.draw(0).values(),2e-7f);
        }
    }
    @Test void instancesNeverShareWritesAndEventsPersistAcrossActions() {
        float[] values=new float[17];java.util.Arrays.fill(values,1f);
        var asset=material(values);var one=new SourceModelMaterialState(List.of(asset));var two=new SourceModelMaterialState(List.of(asset));
        var red=new SourceModelMaterialState.Colour(.4f,.2f,.1f,.3f);
        assertTrue(one.write(0,2,red,7.25f));assertEquals(red,one.original(0).emissive());
        assertEquals(asset,one.draw(0));assertEquals(asset,two.original(0));
        one.synchronizeDraw(.6f,.7f,.4f,1,1,1);
        assertEquals(red.r(),one.draw(0).emissive().r());assertEquals(1f,one.draw(0).emissive().a());
        assertEquals(1f,one.draw(0).power());assertEquals(7.25f,one.original(0).power());
        assertEquals(.168f,one.draw(0).diffuse().a(),1e-7f);
        one.synchronizeDraw(1,1,1,1,1,1);assertEquals(red,one.original(0).emissive());
        assertFalse(one.write(-1,1,red,0));assertFalse(one.write(1,1,red,0));
        one.write(0,3,red,4);assertEquals(red,one.original(0).emissive());assertEquals(4,one.original(0).power());
    }
    @Test void kudizRestoresNativeDiffuseFirstAndBakedMaterialSlotIdentity() throws Exception {
        var path=Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/"+OriginalNames.modelId(11126)+".mod"));byte[] bytes=Files.readAllBytes(path);
        var parsed=ZoaModParser.parse(bytes,OriginalNames.modelId(11126));var obs=ObsDataStore.parse(bytes,parsed.getKudizOffset());
        var baked=new BakedArenaModel(parsed,obs);var material=baked.getSourceMaterials().get(14);
        assertEquals(.15686275f,material.diffuse().r(),1e-7f);assertEquals(.078431375f,material.ambient().r(),1e-7f);
        assertEquals(0,material.emissive().b());
        assertTrue(baked.getMeshBones().stream().flatMap(b->b.meshGroups.stream()).anyMatch(g->g.materialIndex==14));
        assertNotEquals(parsed.getMaterials().get(14).diffuseR(),material.diffuse().r());
    }
    @Test void literalGlobalAndAttackEventsUseMaterialSlotsAndAuthoredArgb() throws Exception {
        for(String id:List.of("3128","4491")) {
            byte[] bytes=Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/")+id+".mod"));
            var parsed=ZoaModParser.parse(bytes,id);var store=ObsDataStore.parse(bytes,parsed.getKudizOffset());
            var action=id.equals("3128")?store.getGlobalScript():store.getAnimation("atk0_stay03");
            var events=action.getEventsAtFrame(id.equals("3128")?-1:19).stream().filter(e->e.rawEventType==1).toList();
            assertFalse(events.isEmpty());var state=new SourceModelMaterialState(new BakedArenaModel(parsed,store).getSourceMaterials());
            for(var e:events) {
                assertEquals(-1,e.resourceIndex);assertEquals(2f,e.paramZ);
                var rgba=new SourceModelMaterialState.Colour(e.extraFloats[1],e.extraFloats[2],e.extraFloats[3],e.extraFloats[0]);
                assertTrue(state.write((int)e.paramY,(int)e.paramZ,rgba,e.paramW));
                assertEquals(rgba,state.original((int)e.paramY).emissive());
            }
        }
    }
}
