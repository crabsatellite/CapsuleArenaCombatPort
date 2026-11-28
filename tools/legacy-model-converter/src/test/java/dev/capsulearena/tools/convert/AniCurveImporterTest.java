package dev.capsulearena.tools.convert;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import dev.capsulearena.format.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AniCurveImporterTest {
    @TempDir Path directory;
    static byte[] fixture(boolean rotation) {
        var b=ByteBuffer.allocate(13+256+180+16+(rotation?40:0)+32).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'Z','O','A',0,3,10,0,0}).putInt(256).put((byte)0);
        b.put("Original Name".getBytes(java.nio.charset.StandardCharsets.UTF_16LE));b.position(13+256);
        for(float v:ModelDocument.IDENTITY)b.putFloat(v);for(float v:new float[]{1,1,1,0,0,0,1,0,0,0})b.putFloat(v);
        for(float v:ModelDocument.IDENTITY)b.putFloat(v);b.putInt(1).putInt(rotation?2:0).putInt(2);
        b.putInt(10<<16).putFloat(1).putFloat(1).putFloat(1);
        if(rotation){b.putInt(2|(4<<16)).putFloat(0).putFloat(0).putFloat(0).putFloat(1);b.putInt(8|(10<<16)).putFloat(0).putFloat(1).putFloat(0).putFloat(0);}
        b.putInt(2|(4<<16)).putFloat(-0f).putFloat(1).putFloat(2);b.putInt(8|(10<<16)).putFloat(8).putFloat(4).putFloat(0);
        return b.array();
    }
    private static AniCurveImporter.Converted convert(byte[] input){return AniCurveImporter.convert(input,"authored.ani",new ContentId("author:clip"),new ContentId("author:rig"),30);}
    @Test void explicitDegenerateProfilesPreserveSourceBytesIncludingSignedZeroAndAffineRotationGate(){
        for(boolean rotation:List.of(true,false)){
            byte[] old=fixture(rotation);var original=ZoaAniParser.parse(old,"authored.ani");var node=original.getBones().getFirst();var local=node.getRestLocalTM().clone();if(!rotation)local[0]=0;
            var changed=new ZoaAniFile.AniBone(node.getIndex(),node.getName(),local,node.getRestWorldTM(),node.getRestScale(),node.getRestQuat(),node.getRestPos(),
                    List.of(new ZoaAniFile.AniKeyframe(0,2,new float[]{1,1,1}),new ZoaAniFile.AniKeyframe(4,6,new float[]{-0f,0,0}),new ZoaAniFile.AniKeyframe(8,10,new float[]{-1,1,1})),node.getRotKeys(),node.getPosKeys());
            var source=new ZoaAniFile(3,10,List.of(changed),"authored.ani");byte[] bytes=SourceAniLayout.encode(source,Arrays.copyOf(old,13),Arrays.copyOfRange(old,13,13+256));var converted=convert(bytes);
            var clip=AnimationDocument.decode(converted.document().encode());assertEquals(rotation?"raw32_sqt_degenerate":"affine_degenerate",clip.intervalTracks().getFirst().mode());
            var rig=SourceAniRigProjection.metadata(converted.source(),clip);long before=ZoaAniParser.decoderCallsOnThisThread();
            var projected=SourceAniRigProjection.materialize(rig,clip,SourceAniRigProjection.proof(bytes),"authored.ani");assertEquals(before,ZoaAniParser.decoderCallsOnThisThread());assertArrayEquals(bytes,projected.sourceProjection());
            var atZero=rig.sampleLocals(clip,5).get("node_0");assertEquals(0f,atZero.get(0),0f);assertEquals(Float.floatToRawIntBits(-0f),Float.floatToRawIntBits(projected.data().getBones().getFirst().getScaleKeys().get(1).values()[0]));
        }
    }
    @Test void completeRigProjectionPreservesOpaquePaddingAndStaticTransitionChannelsWithoutDecoding(){
        for(boolean rotation:List.of(true,false)){
            byte[] bytes=fixture(rotation);bytes[6]=7;bytes[7]=9;bytes[12]=11;bytes[13+254]=42;
            var converted=convert(bytes);var rig=AnimationRigDocument.decode(SourceAniRigProjection.metadata(converted.source(),converted.document()).encode());
            long before=ZoaAniParser.decoderCallsOnThisThread();var projection=SourceAniRigProjection.materialize(rig,converted.document(),SourceAniRigProjection.proof(bytes),"authored.ani");
            assertEquals(before,ZoaAniParser.decoderCallsOnThisThread());assertArrayEquals(bytes,projection.sourceProjection());
            assertEquals("Original Name",projection.data().getBones().getFirst().getName());
            if(!rotation){assertEquals(3,rig.nodes().getFirst().auxiliaryKeys());assertEquals(2,projection.data().getBones().getFirst().getPosKeys().size());}
        }
    }
    @Test void literalCurveIntervalsAndRawCoefficientsSurviveIndependentDocumentRoundTrip() {
        var result=convert(fixture(true));var document=AnimationDocument.decode(result.document().encode());assertEquals(result.document(),document);
        var track=document.intervalTracks().getFirst();assertEquals("node_0",track.node());assertEquals("raw32_sqt",track.mode());
        assertEquals(2,track.rotation().getFirst().start());assertEquals(4,track.rotation().getFirst().end());
        assertEquals(Float.floatToRawIntBits(-0f),Float.floatToRawIntBits(track.translation().getFirst().values().getFirst()));
        assertFalse(new String(document.encode(),java.nio.charset.StandardCharsets.UTF_8).contains("Original Name"));
        assertEquals(0,result.retainedRotationlessKeys());assertEquals(4f,track.sample(6).get(12),.00001);
        var affine=convert(fixture(false));assertEquals("affine",affine.document().intervalTracks().getFirst().mode());assertEquals(3,affine.retainedRotationlessKeys());
    }
    @Test void unknownLayoutsNegativeCountsTruncationAndTailsNeverBecomeCleanClips() {
        byte[] source=fixture(true);for(int offset:new int[]{0,4,5,8}){byte[] changed=source.clone();changed[offset]=(byte)(offset==8?1:0);assertThrows(IllegalArgumentException.class,()->convert(changed));}
        byte[] counts=source.clone();ByteBuffer.wrap(counts).order(ByteOrder.LITTLE_ENDIAN).putInt(13+256+168,-1);assertThrows(IllegalArgumentException.class,()->convert(counts));
        assertThrows(IllegalArgumentException.class,()->convert(Arrays.copyOf(source,source.length-1)));
        assertThrows(IllegalArgumentException.class,()->convert(Arrays.copyOf(source,source.length+1)));
        int nodes=17,record=180+2000*16+2000*20+2000*16;
        var large=ByteBuffer.allocate(13+nodes*256+nodes*record).order(ByteOrder.LITTLE_ENDIAN);
        large.put(new byte[]{'Z','O','A',0,3,10,0,0}).putInt(nodes*256).put((byte)0);
        for(int i=0;i<nodes;i++)large.position(13+nodes*256+i*record+168).putInt(2000).putInt(2000).putInt(2000);
        assertTrue(assertThrows(IllegalArgumentException.class,()->convert(large.array())).getMessage().contains("total ANI curve budget"));
    }
    @Test void entireRecipeQualifiesBeforePublishingAndNeverOverwritesExistingPacks() throws Exception {
        byte[] bytes=fixture(true);Files.write(directory.resolve("source.ani"),bytes);
        var root=new JsonObject();root.addProperty("schemaVersion",1);root.addProperty("licenseDeclaration","Authored fixture");var inputs=new JsonArray();var row=new JsonObject();
        row.addProperty("input","source.ani");row.addProperty("sha256",FolderPack.sha256(bytes));row.addProperty("sourceResource","source:animations/clip.ani");row.addProperty("clip","author:clip");row.addProperty("rig","author:rig");row.addProperty("ticksPerSecond",30);inputs.add(row);root.add("inputs",inputs);
        Path recipe=directory.resolve("recipe.json"),pack=directory.resolve("pack");Files.writeString(recipe,root.toString());AniCurveImporter.run(new String[]{recipe.toString(),pack.toString()},System.out);
        assertTrue(Files.isRegularFile(pack.resolve("pack.mcmeta")));var report=JsonParser.parseString(Files.readString(pack.resolve("conversion-report.json"))).getAsJsonObject();
        assertFalse(report.getAsJsonArray("inputs").get(0).getAsJsonObject().get("fullAniImport").getAsBoolean());
        assertThrows(FileAlreadyExistsException.class,()->AniCurveImporter.run(new String[]{recipe.toString(),pack.toString()},System.out));
        row.addProperty("sha256","0".repeat(64));Files.writeString(recipe,root.toString());Path refused=directory.resolve("refused");
        assertThrows(java.io.IOException.class,()->AniCurveImporter.run(new String[]{recipe.toString(),refused.toString()},System.out));assertFalse(Files.exists(refused));
        row.addProperty("sha256",FolderPack.sha256(bytes));row.addProperty("ticksPerSecond",60);Files.writeString(recipe,root.toString());
        assertThrows(IllegalArgumentException.class,()->AniCurveImporter.run(new String[]{recipe.toString(),refused.toString()},System.out));assertFalse(Files.exists(refused));
        row.addProperty("ticksPerSecond",30);var second=row.deepCopy();second.addProperty("sourceResource","source:animations/other.ani");second.addProperty("clip","author:other_clip");second.addProperty("rig","author:other_rig");inputs.add(second);Files.writeString(recipe,root.toString());
        Path shared=directory.resolve("shared");AniCurveImporter.runRigs(new String[]{recipe.toString(),shared.toString()},System.out);
        try(var proofs=Files.list(shared.resolve(("assets/"+ToolContentIdentity.namespace()+"/animation-layout-proofs")))){assertEquals(1,proofs.count(),"two clips share one immutable layout proof");}
    }
}
