package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AnimationBinaryTest {
    private static ContentId id(String v){return new ContentId("author:"+v);}
    private static IntervalPoseTrack.Span span(int a,int b,Float...values){return new IntervalPoseTrack.Span(a,b,List.of(values));}
    private static AnimationDocument.Key key(int tick,float x,List<Float> q){return new AnimationDocument.Key(tick,List.of(x,-0f,.1f),q,List.of(1f,1f,1f));}
    private static List<Float> matrix(float x){return List.of(1f,0f,0f,0f,0f,1f,0f,0f,0f,0f,1f,0f,x,2f,3f,1f);}

    private static AnimationDocument keyed(){
        return new AnimationDocument(id("keyed"),id("rig"),60,4,List.of(
                new AnimationDocument.Track("body","linear_trs",List.of(key(0,.30000001f,List.of(0f,0f,0f,1f)),key(4,-7.5e-12f,List.of(0f,.70710677f,0f,.70710677f)))),
                new AnimationDocument.Track("arm","step",List.of(key(0,1f,List.of(0f,0f,0f,-1f))))),
                List.of(new AnimationDocument.Marker(1,id("fire")),new AnimationDocument.Marker(1,id("sound"))));
    }
    private static AnimationDocument interval(){
        var raw=IntervalPoseTrack.rawSqt("body",List.of(span(0,2,1f,1f,1f),span(4,6,-0f,0f,0f),span(8,10,-1f,1f,1f)),
                List.of(span(0,10,0f,0f,0f,1f)),List.of(span(2,4,0f,0f,0f),span(8,10,8f,4f,1.0000001f)));
        return new AnimationDocument(id("interval"),id("rig"),30,10,List.of(),List.of(),
                List.of(raw,new IntervalPoseTrack("arm","affine",matrix(.25f),List.of(),List.of(),List.of())));
    }
    private static AnimationDocument component(){
        var translation=new ComponentPoseTrack.Channel("translation","cubic_hermite",List.of(
                new ComponentPoseTrack.Key(0,List.of(0f,1f,2f),List.of(0f,0f,0f),List.of(.5f,0f,-0f)),
                new ComponentPoseTrack.Key(.33333334f,List.of(4f,1f,2f),List.of(1f,0f,0f),List.of(0f,0f,0f))));
        var rotation=new ComponentPoseTrack.Channel("rotation","step",List.of(new ComponentPoseTrack.Key(0,List.of(0f,0f,0f,1f),List.of(),List.of())));
        var track=new ComponentPoseTrack("body",List.of(0f,0f,0f),List.of(0f,0f,0f,1f),List.of(1f,1f,1f),List.of(translation,rotation));
        return new AnimationDocument(id("component"),id("rig"),30,1,List.of(),List.of(),List.of(),List.of(track),.33333334f);
    }

    @Test void everyProfileRoundTripsToTheSameRecordAndJson(){
        for(var clip:List.of(keyed(),interval(),component())){
            byte[] binary=clip.encodeBinary();
            var back=AnimationDocument.decode(binary);
            assertEquals(clip,back,clip.id().value());
            assertArrayEquals(clip.encode(),back.encode(),clip.id().value());
            assertEquals(back,AnimationDocument.decode(back.encode()),"JSON form still decodes");
            assertTrue(binary.length<clip.encode().length,"binary is smaller than JSON");
        }
    }

    @Test void floatBitsSurviveExactly(){
        var back=AnimationDocument.decode(interval().encodeBinary());
        float zero=back.intervalTracks().getFirst().scale().get(1).values().getFirst();
        assertEquals(Float.floatToRawIntBits(-0f),Float.floatToRawIntBits(zero));
        assertEquals(Float.floatToRawIntBits(1.0000001f),Float.floatToRawIntBits(back.intervalTracks().getFirst().translation().get(1).values().get(2)));
    }

    @Test void damagedBinaryIsRefused(){
        byte[] binary=keyed().encodeBinary();
        assertThrows(IllegalArgumentException.class,()->AnimationDocument.decode(Arrays.copyOf(binary,binary.length-1)));
        assertThrows(IllegalArgumentException.class,()->AnimationDocument.decode(Arrays.copyOf(binary,binary.length+1)));
        byte[] version=binary.clone();version[7]=2;
        assertThrows(IllegalArgumentException.class,()->AnimationDocument.decode(version));
        byte[] count=binary.clone();java.nio.ByteBuffer.wrap(count).putInt(binary.length-4,-1);
        assertThrows(IllegalArgumentException.class,()->AnimationDocument.decode(count));
    }
}
