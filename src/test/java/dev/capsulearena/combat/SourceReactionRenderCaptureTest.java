package dev.capsulearena.combat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import dev.capsulearena.animation.obs.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.capsulearena.combat.SourceReactionModelJournal.*;
import static dev.capsulearena.combat.SourceReactionRenderCapture.*;

/** Capture/data contracts only; no renderer, consumer, audio or gameplay pass. */
class SourceReactionRenderCaptureTest {
    private static int b(float value){return Float.floatToRawIntBits(value);}
    private static final ProfileId PROFILE=new ProfileId("0209","hurt_melee","0658",5);
    private static Window window(List<ControlBits> controls){return new Window(1,1,1,"10001",PROFILE,7,null,
            b(0),b(1),b(4),b(2),false,controls,HostAnchor.of(0,0,0,0,0,1));}
    private static SourceReactionJournalCursor.Head head(){return new SourceReactionJournalCursor.Head(
            new SourceReactionWireEnvelope.Header(1,7,UUID.randomUUID(),UUID.randomUUID(),1),1,20,30,window(List.of()));}
    private static Sample sample(){return new Sample("10001",PROFILE,7,null,1,b(0),b(1),b(4),b(2));}
    @Test void exactSampleIsNotBasedOnNewestIngressOrEntityAge(){assertEquals(Match.EXACT_SAMPLE,match(head(),sample()));}
    @Test void fractionalAndNewerUpdatesNeverAliasAnIdenticalHeldFrame(){
        for(double updates:new double[]{.999999999,1.00000001,2,Double.NaN,Double.POSITIVE_INFINITY}){
            var s=sample();assertEquals(Match.OTHER_UPDATE,match(head(),new Sample(s.unit(),s.profile(),s.presentationSequence(),
                    s.contact(),updates,s.previousFrameBits(),s.frameBits(),s.terminalBits(),s.rateBits())));
        }
    }
    @Test void everyIdentityAndFrameWordMustMatch(){
        var s=sample();var h=head();
        assertEquals(Match.OTHER_FORM,match(h,new Sample("10002",PROFILE,7,null,1,b(0),b(1),b(4),b(2))));
        assertEquals(Match.OTHER_PROFILE,match(h,new Sample(s.unit(),new ProfileId("0209","hurt_ranged","0658",5),7,null,1,b(0),b(1),b(4),b(2))));
        assertEquals(Match.OTHER_PRESENTATION,match(h,new Sample(s.unit(),PROFILE,8,null,1,b(0),b(1),b(4),b(2))));
        assertEquals(Match.OTHER_PREVIOUS_FRAME,match(h,new Sample(s.unit(),PROFILE,7,null,1,b(-0f),b(1),b(4),b(2))));
        assertEquals(Match.OTHER_FRAME,match(h,new Sample(s.unit(),PROFILE,7,null,1,b(0),b(1.000001f),b(4),b(2))));
        assertEquals(Match.OTHER_RATE,match(h,new Sample(s.unit(),PROFILE,7,null,1,b(0),b(1),b(4),b(1))));
        assertEquals(Match.OTHER_TERMINAL,match(h,new Sample(s.unit(),PROFILE,7,null,1,b(0),b(1),b(5),b(2))));
    }
    @Test void poseDoesNotAliasMutableRendererArraysOrCollections(){
        float[][] world={new float[16]},sqt={new float[10]};world[0][0]=-0f;
        var nodes=new ArrayList<Node>();nodes.add(new Node("Root",-1));var root=new ArrayList<Integer>(bits(new float[16]));
        var pose=new Pose(nodes,bits(world),bits(sqt),List.of(),List.of(),root,0,true,b(.5f),false);
        world[0][0]=99;sqt[0][0]=88;nodes.clear();root.set(0,123);
        assertEquals(b(-0f),pose.world().getFirst().getFirst());assertEquals(0,pose.sqt().getFirst().getFirst());
        assertEquals("Root",pose.nodes().getFirst().name());assertEquals(0,pose.root().getFirst());
        assertThrows(UnsupportedOperationException.class,()->pose.world().getFirst().set(0,0));
        assertTrue(pose.previousWorld().isEmpty(),"absent model history must stay absent");
    }
    @Test void incompletePoseCannotBeCalledCaptured(){
        assertThrows(IllegalArgumentException.class,()->new Pose(List.of(new Node("Root",-1)),List.of(),List.of(),
                List.of(),List.of(),bits(new float[16]),0,false,b(1),false));
        assertThrows(IllegalArgumentException.class,()->new Pose(List.of(new Node("Root",-1)),bits(new float[][]{new float[16]}),bits(new float[][]{new float[10]}),
                bits(new float[][]{new float[16]}),List.of(),bits(new float[16]),1,false,b(1),false));
        assertThrows(IllegalArgumentException.class,()->new Row(1,0,0,11,-1,List.of(0),List.of(0,0,0,0),0,"NULL"));
    }
    private static AnimEventDef event(int type,int resource,float x){
        var bytes=ByteBuffer.allocate(AnimEventDef.STRUCT_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0,resource);bytes.putInt(4,type);bytes.putFloat(8,x);bytes.putFloat(0x18,-0f);
        bytes.putInt(0x1c,0x7fc01234);bytes.putInt(0x28,0xfedcba98);return AnimEventDef.parse(bytes,0);
    }
    private static ObsAnimationData action(AnimEventDef sound){return new ObsAnimationData("hurt_melee","anrs\\0658.ani",5,
            Map.of(-2,List.of(event(14,0,0)),-1,List.of(event(14,0,0)),
                    1,List.of(event(17,-1,2),event(6,-1,0),sound)),List.of("sdrs\\0001.zsd"));}
    @Test void fullMixedIntervalKeepsActionOrdinalsAndAllRawWordsWithoutDispatch(){
        var sound=event(11,-1,0);var action=action(sound);
        var rows=rows(window(List.of(new ControlBits(1,2,17,b(2)))),action);
        assertEquals(List.of(17,6,11),rows.stream().map(Row::type).toList());
        assertEquals(List.of(2,3,4),rows.stream().map(Row::actionOrdinal).toList());
        assertEquals(List.of(0,1,2),rows.stream().map(Row::frameOrdinal).toList());
        sound.extraFloats[0]=99;sound.extraFloats[1]=0;
        assertEquals(b(-0f),rows.getLast().extraBits().getFirst());assertEquals(0x7fc01234,rows.getLast().extraBits().get(1));
        assertEquals(0xfedcba98,rows.getLast().reserved());
        assertThrows(UnsupportedOperationException.class,()->rows.getLast().extraBits().set(0,0));
    }
    @Test void producerControlMismatchCannotPrepareAPartialSoundOnlyWindow(){
        assertThrows(IllegalArgumentException.class,()->rows(window(List.of()),action(event(11,-1,0))));
    }
    @Test void anEmptyAuthoredIntervalIsRetainedAsEmptyNotFrameZeroReplay(){
        var empty=new ObsAnimationData("hurt_melee",5,Map.of(-1,List.of(event(11,-1,0)),0,List.of(event(11,-1,0))));
        var later=new Window(1,2,2,"10001",PROFILE,7,null,b(1),b(2),b(4),b(2),false,List.of(),HostAnchor.of(0,0,0,0,0,1));
        assertTrue(rows(later,empty).isEmpty());
        // Native key-zero is selected when previous<.001, even with a zero
        // delta; querying the supplied interval is not synthetic replay.
        assertEquals(List.of(0),rows(window(List.of()),empty).stream().map(Row::frame).toList());
    }
    @Test void actualSelectedRowsAreFrozenWithoutIssuingAnotherQuery(){
        var data=action(event(11,-1,0));var selected=data.queryFrameEvents(0,1,4);
        assertEquals(rows(window(List.of(new ControlBits(1,2,17,b(2)))),data),freezeSelectedRows(data,selected));
        // Freezing an actually empty selection stays empty: no query/replay.
        assertTrue(freezeSelectedRows(data,List.of()).isEmpty());
    }
    @Test void anotherEquivalentActionCannotCertifyTheOriginalRowOwner(){
        var a=action(event(11,-1,0));var b=action(event(11,-1,0));
        assertThrows(IllegalArgumentException.class,()->freezeSelectedRows(a,b.queryFrameEvents(0,1,4)));
    }
    @Test void invalidOrderRepeatedOrWrongOrdinalCannotAuthenticateActualSelection(){
        var data=action(event(11,-1,0));var selected=data.queryFrameEvents(0,1,4);
        assertThrows(IllegalArgumentException.class,()->freezeSelectedRows(data,List.of(selected.get(1),selected.get(0))));
        assertThrows(IllegalArgumentException.class,()->freezeSelectedRows(data,List.of(selected.get(0),selected.get(0))));
        assertThrows(IllegalArgumentException.class,()->freezeSelectedRows(data,List.of(new ObsAnimationData.FrameEvent(1,3,selected.getFirst().event()))));
    }
    @Test void equalPathsAndEvenSharedParsedRecordsRemainDistinctAuthoredOccurrences(){
        var sound=event(11,-1,0);var data=new ObsAnimationData("hurt_melee",5,Map.of(1,List.of(sound,sound)));
        var frozen=freezeSelectedRows(data,data.queryFrameEvents(0,1,4));
        assertEquals(List.of(0,1),frozen.stream().map(Row::actionOrdinal).toList());
        assertEquals(List.of(0,1),frozen.stream().map(Row::frameOrdinal).toList());
    }
}
