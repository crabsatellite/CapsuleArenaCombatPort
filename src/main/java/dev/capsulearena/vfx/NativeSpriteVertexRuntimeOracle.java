package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.test.NativeSpriteVertexOracle;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Real renderer-shared adapter against current EXE vertex output, with explicit owner/axis inputs. */
public final class NativeSpriteVertexRuntimeOracle {
    private NativeSpriteVertexRuntimeOracle(){}
    public static Result verify(Path root)throws Exception{
        verifyLiteralSpriteProducers(root);
        int samples=0,vertices=0;double maximum=0;float maximumUv=0;
        Map<String,ArenaEmitterDef> definitions=new HashMap<>();
        ArenaEffect[] effects=new ArenaEffect[3];
        for(int m=0;m<3;m++)effects[m]=new ArenaEffect(m,-1,ArenaEffectDef.builder().sourcePath("supplied-native-sprite-vertices").trailerFlag39(m).build(),Vec3.ZERO);
        for(Path path:NativeSpriteVertexOracle.fixtures(root))try(var reader=NativeSpriteVertexOracle.reader(path)){
            for(String line;(line=reader.readLine())!=null;)if(line.startsWith("sprite,")){
                String[] r=line.split(",");var input=NativeSpriteVertexOracle.input(r);int mode=input.effectMode();float[] w=input.world(),v=input.view();
                var effect=effects[mode];effect.clearSourceWorldTransformSnapshot();effect.setPosition(new Vec3(w[12]/40.,w[13]/40.,-w[14]/40.));
                effect.setWorldBasis(new Vec3(w[0],w[1],-w[2]),new Vec3(w[4],w[5],-w[6]),new Vec3(w[8],w[9],-w[10]));effect.setScale(1f/40);effect.tick(0);
                String key=r[1]+":"+r[3]+":"+r[7]+":"+r[8];
                ArenaEmitterDef def=definitions.computeIfAbsent(key,k->{
                    var b=ArenaEmitterDef.builder().coordinateSystem(ArenaEmitterDef.CoordinateSystem.fromInt(input.coordinate())).facingDirection(input.facing()).spinParticles(input.spin())
                            .textureUSubdivisions(input.uDivisions()).textureVSubdivisions(input.vDivisions()).useRandomSubdivision(input.fixedFrame()!=-1)
                            .subdivisionStart(input.subdivisionStart()).subdivisionEnd(input.subdivisionEnd()).useSubdivisionScale(input.subdivisionScale()).blendBetweenSubdivisions(input.blendSubdivisions());
                    for(float time:input.subdivisionTimes())b.addSubdivisionScaleKeyframe(time);return b.build();});
                var particle=new ArenaLiveParticle();particle.alive=true;
                particle.posX=input.position().x()/40;particle.posY=input.position().y()/40;particle.posZ=input.position().z()/40*(mode==2?-1:1);
                particle.prevPosX=input.previous().x()/40;particle.prevPosY=input.previous().y()/40;particle.prevPosZ=input.previous().z()/40*(mode==2?-1:1);
                particle.velX=101f/40;particle.velY=103f/40;particle.velZ=107f/40;
                particle.sizeX=input.size().x()/40;particle.sizeY=input.size().y()/40;particle.sizeZ=input.size().z()/40;
                particle.sourceSizeX=input.size().x();particle.sourceSizeY=input.size().y();particle.sourceSizeZ=input.size().z();
                particle.sourceSpatial=new SourceParticleSpatialState(mode==2,
                        new SourceParticleVelocityDirection.Vector(input.position().x(),input.position().y(),input.position().z()),
                        new SourceParticleVelocityDirection.Vector(input.previous().x(),input.previous().y(),input.previous().z()),
                        new SourceParticleVelocityDirection.Vector(101,103,107),w);
                particle.age=input.age();particle.lifetime=input.lifetime();particle.textureFrame=Math.max(0,input.fixedFrame());
                particle.sourceSpinStartX=input.spinStartUnits();particle.sourceSpinRateX=input.spinRateUnits();
                particle.spin=(float)(SourceSpriteGeometry.spinAngle(input.spinStartUnits(),input.spinRateUnits(),input.age())*Math.PI*2/65536);
                particle.colorA=(input.argb()>>>24)/255f;particle.colorR=((input.argb()>>>16)&255)/255f;particle.colorG=((input.argb()>>>8)&255)/255f;particle.colorB=(input.argb()&255)/255f;
                Matrix3f cameraAxes=new Matrix3f().setColumn(0,new Vector3f(v[0],v[4],-v[8])).setColumn(1,new Vector3f(v[1],v[5],-v[9])).setColumn(2,new Vector3f(-v[2],-v[6],v[10]));
                Quaternionf camera=new Quaternionf().setFromNormalized(cameraAxes);
                Vec3 eye=new Vec3(-(v[12]*v[0]+v[13]*v[1]+v[14]*v[2])/40.,-(v[12]*v[4]+v[13]*v[5]+v[14]*v[6])/40.,(v[12]*v[8]+v[13]*v[9]+v[14]*v[10])/40.);
                var context=new SourceSpriteRenderAdapter.Context(eye,camera,1,input.owner(),input.customDirection());
                var actual=SourceSpriteRenderAdapter.build(effect,def,particle,context);
                for(int n=0;n<4;n++){
                    int at=10+n*6;var expected=new SourceSpriteGeometry.V(NativeSpriteVertexOracle.f(r[at]),NativeSpriteVertexOracle.f(r[at+1]),NativeSpriteVertexOracle.f(r[at+2]));
                    if(mode!=2)expected=SourceSpriteGeometry.transformPoint(expected,SourceParticleSpatialDraw.spriteMatrix(input.owner(),w));
                    Vec3 target=new Vec3(expected.x()/40.,expected.y()/40.,-expected.z()/40.);
                    double error=actual[n].position().distanceTo(target);maximum=Math.max(maximum,error);
                    float uv=Math.max(Math.abs(actual[n].u()-NativeSpriteVertexOracle.f(r[at+4])),Math.abs(actual[n].v()-NativeSpriteVertexOracle.f(r[at+5])));maximumUv=Math.max(maximumUv,uv);
                    if(!Double.isFinite(error)||error>1e-5||uv>1e-6||actual[n].argb()!=(int)Long.parseLong(r[at+3],16))
                        throw new IllegalStateException("actual sprite renderer vertex mismatch case="+String.join(":",java.util.Arrays.copyOfRange(r,1,9))+" vertex="+n+" error="+error+" uv="+uv);
                    vertices++;
                }
                samples++;
            }
        }
        return new Result(samples,vertices,maximum,maximumUv);
    }
    public record Result(int samples,int vertices,double maximumPositionErrorBlocks,float maximumUvError){}

