package dev.capsulearena.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.audio.SoundBuffer;
import dev.combatcontent.runtime.HostPlaybackAdmission;
import net.minecraft.client.resources.sounds.*;
import net.minecraft.client.sounds.*;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.client.audio.SourceSoundHostVoice;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** The single host admission interceptor for source voices (actual pinned NeoForge 21.1.219 SoundEngine.play). */
@Mixin(SoundEngine.class)
public abstract class SourceSoundEngineMixin {
    @Shadow @Final private Map<SoundInstance,ChannelAccess.ChannelHandle> instanceToChannel;
    @WrapMethod(method="play")
    private void capsulearena$sourceAdmission(SoundInstance sound,Operation<Void> original){HostPlaybackAdmission.play(sound instanceof HostPlaybackAdmission.Voice voice?voice:null,()->original.call(sound),()->instanceToChannel.containsKey(sound));}
    @Redirect(method="play",at=@At(value="INVOKE",target="Lnet/minecraft/client/sounds/SoundBufferLibrary;getCompleteBuffer(Lnet/minecraft/resources/ResourceLocation;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<SoundBuffer> capsulearena$staticBuffer(SoundBufferLibrary library,ResourceLocation path){var future=HostPlaybackAdmission.observeBuffer(library.getCompleteBuffer(path));if(HostPlaybackAdmission.current()instanceof SourceSoundHostVoice.Buffered voice)voice.onStaticBufferResolved(path,future);return future;}
    @Redirect(method="play",at=@At(value="INVOKE",target="Lnet/minecraft/client/resources/sounds/SoundInstance;getStream(Lnet/minecraft/client/sounds/SoundBufferLibrary;Lnet/minecraft/client/resources/sounds/Sound;Z)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<AudioStream> capsulearena$stream(SoundInstance sound,SoundBufferLibrary library,Sound asset,boolean looping){return HostPlaybackAdmission.observeBuffer(sound.getStream(library,asset,looping));}
}
