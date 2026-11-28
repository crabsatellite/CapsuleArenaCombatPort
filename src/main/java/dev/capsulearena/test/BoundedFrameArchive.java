package dev.capsulearena.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Test-owned lossless archive. The caller transfers exclusive image ownership;
 * only GPU readback stays on the render thread. Overflow fails, never drops a
 * frame or waits for the encoder. Closing is an asynchronous drain fence. */
public final class BoundedFrameArchive<R extends AutoCloseable> {
    @FunctionalInterface public interface Encoder<R> {
        byte[] encode(R image) throws Exception;
        /** Worker-only readback from the immediately preceding encode. */
        default Map<String,Long> lastStages(){return Map.of();}
    }
    public record Frame(String file, String sha256, long pngStartedNanos,
                        long pngFinishedNanos, long archiveStartedNanos,
                        long archiveFinishedNanos, String workerThread,
                        long queueWaitNanos, long encoderCpuNanos,
                        Map<String,Long> encoderStages) {}
    public record Snapshot(int submitted, int written, int pending, int maximumPending,
                           long pendingBytes, long maximumPendingBytes, long archiveBytes,
                           boolean admissionClosed, String failure) {}
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        var thread = new Thread(task, "frame archive"); thread.setDaemon(true); return thread;
    });
    private final Path path;
    private final Encoder<R> encoder;
    private final int frameLimit, pendingLimit;
    private final long byteLimit, pendingByteLimit;
    private ZipOutputStream archive; // worker-owned
    private int submitted, written, pending, maximumPending;
    private long pendingBytes, maximumPendingBytes, archiveBytes;
    private boolean closed;
    private String failure = "";
    private static final ThreadMXBean CPU=ManagementFactory.getThreadMXBean();

    /** Read only. Never enable CPU accounting or change JVM/thread policy. */
    static long currentThreadCpuNanos(){
        return CPU.isCurrentThreadCpuTimeSupported()&&CPU.isThreadCpuTimeEnabled()
                ?CPU.getCurrentThreadCpuTime():-1;
    }
    static long cpuElapsed(long before,long after){
        return before>=0&&after>=before?after-before:-1;
    }

    public BoundedFrameArchive(Path path, Encoder<R> encoder, int frameLimit,
                               int pendingLimit, long pendingByteLimit, long byteLimit) {
        if(frameLimit<=0||pendingLimit<=0||pendingByteLimit<=0||byteLimit<=0)
            throw new IllegalArgumentException("positive archive bounds required");
        this.path=path;this.encoder=encoder;this.frameLimit=frameLimit;
        this.pendingLimit=pendingLimit;this.pendingByteLimit=pendingByteLimit;this.byteLimit=byteLimit;
    }

    /** Always takes ownership, including refusal. No render-thread disk IO. */
    public synchronized boolean submit(R image, long rawBytes, Consumer<Frame> completed) {
        if(closed||!failure.isEmpty()||rawBytes<=0||submitted>=frameLimit
                ||pending>=pendingLimit||rawBytes>pendingByteLimit-pendingBytes) {
            fail(new IllegalStateException("bounded frame admission refused"));closeImage(image);return false;
        }
        String file=String.format(java.util.Locale.ROOT,"%05d.png",submitted++);
        pending++;pendingBytes+=rawBytes;
        maximumPending=Math.max(maximumPending,pending);maximumPendingBytes=Math.max(maximumPendingBytes,pendingBytes);
        long queued=System.nanoTime();
        worker.execute(() -> {
            try(image) {
                // A later admission refusal must not erase already accepted
                // evidence. Drain every owned image even after failure; the
                // original failure remains sealed and can never become PASS.
                long started=System.nanoTime(),cpuBefore=currentThreadCpuNanos();
                byte[] bytes=encoder.encode(image);
                long cpuAfter=currentThreadCpuNanos(),encoded=System.nanoTime();
                var stages=Map.copyOf(encoder.lastStages());
                synchronized(this){if(bytes.length>byteLimit-archiveBytes)throw new IllegalStateException("bounded frame archive exhausted");}
                String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                long archiveStarted=System.nanoTime();
                if(archive==null){Files.createDirectories(path.getParent());archive=new ZipOutputStream(Files.newOutputStream(path));}
                // PNG is already compressed; ZIP STORED preserves its exact bytes.
                var crc=new CRC32();crc.update(bytes);var entry=new ZipEntry(file);
                entry.setMethod(ZipEntry.STORED);entry.setSize(bytes.length);entry.setCompressedSize(bytes.length);entry.setCrc(crc.getValue());
                archive.putNextEntry(entry);archive.write(bytes);archive.closeEntry();
                long archived=System.nanoTime();
                // Account for physical storage before an observer callback can
                // fail. Later queued frames must still obey the byte budget.
                synchronized(this){written++;archiveBytes+=bytes.length;}
                completed.accept(new Frame(file,hash,started,encoded,archiveStarted,archived,Thread.currentThread().getName(),
                        started-queued,cpuElapsed(cpuBefore,cpuAfter),stages));
            } catch(Throwable error){fail(error);}
            finally{synchronized(this){pending--;pendingBytes-=rawBytes;}}
        });
        return true;
    }

    /** The seal runs after every accepted image is closed and the ZIP is closed.
     * The caller polls the future/termination instead of joining on render. */
    public synchronized <T> CompletableFuture<T> finish(Callable<T> seal) {
        if(closed)throw new IllegalStateException("archive already draining");closed=true;
        var completion=new CompletableFuture<T>();
        worker.execute(() -> {
            try {
                if(archive!=null){archive.close();archive=null;}
            } catch(Throwable error){fail(error);}
            try{completion.complete(seal.call());}catch(Throwable error){fail(error);completion.completeExceptionally(error);}
        });
        worker.shutdown();return completion;
    }
    public synchronized Snapshot snapshot(){return new Snapshot(submitted,written,pending,maximumPending,
            pendingBytes,maximumPendingBytes,archiveBytes,closed,failure);}
    public boolean terminated(){return worker.isTerminated();}
    private synchronized void fail(Throwable error){if(failure.isEmpty())failure=error.toString();}
    private void closeImage(R image){try{image.close();}catch(Exception error){fail(error);}}
}
