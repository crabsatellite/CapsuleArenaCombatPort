package dev.capsulearena.test;

import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundBufferLibrary;

public interface SourceSoundEngineTestAccess {
    SoundBufferLibrary capsulearena$buffers();
    ChannelAccess capsulearena$channels();
}
