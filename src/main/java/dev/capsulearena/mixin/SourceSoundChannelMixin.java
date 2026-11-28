package dev.capsulearena.mixin;

import com.mojang.blaze3d.audio.Channel;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sample status comes from the real sound executor; never query OpenAL on the render thread. */
@Mixin(Channel.class)
public abstract class SourceSoundChannelMixin {
    @Inject(method = "stopped", at = @At("RETURN"))
    private void capsulearena$sampleEnded(CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValue()) {
            dev.capsulearena.showcase.ArenaShowcaseRecorder.onSoundChannelTerminal((Channel)(Object)this,"channel-ended");
            SourceObsSoundInstance.onChannelStopped((Channel)(Object)this, false);
            dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance.onChannelStopped((Channel)(Object)this, false);
            dev.capsulearena.client.audio.SourceAcquiredSoundInstance.onChannelStopped((Channel)(Object)this, false);
        }
    }
    @Inject(method = "destroy", at = @At("HEAD"))
    private void capsulearena$sampleDestroyed(CallbackInfo info) {
        dev.capsulearena.showcase.ArenaShowcaseRecorder.onSoundChannelTerminal((Channel)(Object)this,"channel-destroy");
        SourceObsSoundInstance.onChannelStopped((Channel)(Object)this, true);
        dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance.onChannelStopped((Channel)(Object)this, true);
        dev.capsulearena.client.audio.SourceAcquiredSoundInstance.onChannelStopped((Channel)(Object)this, true);
    }
    @Inject(method="stop",at=@At("TAIL"))
    private void capsulearena$sampleStoppedForMedia(CallbackInfo info){
        dev.capsulearena.showcase.ArenaShowcaseRecorder.onSoundChannelTerminal((Channel)(Object)this,"channel-stop");
    }
}
