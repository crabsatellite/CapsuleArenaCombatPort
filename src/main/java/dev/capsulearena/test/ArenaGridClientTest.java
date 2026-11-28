package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.battle.*;
import dev.capsulearena.client.ArenaGridClient;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.GridSelectPayload;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** One actual connected local KeyboardHandler/C2S/S2C case. No native Grid
 * deck/render/original/remote connected MP parity is inferred from this trace. */
public final class ArenaGridClientTest {
    public static final String SCENARIO="runtime_input_grid_dead_selection";
    private static SourceGridMatchController match;
    private static UnitEntity enemy;
    private static SourceGridView firstDead;
    private static int stage,ticks,failures,requests,replies;
    private static boolean saved,restoring,done;
    private static net.minecraft.world.phys.Vec3 oldPosition;
    private static float oldYaw,oldPitch;
    private static int oldSelected;
    private static GameType oldType;
    private static CompletableFuture<Void> work;
    private static final List<JsonObject> ARTIFACTS=new ArrayList<>();
    private static JsonArray trace=new JsonArray();
    private static long firstAutomaticDeadline,secondAutomaticDeadline,firstChoiceTick,secondChoiceTick;
    private ArenaGridClientTest(){}
    public static void resetForBatch(){
        ArenaGridClient.reset();match=null;enemy=null;firstDead=null;stage=ticks=failures=0;
        saved=restoring=done=false;work=null;oldType=null;oldPosition=null;ARTIFACTS.clear();trace=new JsonArray();
        firstAutomaticDeadline=secondAutomaticDeadline=firstChoiceTick=secondChoiceTick=-1;
    }
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static net.minecraft.server.level.ServerPlayer pilot(){
        var mc=Minecraft.getInstance();return mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
    }
    private static CompletableFuture<Void> server(Runnable action){
        var f=new CompletableFuture<Void>();Minecraft.getInstance().getSingleplayerServer().execute(()->{
            try{action.run();f.complete(null);}catch(Throwable t){f.completeExceptionally(t);}
        });return f;
    }
    private static void kill(){
        var g=(UnitEntity)pilot().getVehicle();g.invulnerableTime=0;
        g.getAttackFSM().getGuardSystem().restoreCapacity(0);
        g.setHealth(dev.capsulearena.data.ArenaStatAdapter.SOURCE_HP_DAMAGE_TO_MC);enemy.applySourceProjectileHit(g,41002);
        if(g.isAlive() || g.getLastHitWeaponId()!=41002)throw new IllegalStateException("real41002 Grid contact did not destroy unit");
    }
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try{
            if(++ticks>240)throw new IllegalStateException("Grid stage timeout "+stage);
            if(restoring){if(work!=null && work.isDone()){work.join();if(mc.player.getVehicle()==null && ArenaGridClient.view()==null)return finish(true);}return null;}
            switch(stage){
                case 0->{
                    if(mc.screen!=null || mc.getOverlay()!=null)return null;
                    if(work==null){work=server(()->{
                        var p=pilot();if(p.getVehicle()!=null)throw new IllegalStateException("clean unmounted Grid fixture required");
                        oldType=p.gameMode.getGameModeForPlayer();oldPosition=p.position();oldYaw=p.getYRot();oldPitch=p.getXRot();oldSelected=p.getInventory().selected;saved=true;
                        p.setGameMode(GameType.CREATIVE);match=new SourceGridMatchController(p.serverLevel(),180,2);
                        var c=new SourceBattleLifeRuntime.UnitCarrier(2,334,3,1001);
                        var a=new SourceGridMatchController.Sortie("10001",Map.of("10001",c));
                        var b=new SourceGridMatchController.Sortie("10005",Map.of("10005",c));
                        var g=match.spawnBanks(p.getUUID(),1,List.of(a,b,a),0,p.position(),p.getYRot());
                        enemy=match.spawnBanks(UUID.randomUUID(),2,List.of(a),0,p.position().add(10,0,0),0);
                        if(g==null || enemy==null || !match.prepareSourceShipSelection(p.getUUID(),270001,0,0) || !match.start())throw new IllegalStateException("explicit Grid current ship fixture failed");
                        g.setNoAi(true);g.setNoGravity(true);enemy.setNoAi(true);enemy.setNoGravity(true);g.setSourceSpForTest(12345);
                        if(!p.startRiding(g,true))throw new IllegalStateException("actual Grid passenger mount failed");
                    });return null;}
                    if(!work.isDone())return null;work.join();next();
                }
                case 1->{var v=ArenaGridClient.view();if(v==null || !v.running() || v.destroyed() || !(mc.player.getVehicle() instanceof UnitEntity))return null;
                    requests=ArenaGridClient.requests();replies=ArenaGridClient.replies();ArenaKeyboardFixture.tapSlot(1);next();}
                case 2->{var g=(UnitEntity)mc.player.getVehicle();if(g.getWeaponSlot()!=1)return null;
                    if(ArenaGridClient.requests()!=requests)throw new IllegalStateException("living weapon digit became dead-selection request");
                    record("living physical2 selects weapon; no Grid packet and no Tab modal");work=server(ArenaGridClientTest::kill);nextKeepingWork();}
                case 3->{if(!work.isDone())return null;work.join();var v=ArenaGridClient.view();if(v==null || !v.destroyed() || v.sequence()!=1)return null;
                    if(v.waitSeconds()<1)throw new IllegalStateException("fixture missed literal early-admission window");
                    firstDead=v;ArenaKeyboardFixture.tapSlot(1);next();}
                case 4->{if(ArenaGridClient.replies()!=replies+1)return null;
                    var v=ArenaGridClient.view();if(ArenaGridClient.lastRejection()!=0x8b0 || !v.destroyed() || v.active()!=0 || v.shipCount()!=3)throw new IllegalStateException("actual early C2S did not return native8B0 without mutation");
                    record("real41002 contact; early physical2 -> C2S/S2C native8B0, no bank/count/stock mutation");next();}
                case 5->{var v=ArenaGridClient.view();if(v.waitSeconds()!=0)return null;
                    // These are real server-bound stale requests, not local view edits.
                    PacketDistributor.sendToServer(new GridSelectPayload(UUID.randomUUID(),v.authority(),v.entity(),firstDead.revision()-1,1,0,1));
                    PacketDistributor.sendToServer(new GridSelectPayload(UUID.randomUUID(),v.authority(),v.entity(),v.revision(),0,0,1));
                    PacketDistributor.sendToServer(new GridSelectPayload(UUID.randomUUID(),UUID.randomUUID(),v.entity(),v.revision(),1,0,1));
                    PacketDistributor.sendToServer(new GridSelectPayload(UUID.randomUUID(),v.authority(),UUID.randomUUID(),v.revision(),1,0,1));next();}
                case 6->{if(ticks<4)return null;var v=ArenaGridClient.view();if(!v.destroyed() || v.active()!=0 || v.shipCount()!=3)throw new IllegalStateException("stale revision/death sequence/foreign round/entity changed dead bank");
                    record("real network rejects stale revision/death sequence and foreign round/entity");
                    work=server(()->firstAutomaticDeadline=((UnitEntity)pilot().getVehicle()).getSourceBattleRespawnDeadlineGameTick());
                    ArenaKeyboardFixture.tapSlot(2);ArenaKeyboardFixture.tapSlot(1);nextKeepingWork();}
                case 7->{if(!work.isDone())return null;work.join();var v=ArenaGridClient.view();var g=(UnitEntity)mc.player.getVehicle();
                    if(v.active()!=1 || v.destroyed() || !g.isAlive() || g.isSourceRespawning() || !g.getUnitId().equals("10005"))return null;
                    if(v.sequence()!=1 || v.shipCount()!=3 || !v.resetFlag() || g.getSourceSp()!=18345 || ArenaGridClient.requests()!=requests+2 || ArenaGridClient.replies()!=replies+2 || ArenaGridClient.lastRejection()!=0)throw new IllegalStateException("chosen bank/reset flag/shared SP/count or lowest-key priority mismatch");
                    work=server(()->{
                        firstChoiceTick=pilot().serverLevel().getGameTime();
                        if(firstChoiceTick>=firstAutomaticDeadline || match.session().teamRemainingStock(1)!=77 || match.session().stock(pilot().getUUID()).banks().get(0).hpRaw()!=1001)throw new IllegalStateException("explicit choice did not precede automatic deadline/refill outgoing/source stock");
                    });nextKeepingWork();}
                case 8->{if(!work.isDone())return null;work.join();record("natural2s admission; simultaneous3/2 chooses2 immediately before7s deadline, source flag1, outgoing HP1001, stock77 and shared SP18345; ship count stays3");
                    work=server(ArenaGridClientTest::kill);nextKeepingWork();}
                case 9->{if(!work.isDone())return null;work.join();var v=ArenaGridClient.view();if(v==null || !v.destroyed() || v.sequence()!=2 || v.waitSeconds()!=0)return null;
                    PacketDistributor.sendToServer(new GridSelectPayload(UUID.randomUUID(),v.authority(),v.entity(),v.revision(),1,1,2));next();}
                case 10->{if(ticks<4)return null;var v=ArenaGridClient.view();if(!v.destroyed() || v.active()!=1)throw new IllegalStateException("old first-death request accepted after second death");
                    work=server(()->secondAutomaticDeadline=((UnitEntity)pilot().getVehicle()).getSourceBattleRespawnDeadlineGameTick());
                    ArenaKeyboardFixture.tapSlot(2);nextKeepingWork();}
                case 11->{if(!work.isDone())return null;work.join();var v=ArenaGridClient.view();var g=(UnitEntity)mc.player.getVehicle();
                    if(v.active()!=2 || v.destroyed() || !g.isAlive() || g.isSourceRespawning() || !g.getUnitId().equals("10001") || g.getSyncedSourceShieldMax()!=80)return null;
                    if(v.sequence()!=2 || v.shipCount()!=3 || g.getSourceSp()!=24345 || g.getSyncedSourceShieldCurrent()!=80)throw new IllegalStateException("duplicate sortie/root Shield refill or fatal-SP/count retention failed");
                    work=server(()->{
                        secondChoiceTick=pilot().serverLevel().getGameTime();if(secondChoiceTick>=secondAutomaticDeadline || match.session().teamRemainingStock(1)!=74)throw new IllegalStateException("second choice deadline or stock mismatch");
                    });nextKeepingWork();}
                case 12->{if(!work.isDone())return null;work.join();record("second death rejects old sequence; physical3 restores duplicate10001 and Shield80, SP24345, stock74, unchanged ship count3");
                    work=server(ArenaGridClientTest::kill);nextKeepingWork();}
                case 13->{if(!work.isDone())return null;work.join();var v=ArenaGridClient.view();var g=(UnitEntity)mc.player.getVehicle();
                    if(v==null || v.destroyed() || v.active()!=0 || v.sequence()!=3 || !g.isAlive() || g.isSourceRespawning())return null;
                    if(v.shipCount()!=3 || g.getSourceSp()!=dev.capsulearena.combat.SourceSpSystem.MAX_SP)throw new IllegalStateException("natural cycle changed source count/shared SP: count="+v.shipCount()+" sp="+g.getSourceSp());
                    record("no input on third death -> natural7s automatic2-to0 cycle, independent of explicit dead selection; SP30000 native clamp/count3");cleanup();}
            }
            return null;
        }catch(Throwable t){failures++;record("failure: "+t);CapsuleArena.LOGGER.error("[ArenaGridClientTest] stage={}",stage,t);if(restoring)return finish(false);cleanup();return null;}
    }
    private static void next(){stage++;ticks=0;work=null;}
    private static void nextKeepingWork(){var pending=work;next();work=pending;}
    private static void record(String value){trace.add(value);CapsuleArena.LOGGER.info("[ArenaGridClientTest] {}",value);}
    public static void cleanup(){
        ArenaGridClient.reset();if(restoring || (!saved && match==null))return;restoring=true;ticks=0;
        work=server(()->{var p=pilot();if(match!=null)match.close();if(saved){p.stopRiding();p.setGameMode(oldType);p.teleportTo(oldPosition.x,oldPosition.y,oldPosition.z);p.setYRot(oldYaw);p.setXRot(oldPitch);p.getInventory().selected=oldSelected;}});
    }
    private static int finish(boolean clean){
        if(!clean)failures++;
        try{
            var root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath();
            var path=root.resolve(("run/"+ContentIdentity.researchPrefix()+"tests/grid-controls-")+UUID.randomUUID()+".json");Files.createDirectories(path.getParent());
            var r=new JsonObject();r.addProperty("scenario",SCENARIO);r.addProperty("passed",failures==0 && clean);r.addProperty("cleanupPassed",clean);r.add("trace",trace);
            r.addProperty("firstAutomaticDeadline",firstAutomaticDeadline);r.addProperty("firstChoiceTick",firstChoiceTick);r.addProperty("secondAutomaticDeadline",secondAutomaticDeadline);r.addProperty("secondChoiceTick",secondChoiceTick);
            r.addProperty("renderParity",false);r.addProperty("originalParity",false);r.addProperty("connectedMultiplayer",false);
            r.addProperty("scope","actual local keyboard/native2s-dead-admission/C2S/S2C/two-immediate-choices/third-natural7s-cycle; no Grid HUD/native animation/map/remote-MP/original parity");
            Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n",StandardCharsets.UTF_8);
            var a=new JsonObject();a.addProperty("path",root.relativize(path).toString().replace('\\','/'));a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(a);
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("[ArenaGridClientTest] receipt",e);}
        done=true;return failures;
    }
}
