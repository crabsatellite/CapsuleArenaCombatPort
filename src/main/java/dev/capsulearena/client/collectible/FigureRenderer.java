package dev.capsulearena.client.collectible;

import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import org.joml.Vector3f;
import net.minecraft.world.phys.AABB;
import net.minecraft.client.renderer.culling.Frustum;
import dev.capsulearena.content.CollectiblePacks;
import dev.capsulearena.collectible.FigureItem;
import dev.capsulearena.collectible.FigurineEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.extensions.common.*;

public final class FigureRenderer extends EntityRenderer<FigurineEntity> {
    public FigureRenderer(EntityRendererProvider.Context context){super(context);shadowRadius=.12f;}
    public static void register(EntityRenderersEvent.RegisterRenderers e){for (var group : CollectiblePacks.figureGroups()) e.registerEntityRenderer(group.type(), FigureRenderer::new);}
    public static void reload(RegisterClientReloadListenersEvent e){e.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener)resources->FigureMeshes.clear());}
    public static void items(RegisterClientExtensionsEvent e){
        var extension=new IClientItemExtensions(){private BlockEntityWithoutLevelRenderer renderer;
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer(){if(renderer==null)renderer=new BlockEntityWithoutLevelRenderer(Minecraft.getInstance().getBlockEntityRenderDispatcher(),Minecraft.getInstance().getEntityModels()){
                @Override public void renderByItem(ItemStack stack,ItemDisplayContext context,PoseStack poses,MultiBufferSource buffers,int light,int overlay){if(!(stack.getItem() instanceof FigureItem item))return;var box=item.figure().fullBounds();var center=box.getCenter();float scale=(float)(.85/Math.max(box.getXsize(),Math.max(box.getYsize(),box.getZsize())));poses.pushPose();poses.translate(.5,.5,.5);poses.scale(scale,scale,scale);poses.translate(-center.x,-center.y,-center.z);draw(item.figure(),poses,buffers,light,overlay,null);poses.popPose();}
            };return renderer;}};
        var figures = CollectiblePacks.figureItems();
        if (!figures.isEmpty()) e.registerItem(extension, figures.toArray(Item[]::new));
    }
    @Override public ResourceLocation getTextureLocation(FigurineEntity e){return e.figure().baseTexture();}
    private static final ThreadLocal<Vector3f[]> SCRATCH=ThreadLocal.withInitial(()->new Vector3f[]{new Vector3f(),new Vector3f()});
    @Override public void render(FigurineEntity e,float yaw,float partial,PoseStack poses,MultiBufferSource buffers,int light){poses.pushPose();poses.mulPose(Axis.YP.rotationDegrees(-e.getYRot()));draw(e.figure(),poses,buffers,light,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,e);poses.popPose();super.render(e,yaw,partial,poses,buffers,light);}
    private static boolean visible(FigureMeshes.Group g,FigurineEntity e,Frustum frustum){
        if(e==null||frustum==null)return true;
        var b=g.bounds();double r=Math.toRadians(-e.getYRot()),c=Math.cos(r),s=Math.sin(r),cx=(b.minX+b.maxX)/2,cz=(b.minZ+b.maxZ)/2,hx=b.getXsize()/2,hz=b.getZsize()/2;
        double x=e.getX()+c*cx+s*cz,z=e.getZ()-s*cx+c*cz,w=Math.abs(c)*hx+Math.abs(s)*hz,d=Math.abs(s)*hx+Math.abs(c)*hz;
        return frustum.isVisible(new AABB(x-w,e.getY()+b.minY,z-d,x+w,e.getY()+b.maxY,z+d));
    }
    private static void draw(CollectiblePacks.Figure figure,PoseStack poses,MultiBufferSource buffers,int light,int overlay,FigurineEntity entity){
        var pose=poses.last();var scratch=SCRATCH.get();var point=scratch[0];var normal=scratch[1];var frustum=entity==null?null:Minecraft.getInstance().levelRenderer.getFrustum();
        for(var g:FigureMeshes.get(figure)){
            if(!visible(g,entity,frustum))continue;
            FigureTextures.touch(g.texture());var out=buffers.getBuffer(g.renderType());int packed=g.emissive()?LightTexture.FULL_BRIGHT:light;var p=g.positions();var n=g.normals();var v=g.transformed();
            // Transform each indexed source vertex once, including its original
            // normal. Keep the exact triangle order and duplicated quad corner.
            for(int i=0;i<p.length;i+=3){pose.pose().transformPosition(p[i],p[i+1],p[i+2],point);pose.transformNormal(n[i],n[i+1],n[i+2],normal);int j=i*2;v[j]=point.x;v[j+1]=point.y;v[j+2]=point.z;v[j+3]=normal.x;v[j+4]=normal.y;v[j+5]=normal.z;}
            for(int f=0;f<g.indices().length;f+=3)for(int corner=0;corner<4;corner++){
                int index=g.indices()[f+Math.min(corner,2)],at=index*6,t=index*2;
                out.addVertex(v[at],v[at+1],v[at+2],g.color(),g.uvs()[t],g.uvs()[t+1],overlay,packed,v[at+3],v[at+4],v[at+5]);
            }
        }
        float w=(float)figure.baseWidth()/2,d=(float)figure.baseDepth()/2,h=.018f;
        var out=buffers.getBuffer(RenderType.entityCutoutNoCull(figure.baseTexture()));
        face(pose,out,new float[][]{{-w,h,-d},{-w,h,d},{w,h,d},{w,h,-d}},0,1,0,light,overlay);
        face(pose,out,new float[][]{{-w,0,-d},{-w,h,-d},{w,h,-d},{w,0,-d}},0,0,-1,light,overlay);
        face(pose,out,new float[][]{{w,0,d},{w,h,d},{-w,h,d},{-w,0,d}},0,0,1,light,overlay);
        face(pose,out,new float[][]{{-w,0,d},{-w,h,d},{-w,h,-d},{-w,0,-d}},-1,0,0,light,overlay);
        face(pose,out,new float[][]{{w,0,-d},{w,h,-d},{w,h,d},{w,0,d}},1,0,0,light,overlay);
        face(pose,out,new float[][]{{-w,0,d},{-w,0,-d},{w,0,-d},{w,0,d}},0,-1,0,light,overlay);
    }
    private static void face(PoseStack.Pose pose,VertexConsumer out,float[][] v,float x,float y,float z,int light,int overlay){for(int i=0;i<4;i++)out.addVertex(pose.pose(),v[i][0],v[i][1],v[i][2]).setColor(-1).setUv(i>1?1:0,i==0||i==3?1:0).setLight(light).setOverlay(overlay).setNormal(pose,x,y,z);}
}
