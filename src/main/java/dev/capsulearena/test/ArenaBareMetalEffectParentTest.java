package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Real renderer input/submission gate for live and locked source world transforms. */
public final class ArenaBareMetalEffectParentTest {
    public static final String SCENARIO="runtime_render_effect_parent";
    private static final Vec3 PROBE=new Vec3(.125,-.25,.5);
    private static int ticks,frame=-1,phase,liveId=-1,lockedId=-1,liveFrames,lockedBefore,lockedAfter;
    private static int lastLive=-1,lastLocked=-1;
    private static long liveSubmissions,lockedSubmissions;
    private static boolean active,finished;
    private static Vec3 base,liveOrigin,lockedOrigin,liveOffset,lockedOffset;
    private static String failure="";
    private static double maximumError;
    private static final List<Sample> samples=new ArrayList<>();
    private ArenaBareMetalEffectParentTest(){}
    public static void resetForBatch(){
        ticks=0;frame=-1;phase=0;liveId=-1;lockedId=-1;liveFrames=0;
        lockedBefore=0;lockedAfter=0;lastLive=-1;lastLocked=-1;
        liveSubmissions=0;lockedSubmissions=0;active=false;finished=false;
        base=null;liveOrigin=null;lockedOrigin=null;liveOffset=null;lockedOffset=null;
        failure="";maximumError=0;samples.clear();
    }
    public static Integer tick(){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null)return null;
        ticks++;
        if(liveId<0){
            if(ticks<20)return null;
            var manager=ArenaEffectManager.getInstance();var live=manager.getOrLoadEffectDef("Fxrs\\0020.zfx");var locked=manager.getOrLoadEffectDef("Fxrs\\0274.zfx");
            if(live==null||locked==null||live.trailerFlag39!=0||locked.trailerFlag39!=1){failure="source coordinate profiles unavailable";return finish();}
            base=mc.player.getEyePosition().add(mc.player.getLookAngle().scale(5));
            liveId=manager.createEffect(live,base.add(-1,0,0));lockedId=manager.createEffect(locked,base.add(1,0,0));active=true;
        }
        if(!failure.isBlank()||(lockedBefore>=12&&lockedAfter>=12&&liveFrames>=24)||ticks>180)return finish();
        return null;
    }
    /** Called before the source render clock, after ordinary entity rendering. */
    public static void beforeWorldFrame(){
        if(!active)return;
        var manager=ArenaEffectManager.getInstance();var live=manager.getEffect(liveId);var locked=manager.getEffect(lockedId);
        if(live==null||locked==null){failure="source effect expired before transform coverage";return;}
        frame++;
        Vec3 right=frame%2==0?new Vec3(1,0,0):new Vec3(0,0,2);
        Vec3 up=frame%2==0?new Vec3(0,1,0):new Vec3(0,3,0);
        Vec3 forward=frame%2==0?new Vec3(0,0,1):new Vec3(-2,0,0);
        Vec3 movement=new Vec3(frame*.04,(frame%3)*.02,0);
        liveOrigin=base.add(-1,0,0).add(movement);Vec3 candidateLocked=base.add(1,0,0).add(movement);
        liveOffset=right.scale(PROBE.x).add(up.scale(PROBE.y)).add(forward.scale(PROBE.z));
        if(frame==0){lockedOrigin=candidateLocked;lockedOffset=liveOffset;}
        if(phase==0&&lockedBefore>=12&&liveFrames>=12){
            phase=1;locked.clearSourceWorldTransformSnapshot();lockedOrigin=candidateLocked;lockedOffset=liveOffset;
        }
        live.setPosition(liveOrigin);locked.setPosition(candidateLocked);
        live.setWorldBasis(right,up,forward);locked.setWorldBasis(right,up,forward);
    }
    public static void observeRender(ArenaEffect effect,Vec3 submittedOrigin){
        if(!active||(effect.effectId!=liveId&&effect.effectId!=lockedId))return;
        boolean locked=effect.effectId==lockedId;
        if((locked?lastLocked:lastLive)==frame)return;
        if(locked)lastLocked=frame;else lastLive=frame;
        Vec3 expectedOrigin=locked?lockedOrigin:liveOrigin,offset=locked?lockedOffset:liveOffset;
        Vec3 actualPoint=submittedOrigin.add(effect.transformLocalVectorX((float)PROBE.x,(float)PROBE.y,(float)PROBE.z),
                effect.transformLocalVectorY((float)PROBE.x,(float)PROBE.y,(float)PROBE.z),effect.transformLocalVectorZ((float)PROBE.x,(float)PROBE.y,(float)PROBE.z));
        Vec3 expectedPoint=expectedOrigin.add(offset);
        double error=Math.max(actualPoint.distanceTo(expectedPoint),submittedOrigin.distanceTo(expectedOrigin));maximumError=Math.max(maximumError,error);
        if(!Double.isFinite(error)||error>1e-5)failure="actual rendered effect world transform drifted";
        samples.add(new Sample(frame,phase,locked?"0274":"0020",vector(submittedOrigin),vector(expectedOrigin),vector(actualPoint),vector(expectedPoint),error));
        if(locked){if(phase==0)lockedBefore++;else lockedAfter++;}else liveFrames++;
    }
    public static void observeSpriteSubmission(ArenaEffect effect,int count){
        if(!active)return;if(effect.effectId==liveId)liveSubmissions+=count;if(effect.effectId==lockedId)lockedSubmissions+=count;
    }
    private static List<Double> vector(Vec3 p){return List.of(p.x,p.y,p.z);}
    private static Integer finish(){
        if(finished)return failure.isBlank()?0:1;finished=true;active=false;
        if(failure.isBlank()&&(lockedBefore<12||lockedAfter<12||liveFrames<24||liveSubmissions<=0||lockedSubmissions<=0))failure="insufficient live/locked/restored/GPU coverage";
        var result=new Result(1,SCENARIO,Instant.now().toString(),failure.isBlank(),failure,liveFrames,lockedBefore,lockedAfter,liveSubmissions,lockedSubmissions,maximumError,List.copyOf(samples));
        try{Files.writeString(Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,"."),(ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"effect-parent-client.json")),new GsonBuilder().setPrettyPrinting().create().toJson(result)+"\n");}
        catch(Exception e){failure="cannot save parent evidence: "+e.getMessage();}
        ArenaEffectManager manager=ArenaEffectManager.getInstance();if(liveId>=0)manager.stopEffect(liveId);if(lockedId>=0)manager.stopEffect(lockedId);
        CapsuleArena.LOGGER.info("[Arena effect parent client] liveFrames={} lockedBefore={} lockedAfter={} liveSubmissions={} lockedSubmissions={} maxError={} passed={} failure={}",
                liveFrames,lockedBefore,lockedAfter,liveSubmissions,lockedSubmissions,maximumError,failure.isBlank(),failure);
        return failure.isBlank()?0:1;
    }
    public record Sample(int frame,int phase,String sourceEffect,List<Double> actualOrigin,List<Double> expectedOrigin,List<Double> actualPoint,List<Double> expectedPoint,double error){}
    public record Result(int schemaVersion,String scenario,String capturedAtUtc,boolean passed,String failure,int liveFrames,int lockedBefore,int lockedAfter,long liveSubmissions,long lockedSubmissions,double maximumError,List<Sample> samples){}
}
