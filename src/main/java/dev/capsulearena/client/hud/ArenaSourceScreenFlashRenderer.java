package dev.capsulearena.client.hud;

import net.minecraft.client.gui.GuiGraphics;
/** Dedicated adapter for original client's full-screen solid ARGB compositing pass. */
public final class ArenaSourceScreenFlashRenderer {
    private static volatile int lastGuiWidth;
    private static volatile int lastGuiHeight;
    private static volatile long renderCount;

    private ArenaSourceScreenFlashRenderer() {}

    public static void render(GuiGraphics graphics, int argb) {
        if ((argb >>> 24) == 0) return;
        // original client 0x004AF850 fills its entire active viewport. Minecraft's active
        // GUI may be widescreen, ultrawide, portrait-ish, or GUI-scaled, so the
        // target is the live GUI extent rather than the 1024x768 reference size.
        lastGuiWidth = graphics.guiWidth();
        lastGuiHeight = graphics.guiHeight();
        renderCount++;
        graphics.fill(0, 0, lastGuiWidth, lastGuiHeight, argb);
    }

    public static int lastGuiWidth() { return lastGuiWidth; }
    public static int lastGuiHeight() { return lastGuiHeight; }
    public static long renderCount() { return renderCount; }

    public static void resetTelemetry() {
        lastGuiWidth = 0;
        lastGuiHeight = 0;
        renderCount = 0;
    }
}
