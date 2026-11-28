package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.test.NativeMeshMatrixOracle;
import dev.capsulearena.test.NativeSpriteVertexOracle;
import java.nio.file.Path;

/** Actual mesh renderer-shared vertex adapter; input producer boundary is explicit. */
public final class NativeMeshMatrixRuntimeOracle {
    private NativeMeshMatrixRuntimeOracle() {}
    public static Result verify(Path root)throws Exception{
        verifyLiteralMeshProducer(root);
        int matrices=0,points=0;double maximum=0;
        var effects=new ArenaEffect[4];
        for(int i=0;i<4;i++)effects[i]=new ArenaEffect(i,-1,ArenaEffectDef.builder().trailerFlag39(i<3?i:2).build(),Vec3.ZERO);
        for(Path path:NativeMeshMatrixOracle.fixtures(root))try(var reader=NativeSpriteVertexOracle.reader(path)){
            for(String line;(line=reader.readLine())!=null;)if(line.startsWith("mesh,")){
                String[] r=line.split(",");var in=NativeMeshMatrixOracle.input(r);if(!in.alive())continue;
                var e=effects[in.mode()];float[] w=in.world();e.clearSourceWorldTransformSnapshot();
                e.setPosition(new Vec3(w[12]/40.,w[13]/40.,-w[14]/40.));e.setWorldBasis(new Vec3(w[0],w[1],-w[2]),new Vec3(w[4],w[5],-w[6]),new Vec3(w[8],w[9],-w[10]));e.setScale(1f/40);e.tick(0);
                var d=ArenaEmitterDef.builder().emitterType(ArenaEmitterDef.EmitterType.MESH).spinParticles(in.spin()).build();
                var p=new ArenaLiveParticle();p.alive=true;p.age=in.age();p.posX=in.position()[0]/40;p.posY=in.position()[1]/40;p.posZ=in.position()[2]/40*(in.mode()<2?1:-1);
                p.sizeX=in.size()[0]/40;p.sizeY=in.size()[1]/40;p.sizeZ=in.size()[2]/40;
                p.sourceSizeX=in.size()[0];p.sourceSizeY=in.size()[1];p.sourceSizeZ=in.size()[2];
                p.sourceSpatial=new SourceParticleSpatialState(in.mode()>=2,
                        new SourceParticleVelocityDirection.Vector(in.position()[0],in.position()[1],in.position()[2]),
                        new SourceParticleVelocityDirection.Vector(in.position()[0],in.position()[1],in.position()[2]),SourceParticleVelocityDirection.Vector.ZERO,in.world());
                p.sourceSpinStartX=in.starts()[0];p.sourceSpinStartY=in.starts()[1];p.sourceSpinStartZ=in.starts()[2];
                p.sourceSpinRateX=in.rates()[0];p.sourceSpinRateY=in.rates()[1];p.sourceSpinRateZ=in.rates()[2];
                // Legacy fields are decoys, never authoritative matrix inputs.
                p.rotationX=101;p.rotationY=103;p.rotationZ=107;
                var prepared=SourceMeshParticleRenderAdapter.prepare(e,e.getInterpolatedPosition(1),d,p);var expected=NativeMeshMatrixOracle.expected(r);
                float[][] probes={{0,0,0},{1,0,0},{0,1,0},{0,0,1},{.2f,-.4f,.7f}};
                for(float[] point:probes){
                    var source=SourceSpriteGeometry.transformPoint(new SourceSpriteGeometry.V(point[0],point[1],point[2]),expected);
                    var target=new Vec3(source.x()/40.,source.y()/40.,-source.z()/40.);
                    var actual=SourceMeshParticleRenderAdapter.transform(prepared,point[0],point[1],point[2]);double error=actual.distanceTo(target);maximum=Math.max(maximum,error);
                    if(!Double.isFinite(error)||error>2e-5)throw new IllegalStateException("actual mesh renderer vertex mismatch case="+String.join(":",java.util.Arrays.copyOfRange(r,1,8))+" point="+java.util.Arrays.toString(point)+" error="+error);
                    points++;
                }
                matrices++;
            }
        }
        if(matrices!=19200||points!=96000)throw new IllegalStateException("incomplete runtime mesh grid");return new Result(matrices,points,maximum);
    }
    public record Result(int matrices,int points,double maximumErrorBlocks){}
    private static void verifyLiteralMeshProducer(Path root)throws Exception{
        byte[] bytes=java.nio.file.Files.readAllBytes(root.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs/0559.zfx")));
        var b=java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);int e=113;
        b.put(e+0x32,(byte)1);b.put(e+0x36,(byte)0);b.put(e+0x40,(byte)0);b.putInt(e+0x42,1);
        b.putFloat(e+0x6a,10);b.putFloat(e+0x6e,0);b.putFloat(e+0xd6,0);b.putFloat(e+0xda,0);b.putFloat(e+0xde,0);b.putFloat(e+0xe2,0);
        b.putFloat(e+0xe6,2);b.putFloat(e+0xea,2);
        float[] starts={.25f,.5f,.75f},rates={.125f,-.25f,.5f};
        for(int axis=0;axis<3;axis++){
            b.putFloat(e+0x176+axis*8,starts[axis]);b.putFloat(e+0x17a+axis*8,starts[axis]);
            b.putFloat(e+0x15e+axis*8,rates[axis]);b.putFloat(e+0x162+axis*8,rates[axis]);
            b.putFloat(e+0xb2+axis*4,axis==1?1:0);
            b.putFloat(e+0x1a6+axis*8,2);b.putFloat(e+0x1aa+axis*8,2);
        }
        bytes[bytes.length-1]=0;
        var definition=ZfxParser.parse(new java.io.ByteArrayInputStream(bytes),"literal-mesh-producer-profile");
        var effect=new ArenaEffect(0,-1,definition,Vec3.ZERO);effect.setScale(1f/40);effect.tick(.15f);
        var p=effect.getEmitters().getFirst().getParticles()[0];
        if(!p.alive||effect.getEmitters().getFirst().def.emitterType!=ArenaEmitterDef.EmitterType.MESH
                ||p.sourceSpinStartX!=16383.75f||p.sourceSpinStartY!=32767.5f||p.sourceSpinStartZ!=49151.25f
                ||p.sourceSpinRateX!=8191.875f||p.sourceSpinRateY!=16383.75f||p.sourceSpinRateZ!=32767.5f)
            throw new IllegalStateException("literal mesh spin producer/axis sign probability drift");
        if(Math.abs(p.sizeX-p.sourceSizeX/40)>1e-6f||p.sourceSpawnSizeX!=2)throw new IllegalStateException("mesh dimensionless size carrier drift");
        effect.tick(.05f);
        if(Math.abs(p.sizeX-p.sourceSizeX/40)>1e-6f)throw new IllegalStateException("mesh size keyframe carrier drift");
    }
}
