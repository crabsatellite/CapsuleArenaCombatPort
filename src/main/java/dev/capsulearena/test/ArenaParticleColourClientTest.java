package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ArenaShaders;
import dev.capsulearena.vfx.*;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.system.MemoryStack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Every authored enabled low-byte profile through emitter, actual VBO and production shader.
 * Clocks/multipliers/quad geometry are supplied: not original attack admission/ANI/pixels. */
public final class ArenaParticleColourClientTest {
    public static final String SCENARIO="runtime_render_particle_colour";
    private static final String[] SOURCES={"1083","1084","1389","1389","1389","1417","1417"};
    private static final int[] EMITTERS={0,0,0,1,2,0,1};
    private static final float[] AGES={0,.1f,.2f,.3f,.5f,.7f,.9f,1};
    private static final List<JsonObject> FRAMES=new ArrayList<>(),DRAWS=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static int ticks,index,failures,expectedArgb;
    private static boolean done,rendering;
    private static String failure="",side="";
    private static Path output;
    private static ZipOutputStream archive;
    private ArenaParticleColourClientTest(){}
    public static void resetForBatch(){cleanup();ticks=index=failures=0;done=false;failure="";FRAMES.clear();DRAWS.clear();ARTIFACTS.clear();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/particle-colour-")+UUID.randomUUID());}
    public static Integer tick(){if(done)return failures;if(++ticks>300){failure="colour frame window timeout";failures++;return finish();}if(!failure.isEmpty()||index==56)return finish();return null;}
    public static void afterWorldFrame(){
        if(done||ticks<12||index>=56||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        try{capture();index++;}catch(Throwable e){failure=e.toString();failures++;CapsuleArena.LOGGER.error("[Arena particle colour client] failed",e);}
    }
    private static void capture()throws Exception{
        int profile=index/8,phase=index%8;String path="Fxrs\\"+SOURCES[profile]+".zfx";
        var source=ArenaEffectManager.getInstance().getOrLoadEffectDef(path);if(source==null)throw new IllegalStateException("literal colour resource absent");
        float opacity=phase%2==0?1:.5f;var effect=NativeParticleColourRuntimeOracle.renderFixture(source.emitters.get(EMITTERS[profile]),path,AGES[phase],1,opacity);
        var particle=effect.getEmitters().getFirst().getParticles()[0];int nativeArgb=SourceSpriteRenderAdapter.packColour(particle);
        var camera=new ArenaParticleShaderClientProbe.ProbeCamera(new Vec3(0,0,5),new Vec3(0,0,-1));
        var baseline=ArenaParticleShaderClientProbe.State.capture();var stack=RenderSystem.getModelViewStack();stack.pushMatrix();TextureTarget target=null;
        try{
            target=new TextureTarget(256,256,true,Minecraft.ON_OSX);target.setClearColor(0,0,0,0);
            stack.identity().rotation(new Quaternionf(camera.rotation()).conjugate());RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(new Matrix4f().perspective((float)Math.PI/2,1,.05f,256),VertexSorting.DISTANCE_TO_ORIGIN);
            DRAWS.clear();
            try(var actual=draw(target,effect,camera,nativeArgb,"actual")){
                particle.colorR=particle.colorG=particle.colorB=particle.colorA=1;
                try(var white=draw(target,effect,camera,0xffffffff,"white-texture-reference")){
                    int error=0,pixels=0,compared=0;
                    int[] channels={(nativeArgb>>>16)&255,(nativeArgb>>>8)&255,nativeArgb&255,nativeArgb>>>24};
                    for(int y=0;y<256;y++)for(int x=0;x<256;x++){
                        int a=actual.getPixelRGBA(x,y),w=white.getPixelRGBA(x,y);if((w&0xffffff)!=0)pixels++;
                        for(int c=0;c<4;c++){int value=(a>>>(c*8))&255,base=(w>>>(c*8))&255;int expected=(int)Math.round(base*channels[c]/255.0);error=Math.max(error,Math.abs(value-expected));compared++;}
                    }
                    if(archive==null){Files.createDirectories(output);archive=new ZipOutputStream(Files.newOutputStream(output.resolve("frames.zip")));}
                    var row=new JsonObject();row.addProperty("index",index);row.addProperty("effect",SOURCES[profile]);row.addProperty("emitter",EMITTERS[profile]);row.addProperty("phase",phase);row.addProperty("age",AGES[phase]);row.addProperty("lifetime",1);row.addProperty("opacity",opacity);
                    row.addProperty("argb",String.format("%08x",nativeArgb));row.addProperty("referenceNonBlackPixels",pixels);row.addProperty("maximumPixelChannelError",error);row.addProperty("comparedChannels",compared);row.addProperty("gameTick",Minecraft.getInstance().level.getGameTime());
                    row.add("draws",new GsonBuilder().create().toJsonTree(DRAWS));
                    writeImage(row,"actual",actual.asByteArray());writeImage(row,"white",white.asByteArray());FRAMES.add(row);
                    if(pixels==0||error>1||DRAWS.size()!=2)throw new IllegalStateException("colour framebuffer/VBO mismatch profile="+profile+" frame="+phase+" pixels="+pixels+" maximumChannelError="+error+" draws="+DRAWS.size());
                }
            }
        }finally{rendering=false;if(target!=null)target.destroyBuffers();stack.popMatrix();RenderSystem.applyModelViewMatrix();baseline.restore();}
    }
    private static com.mojang.blaze3d.platform.NativeImage draw(TextureTarget target,ArenaEffect effect,net.minecraft.client.Camera camera,int argb,String phase){
        target.clear(Minecraft.ON_OSX);target.bindWrite(true);expectedArgb=argb;side=phase;
        var before=ArenaParticleShaderClientProbe.State.capture().json();rendering=true;
        try{ArenaEffectRenderer.render(List.of(effect),camera,0);}finally{rendering=false;}
        if(!before.equals(ArenaParticleShaderClientProbe.State.capture().json()))throw new IllegalStateException("actual colour renderer leaked caller GL state");
        // Screenshot.takeScreenshot calls downloadTexture(0,true), forcing A=255.
        // Download the real attachment with false so the alpha comparison is genuine.
        int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        int binding=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);var image=new NativeImage(256,256,false);
        try{GlStateManager._bindTexture(target.getColorTextureId());image.downloadTexture(0,false);image.flipY();return image;}
        catch(Throwable failure){image.close();throw failure;}
        finally{GlStateManager._bindTexture(binding);GlStateManager._activeTexture(active);}
    }
    /** Existing VertexBuffer hook runs after Shader.apply, immediately before real glDrawElements. */
    public static void observeActualDraw(){
        if(!rendering)return;int program=GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        if(program!=ArenaShaders.particleAlphaTestShader().getId())throw new IllegalStateException("colour draw not using production shader");
        int attribute=GL20.glGetAttribLocation(program,"Color"),buffer=GL20.glGetVertexAttribi(attribute,GL20.GL_VERTEX_ATTRIB_ARRAY_BUFFER_BINDING);
        int stride=GL20.glGetVertexAttribi(attribute,GL20.GL_VERTEX_ATTRIB_ARRAY_STRIDE);if(buffer<=0||stride!=DefaultVertexFormat.PARTICLE.getVertexSize()||stride!=28)throw new IllegalStateException("colour actual VBO layout differs");
        int binding=GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        try(var memory=MemoryStack.stackPush()){
            var data=memory.malloc(stride*4);GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,buffer);GL15.glGetBufferSubData(GL15.GL_ARRAY_BUFFER,0,data);
            int[] expected={(expectedArgb>>>16)&255,(expectedArgb>>>8)&255,expectedArgb&255,expectedArgb>>>24};var values=new ArrayList<List<Integer>>();
            for(int vertex=0;vertex<4;vertex++){var rgba=new ArrayList<Integer>();for(int c=0;c<4;c++){int value=data.get(vertex*stride+20+c)&255;if(value!=expected[c])throw new IllegalStateException("native colour differs in submitted VBO vertex="+vertex+" channel="+c);rgba.add(value);}values.add(rgba);}
            var row=new JsonObject();row.addProperty("side",side);row.addProperty("afterShaderApplyBeforeGlDrawElements",true);row.addProperty("program",program);row.addProperty("buffer",buffer);row.addProperty("stride",stride);row.add("vertexRgba",new GsonBuilder().create().toJsonTree(values));DRAWS.add(row);
        }finally{GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER,binding);}
    }
    private static void writeImage(JsonObject row,String kind,byte[] bytes)throws Exception{String name=String.format("%04d-%s.png",index,kind);archive.putNextEntry(new ZipEntry(name));archive.write(bytes);archive.closeEntry();row.addProperty(kind+"File",name);row.addProperty(kind+"Sha256",hash(bytes));}
    private static Integer finish(){done=true;cleanup();try{Files.createDirectories(output);var raw=new JsonObject();raw.addProperty("scenario",SCENARIO);raw.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));raw.addProperty("passed",failures==0);raw.addProperty("failure",failure);raw.add("frames",new GsonBuilder().create().toJsonTree(FRAMES));raw.addProperty("scope","seven actual low-byte source profiles/eight supplied clocks and root opacity; production emitter/VBO/shader and112 deterministic texture-reference/framebuffer PNGs,not natural attack/ANI/original pixels");var receipt=output.resolve("receipt.json");Files.writeString(receipt,new GsonBuilder().setPrettyPrinting().create().toJson(raw)+"\n");for(var p:List.of(receipt,output.resolve("frames.zip"))){if(!Files.isRegularFile(p))continue;var a=new JsonObject();a.addProperty("path",root().relativize(p).toString().replace('\\','/'));a.addProperty("sha256",hash(Files.readAllBytes(p)));a.addProperty("kind",p.equals(receipt)?"particle-colour-trace":"particle-colour-frames");ARTIFACTS.add(a);}CapsuleArena.LOGGER.info("[Arena particle colour client] passed={} frames={}",failures==0,FRAMES.size());}catch(Exception e){failures++;CapsuleArena.LOGGER.error("colour evidence failed",e);}return failures;}
    public static void cleanup(){rendering=false;if(archive!=null){try{archive.close();}catch(Exception e){failure=e.toString();}archive=null;}}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static String hash(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}
