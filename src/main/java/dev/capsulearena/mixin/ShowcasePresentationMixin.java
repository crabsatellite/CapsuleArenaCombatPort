package dev.capsulearena.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.capsulearena.showcase.ArenaShowcaseRecorder;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Offscreen media only: retain flipFrame's event polling, render-call replay
 * and Tesselator cleanup; omit only presenting a hidden window to the desktop.
 * World/entity/VFX/HUD drawing and framebuffer readback remain unchanged. */
@Mixin(RenderSystem.class)
public abstract class ShowcasePresentationMixin {
    @Redirect(method = "flipFrame", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/glfw/GLFW;glfwSwapBuffers(J)V"))
    private static void capsulearena$offscreenPresentation(long window) {
        if (!ArenaShowcaseRecorder.skipDesktopPresentation(window)) GLFW.glfwSwapBuffers(window);
        else org.lwjgl.opengl.GL11.glFlush(); // submit offscreen draws; never glFinish/wait for completion
    }
}
