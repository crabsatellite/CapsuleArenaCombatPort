package dev.capsulearena.client.audio;

/** Host admission/completion is distinct from the source event's dispatch.
 * A source sample may be reserved while Minecraft loads its buffer, but a
 * skipped/failed play must never reserve a permanently phantom playing slot. */
public interface SourceSoundHostVoice extends dev.combatcontent.runtime.HostPlaybackAdmission.Voice {
    void onHostPlaybackRejected(String reason);

    /** Production voices: the host interceptor hands Minecraft's static-buffer resolution to
     * the source preparation owner. Kept out of the parent so engine-free tests can implement
     * voices without loading Minecraft classes. */
    interface Buffered extends SourceSoundHostVoice {
        default void onStaticBufferResolved(net.minecraft.resources.ResourceLocation path,java.util.concurrent.CompletableFuture<com.mojang.blaze3d.audio.SoundBuffer> future){Source2DSoundPreparation.observeHostBuffer(this,path,future);}
    }
}
