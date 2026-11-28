package dev.capsulearena.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.capsulearena.test.UnattendedClientTestMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(InputConstants.class)
public abstract class UnattendedInputMixin {
    @Inject(method = "grabOrReleaseMouse", at = @At("HEAD"), cancellable = true)
    private static void capsulearena$neverMoveOrCaptureDesktopCursor(long window, int mode, double x, double y, CallbackInfo ci) {
        if (UnattendedClientTestMode.enabled()) {
            UnattendedClientTestMode.suppressedMouseGrabs++;
            ci.cancel();
        }
    }
    @Inject(method = "isKeyDown", at = @At("HEAD"), cancellable = true)
    private static void capsulearena$ignoreNativeKeyPoll(long window, int key, CallbackInfoReturnable<Boolean> ci) {
        if (UnattendedClientTestMode.enabled()) ci.setReturnValue(false);
    }
    @Inject(method = "updateRawMouseInput", at = @At("HEAD"), cancellable = true)
    private static void capsulearena$noRawDesktopMouse(long window, boolean enabled, CallbackInfo ci) {
        if (UnattendedClientTestMode.enabled()) ci.cancel();
    }
}
