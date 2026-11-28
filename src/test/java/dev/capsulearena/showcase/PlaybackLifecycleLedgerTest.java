package dev.capsulearena.showcase;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class PlaybackLifecycleLedgerTest {
    @Test void independentEqualSoundsAreNotDeduplicated() throws Exception {
        var ledger=new PlaybackLifecycleLedger<Object,String>(3);
        var events=new ArrayList<PlaybackLifecycleLedger.Event<Object,String>>();
        try(var subscription=ledger.listen(events::add)) {
            var a=new Object();var b=new Object();
            ledger.started(a,"same.ogg",true,10);ledger.started(b,"same.ogg",true,20);
            assertEquals(2,ledger.activeCount());ledger.stopped(a,"channel-stop",30);
            ledger.stopped(a,"channel-destroy",31);ledger.stopped(b,"channel-ended",40);
            assertEquals(List.of("play","play","stop","stop"),events.stream().map(e->e.event()).toList());
            assertEquals(List.of(1L,2L,1L,2L),events.stream().map(e->e.playback().id()).toList());
            assertEquals(0,ledger.activeCount());assertEquals("",ledger.failure());
        }
    }
    @Test void reboundStopsTheOldVoiceBeforePublishingTheNewOne() throws Exception {
        var ledger=new PlaybackLifecycleLedger<Object,String>(1);var channel=new Object();
        var events=new ArrayList<PlaybackLifecycleLedger.Event<Object,String>>();
        try(var subscription=ledger.listen(events::add)) {
            ledger.stopped(channel,"channel-stop",0);
            ledger.started(channel,"old",true,10);ledger.started(channel,"new",true,20);
            assertEquals(List.of("play","stop","play"),events.stream().map(e->e.event()).toList());
            assertEquals("channel-rebound",events.get(1).reason());assertEquals(1,events.get(1).playback().id());
            assertEquals(20,events.get(1).observedNanos());assertEquals(1,ledger.activeCount());
        }
    }
    @Test void nonPlayingCallbackGetsAnImmediateSingleTerminal() throws Exception {
        var ledger=new PlaybackLifecycleLedger<Object,String>(1);var channel=new Object();
        var events=new ArrayList<PlaybackLifecycleLedger.Event<Object,String>>();
        try(var subscription=ledger.listen(events::add)) {
            ledger.started(channel,"superseded",false,10);ledger.stopped(channel,"channel-ended",20);
            assertEquals(2,events.size());assertEquals("not-playing-at-source-event",events.get(1).reason());
            assertEquals(events.get(0).playback(),events.get(1).playback());assertEquals(0,ledger.activeCount());
        }
    }
    @Test void boundAndObserverErrorsFailObservationWithoutChangingAudio() throws Exception {
        assertThrows(IllegalArgumentException.class,()->new PlaybackLifecycleLedger<>(0));
        var ledger=new PlaybackLifecycleLedger<Object,String>(1);var events=new ArrayList<PlaybackLifecycleLedger.Event<Object,String>>();
        try(var good=ledger.listen(events::add);var bad=ledger.listen(e->{throw new IllegalStateException("writer failed");})) {
            assertDoesNotThrow(()->ledger.started(new Object(),"first",true,1));
            assertTrue(ledger.failure().contains("writer failed"));
            ledger.started(new Object(),"refused",true,2);
            assertEquals("physical channel observation bound exceeded",ledger.failure());
            assertEquals(1,ledger.activeCount());assertEquals(1,events.size());
            assertThrows(IllegalStateException.class,ledger::clearFailure);
        }
        assertEquals(0,ledger.activeCount());ledger.clearFailure();assertEquals("",ledger.failure());
    }
    @Test void lastUnsubscribeReleasesChannelsAndDoesNotResetUniqueIds() throws Exception {
        var ledger=new PlaybackLifecycleLedger<Object,String>(2);var events=new ArrayList<PlaybackLifecycleLedger.Event<Object,String>>();
        var first=ledger.listen(events::add);var second=ledger.listen(e->{});
        ledger.started(new Object(),"one",true,1);first.close();assertEquals(1,ledger.activeCount());
        second.close();assertFalse(ledger.observing());assertEquals(0,ledger.activeCount());
        ledger.started(new Object(),"ignored",true,2);
        try(var subscription=ledger.listen(events::add)){ledger.started(new Object(),"two",true,3);}
        assertEquals(List.of(1L,2L),events.stream().map(e->e.playback().id()).toList());
        assertEquals(0,ledger.activeCount());
    }
}
