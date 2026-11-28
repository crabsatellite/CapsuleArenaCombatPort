package dev.capsulearena.vfx;
import net.minecraft.world.phys.Vec3;

/** Actual renderer path: native T*S*R with a single source-to-block conversion. */
public final class SourceMeshParticleRenderAdapter {
    private SourceMeshParticleRenderAdapter() {}
    public record Prepared(float[] matrix) {}
    public static float[] rotation(ArenaEmitterDef def,ArenaLiveParticle p) {
        return SourceMeshParticleTransform.rotation(def.spinParticles,
                new float[]{p.sourceSpinStartX,p.sourceSpinStartY,p.sourceSpinStartZ},
                new float[]{p.sourceSpinRateX,p.sourceSpinRateY,p.sourceSpinRateZ},p.age);
    }
    public static Prepared prepare(ArenaEffect effect,Vec3 origin,ArenaEmitterDef def,ArenaLiveParticle p) {
        if(p.sourceSpatial==null)throw new IllegalStateException("renderable source mesh lacks native spatial carriers");
        boolean local=effect.usesEffectTransformForSpriteRender();
        float[] m=SourceMeshParticleTransform.matrix(def.spinParticles,
                new float[]{p.sourceSpinStartX,p.sourceSpinStartY,p.sourceSpinStartZ},new float[]{p.sourceSpinRateX,p.sourceSpinRateY,p.sourceSpinRateZ},p.age,
                new float[]{p.sourceSpatial.position.x(),p.sourceSpatial.position.y(),p.sourceSpatial.position.z()},new float[]{p.sourceSizeX,p.sourceSizeY,p.sourceSizeZ},local?effect.sourceParticleFrame().world():null);
        return new Prepared(m);
    }
    public static Vec3 transform(Prepared prepared,float x,float y,float z) {
        var v=SourceSpriteGeometry.transformPoint(new SourceSpriteGeometry.V(x,y,z),prepared.matrix());return new Vec3(v.x()/40.,v.y()/40.,-v.z()/40.);
    }
}
