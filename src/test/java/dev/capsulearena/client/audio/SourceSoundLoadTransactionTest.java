package dev.capsulearena.client.audio;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class SourceSoundLoadTransactionTest {
    @Test void oneWeightedChoiceAndSameRandomFutureAndDecodedBufferSurvivePreparation() {
        Object events=new Object(),random=new Object(),sound=new Object(),buffer=new Object();
        var future=CompletableFuture.completedFuture(buffer);var choices=new AtomicInteger();var decodes=new AtomicInteger();
        var result=SourceSoundLoadTransaction.prepare(events,random,(e,r)->{
            assertSame(events,e);assertSame(random,r);choices.incrementAndGet();return sound;
        },s->"",s->{assertSame(sound,s);decodes.incrementAndGet();return future;});
        assertEquals(1,choices.get());assertEquals(1,decodes.get());
        assertSame(events,result.loaded().events());assertSame(sound,result.loaded().sound());
        assertSame(random,result.loaded().random());assertSame(future,result.loaded().future());assertSame(buffer,result.loaded().buffer());
        assertEquals("static-buffer-ready",result.disposition());
        assertTrue(result.completedNanos()>=result.startedNanos());
    }
    @Test void missingEventDoesNotSelectOrLoadAnything() {
        var result=SourceSoundLoadTransaction.prepare(null,new Object(),(e,r)->{throw new AssertionError();},
                s->{throw new AssertionError();},s->{throw new AssertionError();});
        assertNull(result.loaded());assertEquals("source-event-absent",result.disposition());
    }
    @Test void unsupportedSelectionDoesNotDecodeOrBecomeAnAdmittedSample() {
        var result=SourceSoundLoadTransaction.prepare("events","random",(e,r)->"stream",
                s->"source-stream-unqualified",s->{throw new AssertionError();});
        assertNull(result.loaded());assertEquals("stream",result.selected());assertNull(result.future());
        assertEquals("source-stream-unqualified",result.disposition());
    }
    @Test void failedFutureIsAFailedLoadNotASelectedOrRetiredBankSlot() {
        var pool=new SourceHitSoundPool<Object>();var old=new Object();
        var slot=pool.select(0,"old",v->true,v->fail());slot.bind(old);
        var before=pool.snapshot(v->true);
        var future=CompletableFuture.<Object>failedFuture(new java.io.IOException("literal failed load"));
        var result=SourceSoundLoadTransaction.prepare("events","random",(e,r)->"missing",s->"",s->future);
        assertNull(result.loaded());assertSame(future,result.future());
        assertEquals("source-buffer-failed",result.disposition());assertTrue(result.failure().contains("literal failed load"));
        assertEquals(before,pool.snapshot(v->true));assertSame(old,slot.voice());
    }
    @Test void pendingActualLoadCannotReturnBeforeItsOwnFutureCompletes() throws Exception {
        var entered=new CountDownLatch(1);var buffer=new Object();var pending=new CompletableFuture<Object>();
        try(var executor=Executors.newSingleThreadExecutor()) {
            var result=executor.submit(()->SourceSoundLoadTransaction.prepare("e","r",(e,r)->"s",s->"",s->{entered.countDown();return pending;}));
            assertTrue(entered.await(1,TimeUnit.SECONDS));assertFalse(result.isDone());
            pending.complete(buffer);assertSame(buffer,result.get(1,TimeUnit.SECONDS).loaded().buffer());
        }
    }
    @Test void watchdogAndInterruptNeverMasqueradeAsAnObservedSourceFileFailure() {
        assertThrows(IllegalStateException.class,()->SourceSoundLoadTransaction.prepare("e","r",(e,r)->"s",s->"",s->new CompletableFuture<>(),Duration.ofNanos(1)));
        Thread.currentThread().interrupt();
        try {
            assertThrows(IllegalStateException.class,()->SourceSoundLoadTransaction.prepare("e","r",(e,r)->"s",s->"",s->new CompletableFuture<>()));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {Thread.interrupted();}
    }
    @Test void allCanonicalSfxAreStaticAndProductionNeverReselectsAfterPreparing() throws Exception {
        var definitions=com.google.gson.JsonParser.parseString(Files.readString(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/sounds.json")))).getAsJsonObject();
        int count=0;
        for(var entry:definitions.entrySet())if(entry.getKey().startsWith((ContentIdentity.root()+".sfx."))) {
            var sounds=entry.getValue().getAsJsonObject().getAsJsonArray("sounds");assertEquals(1,sounds.size());
            var sound=sounds.get(0).getAsJsonObject();
            assertFalse(sound.has("stream")&&sound.get("stream").getAsBoolean());
            assertTrue(!sound.has("type")||sound.get("type").getAsString().equals("file"));
            count++;
        }
        assertEquals(907,count);
        for(String name:java.util.List.of("SourceHitConfirmationSoundInstance","SourceAcquiredSoundInstance")) {
            String source=Files.readString(Path.of("src/main/java/dev/capsulearena/client/audio/"+name+".java"));
            int prepare=source.indexOf("Source2DSoundPreparation.prepare(sound.get())");
            int select=source.indexOf(".select(");assertTrue(prepare>=0&&select>prepare);
            assertTrue(source.contains("return prepared.resolve()"));assertFalse(source.contains("super.resolve("));
        }
    }
}
