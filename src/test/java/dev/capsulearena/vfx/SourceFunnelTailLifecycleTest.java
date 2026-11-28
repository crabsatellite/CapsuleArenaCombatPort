package dev.capsulearena.vfx;

import dev.capsulearena.client.animation.SourceModelFrameClock;
import dev.capsulearena.client.animation.SourceWorldLogicalClock;
import dev.capsulearena.combat.SourceSwordLightPlayback;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceFunnelTailLifecycleTest {
    private final Object world=new Object();
    private SourceModelFrameClock.Frame host(long serial,boolean paused){return new SourceModelFrameClock.Frame(world,serial,1,paused,false);}
    private static SourceSwordLightGeometry geometry(){return new SourceSwordLightGeometry(10,.6f,-1,-1,true);}
    private static void push(SourceFunnelTailLifecycle life,long serial){
        life.push(serial,new SourceSwordLightGeometry.Point(serial*20,0,0),new SourceSwordLightGeometry.Point(serial*20,75,0));
    }
    private static int alpha(SourceSwordLightGeometry g){
        int value=0;for(int i=0;i<g.pairCount();i++)value=Math.max(value,Math.max(g.pair(i).centerColor()>>>24,g.pair(i).edgeColor()>>>24));return value;
    }
    @Test void realLogicalUpdatesFadeWithoutPushWhileDuplicateMissingAndPausedFramesCannotAge(){
        var g=geometry();var state=new SourceSwordLightPlayback.Snapshot(1,1,true);
        var life=new SourceFunnelTailLifecycle(g,state);var timer=new SourceWorldLogicalClock(world);
        for(int i=1;i<=6;i++){assertTrue(life.advance(host(i,false),false,timer.begin(world,i,1,false),state));push(life,i);}
        assertTrue(g.renderable());assertEquals(255,alpha(g));
        var frame=host(7,false);var logical=timer.begin(world,7,1,false);
        assertTrue(life.advance(frame,false,logical,state));int after=alpha(g);
        assertFalse(life.advance(frame,false,logical,state));assertEquals(after,alpha(g));
        assertFalse(life.advance(host(8,false),false,null,state));assertEquals(after,alpha(g));
        assertFalse(life.advance(host(9,true),false,timer.begin(world,9,1,true),state));assertEquals(after,alpha(g));
        for(int i=10;i<25;i++)assertTrue(life.advance(host(i,false),false,timer.begin(world,i,1,false),state));
        assertEquals(0,alpha(g));assertFalse(g.renderable());assertTrue(g.active(),"occlusion is not Stop");
        assertEquals(22,life.updates());
    }
    @Test void compressedStopThenPlayResetsOldGeometryBeforeTheNextLogicalUpdateAndPush(){
        var g=geometry();var state=new SourceSwordLightPlayback.Snapshot(1,1,true);
        var life=new SourceFunnelTailLifecycle(g,state);var timer=new SourceWorldLogicalClock(world);
        for(int i=1;i<=6;i++){life.advance(host(i,false),false,timer.begin(world,i,1,false),state);push(life,i);}
        assertTrue(g.pairCount()>0);
        var resumed=state.command(false).command(true);assertTrue(resumed.playing());
        life.advance(host(7,false),false,timer.begin(world,7,1,false),resumed);
        assertEquals(0,g.pairCount());assertEquals(0,g.controlCount());assertTrue(g.active());
        push(life,7);push(life,7);assertEquals(1,g.controlCount(),"same actual Push cannot sample twice");
        assertEquals(resumed,SourceSwordLightPlayback.Snapshot.decode(resumed.encode()));
        assertThrows(IllegalArgumentException.class,()->SourceSwordLightPlayback.Snapshot.decode("1,0,1"));
    }
}
