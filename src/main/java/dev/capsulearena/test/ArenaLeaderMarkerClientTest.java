package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.battle.*;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.hud.ArenaLeaderMarkerRenderer;
import dev.capsulearena.entity.UnitEntity;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.glfw.GLFW;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** One natural Leader opening, actual source atlases/world renderer at three
 * framebuffer/GUI sizes, real item transport, and empty world-render fences.
 * Camera/arena are deterministic MC fixtures, NOT original-game pixels. */
public final class ArenaLeaderMarkerClientTest implements ArenaLeaderMarkerRenderer.FrameObserver {
    public static final String SCENARIO="runtime_render_leader_marks";
    private static final int[][] SIZES={{1280,720,2},{1280,960,3},{1600,720,3}};
    private static final ArenaLeaderMarkerClientTest OBSERVER=new ArenaLeaderMarkerClientTest();
    private static final List<JsonObject> CAPTURES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static final Map<String,NativeImage> TEXTURES=new HashMap<>();
    private static SourceLeaderMatchController match;
    private static UnitEntity ally,enemy;
    private static int localId,allyId,enemyId,stage,ticks,sample,failures,oldWidth,oldHeight,oldScale,oldSelected;
    private static boolean done,saved,restoring,requested,ctrlDown,closed;
    private static long removedFence,closedFence,closedRemovalObservedFence=-1,deathObservedFence=-1;
    private static GameType oldType;
    private static Vec3 oldPosition;
    private static float oldYaw,oldPitch;
    private static CompletableFuture<Void> work;
    private static NativeImage before;
    private static Matrix4f matrix;
    private static JsonObject cameraFrame;
    private static List<ArenaLeaderMarkerRenderer.Draw> frameDraws=List.of();
    private static Path output;
    private static JsonArray trace=new JsonArray();
    private ArenaLeaderMarkerClientTest(){}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void resetForBatch(){
        match=null;ally=enemy=null;stage=ticks=sample=failures=0;done=saved=restoring=requested=ctrlDown=closed=false;work=null;oldPosition=null;
        removedFence=closedFence=closedRemovalObservedFence=deathObservedFence=-1;CAPTURES.clear();ARTIFACTS.clear();trace=new JsonArray();ArenaLeaderMarkerRenderer.setFrameObserver(null);ArenaLeaderMarkerRenderer.clear();
    }
    private static net.minecraft.server.level.ServerPlayer pilot(){var m=Minecraft.getInstance();return m.getSingleplayerServer().getPlayerList().getPlayer(m.player.getUUID());}
    private static CompletableFuture<Void> server(Runnable r){var f=new CompletableFuture<Void>();Minecraft.getInstance().getSingleplayerServer().execute(()->{try{r.run();f.complete(null);}catch(Throwable t){f.completeExceptionally(t);}});return f;}
    private static void require(boolean b,String s){if(!b)throw new IllegalStateException(s);}
    private static void ctrl(boolean b){ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(),b?GLFW.GLFW_PRESS:GLFW.GLFW_RELEASE);ctrlDown=b;}
    private static void next(){stage++;ticks=0;work=null;requested=false;}
    private static void nextKeepingWork(){var f=work;next();work=f;}
    public static Integer tick(){
        if(done)return failures;var m=Minecraft.getInstance();
        try{
            if(++ticks>260)throw new IllegalStateException("Leader display stage timeout "+stage);
            if(restoring){if(work!=null && work.isDone()){work.join();if(m.player.getVehicle()==null && m.getWindow().getWidth()==oldWidth && m.getWindow().getHeight()==oldHeight && m.options.guiScale().get()==oldScale)return finish(true);}return null;}
            switch(stage){
                case 0->{if(m.screen!=null || m.getOverlay()!=null)return null;
                    if(work==null){oldWidth=m.getWindow().getWidth();oldHeight=m.getWindow().getHeight();oldScale=m.options.guiScale().get();output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/leader-marks-")+UUID.randomUUID());Files.createDirectories(output);
                        work=server(()->{var p=pilot();require(p.getVehicle()==null,"Leader display clean passenger fixture");oldType=p.gameMode.getGameModeForPlayer();oldPosition=p.position();oldYaw=p.getYRot();oldPitch=p.getXRot();oldSelected=p.getInventory().selected;saved=true;p.setGameMode(GameType.CREATIVE);
                            // Mounted source movement owns vertical integration and
                            // deliberately resets noGravity. Do not arrange one
                            // flying pilot and stationary unmounted actors: after
                            // the natural 3s opening they are in different arenas.
                            Vec3 at=oldPosition;p.setYRot(0);p.setXRot(0);
                            match=new SourceLeaderMatchController(p.serverLevel(),60,4,1);var life=new SourceBattleLifeRuntime.UnitCarrier(3,65535,3,1001);
                            ally=match.spawn(UUID.randomUUID(),1,"10001",life,at.add(-12,0,45),0);var g=match.spawn(p.getUUID(),1,"10001",life,at,0);
                            enemy=match.spawn(UUID.randomUUID(),2,"10001",life,at.add(12,0,45),0);var other=match.spawn(UUID.randomUUID(),2,"10001",life,at.add(0,0,60),0);
                            require(g!=null && ally!=null && enemy!=null && other!=null,"Leader display four seats");localId=g.getId();allyId=ally.getId();enemyId=enemy.getId();
                            for(var e:new UnitEntity[]{g,ally,enemy,other}){e.setNoAi(true);e.setNoGravity(true);}
                            require(g.setSourceCombatItem(51038,1) && p.startRiding(g,true) && match.start(),"Leader display actual mount/start");});return null;}
                    if(!work.isDone())return null;work.join();next();}
                case 1->{if(!(m.player.getVehicle() instanceof UnitEntity g) || !(m.level.getEntity(allyId) instanceof UnitEntity a) || !(m.level.getEntity(enemyId) instanceof UnitEntity e) || !a.isSourceLeader() || !e.isSourceLeader())return null;
                    require(g.isSourceMatchAlly(a) && a.isAlliedTo(g) && !g.isSourceMatchAlly(e) && a.getSourceMatchTeamRaw()==1 && e.getSourceMatchTeamRaw()==2 && g.getSourceMatchAuthority().equals(e.getSourceMatchAuthority()),"round-scoped entity team S2C failed");
                    trace.add("natural3s mark S2C and server-owned round/team identity; friendly/enemy UVs distinct");arrange(0);next();}
                case 2->{if(CAPTURES.size()<sample+1){if(ticks>=8)requested=true;return null;}
                    require(CAPTURES.get(sample).get("passed").getAsBoolean(),"Leader native world framebuffer mismatch sample"+sample);
                    if(++sample<3){arrange(sample);ticks=0;return null;}
                    trace.add("three actual world framebuffer/GUI scales; projected camera billboards, native two atlases and UV/alpha composition");removedFence=ArenaLeaderMarkerRenderer.completedPasses();ctrl(true);next();}
                case 3->{if(ticks>=4 && ctrlDown)ctrl(false);
                    var g=(UnitEntity)m.player.getVehicle();var a=(UnitEntity)m.level.getEntity(allyId);
                    if(!g.isSourceLeader() || a.isSourceLeader() || g.getSourceCombatItemRemain()!=0 || ArenaLeaderMarkerRenderer.completedPasses()<=removedFence)return null;
                    require(ArenaLeaderMarkerRenderer.lastDraws().stream().noneMatch(d->d.entityId()==allyId),"old Leader queued after real item S2C");
                    trace.add("physicalCtrl -> realC2S/naturalrelease/S2C mark transfer; old ally has zero queued world displays after render fence");
                    work=server(()->{var g1=(UnitEntity)pilot().getVehicle();g1.getAttackFSM().getGuardSystem().restoreCapacity(0);g1.setHealth(.04f);enemy.applySourceProjectileHit(g1,41002);require(!g1.isAlive(),"real contact death failed");});nextKeepingWork();}
                case 4->{if(!work.isDone())return null;work.join();var g=(UnitEntity)m.player.getVehicle();if(!g.isSourceRespawning())return null;
                    if(deathObservedFence<0){deathObservedFence=ArenaLeaderMarkerRenderer.completedPasses();return null;}
                    if(ArenaLeaderMarkerRenderer.completedPasses()<=deathObservedFence)return null;
                    require(ArenaLeaderMarkerRenderer.lastDraws().stream().noneMatch(d->d.entityId()==localId),"dead pilot leaked Leader billboard");
                    trace.add("actual41002 contact death -> local mark/no queued dead displays");work=server(()->match.close());nextKeepingWork();closedFence=ArenaLeaderMarkerRenderer.completedPasses();}
                case 5->{if(!work.isDone())return null;work.join();if(m.level.getEntity(allyId)!=null || m.level.getEntity(enemyId)!=null || m.player.getVehicle()!=null)return null;
                    // A frame since the SERVER close request may predate client
                    // removal packets. Fence after observing their actual receipt.
                    if(closedRemovalObservedFence<0){closedRemovalObservedFence=ArenaLeaderMarkerRenderer.completedPasses();return null;}
                    if(ArenaLeaderMarkerRenderer.completedPasses()<=closedRemovalObservedFence)return null;
                    require(ArenaLeaderMarkerRenderer.lastDraws().isEmpty(),"closed Leader match leaked world display queue");closed=true;trace.add("owned match close/entity removal -> actual empty world render fence; no cached mark effects");cleanup();}
            }
            return null;
        }catch(Throwable t){failures++;trace.add("failure: "+t);CapsuleArena.LOGGER.error("[ArenaLeaderMarkerClientTest] stage={}",stage,t);if(restoring)return finish(false);cleanup();return null;}
    }
    private static void arrange(int i){var m=Minecraft.getInstance();var s=SIZES[i];m.options.guiScale().set(s[2]);m.getWindow().setWindowed(s[0],s[1]);m.resizeDisplay();ArenaLeaderMarkerRenderer.setFrameObserver(OBSERVER);}
    @Override public void beforeDraw(Matrix4f mv,Matrix4f projection,List<ArenaLeaderMarkerRenderer.Draw> draws){
        if(!requested || before!=null)return;matrix=new Matrix4f(projection).mul(mv);frameDraws=draws;
        var m=Minecraft.getInstance();var camera=m.gameRenderer.getMainCamera();cameraFrame=new JsonObject();
        cameraFrame.add("position",new Gson().toJsonTree(camera.getPosition()));cameraFrame.add("direction",new Gson().toJsonTree(camera.getLookVector()));
        cameraFrame.add("modelView",new Gson().toJsonTree(mv.get(new float[16])));cameraFrame.add("projection",new Gson().toJsonTree(projection.get(new float[16])));
        var actors=new JsonObject();for(int id:new int[]{localId,allyId,enemyId}){var e=m.level.getEntity(id);if(e!=null)actors.add(Integer.toString(id),new Gson().toJsonTree(e.position()));}
        cameraFrame.add("actualActorPositions",actors);before=Screenshot.takeScreenshot(m.getMainRenderTarget());
    }
    private record Rect(ArenaLeaderMarkerRenderer.Draw draw,double x,double y,double w,double h){}
    private static List<Rect> projected(int w,int h){
        List<Rect> out=new ArrayList<>();
        for(var d:frameDraws){var q=d.quad();List<Vector4f> p=new ArrayList<>();
            for(var c:q.corners()){var v=new Vector4f((float)c.x(),(float)c.y(),(float)c.z(),1).mul(matrix);if(v.w<=0){p.clear();break;}v.div(v.w);p.add(v);}
            if(p.size()!=4)continue;double x=(p.get(0).x+1)*w/2.,y=(1-p.get(0).y)*h/2.,rw=(p.get(3).x-p.get(0).x)*w/2.,rh=(p.get(0).y-p.get(1).y)*h/2.;
            require(rw>0 && rh>0,"native billboard direction mirrored");out.add(new Rect(d,x,y,rw,rh));
        }
        return out;
    }
    private static NativeImage texture(String name)throws Exception{
        var cached=TEXTURES.get(name);if(cached!=null)return cached;try(var in=Minecraft.getInstance().getResourceManager().open(net.minecraft.resources.ResourceLocation.parse(name))){cached=NativeImage.read(in);TEXTURES.put(name,cached);return cached;}
    }
    private static JsonObject compare(NativeImage start,NativeImage after)throws Exception{
        var rects=projected(after.getWidth(),after.getHeight());int covered=0,changed=0,mismatches=0,max=0;Map<String,Integer> perDraw=new TreeMap<>();
        for(int y=1;y<after.getHeight();y+=2)for(int x=1;x<after.getWidth();x+=2){
            int base=start.getPixelRGBA(x,y),actual=after.getPixelRGBA(x,y);double[] expected={base&255,(base>>>8)&255,(base>>>16)&255};boolean edge=false,painted=false;
            for(var r:rects){double px=x+.5,py=y+.5;if(px<r.x || py<r.y || px>=r.x+r.w || py>=r.y+r.h)continue;
                if(Math.min(Math.min(px-r.x,r.x+r.w-px),Math.min(py-r.y,r.y+r.h-py))<1){edge=true;break;}
                var q=r.draw.quad();var im=texture(q.texture());double tx=(q.u0()+(px-r.x)/r.w*(q.u1()-q.u0()))*im.getWidth(),ty=(q.v0()+(py-r.y)/r.h*(q.v1()-q.v0()))*im.getHeight();
                if(Math.abs(tx-Math.rint(tx))<.02 || Math.abs(ty-Math.rint(ty))<.02){edge=true;break;}
                int texel=im.getPixelRGBA(Math.floorMod((int)Math.floor(tx),im.getWidth()),Math.floorMod((int)Math.floor(ty),im.getHeight()));
                double a=((texel>>>24)&255)/255.*((q.argb()>>>24)&255)/255.;if(a<=8/255.)continue;
                int[] tint={(q.argb()>>>16)&255,(q.argb()>>>8)&255,q.argb()&255};
                for(int c=0;c<3;c++)expected[c]=((texel>>>(c*8))&255)*tint[c]/255.*a+expected[c]*(1-a);
                painted=true;perDraw.merge(r.draw.entityId()+"/"+q.id(),1,Integer::sum);
            }
            if(edge)continue;if(painted)covered++;if((base&0xffffff)!=(actual&0xffffff))changed++;
            int e=0;for(int c=0;c<3;c++)e=Math.max(e,(int)Math.round(Math.abs(expected[c]-((actual>>>(c*8))&255))));max=Math.max(max,e);if(e>4)mismatches++;
        }
        var r=new JsonObject();r.addProperty("framebufferWidth",after.getWidth());r.addProperty("framebufferHeight",after.getHeight());r.addProperty("guiScale",Minecraft.getInstance().getWindow().getGuiScale());r.addProperty("coveredSamples",covered);r.addProperty("changedSamples",changed);r.addProperty("mismatches",mismatches);r.addProperty("maxRgbError",max);r.addProperty("drawCount",frameDraws.size());r.add("perDrawSamples",new Gson().toJsonTree(perDraw));r.add("draws",new Gson().toJsonTree(frameDraws));r.add("cameraFrame",cameraFrame);
        boolean each=List.of(allyId+"/lower",allyId+"/upper",enemyId+"/lower",enemyId+"/upper").stream().allMatch(k->perDraw.getOrDefault(k,0)>=64);
        r.addProperty("passed",covered>=256 && changed>=256 && mismatches==0 && each && frameDraws.size()==4);return r;
    }
    @Override public void afterDraw(){
        if(before==null)return;requested=false;var start=before;before=null;
        try(start;var after=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            var r=compare(start,after);r.addProperty("layoutIndex",sample);var a=output.resolve(sample+"-before.png");var b=output.resolve(sample+"-after.png");start.writeToFile(a);after.writeToFile(b);r.add("before",artifact(a));r.add("after",artifact(b));CAPTURES.add(r);CapsuleArena.LOGGER.info("[ArenaLeaderMarkerClientTest] sample={} passed={} mismatch={} coverage={}",sample,r.get("passed"),r.get("mismatches"),r.get("coveredSamples"));
        }catch(Throwable t){var r=new JsonObject();r.addProperty("passed",false);r.addProperty("error",t.toString());CAPTURES.add(r);}
    }
    public static void cleanup(){
        ArenaLeaderMarkerRenderer.setFrameObserver(null);requested=false;if(before!=null){before.close();before=null;}TEXTURES.values().forEach(NativeImage::close);TEXTURES.clear();
        if(ctrlDown)ctrl(false);if(restoring || (!saved && match==null))return;restoring=true;ticks=0;var m=Minecraft.getInstance();m.options.guiScale().set(oldScale);m.getWindow().setWindowed(oldWidth,oldHeight);m.resizeDisplay();
        work=server(()->{var p=pilot();if(match!=null)match.close();if(saved){p.stopRiding();p.setGameMode(oldType);p.teleportTo(oldPosition.x,oldPosition.y,oldPosition.z);p.setYRot(oldYaw);p.setXRot(oldPitch);p.getInventory().selected=oldSelected;}});
    }
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath();}
    private static JsonObject artifact(Path p)throws Exception{var r=new JsonObject();r.addProperty("path",root().relativize(p).toString().replace('\\','/'));r.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))));return r;}
    private static int finish(boolean clean){
        if(!clean)failures++;try{var r=new JsonObject();r.addProperty("scenario",SCENARIO);r.addProperty("passed",failures==0 && clean && closed && CAPTURES.size()==3);r.addProperty("cleanupPassed",clean);r.addProperty("displayRestored",clean);r.addProperty("captureCount",CAPTURES.size());r.addProperty("markRemovedFence",removedFence);r.addProperty("closedFence",closedFence);r.addProperty("closedWorldQueueEmpty",closed);r.addProperty("originalParity",false);r.addProperty("nativeBoundsParity",false);r.addProperty("connectedMultiplayer",false);r.add("trace",trace);r.add("captures",new Gson().toJsonTree(CAPTURES));
            var path=output.resolve("leader-marks.json");Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n",StandardCharsets.UTF_8);ARTIFACTS.add(artifact(path));for(var c:CAPTURES)for(var k:List.of("before","after"))if(c.has(k))ARTIFACTS.add(c.getAsJsonObject(k));
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("[ArenaLeaderMarkerClientTest] receipt",e);}done=true;return failures;
    }
}
