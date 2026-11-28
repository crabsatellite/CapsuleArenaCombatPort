package dev.capsulearena.vfx;

import dev.capsulearena.combat.SourceSwordLightPlayback;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceSwordLightControlCursorTest {
    private static SourceSwordLightGeometry geometry() {return new SourceSwordLightGeometry(1,.85f,-1,-1,false);}
    private static void sample(SourceSwordLightGeometry g,int frame){
        g.update();g.push(new SourceSwordLightGeometry.Point(frame*2,0,0),new SourceSwordLightGeometry.Point(frame*2,2,0));
    }
    private static void equalGeometry(SourceSwordLightGeometry a,SourceSwordLightGeometry b){
        assertEquals(a.active(),b.active());assertEquals(a.pairCount(),b.pairCount());
        assertEquals(a.controlCount(),b.controlCount());assertEquals(a.tailVertexCount(),b.tailVertexCount());
        for(int i=0;i<a.pairCount();i++)assertEquals(a.pair(i),b.pair(i));
    }
    @Test void exhaustiveControlWordsAndSamplePartitionsHaveIdenticalGeometryEffects(){
        // 2^N words x 2^(N-1) sample partitions. Controls are never moved past
        // a sample; direct and compressed paths share each update/current pose.
        for(int n=1;n<=7;n++)for(int word=0;word<(1<<n);word++)for(int boundaries=0;boundaries<(1<<(n-1));boundaries++){
            var direct=geometry();var compressed=geometry();var producer=new SourceSwordLightPlayback();
            var cursor=new SourceSwordLightControlCursor();cursor.consume(producer.snapshot(),compressed);
            direct.play();producer.play(3);cursor.consume(producer.snapshot(),compressed);
            for(int i=0;i<6;i++){sample(direct,i);sample(compressed,i);}
            for(int i=0;i<n;i++){
                if((word&(1<<i))!=0){direct.play();producer.play(3);}else{direct.stop();producer.stop();}
                if(i==n-1||(boundaries&(1<<i))!=0){
                    cursor.consume(producer.snapshot(),compressed);sample(direct,10+i);sample(compressed,10+i);
                    equalGeometry(direct,compressed);
                }
            }
        }
    }
    @Test void duplicateAndStaleTuplesAreNoOpsButConflictsFailClosed(){
        var g=geometry();var p=new SourceSwordLightPlayback();var c=new SourceSwordLightControlCursor();
        c.consume(p.snapshot(),g);var old=p.snapshot();p.play(3);c.consume(p.snapshot(),g);
        for(int i=0;i<6;i++)sample(g,i);int pairs=g.pairCount();
        c.consume(p.snapshot(),g);c.consume(old,g);assertEquals(pairs,g.pairCount());
        assertThrows(IllegalStateException.class,()->c.consume(new SourceSwordLightPlayback.Snapshot(1,0,false),g));
        p.play(3);c.consume(p.snapshot(),g);assertEquals(0,g.pairCount(),"repeated true Play must reset old pairs");
    }
    @Test void lateJoinStartsEmptyAtPresentLatchWithoutHistoricalPose(){
        var p=new SourceSwordLightPlayback();p.play(3);p.stop();p.play(3);
        var g=geometry();var c=new SourceSwordLightControlCursor();c.consume(p.snapshot(),g);
        assertTrue(g.active());assertEquals(0,g.pairCount());assertEquals(3,c.consumed().commandSerial());
        p.stop();var stopped=geometry();new SourceSwordLightControlCursor().consume(p.snapshot(),stopped);
        assertFalse(stopped.active());assertEquals(0,stopped.pairCount());
    }
}
