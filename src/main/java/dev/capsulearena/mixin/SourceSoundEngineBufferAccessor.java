package dev.capsulearena.mixin;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundEngine;
import dev.capsulearena.client.audio.SourceAudioBufferWarmup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
/** Production CPU buffer load; does not allocate a native/host sound channel. */
@Mixin(SoundEngine.class)
public interface SourceSoundEngineBufferAccessor extends SourceAudioBufferWarmup.EngineAccess {
    @Accessor("soundBuffers") SoundBufferLibrary capsulearena$warmupBuffers();
}
