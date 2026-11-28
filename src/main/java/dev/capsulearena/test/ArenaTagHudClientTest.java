package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.level.GameType;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.battle.*;
import dev.capsulearena.client.*;
import dev.capsulearena.client.hud.ArenaTagHudRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.SourceTagHud;
import org.lwjgl.glfw.GLFW;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Ten actual framebuffer samples, one mounted local client/world. Opponent
 * is a UUID scene actor, not connected MP. No native/original pixel claim. */
public final class ArenaTagHudClientTest implements ArenaTagHudRenderer.FrameObserver {
    public static final String SCENARIO="runtime_render_tag_deck";
    private static final int[][] SIZES={{1280,720,2},{1280,960,3},{1600,720,3}};
    private static final ArenaTagHudClientTest OBSERVER=new ArenaTagHudClientTest();
    private static final List<JsonObject> CAPTURES=new ArrayList<>(),ARTIFACTS=new ArrayList<>();
    private static SourceTagMatchController match;
    private static UnitEntity enemyEntity;
    private static UUID opponent;
    private static int stage,ticks,failures,sample,oldWidth,oldHeight,oldScale,oldSelected;
    private static boolean done,saved,restoring,captureRequested;
    private static long closeRenderPass,closedRenderPass;
    private static int pilotSpAfterSwitch,pilotSpAfterRespawn;
    private static float parkedShieldAfterRespawn;
    private static GameType oldType;
    private static net.minecraft.world.phys.Vec3 oldPosition;
    private static float oldYaw,oldPitch;
    private static CompletableFuture<Void> work;
    private static NativeImage before;
    private static Path output;
    private static JsonArray trace=new JsonArray();
    private ArenaTagHudClientTest(){}
    public static void resetForBatch(){
        match=null;enemyEntity=null;opponent=null;stage=ticks=failures=sample=0;done=saved=restoring=captureRequested=false;work=null;oldPosition=null;
        closeRenderPass=closedRenderPass=-1;
        pilotSpAfterSwitch=pilotSpAfterRespawn=-1;parkedShieldAfterRespawn=-1;
        CAPTURES.clear();ARTIFACTS.clear();trace=new JsonArray();ArenaTagClient.reset();ArenaTagHudRenderer.setFrameObserver(null);
    }
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static net.minecraft.server.level.ServerPlayer pilot(){var mc=Minecraft.getInstance();return mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());}
    private static CompletableFuture<Void> server(Runnable action){
        var f=new CompletableFuture<Void>();Minecraft.getInstance().getSingleplayerServer().execute(()->{try{action.run();f.complete(null);}catch(Throwable t){f.completeExceptionally(t);}});return f;
    }
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try{
            if(++ticks>260)throw new IllegalStateException("Tag deck stage timeout "+stage);
            if(restoring){if(work!=null && work.isDone()){
                work.join();if(mc.player.getVehicle()==null && ArenaTagClient.view()==null && ArenaTagHudRenderer.lastDraws().isEmpty()
                        && mc.getWindow().getScreenWidth()==oldWidth && mc.getWindow().getScreenHeight()==oldHeight && mc.options.guiScale().get()==oldScale)return finish(true);
            }return null;}
            switch(stage){
                case 0->{
                    if(mc.screen!=null || mc.getOverlay()!=null)return null;
                    if(work==null){
                        oldWidth=mc.getWindow().getScreenWidth();oldHeight=mc.getWindow().getScreenHeight();oldScale=mc.options.guiScale().get();
                        output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/tag-deck-")+UUID.randomUUID());Files.createDirectories(output);
                        work=server(()->{
                            var p=pilot();if(p.getVehicle()!=null)throw new IllegalStateException("Tag deck requires clean pilot");
                            oldType=p.gameMode.getGameModeForPlayer();oldPosition=p.position();oldYaw=p.getYRot();oldPitch=p.getXRot();oldSelected=p.getInventory().selected;saved=true;
                            p.setGameMode(GameType.CREATIVE);opponent=UUID.randomUUID();match=new SourceTagMatchController(p.serverLevel(),180,2);
                            var carrier=new SourceBattleLifeRuntime.UnitCarrier(2,334,3,1001);
                            var a=new SourceTagMatchController.Sortie("10001",Map.of("10001",carrier));var b=new SourceTagMatchController.Sortie("10005",Map.of("10005",carrier));
                            var g=match.spawnBanks(p.getUUID(),1,List.of(a,b,a,b),0,0,p.position(),p.getYRot());
                            var enemy=match.spawnBanks(opponent,2,List.of(a),0,0,p.position().add(12,0,0),0);
                            enemyEntity=enemy;
                            if(g==null || enemy==null || !match.prepareSourceShipTagCarrier(p.getUUID(),270001,new SourceTagSwitchRuntime.Modifiers(0,30,0,100)) || !match.start())throw new IllegalStateException("Tag deck fixture source ship failed");
                            g.setSourceSpForTest(12345);
                            if(!g.getAttackFSM().getGuardSystem().restoreCapacity(20))throw new IllegalStateException("Tag arranged shield500 raw failed");
                            g.setNoAi(true);g.setNoGravity(true);enemy.setNoAi(true);enemy.setNoGravity(true);
                            if(!p.startRiding(g,true))throw new IllegalStateException("Tag deck actual mount failed");
                        });return null;
                    }
                    if(!work.isDone())return null;work.join();next();
                }
                case 1->{
                    var v=ArenaTagClient.view();if(v==null || !v.running() || !v.quiescent() || !(mc.player.getVehicle() instanceof UnitEntity))return null;
                    if(v.shipId()!=270001 || v.banks().size()!=4 || !v.deckCooldownComplete())throw new IllegalStateException("Tag deck transport missing");
                    tapTab();if(!ArenaTagClient.modal())throw new IllegalStateException("Tag release did not show deck");
                    arrange(0);record("actual Tab release opens original 4-bank/ship art after mounted S2C");next();
                }
                case 2->{if(!captureMatrix(0))return null;
                    tapTab();if(ArenaTagClient.modal())throw new IllegalStateException("Tag cancel failed");
                    work=server(()->{var g=(UnitEntity)pilot().getVehicle();g.setHealth(g.getMaxHealth()*500f/1001f);});nextKeepingWork();}
                case 3->{if(!work.isDone())return null;work.join();var v=ArenaTagClient.view();if(v==null || v.banks().get(0).hp()!=500)return null;
                    if(SourceTagHud.state(v,0)!=0)throw new IllegalStateException("damaged HP falsely changed ready tint");
                    tapTab();arrange(0);next();}
                case 4->{if(!captureMatrix(3))return null;
                    ArenaKeyboardFixture.tapSlot(1);record("damaged active remains bright; inactive duplicate roots gray; partial HP fill truncates50");next();}
                case 5->{var v=ArenaTagClient.view();if(v==null || v.active()!=1 || v.ready() || v.deckCooldownComplete())return null;
                    if(v.banks().get(0).hp()!=500 || v.charges()!=2 || ArenaTagClient.modal())throw new IllegalStateException("real deck selection transport mismatch");
                    var g=(UnitEntity)mc.player.getVehicle();pilotSpAfterSwitch=g.getSourceSp();
                    // The round S2C and vanilla tracked entity data are two
                    // independent packets. Observe the selected profile fence
                    // before interpreting its shield, rather than comparing a
                    // new round index with the still-outgoing entity snapshot.
                    if(!g.getUnitId().equals("10005") || g.getSyncedSourceShieldMax()!=0)return null;
                    if(pilotSpAfterSwitch!=12345 || g.getSyncedSourceShieldCurrent()!=0)throw new IllegalStateException("pilot fatal SP or new shield mismatch: sp="+pilotSpAfterSwitch
                            +" shield="+g.getSyncedSourceShieldCurrent()+" max="+g.getSyncedSourceShieldMax());
                    tapTab();arrange(2);next();}
                case 6->{if(!captureOne(7))return null;var v=ArenaTagClient.view();
                    if(SourceTagHud.state(v,1)!=1)throw new IllegalStateException("cooling active was not gray");
                    record("physical2 from Tab deck -> real C2S/S2C; cooling active native gray frame and tint");tapTab();next();}
                case 7->{var v=ArenaTagClient.view();if(v==null || !v.ready() || !v.deckCooldownComplete() || !v.quiescent())return null;
                    work=server(()->{var g=(UnitEntity)pilot().getVehicle();g.setHealth(dev.capsulearena.data.ArenaStatAdapter.SOURCE_HP_DAMAGE_TO_MC);enemyEntity.applySourceProjectileHit(g,41002);
                        // Health/contact is synchronous; SOURCE_RESPAWNING is
                        // set by the NEXT tickDeath, not the hurt callback.
                        if(g.isAlive() || g.getLastHitWeaponId()!=41002)throw new IllegalStateException("Tag deck true source death missing");});
                    record("natural 4s engine cooldown; real source41002 contact kills active bank");nextKeepingWork();}
                case 8->{if(!work.isDone())return null;work.join();var v=ArenaTagClient.view();
                    if(v==null || v.active()!=0 || !v.quiescent() || v.banks().get(1).hp()!=0 || !v.deckCooldownComplete())return null;
                    if(v.banks().get(0).hp()!=500 || !(mc.player.getVehicle() instanceof UnitEntity g) || g.getSourceRespawnSequence()!=1)
                        throw new IllegalStateException("natural respawn sequence/retained parked damaged bank mismatch");
                    if(!g.getUnitId().equals("10001") || g.getSyncedSourceShieldMax()!=80)return null;
                    pilotSpAfterRespawn=g.getSourceSp();parkedShieldAfterRespawn=g.getSyncedSourceShieldCurrent();
                    if(pilotSpAfterRespawn!=18345 || parkedShieldAfterRespawn!=24)throw new IllegalStateException("parked repaired shield600 or shared pilot fatal SP/lethal6000 award missing");
                    tapTab();arrange(0);record("natural7s respawn retains HP500; dead bank1 tint2 and zero fill");next();}
                case 9->{if(!captureMatrix(7))return null;
                    closeRenderPass=ArenaTagHudRenderer.completedRenderPasses();tapTab();
                    if(ArenaTagClient.modal())throw new IllegalStateException("final Tab cancel left modal open");next();}
                case 10->{
                    if(ArenaTagClient.modal())throw new IllegalStateException("closed modal reopened before render");
                    if(ArenaTagHudRenderer.completedRenderPasses()<=closeRenderPass)return null;
                    if(!ArenaTagHudRenderer.lastDraws().isEmpty())throw new IllegalStateException("closed modal left deck draws after actual GUI render");
                    closedRenderPass=ArenaTagHudRenderer.completedRenderPasses();record("Tab cancel -> actual empty GUI render fence; no telemetry reset before observation");cleanup();}
            }
            return null;
        }catch(Throwable t){failures++;record("failure: "+t);CapsuleArena.LOGGER.error("[ArenaTagHudClientTest] stage={}",stage,t);if(restoring)return finish(false);cleanup();return null;}
    }
    private static void next(){stage++;ticks=0;sample=0;work=null;captureRequested=false;}
    private static void nextKeepingWork(){var pending=work;next();work=pending;}
    private static void arrange(int index){var mc=Minecraft.getInstance();var size=SIZES[index];mc.options.guiScale().set(size[2]);mc.getWindow().setWindowed(size[0],size[1]);mc.resizeDisplay();ArenaTagHudRenderer.setFrameObserver(OBSERVER);}
    private static void tapTab(){ArenaKeyboardFixture.key(ClientSetup.TAG_KEY.getKey().getValue(),GLFW.GLFW_PRESS);ArenaKeyboardFixture.key(ClientSetup.TAG_KEY.getKey().getValue(),GLFW.GLFW_RELEASE);}
    private static boolean captureMatrix(int base){
        if(!captureOne(base+sample+1))return false;
        if(++sample==3)return true;arrange(sample);ticks=0;return false;
    }
    private static boolean captureOne(int count){
        if(CAPTURES.size()<count){if(ticks>=4)captureRequested=true;return false;}
        if(!CAPTURES.get(count-1).get("passed").getAsBoolean())throw new IllegalStateException("Tag deck framebuffer mismatch "+count);return true;
    }
    @Override public void beforeDraw(){if(captureRequested && before==null)before=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());}
    @Override public void afterDraw(){
        if(before==null)return;captureRequested=false;var start=before;before=null;
        try(start;var after=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
            var r=ArenaSourceUiClientTest.compareFramebuffers(start,after,ArenaTagHudRenderer.lastDraws(),ArenaTagHudRenderer.viewport());
            r.addProperty("stage",stage);r.addProperty("layoutIndex",sample);r.add("view",new Gson().toJsonTree(ArenaTagClient.view()));
            Path a=output.resolve(CAPTURES.size()+"-before.png"),b=output.resolve(CAPTURES.size()+"-after.png");start.writeToFile(a);after.writeToFile(b);r.add("before",artifact(a));r.add("after",artifact(b));CAPTURES.add(r);
            CapsuleArena.LOGGER.info("[ArenaTagHudClientTest] sample={} stage={} framebuffer passed={} mismatches={} maxRGB={}",CAPTURES.size(),stage,r.get("passed"),r.get("mismatches"),r.get("maxRgbError"));
        }catch(Throwable t){var r=new JsonObject();r.addProperty("passed",false);r.addProperty("error",t.toString());CAPTURES.add(r);}
    }
    public static void cleanup(){
        ArenaTagHudRenderer.setFrameObserver(null);ArenaTagClient.reset();captureRequested=false;if(before!=null){before.close();before=null;}
        if(restoring || (!saved && match==null))return;restoring=true;ticks=0;var mc=Minecraft.getInstance();
        mc.options.guiScale().set(oldScale);mc.getWindow().setWindowed(oldWidth,oldHeight);mc.resizeDisplay();
        work=server(()->{var p=pilot();if(match!=null)match.close();if(saved){p.stopRiding();p.setGameMode(oldType);p.teleportTo(oldPosition.x,oldPosition.y,oldPosition.z);p.setYRot(oldYaw);p.setXRot(oldPitch);p.getInventory().selected=oldSelected;}});
    }
    private static void record(String s){trace.add(s);}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath();}
    private static JsonObject artifact(Path p)throws Exception{var a=new JsonObject();a.addProperty("path",root().relativize(p).toString().replace('\\','/'));a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))));return a;}
    private static int finish(boolean clean){
        done=true;if(!clean)failures++;
        try{
            var r=new JsonObject();r.addProperty("schemaVersion",1);r.addProperty("scenario",SCENARIO);r.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            r.addProperty("captureCount",CAPTURES.size());r.addProperty("cleanupPassed",clean);r.addProperty("displayRestored",clean);r.addProperty("passed",failures==0 && clean && CAPTURES.size()==10 && stage==10);
            r.addProperty("closeRenderPass",closeRenderPass);r.addProperty("closedRenderPass",closedRenderPass);
            r.addProperty("closedAfterRenderFence",closeRenderPass>=0 && closedRenderPass>closeRenderPass);
            r.addProperty("pilotSpAfterSwitch",pilotSpAfterSwitch);r.addProperty("pilotSpAfterRespawn",pilotSpAfterRespawn);
            r.addProperty("parkedShieldAfterRespawn",parkedShieldAfterRespawn);
            r.addProperty("scope","actual-mounted-Tab-C2S-S2C-native-art-4-bank-ship-dim-deck-and-framebuffer-3-viewports; one-switch-natural-cool-death-respawn; no-native-origin-timer-ship-scene-Grid-original-or-connected-MP-parity");
            r.addProperty("originalParityPassed",false);r.addProperty("connectedMultiplayer",false);r.addProperty("nativeOriginParity",false);r.addProperty("nativeTimerParity",false);r.add("trace",trace);
            var captures=new JsonArray();CAPTURES.forEach(captures::add);r.add("captures",captures);Path receipt=output.resolve("receipt.json");Files.writeString(receipt,new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n",StandardCharsets.UTF_8);ARTIFACTS.add(artifact(receipt));
            if(!r.get("passed").getAsBoolean() && failures==0)failures++;
        }catch(Throwable t){failures++;CapsuleArena.LOGGER.error("[ArenaTagHudClientTest] seal failed",t);}return failures;
    }
}
