package dev.combatcontent.tools.gltf;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class GltfImporterTest {
    @TempDir Path temp;
    private static String data(byte[] bytes){return "data:application/octet-stream;base64,"+Base64.getEncoder().encodeToString(bytes);}
    private static byte[] buffer(){var b=ByteBuffer.allocate(3*3*4+3*3*4+3*2*4+3).order(ByteOrder.LITTLE_ENDIAN);for(float[] v:new float[][]{{0,0,0},{1,0,0},{0,1,0}})for(float n:v)b.putFloat(n);for(float[] v:new float[][]{{0,0,1},{0,0,1},{0,0,1}})for(float n:v)b.putFloat(n);for(float[] v:new float[][]{{0,0},{1,0},{0,1}})for(float n:v)b.putFloat(n);b.put((byte)0).put((byte)1).put((byte)2);return b.array();}
    private static JsonArray array(Object...values){var a=new JsonArray();for(var v:values){if(v instanceof JsonElement e)a.add(e);else if(v instanceof Number n)a.add(n);else if(v instanceof String s)a.add(s);else throw new IllegalArgumentException();}return a;}
    private static JsonObject obj(Object...values){var o=new JsonObject();for(int i=0;i<values.length;i+=2){String k=(String)values[i];Object v=values[i+1];if(v instanceof JsonElement e)o.add(k,e);else if(v instanceof Number n)o.addProperty(k,n);else if(v instanceof String s)o.addProperty(k,s);else if(v instanceof Boolean b)o.addProperty(k,b);else throw new IllegalArgumentException();}return o;}
    private static JsonObject accessor(int view,int count,String type,int component){return obj("bufferView",view,"componentType",component,"count",count,"type",type);}
    @Test void selectedGltfSceneConvertsWithoutResamplingAndKeepsInputBytes()throws Exception{
        var bytes=buffer();var motion=ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN).putFloat(0).putFloat(.5f).putFloat(0).putFloat(0).putFloat(0).putFloat(1).putFloat(1).putFloat(0).array();var root=new JsonObject();root.add("asset",obj("version","2.0"));root.add("buffers",array(obj("uri",data(bytes),"byteLength",bytes.length),obj("uri",data(motion),"byteLength",motion.length)));root.add("bufferViews",array(obj("buffer",0,"byteLength",36),obj("buffer",0,"byteOffset",36,"byteLength",36),obj("buffer",0,"byteOffset",72,"byteLength",24),obj("buffer",0,"byteOffset",96,"byteLength",3),obj("buffer",1,"byteLength",8),obj("buffer",1,"byteOffset",8,"byteLength",24)));root.add("accessors",array(accessor(0,3,"VEC3",5126),accessor(1,3,"VEC3",5126),accessor(2,3,"VEC2",5126),accessor(3,3,"SCALAR",5121),accessor(4,2,"SCALAR",5126),accessor(5,2,"VEC3",5126)));root.getAsJsonArray("accessors").get(4).getAsJsonObject().add("min",array(0f));root.getAsJsonArray("accessors").get(4).getAsJsonObject().add("max",array(.5f));root.add("materials",array(obj("pbrMetallicRoughness",obj("baseColorFactor",array(1,0,0,1)),"extensions",obj("KHR_materials_unlit",new JsonObject()))));root.add("meshes",array(obj("primitives",array(obj("attributes",obj("POSITION",0,"NORMAL",1,"TEXCOORD_0",2),"indices",3,"material",0)))));root.add("nodes",array(obj("mesh",0)));root.add("scenes",array(obj("nodes",array(0))));root.addProperty("scene",0);root.add("animations",array(obj("samplers",array(obj("input",4,"output",5,"interpolation","LINEAR")),"channels",array(obj("sampler",0,"target",obj("node",0,"path","translation"))))));var gltf=temp.resolve("model.gltf");Files.writeString(gltf,new Gson().toJson(root));var plan=new ImportPlan(new ContentId("example:converted"),"LicenseRef-Test",new ContentId("example:converted_model"),new ContentId("example:converted_presentation"),0,ModelDocument.IDENTITY,"linear",Map.of(0,"root"),Map.of("0/0","body"),List.of(),Map.of(),List.of(new ImportPlan.Clip(0,new ContentId("example:converted_motion"))),List.of(new ImportPlan.Action("idle",0,true,List.of())));var before=Files.readAllBytes(gltf);var result=new GltfImporter().convert(gltf,plan,null);var loaded=result.input().load();assertTrue(loaded.models().containsKey(new ContentId("example:converted_model")));assertTrue(loaded.animations().containsKey(new ContentId("example:converted_motion")));assertEquals("selected_scene_rigid_unlit_png8_float_component_motion",result.report().get("profile").getAsString());assertArrayEquals(before,Files.readAllBytes(gltf));
    }
    @Test void unsupportedSkinsAndRequiredExtensionsRefuseBeforeAnyOutput()throws Exception{
        var source=temp.resolve("unsupported.gltf");var root=new JsonObject();root.add("asset",obj("version","2.0"));root.add("buffers",array());root.add("bufferViews",array());root.add("accessors",array());root.add("nodes",array(obj("skin",0)));root.add("skins",array(obj("joints",array(0))));root.add("scenes",array(obj("nodes",array(0))));root.addProperty("scene",0);root.add("extensionsRequired",array("KHR_draco_mesh_compression"));Files.writeString(source,new Gson().toJson(root));var plan=new ImportPlan(new ContentId("example:unsupported"),"LicenseRef-Test",new ContentId("example:model"),new ContentId("example:presentation"),0,ModelDocument.IDENTITY,"linear",Map.of(0,"root"),Map.of(),List.of(),Map.of(),List.of(new ImportPlan.Clip(0,new ContentId("example:motion"))),List.of(new ImportPlan.Action("idle",0,false,List.of())));assertThrows(IllegalArgumentException.class,()->new GltfImporter().convert(source,plan,null));assertFalse(Files.exists(temp.resolve("output")));
    }
    @Test void explicitMorphWeightTracksSurviveConversion()throws Exception{
        var fixture=Path.of("examples/fixture");var source=fixture.resolve("converted.gltf");var base=ImportPlan.decode(Files.readAllBytes(fixture.resolve("import-plan.json")));
        var plan=new ImportPlan(base.pack(),base.license(),base.model(),base.presentation(),base.scene(),base.sourceToTarget(),base.defaultFilter(),base.nodes(),base.meshes(),base.sockets(),base.roles(),base.animations(),base.actions(),List.of(new ImportPlan.MorphTrack(0,List.of(new ImportPlan.MorphKey(0f,.15f),new ImportPlan.MorphKey(1f,.85f)))));
        var morph=new GltfImporter().convert(source,plan,null).input().load().morphs().get(new ContentId("example:converted_presentation/morph"));
        assertNotNull(morph);assertEquals(List.of(.15f),morph.weights(0));assertEquals(List.of(.85f),morph.weights(1));
    }
    @Test void bindingPackIdentityIsRecordedInImportReport()throws Exception{
        var fixture=Path.of("examples/fixture");var base=ImportPlan.decode(Files.readAllBytes(fixture.resolve("import-plan.json")));
        var bindings=Path.of("../content-protocol/examples/action-training");var result=new GltfImporter().convert(fixture.resolve("converted.gltf"),base,bindings);
        assertEquals("example:action_training",result.report().get("bindingPackId").getAsString());assertEquals(PackInput.directory(bindings).digest(),result.report().get("bindingPackDigest").getAsString());assertEquals(1,result.report().get("bindingPackEntries").getAsInt());
    }
}
