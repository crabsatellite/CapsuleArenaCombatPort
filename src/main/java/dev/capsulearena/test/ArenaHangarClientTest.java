package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.*;
import net.minecraft.world.level.GameType;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.battle.CreativeHangarService;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.hud.*;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Public synthetic KeyMapping -> Screen -> actual C2S/S2C -> mounted replicated suit.
 * One client/world, sparse actual framebuffer graphics gate, no hardware input.
 * Native unlock/sort/fonts/pixels and all-mode match playability stay OPEN. */
public final class ArenaHangarClientTest implements ArenaSourceDialogScreen.FrameObserver {
    public static final String SCENARIO="runtime_input_creative_hangar";
    public static final String WORLD_SCENARIO="runtime_input_world_assembly";
    private static final ArenaHangarClientTest OBSERVER=new ArenaHangarClientTest();
    private static final int[][] SIZES={{1280,720,2},{1280,960,3},{1600,720,3}};
    private static final List<JsonObject> CAPTURES=new ArrayList<>(), ARTIFACTS=new ArrayList<>();
    private static ArenaSourceDialogScreen screen;
    private static SourceCatalogPanel catalog;
    private static NativeImage before;
    private static Path output;
    private static int stage,ticks,failures,oldWidth,oldHeight,oldScale,selectedUnit,oldEntity;
    private static boolean captureRequested,saved,restoring,done;
    private static GameType oldGameType;
    private static CompletableFuture<Void> setup,restore;
    private static JsonArray trace=new JsonArray();
    private static boolean world;
    private static java.util.List<net.minecraft.world.item.ItemStack> oldInventory;
    private static int oldSelected;
    private static net.minecraft.world.phys.Vec3 oldPosition;
    private static CompletableFuture<Void> worldAction;
    private static final List<Integer> worldEntities=new ArrayList<>();
    public static void resetForBatch() {
        cleanup();CAPTURES.clear();ARTIFACTS.clear();stage=ticks=failures=0;oldEntity=-1;
        selectedUnit=0;saved=restoring=done=captureRequested=false;setup=restore=null;oldGameType=null;trace=new JsonArray();
        world=false;oldInventory=null;worldAction=null;worldEntities.clear();
    }
    public static void resetWorldForBatch(){resetForBatch();world=true;}
    public static List<JsonObject> artifacts() {return List.copyOf(ARTIFACTS);}
    public static Integer tick() {
        var mc=Minecraft.getInstance();if(done)return failures;
        try {
            if (++ticks>180) throw new IllegalStateException("hangar stage timeout "+stage);
            if (!saved) {
                if(mc.screen!=null || mc.getOverlay()!=null)return null;
                saved=true;oldWidth=mc.getWindow().getScreenWidth();oldHeight=mc.getWindow().getScreenHeight();oldScale=mc.options.guiScale().get();
                output=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/")+(world?"world-assembly-":"creative-hangar-")+UUID.randomUUID());Files.createDirectories(output);
                setup=new CompletableFuture<>();var id=mc.player.getUUID();
                mc.getSingleplayerServer().execute(() -> {
                    try {var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);oldGameType=p.gameMode.getGameModeForPlayer();
                        oldPosition=p.position();oldSelected=p.getInventory().selected;
                        oldInventory=new ArrayList<>();for(int i=0;i<p.getInventory().getContainerSize();i++)oldInventory.add(p.getInventory().getItem(i).copy());
                        p.setGameMode(world?GameType.SURVIVAL:GameType.CREATIVE);
                        if(world)p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(dev.capsulearena.ModItems.MECH_ASSEMBLY_KIT.get(),2));
                        setup.complete(null);
                    } catch(Throwable e){setup.completeExceptionally(e);}
                });return null;
            }
            if(restoring) {
                if(restore!=null && restore.isDone()) {restore.join();
                    if(mc.screen==null && mc.player.getVehicle()==null && mc.getWindow().getScreenWidth()==oldWidth
                            && mc.getWindow().getScreenHeight()==oldHeight && mc.options.guiScale().get()==oldScale) return finish(true);
                }return null;
            }
            if(stage==0) {
                if(!setup.isDone())return null;setup.join();
                if(world && !dev.capsulearena.battle.WorldMechService.holdsKit(mc.player))return null;
                // This is the registered public mapping, not direct creation of a screen.
                KeyMapping.click(ClientSetup.HANGAR_KEY.getKey());next();return null;
            }
            if(stage==1) {
                if(!(mc.screen instanceof ArenaHangarScreen hangar))return null;
                screen=hangar;catalog=hangar.catalog();
                if(world && catalog.pageCount()!=53)throw new IllegalStateException("world catalog must include1111 units");
                record("public-key-opened-source-hangar"+(world?"; survival full1111 packaged catalog":""));arrangeViewport(0);next();return null;
            }
            if(stage>=2 && stage<=7) {
                if(CAPTURES.size()<stage-1) {if(ticks>=4)captureRequested=true;return null;}
                if(!CAPTURES.getLast().get("passed").getAsBoolean())throw new IllegalStateException("hangar framebuffer mismatch "+(stage-2));
                if(stage==2) {
                    // Rebinding while held must not select the new occupant of that same slot.
                    clickSlot(false);if(!catalog.goToPage(1))throw new IllegalStateException("page1 unavailable");
                    if(releaseSlot())throw new IllegalStateException("stale press released across a page rebind");
                    record("page-rebind-cancelled-press");
                } else if(stage==3) {catalog.goToPage(catalog.pageCount()-1);record("last-page-empty-slots-cleared");}
                else if(stage==4) {catalog.goToPage(0);arrangeViewport(1);}
                else if(stage==5) {catalog.goToPage(1);arrangeViewport(2);}
                else if(stage==6) {catalog.goToPage(catalog.pageCount()-1);}
                else {
                    catalog.goToPage(world?38:1);selectedUnit=catalog.visibleNodes().getFirst().entry().unitId();
                    clickSlot(true);record("source-control-released-C2S-request");next();return null;
                }
                next();return null;
            }
            if(stage==8 || stage==11) {
                var hangar=(ArenaHangarScreen)screen;var reply=hangar.lastReply();
                if(reply==null)return null;
                if(reply.status()!=0 || reply.unitId()!=selectedUnit)throw new IllegalStateException("hangar admission rejected "+reply);
                if(!(mc.player.getVehicle() instanceof UnitEntity suit) || suit.getId()!=reply.entityId()
                        || !suit.getUnitId().equals(Integer.toString(selectedUnit)))return null;
                if(world && !worldEntities.contains(suit.getId()))worldEntities.add(suit.getId());
                if(stage==8) {oldEntity=suit.getId();record("actual-packet-ack-and-mounted-identity");
                    if(world) {
                        worldAction=new CompletableFuture<>();var id=mc.player.getUUID();
                        mc.getSingleplayerServer().execute(()->{try{var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);
                            if(p.getMainHandItem().getCount()!=1)throw new IllegalStateException("first deployment must consume exactly one kit");
                            p.stopRiding();p.teleportTo(p.getX()+10,p.getY(),p.getZ());
                            dev.capsulearena.battle.WorldMechService.forget(id);worldAction.complete(null);
                        }catch(Throwable e){worldAction.completeExceptionally(e);}});
                    }else KeyMapping.click(ClientSetup.HANGAR_KEY.getKey());next();}
                else {
                    if(world) {
                        if(mc.level.getEntity(oldEntity)==null)throw new IllegalStateException("world deployment deleted old suit");
                        record("second survival deployment retained first persistent world suit");
                        worldAction=new CompletableFuture<>();var id=mc.player.getUUID();int target=suit.getId();
                        mc.getSingleplayerServer().execute(()->{try{var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);
                            var s=(UnitEntity)p.serverLevel().getEntity(target);
                            if(!p.getMainHandItem().isEmpty())throw new IllegalStateException("second deployment kit cost missing");
                            p.stopRiding();p.teleportTo(s.getX()+3,s.getY(),s.getZ());s.setHealth(s.getMaxHealth()*.5f);
                            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT,2));
                            worldAction.complete(null);
                        }catch(Throwable e){worldAction.completeExceptionally(e);}});
                        oldEntity=suit.getId();next();return null;
                    }
                    if(mc.level.getEntity(oldEntity)!=null)return null;
                    record("second-public-selection-replaced-only-owned-suit");cleanup();
                }return null;
            }
            if(stage==9) {
                if(world && worldAction!=null){if(!worldAction.isDone())return null;worldAction.join();if(mc.player.getVehicle()!=null)return null;worldAction=null;KeyMapping.click(ClientSetup.HANGAR_KEY.getKey());return null;}
                if(!(mc.screen instanceof ArenaHangarScreen nextScreen) || nextScreen==screen)return null;
                if(!screen.panel().isClosed() || !nextScreen.panel().pressed().isEmpty())throw new IllegalStateException("screen lifetime leak");
                screen=nextScreen;catalog=nextScreen.catalog();next();return null;
            }
            if(stage==10) {
                if(ticks<14)return null;if(world)catalog.goToPage(catalog.pageCount()-1);selectedUnit=catalog.visibleNodes().getFirst().entry().unitId();
                clickSlot(true);next();return null;
            }
            if(world && stage==12) {
                if(!worldAction.isDone() || mc.player.getVehicle()!=null || !mc.player.getMainHandItem().is(net.minecraft.world.item.Items.IRON_INGOT))return null;worldAction.join();
                var suit=(UnitEntity)mc.level.getEntity(oldEntity);if(suit==null || Math.abs(suit.getHealth()/suit.getMaxHealth()-.5f)>.001)return null;
                mc.gameMode.interact(mc.player,suit,net.minecraft.world.InteractionHand.MAIN_HAND);record("actual survival entity-interact C2S iron repair");next();return null;
            }
            if(world && stage==13) {
                var suit=(UnitEntity)mc.level.getEntity(oldEntity);
                if(suit==null || Math.abs(suit.getHealth()/suit.getMaxHealth()-.6f)>.001 || mc.player.getMainHandItem().getCount()!=1)return null;
                record("actual S2C HP10percent repair and exactly one iron consumed");
                worldAction=new CompletableFuture<>();var id=mc.player.getUUID();int target=suit.getId();
                mc.getSingleplayerServer().execute(()->{try{var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);
                    var s=(UnitEntity)p.serverLevel().getEntity(target);s.hurt(s.damageSources().genericKill(),100000f);
                    worldAction.complete(null);
                }catch(Throwable e){worldAction.completeExceptionally(e);}});next();return null;
            }
            if(world && stage==14) {
                if(!worldAction.isDone() || mc.level.getEntity(oldEntity)!=null)return null;worldAction.join();
                record("actual destroyed world suit removed S2C; no respawn queue");cleanup();return null;
            }
            return null;
        } catch(Throwable error) {
            failures++;record("failure: "+error);CapsuleArena.LOGGER.error("[ArenaHangarClientTest] stage={}",stage,error);
            if(restoring)return finish(false);cleanup();return null;
        }
    }
    private static void next(){stage++;ticks=0;captureRequested=false;}
    private static void arrangeViewport(int index) {
        var mc=Minecraft.getInstance();var size=SIZES[index];mc.options.guiScale().set(size[2]);mc.getWindow().setWindowed(size[0],size[1]);mc.resizeDisplay();
        screen.setFrameObserver(OBSERVER);
    }
    private static double[] slotPoint() {
        var mc=Minecraft.getInstance();var w=catalog.panel().dialog().widget("UnitIcon0");var root=catalog.panel().dialog().root();
        var v=SourceUiPanel.fit(mc.getWindow().getWidth()/mc.getWindow().getGuiScale(),mc.getWindow().getHeight()/mc.getWindow().getGuiScale());
        return new double[]{(v.x()+(root.x()+w.x()+w.width()/2.0)*v.scale())*mc.getWindow().getGuiScaledWidth()/v.width(),
                (v.y()+(root.y()+w.y()+w.height()/2.0)*v.scale())*mc.getWindow().getGuiScaledHeight()/v.height()};
    }
    private static void clickSlot(boolean release) {
        var p=slotPoint();screen.mouseMoved(p[0],p[1]);if(!screen.mouseClicked(p[0],p[1],0))throw new IllegalStateException("slot press not consumed");
        if(release && !screen.mouseReleased(p[0],p[1],0))throw new IllegalStateException("slot release not consumed");
    }
    private static boolean releaseSlot(){var p=slotPoint();return screen.mouseReleased(p[0],p[1],0);}
    @Override public void beforeDraw(ArenaSourceDialogScreen current) {
        if(captureRequested && current==screen && before==null)before=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }
    @Override public void afterDraw(ArenaSourceDialogScreen current) {
        if(before==null || current!=screen)return;captureRequested=false;var start=before;before=null;
        try(start;var after=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            var result=ArenaSourceUiClientTest.compareFramebuffers(start,after,current);
            int iconCount=(int)current.lastDraws().stream().filter(d -> d.widget().matches("UnitIcon[0-9]+" )).count();
            boolean identity=iconCount==catalog.visibleNodes().size();
            for(int slot=0;slot<catalog.visibleNodes().size();slot++) {
                var node=catalog.visibleNodes().get(slot);String name="UnitIcon"+slot;
                var library=(world?SourceUnitCatalog.world():SourceUnitCatalog.bundled()).library();
                var frame=library.sprite(node.entry().sprite(node.flag8Raw())).frames().getFirst();
                String expected=library.texture(frame.texturePath()).resource();
                identity &= current.lastDraws().stream().anyMatch(d -> d.widget().equals(name) && d.texture().equals(expected)
                        && d.u0()==frame.u0() && d.u1()==frame.u1() && d.v0()==frame.v0() && d.v1()==frame.v1());
            }
            result.addProperty("stage",stage);result.addProperty("page",catalog.page());result.addProperty("iconCount",iconCount);
            result.addProperty("boundIdentityPassed",identity);result.addProperty("passed",result.get("passed").getAsBoolean() && identity);
            Path a=output.resolve(CAPTURES.size()+"-before.png"),b=output.resolve(CAPTURES.size()+"-after.png");start.writeToFile(a);after.writeToFile(b);
            result.add("before",artifact(a));result.add("after",artifact(b));CAPTURES.add(result);
            CapsuleArena.LOGGER.info("[ArenaHangarClientTest] framebuffer stage={} page={} icons={} passed={}",stage,catalog.page(),iconCount,result.get("passed"));
        }catch(Throwable error){var failed=new JsonObject();failed.addProperty("passed",false);failed.addProperty("error",error.toString());CAPTURES.add(failed);}
    }
    public static void cleanup() {
        var mc=Minecraft.getInstance();if(screen!=null){screen.setFrameObserver(null);if(mc.screen==screen)mc.setScreen(null);else screen.removed();}
        if(before!=null){before.close();before=null;}captureRequested=false;
        if(saved && !restoring) {
            restoring=true;ticks=0;mc.options.guiScale().set(oldScale);mc.getWindow().setWindowed(oldWidth,oldHeight);mc.resizeDisplay();
            restore=new CompletableFuture<>();var id=mc.player.getUUID();
            mc.getSingleplayerServer().execute(() -> {
                try{CreativeHangarService.release(id);var p=mc.getSingleplayerServer().getPlayerList().getPlayer(id);
                    if(p!=null && world){p.stopRiding();var entities=new ArrayList<net.minecraft.world.entity.Entity>();
                        for(var ownedId:worldEntities){var e=p.serverLevel().getEntity(ownedId);
                            if(e instanceof UnitEntity g && g.getPersistentData().hasUUID("ArenaWorldAssembler") && g.getPersistentData().getUUID("ArenaWorldAssembler").equals(id))entities.add(g);}
                        entities.forEach(net.minecraft.world.entity.Entity::discard);dev.capsulearena.battle.WorldMechService.forget(id);
                    }
                    if(p!=null && oldGameType!=null){p.setGameMode(oldGameType);
                        if(oldInventory!=null){for(int i=0;i<oldInventory.size();i++)p.getInventory().setItem(i,oldInventory.get(i));p.getInventory().selected=oldSelected;}
                        if(world && oldPosition!=null)p.teleportTo(oldPosition.x,oldPosition.y,oldPosition.z);
                    }restore.complete(null);
                }catch(Throwable e){restore.completeExceptionally(e);}
            });
        }
    }
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath();}
    private static void record(String value){trace.add(value);}
    private static JsonObject artifact(Path path)throws Exception {
        var a=new JsonObject();a.addProperty("path",root().relativize(path).toString().replace('\\','/'));
        a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));return a;
    }
    /** A development-checkout input; a lane that does not carry it (the formal client) records it as absent. */
    private static JsonObject optionalArtifact(Path path)throws Exception {
        if(Files.isRegularFile(path))return artifact(path);
        var a=new JsonObject();a.addProperty("path",root().relativize(path).toString().replace('\\','/'));a.addProperty("absent",true);return a;
    }
    private static void optionalDirectory(Path directory,JsonArray inputs)throws Exception {
        if(!Files.isDirectory(directory)){inputs.add(optionalArtifact(directory));return;}
        try(var paths=Files.list(directory)){for(var path:paths.sorted().toList())inputs.add(artifact(path));}
    }
    /** A content table as the client loaded it, from whichever content source this lane uses. */
    private static JsonObject loadedArtifact(String resource)throws Exception {
        var a=new JsonObject();a.addProperty("resource",resource);
        try(var stream=dev.capsulearena.content.PrivateContentStreams.open(resource)){
            if(stream==null)throw new IllegalStateException("loaded content lacks "+resource);
            a.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(stream.readAllBytes())));
        }
        return a;
    }
    private static int finish(boolean cleanupPassed) {
        done=true;if(!cleanupPassed)failures++;
        try {
            var result=new JsonObject();result.addProperty("schemaVersion",1);result.addProperty("scenario",world?WORLD_SCENARIO:SCENARIO);
            result.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            result.addProperty("inputScope","synthetic-public-KeyMapping-and-Screen-callbacks-actual-C2S-S2C-no-hardware");
            result.addProperty("claimStatus",world?"survival-world-catalog-deploy-repair-destruction-not-full-combat-feel-or-native-parity":"creative-catalog-test-drive-only-not-all-modes-or-native-parity");
            result.addProperty("originalParityPassed",false);result.addProperty("allModesPlaytestPassed",false);
            result.addProperty("captureCount",CAPTURES.size());result.addProperty("cleanupPassed",cleanupPassed);
            result.addProperty("passed",failures==0 && cleanupPassed && CAPTURES.size()==6 && stage==(world?14:11));
            result.add("trace",trace);var captures=new JsonArray();CAPTURES.forEach(captures::add);result.add("captures",captures);
            var inputs=new JsonArray();
            for(String path:List.of("src/main/java/dev/capsulearena/test/ArenaHangarClientTest.java","src/main/java/dev/capsulearena/test/ArenaSourceUiClientTest.java",
                    "src/main/java/dev/capsulearena/client/hud/ArenaHangarScreen.java","src/main/java/dev/capsulearena/client/hud/ArenaSourceDialogScreen.java",
                    "src/main/java/dev/capsulearena/hud/SourceUiLibrary.java","src/main/java/dev/capsulearena/hud/SourceUiPanel.java",
                    "src/main/java/dev/capsulearena/hud/SourceUnitCatalog.java","src/main/java/dev/capsulearena/hud/SourceCatalogPanel.java",
                    "src/main/java/dev/capsulearena/client/ClientSetup.java","src/main/java/dev/capsulearena/network/ArenaNetwork.java",
                    "src/main/java/dev/capsulearena/network/HangarSelectPayload.java","src/main/java/dev/capsulearena/network/HangarReplyPayload.java",
                    "src/main/java/dev/capsulearena/network/HangarClientBridge.java","src/main/java/dev/capsulearena/battle/CreativeHangarService.java",
                    "src/main/java/dev/capsulearena/entity/UnitEntity.java",(ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"catalog-ui-runtime.json")))inputs.add(optionalArtifact(root().resolve(path)));
            for(String table:List.of("catalog-ui.json","source-ui.json"))inputs.add(loadedArtifact("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/"+table));
            for(String directory:List.of("catalog-ui","source-ui"))
                optionalDirectory(root().resolve(("content/original/assets/"+ContentIdentity.namespace()+"/textures/"+ContentIdentity.root()+"/")+directory),inputs);
            if(world){
                for(String path:List.of("src/main/java/dev/capsulearena/battle/WorldMechService.java","src/main/java/dev/capsulearena/battle/WorldMechRules.java",
                        "src/main/java/dev/capsulearena/ModItems.java",
                        "src/main/resources/data/capsulearena/recipe/mech_assembly_kit.json"))inputs.add(optionalArtifact(root().resolve(path)));
                inputs.add(loadedArtifact("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/world-catalog.json"));
                optionalDirectory(root().resolve(("content/original/assets/"+ContentIdentity.namespace()+"/textures/"+ContentIdentity.root()+"/world-ui")),inputs);
            }
            result.add("inputs",inputs);var gson=new GsonBuilder().setPrettyPrinting().create();var receipt=output.resolve("receipt.json");
            Files.writeString(receipt,gson.toJson(result)+"\n",StandardCharsets.UTF_8);ARTIFACTS.add(artifact(receipt));
            result.add("sealedReceipt",artifact(receipt));Files.writeString(root().resolve(world?(ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"world-assembly-client.json"):(ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"creative-hangar-client.json")),gson.toJson(result)+"\n",StandardCharsets.UTF_8);
            if(!result.get("passed").getAsBoolean() && failures==0)failures++;
        }catch(Throwable error){failures++;CapsuleArena.LOGGER.error("[ArenaHangarClientTest] sealing failed",error);}
        return failures;
    }
}
