package dev.capsulearena.vfx;

import net.minecraft.world.phys.Vec3;
import dev.capsulearena.test.NativeParticleTargetOracle;
import dev.capsulearena.vfx.SourceParticleVelocityDirection.Vector;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** Actual {@link ArenaEmitter} births against current-EXE sibling position/velocity rows. */
public final class NativeParticleTargetRuntimeOracle {
    private NativeParticleTargetRuntimeOracle() {}

    private static final Vector[][] TARGET_POSITION={
            {new Vector(100,200,300),new Vector(-10,-20,-30),new Vector(1.5f,2.5f,3.5f)},
            {new Vector(-40,50,-60),new Vector(70,-80,90),new Vector(-1.25f,2.75f,-3.5f)}};
    private static final Vector[][] TARGET_VELOCITY={
            {new Vector(31,-37,41),new Vector(-43,47,-53),new Vector(59,-61,67)},
            {new Vector(-71,73,-79),new Vector(83,-89,97),new Vector(-101,103,-107)}};

    public static Result verify(Path root)throws Exception {
        int samples=0,errors=0;float maximum=0;
        for(String[] row:NativeParticleTargetOracle.rows(root)) {
            if(row.length!=21)throw new IllegalStateException("native target row width");
            int coordinate=Integer.parseInt(row[1]),mode=Integer.parseInt(row[2]);
            int positionIndex=Integer.parseInt(row[4]),velocityIndex=Integer.parseInt(row[5]);
            int highA=Integer.parseInt(row[6]),highB=Integer.parseInt(row[7]);
            int preCounter=Integer.parseInt(row[8]),expectedCounter=Integer.parseInt(row[9]);
            float birthTime=NativeParticleTargetOracle.f(row[10]);

            var sourceRandom=new SourceCrtRandom(1);
            var source=new ArenaEmitter(sourceDef(coordinate),sourceRandom);
            var targetA=new ArenaEmitter(targetDef(),new SourceCrtRandom(1));
            var targetB=new ArenaEmitter(targetDef(),new SourceCrtRandom(1));
            targetA.setNativeTargetFixtureParticles(TARGET_POSITION[0],TARGET_VELOCITY[0],highA);
            targetB.setNativeTargetFixtureParticles(TARGET_POSITION[1],TARGET_VELOCITY[1],highB);
            List<ArenaEmitter> siblings=List.of(targetA,targetB,source);
            float[] world=SourceSpriteGeometry.identity();world[12]=10;world[13]=20;world[14]=30;
            var frame=new SourceParticleSpatialState.Frame(mode,new Vector(10,20,30),Vector.ZERO,new Vector(1,1,1),world,1f/40);
            var particle=source.runNativeTargetFixture(frame,siblings,positionIndex,velocityIndex,preCounter,birthTime);
            float[] actual={particle.sourceSpatial.position.x(),particle.sourceSpatial.position.y(),particle.sourceSpatial.position.z(),
                    particle.sourceSpatial.previous.x(),particle.sourceSpatial.previous.y(),particle.sourceSpatial.previous.z(),
                    particle.sourceSpatial.velocity.x(),particle.sourceSpatial.velocity.y(),particle.sourceSpatial.velocity.z()};
            for(int i=0;i<actual.length;i++) {
                float expected=NativeParticleTargetOracle.f(row[11+i]);float error=Math.abs(actual[i]-expected);
                maximum=Math.max(maximum,error);if(!Float.isFinite(error)||error>2e-4)errors++;
            }
            int expectedSeed=(int)Long.parseLong(row[20],16);
            if(source.getSourceBirthCounter()!=expectedCounter||sourceRandom.state()!=expectedSeed)errors++;
            if(errors!=0)throw new IllegalStateException("native target runtime mismatch case="+
                    String.join(":",Arrays.copyOfRange(row,1,11))+" errors="+errors+" max="+maximum+
                    " counter="+source.getSourceBirthCounter()+"/"+expectedCounter+
                    " seed="+Integer.toHexString(sourceRandom.state())+"/"+row[20]);
            samples++;
        }
        return new Result(samples,maximum,errors);
    }

    private static ArenaEmitterDef sourceDef(int coordinate) {
        return ArenaEmitterDef.builder().emitterType(ArenaEmitterDef.EmitterType.SPRITE).maxParticles(1)
                .startLocationShape(ArenaEmitterDef.LocationShape.BOX).coordinateSystem(ArenaEmitterDef.CoordinateSystem.fromInt(coordinate))
                .getVelocityDirectionFrom(ArenaEmitterDef.VelocityDirection.fromInt(0)).startLocationOffset(new Vec3(3,4,5))
                .colorRangeE4(new float[]{.5f,.5f,-.25f,-.25f,.75f,.75f})
                .colorMultiplierRange(new float[]{1,1,1,1,1,1}).startVelocityRange(7,7,-11,-11,13,13)
                .lifetimeMin(10).lifetimeMax(10).initialTimeMin(0).initialTimeMax(0).opacity(1,1)
                .startSizeRange(1,1,1,1,1,1).unknownRange228(0,0).unknownRange240(0,0)
                .startSpinRange(0,0,0,0,0,0).spinsPerSecRange(0,0,0,0,0,0).spinCcwOrCw(new float[]{0,0,0})
                .colorMultiplierRange210(new float[]{2,2,-.5f,-.5f,3,3}).build();
    }

    private static ArenaEmitterDef targetDef() {
        return ArenaEmitterDef.builder().emitterType(ArenaEmitterDef.EmitterType.SPRITE).maxParticles(3)
                .lifetimeMin(10).lifetimeMax(10).build();
    }

    public record Result(int samples,float maximumError,int errors) {}
}
