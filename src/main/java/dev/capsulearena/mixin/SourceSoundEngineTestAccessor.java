package dev.capsulearena.mixin;

import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundEngine;
import dev.capsulearena.test.SourceSoundEngineTestAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SoundEngine.class)
public interface SourceSoundEngineTestAccessor extends SourceSoundEngineTestAccess {
    @Accessor("soundBuffers") SoundBufferLibrary capsulearena$buffers();
    @Accessor("channelAccess") ChannelAccess capsulearena$channels();
}
