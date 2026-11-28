package dev.capsulearena.mixin;

import com.mojang.blaze3d.audio.SoundBuffer;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.test.SourceSoundBufferTestAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@Mixin(SoundBufferLibrary.class)
public interface SourceSoundBufferTestAccessor extends SourceSoundBufferTestAccess {
    @Accessor("cache") Map<ResourceLocation, CompletableFuture<SoundBuffer>> capsulearena$cache();
}
