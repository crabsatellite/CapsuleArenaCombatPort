package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import dev.combatcontent.protocol.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.*;
import dev.capsulearena.data.SourceAssetIdentity;
import dev.capsulearena.format.ZoaAniFile;
import dev.capsulearena.format.ZoaAniParser;
import dev.capsulearena.format.SourceAniLayout;
import dev.capsulearena.format.SourceAniRigProjection;
import org.junit.jupiter.api.Test;
import java.io.ByteArrayInputStream;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceAniCurveInputsTest {
    private static float[] identity(){float[] out=new float[16];for(int i=0;i<16;i++)out[i]=ModelDocument.IDENTITY.get(i);return out;}
    static ZoaAniFile source(){return new ZoaAniFile(3,10,List.of(
            new ZoaAniFile.AniBone(0,"Exact Case",identity(),identity(),new float[]{1,1,1},new float[]{0,0,0,1},new float[]{0,0,0},
                    List.of(),List.of(new ZoaAniFile.AniKeyframe(0,10,new float[]{0,0,0,1})),List.of(new ZoaAniFile.AniKeyframe(0,10,new float[]{-0f,2,3}))),
            new ZoaAniFile.AniBone(1,"Rotationless",identity(),identity(),new float[]{1,1,1},new float[]{0,0,0,1},new float[]{0,0,0},
                    List.of(),List.of(),List.of(new ZoaAniFile.AniKeyframe(0,10,new float[]{9,8,7})))) ,"authored-input.ani");}
    static AnimationDocument document(){return new AnimationDocument(new ContentId("author:clip"),new ContentId("author:rig"),30,10,List.of(),List.of(),List.of(
            new IntervalPoseTrack("node_0","raw32_sqt",List.of(),List.of(),List.of(new IntervalPoseTrack.Span(0,10,List.of(0f,0f,0f,1f))),List.of(new IntervalPoseTrack.Span(0,10,List.of(-0f,2f,3f)))),
            new IntervalPoseTrack("node_1","affine",ModelDocument.IDENTITY,List.of(),List.of(),List.of())));}
    @Test void completeTypedInputSuppliesAllMetadataAndPreservesTheLoadedReferenceIdentityWithoutDecoderCalls()throws Exception{
        var source=source();byte[] header=header(),aliases=aliases(),reference=SourceAniLayout.encode(source,header,aliases),curves=document().encode();
        var metadata=SourceAniRigProjection.metadata(source,document());byte[] rig=metadata.encode(),proof=SourceAniRigProjection.proof(reference);
        var original=SourceAssetIdentity.loadedBytes("source:animation.ani",reference,3);var index=rigIndex(original,curves,rig,proof);SourceAniCurveInputs.clear();
        long before=ZoaAniParser.decoderCallsOnThisThread();var selected=SourceAniCurveInputs.selectRig(SourceMcAnimationInputs.adapt(rigProvider(index,curves,rig,proof)),original,reference,"source.ani");
        assertEquals(before,ZoaAniParser.decoderCallsOnThisThread());assertNotNull(selected);assertFalse(selected.provenance().originalDecoded());assertEquals(original,selected.provenance().original());
        assertEquals(FolderPack.sha256(rig),selected.provenance().metadata().sha256());assertEquals(original.sha256(),selected.provenance().sourceProjectionSha256());
        assertNotSame(source.getBones().getFirst(),selected.data().getBones().getFirst());assertNotSame(source.getBones().get(1),selected.data().getBones().get(1));
        var a=new AnimationClip(source);var b=new AnimationClip(selected.data());
        for(int i=0;i<2;i++){assertArrayEquals(a.getRestWorldTM(i),b.getRestWorldTM(i));assertArrayEquals(a.getRestLocalTM(i),b.getRestLocalTM(i));for(float frame:new float[]{0,1.25f,5,10})assertArrayEquals(a.sampleSQT(i,frame).toMatrix(),b.sampleSQT(i,frame).toMatrix());}
        assertEquals(9f,b.sampleSQT(1,5).toMatrix()[12]);assertArrayEquals(identity(),b.getBakedLocalTM(1,5));SourceAniCurveInputs.clear();
    }
    @Test void validHashesCannotConcealChangedRigDataAndMissingTypedDataCannotFallBackToOriginal()throws Exception{
        var source=source();byte[] reference=SourceAniLayout.encode(source,header(),aliases()),curves=document().encode(),proof=SourceAniRigProjection.proof(reference);
        var original=SourceAssetIdentity.loadedBytes("source:animation.ani",reference,3);var metadata=SourceAniRigProjection.metadata(source,document());
        var n=metadata.nodes().getFirst();var changedModel=new ArrayList<>(n.modelReference());changedModel.set(12,2f);var nodes=new ArrayList<>(metadata.nodes());nodes.set(0,new AnimationRigDocument.Node(n.id(),n.localReference(),changedModel,n.scaleReference(),n.rotationReference(),n.translationReference(),n.auxiliaryScale(),n.auxiliaryRotation(),n.auxiliaryTranslation()));
        byte[] changed=new AnimationRigDocument(metadata.id(),metadata.animation(),nodes).encode();var index=rigIndex(original,curves,changed,proof);SourceAniCurveInputs.clear();long before=ZoaAniParser.decoderCallsOnThisThread();
        assertThrows(IllegalArgumentException.class,()->SourceAniCurveInputs.selectRig(SourceMcAnimationInputs.adapt(rigProvider(index,curves,changed,proof)),original,reference,"source.ani"));assertEquals(before,ZoaAniParser.decoderCallsOnThisThread());
        byte[] rig=metadata.encode();var valid=rigIndex(original,curves,rig,proof);var provider=rigProvider(valid,curves,rig,proof);SourceAniCurveInputs.clear();
        ResourceProvider missing=location->location.toString().equals("author:rig.json")?Optional.empty():provider.getResource(location);
        assertThrows(java.io.IOException.class,()->SourceAniCurveInputs.selectRig(SourceMcAnimationInputs.adapt(missing),original,reference,"source.ani"));assertEquals(before,ZoaAniParser.decoderCallsOnThisThread());SourceAniCurveInputs.clear();
    }
    // Bytes 5..8 are the original u32 terminal frame (ZoaGraphics 0x100224C0 reader,
    // 0x100217F0 writer): frame 10 leaves bytes 6..8 zero.
    static byte[] header(){var b=java.nio.ByteBuffer.allocate(13).order(java.nio.ByteOrder.LITTLE_ENDIAN);b.put(new byte[]{'Z','O','A',0,3,10,0,0}).putInt(512).put((byte)11);return b.array();}
    static byte[] aliases(){byte[] names=new byte[512];byte[] a="Exact Case".getBytes(java.nio.charset.StandardCharsets.UTF_16LE),b="Rotationless".getBytes(java.nio.charset.StandardCharsets.UTF_16LE);System.arraycopy(a,0,names,0,a.length);System.arraycopy(b,0,names,256,b.length);names[511]=42;return names;}
    static JsonObject rigIndex(SourceAssetIdentity source,byte[] curves,byte[] metadata,byte[] proof){var row=new JsonObject();row.addProperty("sourceResource",source.resource());row.addProperty("sourceSha256",source.sha256());row.addProperty("clipResource","author:clip.json");row.addProperty("clipSha256",FolderPack.sha256(curves));row.addProperty("clip","author:clip");row.addProperty("rig","author:rig");row.addProperty("metadataResource","author:rig.json");row.addProperty("metadataSha256",FolderPack.sha256(metadata));row.addProperty("proofResource","author:proof.json");row.addProperty("proofSha256",FolderPack.sha256(proof));var rows=new JsonArray();rows.add(row);var root=new JsonObject();root.addProperty("schemaVersion",2);root.add("mappings",rows);return root;}
    private static ResourceProvider rigProvider(JsonObject index,byte[] curves,byte[] rig,byte[] proof){var data=Map.of((ContentIdentity.namespace()+":animation-curve-inputs.json"),index.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),"author:clip.json",curves,"author:rig.json",rig,"author:proof.json",proof);var resources=new HashMap<ResourceLocation,Resource>();data.forEach((key,value)->resources.put(ResourceLocation.parse(key),new Resource(null,()->new ByteArrayInputStream(value))));return ResourceProvider.fromMap(resources);}
    @Test void externalKeysAreTheActualNewInputWhileRotationlessTransitionMetadataStaysOriginal() {
        var source=source();var selected=SourceAniCurveInputs.apply(source,document());
        assertNotSame(source.getBones().getFirst().getRotKeys().getFirst().values(),selected.getBones().getFirst().getRotKeys().getFirst().values());
        assertSame(source.getBones().get(1),selected.getBones().get(1));assertEquals("Exact Case",selected.getBones().getFirst().getName());
        var before=new AnimationClip(source);var after=new AnimationClip(selected);
        for(int bone=0;bone<2;bone++)for(float at:new float[]{0,1.25f,5,10})assertArrayEquals(before.sampleSQT(bone,at).toMatrix(),after.sampleSQT(bone,at).toMatrix());
        assertEquals(9f,after.sampleSQT(1,5).toMatrix()[12]);assertArrayEquals(identity(),after.getBakedLocalTM(1,5));
        var changed=document();var intervals=new ArrayList<>(changed.intervalTracks());intervals.set(0,new IntervalPoseTrack("node_0","raw32_sqt",List.of(),List.of(),intervals.getFirst().rotation(),List.of(new IntervalPoseTrack.Span(0,10,List.of(0f,2f,3f)))));
        assertThrows(IllegalArgumentException.class,()->SourceAniCurveInputs.apply(source,new AnimationDocument(changed.id(),changed.model(),30,10,List.of(),List.of(),intervals)));
    }
    @Test void originalAndConvertedIdentitiesStayDistinctAndMalformedSelectedInputsNeverFallBack() throws Exception {
        var original=SourceAssetIdentity.parsedBytes("source:animation.ani",new byte[]{1,2,3},1);byte[] encoded=document().encode();
        var row=new JsonObject();row.addProperty("sourceResource",original.resource());row.addProperty("sourceSha256",original.sha256());row.addProperty("clipResource","author:clip.canim.json");row.addProperty("clipSha256",FolderPack.sha256(encoded));row.addProperty("clip","author:clip");row.addProperty("rig","author:rig");
        var rows=new JsonArray();rows.add(row);var root=new JsonObject();root.addProperty("schemaVersion",1);root.add("mappings",rows);
        SourceAniCurveInputs.clear();var selected=SourceAniCurveInputs.select(SourceMcAnimationInputs.adapt(provider(root,encoded)),original,source());
        assertEquals(original,selected.provenance().original());assertEquals(FolderPack.sha256(encoded),selected.provenance().converted().sha256());assertNotEquals(original.sha256(),selected.provenance().converted().sha256());
        row.addProperty("clipSha256","0".repeat(64));SourceAniCurveInputs.clear();assertThrows(IllegalArgumentException.class,()->SourceAniCurveInputs.select(SourceMcAnimationInputs.adapt(provider(root,encoded)),original,source()));
        row.addProperty("clipSha256",FolderPack.sha256(encoded));row.addProperty("sourceSha256","0".repeat(64));SourceAniCurveInputs.clear();assertThrows(IllegalArgumentException.class,()->SourceAniCurveInputs.select(SourceMcAnimationInputs.adapt(provider(root,encoded)),original,source()));
        row.addProperty("sourceSha256",original.sha256());rows.add(row.deepCopy());SourceAniCurveInputs.clear();assertThrows(IllegalArgumentException.class,()->SourceAniCurveInputs.select(SourceMcAnimationInputs.adapt(provider(root,encoded)),original,source()));
        SourceAniCurveInputs.clear();assertNull(SourceAniCurveInputs.select(SourceAniCurveInputs.ByteResources.EMPTY,original,source()));SourceAniCurveInputs.clear();
    }
    private static ResourceProvider provider(JsonObject root,byte[] encoded){
        byte[] index=root.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return ResourceProvider.fromMap(Map.of(ResourceLocation.parse((ContentIdentity.namespace()+":animation-curve-inputs.json")),new Resource(null,()->new ByteArrayInputStream(index)),
                ResourceLocation.parse("author:clip.canim.json"),new Resource(null,()->new ByteArrayInputStream(encoded))));
    }
}
