package dev.capsulearena.client.render;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.client.ArenaTextureManager;
import dev.capsulearena.combat.SourceProjectileVisualPlan;
import dev.capsulearena.combat.SourceRangedTracePlan;
import dev.capsulearena.entity.ArenaProjectileEntity;
import org.joml.Matrix4f;
import java.util.*;

/** 40B5F0/651C40/6444AF type6 scene ownership, independent of its delivery carrier.
 * Square/lift/alpha come from the source; flat voxel projection remains an
 * adapter, not native height-field tessellation or deferred MSG2 admission. */
public final class SourceTerrainDecalRuntime {
    public record Decal(UUID producer,int producerId,int ownerId,long born,
                        Vec3 center,float halfExtent,SourceProjectileVisualPlan plan) {}
    public record Draw(Decal decal,float age,float alpha,boolean submitted) {}
    private static final Map<UUID,Decal> DECALS=new LinkedHashMap<>();
    private static final Set<UUID> ADMITTED=new HashSet<>();
    private static List<Draw> draws=List.of();
    private static Object world;
    private SourceTerrainDecalRuntime() {}
    public static void tick(){
        var level=Minecraft.getInstance().level;
        if(world!=level){clear();world=level;}
        if(level!=null)DECALS.values().removeIf(d->level.getGameTime()-d.born()>=d.plan().minecraftDecalRetentionTicks());
    }
    public static void observe(ArenaProjectileEntity p){
        if(!p.level().isClientSide||p.isMovingDelivery()||!p.hasSourceRayTerrainContact()
                ||p.getClientTerrainDecalBirthTick()<0||ADMITTED.contains(p.getUUID()))return;
        if(!SourceProjectileVisualPlan.passesSourceEffectLevelGate(p.wasSourceMovingConstructor(),SourceRangedTracePlan.CURRENT_EFFECT_LEVEL))return;
        var plan=SourceProjectileVisualPlan.compile(p.getTrailTexturePath(),p.getProjectileTexturePath(),
                p.getProjectileVisualScaleRaw(),p.getProjectileVisualLifetimeMsRaw(),p.getProjectileVisualFlag42Raw(),p.getProjectileVisualFlag43Raw());
        if(plan.decalTexturePath().isBlank()||plan.minecraftDecalRetentionTicks()<=0)return;
        // Continuing rays preserve a relative immutable endpoint, rather than
        // the legacy float world END_X/Y/Z (which loses large-world precision).
        var endpoint=p.isContinuingRayImpact()?p.getSourceTraceEnd():p.getBeamEnd();
        var center=p.projectSourceDecalOntoTerrain(endpoint);if(center==null)return;
        if(p.isContinuingRayImpact()){
            var mc=Minecraft.getInstance();var creator=p.getOwner();
            double distanceRaw=endpoint.distanceTo(mc.gameRenderer.getMainCamera().getPosition())
                    *dev.capsulearena.combat.ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
            // MC solid-voxel and downward collision are declared adapters for
            // native query(3)/4090D0, not proof of native wall classification.
            boolean local=mc.player!=null&&mc.player.getVehicle()==creator;
            if(!plan.admitsFunnelTerrainDecal(true,SourceRangedTracePlan.CURRENT_EFFECT_LEVEL,distanceRaw,local,true))return;
        }
        long born=p.level().getGameTime()-(p.tickCount-p.getClientTerrainDecalBirthTick());
        var decal=new Decal(p.getUUID(),p.getId(),p.getOwner()==null?-1:p.getOwner().getId(),born,
                center,plan.minecraftDecalHalfExtent(p.getBeamWidth()),plan);
        DECALS.put(p.getUUID(),decal);
        ADMITTED.add(p.getUUID());
        if(Boolean.getBoolean("capsulearena.tests.enabled"))dev.capsulearena.test.ArenaActorPacketClientTrace.createdDecal(p,decal);
    }
    /** Leaving a producer does not remove its independently registered decal. */
    public static void forgetProducer(UUID producer){ADMITTED.remove(producer);}
    public static List<Decal> active(){return List.copyOf(DECALS.values());}
    public static List<Draw> lastDraws(){return draws;}
    public static void clearOwned(Collection<Integer> ids){
        var removed=new HashSet<UUID>();
        DECALS.values().removeIf(d->{boolean owned=ids.contains(d.producerId())||ids.contains(d.ownerId());if(owned)removed.add(d.producer());return owned;});
        ADMITTED.removeAll(removed);
        draws=draws.stream().filter(d->!ids.contains(d.decal().producerId())&&!ids.contains(d.decal().ownerId())).toList();
    }
    public static void clear(){DECALS.clear();ADMITTED.clear();draws=List.of();}
    public static void render(MultiBufferSource.BufferSource buffers,Camera camera,float partial){
        var level=Minecraft.getInstance().level;if(level==null)return;
        var observations=new ArrayList<Draw>();
        Matrix4f matrix=new Matrix4f().translation((float)-camera.getPosition().x,(float)-camera.getPosition().y,(float)-camera.getPosition().z);
        for(var d:DECALS.values()){
            float age=(float)(level.getGameTime()-d.born())+partial;
            float alpha=d.plan().sourceAlphaAtMinecraftAgeTicks(age);
            var texture=TextureResolver.resolve(d.plan().decalTexturePath());
            boolean submitted=alpha>0&&texture!=null&&ArenaTextureManager.ensureRegisteredIfAvailable(texture);
            if(submitted){
                var v=buffers.getBuffer(ArenaRenderTypes.terrainDecal(texture));var p=d.center();float h=d.halfExtent();
                vertex(v,matrix,p.x+h,p.y,p.z+h,1,1,alpha);vertex(v,matrix,p.x+h,p.y,p.z-h,1,0,alpha);
                vertex(v,matrix,p.x-h,p.y,p.z-h,0,0,alpha);vertex(v,matrix,p.x-h,p.y,p.z+h,0,1,alpha);
            }
            if(Boolean.getBoolean("capsulearena.tests.enabled"))observations.add(new Draw(d,age,alpha,submitted));
        }
        draws=List.copyOf(observations);
    }
    private static void vertex(com.mojang.blaze3d.vertex.VertexConsumer v,Matrix4f m,double x,double y,double z,float u,float w,float a){
        v.addVertex(m,(float)x,(float)y,(float)z).setColor(1f,1f,1f,a).setUv(u,w)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(0,1,0);
    }
}
