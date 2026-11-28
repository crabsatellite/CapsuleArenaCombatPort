package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.battle.*;
import dev.capsulearena.client.*;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.TagSelectPayload;
import org.lwjgl.glfw.GLFW;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Actual KeyboardHandler -> modal -> C2S -> authoritative entity -> S2C.
 * No four-slot HUD/render/native animation, second connected client or original
 * differential claim. One queue case, owned-only reset and natural cooldown. */
public final class ArenaTagClientTest {
    public static final String SCENARIO="runtime_input_tag_controls";
    private static SourceTagMatchController match;
    private static UUID opponent;
    private static SourceTagView initial;
    private static int stage,ticks,failures,fullAmmo,requestBase,soundBase;
    private static boolean restoring,done,saved;
    private static net.minecraft.world.phys.Vec3 oldPosition;
    private static float oldYaw,oldPitch;
    private static int oldSelected;
    private static GameType oldType;
    private static CompletableFuture<Void> work;
    private static final List<JsonObject> ARTIFACTS=new ArrayList<>();
    private static JsonArray trace=new JsonArray();
    private ArenaTagClientTest(){}
    public static void resetForBatch(){
        ArenaTagClient.reset();match=null;opponent=null;initial=null;stage=ticks=failures=0;
        restoring=done=saved=false;work=null;oldType=null;oldPosition=null;ARTIFACTS.clear();trace=new JsonArray();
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
    public static Integer tick(){
        if(done)return failures;var mc=Minecraft.getInstance();
        try{
            if(++ticks>220)throw new IllegalStateException("tag stage timeout "+stage);
            if(restoring){if(work!=null && work.isDone()){work.join();if(mc.player.getVehicle()==null && ArenaTagClient.view()==null)return finish(true);}return null;}
            switch(stage){
                case 0->{
                    if(mc.screen!=null || mc.getOverlay()!=null)return null;
                    if(work==null){work=server(()->{
                        var p=pilot();if(p.getVehicle()!=null)throw new IllegalStateException("tag fixture requires clean unmounted pilot");
                        oldType=p.gameMode.getGameModeForPlayer();oldPosition=p.position();oldYaw=p.getYRot();oldPitch=p.getXRot();oldSelected=p.getInventory().selected;saved=true;
                        p.setGameMode(GameType.CREATIVE);opponent=UUID.randomUUID();
                        match=new SourceTagMatchController(p.serverLevel(),180,2);
                        var carrier=new SourceBattleLifeRuntime.UnitCarrier(2,334,3,1001);
                        var a=new SourceTagMatchController.Sortie("10001",Map.of("10001",carrier));
                        var b=new SourceTagMatchController.Sortie("10005",Map.of("10005",carrier));
                        var unit=match.spawnBanks(p.getUUID(),1,List.of(a,b,a),0,0,p.position(),p.getYRot());
                        var enemy=match.spawnBanks(opponent,2,List.of(a),0,0,p.position().add(10,0,0),0);
                        if(unit==null || enemy==null || !match.prepareSourceShipTagCarrier(p.getUUID(),270001,new SourceTagSwitchRuntime.Modifiers(0,30,0,0)) || !match.start())
                            throw new IllegalStateException("explicit ship fixture failed");
                        unit.setNoAi(true);unit.setNoGravity(true);enemy.setNoAi(true);enemy.setNoGravity(true);
                        fullAmmo=unit.getAttackFSM().getWeaponSlot(1).getAmmoMax();
                        unit.getAttackFSM().getWeaponSlot(1).consumeAmmo();unit.getAttackFSM().getWeaponSlot(1).consumeAmmo();
                        unit.setSourceSpForTest(12345);unit.setHealth(unit.getMaxHealth()*333f/1001f);
                        if(!p.startRiding(unit,true))throw new IllegalStateException("actual passenger mount failed");
                    });return null;}
                    if(!work.isDone())return null;work.join();next();
                }
                case 1->{
                    var v=ArenaTagClient.view();if(v==null || !v.running() || !v.quiescent() || !(mc.player.getVehicle() instanceof UnitEntity))return null;
                    initial=v;requestBase=ArenaTagClient.requests();soundBase=ArenaTagClient.rejectedSounds();
                    ArenaKeyboardFixture.tapSlot(1);record("actual mounted pilot received round-bound S2C; ordinary physical2 selects weapon, not sortie");next();
                }
                case 2->{
                    var g=(UnitEntity)mc.player.getVehicle();if(g.getWeaponSlot()!=1)return null;
                    if(ArenaTagClient.view().active()!=0 || ArenaTagClient.requests()!=requestBase)throw new IllegalStateException("ordinary digit stole sortie path");
                    tab(GLFW.GLFW_PRESS);if(ArenaTagClient.modal())throw new IllegalStateException("Tab press toggled instead of release");
                    tab(GLFW.GLFW_REPEAT);if(ArenaTagClient.modal())throw new IllegalStateException("OS repeat toggled modal");
                    tab(GLFW.GLFW_RELEASE);if(!ArenaTagClient.modal())throw new IllegalStateException("Tab release did not open selector");
                    // Reverse arrival order still uses the source's lowest slot priority.
                    ArenaKeyboardFixture.tapSlot(2);ArenaKeyboardFixture.tapSlot(1);next();
                }
                case 3->{
                    var v=ArenaTagClient.view();var g=(UnitEntity)mc.player.getVehicle();
                    if(v==null || v.active()!=1 || !g.getUnitId().equals("10005"))return null;
                    if(v.charges()!=2 || v.revision()<=initial.revision() || ArenaTagClient.requests()!=requestBase+1 || v.ready())throw new IllegalStateException("tag authority/cool/priority mismatch");
                    if(v.banks().get(0).hp()!=333)throw new IllegalStateException("outgoing native HP did not survive real request");
                    record("Tab release then simultaneous3/2 -> slot2 through real C2S/S2C; independent unit/profile, charge and cooldown");
                    tapTab();ArenaKeyboardFixture.tapSlot(1);next();
                }
                case 4->{
                    if(ticks<3)return null;
                    if(ArenaTagClient.modal() || ArenaTagClient.requests()!=requestBase+1 || ArenaTagClient.rejectedSounds()!=soundBase+1)throw new IllegalStateException("current-slot rejection did not close or emitted packet");
                    tapTab();ArenaKeyboardFixture.tapSlot(0);next();
                }
                case 5->{
                    if(ticks<3)return null;
                    if(ArenaTagClient.requests()!=requestBase+1 || ArenaTagClient.rejectedSounds()!=soundBase+2)throw new IllegalStateException("local cooldown rejection/source0812 cue failed");
                    record("current slot and cooldown reject with source0812 sound request; no weapon-slot side effect");next();
                }
                case 6->{
                    var v=ArenaTagClient.view();if(!v.ready() || !v.quiescent())return null;
                    record("natural engine ticks rearmed source ship35 minus explicit fixture modifier30 minus1");
                    tapTab();ArenaKeyboardFixture.tapSlot(0);next();
                }
                case 7->{
                    var v=ArenaTagClient.view();var g=(UnitEntity)mc.player.getVehicle();
                    if(v.active()!=0 || !g.getUnitId().equals("10001") || g.getSourceSp()!=12345)return null;
                    // ChangeUnitDeck (0x666470) rebuilds the returning entry's banks over the outgoing
                    // positions; 0x6BB150 refills populated slots to the record's ammo.
                    if(v.charges()!=1 || g.getSyncedWeaponHudAmmoCurrent(1)!=fullAmmo)throw new IllegalStateException("returning sortie charge/ammo differs: charges="+v.charges()+" ammo="+g.getSyncedWeaponHudAmmoCurrent(1)+" expected="+fullAmmo);
                    record("real return rebuilds sortie0's banks with the record's ammo (0x6BB150) while pilot fatal SP12345 remains shared");next();
                }
                case 8->{
                    var v=ArenaTagClient.view();if(!v.ready() || !v.quiescent())return null;
                    // Same active slot after round trip: expected-active alone cannot detect ABA.
                    PacketDistributor.sendToServer(new TagSelectPayload(UUID.randomUUID(),v.authority(),v.entity(),initial.revision(),0,2));
                    PacketDistributor.sendToServer(new TagSelectPayload(UUID.randomUUID(),UUID.randomUUID(),v.entity(),v.revision(),0,2));
                    PacketDistributor.sendToServer(new TagSelectPayload(UUID.randomUUID(),v.authority(),UUID.randomUUID(),v.revision(),0,2));next();
                }
                case 9->{
                    if(ticks<5)return null;
                    var v=ArenaTagClient.view();if(v.active()!=0 || v.charges()!=1)throw new IllegalStateException("stale ABA, foreign round or entity mutated current sortie");
                    record("actual network rejects ABA revision, foreign round and foreign entity while live and ready");
                    tapTab();ArenaKeyboardFixture.tapSlot(2);next();
                }
                case 10->{
                    var v=ArenaTagClient.view();if(v.active()!=2)return null;
                    if(v.charges()!=0)throw new IllegalStateException("last charge not consumed");
                    tapTab();ArenaKeyboardFixture.tapSlot(0);next();
                }
                case 11->{
                    if(ticks<3)return null;
                    if(ArenaTagClient.requests()!=requestBase+3 || ArenaTagClient.rejectedSounds()!=soundBase+3 || ArenaTagClient.modal())throw new IllegalStateException("finite charge rejection failed");
                    tapTab();ArenaKeyboardFixture.tapSlot(4);
                    next();
                }
                case 12->{
                    if(ticks<3)return null;
                    if(ArenaTagClient.modal() || ArenaTagClient.requests()!=requestBase+3)throw new IllegalStateException("slot5 did not exit selector as separate item path");
                    tapTab();if(!ArenaTagClient.modal())throw new IllegalStateException("selector failed to reopen");
                    tapTab();if(ArenaTagClient.modal())throw new IllegalStateException("second Tab release did not cancel");
                    record("third real tag consumes last charge; no-charge gate retains authority;5 exits via item, second Tab cancels");cleanup();
                }
            }
            return null;
        }catch(Throwable t){failures++;record("failure: "+t);CapsuleArena.LOGGER.error("[ArenaTagClientTest] stage={}",stage,t);if(restoring)return finish(false);cleanup();return null;}
    }
    private static void tab(int action){ArenaKeyboardFixture.key(ClientSetup.TAG_KEY.getKey().getValue(),action);}
    private static void tapTab(){tab(GLFW.GLFW_PRESS);tab(GLFW.GLFW_RELEASE);}
    private static void next(){stage++;ticks=0;work=null;}
    private static void record(String s){trace.add(s);CapsuleArena.LOGGER.info("[ArenaTagClientTest] {}",s);}
    public static void cleanup(){
        ArenaTagClient.reset();if(restoring || (!saved && match==null))return;
        restoring=true;ticks=0;
        work=server(()->{
            var p=pilot();if(match!=null)match.close();
            if(saved){p.stopRiding();p.setGameMode(oldType);p.teleportTo(oldPosition.x,oldPosition.y,oldPosition.z);p.setYRot(oldYaw);p.setXRot(oldPitch);p.getInventory().selected=oldSelected;}
        });
    }
    private static int finish(boolean clean){
        if(!clean)failures++;
        try{
            var root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath();
            Path path=root.resolve(("run/"+ContentIdentity.researchPrefix()+"tests/tag-controls-")+UUID.randomUUID()+".json");Files.createDirectories(path.getParent());
            var receipt=new JsonObject();receipt.addProperty("scenario",SCENARIO);receipt.addProperty("passed",failures==0 && clean);receipt.addProperty("cleanupPassed",clean);
            receipt.addProperty("scope","actual-local-key-C2S-S2C-three-tags-and-natural-cooldowns-not-four-slot-HUD-tag-animation-original-or-connected-MP");
            receipt.addProperty("renderParity",false);receipt.addProperty("nativeStatePredicateParity",false);receipt.add("trace",trace);
            Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(receipt)+"\n",StandardCharsets.UTF_8);
            var artifact=new JsonObject();artifact.addProperty("path",root.relativize(path).toString().replace('\\','/'));
            artifact.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(artifact);
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("[ArenaTagClientTest] receipt",e);}
        done=true;return failures;
    }
}
