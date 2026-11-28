package dev.capsulearena.client.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.SourceStealthRuntime;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.SourceLeaderMarkerPlan;
import dev.capsulearena.hud.SourceLeaderMarkerPlan.Point;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.*;
import java.util.*;

/** Native two-atlas world displays. No world particles, font or fixed GUI pixels.
 * Stateless per frame: clearing mark/removing entity cannot leak a queued draw. */
public final class ArenaLeaderMarkerRenderer {
    public record Draw(int entityId,SourceLeaderMarkerPlan.Quad quad) {}
    public interface FrameObserver {void beforeDraw(Matrix4f modelView,Matrix4f projection,List<Draw> draws);void afterDraw();}
    private static FrameObserver observer;
    private static List<Draw> lastDraws=List.of();
    private static long completedPasses;
    // Immutable asset dimensions only; weak keys cannot retain reloaded models.
    private static final Map<BakedArenaModel,Point> BOUNDS=new WeakHashMap<>();
    private ArenaLeaderMarkerRenderer(){}
    public static void setFrameObserver(FrameObserver value){observer=value;}
    public static List<Draw> lastDraws(){return lastDraws;}
    public static long completedPasses(){return completedPasses;}
    public static void clear(){lastDraws=List.of();}
    private static Point point(net.minecraft.world.phys.Vec3 p){return new Point(p.x,p.y,p.z);}
    private static Point point(Vector3f p){return new Point(p.x,p.y,p.z);}
    private static Point bounds(BakedArenaModel model){
        return BOUNDS.computeIfAbsent(model,m->{
            double[] lo={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY},hi={Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY};
            for(var bone:m.getMeshBones())for(var group:bone.meshGroups)for(int i=0;i<group.positions.length;i+=3){
                var t=bone.restWorldTM;double x=group.positions[i],y=group.positions[i+1],z=group.positions[i+2];
                for(int a=0;a<3;a++){double v=x*t[a]+y*t[4+a]+z*t[8+a]+t[12+a];lo[a]=Math.min(lo[a],v);hi[a]=Math.max(hi[a],v);}
            }
            if(!Double.isFinite(lo[0]))throw new IllegalStateException("native Leader bounds unavailable");
            return new Point(hi[0]-lo[0],hi[1]-lo[1],hi[2]-lo[2]);
        });
    }
    public static void render(RenderLevelStageEvent event){
        var mc=Minecraft.getInstance();if(mc.level==null){clear();return;}
        float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);var camera=event.getCamera();
        Point cam=point(camera.getPosition()),right=point(new Vector3f(1,0,0).rotate(camera.rotation())),up=point(new Vector3f(0,1,0).rotate(camera.rotation())),forward=point(camera.getLookVector());
        List<Draw> draws=new ArrayList<>();
        for(var e:mc.level.entitiesForRendering())if(e instanceof UnitEntity g && g.isSourceLeader() && g.isAlive() && !g.isSourceRespawning()){
            var def=g.getUnitDefinition();if(def==null || def.getSourceMovementProfile()==null)continue;
            var model=ArenaModelManager.getModel(def.getModelLocation());if(model==null)continue;
            var local=mc.player==null?null:mc.player.getVehicle();
            boolean friendly=local==g || local instanceof UnitEntity && g.isAlliedTo(local);
            var stealth=g.getSourceStealthState();var p=stealth.producer();
            boolean item=p==SourceStealthRuntime.Producer.ITEM_FEATURE_19 || p==SourceStealthRuntime.Producer.ITEM_FEATURE_21;
            boolean custom=p==SourceStealthRuntime.Producer.CUSTOM_FEATURE_18 || p==SourceStealthRuntime.Producer.FEATURE_35_AND_CUSTOM_18;
            boolean feature35=p==SourceStealthRuntime.Producer.FEATURE_35_UNIT_SKILL || p==SourceStealthRuntime.Producer.FEATURE_35_AND_CUSTOM_18;
            var delta=g.getPosition(partial).subtract(camera.getPosition());var look=camera.getLookVector();
            float depthRaw=dev.capsulearena.combat.SourceModelDistanceOpacityRuntime.projectedDepthRaw(delta.x,delta.y,delta.z,look.x,look.y,look.z);
            float ec=dev.capsulearena.combat.SourceModelDistanceOpacityRuntime.queueEquivalentFactor(dev.capsulearena.combat.SourceModelDistanceOpacityRuntime.evaluate(depthRaw,0,true,false,null).factorEC());
            float stealthAlpha=UnitMeshRenderer.lastRenderedStealthAlpha(g.getId());
            if(!Float.isFinite(stealthAlpha))stealthAlpha=dev.capsulearena.combat.SourceStealthVisualRuntime.targetAlpha(stealth,friendly?dev.capsulearena.combat.SourceStealthVisualRuntime.Audience.OWNER_OR_ALLY:dev.capsulearena.combat.SourceStealthVisualRuntime.Audience.ENEMY);
            var state=new SourceLeaderMarkerPlan.State(true,g.getCurrentSourceUnitStatus().getSourceRaw(),friendly,!(local instanceof UnitEntity),item,custom,feature35,
                    stealthAlpha,g.getSyncedAttackFsmState()!=dev.capsulearena.combat.AttackState.IDLE,false,ec);
            float nativeC88=def.getSourceMovementProfile().unitScaleRaw25B()*g.getSourceCombatItemModelScale()*g.getSourceSpeedMultiplier();
            Point origin=point(g.getPosition(partial)).add(cam.mul(-1));
            for(var q:SourceLeaderMarkerPlan.bundled().quads(state,origin,right,up,forward,bounds(model),nativeC88))draws.add(new Draw(g.getId(),q));
        }
        lastDraws=List.copyOf(draws);
        Matrix4f modelView=new Matrix4f(event.getModelViewMatrix()),projection=new Matrix4f(event.getProjectionMatrix());
        if(observer!=null)observer.beforeDraw(modelView,projection,lastDraws);
        if(!draws.isEmpty())draw(modelView,draws);
        completedPasses++;if(observer!=null)observer.afterDraw();
    }
    private static void draw(Matrix4f modelView,List<Draw> draws){
        if(ArenaShaders.sourceUiShader()==null)throw new IllegalStateException("Leader display shader unavailable");
        boolean blend=GL11.glIsEnabled(GL11.GL_BLEND),depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST),cull=GL11.glIsEnabled(GL11.GL_CULL_FACE),write=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int src=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),dst=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),srcA=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),dstA=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),eq=GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB),eqA=GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
        var shader=RenderSystem.getShader();int texture=RenderSystem.getShaderTexture(0);float[] color=RenderSystem.getShaderColor().clone();
        var displayShader=ArenaShaders.sourceUiShader();float oldAlphaRef=Objects.requireNonNull(displayShader.getUniform("AlphaRef")).getFloatBuffer().get(0);
        int program=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);RenderSystem.activeTexture(GL13.GL_TEXTURE0);int bound=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try{
            RenderSystem.enableDepthTest();RenderSystem.depthMask(false);RenderSystem.disableCull();RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD,GL14.GL_FUNC_ADD);
            RenderSystem.setShaderColor(1,1,1,1);displayShader.safeGetUniform("AlphaRef").set(8/255f);
            RenderSystem.setShader(()->dev.capsulearena.client.compat.ShaderPackCompat.world(ArenaShaders.sourceUiShader(),DefaultVertexFormat.POSITION_TEX_COLOR));
            for(var d:draws){
                var q=d.quad();var resource=ResourceLocation.parse(q.texture());var tex=Minecraft.getInstance().getTextureManager().getTexture(resource);tex.bind();
                int min=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER),mag=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER);
                try{
                    // Explicit MC point-sampler bridge; native texture sampler OPEN.
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_NEAREST);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);
                    RenderSystem.setShaderTexture(0,resource);var b=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX_COLOR);
                    // World pass already has the camera ModelViewMat in shader
                    // state. Applying event's matrix here would rotate twice.
                    for(int i=0;i<4;i++){Point p=q.corners().get(i);b.addVertex((float)p.x(),(float)p.y(),(float)p.z()).setUv(i<2?q.u0():q.u1(),i==0 || i==3?q.v0():q.v1()).setColor(q.argb());}
                    BufferUploader.drawWithShader(b.buildOrThrow());
                }finally{tex.bind();GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,min);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,mag);}
            }
        }finally{
            displayShader.safeGetUniform("AlphaRef").set(oldAlphaRef);
            RenderSystem.setShader(()->shader);RenderSystem.setShaderTexture(0,texture);RenderSystem.setShaderColor(color[0],color[1],color[2],color[3]);RenderSystem.blendFuncSeparate(src,dst,srcA,dstA);GL20.glBlendEquationSeparate(eq,eqA);
            if(blend)RenderSystem.enableBlend();else RenderSystem.disableBlend();if(depth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();RenderSystem.depthMask(write);if(cull)RenderSystem.enableCull();else RenderSystem.disableCull();RenderSystem.bindTexture(bound);RenderSystem.activeTexture(active);
            GL20.glUseProgram(program);
        }
    }
}
