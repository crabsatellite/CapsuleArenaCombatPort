package dev.capsulearena.mixin;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import dev.capsulearena.client.audio.SourceAudioBufferWarmup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
/** Production buffer preparation only, no registry mutation or voice creation. */
@Mixin(SoundManager.class)
public interface SourceSoundManagerBufferAccessor extends SourceAudioBufferWarmup.ManagerAccess {
    @Accessor("soundEngine") SoundEngine capsulearena$warmupEngine();
}
