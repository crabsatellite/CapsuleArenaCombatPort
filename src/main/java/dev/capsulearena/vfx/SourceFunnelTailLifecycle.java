package dev.capsulearena.vfx;

import dev.capsulearena.client.animation.SourceModelFrameClock;
import dev.capsulearena.client.animation.SourceWorldLogicalClock;
import dev.capsulearena.combat.SourceSwordLightPlayback;

/** One constructed CFunnel light. Logical Update and actual model Push are
 * separate native phases. This consumes the existing world timer receipt; it
 * creates no timer, guessed 60Hz interval,pose or offscreen geometry sample. */
public final class SourceFunnelTailLifecycle {
    private final SourceSwordLightGeometry geometry;
    private final SourceSwordLightControlCursor controls=new SourceSwordLightControlCursor();
    private final SourceModelFrameClock.Cursor clock=new SourceModelFrameClock.Cursor();
    private long lastPushFrame=-1,updates;

    public SourceFunnelTailLifecycle(SourceSwordLightGeometry geometry,SourceSwordLightPlayback.Snapshot baseline){
        this.geometry=java.util.Objects.requireNonNull(geometry);
        controls.consume(baseline,geometry);
    }
    public boolean advance(SourceModelFrameClock.Frame host,boolean frozen,SourceWorldLogicalClock.Frame logical,
            SourceSwordLightPlayback.Snapshot current){
        var step=clock.consumeLogical(host,frozen,logical);
        if(!step.scheduled())return false;
        controls.consume(current,geometry);
        geometry.update();updates++;return true;
    }
    public void push(long hostFrame,SourceSwordLightGeometry.Point center,SourceSwordLightGeometry.Point edge){
        if(clock.lastReceipt()==null||clock.lastReceipt().modelUpdateSerial()==0)return;
        if(hostFrame==lastPushFrame)return;
        if(hostFrame<=0||hostFrame<lastPushFrame)throw new IllegalStateException("unordered funnel model Push");
        lastPushFrame=hostFrame;
        if(geometry.active())geometry.push(center,edge);
    }
    public long updates(){return updates;}
    public SourceSwordLightPlayback.Snapshot consumedControls(){return controls.consumed();}
}
