package dev.capsulearena.test;

import com.mojang.blaze3d.audio.SoundBuffer;
import net.minecraft.resources.ResourceLocation;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Removes only the deliberate missing-path entries owned by this scenario. */
public interface SourceSoundBufferTestAccess {
    Map<ResourceLocation, CompletableFuture<SoundBuffer>> capsulearena$cache();
}
