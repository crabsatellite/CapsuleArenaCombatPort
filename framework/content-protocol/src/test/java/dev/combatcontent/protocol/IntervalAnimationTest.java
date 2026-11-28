package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class IntervalAnimationTest {
    private static ModelDocument model() throws Exception { return ModelCodec.decode(Files.readAllBytes(Path.of("examples/articulated-probe/models/probe.cmodel.json"))); }
    private static IntervalPoseTrack.Span span(int a,int b,Float...values){return new IntervalPoseTrack.Span(a,b,List.of(values));}
    private static IntervalPoseTrack track(String node){return new IntervalPoseTrack(node,"raw32_sqt",List.of(),List.of(),
            List.of(span(2,4,0f,0f,0f,1f),span(8,10,0f,1f,0f,0f)),
            List.of(span(2,4,0f,0f,0f),span(8,10,8f,4f,0f)));}

    @Test void explicitVersion3CollapseMirrorAndRecoveryKeepHierarchySocketsAndOldAdmission() throws Exception {
        var model=model();var scales=List.of(span(0,2,1f,1f,1f),span(4,6,-0f,0f,0f),span(8,10,-1f,1f,1f));
        var raw=IntervalPoseTrack.rawSqt("body",scales,List.of(span(0,10,0f,0f,0f,1f)),List.of());assertTrue(raw.permitsDegenerate());
        var clip=new AnimationDocument(new ContentId("author:collapse"),model.id(),60,10,List.of(),List.of(),List.of(raw));
        assertEquals(clip,AnimationDocument.decode(clip.encode()));var text=new String(clip.encode(),java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(text.contains("\"version\": 3"));assertThrows(IllegalArgumentException.class,()->AnimationDocument.decode(text.replace("\"version\": 3","\"version\": 2").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThrows(IllegalArgumentException.class,()->new IntervalPoseTrack("body","raw32_sqt",List.of(),scales,raw.rotation(),List.of()));
        var collapsed=PoseSampler.sample(model,clip,5);assertEquals(0f,collapsed.nodes().get("arm").get(13));assertEquals(0f,collapsed.sockets().get("tip").get(12));
        assertEquals(collapsed,PoseSampler.sampleLayers(model,List.of(new PoseSampler.Layer(clip,5,Set.of("body")))));
        var mirrored=PoseSampler.sample(model,clip,8);assertEquals(-1f,mirrored.nodes().get("body").get(0));assertEquals(-1.2f,mirrored.sockets().get("tip").get(12),.000001);
        assertEquals(1f,PoseSampler.sample(model,clip,0).nodes().get("body").get(0));
        var zero=new ArrayList<>(ModelDocument.IDENTITY);zero.set(0,0f);var affine=IntervalPoseTrack.affine("body",zero);assertEquals("affine_degenerate",affine.mode());assertEquals(zero,affine.sample(0));
        assertThrows(IllegalArgumentException.class,()->new PoseDocument.NodePose("body",zero));assertThrows(IllegalArgumentException.class,()->new ModelDocument.Node("body",null,zero));
        var tiny=new ArrayList<>(ModelDocument.IDENTITY);tiny.set(0,1e-30f);assertThrows(IllegalArgumentException.class,()->PoseSampler.multiply(tiny,tiny),"older multiplication must still reject a singular product");
        assertEquals(Float.floatToRawIntBits(-0f),Float.floatToRawIntBits(AnimationDocument.decode(clip.encode()).intervalTracks().getFirst().scale().get(1).values().getFirst()));
    }

    @Test void heldIntervalsFractionalGapsHierarchyAndLayersUseTheExistingPoseEntry() throws Exception {
        var model=model();var clip=new AnimationDocument(new ContentId("author:interval"),model.id(),60,10,List.of(),List.of(),List.of(track("body")));
        assertEquals(clip,AnimationDocument.decode(clip.encode()));assertTrue(new String(clip.encode(),java.nio.charset.StandardCharsets.UTF_8).contains("\"version\": 2"));
        for(double at:List.of(0d,2d,4d))assertEquals(0f,PoseSampler.sample(model,clip,at).nodes().get("body").get(12));
        var middle=PoseSampler.sample(model,clip,6);assertEquals(4f,middle.nodes().get("body").get(12));assertEquals(2.4f,middle.nodes().get("arm").get(13),.00001);
        assertEquals(0f,middle.nodes().get("body").get(0),.000001);
        assertEquals(8f,PoseSampler.sample(model,clip,99).nodes().get("body").get(12));
        assertEquals(middle,PoseSampler.sampleLayers(model,List.of(new PoseSampler.Layer(clip,6,Set.of("body")))));
        assertThrows(UnsupportedOperationException.class,()->clip.intervalTracks().clear());
    }
    @Test void sharedEndpointPrecedenceAndRawQuaternionCoefficientsAreRetained() throws Exception {
        var model=model();var overlap=new IntervalPoseTrack("body","raw32_sqt",List.of(),List.of(),List.of(span(0,10,0f,0f,0f,1f)),
                List.of(span(0,4,1f,0f,0f),span(4,10,2f,0f,0f)));
        assertEquals(1f,overlap.sample(4).get(12));assertEquals(2f,overlap.sample(Math.nextUp(4f)).get(12));
        var raw=new IntervalPoseTrack("body","raw32_sqt",List.of(),List.of(),List.of(span(0,10,0f,0f,.5f,.86605f)),List.of());
        assertEquals(.5f,raw.sample(3).get(0)); // Normalizing the input would change this coefficient.
        var affine=new IntervalPoseTrack("body","affine",ModelDocument.IDENTITY,List.of(),List.of(),List.of());assertEquals(ModelDocument.IDENTITY,affine.sample(100));
        var old=AnimationDocument.decode(Files.readAllBytes(Path.of("examples/articulated-probe/animations/swing.canim.json")));
        assertTrue(old.intervalTracks().isEmpty());assertFalse(new String(old.encode(),java.nio.charset.StandardCharsets.UTF_8).contains("intervalTracks"));old.bind(model);
    }
    @Test void incoherentOrUnsupportedCurvesAreRefusedBeforeBinding() throws Exception {
        assertThrows(IllegalArgumentException.class,()->new IntervalPoseTrack("body","raw32_sqt",List.of(),List.of(),List.of(),List.of()));
        assertThrows(IllegalArgumentException.class,()->new IntervalPoseTrack("body","raw32_sqt",List.of(),List.of(),List.of(span(0,10,0f,0f,0f,2f)),List.of()));
        assertThrows(IllegalArgumentException.class,()->new IntervalPoseTrack("body","raw32_sqt",List.of(),List.of(span(0,2,1f,1f,1f),span(4,10,-1f,1f,1f)),List.of(span(0,10,0f,0f,0f,1f)),List.of()));
        assertThrows(IllegalArgumentException.class,()->new IntervalPoseTrack("body","affine",ModelDocument.IDENTITY,List.of(span(0,1,1f,1f,1f)),List.of(),List.of()));
        var model=model();var missing=new AnimationDocument(new ContentId("author:missing"),model.id(),60,10,List.of(),List.of(),List.of(track("missing")));
        assertThrows(IllegalArgumentException.class,()->missing.bind(model));
        assertThrows(IllegalArgumentException.class,()->new AnimationDocument(new ContentId("author:duplicate"),model.id(),60,10,List.of(),List.of(),List.of(track("body"),track("body"))));
        var valid=new AnimationDocument(new ContentId("author:refuse"),model.id(),60,10,List.of(),List.of(),List.of(track("body")));
        var root=com.google.gson.JsonParser.parseString(new String(valid.encode(),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();root.addProperty("guessRestPose",true);
        assertThrows(IllegalArgumentException.class,()->AnimationDocument.decode(root.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
}
