package dev.capsulearena.mixin;

import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.test.SourceSoundManagerTestAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import java.util.Map;

@Mixin(SoundManager.class)
public interface SourceSoundManagerTestAccessor extends SourceSoundManagerTestAccess {
    @Accessor("registry") Map<ResourceLocation, WeighedSoundEvents> capsulearena$registry();
    @Accessor("soundEngine") SoundEngine capsulearena$engine();
}