    private static void verifyLiteralSpriteProducers(Path root)throws Exception{
        byte[] bytes=Files.readAllBytes(root.resolve(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fxrs/0020.zfx")));
        var b=java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);int e=113;
        b.put(e+0x32,(byte)1);b.put(e+0x36,(byte)0);b.put(e+0x40,(byte)0);b.putInt(e+0x42,1);
        b.putFloat(e+0x6a,10);b.putFloat(e+0x6e,0);b.putFloat(e+0xd6,0);b.putFloat(e+0xda,0);
        b.putFloat(e+0xe6,2);b.putFloat(e+0xea,2);
        float[] starts={.25f,.5f,.75f},rates={.125f,-.25f,.5f};
        for(int axis=0;axis<3;axis++){
            b.putFloat(e+0x176+axis*8,starts[axis]);b.putFloat(e+0x17a+axis*8,starts[axis]);
            b.putFloat(e+0x15e+axis*8,rates[axis]);b.putFloat(e+0x162+axis*8,rates[axis]);
            b.putFloat(e+0xb2+axis*4,axis==1?1:0);
            b.putFloat(e+0x1d6+axis*8,axis==0?7:0);b.putFloat(e+0x1da+axis*8,axis==0?7:0);
        }
        bytes[bytes.length-1]=0;
        var definition=ZfxParser.parse(new java.io.ByteArrayInputStream(bytes),"literal-spin-producer-profile");
        var effect=new ArenaEffect(0,-1,definition,Vec3.ZERO);effect.tick(.15f);var p=effect.getEmitters().getFirst().getParticles()[0];
        if(p.sourceSpinStartX!=16383.75f||p.sourceSpinStartY!=32767.5f||p.sourceSpinStartZ!=49151.25f
                ||p.sourceSpinRateX!=8191.875f||p.sourceSpinRateY!=16383.75f||p.sourceSpinRateZ!=32767.5f)
            throw new IllegalStateException("literal sprite spin source ranges/flip probabilities not consumed");
        if(Math.abs(p.posX-p.prevPosX-p.velX*p.age)>1e-5f)throw new IllegalStateException("birth previous-position carrier drift");
        float previous=p.posX;effect.tick(.05f);
        if(p.prevPosX!=previous)throw new IllegalStateException("updated previous position is not the pre-integration position");
    }
}
