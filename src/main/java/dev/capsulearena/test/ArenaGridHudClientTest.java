package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.level.GameType;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.battle.*;
import dev.capsulearena.client.ArenaGridClient;
import dev.capsulearena.client.hud.ArenaGridHudRenderer;
import dev.capsulearena.entity.UnitEntity;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Six actual source-sprite framebuffer compositions, two real deaths, explicit
 * selection and natural respawn; one hidden world. No original pixels claim. */
public final class ArenaGridHudClientTest implements ArenaGridHudRenderer.FrameObserver {
    public static final String SCENARIO="runtime_render_grid_dead_deck";
    private static final int[][] SIZES={{1280,720,2},{1280,960,3},{1600,720,3}};
    private static final ArenaGridHudClientTest OBSERVER=new ArenaGridHudClientTest();
    private static final List<JsonObject> CAPTURES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static SourceGridMatchController match;
    private static UnitEntity enemy;
    private static int stage,ticks,failures,sample,oldWidth,oldHeight,oldScale,oldSelected,replyBase;
    private static boolean done,saved,restoring,captureRequested,fenced;
    private static long closePass,firstClosedPass,secondClosedPass;
    private static GameType oldType;
    private static net.minecraft.world.phys.Vec3 oldPosition;
    private static float oldYaw,oldPitch;
    private static CompletableFuture<Void> work;
    private static NativeImage before;
    private static Path output;
    private static JsonArray trace=new JsonArray();
    private ArenaGridHudClientTest(){}
    public static void resetForBatch(){
        match=null;enemy=null;stage=ticks=failures=sample=0;done=saved=restoring=captureRequested=fenced=false;work=null;oldPosition=null;
        closePass=firstClosedPass=secondClosedPass=-1;CAPTURES.clear();ARTIFACTS.clear();trace=new JsonArray();ArenaGridClient.reset();ArenaGridHudRenderer.setFrameObserver(null);
    }
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static net.minecraft.server.level.ServerPlayer pilot(){var mc=Minecraft.getInstance();return mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());}
    private static CompletableFuture<Void> server(Runnable action){var f=new CompletableFuture<Void>();Minecraft.getInstance().getSingleplayerServer().execute(()->{try{action.run();f.complete(null);}catch(Throwable t){f.completeExceptionally(t);}});return f;}
    private static void kill(){var g=(UnitEntity)pilot().getVehicle();g.invulnerableTime=0;g.getAttackFSM().getGuardSystem().restoreCapacity(0);
        g.setHealth(dev.capsulearena.data.ArenaStatAdapter.SOURCE_HP_DAMAGE_TO_MC);enemy.applySourceProjectileHit(g,41002);
        if(g.isAlive())throw new IllegalStateException("Grid native deck fixture contact was not lethal");}
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try{
            if(++ticks>240)throw new IllegalStateException("Grid HUD stage timeout "+stage);
            if(restoring){if(work!=null && work.isDone()){work.join();if(mc.player.getVehicle()==null && ArenaGridClient.view()==null
                    && mc.getWindow().getWidth()==oldWidth && mc.getWindow().getHeight()==oldHeight && mc.options.guiScale().get()==oldScale)return finish(true);}return null;}
            switch(stage){
                case 0->{if(mc.screen!=null || mc.getOverlay()!=null)return null;
                    if(work==null){oldWidth=mc.getWindow().getWidth();oldHeight=mc.getWindow().getHeight();oldScale=mc.options.guiScale().get();
                        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/grid-deck-")+UUID.randomUUID());Files.createDirectories(output);
                        work=server(()->{var p=pilot();if(p.getVehicle()!=null)throw new IllegalStateException("Grid deck requires clean passenger fixture");
                            oldType=p.gameMode.getGameModeForPlayer();oldPosition=p.position();oldYaw=p.getYRot();oldPitch=p.getXRot();oldSelected=p.getInventory().selected;saved=true;p.setGameMode(GameType.CREATIVE);
                            match=new SourceGridMatchController(p.serverLevel(),180,2);var c=new SourceBattleLifeRuntime.UnitCarrier(2,334,3,1001);
                            var a=new SourceGridMatchController.Sortie("10001",Map.of("10001",c));var b=new SourceGridMatchController.Sortie("10005",Map.of("10005",c));
                            var g=match.spawnBanks(p.getUUID(),1,List.of(a,b,a,b),0,p.position(),p.getYRot());enemy=match.spawnBanks(UUID.randomUUID(),2,List.of(a),0,p.position().add(10,0,0),0);
                            if(g==null || enemy==null || !match.prepareSourceShipSelection(p.getUUID(),270001,0,0) || !match.start())throw new IllegalStateException("Grid deck explicit source ship/banks failed");
                            g.setNoAi(true);g.setNoGravity(true);enemy.setNoAi(true);enemy.setNoGravity(true);g.setSourceSpForTest(12345);
                            if(!p.startRiding(g,true))throw new IllegalStateException("Grid deck actual passenger mount failed");});return null;}
                    if(!work.isDone())return null;work.join();next();}
                case 1->{var v=ArenaGridClient.view();if(v==null || !v.running() || v.destroyed())return null;
                    work=server(ArenaGridHudClientTest::kill);nextKeepingWork();}
                case 2->{if(!work.isDone())return null;work.join();var v=ArenaGridClient.view();if(v==null || !v.destroyed() || v.sequence()!=1)return null;
                    arrange(0);record("actual41002 death -> real four-bank S2C; DEAD native66A0B0, no ship or Tab modal");next();}
                case 3->{if(!captureMatrix(0))return null;replyBase=ArenaGridClient.replies();ArenaKeyboardFixture.tapSlot(0);next();}
                case 4->{if(ArenaGridClient.replies()!=replyBase+1)return null;
                    if(ArenaGridClient.lastRejection()!=0x8af || !ArenaGridClient.view().destroyed())throw new IllegalStateException("native same-slot reject did not leave dead deck intact");
                    var v=ArenaGridClient.view();if(v.waitSeconds()!=0)return null;
                    closePass=ArenaGridHudRenderer.completedPasses();ArenaKeyboardFixture.tapSlot(1);next();}
                case 5->{var v=ArenaGridClient.view();var g=(UnitEntity)mc.player.getVehicle();
                    if(v==null || v.destroyed() || v.active()!=1 || !g.isAlive() || g.isSourceRespawning() || !g.getUnitId().equals("10005") || g.getSyncedSourceShieldMax()!=0)return null;
                    // A pass that began before the selection reached this client may still draw the deck:
                    // the fence starts when the new state is first seen here.
                    if(!fenced){closePass=ArenaGridHudRenderer.completedPasses();fenced=true;return null;}
                    if(ArenaGridHudRenderer.completedPasses()<=closePass)return null;
                    fenced=false;
                    if(!ArenaGridHudRenderer.lastDraws().isEmpty() || v.shipCount()!=3 || g.getSourceSp()!=18345)throw new IllegalStateException("explicit Grid selection left deck draws/count/SP drift after actual render fence: draws="+ArenaGridHudRenderer.lastDraws().size()+" ships="+v.shipCount()+" sp="+g.getSourceSp());
                    firstClosedPass=ArenaGridHudRenderer.completedPasses();record("physical2 -> realC2S/S2C immediate selection; native8AF same-slot rejected; actual empty GUI pass after close");
                    work=server(ArenaGridHudClientTest::kill);nextKeepingWork();}
                case 6->{if(!work.isDone())return null;work.join();var v=ArenaGridClient.view();if(v==null || !v.destroyed() || v.sequence()!=2)return null;
                    arrange(0);record("second actual contact death -> outgoing1 gray2, others0; source HP independent of Tag cooldown");next();}
                case 7->{if(!captureMatrix(3))return null;closePass=ArenaGridHudRenderer.completedPasses();next();}
                case 8->{var v=ArenaGridClient.view();var g=(UnitEntity)mc.player.getVehicle();
                    if(v==null || v.destroyed() || v.active()!=2 || !g.isAlive() || g.isSourceRespawning() || !g.getUnitId().equals("10001") || g.getSyncedSourceShieldMax()!=80)return null;
                    if(!fenced){closePass=ArenaGridHudRenderer.completedPasses();fenced=true;return null;}
                    if(ArenaGridHudRenderer.completedPasses()<=closePass)return null;
                    fenced=false;
                    if(!ArenaGridHudRenderer.lastDraws().isEmpty() || v.shipCount()!=3 || g.getSourceSp()!=24345)throw new IllegalStateException("natural Grid cycle retained old deck/count/SP drift: draws="+ArenaGridHudRenderer.lastDraws().size()+" ships="+v.shipCount()+" sp="+g.getSourceSp());
                    secondClosedPass=ArenaGridHudRenderer.completedPasses();record("no input -> natural7s1-to2 cycle; native Shield80/SP24345/count3 and actual empty GUI pass");cleanup();}
            }
            return null;
        }catch(Throwable t){failures++;record("failure: "+t);CapsuleArena.LOGGER.error("[ArenaGridHudClientTest] stage={}",stage,t);if(restoring)return finish(false);cleanup();return null;}
    }
    private static void next(){stage++;ticks=0;sample=0;work=null;captureRequested=false;}
    private static void nextKeepingWork(){var pending=work;next();work=pending;}
    private static void arrange(int i){var mc=Minecraft.getInstance();var size=SIZES[i];mc.options.guiScale().set(size[2]);mc.getWindow().setWindowed(size[0],size[1]);mc.resizeDisplay();ArenaGridHudRenderer.setFrameObserver(OBSERVER);}
    private static boolean captureMatrix(int base){
        if(CAPTURES.size()<base+sample+1){if(ticks>=4)captureRequested=true;return false;}
        if(!CAPTURES.get(base+sample).get("passed").getAsBoolean())throw new IllegalStateException("Grid framebuffer composition mismatch "+(base+sample));
        if(++sample==3)return true;arrange(sample);ticks=0;return false;
    }
    @Override public void beforeDraw(){if(captureRequested && before==null)before=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());}
    @Override public void afterDraw(){
        if(before==null)return;captureRequested=false;var start=before;before=null;
        try(start;var after=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            var r=ArenaSourceUiClientTest.compareFramebuffers(start,after,ArenaGridHudRenderer.lastDraws(),ArenaGridHudRenderer.viewport());
            r.addProperty("stage",stage);r.addProperty("layoutIndex",sample);r.add("view",new Gson().toJsonTree(ArenaGridClient.view()));
            var a=output.resolve(CAPTURES.size()+"-before.png");var b=output.resolve(CAPTURES.size()+"-after.png");start.writeToFile(a);after.writeToFile(b);r.add("before",artifact(a));r.add("after",artifact(b));CAPTURES.add(r);
            CapsuleArena.LOGGER.info("[ArenaGridHudClientTest] sample={} framebuffer passed={} mismatches={}",CAPTURES.size(),r.get("passed"),r.get("mismatches"));
        }catch(Throwable t){var r=new JsonObject();r.addProperty("passed",false);r.addProperty("error",t.toString());CAPTURES.add(r);}
    }
    public static void cleanup(){
        ArenaGridHudRenderer.setFrameObserver(null);ArenaGridClient.reset();captureRequested=false;if(before!=null){before.close();before=null;}
        if(restoring || (!saved && match==null))return;restoring=true;ticks=0;var mc=Minecraft.getInstance();mc.options.guiScale().set(oldScale);mc.getWindow().setWindowed(oldWidth,oldHeight);mc.resizeDisplay();
        work=server(()->{var p=pilot();if(match!=null)match.close();if(saved){p.stopRiding();p.setGameMode(oldType);p.teleportTo(oldPosition.x,oldPosition.y,oldPosition.z);p.setYRot(oldYaw);p.setXRot(oldPitch);p.getInventory().selected=oldSelected;}});
    }
    private static void record(String s){trace.add(s);}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath();}
    private static JsonObject artifact(Path p)throws Exception{var r=new JsonObject();r.addProperty("path",root().relativize(p).toString().replace('\\','/'));r.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))));return r;}
    private static int finish(boolean clean){
        if(!clean)failures++;
        try{var r=new JsonObject();r.addProperty("scenario",SCENARIO);r.addProperty("passed",failures==0 && clean);r.addProperty("cleanupPassed",clean);
            r.addProperty("displayRestored",clean);r.addProperty("captureCount",CAPTURES.size());r.addProperty("firstClosedRenderPass",firstClosedPass);r.addProperty("secondClosedRenderPass",secondClosedPass);
            r.addProperty("renderParity",false);r.addProperty("originalParity",false);r.addProperty("nativeOriginParity",false);r.addProperty("connectedMultiplayer",false);
            var captures=new JsonArray();CAPTURES.forEach(captures::add);r.add("captures",captures);r.add("trace",trace);
            r.addProperty("scope","actual native DEAD branch local geometry/art/UV/blend at3 viewports, two real deaths/keys/C2S/S2C/explicit and natural respawn/empty-frame fences; not original/native-parent/animation/map/MP/full-mode parity");
            var path=output.resolve("grid-deck.json");Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n",StandardCharsets.UTF_8);ARTIFACTS.add(artifact(path));
            for(var c:CAPTURES)for(String key:new String[]{"before","after"})if(c.has(key))ARTIFACTS.add(c.getAsJsonObject(key));
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("[ArenaGridHudClientTest] receipt",e);}
        done=true;return failures;
    }
}
