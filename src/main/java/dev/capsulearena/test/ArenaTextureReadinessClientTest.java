package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ArenaTextureManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Actual native texture manager/GPU admission and scoped failure/recovery.
 * No user files are corrupted and no pre-existing cache entry is replaced.
 * This is not a source model/particle UV, pixel-parity or combat phase gate. */
public final class ArenaTextureReadinessClientTest {
    public static final String SCENARIO="runtime_render_texture_readiness";
    private static final List<JsonObject> ARTIFACTS=new ArrayList<>();
    private static JsonObject observation=new JsonObject();
    private static ResourceLocation selected,alias;
    private static Path output;
    private static int ticks,failures;
    private static boolean exercised,framed,done,cleanupPassed;
    private static String failure="";
    private ArenaTextureReadinessClientTest(){}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void resetForBatch(){
        cleanup();ARTIFACTS.clear();observation=new JsonObject();selected=alias=null;
        ticks=failures=0;exercised=framed=done=cleanupPassed=false;failure="";
        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/texture-readiness-")+UUID.randomUUID());
    }
    public static void cleanup(){
        if(selected==null&&alias==null)return;
        // The candidate was absent before this case, and recovery installs a
        // real owned SimpleTexture before removal. Never release the shared
        // native missing texture through TextureManager.release().
        var manager=Minecraft.getInstance().getTextureManager();
        cleanupPassed=true;
        for(var location:new ResourceLocation[]{selected,alias}){
            if(location==null)continue;
            ArenaTextureManager.invalidateTexture(location);
            var texture=manager.getTexture(location,null);
            if(texture!=null&&texture!=MissingTextureAtlasSprite.getTexture())manager.release(location);
            cleanupPassed&=manager.getTexture(location,null)==null;
        }
        selected=alias=null;
    }
    public static Integer tick(){
        if(done)return failures;
        if(++ticks>100){failure="texture readiness frame timeout";failures++;return finish();}
        try{
            if(!exercised&&ticks>=3){exercise();exercised=true;}
            if(framed)return finish();
        }catch(Throwable error){failure=error.toString();failures++;CapsuleArena.LOGGER.error("[Arena texture readiness] failed",error);return finish();}
        return null;
    }
    private static void exercise()throws Exception{
        var minecraft=Minecraft.getInstance();var manager=minecraft.getTextureManager();
        int bindingBefore=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        var resources=minecraft.getResourceManager();
        selected=resources.listResources("textures/"+ContentIdentity.root(),p->p.getPath().endsWith(".png")&&!p.getPath().endsWith("/missing.png"))
                .keySet().stream().sorted(java.util.Comparator.comparing(Object::toString))
                .filter(p->p.getNamespace().equals(ContentIdentity.namespace())&&manager.getTexture(p,null)==null).findFirst().orElseThrow();
        observation.addProperty("resource",selected.toString());observation.addProperty("initialNativeEntryAbsent",true);
        byte[] source;try(var stream=resources.getResource(selected).orElseThrow().open()){source=stream.readAllBytes();}
        observation.addProperty("sourcePngSha256",hash(source));
        Files.createDirectories(output);Path sourcePath=output.resolve("source.png");Files.write(sourcePath,source);artifact(sourcePath,"texture-readiness-source-png");
        byte[] expected;int width,height;
        try(var image=NativeImage.read(new java.io.ByteArrayInputStream(source))){
            width=image.getWidth();height=image.getHeight();expected=rgba(image.getPixelsRGBA());
        }
        require(ArenaTextureManager.ensureRegisteredIfAvailable(selected),"real packaged texture was not admitted");
        var admitted=manager.getTexture(selected,null);
        require(admitted!=null&&admitted!=MissingTextureAtlasSprite.getTexture(),"file existence was mistaken for native readiness");
        var gpu=readGpu(admitted);
        require(gpu.width==width&&gpu.height==height&&java.util.Arrays.equals(gpu.rgba,expected),"actual uploaded RGBA differs from decoded source PNG");
        observation.addProperty("width",width);observation.addProperty("height",height);
        observation.addProperty("decodedRgbaSha256",hash(expected));observation.addProperty("gpuRgbaSha256",hash(gpu.rgba));
        observation.addProperty("comparedBytes",expected.length);observation.addProperty("nativeTextureId",admitted.getId());
        long queries=ArenaTextureManager.uploadReadinessQueryCount();
        require(ArenaTextureManager.ensureRegisteredIfAvailable(selected),"verified resident was not reusable");
        require(ArenaTextureManager.uploadReadinessQueryCount()==queries,"cached admission synchronizes GPU readiness on every draw");
        observation.addProperty("cachedAdmissionAddsNoGpuQuery",true);
        Path gpuPath=output.resolve("initial-gpu-rgba.bin");Files.write(gpuPath,gpu.rgba);artifact(gpuPath,"texture-readiness-initial-gpu-rgba");
        var missing=MissingTextureAtlasSprite.getTexture();var missingBefore=readGpu(missing);
        int missingId=missing.getId();
        manager.register(selected,new AbstractTexture(){
            @Override public void load(ResourceManager ignored)throws IOException{throw new IOException("owned texture admission refusal fixture");}
        });
        require(manager.getTexture(selected,null)==missing,"native failure fixture did not install its real missing singleton");
        boolean first=ArenaTextureManager.ensureRegisteredIfAvailable(selected),second=ArenaTextureManager.ensureRegisteredIfAvailable(selected);
        require(!first&&!second,"failed decode/native missing mapping became a successful cache hit");
        observation.addProperty("failedFirstAdmitted",first);observation.addProperty("failedSecondAdmitted",second);
        ArenaTextureManager.invalidateTexture(selected);
        require(ArenaTextureManager.ensureRegisteredIfAvailable(selected),"scoped reload failed to recover the actual PNG");
        var recovered=readGpu(manager.getTexture(selected,null));
        require(java.util.Arrays.equals(recovered.rgba,expected),"recovered native GPU content differs");
        Path recoveredPath=output.resolve("recovered-gpu-rgba.bin");Files.write(recoveredPath,recovered.rgba);artifact(recoveredPath,"texture-readiness-recovered-gpu-rgba");
        var missingAfter=readGpu(missing);
        require(missing.getId()==missingId&&java.util.Arrays.equals(missingAfter.rgba,missingBefore.rgba),"shared missing singleton was released or changed");
        observation.addProperty("recoveredRgbaSha256",hash(recovered.rgba));observation.addProperty("sharedMissingIdUnchanged",true);
        observation.addProperty("sharedMissingRgbaUnchanged",true);
        alias=ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),"textures/internal/texture-readiness-missing-"+UUID.randomUUID()+".png");
        require(manager.getTexture(alias,null)==null,"owned fallback probe key was already present");
        ArenaTextureManager.ensureRegistered(alias);var firstAlias=manager.getTexture(alias,null);
        require(firstAlias!=null&&firstAlias!=missing,"explicit source fallback was not registered as its own texture");
        ArenaTextureManager.ensureRegistered(alias);var secondAlias=manager.getTexture(alias,null);
        require(firstAlias==secondAlias,"fallback was read/allocated/registered again on the next draw admission");
        require(!ArenaTextureManager.ensureRegisteredIfAvailable(alias),"placeholder was misreported as the requested real texture");
        observation.addProperty("fallbackObjectStable",true);observation.addProperty("fallbackReportedAsReal",false);
        var effects=dev.capsulearena.vfx.ArenaEffectManager.getInstance();
        long before=effects.createdEffectCount();
        var definition=effects.getOrLoadEffectDef("Fxrs\\0000.zfx");
        var preparation=effects.directAssetPreparation("Fxrs\\0000.zfx");
        require(definition!=null&&preparation!=null&&preparation.meshModels().contains("0398.mod"),"literal mesh resource was not prepared on effect load");
        require(effects.createdEffectCount()==before,"resource preparation created live effect instances");
        require(preparation.unavailableAssets().isEmpty(),"literal mesh/material resource unavailable");
        for(var model:preparation.meshModels())require(dev.capsulearena.client.model.ArenaModelManager.isCached(
                ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/models/")+model)),"mesh preparation was deferred until particle draw");
        for(var texture:preparation.materialTextures())require(ArenaTextureManager.isAdmittedFromCache(ResourceLocation.parse(texture)),"mesh material texture is not already uploaded");
        observation.add("meshPreparation",new GsonBuilder().create().toJsonTree(preparation));
        observation.addProperty("assetPreparationCreatedNoEffects",true);
        require(GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)==bindingBefore,"texture admission leaked its GL binding into the next render pass");
        observation.addProperty("admissionBindingRestored",true);
    }
    private record Gpu(int width,int height,byte[] rgba){}
    private static Gpu readGpu(AbstractTexture texture)throws Exception{
        int previous=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D),alignment=GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        java.nio.ByteBuffer pixels=null;
        try{
            GlStateManager._bindTexture(texture.getId());GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT,1);
            int width=GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D,0,GL11.GL_TEXTURE_WIDTH);
            int height=GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D,0,GL11.GL_TEXTURE_HEIGHT);
            require(width>0&&height>0&&(long)width*height<=4_194_304,"invalid/unbounded native GPU texture");
            pixels=MemoryUtil.memAlloc(Math.multiplyExact(Math.multiplyExact(width,height),4));
            GL11.glGetTexImage(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
            byte[] bytes=new byte[pixels.remaining()];pixels.get(bytes);return new Gpu(width,height,bytes);
        }finally{if(pixels!=null)MemoryUtil.memFree(pixels);GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT,alignment);GlStateManager._bindTexture(previous);}
    }
    private static byte[] rgba(int[] packed){
        byte[] bytes=new byte[packed.length*4];int at=0;
        for(int pixel:packed)for(int channel=0;channel<4;channel++)bytes[at++]=(byte)(pixel>>>(channel*8));return bytes;
    }
    public static void afterWorldFrame(){
        if(!exercised||framed||done||!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"")))return;
        try{
            Files.createDirectories(output);
            try(var image=net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
                Path path=output.resolve("world-frame.png");Files.write(path,image.asByteArray());artifact(path,"texture-readiness-world-frame");
            }
            framed=true;
        }catch(Throwable error){failure=error.toString();failures++;framed=true;}
    }
    private static Integer finish(){
        done=true;
        try{
            cleanup();require(cleanupPassed,"owned native texture cache entry remained after cleanup");
            Files.createDirectories(output);var receipt=new JsonObject();receipt.addProperty("scenario",SCENARIO);
            receipt.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));receipt.addProperty("passed",failures==0&&framed);
            receipt.addProperty("failure",failure);receipt.addProperty("cleanupPassed",cleanupPassed);receipt.add("observation",observation);
            receipt.addProperty("scope","real MC texture decode/GPU bytes, native missing refusal and scoped recovery only; not model/particle UV, original pixels/PCM or combat-phase parity");
            Path path=output.resolve("receipt.json");Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(receipt)+"\n");artifact(path,"texture-readiness-trace");
        }catch(Throwable error){failures++;CapsuleArena.LOGGER.error("[Arena texture readiness] seal failed",error);}
        return failures;
    }
    private static void require(boolean condition,String message){if(!condition)throw new IllegalStateException(message);}
    private static String hash(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    private static void artifact(Path path,String kind)throws Exception{
        var row=new JsonObject();row.addProperty("path",root().relativize(path).toString().replace('\\','/'));row.addProperty("sha256",hash(Files.readAllBytes(path)));row.addProperty("kind",kind);ARTIFACTS.add(row);
    }
}
