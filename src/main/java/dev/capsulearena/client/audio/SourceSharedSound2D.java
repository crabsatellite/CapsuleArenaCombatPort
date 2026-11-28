package dev.capsulearena.client.audio;

/** One source CSoundSystem four-sample bank, regardless of weapon or UI caller.
 * Sound3D has a different 24-slot allocator and must never enter this bank. */
public final class SourceSharedSound2D {
    public interface Voice extends SourceSoundHostVoice {
        boolean samplePendingOrPlaying();
        void retireSource();
        boolean channelPlayingOnAudioThread();
        SourceSoundStartFence startFence();
    }
    private static final SourceHitSoundPool<Voice> POOL = new SourceHitSoundPool<>();
    private SourceSharedSound2D() {}
    static void requireSourceThread(boolean clientThread) {
        if(!clientThread)throw new IllegalStateException("source 2D playback requires the client/source thread");
    }
    static SourceHitSoundPool<Voice> pool() { return POOL; }
    /** Called on the source/client thread, never on the audio executor. A full
     * native pool returns before this method; it is not a deferred admission. */
    static void playNow(Voice voice, Runnable hostPlay) {
        try {
            hostPlay.run();
            voice.startFence().await();
        } catch (RuntimeException | Error failure) {
            voice.onHostPlaybackRejected("host-start-boundary-failed");
            throw failure;
        }
    }
    public static java.util.List<SourceHitSoundPool.Snapshot> snapshot() {
        return POOL.snapshot(Voice::samplePendingOrPlaying);
    }
    public static void clearScene() { POOL.clear(Voice::retireSource); }
}
