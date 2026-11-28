package dev.capsulearena.vfx;

import dev.capsulearena.combat.SourceSwordLightPlayback;
import dev.combatcontent.kernel.PlaybackLatch;

/** Private vocabulary adapter over one shared occurrence-preserving cursor. */
public final class SourceSwordLightControlCursor {
    private final PlaybackLatch.Cursor cursor=new PlaybackLatch.Cursor();
    public SourceSwordLightPlayback.Snapshot consumed(){var state=cursor.consumed();return state==null?null:new SourceSwordLightPlayback.Snapshot(state.commandSerial(),state.lastPlaySerial(),state.playing());}
    public void consume(SourceSwordLightPlayback.Snapshot next,SourceSwordLightGeometry geometry){cursor.consume(new PlaybackLatch.State(next.commandSerial(),next.lastPlaySerial(),next.playing()),geometry);}
}
