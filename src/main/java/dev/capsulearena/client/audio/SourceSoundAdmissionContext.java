package dev.capsulearena.client.audio;

import dev.combatcontent.runtime.HostPlaybackAdmission;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Scopes the real SoundEngine.play call, including nested NeoForge listeners.
 * No queued playback, timeout, duration guess or delayed retry is introduced. */
public final class SourceSoundAdmissionContext {
    private SourceSoundAdmissionContext() { }
    public static SourceSoundHostVoice current() {
        return HostPlaybackAdmission.current() instanceof SourceSoundHostVoice voice?voice:null;
    }

    public static void play(SourceSoundHostVoice voice, Runnable original, BooleanSupplier hasChannel) {
        HostPlaybackAdmission.play(voice,original,hasChannel);
    }

    public static <T> CompletableFuture<T> observeBuffer(CompletableFuture<T> original) {
        return HostPlaybackAdmission.observeBuffer(original);
    }
}
