package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.world.phys.Vec3;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Given clocks/multipliers/root opacity, parsed resources -> real emitter -> render bytes. */
public final class NativeParticleColourRuntimeOracle {
    private NativeParticleColourRuntimeOracle() {}
    public record Result(int rows, int authoredProfiles, int syntheticProfiles, int kernelErrors, int emitterErrors) {}
    public static Result verify(Path root) throws Exception {
        Map<String,ArenaEffectDef> sources=new HashMap<>();int authored=0;
        for(var path:DeclaredEffectSources.files(root)){
            ArenaEffectDef def;try(var input=Files.newInputStream(path)){def=ZfxParser.parse(input,path.getFileName().toString());}
            sources.put(path.getFileName().toString().replace(".zfx",""),def);authored+=def.emitters.size();
        }
        if(sources.size()!=2382||authored!=5286)throw new IllegalStateException("full colour resource domain changed");
        int rows=0,kernelErrors=0,emitterErrors=0;
        for(String cw:List.of("027f","037f")){
            String previous="";ArenaEffect effect=null;ArenaEmitter emitter=null;SourceParticleColourState kernel=null;
            try(var input=Files.newBufferedReader(root.resolve(("build/native/"+ContentIdentity.researchPrefix()+"particle-colour-")+cw+".stdout.csv"))){
                String line;
                while((line=input.readLine())!=null){
                    if(!line.startsWith("colour,"))continue;String[] r=line.split(",");if(r.length!=10)throw new IllegalStateException("colour row width");
                    int index=Integer.parseInt(r[2]);String key=r[1]+":"+index;
                    if(!key.equals(previous)){
                        var source=r[1].equals("synthetic")?synthetic(index):sources.get(r[1]).emitters.get(index);
                        effect=new ArenaEffect(-1,-1,ArenaEffectDef.builder().addEmitter(controller(source)).build(),Vec3.ZERO);
                        emitter=effect.getEmitters().getFirst();emitter.initializeSourceControllerIfNeeded();kernel=SourceParticleColourState.from(source);previous=key;
                    }
                    if(effect==null||emitter==null||kernel==null)throw new IllegalStateException("colour fixture absent");
                    float age=floating(r[6]),life=floating(r[7]),opacity=floating(r[8]);int expected=(int)Long.parseLong(r[9],16);
                    var particle=emitter.getParticles()[0];particle.reset();particle.alive=true;particle.age=age;particle.lifetime=life;
                    particle.colorScaleR=.5f;particle.colorScaleG=1.25f;particle.colorScaleB=.75f;
                    var zero=SourceParticleVelocityDirection.Vector.ZERO;
                    particle.sourceSpatial=new SourceParticleSpatialState(false,zero,zero,zero,SourceSpriteGeometry.identity());
                    emitter.setNativeLiveFixtureHighWater(1);effect.setSourceOpacity(opacity);emitter.tick(0,1,0,0,0,effect);
                    int pure=kernel.packed(age,life,.5f,1.25f,.75f,opacity);
                    int actual=SourceSpriteRenderAdapter.packColour(particle);
                    if(pure!=expected)kernelErrors++;if(actual!=expected)emitterErrors++;
                    if(!particle.alive||particle.age!=age||particle.lifetime!=life||kernelErrors+emitterErrors!=0)
                        throw new IllegalStateException("exact native ARGB differs "+key+" time="+r[4]+" opacity="+r[5]+" expected="+Integer.toHexString(expected)+" kernel="+Integer.toHexString(pure)+" emitter="+Integer.toHexString(actual));
                    rows++;
                }
            }
        }
        if(rows!=681984)throw new IllegalStateException("native colour grid incomplete "+rows);
        return new Result(rows,authored,42,kernelErrors,emitterErrors);
    }
    public static ArenaEmitterDef controller(ArenaEmitterDef source){
        var b=ArenaEmitterDef.builder().emitterType(source.emitterType).maxParticles(1).coordinateSystem(ArenaEmitterDef.CoordinateSystem.RELATIVE)
                .textureName(source.textureName).alphaTest(false).zTest(false).zWrite(false).textureUSubdivisions(1).textureVSubdivisions(1)
                .initialDelayMin(0).initialDelayMax(0).autoResetTime(0,0).lifetimeMin(10).lifetimeMax(10).initialParticlesPerSecond(0).particlesPerSecond(0)
                .drawStyle(source.drawStyle).useColorScale(source.useColorScale).colorScaleRepeats(source.colorScaleRepeats)
                .bFadeIn(source.bFadeIn).bFadeOut(source.bFadeOut).fadeInEndTime(source.fadeInEndTime).fadeOutStartTime(source.fadeOutStartTime)
                .colorA(source.colorAr,source.colorAg,source.colorAb,source.colorAa).colorB(source.colorBr,source.colorBg,source.colorBb,source.colorBa);
        for(var k:source.colorScaleKeyframes)b.addSourceColorKeyframe(k.time(),k.sourceR(),k.sourceG(),k.sourceB(),k.sourceAlpha());
        return b.build();
    }
    /** Appearance-only actual-render fixture: fixed quad/clock/multipliers, not a natural attack. */
    public static ArenaEffect renderFixture(ArenaEmitterDef source,String sourcePath,float age,float lifetime,float opacity){
        if(source.emitterType!=ArenaEmitterDef.EmitterType.SPRITE)throw new IllegalArgumentException("colour fixture requires authored sprite profile");
        var effect=new ArenaEffect(-12000,-1,ArenaEffectDef.builder().sourcePath(sourcePath).addEmitter(controller(source)).build(),Vec3.ZERO);
        effect.setScale(1);var emitter=effect.getEmitters().getFirst();emitter.initializeSourceControllerIfNeeded();
        var particle=emitter.getParticles()[0];particle.reset();particle.alive=true;particle.age=age;particle.lifetime=lifetime;
        particle.colorScaleR=.5f;particle.colorScaleG=1.25f;particle.colorScaleB=.75f;
        var zero=SourceParticleVelocityDirection.Vector.ZERO;
        particle.sourceSpatial=new SourceParticleSpatialState(false,zero,zero,zero,SourceSpriteGeometry.identity());
        emitter.setNativeLiveFixtureHighWater(1);effect.setSourceOpacity(opacity);emitter.tick(0,1,0,0,0,effect);return effect;
    }
    private static ArenaEmitterDef synthetic(int index){
        int style=index/6,branch=index%6;
        var b=ArenaEmitterDef.builder().emitterType(ArenaEmitterDef.EmitterType.SPRITE).useColorScale(branch!=0)
                .drawStyle(ArenaEmitterDef.DrawStyle.fromInt(style)).colorScaleRepeats(branch==4?-2:0)
                .bFadeIn(branch==2||branch==3||branch==5).bFadeOut(branch==2||branch==3||branch==5)
                .fadeInEndTime(branch==3?1.5f:.1f).fadeOutStartTime(branch==5?.99999f:branch==3?.25f:.8f)
                .colorA(-.5f,.25f,2,1.5f).colorB(2,-.25f,.5f,2);
        if(branch==1)b.addSourceColorKeyframe(0,1,1,1,1).addSourceColorKeyframe(.00001f,128,64,32,128);
        else b.addSourceColorKeyframe(.2f,300,-20,1,128).addSourceColorKeyframe(.7f,64,128,256,0);
        return b.build();
    }
    private static float floating(String value){return Float.intBitsToFloat((int)Long.parseLong(value,16));}
}
