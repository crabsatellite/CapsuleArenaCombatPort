package dev.capsulearena.client.collectible;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/** Retain the visible frame plus a bounded warm set; trim only after submission. */
public final class FigureTextures {
    private static final int WARM_TEXTURES=96;
    private static final Map<ResourceLocation,Long> USED=new LinkedHashMap<>(128,.75f,true);
    private static long frame;
    private static Long frameToken=0L;
    public static void touch(ResourceLocation texture){USED.put(texture,frameToken);}
    public static int retainedCount(){return USED.size();}
    public static void afterFrame(RenderFrameEvent.Post event){
        FigureMeshes.endFrame();
        if(USED.size()>WARM_TEXTURES){
            var textures=Minecraft.getInstance().getTextureManager();var iterator=USED.entrySet().iterator();
            while(USED.size()>WARM_TEXTURES&&iterator.hasNext()){
                var entry=iterator.next();if(entry.getValue()==frame)continue;
                // Never close a shared missing-texture singleton or another mod's texture.
                if(textures.getTexture(entry.getKey(),null) instanceof SimpleTexture)textures.release(entry.getKey());
                iterator.remove();
            }
        }
        frameToken=++frame;
    }
    private FigureTextures(){}
}
