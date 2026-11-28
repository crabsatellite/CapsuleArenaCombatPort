package dev.capsulearena.vfx;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Actual renderer world-vertex adapter for the source-native sprite consumer. */
public final class SourceSpriteRenderAdapter {
    private SourceSpriteRenderAdapter() {}
    public record Vertex(Vec3 position,float u,float v,int argb) {}
    public record Context(Vec3 cameraPosition,Quaternionf cameraRotation,float partialTick,
                          SourceSpriteGeometry.V ownerPosition,SourceSpriteGeometry.V customDirection) {}
    public static Context context(ArenaEffect effect,ArenaEmitterDef def,Vec3 cameraPosition,Quaternionf rotation,float partialTick) {
        var sourceOwner=effect.sourceParticleFrame().owner();
        SourceSpriteGeometry.V owner=new SourceSpriteGeometry.V(sourceOwner.x(),sourceOwner.y(),sourceOwner.z());
        var axis=SourceSpriteGeometry.normalize(new SourceSpriteGeometry.V((float)def.unknown284.x,(float)def.unknown284.y,(float)def.unknown284.z),1e-8);
        return new Context(cameraPosition,rotation,partialTick,owner,axis);
    }
    public record Prepared(boolean local,float[] world,float[] view,Context context,float[] subdivisionTimes,SourceSpriteGeometry.Basis basis){}
    public static Prepared prepare(ArenaEffect effect,ArenaEmitterDef def,Context context) {
        boolean local=effect.usesEffectTransformForSpriteRender();
        float[] world=effect.sourceParticleFrame().world();
        float[] view=sourceView(context.cameraPosition(),context.cameraRotation());
        float[] times=new float[def.subdivisionScaleKeyframes.size()];
        for(int i=0;i<times.length;i++)times[i]=def.subdivisionScaleKeyframes.get(i);
        return new Prepared(local,world,view,context,times,SourceSpriteGeometry.prepare(def.coordinateSystem.value,local?0:2,world,view,context.ownerPosition()));
    }
    public static Vertex[] build(ArenaEffect effect,ArenaEmitterDef def,ArenaLiveParticle p,Context context) {
        return build(def,p,prepare(effect,def,context));
    }
    public static Vertex[] build(ArenaEmitterDef def,ArenaLiveParticle p,Prepared frame) {
        if(p.sourceSpatial==null)throw new IllegalStateException("renderable source sprite lacks native spatial carriers");
        boolean local=frame.local();
        var input=new SourceSpriteGeometry.Input(def.coordinateSystem.value,local?0:2,def.facingDirection.value,frame.world(),frame.view(),
                vector(p.sourceSpatial.position),vector(p.sourceSpatial.previous),
                new SourceSpriteGeometry.V(p.sourceSizeX,p.sourceSizeY,p.sourceSizeZ),frame.context().ownerPosition(),frame.context().customDirection(),
                def.spinParticles,p.sourceSpinRateX,p.sourceSpinStartX,p.age,p.lifetime,
                def.useRandomSubdivision?p.textureFrame:-1,def.textureUSubdivisions,def.textureVSubdivisions,
                def.subdivisionStart,def.subdivisionEnd,def.useSubdivisionScale,frame.subdivisionTimes(),def.blendBetweenSubdivisions,packColour(p));
        var nativeVertices=SourceSpriteGeometry.build(input,frame.basis()).vertices();
        Vertex[] result=new Vertex[4];
        float[] draw=local?SourceParticleSpatialDraw.spriteMatrix(frame.context().ownerPosition(),frame.world()):SourceSpriteGeometry.identity();
        for(int i=0;i<4;i++){var v=nativeVertices[i];var position=SourceSpriteGeometry.transformPoint(v.position(),draw);
            result[i]=new Vertex(new Vec3(position.x()/40.,position.y()/40.,-position.z()/40.),v.u(),v.v(),v.argb());}
        return result;
    }
    private static SourceSpriteGeometry.V vector(SourceParticleVelocityDirection.Vector p){return new SourceSpriteGeometry.V(p.x(),p.y(),p.z());}
    /** Native view columns: right/up/forward; MC quaternion's +Z faces back toward the camera. */
    public static float[] sourceView(Vec3 position,Quaternionf rotation) {
        Vector3f right=new Vector3f(1,0,0).rotate(rotation),up=new Vector3f(0,1,0).rotate(rotation),back=new Vector3f(0,0,1).rotate(rotation);
        float[] m=SourceSpriteGeometry.identity();
        m[0]=right.x;m[4]=right.y;m[8]=-right.z;
        m[1]=up.x;m[5]=up.y;m[9]=-up.z;
        m[2]=-back.x;m[6]=-back.y;m[10]=back.z;
        float units=dev.capsulearena.combat.ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
        for(int i=0;i<3;i++)m[12+i]=(float)(-position.x*units*m[i]-position.y*units*m[4+i]+position.z*units*m[8+i]);
        return m;
    }
    public static int packColour(ArenaLiveParticle p) {
        return SourceEffectOpacityState.pack(p.colorR,p.colorG,p.colorB,p.colorA);
    }
}
