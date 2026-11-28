package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ComponentMotionTest {
    private ComponentPoseTrack.Key key(float time,float value){return new ComponentPoseTrack.Key(time,List.of(value,0f,0f),List.of(),List.of());}
    private ModelDocument model()throws Exception{try(var stream=getClass().getResourceAsStream("/original-probe.cmodel.json")){return ModelCodec.decode(stream.readAllBytes());}}
    @Test void independentFloatTimesClampingDefaultsAndExactEndSurviveTheActualCodecAndPlayer()throws Exception{
        float split=.10012345f,end=.33333334f;var linear=new ComponentPoseTrack.Channel("translation","linear",List.of(key(.1f,0),key(split,2),key(end,4)));
        var rotation=new ComponentPoseTrack.Channel("rotation","step",List.of(new ComponentPoseTrack.Key(0,List.of(0f,0f,0f,1f),List.of(),List.of()),new ComponentPoseTrack.Key(.2f,List.of(0f,1f,0f,0f),List.of(),List.of())));
        var track=new ComponentPoseTrack("root",List.of(3f,2f,1f),List.of(0f,0f,0f,1f),List.of(2f,2f,2f),List.of(linear,rotation));var model=model();var clip=new AnimationDocument(new ContentId("example:component_clip"),model.id(),1,1,List.of(),List.of(),List.of(),List.of(track),end);var decoded=AnimationDocument.decode(clip.encode());assertEquals(clip,decoded);assertEquals(Float.floatToRawIntBits(split),Float.floatToRawIntBits(decoded.components().getFirst().channels().getFirst().keys().get(1).time()));
        assertEquals(0f,PoseSampler.sample(model,clip,0).nodes().get("root").get(12));assertEquals(2f,PoseSampler.sample(model,clip,split).nodes().get("root").get(12));assertEquals(4f,PoseSampler.sample(model,clip,1).nodes().get("root").get(12));assertEquals(2f,PoseSampler.sample(model,clip,.15).nodes().get("root").get(0));
        var player=new AnimationPlayer();player.start(new ContentId("example:move"),clip,false,1,false);player.advanceSeconds(end);assertTrue(player.snapshot().finished());assertEquals((double)end,player.snapshot().tick());
        player.start(new ContentId("example:move"),clip,true,1,false);player.advanceSeconds((double)end*2+.05);assertEquals(.05,player.snapshot().tick(),1e-12);
    }
    @Test void cubicTangentsUseSpanDurationAndQuaternionOutputsNormalizeWithoutASecondClock(){
        var a=new ComponentPoseTrack.Key(0,List.of(0f,0f,0f),List.of(0f,0f,0f),List.of(2f,0f,0f));var b=new ComponentPoseTrack.Key(2,List.of(2f,0f,0f),List.of(0f,0f,0f),List.of(0f,0f,0f));var c=new ComponentPoseTrack.Channel("translation","cubic_hermite",List.of(a,b));assertEquals(1.5f,c.sample(1).getFirst());
        var q=new ComponentPoseTrack.Channel("rotation","cubic_hermite",List.of(new ComponentPoseTrack.Key(0,List.of(0f,0f,0f,1f),List.of(0f,0f,0f,0f),List.of(0f,0f,0f,0f)),new ComponentPoseTrack.Key(1,List.of(0f,1f,0f,0f),List.of(0f,0f,0f,0f),List.of(0f,0f,0f,0f))));var mid=q.sample(.5);assertEquals(Math.sqrt(.5),mid.get(1),1e-7);assertEquals(Math.sqrt(.5),mid.get(3),1e-7);
    }
    @Test void zeroAndMirroredAnimatedScaleAreExplicitFinitePosesWhileConflictingDomainsRefuse()throws Exception{
        var s=new ComponentPoseTrack.Channel("scale","linear",List.of(new ComponentPoseTrack.Key(0,List.of(1f,1f,1f),List.of(),List.of()),new ComponentPoseTrack.Key(1,List.of(-1f,1f,1f),List.of(),List.of())));var t=new ComponentPoseTrack("root",List.of(0f,0f,0f),List.of(0f,0f,0f,1f),List.of(1f,1f,1f),List.of(s));var model=model();var clip=new AnimationDocument(new ContentId("example:collapse_components"),model.id(),1,1,List.of(),List.of(),List.of(),List.of(t),1f);assertEquals(0f,PoseSampler.sample(model,clip,.5).nodes().get("root").getFirst());assertEquals(-1f,PoseSampler.sample(model,clip,1).nodes().get("root").getFirst());
        assertThrows(IllegalArgumentException.class,()->new ComponentPoseTrack(t.node(),t.translation(),t.rotation(),t.scale(),List.of(s,s)));assertThrows(IllegalArgumentException.class,()->new AnimationDocument(clip.id(),model.id(),1,2,List.of(),List.of(),List.of(),List.of(t),1f));
    }
}
