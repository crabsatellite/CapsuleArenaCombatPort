package dev.capsulearena.tools.convert;

import com.google.gson.JsonParser;
import dev.combatcontent.protocol.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ModelGeometryConverterTest {
    @TempDir Path directory;
    private static final ModelGeometryConverter.Recipe RECIPE=new ModelGeometryConverter.Recipe(new ContentId("authored:triangle"),.5f,true,true);
    private static byte[] fixture(int start,int faces,int material,int meshType,float normal,float childWorldY){
        var b=ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0).put(new byte[]{'Z','O','A',0}).put((byte)5).putInt(1).putInt(2).putInt(0).putInt(1);
        name(b,"Same Source Name");name(b,"Same Source Name");
        for(int i=0;i<17;i++)b.putFloat(i<4?1:0);texture(b,"Txrs\\private-source.txr");
        object(b,0,-1,0,0,2,0,2,0);
        object(b,1,0,meshType,2,0,3,2,childWorldY);
        b.putInt(3).putInt(1).putInt(1).putInt(0);
        for(float[] v:new float[][]{{0,0,1},{1,0,1},{0,1,1}}){for(float x:v)b.putFloat(x);b.putFloat(0).putFloat(0).putFloat(normal).putFloat(0).putFloat(0);}
        b.putShort((short)0).putShort((short)1).putShort((short)2).putInt(start).putInt(faces).putInt(material);
        b.putInt(0x12345678); // Opaque embedded tail must be reported, not interpreted.
        return Arrays.copyOf(b.array(),b.position());
    }
    private static void name(ByteBuffer b,String name){int at=b.position();b.put(name.getBytes(StandardCharsets.UTF_16LE));b.position(at+256);}
    private static void texture(ByteBuffer b,String value){int at=b.position();b.put(value.getBytes(StandardCharsets.UTF_16LE));b.position(at+512);}
    private static void matrix(ByteBuffer b,float x,float y){for(int i=0;i<16;i++)b.putFloat(i==12?x:i==13?y:i%5==0?1:0);}
    private static void object(ByteBuffer b,int id,int parent,int type,int format,float lx,float ly,float wx,float wy){
        b.put((byte)type).put((byte)format).putInt(0).putInt(0);
        matrix(b,lx,ly);b.putFloat(1).putFloat(1).putFloat(1);b.putFloat(0).putFloat(0).putFloat(0).putFloat(1);
        b.putFloat(lx).putFloat(ly).putFloat(0);matrix(b,wx,wy);matrix(b,0,0);b.putInt(id).putInt(parent);
        for(int i=0;i<6;i++)b.putFloat(0);
    }
    private static ModelGeometryConverter.Result convert(byte[] data){return ModelGeometryConverter.convert(data,"private-original.mod",RECIPE);}

    @Test void explicitUnitsReflectionWindingAndHierarchyPreserveGeometryNotNames(){
        var r=convert(fixture(0,1,0,1,1,3));assertNotNull(r.model(),r.report().issues().toString());
        assertTrue(r.report().geometryProduced());assertFalse(r.report().fullMigrationReady());assertEquals(1,r.report().triangleCount());
        assertEquals(4,r.report().unconvertedTailBytes());assertEquals(2,r.report().sourceNodes().size());
        assertEquals(r.report().sourceNodes().get(0).originalName(),r.report().sourceNodes().get(1).originalName());
        assertEquals(List.of("node_0","node_1"),r.model().nodes().stream().map(ModelDocument.Node::id).toList());
        var mesh=r.model().meshes().getFirst();assertEquals(List.of(0,1,2),mesh.indices());
        assertEquals(List.of(0f,.5f,-.5f),mesh.vertices().get(1).position()); // reversed source v2
        assertEquals(List.of(0f,0f,-1f),mesh.vertices().get(0).normal());
        var clip=new AnimationDocument(new ContentId("authored:bind"),r.model().id(),60,1,List.of(),List.of());
        var world=PoseSampler.sample(r.model(),clip,0).nodes().get("node_1");
        assertEquals(1f,world.get(12).floatValue());assertEquals(1.5f,world.get(13).floatValue());assertEquals(0,r.report().maximumWorldResidual());
        assertEquals(r.model(),ModelCodec.decode(ModelCodec.encode(r.model())));
        var distinct=ModelGeometryConverter.convertWithPose(fixture(0,1,0,1,1,4),"distinct.mod",RECIPE,new ContentId("authored:stored"));
        assertNotNull(distinct.model());assertNotNull(distinct.storedPose());assertFalse(distinct.report().fullMigrationReady());
        assertEquals(1.5,PoseSampler.bindPose(distinct.model()).nodes().get("node_1").get(13),1e-6);
        assertEquals(2,PoseSampler.sample(distinct.model(),distinct.storedPose()).nodes().get("node_1").get(13),1e-6);
        assertTrue(distinct.report().issues().stream().anyMatch(i->i.severity().equals("PRESERVED_DIFFERENCE")));
        var unchanged=ModelGeometryConverter.convert(fixture(0,1,0,1,1,3),"explicit.mod",
                new ModelGeometryConverter.Recipe(RECIPE.id(),2,false,false));
        assertNotNull(unchanged.model());assertEquals(List.of(2f,0f,2f),unchanged.model().meshes().getFirst().vertices().get(1).position());
    }
    @Test void malformedRangesWeightsAndWorldMismatchNeverProduceAnApproximateModel(){
        for(byte[] bytes:List.of(fixture(1,1,0,1,1,3),fixture(0,2,0,1,1,3),fixture(0,1,2,1,1,3),
                fixture(0,0,0,1,1,3),fixture(0,1,0,2,1,3),fixture(0,1,0,1,1,4),fixture(0,1,0,1,1,Float.NaN),new byte[25])){
            var r=convert(bytes);assertNull(r.model());assertFalse(r.report().geometryProduced());assertTrue(r.report().issues().stream().anyMatch(i->i.severity().equals("ERROR")));
        }
        var version=fixture(0,1,0,1,1,3);version[8]=99;assertNull(convert(version).model());
        var range=fixture(0,1,0,1,1,3);ByteBuffer.wrap(range).order(ByteOrder.LITTLE_ENDIAN).putShort(range.length-22,(short)99);
        assertNull(convert(range).model());
        var original=fixture(0,1,0,1,1,3);var overlap=Arrays.copyOf(original,original.length+12);
        System.arraycopy(original,original.length-16,overlap,original.length-4,12);
        System.arraycopy(original,original.length-4,overlap,overlap.length-4,4);
        // Header + names + material + two common node records: exact authored mesh offset.
        ByteBuffer.wrap(overlap).order(ByteOrder.LITTLE_ENDIAN).putInt(25+512+580+2*274+8,2);
        var refused=convert(overlap);assertNull(refused.model());assertTrue(refused.report().issues().stream().anyMatch(i->i.detail().contains("overlapping")));
    }
    @Test void normalNormalizationIsRecordedAndSingularOrZeroNormalsAreNotInvented(){
        var r=convert(fixture(0,1,0,1,2,3));assertNotNull(r.model());assertEquals(3,r.report().normalizedNormals());
        assertTrue(r.report().issues().stream().anyMatch(i->i.severity().equals("NORMALIZED")));
        assertNull(convert(fixture(0,1,0,1,0,3)).model());
        assertThrows(IllegalArgumentException.class,()->new ModelGeometryConverter.Recipe(RECIPE.id(),0,true,true));
    }
    @Test void cliWritesManifestLastRefusesExistingOutputAndKeepsOriginalOnlyInReport()throws Exception{
        var input=directory.resolve("source.mod");var original=fixture(0,1,0,1,1,3);Files.write(input,original);
        var output=directory.resolve("converted");var log=new ByteArrayOutputStream();
        String[] args={"--geometry-preview",input.toString(),output.toString(),"authored:triangle","0.5","reflect-z","reverse-winding","LicenseRef-Private-Original-Example"};
        assertEquals(0,ModelConverterCli.run(args,new PrintStream(log)));assertTrue(log.toString().contains("fullMigrationReady=false"));
        var pack=FolderPack.load(output);assertEquals(1,pack.models().size());
        var report=JsonParser.parseString(Files.readString(output.resolve("conversion-report.json"))).getAsJsonObject();
        assertFalse(report.get("fullMigrationReady").getAsBoolean());assertEquals(FolderPack.sha256(original),report.get("sourceSha256").getAsString());
        assertFalse(Files.readString(output.resolve("model.cmodel.json")).contains("Same Source Name"));
        assertThrows(FileAlreadyExistsException.class,()->ModelConverterCli.run(args,System.out));assertArrayEquals(original,Files.readAllBytes(input));
        var refused=directory.resolve("refused");Files.write(input,new byte[25]);args[2]=refused.toString();
        assertEquals(2,ModelConverterCli.run(args,new PrintStream(log)));assertTrue(Files.exists(refused.resolve("conversion-report.json")));
        assertFalse(Files.exists(refused.resolve("pack.json")));assertFalse(Files.exists(refused.resolve("model.cmodel.json")));
        Files.write(input,fixture(0,1,0,1,1,4));var posed=directory.resolve("posed");
        String[] posedArgs={"--geometry-poses",input.toString(),posed.toString(),"authored:triangle","0.5","reflect-z","reverse-winding","LicenseRef-Private-Original-Example","authored:stored"};
        assertEquals(0,ModelConverterCli.run(posedArgs,new PrintStream(log)));var loaded=FolderPack.load(posed);
        assertEquals(1,loaded.poses().size());assertEquals(1,loaded.models().size());
    }
}
