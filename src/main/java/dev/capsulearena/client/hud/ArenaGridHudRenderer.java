package dev.capsulearena.client.hud;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.client.ArenaGridClient;
import dev.capsulearena.hud.*;
import org.lwjgl.opengl.*;
import java.util.List;
/** Actual Grid DEAD branch, not live Tag deck. GL state/texture wrap restored. */
public final class ArenaGridHudRenderer {
    public interface FrameObserver {void beforeDraw();void afterDraw();}
    private static FrameObserver observer;
    private static List<SourceUiPanel.Draw> lastDraws=List.of();
    private static long completedPasses;
    private ArenaGridHudRenderer(){}
    public static void setFrameObserver(FrameObserver value){observer=value;}
    public static List<SourceUiPanel.Draw> lastDraws(){return lastDraws;}
    public static long completedPasses(){return completedPasses;}
    public static void clear(){lastDraws=List.of();}
    public static SourceUiPanel.Viewport viewport(){var w=Minecraft.getInstance().getWindow();return SourceUiPanel.fit(w.getWidth()/w.getGuiScale(),w.getHeight()/w.getGuiScale());}
    public static void render(GuiGraphics graphics){
        lastDraws=SourceGridHud.bundled().draws(ArenaGridClient.view());
        if(lastDraws.isEmpty()){completedPasses++;return;}
        graphics.flush();if(observer!=null)observer.beforeDraw();
        boolean blend=GL11.glIsEnabled(GL11.GL_BLEND),depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST),cull=GL11.glIsEnabled(GL11.GL_CULL_FACE),write=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int src=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),dst=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),srcA=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),dstA=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        var shader=RenderSystem.getShader();int texture=RenderSystem.getShaderTexture(0);float[] color=RenderSystem.getShaderColor().clone();
        int activeTexture=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);RenderSystem.activeTexture(GL13.GL_TEXTURE0);int boundTexture=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        var v=viewport();graphics.pose().pushPose();
        try{
            if(ArenaShaders.sourceUiShader()==null)throw new IllegalStateException("Grid UI shader unavailable");
            RenderSystem.disableDepthTest();RenderSystem.depthMask(false);RenderSystem.disableCull();RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.setShaderColor(1,1,1,1);
            RenderSystem.setShader(ArenaShaders::sourceUiShader);graphics.pose().translate(v.x(),v.y(),0);graphics.pose().scale((float)v.scale(),(float)v.scale(),1);var matrix=graphics.pose().last().pose();
            for(var d:lastDraws){
                var resource=ResourceLocation.parse(d.texture());var tex=Minecraft.getInstance().getTextureManager().getTexture(resource);
                tex.bind();int s=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S),t=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T);
                try{
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S,GL11.GL_REPEAT);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T,GL11.GL_REPEAT);
                    RenderSystem.setShaderTexture(0,resource);var b=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX_COLOR);
                    b.addVertex(matrix,d.x(),d.y(),0).setUv(d.u0(),d.v0()).setColor(d.argb());b.addVertex(matrix,d.x(),d.y()+d.height(),0).setUv(d.u0(),d.v1()).setColor(d.argb());
                    b.addVertex(matrix,d.x()+d.width(),d.y()+d.height(),0).setUv(d.u1(),d.v1()).setColor(d.argb());b.addVertex(matrix,d.x()+d.width(),d.y(),0).setUv(d.u1(),d.v0()).setColor(d.argb());BufferUploader.drawWithShader(b.buildOrThrow());
                }finally{tex.bind();GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S,s);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T,t);}
            }
        }finally{
            graphics.pose().popPose();RenderSystem.setShader(()->shader);RenderSystem.setShaderTexture(0,texture);RenderSystem.setShaderColor(color[0],color[1],color[2],color[3]);RenderSystem.blendFuncSeparate(src,dst,srcA,dstA);
            if(blend)RenderSystem.enableBlend();else RenderSystem.disableBlend();if(depth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();RenderSystem.depthMask(write);
            if(cull)RenderSystem.enableCull();else RenderSystem.disableCull();RenderSystem.bindTexture(boundTexture);RenderSystem.activeTexture(activeTexture);
        }
        completedPasses++;if(observer!=null)observer.afterDraw();
    }
}
