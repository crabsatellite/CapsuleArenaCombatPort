package dev.capsulearena.vfx;
import net.minecraft.world.phys.Vec3;import dev.capsulearena.test.NativeParticleControllerOracle;import java.nio.file.Path;import java.util.*;
/** Actual effect/emitter controller against full current-EXE inactive/reset/restore rows. */
public final class NativeParticleControllerRuntimeOracle{
 private NativeParticleControllerRuntimeOracle(){}
 private static final int[] SEEDS={0,1,7,0x7fff,0x12345678,0x80000000,0xdeadbeef,0xffffffff};private static final float[][] RANGES={{.3f,.3f},{.2f,.4f}};
 public static Result verify(Path root)throws Exception{int samples=0,deltaErrors=0,stateErrors=0,resetEvents=0;float maximum=0;ArenaEffect effect=null;ArenaEmitter emitter=null;SourceCrtRandom random=null;int lastCase=-1;
  for(String[] row:NativeParticleControllerOracle.rows(root)){if(row.length!=38)throw new IllegalStateException("native controller row width");
   int seedIndex=i(row[1]),autoReset=i(row[2]),respawn=i(row[3]),effectFlag=i(row[4]),range=i(row[5]),restoreCase=i(row[6]),autoDestroy=i(row[7]),frame=i(row[8]),event=i(row[9]);int caseId=((((((seedIndex*2+autoReset)*2+respawn)*2+effectFlag)*2+range)*2+restoreCase)*2+autoDestroy);
   if(frame==0){if(caseId==0)lastCase=-1;if(caseId<=lastCase)throw new IllegalStateException("native controller case ordering");lastCase=caseId;random=new SourceCrtRandom(SEEDS[seedIndex]);effect=new ArenaEffect(-1,-1,effectDef(autoReset,respawn,effectFlag,range,autoDestroy),Vec3.ZERO,random);effect.restoreNativeInitializedOracleFixture();emitter=effect.getEmitters().getFirst();}
   if(effect==null||emitter==null||random==null)throw new IllegalStateException("native controller fixture missing");int resetsBefore=emitter.getSourceResetCount();if(event!=0)effect.forcedRestoreSourceController();
   boolean beforeInactive=emitter.isSourceInactive();float beforeTimer=emitter.getSourceAutoResetTime();effect.tick(NativeParticleControllerOracle.f(row[11]));
   if((beforeInactive?1:0)!=i(row[12])||(emitter.isSourceInactive()?1:0)!=i(row[14]))stateErrors++;
   maximum=error(maximum,beforeTimer,NativeParticleControllerOracle.f(row[13]));maximum=error(maximum,emitter.getSourceAutoResetTime(),NativeParticleControllerOracle.f(row[15]));
   if(Math.abs(beforeTimer-NativeParticleControllerOracle.f(row[13]))>2e-4||Math.abs(emitter.getSourceAutoResetTime()-NativeParticleControllerOracle.f(row[15]))>2e-4)stateErrors++;
   int calls=i(row[16]),resets=emitter.getSourceResetCount()-resetsBefore;if(emitter.getSourceUpdateDeltaCount()!=calls)deltaErrors++;if(resets!=i(row[17]))stateErrors++;resetEvents+=resets;
   for(int n=0;n<calls;n++){float e=Math.abs(emitter.getSourceUpdateDelta(n)-NativeParticleControllerOracle.f(row[18+n]));maximum=Math.max(maximum,e);if(e>2e-6)deltaErrors++;}
   if((emitter.isSourceHidden()?1:0)!=i(row[21])||(autoDestroy!=0)!=(i(row[22])!=0)||(autoReset!=0)!=(i(row[23])!=0)||(respawn!=0)!=(i(row[24])!=0)
      ||emitter.getNextParticleIndex()!=i(row[25])||emitter.getHighWaterMark()!=i(row[26])||emitter.getSourceBirthCounter()!=i(row[27]))stateErrors++;
   ArenaLiveParticle p=emitter.getParticles()[0];int flags=(int)Long.parseLong(row[36],16);
   if(emitter.getHighWaterMark()>0){if(p.alive!=((flags&1)!=0))stateErrors++;float[] actual=p.sourceSpatial==null?new float[8]:new float[]{p.sourceSpatial.position.x(),p.sourceSpatial.position.y(),p.sourceSpatial.position.z(),p.sourceSpatial.velocity.x(),p.sourceSpatial.velocity.y(),p.sourceSpatial.velocity.z(),p.age,p.lifetime};for(int n=0;n<8;n++){float e=Math.abs(actual[n]-NativeParticleControllerOracle.f(row[28+n]));maximum=Math.max(maximum,e);if(!Float.isFinite(e)||e>2e-4)stateErrors++;}}
   if(random.state()!=(int)Long.parseLong(row[37],16))stateErrors++;
   if(deltaErrors+stateErrors!=0)throw new IllegalStateException("native controller mismatch case="+String.join(":",Arrays.copyOfRange(row,1,10))+" delta="+deltaErrors+" state="+stateErrors+" max="+maximum+" inactive="+emitter.isSourceInactive()+" timer="+emitter.getSourceAutoResetTime()+" resets="+resets+" seed="+Integer.toHexString(random.state())+"/"+row[37]);samples++;
  }return new Result(samples,maximum,deltaErrors,stateErrors,resetEvents);}
 private static ArenaEffectDef effectDef(int autoReset,int respawn,int effectFlag,int range,int autoDestroy){float[] r=RANGES[range];var emitter=ArenaEmitterDef.builder().emitterType(ArenaEmitterDef.EmitterType.SPRITE).maxParticles(1).coordinateSystem(ArenaEmitterDef.CoordinateSystem.RELATIVE).startLocationShape(ArenaEmitterDef.LocationShape.BOX).startLocationOffset(Vec3.ZERO).colorRangeE4(new float[6]).colorMultiplierRange(new float[]{1,1,1,1,1,1}).startVelocityRange(1,1,0,0,0,0).lifetimeMin(.1f).lifetimeMax(.1f).initialTimeMin(0).initialTimeMax(0).opacity(1,1).startSizeRange(1,1,1,1,1,1).unknownRange228(0,0).unknownRange240(0,0).startSpinRange(0,0,0,0,0,0).spinsPerSecRange(0,0,0,0,0,0).spinCcwOrCw(new float[]{0,0,0}).velocityLossRange(new float[6]).initialDelayMin(0).initialDelayMax(0).autoResetTime(r[0],r[1]).automaticInitialSpawning(false).initialParticlesPerSecond(4).particlesPerSecond(0).textureUSubdivisions(1).textureVSubdivisions(1).autoReset(autoReset!=0).respawnDeadParticles(respawn!=0).autoDestroy(autoDestroy!=0).build();
  return ArenaEffectDef.builder().effectFlag0D(effectFlag!=0).effectFloats18(new float[6]).effectFloats30(new float[2]).unknownFloat154(0).sourcePath("native-controller").addEmitter(emitter).build();}
 private static int i(String x){return Integer.parseInt(x);}private static float error(float m,float a,float b){return Math.max(m,Math.abs(a-b));}
 public record Result(int samples,float maximumError,int deltaErrors,int stateErrors,int resetEvents){}
}
