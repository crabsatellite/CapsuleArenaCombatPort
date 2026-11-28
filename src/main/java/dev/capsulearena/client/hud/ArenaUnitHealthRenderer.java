package dev.capsulearena.client.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.*;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.SourceUnitHealthDisplay;
import dev.capsulearena.hud.SourceUnitHealthDisplay.Point;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** All deployed units use their actual HP and source atlas in the world pass.
 * No per-entity cached UI ownership, Minecraft font, particles or HP copy. */
public final class ArenaUnitHealthRenderer {
    public record Draw(int entityId, String unitId, float hp, float maxHp,
                       float modelOriginDepth, float sourceDepth,
                       SourceUnitHealthDisplay.Quad quad) {}
    public interface Observer {
        void beforeDraw(Matrix4f modelView, Matrix4f projection, List<Draw> draws);
        void afterDraw();
    }
    private static ResourceLocation healthTexture;
    private static Observer observer;

    private static ResourceLocation healthTexture() {
        if (healthTexture == null) healthTexture = ResourceLocation.parse(SourceUnitHealthDisplay.texture());
        return healthTexture;
    }
    private static List<Draw> lastDraws=List.of();
    private static long passes;
    private ArenaUnitHealthRenderer() {}
    public static void setObserver(Observer value) { observer=value; }
    public static List<Draw> lastDraws() { return lastDraws; }
    public static long completedPasses() { return passes; }
    public static void clear() { lastDraws=List.of(); observer=null; }
    private static Point point(net.minecraft.world.phys.Vec3 p) { return new Point(p.x,p.y,p.z); }
    private static Point point(Vector3f p) { return new Point(p.x,p.y,p.z); }

    public static void render(RenderLevelStageEvent event) {
        var mc=Minecraft.getInstance();
        if (mc.level==null) { clear(); return; }
        var camera=event.getCamera();
        float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var right=point(new Vector3f(1,0,0).rotate(camera.rotation()));
        var up=point(new Vector3f(0,1,0).rotate(camera.rotation()));
        var forward=point(camera.getLookVector());
        float fov=(float)(2*Math.atan(1.0/event.getProjectionMatrix().m11()));
        // The original draws these in its one perspective camera pass. Another mod's pass (or a
        // window not sized yet) can hand this stage a projection without a perspective FOV; such a
        // pass draws no health display instead of stopping the game.
        if (!Float.isFinite(fov) || fov <= 0 || fov >= Math.PI) return;
        var local=mc.player==null?null:mc.player.getVehicle();
        var draws=new ArrayList<Draw>();
        for (var entity:mc.level.entitiesForRendering()) {
            if (!(entity instanceof UnitEntity g) || !g.isAlive() || g.isSourceRespawning()) continue;
            // The native pilot camera rides the mech even when Minecraft backs it
            // with THIRD_PERSON_BACK. Only the pilot's own floating bar is hidden.
            if (g == local) continue;
            var definition=g.getUnitDefinition();
            var resource=UnitMeshRenderer.lastRenderedModel(g.getId());
            if (definition==null || definition.getSourceMovementProfile()==null || resource==null) continue;
            var model=ArenaModelManager.getModel(resource);
            if (model==null) continue;
            boolean friendly=local instanceof UnitEntity && g.isAlliedTo(local);
            var stealth=g.getSourceStealthState(); var producer=stealth.producer();
            boolean item=producer==SourceStealthRuntime.Producer.ITEM_FEATURE_19 || producer==SourceStealthRuntime.Producer.ITEM_FEATURE_21;
            boolean custom=producer==SourceStealthRuntime.Producer.CUSTOM_FEATURE_18 || producer==SourceStealthRuntime.Producer.FEATURE_35_AND_CUSTOM_18;
            boolean feature35=producer==SourceStealthRuntime.Producer.FEATURE_35_UNIT_SKILL || producer==SourceStealthRuntime.Producer.FEATURE_35_AND_CUSTOM_18;
            float opacity=UnitMeshRenderer.lastRenderedStealthAlpha(g.getId());
            if (!Float.isFinite(opacity)) opacity=SourceStealthVisualRuntime.targetAlpha(stealth,
                    friendly?SourceStealthVisualRuntime.Audience.OWNER_OR_ALLY:SourceStealthVisualRuntime.Audience.ENEMY);
            var state=new SourceUnitHealthDisplay.State(g.getCurrentSourceUnitStatus().getSourceRaw(),true,
                    friendly,!(local instanceof UnitEntity),item,custom,feature35,opacity,
                    g.getSyncedAttackFsmState()!=AttackState.IDLE,false);
            var delta=g.getPosition(partial).subtract(camera.getPosition()); var look=camera.getLookVector();
            float depth=SourceModelDistanceOpacityRuntime.projectedDepthRaw(delta.x,delta.y,delta.z,look.x,look.y,look.z);
            if (!Float.isFinite(depth)) continue;
            float alpha=SourceModelDistanceOpacityRuntime.queueEquivalentFactor(
                    SourceModelDistanceOpacityRuntime.evaluate(depth,0,true,false,null).factorEC());
            var common=model.getSourceCommonBounds();
            float unitScale=SourceCombatOriginRuntime.effectiveSourceUnitScaleRaw(
                    definition.getSourceMovementProfile().unitScaleRaw25B(),g.getSourceSpeedMultiplier());
            var view=new SourceUnitHealthDisplay.View(point(delta),right,up,forward,
                    new Point(common.maxX(),common.maxY(),common.maxZ()),unitScale,depth,fov,alpha);
            float frameDepth=SourceUnitHealthDisplay.frameDepth(view);
            for (var quad:SourceUnitHealthDisplay.compile(state,g.getHealth(),g.getMaxHealth(),view))
                draws.add(new Draw(g.getId(),g.getUnitId(),g.getHealth(),g.getMaxHealth(),depth,
                        frameDepth-(quad.part().equals("fill")?1:0),quad));
        }
        // C086A0 queue uses F0; the fill producer explicitly stores frame.F0-1.
        // Preserve far-to-near submission, not entity iteration/insertion order.
        draws.sort(Comparator.comparingDouble(Draw::sourceDepth).reversed());
        lastDraws=List.copyOf(draws);
        if (observer!=null) observer.beforeDraw(new Matrix4f(event.getModelViewMatrix()),new Matrix4f(event.getProjectionMatrix()),lastDraws);
        if (!draws.isEmpty()) draw(draws);
        passes++;
        if (observer!=null) observer.afterDraw();
    }

