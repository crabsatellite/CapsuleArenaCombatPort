package dev.combatcontent.kernel;

import org.junit.jupiter.api.Test;
import java.time.Duration;
import static org.junit.jupiter.api.Assertions.*;

class RibbonTrailTest {
    private RibbonTrail ribbon(float decay,boolean texture){return new RibbonTrail(new RibbonTrail.Profile(.05f,decay,0xffee88ff,0x40aa22ff,texture,500,100));}
    private void samples(RibbonTrail r){r.play();for(int i=0;i<10;i++)r.push(new RibbonTrail.Point(i*.08,0,0),new RibbonTrail.Point(i*.08,1,0));}
    private void same(RibbonTrail a,RibbonTrail b){assertEquals(a.pairCount(),b.pairCount());assertEquals(a.deadVertexCount(),b.deadVertexCount());assertEquals(a.tailVertexCount(),b.tailVertexCount());assertEquals(a.controlCount(),b.controlCount());assertEquals(a.active(),b.active());for(int i=0;i<a.pairCount();i++){assertEquals(a.pair(i),b.pair(i));assertEquals(a.definedUv(i),b.definedUv(i));}}
    @Test void catchupIsExactIncludingUvCompactionAndZeroOrUnitDecay(){
        for(float decay:new float[]{0,.85f,Math.nextDown(1f),1f})for(boolean texture:new boolean[]{false,true}){
            var a=ribbon(decay,texture);var b=ribbon(decay,texture);samples(a);samples(b);assertTrue(a.renderable());a.stop();b.stop();
            for(int i=0;i<600;i++)a.update();b.advanceUpdates(600);same(a,b);
            assertTimeoutPreemptively(Duration.ofSeconds(2),()->b.advanceUpdates(Long.MAX_VALUE));same(a,b);
            a.play();b.play();for(int i=0;i<5;i++){var p=new RibbonTrail.Point(i*.09,0,0);a.push(p,p.add(new RibbonTrail.Point(0,1,0)));b.push(p,p.add(new RibbonTrail.Point(0,1,0)));}same(a,b);
        }
    }
    @Test void compressedPlayStopPreservesOccurrenceButNeverReplaysHistoricalSamples(){
        var r=ribbon(.85f,true);var cursor=new PlaybackLatch.Cursor();var s=PlaybackLatch.State.initial();cursor.consume(s,r);s=s.command(true);cursor.consume(s,r);samples(r);r.update();assertTrue(r.renderable());
        s=s.command(false).command(true).command(false);cursor.consume(s,r);assertFalse(r.active());assertEquals(0,r.pairCount());assertEquals(0,r.controlCount());
        var late=ribbon(.85f,true);var fresh=new PlaybackLatch.Cursor();fresh.consume(s,late);assertEquals(0,late.pairCount());assertFalse(late.active());
        cursor.consume(PlaybackLatch.State.initial(),r);assertEquals(s,cursor.consumed());
        var conflict=new PlaybackLatch.State(s.commandSerial(),s.lastPlaySerial()-1,false);assertThrows(IllegalStateException.class,()->cursor.consume(conflict,r));
    }
    @Test void hugeUnqualifiedSpansRefuseWithoutOverflowOrSubdivisionLoop(){
        var r=ribbon(1,false);r.play();r.push(RibbonTrail.Point.ZERO,new RibbonTrail.Point(0,1,0));r.push(new RibbonTrail.Point(1,0,0),new RibbonTrail.Point(1,1,0));r.push(new RibbonTrail.Point(2,0,0),new RibbonTrail.Point(1e30,1,0));
        assertTimeoutPreemptively(Duration.ofSeconds(1),()->r.push(new RibbonTrail.Point(3,0,0),new RibbonTrail.Point(-1e30,1,0)));assertEquals(0,r.pairCount());
    }
}
