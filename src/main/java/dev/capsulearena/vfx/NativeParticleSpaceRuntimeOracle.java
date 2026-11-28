package dev.capsulearena.vfx;
import net.minecraft.world.phys.Vec3;import dev.capsulearena.test.NativeParticleSpaceOracle;import dev.capsulearena.test.NativeParticleSpaceOracle.Result;import org.joml.Quaternionf;
import java.nio.file.Path;import java.util.*;
/** Actual emitter plus renderer-shared adapter replay of the native spatial grid. */
public final class NativeParticleSpaceRuntimeOracle {
    private NativeParticleSpaceRuntimeOracle(){}
    public static RuntimeResult verify(Path root)throws Exception{
        Map<String,ArenaEmitterDef> defs=new HashMap<>();int samples=0,points=0,matrixErrors=0;double maximum=0;
        for(String[] r:NativeParticleSpaceOracle.rows(root)){
            int kind=Integer.parseInt(r[1]),coord=Integer.parseInt(r[2]),mode=Integer.parseInt(r[3]),profile=Integer.parseInt(r[4]),ownerIndex=Integer.parseInt(r[5]),motionIndex=Integer.parseInt(r[6]),flags=Integer.parseInt(r[7]),timeIndex=Integer.parseInt(r[8]),direction=Integer.parseInt(r[9]);
            String key=kind+":"+coord+":"+direction;ArenaEmitterDef def=defs.computeIfAbsent(key,k->ArenaEmitterDef.builder().emitterType(ArenaEmitterDef.EmitterType.fromInt(kind)).startLocationShape(ArenaEmitterDef.LocationShape.BOX).maxParticles(1)
                    .lifetimeMin(10).lifetimeMax(10).startLocationOffset(new Vec3(3,4,5)).colorRangeE4(new float[]{.5f,.5f,-.25f,-.25f,.75f,.75f})
                    .startVelocityRange(7,7,-11,-11,13,13).acceleration(new Vec3(3,5,-7)).startSizeRange(2,2,3,3,5,5).uniformSize(false)
                    .colorMultiplierRange(new float[]{1,1,1,1,1,1}).coordinateSystem(ArenaEmitterDef.CoordinateSystem.fromInt(coord)).getVelocityDirectionFrom(ArenaEmitterDef.VelocityDirection.fromInt(direction))
                    .unknownRange240(17,17).unknown234(new Vec3(5,7,11)).velocityLossRange(new float[]{.25f,.25f,.5f,.5f,.75f,.75f}).build());
            var owner=ownerIndex==0?SourceParticleVelocityDirection.Vector.ZERO:new SourceParticleVelocityDirection.Vector(4,-2,7);
            var motion=motionIndex==0?SourceParticleVelocityDirection.Vector.ZERO:new SourceParticleVelocityDirection.Vector(.5f,-1,2);
            float[] oldWorld=NativeParticleSpaceOracle.originalWorld(profile),world=NativeParticleSpaceOracle.liveWorld(profile);
            var frame=new SourceParticleSpatialState.Frame(mode,owner,motion,new SourceParticleVelocityDirection.Vector(.25f,.5f,-.75f),oldWorld,1f/40);
            var emitter=new ArenaEmitter(def,new SourceCrtRandom(7));
            var particle=emitter.runNativeSpatialFixture(frame,new float[]{0,.0001f,.125f}[timeIndex],flags,new SourceParticleVelocityDirection.Vector(-.5f,.75f,-1.25f),.05f);
            VectorError state=error(particle.sourceSpatial,r);maximum=Math.max(maximum,state.maximum());
            float[] expectedMatrix=new float[16];for(int i=0;i<16;i++)expectedMatrix[i]=NativeParticleSpaceOracle.f(r[31+i]);
            if(kind==1){
                float[] view=SourceSpriteGeometry.identity();view[12]=7;view[13]=-11;view[14]=-13;
                var context=new SourceSpriteRenderAdapter.Context(new Vec3(-7/40.,11/40.,-13/40.),new Quaternionf(),1,new SourceSpriteGeometry.V(owner.x(),owner.y(),owner.z()),SourceSpriteGeometry.V.ZERO);
                var prepared=new SourceSpriteRenderAdapter.Prepared(mode!=2,world,view,context,new float[0],SourceSpriteGeometry.prepare(coord,mode,world,view,context.ownerPosition()));
                var quad=SourceSpriteRenderAdapter.build(def,particle,prepared);
                for(int n=0;n<4;n++){int at=47+n*6;var nativePoint=SourceSpriteGeometry.transformPoint(new SourceSpriteGeometry.V(NativeParticleSpaceOracle.f(r[at]),NativeParticleSpaceOracle.f(r[at+1]),NativeParticleSpaceOracle.f(r[at+2])),expectedMatrix);
                    Vec3 target=new Vec3(nativePoint.x()/40.,nativePoint.y()/40.,-nativePoint.z()/40.);double e=quad[n].position().distanceTo(target);maximum=Math.max(maximum,e*40);if(e>2e-5)throw new IllegalStateException("actual Sprite adapter particle-space mismatch case="+String.join(":",Arrays.copyOfRange(r,1,10))+" vertex="+n+" error="+e);points++;}
            }else{
                var effect=new ArenaEffect(samples,-1,ArenaEffectDef.builder().trailerFlag39(mode).build(),Vec3.ZERO);effect.setScale(1f/40);effect.setPosition(new Vec3(world[12]/40.,world[13]/40.,-world[14]/40.));
                effect.setWorldBasis(new Vec3(world[0],world[1],-world[2]),new Vec3(world[4],world[5],-world[6]),new Vec3(world[8],world[9],-world[10]));
                effect.tick(0); // This fixture supplies an already-composed world, then commits it.
                var prepared=SourceMeshParticleRenderAdapter.prepare(effect,effect.getInterpolatedPosition(1),def,particle);
                for(float[] p:new float[][]{{0,0,0},{1,0,0},{0,1,0},{0,0,1}}){var actual=SourceMeshParticleRenderAdapter.transform(prepared,p[0],p[1],p[2]);var nativePoint=SourceSpriteGeometry.transformPoint(new SourceSpriteGeometry.V(p[0],p[1],p[2]),expectedMatrix);Vec3 target=new Vec3(nativePoint.x()/40.,nativePoint.y()/40.,-nativePoint.z()/40.);double e=actual.distanceTo(target);maximum=Math.max(maximum,e*40);if(e>2e-5)throw new IllegalStateException("actual mesh adapter particle-space mismatch");points++;}
            }
            samples++;
        }
        if(samples!=27648||points!=110592||maximum>2e-4)throw new IllegalStateException("runtime particle-space grid mismatch samples="+samples+" points="+points+" max="+maximum);
        return new RuntimeResult(samples,points,maximum,matrixErrors);
    }
    private static VectorError error(SourceParticleSpatialState state,String[] r){float max=0;SourceParticleVelocityDirection.Vector[] values={state.position,state.previous,state.velocity};int[] at={22,25,28};for(int n=0;n<3;n++)max=Math.max(max,Math.max(Math.abs(values[n].x()-NativeParticleSpaceOracle.f(r[at[n]])),Math.max(Math.abs(values[n].y()-NativeParticleSpaceOracle.f(r[at[n]+1])),Math.abs(values[n].z()-NativeParticleSpaceOracle.f(r[at[n]+2])))));if(max>2e-4)throw new IllegalStateException("actual emitter particle-space mismatch error="+max);return new VectorError(max);}
    private record VectorError(float maximum){}
    public record RuntimeResult(int samples,int points,double maximumRawOrBlockScaledError,int matrixErrors){}
}
