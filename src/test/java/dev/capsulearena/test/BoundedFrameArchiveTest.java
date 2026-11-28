package dev.capsulearena.test;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipFile;
import static org.junit.jupiter.api.Assertions.*;

final class BoundedFrameArchiveTest {
    @TempDir Path root;
    private static final class Image implements AutoCloseable {
        final byte[] bytes;final AtomicInteger closes=new AtomicInteger();
        Image(int value){bytes=new byte[]{(byte)value};}
        public void close(){closes.incrementAndGet();}
    }
    private BoundedFrameArchive<Image> archive(BoundedFrameArchive.Encoder<Image> encoder,int pending,long raw,long encoded){
        return new BoundedFrameArchive<>(root.resolve("frames.zip"),encoder,10,pending,raw,encoded);
    }
    @Test void exactBytesOrderedStoredEntriesAndAsynchronousFinalDrain()throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var rows=new ArrayList<BoundedFrameArchive.Frame>();
        var a=archive(image->{entered.countDown();assertTrue(release.await(2,TimeUnit.SECONDS));return image.bytes;},3,12,10);
        var first=new Image(1);var second=new Image(2);
        assertTrue(a.submit(first,4,rows::add));assertTrue(entered.await(2,TimeUnit.SECONDS));assertTrue(a.submit(second,4,rows::add));
        var result=a.finish(a::snapshot);assertFalse(result.isDone(),"render caller must return before encoder finishes");
        release.countDown();var stats=result.get(3,TimeUnit.SECONDS);
        assertEquals(2,stats.written());assertEquals(0,stats.pending());assertEquals(0,stats.pendingBytes());assertEquals("",stats.failure());
        assertEquals(1,first.closes.get());assertEquals(1,second.closes.get());
        assertEquals(List.of("00000.png","00001.png"),rows.stream().map(BoundedFrameArchive.Frame::file).toList());
        for(var row:rows){assertTrue(row.queueWaitNanos()>=0);assertTrue(row.encoderCpuNanos()>=-1);assertTrue(row.encoderStages().isEmpty());}
        try(var zip=new ZipFile(root.resolve("frames.zip").toFile())) {
            for(int i=0;i<2;i++){var entry=zip.getEntry(rows.get(i).file());assertEquals(0,entry.getMethod());
                assertArrayEquals(new byte[]{(byte)(i+1)},zip.getInputStream(entry).readAllBytes());}
        }
    }
    @Test void queueAndMemoryBoundsRefuseWithoutWaitingOrLeaking()throws Exception {
        for(boolean bytes:List.of(false,true)) {
            var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
            var a=archive(image->{entered.countDown();assertTrue(release.await(2,TimeUnit.SECONDS));return image.bytes;},bytes?3:1,4,10);
            var first=new Image(1);var refused=new Image(2);assertTrue(a.submit(first,4,f->{}));
            assertTrue(entered.await(2,TimeUnit.SECONDS));assertFalse(a.submit(refused,bytes?1:4,f->{}));
            assertEquals(1,refused.closes.get());var result=a.finish(a::snapshot);release.countDown();
            var stats=result.get(3,TimeUnit.SECONDS);assertFalse(stats.failure().isEmpty());assertEquals(0,stats.pending());
            assertEquals(1,first.closes.get());
        }
    }
    @Test void encoderFailureDrainsEveryOwnedImageAndIsNotSuccess()throws Exception {
        var release=new CountDownLatch(1);var a=archive(image->{assertTrue(release.await(2,TimeUnit.SECONDS));throw new Exception("encode failed");},3,12,10);
        var first=new Image(1);var second=new Image(2);assertTrue(a.submit(first,4,f->fail()));assertTrue(a.submit(second,4,f->fail()));
        var result=a.finish(a::snapshot);release.countDown();var stats=result.get(3,TimeUnit.SECONDS);
        assertEquals(0,stats.written());assertTrue(stats.failure().contains("encode failed"));assertEquals(0,stats.pendingBytes());
        assertEquals(1,first.closes.get());assertEquals(1,second.closes.get());
    }
    @Test void admissionFailureMustPreserveEveryPreviouslyAcceptedFrame()throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        var rows=new ArrayList<BoundedFrameArchive.Frame>();
        var a=archive(image->{entered.countDown();assertTrue(release.await(2,TimeUnit.SECONDS));return image.bytes;},2,8,10);
        var first=new Image(1);var queued=new Image(2);var refused=new Image(3);
        assertTrue(a.submit(first,4,rows::add));assertTrue(entered.await(2,TimeUnit.SECONDS));
        assertTrue(a.submit(queued,4,rows::add));assertFalse(a.submit(refused,4,rows::add));
        var result=a.finish(a::snapshot);release.countDown();var stats=result.get(3,TimeUnit.SECONDS);
        assertEquals(2,stats.submitted());assertEquals(2,stats.written(),"an overflow must not erase frames already accepted into the bounded queue");
        assertEquals(0,stats.pending());assertEquals(0,stats.pendingBytes());
        assertFalse(stats.failure().isEmpty(),"draining evidence must never upgrade the failed run");
        assertEquals(List.of("00000.png","00001.png"),rows.stream().map(BoundedFrameArchive.Frame::file).toList());
        assertEquals(1,first.closes.get());assertEquals(1,queued.closes.get());assertEquals(1,refused.closes.get());
        try(var zip=new ZipFile(root.resolve("frames.zip").toFile())){assertEquals(2,zip.size());}
    }
    @Test void encoderFailureDoesNotEraseOtherAcceptedEvidence()throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        var rows=new ArrayList<BoundedFrameArchive.Frame>();
        var a=archive(image->{entered.countDown();assertTrue(release.await(2,TimeUnit.SECONDS));
            if(image.bytes[0]==1)throw new Exception("first image failed");return image.bytes;},2,8,10);
        var first=new Image(1);var second=new Image(2);
        assertTrue(a.submit(first,4,rows::add));assertTrue(entered.await(2,TimeUnit.SECONDS));
        assertTrue(a.submit(second,4,rows::add));var result=a.finish(a::snapshot);release.countDown();
        var stats=result.get(3,TimeUnit.SECONDS);
        assertEquals(2,stats.submitted());assertEquals(1,stats.written());assertEquals(0,stats.pending());
        assertTrue(stats.failure().contains("first image failed"));
        assertEquals(List.of("00001.png"),rows.stream().map(BoundedFrameArchive.Frame::file).toList());
        assertEquals(1,first.closes.get());assertEquals(1,second.closes.get());
    }
    @Test void callbackFailureCannotHidePhysicalBytesAndBypassTheArchiveBound()throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        var rows=new ArrayList<BoundedFrameArchive.Frame>();
        var a=archive(image->{entered.countDown();assertTrue(release.await(2,TimeUnit.SECONDS));return image.bytes;},2,8,1);
        var first=new Image(1);var second=new Image(2);
        assertTrue(a.submit(first,4,f->{throw new IllegalStateException("observer failed");}));
        assertTrue(entered.await(2,TimeUnit.SECONDS));assertTrue(a.submit(second,4,rows::add));
        var result=a.finish(a::snapshot);release.countDown();var stats=result.get(3,TimeUnit.SECONDS);
        assertEquals(1,stats.written());assertEquals(1,stats.archiveBytes());
        assertTrue(stats.failure().contains("observer failed"));assertTrue(rows.isEmpty());
        assertEquals(0,stats.pending());assertEquals(0,stats.pendingBytes());
        assertEquals(1,first.closes.get());assertEquals(1,second.closes.get());
        try(var zip=new ZipFile(root.resolve("frames.zip").toFile())){assertEquals(1,zip.size());}
    }
    @Test void byteOverflowAndSealFailureStayExplicit()throws Exception {
        var a=archive(image->new byte[11],1,4,10);var image=new Image(1);assertTrue(a.submit(image,4,f->fail()));
        assertTrue(a.finish(a::snapshot).get(3,TimeUnit.SECONDS).failure().contains("archive exhausted"));assertEquals(1,image.closes.get());
        var b=archive(i->i.bytes,1,4,10);var future=b.finish(()->{throw new Exception("seal failure");});
        assertThrows(java.util.concurrent.ExecutionException.class,()->future.get(3,TimeUnit.SECONDS));
    }
    @Test void unsupportedAndRegressingCpuClocksRemainUnknown(){
        assertEquals(-1,BoundedFrameArchive.cpuElapsed(-1,100));
        assertEquals(-1,BoundedFrameArchive.cpuElapsed(100,-1));
        assertEquals(-1,BoundedFrameArchive.cpuElapsed(100,99));
        assertEquals(0,BoundedFrameArchive.cpuElapsed(100,100));
        assertEquals(23,BoundedFrameArchive.cpuElapsed(100,123));
    }
}
