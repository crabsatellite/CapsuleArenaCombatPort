package dev.capsulearena.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import dev.capsulearena.test.UnattendedClientTestMode;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Test launches only ({@code capsulearena.test.mixins.json}). The window is created by the
 * loader's own call, wrapped rather than replaced, so other mods that wrap or redirect the same
 * call still run: without the early splash that call creates the window from the current GLFW
 * hints, which make it hidden, unfocused and windowed.
 */
@Mixin(Window.class)
public abstract class UnattendedWindowMixin {
    @Shadow private boolean fullscreen;
    @Shadow private boolean actuallyFullscreen;

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/fml/loading/ImmediateWindowHandler;setupMinecraftWindow(Ljava/util/function/IntSupplier;Ljava/util/function/IntSupplier;Ljava/util/function/Supplier;Ljava/util/function/LongSupplier;)J"))
    private long capsulearena$hiddenWindow(IntSupplier width, IntSupplier height, Supplier<String> title, LongSupplier monitor,
                                           Operation<Long> createWindow) {
        if (UnattendedClientTestMode.enabled()) {
            UnattendedClientTestMode.requireGuardedLaunch();
            // The Gradle pre-launch gate requires the *early* splash to be disabled.
            // This hidden, non-fullscreen context never becomes an interactive window;
            // the monitor supplier reads fullscreen when the window is created.
            fullscreen = actuallyFullscreen = false;
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_FOCUSED, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_FOCUS_ON_SHOW, GLFW.GLFW_FALSE);
        }
        return createWindow.call(width, height, title, monitor);
    }
    @Inject(method = "setMode", at = @At("HEAD"))
    private void capsulearena$neverFullscreen(CallbackInfo ci) {
        if (UnattendedClientTestMode.enabled()) fullscreen = actuallyFullscreen = false;
    }
    @Inject(method = "onFocus", at = @At("HEAD"), cancellable = true)
    private void capsulearena$ignoreDesktopFocus(long window, boolean focused, CallbackInfo ci) {
        if (UnattendedClientTestMode.enabled()) ci.cancel();
    }
    @Inject(method = "bootCrash", at = @At("HEAD"))
    private static void capsulearena$noModalCrash(int error, long description, CallbackInfo ci) {
        if (UnattendedClientTestMode.enabled())
            throw new IllegalStateException("Unattended GLFW initialization failed: " + error);
    }
}