    private static void draw(List<Draw> draws) {
        var shader=ArenaShaders.sourceUiShader();
        if (shader==null) throw new IllegalStateException("source world UI shader unavailable");
        boolean blend=GL11.glIsEnabled(GL11.GL_BLEND),depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST),
                cull=GL11.glIsEnabled(GL11.GL_CULL_FACE),write=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int src=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),dst=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB),
                srcA=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),dstA=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA),
                eq=GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB),eqA=GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
        var oldShader=RenderSystem.getShader(); float[] color=RenderSystem.getShaderColor().clone();
        int texture=RenderSystem.getShaderTexture(0),active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE),program=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        var alphaUniform=shader.getUniform("AlphaRef");
        if(alphaUniform==null)throw new IllegalStateException("source world UI alpha uniform unavailable");
        float alphaRef=alphaUniform.getFloatBuffer().get(0);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0); int bound=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        var atlas=Minecraft.getInstance().getTextureManager().getTexture(healthTexture()); atlas.bind();
        int min=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER),mag=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER);
        try {
            RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            RenderSystem.enableDepthTest();RenderSystem.depthMask(false);RenderSystem.disableCull();
            RenderSystem.setShaderColor(1,1,1,1);RenderSystem.setShader(()->dev.capsulearena.client.compat.ShaderPackCompat.world(
                    ArenaShaders.sourceUiShader(),com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX_COLOR));
            alphaUniform.set(8/255f);RenderSystem.setShaderTexture(0,healthTexture());
            // Explicit point-sampled MC UI adapter; source sampler parity is separate.
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);
            var buffer=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_TEX_COLOR);
            for (var d:draws) {
                var q=d.quad();
                for (int i=0;i<4;i++) { var p=q.corners().get(i);
                    buffer.addVertex((float)p.x(),(float)p.y(),(float)p.z())
                            .setUv(i<2?q.u0():q.u1(),i==0||i==3?q.v0():q.v1()).setColor(q.argb());
                }
            }
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        } finally {
            atlas.bind();GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,min);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,mag);
            alphaUniform.set(alphaRef);RenderSystem.setShader(()->oldShader);RenderSystem.setShaderTexture(0,texture);
            RenderSystem.setShaderColor(color[0],color[1],color[2],color[3]);RenderSystem.blendFuncSeparate(src,dst,srcA,dstA);GL20.glBlendEquationSeparate(eq,eqA);
            if(blend)RenderSystem.enableBlend();else RenderSystem.disableBlend();if(depth)RenderSystem.enableDepthTest();else RenderSystem.disableDepthTest();
            RenderSystem.depthMask(write);if(cull)RenderSystem.enableCull();else RenderSystem.disableCull();RenderSystem.bindTexture(bound);RenderSystem.activeTexture(active);GL20.glUseProgram(program);
        }
    }
}
