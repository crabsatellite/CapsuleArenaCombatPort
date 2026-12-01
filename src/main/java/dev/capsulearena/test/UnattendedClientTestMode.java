package dev.capsulearena.test;

import net.minecraft.client.Minecraft;
import dev.capsulearena.CapsuleArena;
import org.lwjgl.glfw.GLFW;

/** Desktop isolation only. Production rendering, packets and sound channels still run.
 * Native device input and audible output are deliberately outside this test lane. */
public final class UnattendedClientTestMode {
    public static volatile int gainWrites;
    public static volatile float deviceGain = Float.NaN;
    public static int verifiedTicks, suppressedMouseGrabs;
    private UnattendedClientTestMode() {}
    public static boolean enabled() {
        // A forgotten isolation flag must never turn an automated test interactive.
        return Boolean.getBoolean("capsulearena.tests.enabled");
    }
    public static void requireGuardedLaunch() {
        if (enabled() && !Boolean.getBoolean("capsulearena.tests.unattended"))
            throw new IllegalStateException("Unattended tests require the guarded silent launcher");
    }
    public static void verifyWindow() {
        if (!enabled()) return;
        requireGuardedLaunch();
        var mc = Minecraft.getInstance();
        long window = mc.getWindow().getWindow();
        boolean hidden = GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_VISIBLE) == GLFW.GLFW_FALSE;
        boolean unfocused = GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_FOCUSED) == GLFW.GLFW_FALSE;
        boolean cursorFree = GLFW.glfwGetInputMode(window, GLFW.GLFW_CURSOR) == GLFW.GLFW_CURSOR_NORMAL;
        if (!hidden || !unfocused || !cursorFree || GLFW.glfwGetWindowMonitor(window) != 0) {
            mc.stop();
            throw new IllegalStateException("Unattended desktop isolation failed: hidden=" + hidden
                    + " unfocused=" + unfocused + " cursorFree=" + cursorFree);
        }
        mc.options.pauseOnLostFocus = false;
        // A hidden framebuffer has no presentation deadline. Waiting for the
        // desktop swap interval can stall unrelated offscreen recordings;
        // retain the explicit 60 FPS cap and the ordinary game/source clocks.
        // The guarded launcher restores the original options bytes on exit.
        mc.options.enableVsync().set(false);
        mc.options.framerateLimit().set(
                dev.capsulearena.util.ArenaTestFlags.isPerfBenchmarkActive() ? 260 : 60);
        verifiedTicks++;
    }
    public static void finish() {
        if (!enabled()) return;
        verifyWindow();
        if (verifiedTicks < 1 || gainWrites < 1 || deviceGain != 0.0f)
            throw new IllegalStateException("Unattended silent-device verification missing");
        long heapMiB = Runtime.getRuntime().maxMemory() / (1024 * 1024);
        int processors = Runtime.getRuntime().availableProcessors();
        if (heapMiB > 4096 || processors > 2 || Minecraft.getInstance().options.framerateLimit().get() != 60
                || Minecraft.getInstance().options.enableVsync().get())
            throw new IllegalStateException("Unattended test resource limits missing");
        CapsuleArena.LOGGER.info("[Arena unattended] PASS hidden=true focused=false cursorFree=true muted=true gainWrites={} verifiedTicks={} suppressedMouseGrabs={}",
                gainWrites, verifiedTicks, suppressedMouseGrabs);
        CapsuleArena.LOGGER.info("[Arena unattended resources] heapMaxMiB={} processors={} fpsLimit=60 vsyncDisabled=true", heapMiB, processors);
    }
}
