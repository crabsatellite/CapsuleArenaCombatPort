package dev.capsulearena.client.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.client.ArenaTagClient;
import dev.capsulearena.hud.*;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL13;
import java.util.List;

/** Real source deck quads; caller's GL state and texture wrap are restored. */
public final class ArenaTagHudRenderer {
    public interface FrameObserver { void beforeDraw(); void afterDraw(); }
    private static FrameObserver observer;
    private static List<SourceUiPanel.Draw> lastDraws=List.of();
    private static long renderedFrames,completedRenderPasses;
    private ArenaTagHudRenderer(){}
    public static void setFrameObserver(FrameObserver value){observer=value;}
    public static List<SourceUiPanel.Draw> lastDraws(){return lastDraws;}
    public static long renderedFrames(){return renderedFrames;}
    /** Includes an actual GUI pass which submits no deck quads. Client ticks
     * can catch up before rendering; clearing telemetry is not a render fence. */
    public static long completedRenderPasses(){return completedRenderPasses;}
    public static void clear(){lastDraws=List.of();}
    public static SourceUiPanel.Viewport viewport(){
        var w=Minecraft.getInstance().getWindow();return SourceUiPanel.fit(w.getWidth()/w.getGuiScale(),w.getHeight()/w.getGuiScale());
    }
    public static void render(GuiGraphics graphics){
        lastDraws=SourceTagHud.bundled().draws(ArenaTagClient.view(),ArenaTagClient.modal());
        if(lastDraws.isEmpty()){completedRenderPasses++;return;}
        graphics.flush();if(observer!=null)observer.beforeDraw();
        var shader=RenderSystem.getShader();int texture=RenderSystem.getShaderTexture(0);float[] color=RenderSystem.getShaderColor().clone();
        var v=viewport();graphics.pose().pushPose();
        try{
            if(ArenaShaders.sourceUiShader()==null)throw new IllegalStateException("Tag UI shader unavailable");
            RenderSystem.disableDepthTest();RenderSystem.depthMask(false);RenderSystem.disableCull();RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.setShaderColor(1,1,1,1);
            RenderSystem.setShader(ArenaShaders::sourceUiShader);graphics.pose().translate(v.x(),v.y(),0);graphics.pose().scale((float)v.scale(),(float)v.scale(),1);
            var matrix=graphics.pose().last().pose();
            for(var d:lastDraws){
                var resource=ResourceLocation.parse(d.texture());var tex=Minecraft.getInstance().getTextureManager().getTexture(resource);
                // Negative native portrait V is meaningful. Default MC clamp
                // would stretch the top row; native UV must repeat instead.
                tex.bind();
                try{
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S,GL11.GL_REPEAT);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T,GL11.GL_REPEAT);
                    RenderSystem.setShaderTexture(0,resource);var b=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX_COLOR);
                    b.addVertex(matrix,d.x(),d.y(),0).setUv(d.u0(),d.v0()).setColor(d.argb());
                    b.addVertex(matrix,d.x(),d.y()+d.height(),0).setUv(d.u0(),d.v1()).setColor(d.argb());
                    b.addVertex(matrix,d.x()+d.width(),d.y()+d.height(),0).setUv(d.u1(),d.v1()).setColor(d.argb());
                    b.addVertex(matrix,d.x()+d.width(),d.y(),0).setUv(d.u1(),d.v0()).setColor(d.argb());
                    BufferUploader.drawWithShader(b.buildOrThrow());
                }finally{
                    tex.bind();GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S,org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T,org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE);
                }
            }
            renderedFrames++;
        }finally{
            graphics.pose().popPose();RenderSystem.setShader(()->shader);RenderSystem.setShaderTexture(0,texture);RenderSystem.setShaderColor(color[0],color[1],color[2],color[3]);RenderSystem.defaultBlendFunc();
            RenderSystem.enableBlend();RenderSystem.enableDepthTest();RenderSystem.depthMask(true);RenderSystem.enableCull();
        }
        completedRenderPasses++;
        if(observer!=null)observer.afterDraw();
    }
}
