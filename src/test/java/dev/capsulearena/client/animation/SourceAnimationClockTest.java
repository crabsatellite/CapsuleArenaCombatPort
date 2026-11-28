package dev.capsulearena.client.animation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceAnimationClockTest {
    @Test void recoveryHandoffNeverReplaysOneHitButNewHitMustRestart() {
        assertTrue(SourceAnimationClock.preservesReactionTail(true,true,1,1,true));
        assertFalse(SourceAnimationClock.preservesReactionTail(true,true,1,2,true));
        assertFalse(SourceAnimationClock.preservesReactionTail(true,false,1,1,true));
        assertFalse(SourceAnimationClock.preservesReactionTail(false,true,1,1,true));
        assertFalse(SourceAnimationClock.preservesReactionTail(true,true,1,1,false));
        assertFalse(SourceAnimationClock.preservesReactionTail(true,true,-1,-1,true));
    }
    @Test void stalledRenderFrameDoesNotLoseAuthoritativeElapsedTime() {
        assertEquals(8.25f,SourceAnimationClock.elapsedTicks(100,108.25f));
        assertEquals(27,SourceAnimationClock.elapsedTicks(100,127));
        assertEquals(0,SourceAnimationClock.elapsedTicks(-1,127));
        assertEquals(0,SourceAnimationClock.elapsedTicks(128,0));
        assertThrows(IllegalArgumentException.class,()->SourceAnimationClock.elapsedTicks(0,Float.NaN));
    }

    @Test void poseAliasChangesDoNotRestartSameSourceActionAtAnyRenderRate() {
        for (int fps : new int[] {20, 30, 60, 144, 240}) {
            int starts = 0;
            float elapsedTicks = 0;
            for (int frame = 0; frame <= fps; frame++) {
                boolean restart = SourceAnimationClock.requiresRestart(
                        frame == 0, frame != 0, false, false);
                if (restart) starts++;
                else elapsedTicks += SourceAnimationClock.elapsedTicks(
                        (frame - 1) * 20.0f / fps, frame * 20.0f / fps);
            }
            assertEquals(1, starts, "presentation aliases at " + fps + " FPS");
            assertEquals(20, elapsedTicks, 0.0001f);
        }
        assertTrue(SourceAnimationClock.requiresRestart(true, true, false, false),
                "a new explicit attack can legitimately replay the same ANI");
        assertTrue(SourceAnimationClock.requiresRestart(false, false, false, false));
        assertFalse(SourceAnimationClock.requiresRestart(false, true, false, true));
        assertFalse(SourceAnimationClock.requiresRestart(false, true, true, false));
    }
}
