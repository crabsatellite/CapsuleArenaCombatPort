package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Real render-hook clock gate. GPU submission is observed, not inferred from live particles. */
public final class ArenaBareMetalEffectClockTest {
    public static final String SCENARIO="runtime_render_effect_clock";
    private static int ticks,effectId=-1,subTickFrames,betweenFrameAdvances;
    private static long submittedParticles;
    private static float beforeElapsed,lastAfter,maximumDeltaError;
    private static boolean active,primed,finished;
    private static String failure="";
    private static final List<Frame> frames=new ArrayList<>();
    private ArenaBareMetalEffectClockTest(){}
    public static void resetForBatch(){
        ticks=0;effectId=-1;subTickFrames=0;betweenFrameAdvances=0;
        submittedParticles=0;beforeElapsed=0;lastAfter=0;maximumDeltaError=0;
        active=false;primed=false;finished=false;failure="";frames.clear();
    }

    public static Integer tick(){
        Minecraft mc=Minecraft.getInstance();if(mc.player==null||mc.level==null)return null;
        ticks++;
        if(effectId<0){
            if(ticks<20)return null;
            var manager=ArenaEffectManager.getInstance();var def=manager.getOrLoadEffectDef("Fxrs\\0020.zfx");
            if(def==null){failure="source 0020 unavailable";return finish();}
            effectId=manager.createEffect(def,mc.player.getEyePosition().add(mc.player.getLookAngle().scale(5)));
            active=true;
            CapsuleArena.LOGGER.info("[Arena effect clock client] armed effect={} source=0020",effectId);
        }
        if(!failure.isBlank()||frames.size()>=120||ticks>220)return finish();
        return null;
    }
    public static void beforeFrame(float deltaSeconds){
        if(!active||frames.size()>=120)return;
        var effect=ArenaEffectManager.getInstance().getEffect(effectId);
        if(effect==null){failure="tracked source effect disappeared";return;}
        beforeElapsed=effect.getElapsedTime();
        if(primed&&Math.abs(beforeElapsed-lastAfter)>1e-5f){betweenFrameAdvances++;failure="effect advanced outside the render-frame hook";}
    }
    public static void afterFrame(float deltaSeconds){
        if(!active||frames.size()>=120)return;
        var effect=ArenaEffectManager.getInstance().getEffect(effectId);if(effect==null)return;
        // The first native TruthUpdate recursively consumes BFE8A0's .001 in
        // addition to the frame clock. Later frames must not replay that step.
        float first=primed?0:dev.capsulearena.vfx.SourceEffectFirstInitialization.FIRST_TRUTH_UPDATE_SECONDS;
        float after=effect.getElapsedTime(),error=Math.abs(after-beforeElapsed-deltaSeconds-first);
        maximumDeltaError=Math.max(maximumDeltaError,error);
        if(!Float.isFinite(error)||error>1e-5f)failure="render frame did not advance source effect by its own clock delta";
        if(deltaSeconds>0&&deltaSeconds<.049f)subTickFrames++;
        frames.add(new Frame(frames.size(),ticks,deltaSeconds,beforeElapsed,after,error));
        lastAfter=after;primed=true;
    }
    public static void observeSpriteSubmission(ArenaEffect effect,int count){
        if(active&&effect.effectId==effectId)submittedParticles+=count;
    }
    private static Integer finish(){
        if(finished)return failure.isBlank()?0:1;
        active=false;finished=true;
        if(failure.isBlank()&&(frames.size()<120||subTickFrames<20||submittedParticles<=0))failure="insufficient render-clock/subtick/GPU coverage";
        var result=new Result(1,SCENARIO,Instant.now().toString(),"0020",frames.size(),subTickFrames,betweenFrameAdvances,
                submittedParticles,maximumDeltaError,failure.isBlank(),failure,List.copyOf(frames));
        try{
            Path path=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,"."),(ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"effect-render-clock-client.json"));
            Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(result)+"\n");
        }catch(Exception e){failure="cannot save render clock evidence: "+e.getMessage();}
        if(effectId>=0)ArenaEffectManager.getInstance().stopEffect(effectId);
        CapsuleArena.LOGGER.info("[Arena effect clock client] frames={} subTickFrames={} outsideAdvances={} submittedParticles={} maxError={} passed={} failure={}",
                frames.size(),subTickFrames,betweenFrameAdvances,submittedParticles,maximumDeltaError,failure.isBlank(),failure);
        return failure.isBlank()?0:1;
    }
    public record Frame(int frame,int clientTick,float deltaSeconds,float beforeElapsed,float afterElapsed,float error){}
    public record Result(int schemaVersion,String scenario,String capturedAtUtc,String sourceEffect,int frameCount,int subTickFrames,
                         int outsideAdvances,long submittedParticles,float maximumDeltaError,boolean passed,String failure,List<Frame> frames){}
}
