package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectManager;
import dev.capsulearena.vfx.ArenaEffectRenderer;
import dev.capsulearena.vfx.WorldParticleTextureSampling;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL33;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Actual renderer/GPU sampling and immutable PNG windows. Frozen, explicitly
 * supplied particles isolate sampling; these are not attack/ANI/native pixels.
 * The next queued natural skill-flash scenario covers the real notify lifecycle.
 */
public final class ArenaWorldSamplerClientTest {
    public static final String SCENARIO="runtime_render_world_particle_sampling";
    private static final String[] SOURCES={"0256","0004"};
    private static final List<JsonObject> FRAMES=new ArrayList<>(),DRAWS=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static int ticks,caseIndex,frameIndex,failures;
    private static boolean done,rendering,samplerVariant;
    private static String failure="";
    private static ArenaEffect effect;
    private static Path directory;
    private static ZipOutputStream archive;
    private static WorldParticleTextureSampling submittedScope;
    private static boolean submittedMesh;
    private ArenaWorldSamplerClientTest(){}
    public static void resetForBatch(){cleanup();ticks=caseIndex=frameIndex=failures=0;done=rendering=false;failure="";FRAMES.clear();DRAWS.clear();ARTIFACTS.clear();directory=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/world-sampler-")+UUID.randomUUID());}
    public static Integer tick(){
        if(done)return failures;
        if(++ticks>300){failure="world sampler frame timeout";failures++;return finish();}
        if(!failure.isEmpty()||caseIndex==8)return finish();
        return null;
    }
    public static void afterWorldFrame(){
        if(done||ticks<12||caseIndex>=8||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        try {
            if(effect==null){
                var def=ArenaEffectManager.getInstance().getOrLoadEffectDef("Fxrs\\"+SOURCES[caseIndex/4]+".zfx");
                if(def==null)throw new IllegalStateException("source sampler effect unavailable");
                effect=new ArenaEffect(-7000-caseIndex,-1,def,Vec3.ZERO);
                effect.tick(1f/60);
                for(var emitter:effect.getEmitters()){
                    if(!emitter.forceOneTestParticle())throw new IllegalStateException("supplied source sampler particle failed");
                    for(var p:emitter.getParticles())if(p.alive){p.colorR=p.colorG=p.colorB=p.colorA=1;}
                }
            }
            capture();
            if(++frameIndex==8){caseIndex++;frameIndex=0;effect=null;}
        }catch(Exception e){failure=e.toString();failures++;CapsuleArena.LOGGER.error("[Arena world sampler] failed",e);}
    }
    private static void capture()throws Exception {
        RenderSystem.assertOnRenderThread();
        samplerVariant=(caseIndex%4)>=2;
        int size=(caseIndex%2)==0?256:512;
        var camera=new ArenaParticleShaderClientProbe.ProbeCamera(new Vec3(0,0,5),new Vec3(0,0,-1));
        var baseline=ArenaParticleShaderClientProbe.State.capture();
        var matrices=RenderSystem.getModelViewStack();matrices.pushMatrix();
        TextureTarget target=null;
        try {
            target=new TextureTarget(size,size,true,Minecraft.ON_OSX);target.setClearColor(0,0,0,0);target.clear(Minecraft.ON_OSX);target.bindWrite(true);
            matrices.identity().rotation(new Quaternionf(camera.rotation()).conjugate());RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(new Matrix4f().perspective((float)Math.PI/2,1,.05f,256),VertexSorting.DISTANCE_TO_ORIGIN);
            DRAWS.clear();rendering=true;
            try{ArenaEffectRenderer.render(List.of(effect),camera,0);}finally{rendering=false;}
            if(DRAWS.isEmpty())throw new IllegalStateException("actual particle renderer did not submit sampled draw");
            try(NativeImage image=Screenshot.takeScreenshot(target)){
                int pixels=0;for(int y=0;y<size;y++)for(int x=0;x<size;x++)if((image.getPixelRGBA(x,y)&0xffffff)!=0)pixels++;
                if(pixels==0)throw new IllegalStateException("sampled source framebuffer blank case="+caseIndex);
                if(archive==null){Files.createDirectories(directory);archive=new ZipOutputStream(Files.newOutputStream(directory.resolve("frames.zip")));}
                byte[] bytes=image.asByteArray();String name=String.format("%04d.png",FRAMES.size());archive.putNextEntry(new ZipEntry(name));archive.write(bytes);archive.closeEntry();
                var row=new JsonObject();row.addProperty("case",caseIndex);row.addProperty("frame",frameIndex);row.addProperty("source",SOURCES[caseIndex/4]);row.addProperty("samplerObject",samplerVariant);
                row.addProperty("width",size);row.addProperty("height",size);row.addProperty("nonBlackPixels",pixels);row.addProperty("gameTick",Minecraft.getInstance().level.getGameTime());
                row.addProperty("file",name);row.addProperty("sha256",hash(bytes));row.add("draws",new GsonBuilder().create().toJsonTree(DRAWS));FRAMES.add(row);
            }
        }finally{rendering=false;if(target!=null)target.destroyBuffers();matrices.popMatrix();RenderSystem.applyModelViewMatrix();baseline.restore();}
    }
    /** Only active during this isolated renderer diagnostic. Caller parameters
     * are restored even if the production scope/draw/verification throws. */
    public static boolean isRendering(){return rendering;}
    public static Perturbation perturb(ResourceLocation texture){return rendering?new Perturbation(texture):null;}
    public static void beginDraw(WorldParticleTextureSampling scope,boolean mesh){if(rendering){submittedScope=scope;submittedMesh=mesh;}}
    public static void endDraw(){submittedScope=null;}
    public static void observeActualDraw(){
        if(!rendering||submittedScope==null)return;
        var scope=submittedScope;boolean mesh=submittedMesh;
        int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        try{
            int binding=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D),sampler=GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            int min=sampler==0?GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER):GL33.glGetSamplerParameteri(sampler,GL11.GL_TEXTURE_MIN_FILTER);
            int mag=sampler==0?GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER):GL33.glGetSamplerParameteri(sampler,GL11.GL_TEXTURE_MAG_FILTER);
            if(binding!=scope.textureId()||sampler!=scope.samplerId()||min!=scope.drawMin()||mag!=GL11.GL_LINEAR||scope.beforeMin()!=GL11.GL_NEAREST||scope.beforeMag()!=GL11.GL_NEAREST)throw new IllegalStateException("actual GPU sampling differs binding="+binding+"/"+scope.textureId()+" sampler="+sampler+"/"+scope.samplerId()+" min="+min+"/"+scope.drawMin()+" mag="+mag+" caller="+scope.beforeMin()+"/"+scope.beforeMag());
            var row=new JsonObject();row.addProperty("mesh",mesh);row.addProperty("textureId",binding);row.addProperty("samplerId",sampler);row.addProperty("min",min);row.addProperty("mag",mag);
            row.addProperty("callerMin",scope.beforeMin());row.addProperty("callerMag",scope.beforeMag());row.addProperty("beforeGlDrawElements",true);DRAWS.add(row);
        }finally{GlStateManager._activeTexture(active);}
    }
    public static final class Perturbation implements AutoCloseable {
        private final int textureId,beforeMin,beforeMag,previousSampler,temporarySampler,wrapS,wrapT;
        Perturbation(ResourceLocation texture){
            textureId=Minecraft.getInstance().getTextureManager().getTexture(texture).getId();
            int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);GlStateManager._activeTexture(GL13.GL_TEXTURE0);int binding=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            try{
                GlStateManager._bindTexture(textureId);beforeMin=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER);beforeMag=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER);
                wrapS=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S);wrapT=GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T);
                previousSampler=GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);temporarySampler=samplerVariant?GL33.glGenSamplers():0;
                if(samplerVariant){GL33.glSamplerParameteri(temporarySampler,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_NEAREST);GL33.glSamplerParameteri(temporarySampler,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);GL33.glBindSampler(0,temporarySampler);}
                else{GL33.glBindSampler(0,0);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_NEAREST);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);}
            }finally{GlStateManager._bindTexture(binding);GlStateManager._activeTexture(active);}
        }
        @Override public void close(){
            int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);GlStateManager._activeTexture(GL13.GL_TEXTURE0);int binding=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            try{
                GlStateManager._bindTexture(textureId);
                int min=temporarySampler==0?GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER):GL33.glGetSamplerParameteri(temporarySampler,GL11.GL_TEXTURE_MIN_FILTER);
                int mag=temporarySampler==0?GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER):GL33.glGetSamplerParameteri(temporarySampler,GL11.GL_TEXTURE_MAG_FILTER);
                if(min!=GL11.GL_NEAREST||mag!=GL11.GL_NEAREST||GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S)!=wrapS||GL11.glGetTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T)!=wrapT)throw new IllegalStateException("particle draw leaked sampler or wrap state");
                if(DRAWS.isEmpty())throw new IllegalStateException("actual glDrawElements observation absent");DRAWS.getLast().addProperty("restored",true);
            }finally{
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,beforeMin);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,beforeMag);
                GL33.glBindSampler(0,previousSampler);if(temporarySampler!=0)GL33.glDeleteSamplers(temporarySampler);GlStateManager._bindTexture(binding);GlStateManager._activeTexture(active);
            }
        }
    }
    private static Integer finish(){done=true;cleanup();try{Files.createDirectories(directory);var gson=new GsonBuilder().setPrettyPrinting().create();var raw=new JsonObject();raw.addProperty("scenario",SCENARIO);raw.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));raw.addProperty("passed",failures==0);raw.addProperty("failure",failure);raw.add("frames",gson.toJsonTree(FRAMES));raw.addProperty("scope","source0256 sprite/source0004 mixed mesh and sprite; supplied frozen particle fixture; actual GL min/mag and restore with/without sampler objects, two framebuffer sizes; no original pixels/mip chain parity");
        Path receipt=directory.resolve("receipt.json");Files.writeString(receipt,gson.toJson(raw)+"\n");for(var p:List.of(receipt,directory.resolve("frames.zip"))){if(!Files.isRegularFile(p))continue;var a=new JsonObject();a.addProperty("path",root().relativize(p).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(p)));a.addProperty("kind",p.equals(receipt)?"world-sampler-trace":"world-sampler-frames");ARTIFACTS.add(a);}
        CapsuleArena.LOGGER.info("[Arena world sampler] passed={} cases={} frames={}",failures==0,caseIndex,FRAMES.size());
    }catch(Exception e){failures++;CapsuleArena.LOGGER.error("world sampler evidence failed",e);}return failures;}
    public static void cleanup(){rendering=false;submittedScope=null;effect=null;if(archive!=null){try{archive.close();}catch(Exception e){failure=e.toString();}archive=null;}}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] b)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
}
