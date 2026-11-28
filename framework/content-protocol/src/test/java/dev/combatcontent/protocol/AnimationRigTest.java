package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AnimationRigTest {
    private static ContentId id(String name){return new ContentId("author:"+name);}
    private static List<Float> matrix(float x){var result=new ArrayList<>(ModelDocument.IDENTITY);result.set(12,x);return result;}
    private static IntervalPoseTrack.Span span(Float...values){return new IntervalPoseTrack.Span(0,10,List.of(values));}
    private static AnimationRigDocument.Node node(List<IntervalPoseTrack.Span> extra){return new AnimationRigDocument.Node("node",matrix(7),matrix(19),List.of(2f,3f,4f),List.of(0f,0f,0f,1.000001f),List.of(-0f,2f,3f),List.of(),List.of(),extra);}
    private static AnimationDocument clip(){return new AnimationDocument(id("clip"),id("rig"),30,10,List.of(),List.of(),List.of(new IntervalPoseTrack("node","affine",matrix(7),List.of(),List.of(),List.of())));}
    @Test void storedMatricesAndTransitionSqtRemainIndependentAndPreserveSignedZero(){
        var rig=new AnimationRigDocument(id("rig"),id("clip"),List.of(node(List.of(span(99f,8f,7f)))));var clip=clip();rig.bind(clip);
        var decoded=AnimationRigDocument.decode(rig.encode());assertEquals(rig,decoded);assertEquals(7f,rig.sampleLocals(clip,5).get("node").get(12));
        var sqt=rig.sampleSqt(rig.nodes().getFirst(),clip.intervalTracks().getFirst(),5);assertEquals(99f,sqt.translation().getFirst());assertEquals(1.000001f,sqt.rotation().get(3));
        assertEquals(19f,decoded.nodes().getFirst().modelReference().get(12));assertEquals(Float.floatToRawIntBits(-0f),Float.floatToRawIntBits(decoded.nodes().getFirst().translationReference().getFirst()));
        assertThrows(UnsupportedOperationException.class,()->rig.sampleLocals(clip,5).clear());
    }
    @Test void rigOnlyPackClosesItsOwnDataReferencesWithoutInventingGeometry()throws Exception{
        var rig=new AnimationRigDocument(id("rig"),id("clip"),List.of(node(List.of())));var clip=clip();byte[] a=rig.encode(),b=clip.encode();
        var manifest=new PackManifest(id("pack"),"Authored",List.of(new PackManifest.Entry(rig.id(),"animation_rig","rig.json",FolderPack.sha256(a)),new PackManifest.Entry(clip.id(),"animation","clip.json",FolderPack.sha256(b))));
        var pack=FolderPack.load(manifest.encode(),Map.of("rig.json",a,"clip.json",b));assertEquals(rig,pack.rigs().get(rig.id()));assertTrue(pack.models().isEmpty());assertEquals(clip,pack.animations().get(clip.id()));
        assertThrows(UnsupportedOperationException.class,()->pack.rigs().clear());
        var missing=new AnimationRigDocument(id("rig"),id("wrong_clip"),rig.nodes());
        assertThrows(IllegalArgumentException.class,()->missing.bind(clip));
    }
    @Test void duplicateOwnershipUnknownFieldsAndIncoherentReferencesAreRejected(){
        var rig=new AnimationRigDocument(id("rig"),id("clip"),List.of(node(List.of(span(1f,2f,3f)))));
        var raw=new AnimationDocument(id("clip"),id("rig"),30,10,List.of(),List.of(),List.of(new IntervalPoseTrack("node","raw32_sqt",List.of(),List.of(),List.of(span(0f,0f,0f,1f)),List.of())));
        assertThrows(IllegalArgumentException.class,()->rig.bind(raw));assertThrows(IllegalArgumentException.class,()->new AnimationRigDocument(id("rig"),id("clip"),List.of(node(List.of()),node(List.of()))));
        var json=com.google.gson.JsonParser.parseString(new String(rig.encode(),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();json.addProperty("inferHierarchy",true);
        assertThrows(IllegalArgumentException.class,()->AnimationRigDocument.decode(json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        var zero=new ArrayList<>(ModelDocument.IDENTITY);zero.set(0,0f);assertDoesNotThrow(()->new AnimationRigDocument.Node("collapsed",zero,zero,List.of(0f,1f,1f),List.of(0f,0f,0f,0f),List.of(0f,0f,0f),List.of(),List.of(),List.of()));
    }
}
