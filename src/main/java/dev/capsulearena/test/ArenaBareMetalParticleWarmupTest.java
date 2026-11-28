package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectManager;
import dev.capsulearena.vfx.ArenaEffectRenderer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Actual-client first-frame pre-roll and framebuffer continuity for all positive packaged warmup emitters. */
public final class ArenaBareMetalParticleWarmupTest {
    public static final String SCENARIO="runtime_render_particle_warmup";
    private static final int MINIMUM_FRAMES=12,MAXIMUM_FRAMES=24;
    private static final String[] SOURCES={"2127","2616","2624"};
    private static final int[] EXPECTED_FIRST_UPDATE_CALLS={3,2,2,2,2};
    private static final List<Integer> effectIds=new ArrayList<>();
    private static final List<Frame> frames=new ArrayList<>();
    private static int ticks;private static boolean active,finished;
    private static boolean source2624Terminal;
    private static String failure="";private static Path directory;private static NativeImage before;
    private static int[] beforeParticles,afterParticles,updateCalls,submissions,firstInitializationCalls;
    private static boolean[] warm;
    private ArenaBareMetalParticleWarmupTest(){}
    private static Path project(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}

    public static Integer tick(){
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null)return null;ticks++;
        if(!active&&ticks>=20){
            try{
                var manager=ArenaEffectManager.getInstance();manager.clearAll();
                Vec3 eye=mc.player.getEyePosition(),forward=mc.player.getLookAngle().normalize();
                Vec3 right=new Vec3(-forward.z,0,forward.x).normalize();
                for(int i=0;i<SOURCES.length;i++){
                    var def=manager.getOrLoadEffectDef("Fxrs\\"+SOURCES[i]+".zfx");
                    if(def==null)throw new IllegalStateException("warmup source unavailable "+SOURCES[i]);
                    effectIds.add(manager.createEffect(def,eye.add(forward.scale(5)).add(right.scale((i-1)*1.5))));
                }
                directory=project().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/particle-warmup-")+UUID.randomUUID());Files.createDirectories(directory);active=true;
                CapsuleArena.LOGGER.info("[Arena particle warmup client] armed effects={} sources=2127,2616,2624",effectIds);
            }catch(Exception e){failure="warmup setup: "+e.getMessage();return finish();}
        }
        if(!failure.isBlank()||windowComplete()||frames.size()>=MAXIMUM_FRAMES||ticks>400)return finish();
        return null;
    }

    private static boolean windowComplete(){
        return frames.size()>=MINIMUM_FRAMES&&source2624Terminal;
    }

    /** Called immediately before the production effect-frame advance. */
    public static void beforeFrame(float delta){
        if(!active||windowComplete()||frames.size()>=MAXIMUM_FRAMES)return;
        beforeParticles=particleCounts();submissions=new int[SOURCES.length];
    }
    /** Called immediately after the production effect-frame advance. */
    public static void afterFrame(float delta){
        if(!active||windowComplete()||frames.size()>=MAXIMUM_FRAMES)return;
        afterParticles=particleCounts();updateCalls=new int[5];warm=new boolean[5];firstInitializationCalls=new int[5];int cursor=0;
        for(int effectIndex=0;effectIndex<effectIds.size();effectIndex++){var effect=ArenaEffectManager.getInstance().getEffect(effectIds.get(effectIndex));
            if(effect==null){if(effectIndex==2){cursor+=2;continue;}failure="persistent warmup source effect disappeared";return;}
            var first=effect.getFirstTruthUpdateSnapshot();int emitterIndex=0;
            for(var emitter:effect.getEmitters()){
                updateCalls[cursor]=emitter.getSourceUpdateDeltaCount();warm[cursor]=emitter.isSourceWarmupComplete();
                if(first==null||Float.floatToIntBits(first.seconds())!=0x3A83126F){failure="missing native first-init .001 before warmup";return;}
                var deltas=first.emitters().get(emitterIndex++).particleUpdateDeltas();firstInitializationCalls[cursor]=deltas.size();
                if(deltas.isEmpty()||Float.floatToIntBits(deltas.getLast())!=0x3A83126F){failure="warmup did not end in literal first-init .001";return;}cursor++;}}
        if(cursor!=5)failure="warmup emitter topology changed";
    }
    public static void beforeRender(){if(active&&before==null&&!windowComplete()&&frames.size()<MAXIMUM_FRAMES)before=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());}
    public static void render(Camera camera,float partialTick){
        if(!active)return;List<ArenaEffect> effects=new ArrayList<>();for(int id:effectIds){var e=ArenaEffectManager.getInstance().getEffect(id);if(e!=null)effects.add(e);}
        ArenaEffectRenderer.render(effects,camera,partialTick);
    }
    public static void observeSpriteSubmission(ArenaEffect effect,int count){if(!active||submissions==null)return;int i=effectIds.indexOf(effect.effectId);if(i>=0)submissions[i]+=count;}
    public static void afterRender(){
        if(!active||before==null||afterParticles==null||windowComplete()||frames.size()>=MAXIMUM_FRAMES)return;NativeImage captured=before;before=null;
        try(captured;NativeImage after=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            int index=frames.size(),w=after.getWidth(),h=after.getHeight(),changed=0,minX=w,minY=h,maxX=-1,maxY=-1;
            if(w!=captured.getWidth()||h!=captured.getHeight())throw new IllegalStateException("framebuffer resize");
            String stem=String.format("frame-%03d",index);Path bp=directory.resolve(stem+"-before.png"),ap=directory.resolve(stem+"-after.png"),dp=directory.resolve(stem+"-diff.png");
            try(NativeImage diff=new NativeImage(w,h,true)){
                for(int y=0;y<h;y++)for(int x=0;x<w;x++){boolean different=captured.getPixelRGBA(x,y)!=after.getPixelRGBA(x,y);diff.setPixelRGBA(x,y,different?0xffffffff:0xff000000);if(different){changed++;minX=Math.min(minX,x);minY=Math.min(minY,y);maxX=Math.max(maxX,x);maxY=Math.max(maxY,y);}}
                captured.writeToFile(bp);after.writeToFile(ap);diff.writeToFile(dp);
            }
            if(index==0){for(int value:beforeParticles)if(value!=0)failure="warmup fixture was not fresh before first production advance";
                for(int i=0;i<5;i++)if(!warm[i]||firstInitializationCalls[i]!=EXPECTED_FIRST_UPDATE_CALLS[i]||updateCalls[i]!=1)failure="first source-init pre-roll or subsequent frame update differs";}
            for(int i=0;i<3;i++)if(afterParticles[i]<=0)failure="persistent pre-rolled emitter has no live particle";
            for(int i=0;i<2;i++)if(submissions[i]<=0)failure="persistent pre-rolled source missed actual renderer submission";
            if(index==0&&submissions[2]<=0)failure="auto-destroy pre-rolled source missed its first renderer submission";
            if(submissions[2]==0)source2624Terminal=true;else if(source2624Terminal)failure="auto-destroy warmup source reappeared after terminal frame";
            if(changed<=0)failure="pre-rolled first-window framebuffer is blank";
            frames.add(new Frame(index,w,h,changed,changed==0?0:minX,changed==0?0:minY,changed==0?0:maxX-minX+1,changed==0?0:maxY-minY+1,beforeParticles.clone(),afterParticles.clone(),updateCalls.clone(),firstInitializationCalls.clone(),warm.clone(),submissions.clone(),
                    relative(bp),relative(ap),relative(dp),hash(bp),hash(ap),hash(dp)));
        }catch(Exception e){failure="warmup framebuffer: "+e.getMessage();}
    }
    private static int[] particleCounts(){int[] out=new int[5];int cursor=0;for(int id:effectIds){var e=ArenaEffectManager.getInstance().getEffect(id);if(e==null)continue;for(var emitter:e.getEmitters())out[cursor++]=emitter.getActiveCount();}return out;}
    private static String relative(Path p){return project().relativize(p.toAbsolutePath().normalize()).toString().replace('\\','/');}
    private static String hash(Path p)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p)));}
    private static Integer finish(){
        if(finished)return failure.isBlank()?0:1;finished=true;active=false;
        if(failure.isBlank()&&!windowComplete())failure="incomplete warmup terminal render window";
        var result=new Result(1,SCENARIO,Instant.now().toString(),failure.isBlank(),failure,List.of(SOURCES),List.copyOf(frames));
        try{Files.writeString(project().resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"particle-warmup-client.json")),new GsonBuilder().setPrettyPrinting().create().toJson(result)+"\n");}
        catch(Exception e){failure="cannot persist warmup client evidence: "+e.getMessage();}
        if(before!=null){before.close();before=null;}for(int id:effectIds)ArenaEffectManager.getInstance().destroyEffect(id);
        CapsuleArena.LOGGER.info("[Arena particle warmup client] frames={} firstPixels={} passed={} failure={}",frames.size(),frames.isEmpty()?0:frames.getFirst().changedPixels(),failure.isBlank(),failure);
        return failure.isBlank()?0:1;
    }
    public record Frame(int frame,int framebufferWidth,int framebufferHeight,int changedPixels,int changedBoundsX,int changedBoundsY,int changedBoundsWidth,int changedBoundsHeight,int[] beforeParticles,int[] afterParticles,int[] updateCalls,int[] firstInitializationUpdateCalls,boolean[] warmupComplete,int[] submittedParticles,
                        String beforePath,String afterPath,String diffPath,String beforeSha256,String afterSha256,String diffSha256){}
    public record Result(int schemaVersion,String scenario,String capturedAtUtc,boolean passed,String failure,List<String> sourceEffects,List<Frame> frames){}
}
