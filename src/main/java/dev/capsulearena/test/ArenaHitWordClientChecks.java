package dev.capsulearena.test;
import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import com.mojang.blaze3d.platform.NativeImage;
import dev.capsulearena.client.hud.ArenaHitWordRenderer;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
/** Same-frame actual word pass vs framebuffer baseline, entered only by a natural contact payload. */
public final class ArenaHitWordClientChecks implements ArenaHitWordRenderer.Observer {
    private static final ArenaHitWordClientChecks OBSERVER=new ArenaHitWordClientChecks();
    private static Path output;private static NativeImage before;private static List<Integer> ids=List.of();
    private static final JsonArray frames=new JsonArray();private static boolean enabled;
    private static final Set<Integer> phases=new HashSet<>();private static int capturePhase;
    private static boolean selectedQuad;private static int selectedOwner=-1,selectedTarget=-1,selectedPower=-1;
    private static List<ArenaHitWordRenderer.Draw> selectedDraws=List.of();
    public static void begin(Path path){clear();output=path;try{Files.createDirectories(path);}catch(java.io.IOException e){throw new IllegalStateException("word capture directory",e);}enabled=true;ArenaHitWordRenderer.setObserver(OBSERVER);}
    public static void begin(Path path,int owner,int target,int power){begin(path);selectedQuad=true;selectedOwner=owner;selectedTarget=target;selectedPower=power;}
    public static void clear(){enabled=false;selectedQuad=false;selectedOwner=selectedTarget=selectedPower=-1;selectedDraws=List.of();if(before!=null)before.close();before=null;frames.asList().clear();phases.clear();ArenaHitWordRenderer.setObserver(null);}
    public static void end(){enabled=false;if(before!=null)before.close();before=null;ArenaHitWordRenderer.setObserver(null);}
    public static boolean passed(){return phases.size()==4&&frames.asList().stream().anyMatch(v->v.getAsJsonObject().get("changedPixels").getAsInt()>0);}
    public static JsonArray frames(){return frames.deepCopy();}
    @Override public void beforeDraw(List<Integer> value){
        // Kept for the observer interface; real renderer supplies current
        // subframe samples below, never the previous frame's draw ages.
        beforeDrawCurrent(ArenaHitWordRenderer.lastDraws());
    }
    @Override public void beforeDrawCurrent(List<ArenaHitWordRenderer.Draw> current){
        if(selectedQuad)return;
        captureBefore(current);
    }
    @Override public void beforeWordDraw(ArenaHitWordRenderer.Draw draw){
        if(selectedQuad&&draw.ownerId()==selectedOwner&&draw.targetId()==selectedTarget&&draw.weaponPowerRaw()==selectedPower){
            selectedDraws=List.of(draw);captureBefore(selectedDraws);
        }
    }
    @Override public void afterWordDraw(){if(selectedQuad)captureAfter();}
    private static void captureBefore(List<ArenaHitWordRenderer.Draw> current){
        var value=current.stream().map(ArenaHitWordRenderer.Draw::gridId).toList();
        if(!enabled||frames.size()>=4||value.isEmpty())return;
        capturePhase=0;
        if(!current.isEmpty()){
            var d=current.getFirst();int type=dev.capsulearena.combat.SourceHitWordRegistry.get(d.gridId()).animationType();
            int tail=type==0?78:type==1?44:60;
            capturePhase=d.sourceUpdates()>=tail?3:d.sourceUpdates()>=24?2:d.sourceUpdates()>=7?1:0;
        }
        if(phases.contains(capturePhase))return;
        ids=List.copyOf(value);before=takeFrame();
    }
    @Override public void afterDraw(){
        if(!selectedQuad)captureAfter();
    }
    private static void captureAfter(){
        if(before==null)return;
        try(var after=takeFrame()){
            int changed=0;for(int y=0;y<before.getHeight();y++)for(int x=0;x<before.getWidth();x++)
                if(before.getPixelRGBA(x,y)!=after.getPixelRGBA(x,y))changed++;
            var row=new JsonObject();row.addProperty("changedPixels",changed);row.addProperty("wordIds",ids.toString());
            row.addProperty("phase",capturePhase);phases.add(capturePhase);
            row.addProperty("cinematic",dev.capsulearena.client.camera.ArenaSpecialCameraController.active());
            row.addProperty("selectedQuadOnly",selectedQuad);
            row.add("actualWordDraws",new Gson().toJsonTree(selectedQuad?selectedDraws:ArenaHitWordRenderer.lastDraws()));
            row.add("before",save(before,"word-"+frames.size()+"-before.png"));row.add("after",save(after,"word-"+frames.size()+"-after.png"));frames.add(row);
        }catch(Exception e){throw new IllegalStateException("word framebuffer capture failed",e);}
        finally{before.close();before=null;}
    }
    private static JsonObject save(NativeImage image,String name)throws Exception{
        var path=output.resolve(name);image.writeToFile(path);var bytes=Files.readAllBytes(path);
        var root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();
        var row=new JsonObject();row.addProperty("path",root.relativize(path).toString().replace('\\','/'));
        row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));return row;
    }
    /** Readback must not change the texture/framebuffer that the real quad uses. */
    private static NativeImage takeFrame(){
        int active=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE);
        int texture=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_TEXTURE_BINDING_2D);
        int read=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER_BINDING);
        int draw=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int pack=org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_PACK_ALIGNMENT);
        try{return Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());}
        finally{
            com.mojang.blaze3d.systems.RenderSystem.activeTexture(active);
            com.mojang.blaze3d.systems.RenderSystem.bindTexture(texture);
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER,read);
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER,draw);
            org.lwjgl.opengl.GL11.glPixelStorei(org.lwjgl.opengl.GL11.GL_PACK_ALIGNMENT,pack);
        }
    }
}
