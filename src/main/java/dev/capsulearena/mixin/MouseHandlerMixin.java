package dev.capsulearena.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.util.SmoothDouble;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin implements SourceMouseTestAccess {
    @Inject(method = "onMove", at = @At("HEAD"), cancellable = true)
    private void capsulearena$noDesktopMotion(long window, double x, double y, CallbackInfo ci) {
        if (dev.capsulearena.test.UnattendedClientTestMode.enabled()) ci.cancel();
    }
    @Inject(method = "onPress", at = @At("HEAD"), cancellable = true)
    private void capsulearena$noDesktopButtons(long window, int button, int action, int modifiers, CallbackInfo ci) {
        if (dev.capsulearena.test.UnattendedClientTestMode.enabled()) ci.cancel();
    }
    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void capsulearena$noDesktopScroll(long window, double x, double y, CallbackInfo ci) {
        if (dev.capsulearena.test.UnattendedClientTestMode.enabled()) ci.cancel();
    }
    @Shadow private double accumulatedDX;
    @Shadow private double accumulatedDY;
    @Shadow @Final private SmoothDouble smoothTurnX;
    @Shadow @Final private SmoothDouble smoothTurnY;
    @Invoker("turnPlayer") protected abstract void capsulearena$turnPlayer(double elapsedSeconds);

    @Inject(method="turnPlayer",at=@At("HEAD"),cancellable=true)
    private void capsulearena$sourceMouse(double elapsedSeconds,CallbackInfo ci) {
        if(ArenaMouseInputController.consume(accumulatedDX,accumulatedDY,elapsedSeconds)) {
            smoothTurnX.reset();smoothTurnY.reset();ci.cancel();
        }
    }
    @Inject(method="handleAccumulatedMovement",at=@At("HEAD"))
    private void capsulearena$uncapturedMouse(CallbackInfo ci) {
        Minecraft mc=Minecraft.getInstance();
        if(mc.screen!=null || !((MouseHandler)(Object)this).isMouseGrabbed()) {
            ArenaMouseInputController.resetForUncapturedMouse();
        }
    }
    @Override public void capsulearena$injectMouseMotion(double dx,double dy,double elapsedSeconds) {
        double previousX=accumulatedDX,previousY=accumulatedDY;
        ArenaMouseInputController.setInjectedTestCall(true);
        try {accumulatedDX=dx;accumulatedDY=dy;capsulearena$turnPlayer(elapsedSeconds);}
        finally {accumulatedDX=previousX;accumulatedDY=previousY;ArenaMouseInputController.setInjectedTestCall(false);}
    }
}
