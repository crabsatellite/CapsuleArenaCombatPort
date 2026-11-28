package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SourceSwordLightTimelineTest {
    private static SourceSwordLightTimeline.Event event(
            boolean playing, SourceSwordLightTimeline.Timing timing,
            int actionIndex, int delayTicks) {
        return new SourceSwordLightTimeline.Event(
                playing, timing, actionIndex, delayTicks, delayTicks * 50,
                actionIndex * 10 + 1, actionIndex * 10 + 2,
                "atk0_stay0" + (actionIndex + 4));
    }

    @Test
    void playbackConsumesRx78ActionSequenceAndDelayedTailStop() {
        SourceSwordLightTimeline timeline = new SourceSwordLightTimeline(
                List.of(
                        event(true, SourceSwordLightTimeline.Timing.ACTION_ENTRY, 0, 0),
                        event(false, SourceSwordLightTimeline.Timing.ACTION_ENTRY, 1, 0),
                        event(true, SourceSwordLightTimeline.Timing.ACTION_ENTRY, 2, 0),
                        event(false, SourceSwordLightTimeline.Timing.POST_SEQUENCE, 2, 5)),
                5, 250,
                "literal-scp-control-flow-and-native-timer-runtime-ready");
        SourceSwordLightPlayback playback = new SourceSwordLightPlayback();
        playback.start(timeline);
        assertFalse(playback.isPlaying(),
                "ordinary construction starts stopped; binding a timeline is not Play");

        playback.enterAction(0);
        assertTrue(playback.isPlaying());
        playback.enterAction(1);
        assertFalse(playback.isPlaying());
        playback.enterAction(2);
        assertTrue(playback.isPlaying());
        playback.advancePostSequence(0);
        assertTrue(playback.isPlaying());
        for (int tick = 1; tick < 5; tick++) {
            playback.advancePostSequence(tick);
            assertTrue(playback.isPlaying());
        }
        playback.advancePostSequence(5);
        assertFalse(playback.isPlaying());
    }

    @Test
    void immediateTailStopExecutesAtPostSequenceEntry() {
        SourceSwordLightTimeline timeline = new SourceSwordLightTimeline(
                List.of(
                        event(true, SourceSwordLightTimeline.Timing.ACTION_ENTRY, 0, 0),
                        event(false, SourceSwordLightTimeline.Timing.POST_SEQUENCE, 2, 0)),
                5, 250,
                "literal-scp-control-flow-and-native-timer-runtime-ready");
        SourceSwordLightPlayback playback = new SourceSwordLightPlayback();
        playback.start(timeline);
        playback.enterAction(0);
        assertTrue(playback.isPlaying());
        playback.advancePostSequence(0);
        assertFalse(playback.isPlaying());
    }

    @Test
    void sameActionEventsPreserveLiteralCallOrder() {
        SourceSwordLightTimeline timeline = new SourceSwordLightTimeline(
                List.of(
                        event(true, SourceSwordLightTimeline.Timing.ACTION_ENTRY, 0, 0),
                        event(false, SourceSwordLightTimeline.Timing.ACTION_ENTRY, 0, 0),
                        event(true, SourceSwordLightTimeline.Timing.ACTION_ENTRY, 0, 0)),
                5, 250, "test");
        SourceSwordLightPlayback playback = new SourceSwordLightPlayback();
        playback.start(timeline);
        playback.enterAction(0);
        assertTrue(playback.isPlaying());
    }

    @Test
    void rejectsPostEventBeyondAuthenticatedHold() {
        assertThrows(IllegalArgumentException.class, () ->
                new SourceSwordLightTimeline(
                        List.of(event(false,
                                SourceSwordLightTimeline.Timing.POST_SEQUENCE,
                                0, 6)),
                        5, 250, "test"));
    }

    @Test void delayedFirstControlPreservesStoppedConstructionUntilItsLiteralCall() {
        var playback=new SourceSwordLightPlayback();
        playback.start(new SourceSwordLightTimeline(List.of(event(true,SourceSwordLightTimeline.Timing.ACTION_ENTRY,2,0)),0,0,"delayed"));
        playback.enterAction(0);assertFalse(playback.isPlaying(),"binding invented Play before the first literal event");
        playback.enterAction(1);assertFalse(playback.isPlaying());
        playback.enterAction(2);assertTrue(playback.isPlaying());
    }

    @Test void terminalPlaySurvivesUnbindingAndAFirstStopTimelineDoesNotReseedIt() {
        var playback=new SourceSwordLightPlayback();
        playback.start(new SourceSwordLightTimeline(List.of(event(true,SourceSwordLightTimeline.Timing.ACTION_ENTRY,0,0)),0,0,"terminal-play"));
        playback.enterAction(0);playback.start(SourceSwordLightTimeline.NONE);
        assertTrue(playback.isPlaying(),"unbinding invented a native Stop");
        playback.start(new SourceSwordLightTimeline(List.of(event(false,SourceSwordLightTimeline.Timing.ACTION_ENTRY,1,0)),0,0,"first-stop"));
        playback.enterAction(0);assertTrue(playback.isPlaying());
        playback.enterAction(1);assertFalse(playback.isPlaying());
        playback.start(new SourceSwordLightTimeline(List.of(event(true,SourceSwordLightTimeline.Timing.ACTION_ENTRY,2,0)),0,0,"delayed"));
        assertFalse(playback.isPlaying(),"binding a new timeline overwrote the prior literal Stop");
    }

    @Test void explicitOwnersCountEveryPlayIncludingRepeatedTrueAndRespectQuality() {
        var playback=new SourceSwordLightPlayback();playback.play(2);
        assertEquals(new SourceSwordLightPlayback.Snapshot(0,0,false),playback.snapshot());
        playback.play(3);assertEquals(new SourceSwordLightPlayback.Snapshot(1,1,true),playback.snapshot());
        playback.play(3);assertEquals(new SourceSwordLightPlayback.Snapshot(2,2,true),playback.snapshot());
        playback.start(SourceSwordLightTimeline.NONE);assertEquals(2,playback.snapshot().commandSerial());
        playback.stop();assertEquals(new SourceSwordLightPlayback.Snapshot(3,2,false),playback.snapshot());
        playback.stop();assertEquals(new SourceSwordLightPlayback.Snapshot(4,2,false),playback.snapshot());
    }

    @Test void duplicateActionAndTailObservationDoesNotRepeatLiteralControls() {
        var playback=new SourceSwordLightPlayback();
        playback.start(new SourceSwordLightTimeline(List.of(event(true,SourceSwordLightTimeline.Timing.ACTION_ENTRY,0,0),
                event(false,SourceSwordLightTimeline.Timing.POST_SEQUENCE,0,1)),1,50,"literal"));
        playback.enterAction(0);playback.enterAction(0);assertEquals(1,playback.snapshot().commandSerial());
        playback.advancePostSequence(1);playback.advancePostSequence(1);assertEquals(2,playback.snapshot().commandSerial());
        assertFalse(playback.isPlaying());
    }
}
