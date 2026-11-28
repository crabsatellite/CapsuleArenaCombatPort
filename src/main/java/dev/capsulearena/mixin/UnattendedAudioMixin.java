package dev.capsulearena.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.audio.Listener;
import dev.capsulearena.test.UnattendedClientTestMode;
import org.lwjgl.openal.AL10;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Listener.class)
public abstract class UnattendedAudioMixin {
    // Wrapped rather than replaced, so another mod's hook on the same call still runs.
    @WrapOperation(method = "setGain", at = @At(value = "INVOKE", target = "Lorg/lwjgl/openal/AL10;alListenerf(IF)V"))
    private void capsulearena$silentDeviceNotSkippedSounds(int parameter, float gain, Operation<Void> setDeviceGain) {
        boolean quiet = UnattendedClientTestMode.enabled();
        setDeviceGain.call(parameter, quiet ? 0.0f : gain);
        if (quiet) {
            UnattendedClientTestMode.deviceGain = AL10.alGetListenerf(AL10.AL_GAIN);
            UnattendedClientTestMode.gainWrites++;
            if (UnattendedClientTestMode.deviceGain != 0.0f)
                throw new IllegalStateException("Unattended silent-device verification missing");
        }
        // Listener.gain remains the real option. SoundEngine still creates and
        // starts channels; setting the option/field to zero would skip playback.
    }
}
