package dev.capsulearena.client.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import dev.capsulearena.client.ArenaShaders;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.hud.SourceUiLibrary;
import dev.capsulearena.hud.SourceUiPanel;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import java.util.List;
import java.util.function.Consumer;

/** Source-sprite canvas. No Minecraft buttons, backgrounds, text/font or invented subclass controls.
 * Consumers must supply their authenticated dynamic bindings and commands before exposing a menu.
 */
public class ArenaSourceDialogScreen extends Screen {
    private final SourceUiPanel panel;
    private final Consumer<String> action;
    private List<SourceUiPanel.Draw> lastDraws = List.of();
    private long renderedFrames;
    public interface FrameObserver {
        void beforeDraw(ArenaSourceDialogScreen screen);
        void afterDraw(ArenaSourceDialogScreen screen);
    }
    private FrameObserver observer;

    public ArenaSourceDialogScreen(String dialogId, Consumer<String> action) {
        this(new SourceUiPanel(SourceUiLibrary.bundled(), dialogId),action);
    }
    public ArenaSourceDialogScreen(SourceUiPanel panel, Consumer<String> action) {
        super(Component.empty()); this.panel = java.util.Objects.requireNonNull(panel);
        this.action = java.util.Objects.requireNonNull(action);
    }
    public SourceUiPanel panel() { return panel; }
    public List<SourceUiPanel.Draw> lastDraws() { return lastDraws; }
    public long renderedFrames() { return renderedFrames; }
    public void setFrameObserver(FrameObserver observer) { this.observer = observer; }
    private SourceUiPanel.Viewport viewport() {
        var window = Minecraft.getInstance().getWindow();
        // The GUI projection uses width/scale, NOT ceil(guiScaledWidth). Rounding shifts UVs and scissors.
        return SourceUiPanel.fit(window.getWidth()/window.getGuiScale(),window.getHeight()/window.getGuiScale());
    }
    private double renderX(double callbackX) { return callbackX * viewport().width() / width; }
    private double renderY(double callbackY) { return callbackY * viewport().height() / height; }
    /** Content-declared draws over the panel, in the same 1024x768 source canvas; none by default. */
    protected List<SourceUiPanel.Draw> overlayDraws() { return List.of(); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() {
        // Explicit MC 20Hz -> existing source 60Hz adapter, not original UI timing parity.
        for (int i = 0; i < 3; i++) panel.sourceUpdate();
    }
    @Override public void mouseMoved(double x, double y) { panel.move(viewport(), renderX(x), renderY(y)); }
    @Override public boolean mouseClicked(double x, double y, int button) { return button == 0 && panel.press(viewport(), renderX(x), renderY(y)); }
    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button != 0) return false;
        String activated = panel.release(viewport(), renderX(x), renderY(y));
        if (!activated.isEmpty()) action.accept(activated);
        return !activated.isEmpty();
    }
    @Override public void removed() { panel.close(); lastDraws = List.of(); observer = null; }
    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (panel.isClosed()) return;
        graphics.flush(); var v = viewport();
        if (observer != null) observer.beforeDraw(this);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND), depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST), cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST); int[] scissorBox = new int[4]; GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX,scissorBox);
        int src = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), dst = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcA = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), dstA = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        var oldShader = RenderSystem.getShader(); int texture = RenderSystem.getShaderTexture(0); float[] color = RenderSystem.getShaderColor().clone();
        var draws = panel.draws(); var overlay = overlayDraws();
        if (!overlay.isEmpty()) { var all = new java.util.ArrayList<>(draws); all.addAll(overlay); draws = List.copyOf(all); }
        graphics.pose().pushPose();
        try {
            RenderSystem.disableDepthTest(); RenderSystem.depthMask(false); RenderSystem.disableCull();
            RenderSystem.enableBlend(); RenderSystem.defaultBlendFunc(); RenderSystem.setShaderColor(1, 1, 1, 1);
            // Vanilla's 0.1 alpha cutoff deletes real source PNG edges (e.g. NoUseIcon alpha=6/255).
            // This MC canvas adapter preserves all nonzero source alpha; native device-state parity is separate.
            if (ArenaShaders.sourceUiShader() == null) throw new IllegalStateException("source UI shader unavailable");
            RenderSystem.setShader(ArenaShaders::sourceUiShader);
            graphics.pose().translate(v.x(), v.y(), 0); graphics.pose().scale((float)v.scale(), (float)v.scale(), 1);
            // A canvas crop, not per-control clipping: source overlays deliberately extend outside control bounds.
            var window = Minecraft.getInstance().getWindow(); double gs = window.getGuiScale();
            int left = (int)Math.floor(v.x()*gs), right = (int)Math.ceil((v.x()+1024*v.scale())*gs);
            int top = (int)Math.floor(v.y()*gs), bottom = (int)Math.ceil((v.y()+768*v.scale())*gs);
            if (scissor) { // Preserve a caller-owned crop, without changing GuiGraphics' scissor stack.
                left = Math.max(left,scissorBox[0]); right = Math.min(right,scissorBox[0]+scissorBox[2]);
                top = Math.max(top,window.getHeight()-scissorBox[1]-scissorBox[3]); bottom = Math.min(bottom,window.getHeight()-scissorBox[1]);
            }
            RenderSystem.enableScissor(left,window.getHeight()-bottom,Math.max(0,right-left),Math.max(0,bottom-top));
            var matrix = graphics.pose().last().pose();
            for (var draw : draws) {
                RenderSystem.setShaderTexture(0, ResourceLocation.parse(draw.texture()));
                var b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                b.addVertex(matrix, draw.x(), draw.y(), 0).setUv(draw.u0(), draw.v0()).setColor(draw.argb());
                b.addVertex(matrix, draw.x(), draw.y()+draw.height(), 0).setUv(draw.u0(), draw.v1()).setColor(draw.argb());
                b.addVertex(matrix, draw.x()+draw.width(), draw.y()+draw.height(), 0).setUv(draw.u1(), draw.v1()).setColor(draw.argb());
                b.addVertex(matrix, draw.x()+draw.width(), draw.y(), 0).setUv(draw.u1(), draw.v0()).setColor(draw.argb());
                BufferUploader.drawWithShader(b.buildOrThrow());
            }
            lastDraws = draws; renderedFrames++;
        } finally {
            RenderSystem.enableScissor(scissorBox[0],scissorBox[1],scissorBox[2],scissorBox[3]);
            if (!scissor) RenderSystem.disableScissor();
            graphics.pose().popPose();
            RenderSystem.setShader(() -> oldShader); RenderSystem.setShaderTexture(0, texture);
            RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]); RenderSystem.blendFuncSeparate(src, dst, srcA, dstA);
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(depthWrite); if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
        }
        if (observer != null) observer.afterDraw(this);
    }
}
