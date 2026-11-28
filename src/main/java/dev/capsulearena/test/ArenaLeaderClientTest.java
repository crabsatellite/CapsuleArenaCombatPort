package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.battle.*;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.entity.UnitEntity;
import org.lwjgl.glfw.GLFW;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Actual connected local pilot: native key callback/item C2S/entity S2C,
 * natural raw9 marks, walk, damage/respawn/results. Other suits are server-only
 * NPC fixtures, NOT second connected clients. Native mark UI is still open. */
public final class ArenaLeaderClientTest {
    public static final String SCENARIO="runtime_input_leader_round";
    private static SourceLeaderMatchController match;
    private static UnitEntity ally, enemy;
    private static int stage,ticks,failures,oldSelected,allyId;
    private static long openingTick,deathTick,respawnTick,resultTick;
    private static boolean saved,restoring,done,ctrlDown,walkDown;
    private static GameType oldType;
    private static Vec3 oldPosition,walkStart;
    private static float oldYaw,oldPitch;
    private static double walked;
    private static CompletableFuture<Void> work;
    private static final List<JsonObject> ARTIFACTS=new ArrayList<>();
    private static JsonArray trace=new JsonArray();
    private ArenaLeaderClientTest(){}
    public static void resetForBatch(){
        match=null;ally=enemy=null;stage=ticks=failures=0;openingTick=deathTick=respawnTick=resultTick=-1;
        saved=restoring=done=ctrlDown=walkDown=false;work=null;oldType=null;oldPosition=walkStart=null;walked=0;
        ARTIFACTS.clear();trace=new JsonArray();
    }
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    private static net.minecraft.server.level.ServerPlayer pilot(){var m=Minecraft.getInstance();return m.getSingleplayerServer().getPlayerList().getPlayer(m.player.getUUID());}
    private static CompletableFuture<Void> server(Runnable action){
        var f=new CompletableFuture<Void>();Minecraft.getInstance().getSingleplayerServer().execute(()->{
            try{action.run();f.complete(null);}catch(Throwable t){f.completeExceptionally(t);}
        });return f;
    }
    private static void ctrl(boolean down){ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(),down?GLFW.GLFW_PRESS:GLFW.GLFW_RELEASE);ctrlDown=down;}
    private static void walk(boolean down){ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyUp.getKey().getValue(),down?GLFW.GLFW_PRESS:GLFW.GLFW_RELEASE);walkDown=down;}
    private static void require(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
    public static Integer tick(){
        if(done)return failures;var m=Minecraft.getInstance();
        try{
            if(++ticks>340)throw new IllegalStateException("leader stage timeout "+stage);
            if(restoring){if(work!=null && work.isDone()){work.join();if(m.player.getVehicle()==null)return finish(true);}return null;}
            switch(stage){
                case 0->{
                    if(m.screen!=null || m.getOverlay()!=null)return null;
                    if(work==null){work=server(()->{
                        var p=pilot();require(p.getVehicle()==null,"clean unmounted leader fixture required");
                        oldType=p.gameMode.getGameModeForPlayer();oldPosition=p.position();oldYaw=p.getYRot();oldPitch=p.getXRot();oldSelected=p.getInventory().selected;saved=true;
                        p.setGameMode(GameType.CREATIVE);match=new SourceLeaderMatchController(p.serverLevel(),14,4,1);
                        var life=new SourceBattleLifeRuntime.UnitCarrier(3,65535,3,1001);var at=p.position();
                        ally=match.spawn(UUID.randomUUID(),1,"10001",life,at.add(10,0,0),0);
                        var g=match.spawn(p.getUUID(),1,"10001",life,at,p.getYRot());
                        enemy=match.spawn(UUID.randomUUID(),2,"10001",life,at.add(-10,0,0),0);
                        var other=match.spawn(UUID.randomUUID(),2,"10001",life,at.add(10,0,10),0);
                        require(ally!=null && g!=null && enemy!=null && other!=null,"explicit four leader seats failed");
                        for(var e:new UnitEntity[]{ally,g,enemy,other}){e.setNoAi(true);e.setNoGravity(true);e.setHealth(e.getMaxHealth()*200f/1001f);}
                        allyId=ally.getId();require(g.setSourceCombatItem(51038,1) && p.startRiding(g,true) && match.start(),"leader item/mount/start failed");
                        openingTick=p.serverLevel().getGameTime();
                    });return null;}
                    if(!work.isDone())return null;work.join();next();
                }
                case 1->{
                    if(!(m.player.getVehicle() instanceof UnitEntity g) || !(m.level.getEntity(allyId) instanceof UnitEntity a)
                            || !a.isSourceLeader() || !g.isSourceMatchCombatActive() || g.getSourceCombatItemId()!=51038)return null;
                    require(!g.isSourceLeader(),"local second slot must not receive the first weighted mark");
                    record("natural3s marks reached actual entity S2C; local slot1 remains unmarked, no native mark-HUD parity claim");ctrl(true);next();
                }
                case 2->{
                    if(ticks>=4 && ctrlDown)ctrl(false);
                    if(!(m.player.getVehicle() instanceof UnitEntity g) || !g.isSourceLeader()
                            || !(m.level.getEntity(allyId) instanceof UnitEntity a) || a.isSourceLeader())return null;
                    require(g.getSourceCombatItemRemain()==0 && g.getSourceCombatItemUseSequence()==1,"physicalCtrl did not consume exactly one real item request");
                    require(Math.abs(g.getHealth()/g.getMaxHealth()-700f/1001f)<.0001f,"native half-full healing failed actual entity sync");
                    work=server(()->require(pilot().getUUID().equals(match.session().leader(1)),"item only changed flag, not round ownership"));nextKeepingWork();
                }
                case 3->{
                    if(!work.isDone())return null;work.join();if(ticks<5)return null;
                    var g=(UnitEntity)m.player.getVehicle();require(g.isSourceLeader(),"post-item round publish reverted mark");
                    record("physicalCtrl -> real item C2S -> naturalrelease -> round mark + half-fullHP700/1001 -> entity S2C; persisted after publish");
                    walkStart=g.position();walk(true);next();
                }
                case 4->{
                    if(ticks<12)return null;walk(false);var g=(UnitEntity)m.player.getVehicle();walked=g.position().distanceTo(walkStart);
                    require(walked>.1,"physicalW did not move the mounted source leader");
                    record("physicalW moves actual mounted leader; distance="+walked+"; absolute original speed parity not inferred");
                    work=server(()->{
                        var unit=(UnitEntity)pilot().getVehicle();unit.getAttackFSM().getGuardSystem().restoreCapacity(0);unit.setHealth(.04f);enemy.applySourceProjectileHit(unit,41002);
                        require(!unit.isAlive() && unit.getLastHitWeaponId()==41002,"actual41002 did not destroy local marked pilot");deathTick=pilot().serverLevel().getGameTime();
                    });nextKeepingWork();
                }
                case 5->{
                    if(!work.isDone())return null;work.join();var g=(UnitEntity)m.player.getVehicle();
                    if(!g.isSourceRespawning() || g.isSourceLeader() || !(m.level.getEntity(allyId) instanceof UnitEntity a) || !a.isSourceLeader())return null;
                    work=server(()->require(match.session().teamStars(2)==15 && !pilot().getUUID().equals(match.session().leader(1)),"marked death/successor score not authoritative"));nextKeepingWork();
                }
                case 6->{
                    if(!work.isDone())return null;work.join();var g=(UnitEntity)m.player.getVehicle();
                    if(g.isSourceRespawning() || !g.isAlive())return null;
                    require(!g.isSourceLeader() && Math.abs(g.getHealth()-g.getMaxHealth())<.0001f,"natural respawn rewrote mark or partial HP");
                    work=server(()->{respawnTick=pilot().serverLevel().getGameTime();require(respawnTick-deathTick>=100 && respawnTick-deathTick<=145,"not natural source six-second respawn window");});nextKeepingWork();
                }
                case 7->{
                    if(!work.isDone())return null;work.join();if(ticks<2)return null;
                    record("actual41002 marked death ->15stars -> natural1s successor on entityS2C -> natural6s fullHP same mounted pilot; no stock elimination");
                    if(work!=null)work=null;
                    work=server(()->{
                        if(match.session().result()!=null){require(match.session().result().winningTeamRaw()==2 && match.session().result().team2Stars()==15,"natural leader winner/stars mismatch");resultTick=pilot().serverLevel().getGameTime();}
                    });nextKeepingWork();
                }
                case 8->{
                    if(!work.isDone())return null;work.join();var g=(UnitEntity)m.player.getVehicle();
                    if(g.isSourceMatchCombatActive()) {work=server(()->{if(match.session().result()!=null){require(match.session().result().winningTeamRaw()==2 && match.session().result().team2Stars()==15,"leader time result mismatch");resultTick=pilot().serverLevel().getGameTime();}});return null;}
                    require(resultTick>openingTick && respawnTick>deathTick,"natural result/respawn clocks absent");
                    record("natural14s result -> winner2/stars15 -> actual inactive entity S2C; original/native UI/remote-MP remainOPEN");cleanup();
                }
            }
            return null;
        }catch(Throwable t){failures++;record("failure: "+t);CapsuleArena.LOGGER.error("[ArenaLeaderClientTest] stage={}",stage,t);if(restoring)return finish(false);cleanup();return null;}
    }
    private static void next(){stage++;ticks=0;work=null;}
    private static void nextKeepingWork(){var f=work;next();work=f;}
    private static void record(String s){trace.add(s);CapsuleArena.LOGGER.info("[ArenaLeaderClientTest] {}",s);}
    public static void cleanup(){
        if(ctrlDown)ctrl(false);if(walkDown)walk(false);if(restoring || (!saved && match==null))return;restoring=true;ticks=0;
        work=server(()->{var p=pilot();if(match!=null)match.close();if(saved){p.stopRiding();p.setGameMode(oldType);p.teleportTo(oldPosition.x,oldPosition.y,oldPosition.z);p.setYRot(oldYaw);p.setXRot(oldPitch);p.getInventory().selected=oldSelected;}});
    }
    private static int finish(boolean clean){
        if(!clean)failures++;
        try{
            var root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath();var path=root.resolve(("run/"+ContentIdentity.researchPrefix()+"tests/leader-round-")+UUID.randomUUID()+".json");Files.createDirectories(path.getParent());
            var r=new JsonObject();r.addProperty("scenario",SCENARIO);r.addProperty("passed",failures==0 && clean);r.addProperty("cleanupPassed",clean);r.add("trace",trace);
            r.addProperty("openingTick",openingTick);r.addProperty("deathTick",deathTick);r.addProperty("respawnTick",respawnTick);r.addProperty("resultTick",resultTick);r.addProperty("physicalWalkDistance",walked);
            r.addProperty("nativeMarkHudParity",false);r.addProperty("originalParity",false);r.addProperty("connectedMultiplayer",false);
            Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(r)+"\n",StandardCharsets.UTF_8);
            var a=new JsonObject();a.addProperty("path",root.relativize(path).toString().replace('\\','/'));a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(a);
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("[ArenaLeaderClientTest] receipt",e);}
        done=true;return failures;
    }
}
