package dev.capsulearena.test;

import dev.capsulearena.collectible.FigureItem;
import dev.capsulearena.content.CollectiblePacks;
import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.data.CreativeFormVisibility;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import dev.capsulearena.ModCreativeTabs;
import dev.capsulearena.ModItems;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.SourceFormDeployment;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.item.MechSpawnItem;
import dev.capsulearena.mixin.CreativeInventoryTestAccessor;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Public E -> dedicated creative tab -> search -> ordinary slot SWAP/C2S
 * -> use-on/C2S -> replicated rider -> physical W -> actual model/world frame. */
public final class ArenaCreativeMechPlacementClientTest {
    public static final String SCENARIO="runtime_input_creative_mech_placement";
    private static final int CAPTURE_FORM_SEARCH = 20;
    private static final List<String> CASES=List.of("10001","10021","24795");
    private static final List<JsonObject> ARTIFACTS=new ArrayList<>(),PHASES=new ArrayList<>(),FRAMES=new ArrayList<>();
    private static int meshDraws,opaqueFrames;
    private static final Set<Integer> ownedEntities=new HashSet<>();
    private static int stage,ticks,index,failures,searchCount,entityId=-1,driveFrames;
    private static boolean done,allSearchCaptured,unitSearchCaptured,restoring;
    private static String error="";
    private static CreativeModeInventoryScreen screen;
    private static net.minecraft.world.item.CreativeModeTab oldTab;
    private static GameType oldMode;
    private static List<ItemStack> oldInventory;
    private static int oldSelected;
    private static float oldYaw,oldPitch;
    private static boolean selectedSlot,restored;
    private static Vec3 oldPosition,driveStart;
    private static Path directory;
    private static CompletableFuture<Void> action;
    private static CompletableFuture<Boolean> inventoryFence;
    private static final Consumer<ScreenEvent.Render.Post> GUI=event->{
        if(done||screen==null||event.getScreen()!=screen)return;
        try {
            if(stage==2&&!allSearchCaptured){capture("arena-tab");allSearchCaptured=true;}
            if (stage == CAPTURE_FORM_SEARCH && !unitSearchCaptured) {
                capture("initial-form-search");
                unitSearchCaptured = true;
            }
            if(stage==3&&!unitSearchCaptured){capture("search-"+CASES.get(index));unitSearchCaptured=true;}
        }catch(Exception e){error="creative framebuffer: "+e;}
    };
    private ArenaCreativeMechPlacementClientTest(){}
    private static Path root(){return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();}
    public static List<JsonObject> artifacts(){return List.copyOf(ARTIFACTS);}
    public static void resetForBatch(){
        NeoForge.EVENT_BUS.unregister(GUI);NeoForge.EVENT_BUS.addListener(GUI);
        stage=ticks=index=failures=searchCount=driveFrames=0;entityId=-1;
        done=allSearchCaptured=unitSearchCaptured=restoring=false;error="";screen=null;oldTab=null;
        selectedSlot=restored=false;
        oldMode=null;oldInventory=null;action=null;inventoryFence=null;oldPosition=driveStart=null;
        PHASES.clear();ARTIFACTS.clear();FRAMES.clear();ownedEntities.clear();meshDraws=opaqueFrames=0;
        directory=root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/creative-placement-")+UUID.randomUUID());
    }
    private static void next(int value){stage=value;ticks=0;}
    public static Integer tick(){
        if(done)return failures;
        var mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.getSingleplayerServer()==null)return null;
        try{
            if(stage==7){
                if(++ticks>240)throw new IllegalStateException("creative restore fence timeout");
                if(!action.isDone())return null;action.join();
                if(mc.player.getVehicle()!=null||mc.gameMode.getPlayerMode()!=oldMode
                        ||mc.player.getInventory().selected!=oldSelected
                        ||mc.player.position().distanceTo(oldPosition)>.02)return null;
                for(int i=0;i<oldInventory.size();i++)if(!ItemStack.matches(oldInventory.get(i),mc.player.getInventory().getItem(i)))return null;
                for(int id:ownedEntities)if(mc.level.getEntity(id)!=null)return null;
                restored=true;return finish();
            }
            if(!error.isBlank())throw new IllegalStateException(error);
            if(++ticks>240)throw new IllegalStateException("creative placement stage timeout "+stage+" unit="+index);
            if(stage==0){
                Files.createDirectories(directory);oldTab=CreativeInventoryTestAccessor.capsulearena$selectedTab();
                action=new CompletableFuture<>();UUID pilot=mc.player.getUUID();var server=mc.getSingleplayerServer();
                server.execute(()->{try{var p=server.getPlayerList().getPlayer(pilot);
                    oldMode=p.gameMode.getGameModeForPlayer();oldPosition=p.position();oldSelected=p.getInventory().selected;
                    oldYaw=p.getYRot();oldPitch=p.getXRot();
                    oldInventory=new ArrayList<>();for(int i=0;i<p.getInventory().getContainerSize();i++)oldInventory.add(p.getInventory().getItem(i).copy());
                    p.setGameMode(GameType.CREATIVE);
                    CollectiblePackProbe.server(p);
                    p.connection.teleport(0,p.getY(),0,0,0);action.complete(null);
                }catch(Throwable e){action.completeExceptionally(e);}});next(1);return null;
            }
            if(stage==1){
                if(!action.isDone()||!mc.gameMode.getPlayerMode().isCreative()||mc.player.getVehicle()!=null)return null;
                action.join();if(ticks<6)return null;
                // Ordinary hotbar key path: do not assume the saved player
                // happened to have slot zero selected before this scenario.
                if(!selectedSlot){
                    ArenaKeyboardFixture.key(mc.options.keyHotbarSlots[0].getKey().getValue(),GLFW.GLFW_PRESS);
                    ArenaKeyboardFixture.key(mc.options.keyHotbarSlots[0].getKey().getValue(),GLFW.GLFW_RELEASE);
                    selectedSlot=true;return null;
                }
                if(mc.player.getInventory().selected!=0)return null;
                ArenaKeyboardFixture.key(mc.options.keyInventory.getKey().getValue(),GLFW.GLFW_PRESS);
                ArenaKeyboardFixture.key(mc.options.keyInventory.getKey().getValue(),GLFW.GLFW_RELEASE);
                next(index==0&&!allSearchCaptured?2:3);screen=null;unitSearchCaptured=false;return null;
            }
            if (stage == CAPTURE_FORM_SEARCH) {
                if (unitSearchCaptured) {
                    next(3);
                    screen = null;
                    unitSearchCaptured = false;
                }
                return null;
            }
            if(stage==2||stage==3){
                if(!(mc.screen instanceof CreativeModeInventoryScreen current))return null;
                if (screen == null && stage == 2 && Boolean.getBoolean("capsulearena.tests.arenaTabFirstPageRequired")) {
                    if (ticks < 20) return null;
                    var visible = current.getCurrentPage().getVisibleTabs();
                    var arenaTab = ModCreativeTabs.ARENA.get();
                    CapsuleArena.LOGGER.info("[Arena creative initial page] registered={} displayItems={} visibleTabs={}",
                            BuiltInRegistries.CREATIVE_MODE_TAB.getKey(arenaTab), arenaTab.getDisplayItems().size(),
                            visible.stream().map(BuiltInRegistries.CREATIVE_MODE_TAB::getKey).toList());
                    ArenaEvidenceCapture.still("initial-creative-tabs");
                    require(visible.contains(arenaTab), "arena tab has content but is missing from the initial creative page");
                    var iconModel = mc.getItemRenderer().getModel(arenaTab.getIconItem(), mc.level, mc.player, 0);
                    var kitModel = mc.getItemRenderer().getModel(ModItems.MECH_ASSEMBLY_KIT.get().getDefaultInstance(),
                            mc.level, mc.player, 0);
                    require(iconModel != mc.getModelManager().getMissingModel() && iconModel != kitModel,
                            "arena tab icon must render its own capsule model");
                    var tabs = (CreativeInventoryTestAccessor) (Object) current;
                    double x = current.getGuiLeft() + tabs.capsulearena$getTabX(arenaTab) + 12;
                    double y = current.getGuiTop() + tabs.capsulearena$getTabY(arenaTab) + 14;
                    require(current.mouseClicked(x, y, 0) && current.mouseReleased(x, y, 0)
                                    && CreativeInventoryTestAccessor.capsulearena$selectedTab() == arenaTab,
                            "clicking the initial-page capsule icon must open the arena category");
                    CapsuleArena.LOGGER.info("[Arena creative initial page] capsule icon clicked into {}", arenaTab.getDisplayName().getString());
                }
                if(screen==null){screen=current;
                    ((CreativeInventoryTestAccessor)(Object)screen).capsulearena$selectTab(ModCreativeTabs.ARENA.get());
                    search(stage==2?"":ModItems.PACKAGED_MECH_ITEMS.get(CASES.get(index)).get()
                            .getDefaultInstance().getHoverName().getString());
                    var items=screen.getMenu().items;
                    if(stage==2){
                        var ids=new TreeSet<String>();for(var stack:items)if(stack.getItem() instanceof MechSpawnItem item)require(ids.add(item.unitId()),"duplicate creative result "+item.unitId());
                        var alternates = SourceFormDeployment.alternateOrigins();
                        var initialIds = new TreeSet<>(ModItems.PACKAGED_MECH_ITEMS.keySet());
                        initialIds.removeIf(id -> CreativeFormVisibility.hidden(id)
                                || ModItems.PACKAGED_MECH_ITEMS.get(id).get().getDefaultInstance()
                                        .is(ModCreativeTabs.HIDDEN_ITEMS));
                        require(ids.equals(initialIds),"arena tab differs from initial-form catalogue");
                        require(ids.contains("10021") && !ids.contains("10043") && "10021".equals(alternates.get("10043")),
                                "known transform pair does not display exactly its initial form");
                        var alternate = ModItems.PACKAGED_MECH_ITEMS.get("10043").get().getDefaultInstance();
                        require(CreativeModeTabs.searchTab().getDisplayItems().stream().noneMatch(stack -> stack.is(alternate.getItem())),
                                "alternate form still in global creative search");
                        var globalIds = new TreeSet<String>();
                        for (var stack : CreativeModeTabs.searchTab().getDisplayItems()) {
                            if (stack.getItem() instanceof MechSpawnItem mech) globalIds.add(mech.unitId());
                        }
                        require(globalIds.equals(ids), "global search and arena tab have different mech items");
                        String pairs = System.getProperty("capsulearena.tests.creativeCataloguePairs", "");
                        for (String declaration : pairs.isBlank() ? List.<String>of() : List.of(pairs.split(";"))) {
                            var pair = declaration.split(",", -1);
                            require(pair.length == 2 && ids.contains(pair[0]) && !ids.contains(pair[1]),
                                    "initial form and its stage must appear once: " + declaration);
                            var searchItems = CreativeModeTabs.searchTab().getDisplayItems();
                            var initialForm = ModItems.PACKAGED_MECH_ITEMS.get(pair[0]).get();
                            var hiddenStage = ModItems.PACKAGED_MECH_ITEMS.get(pair[1]).get();
                            require(searchItems.stream().anyMatch(stack -> stack.is(initialForm)),
                                    "initial form missing from global creative search: " + pair[0]);
                            require(searchItems.stream().noneMatch(stack -> stack.is(hiddenStage)),
                                    "alternate form still appears in global creative search: " + pair[1]);
                            for (var figureItem : CollectiblePacks.figureItems()) {
                                if (figureItem instanceof FigureItem figure
                                        && Integer.toString(figure.figure().unit()).equals(pair[1])) {
                                    require(searchItems.stream().noneMatch(stack -> stack.is(figureItem))
                                                    && items.stream().noneMatch(stack -> stack.is(figureItem)),
                                            "alternate figure still appears in creative inventory: " + pair[1]);
                                }
                            }
                        }
                        searchCount=ids.size();
                        require(items.stream().anyMatch(stack -> stack.is(ModItems.MECH_ASSEMBLY_KIT.get())), "arena tab omitted assembly kit");
                        var kitModel = net.minecraft.client.resources.model.ModelResourceLocation.inventory(ModItems.MECH_ASSEMBLY_KIT.getId());
                        require(mc.getModelManager().getModel(kitModel) != mc.getModelManager().getMissingModel(),
                                "arena tab assembly kit uses the missing inventory model");
                        require(items.stream().anyMatch(stack -> stack.is(ModItems.UNIT_SPAWNER.get())), "arena tab omitted unit spawner");
                        for (var key : List.of(CreativeModeTabs.TOOLS_AND_UTILITIES, CreativeModeTabs.SPAWN_EGGS)) {
                            var tab = BuiltInRegistries.CREATIVE_MODE_TAB.getOrThrow(key);
                            require(tab.getDisplayItems().stream().noneMatch(stack -> stack.getItem() instanceof MechSpawnItem
                                    || stack.is(ModItems.MECH_ASSEMBLY_KIT.get()) || stack.is(ModItems.UNIT_SPAWNER.get())),
                                    "arena item still in vanilla tab " + key.location());
                        }
                        var tagged = BuiltInRegistries.ITEM.getTag(ModCreativeTabs.ARENA_ITEMS);
                        tagged.ifPresent(entries -> entries.forEach(item -> {
                            var stack = item.value().getDefaultInstance();
                            if (stack.is(ModCreativeTabs.HIDDEN_ITEMS)
                                    || stack.getItem() instanceof MechSpawnItem mech
                                            && CreativeFormVisibility.hidden(mech.unitId())
                                    || stack.getItem() instanceof FigureItem figure
                                            && CreativeFormVisibility.hidden(
                                                    Integer.toString(figure.figure().unit()))) return;
                            require(ModCreativeTabs.ARENA.get().contains(stack), "tagged item is missing from arena tab: " + stack);
                            require(CreativeModeTabs.allTabs().stream()
                                    .filter(tab -> tab != ModCreativeTabs.ARENA.get()
                                            && tab.getType() == net.minecraft.world.item.CreativeModeTab.Type.CATEGORY)
                                    .noneMatch(tab -> tab.contains(stack)), "tagged item still shown in another category: " + stack);
                        }));
                        var hidden = BuiltInRegistries.ITEM.getTag(ModCreativeTabs.HIDDEN_ITEMS);
                        hidden.ifPresent(entries -> entries.forEach(item -> {
                            var stack = item.value().getDefaultInstance();
                            require(CreativeModeTabs.allTabs().stream().noneMatch(tab -> tab.contains(stack)),
                                    "hidden display variant still in creative inventory: " + stack);
                        }));
                        var row=new JsonObject();row.addProperty("kind","actual-arena-tab");row.add("unitIds",new GsonBuilder().create().toJsonTree(ids));
                        row.addProperty("taggedItems", tagged.map(net.minecraft.core.HolderSet::size).orElse(0));
                        row.addProperty("hiddenDisplayItems", hidden.map(net.minecraft.core.HolderSet::size).orElse(0));
                        row.addProperty("registeredUnitItems", ModItems.PACKAGED_MECH_ITEMS.size());
                        row.addProperty("collectibles", CollectiblePackProbe.client(mc, ModCreativeTabs.ARENA.get()));
                        PHASES.add(row);
                    }
                    return null;
                }
                if (stage == 2) {
                    if (!allSearchCaptured) return null;
                    String frameUnit = System.getProperty("capsulearena.tests.creativeFormScreenshotUnit", "");
                    if (!frameUnit.isBlank()) {
                        search(ModItems.PACKAGED_MECH_ITEMS.get(frameUnit).get().getDefaultInstance().getHoverName().getString());
                        require(screen.getMenu().items.stream().anyMatch(stack ->
                                stack.getItem() instanceof MechSpawnItem mech && mech.unitId().equals(frameUnit)),
                                "initial form missing from typed arena search: " + frameUnit);
                        next(CAPTURE_FORM_SEARCH);
                    } else {
                        next(3);
                        screen = null;
                    }
                    return null;
                }
                if(!unitSearchCaptured)return null;
                var slot=screen.getMenu().slots.stream().limit(45)
                        .filter(candidate -> candidate.getItem().getItem() instanceof MechSpawnItem item
                                && item.unitId().equals(CASES.get(index)))
                        .findFirst().orElseThrow(() -> new IllegalStateException("unit missing from arena tab search: " + CASES.get(index)));
                ((CreativeInventoryTestAccessor)(Object)screen).capsulearena$slotClicked(slot,slot.index,0,ClickType.SWAP);
                next(4);inventoryFence=null;return null;
            }
            if(stage==4){
                String unit=CASES.get(index);if(!(mc.player.getMainHandItem().getItem() instanceof MechSpawnItem item)||!item.unitId().equals(unit))return null;
                if(inventoryFence==null){inventoryFence=new CompletableFuture<>();UUID pilot=mc.player.getUUID();var fence=inventoryFence;var server=mc.getSingleplayerServer();
                    server.execute(()->{var p=server.getPlayerList().getPlayer(pilot);fence.complete(p.getMainHandItem().getItem() instanceof MechSpawnItem i&&i.unitId().equals(unit));});return null;}
                if(!inventoryFence.isDone())return null;if(!inventoryFence.join()){inventoryFence=null;return null;}
                screen.onClose();screen=null;
                var block=BlockPos.containing(.5,mc.player.getY()-1,2.5);
                var hit=new BlockHitResult(new Vec3(.5,block.getY()+1,2.5),Direction.UP,block,false);
                require(mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,hit).consumesAction(),"ordinary client use-on failed");
                next(5);driveFrames=opaqueFrames=0;driveStart=null;return null;
            }
            if(stage==5){
                if(!(mc.player.getVehicle() instanceof UnitEntity suit)||!suit.getUnitId().equals(CASES.get(index)))return null;
                entityId=suit.getId();
                if(driveStart==null){
                    boolean expectedBank=dev.capsulearena.combat.SourceFormDeployment.alternateAtDeployment(suit.getUnitId());
                    require(suit.isSourceAlternateCombatMode()==expectedBank,"actual item deployment replicated wrong live bank");
                    require(suit.getModelOriginFormId().equals(dev.capsulearena.combat.SourceFormDeployment.constructorForm(suit.getUnitId())),"actual item deployment lost exact constructor origin");
                    driveStart=suit.position();ownedEntities.add(entityId);
                    var server=mc.getSingleplayerServer();UUID pilot=mc.player.getUUID();int id=entityId;
                    server.execute(()->{var p=server.getPlayerList().getPlayer(pilot);var e=p.serverLevel().getEntity(id);
                        if(e instanceof UnitEntity g&&g.getPersistentData().hasUUID("ArenaWorldAssembler")
                                &&g.getPersistentData().getUUID("ArenaWorldAssembler").equals(pilot))g.addTag("arena_bare_metal_fixture");});
                    ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(),GLFW.GLFW_PRESS);ticks=0;return null;
                }
                if(ticks<8||driveFrames<3||opaqueFrames<3)return null;
                ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(),GLFW.GLFW_RELEASE);
                require(suit.getCombatActionSequence()==0,"placement/ordinary W incorrectly emitted a combat action");
                require(suit.position().distanceTo(driveStart)>.01,"normal piloted mech did not move");
                var phase=new JsonObject();phase.addProperty("kind","actual-creative-placement-drive");phase.addProperty("unit",suit.getUnitId());
                phase.addProperty("entity",entityId);phase.addProperty("uuid",suit.getUUID().toString());phase.addProperty("worldFrames",driveFrames);
                phase.addProperty("translationBlocks",suit.position().distanceTo(driveStart));phase.addProperty("creativeItemRemain",mc.player.getMainHandItem().getCount());
                phase.addProperty("serverInventoryConfirmed",true);phase.addProperty("replicatedPilotMounted",mc.player.getVehicle()==suit);
                phase.addProperty("resolvedBodyUnit",UnitMeshRenderer.lastResolvedBodyUnit(entityId));
                phase.addProperty("combatActionSequence",suit.getCombatActionSequence());phase.addProperty("opaqueSubmittedFrames",opaqueFrames);
                phase.addProperty("alternateBank",suit.isSourceAlternateCombatMode());phase.addProperty("modelOrigin",suit.getModelOriginFormId());
                require(mc.player.getMainHandItem().getCount()>0,"creative use-on spent its item");PHASES.add(phase);
                action=new CompletableFuture<>();var future=action;var server=mc.getSingleplayerServer();UUID pilot=mc.player.getUUID();int id=entityId;
                server.execute(()->{try{var p=server.getPlayerList().getPlayer(pilot);var g=(UnitEntity)p.serverLevel().getEntity(id);
                    require(g!=null&&g.getPersistentData().getUUID("ArenaWorldAssembler").equals(pilot),"normal placed suit lost source ownership");
                    p.stopRiding();g.discard();p.connection.teleport(0,oldPosition.y,0,0,0);future.complete(null);
                }catch(Throwable e){future.completeExceptionally(e);}});next(6);return null;
            }
            if(stage==6){
                if(!action.isDone()||mc.player.getVehicle()!=null||mc.level.getEntity(entityId)!=null)return null;action.join();
                ownedEntities.remove(entityId);entityId=-1;
                if(++index<CASES.size()){selectedSlot=false;next(1);return null;}beginRestore();return null;
            }
        }catch(Throwable e){failures++;error=e.toString();CapsuleArena.LOGGER.error("[Arena creative placement] stage={} index={}",stage,index,e);
            if(restoring)return finish();beginRestore();}
        return null;
    }
    private static void search(String query){
        ((CreativeInventoryTestAccessor)(Object)screen).capsulearena$searchBox().setValue("");
        for(char c:query.toCharArray())require(screen.charTyped(c,0),"normal search character was rejected");
    }
    public static void beforeWorldFrame(){meshDraws=0;}
    public static void observeMeshDraw(UnitEntity entity){if(!done&&stage==5&&entity.getId()==entityId)meshDraws++;}
    /** After the complete production world render, not a static asset screenshot. */
    public static void afterWorldFrame(){
        if(done||stage!=5||driveStart==null)return;
        var mc=Minecraft.getInstance();if(!(mc.player.getVehicle() instanceof UnitEntity g)||g.getId()!=entityId)return;
        if(!g.getUnitId().equals(UnitMeshRenderer.lastResolvedBodyUnit(entityId)))return;
        try{
            var row=new JsonObject();row.addProperty("unit",g.getUnitId());row.addProperty("worldFrame",driveFrames);
            row.addProperty("meshDraws",meshDraws);finite(row,"modelOpacity",UnitMeshRenderer.lastRenderedModelOpacity(entityId));
            finite(row,"distanceOpacityEC",UnitMeshRenderer.lastRenderedDistanceOpacityEc(entityId));
            row.addProperty("sourceScale",g.getSourceModelBaseScaleRaw());row.addProperty("combatActionSequence",g.getCombatActionSequence());
            row.addProperty("alternateBank",g.isSourceAlternateCombatMode());row.addProperty("modelOrigin",g.getModelOriginFormId());
            var camera=mc.gameRenderer.getMainCamera();row.add("cameraPosition",new GsonBuilder().create().toJsonTree(camera.getPosition()));
            row.add("position",new GsonBuilder().create().toJsonTree(g.position()));
            row.addProperty("animation",String.valueOf(UnitMeshRenderer.lastRenderedAnimation(entityId)));FRAMES.add(row);
            String label="world-"+g.getUnitId()+"-"+String.format(Locale.ROOT,"%04d",driveFrames);
            capture(label);row.addProperty("framebuffer",label+".png");
            if(meshDraws>0&&UnitMeshRenderer.lastRenderedModelOpacity(entityId)>.99f){
                if(opaqueFrames==2)capture("placed-drive-"+g.getUnitId());opaqueFrames++;
            }
            driveFrames++;
        }catch(Exception e){error="actual drive framebuffer: "+e;}
    }
    private static void beginRestore(){
        restoring=true;var mc=Minecraft.getInstance();
        ArenaKeyboardFixture.key(mc.options.keyUp.getKey().getValue(),GLFW.GLFW_RELEASE);
        if(screen!=null&&mc.screen==screen)screen.onClose();screen=null;NeoForge.EVENT_BUS.unregister(GUI);
        if(oldTab!=null)CreativeInventoryTestAccessor.capsulearena$selectedTab(oldTab);
        action=new CompletableFuture<>();var future=action;var server=mc.getSingleplayerServer();UUID pilot=mc.player.getUUID();var ids=Set.copyOf(ownedEntities);
        server.execute(()->{try{var p=server.getPlayerList().getPlayer(pilot);p.stopRiding();
            for(int id:ids){var e=p.serverLevel().getEntity(id);if(e instanceof UnitEntity g&&g.getPersistentData().hasUUID("ArenaWorldAssembler")
                    &&g.getPersistentData().getUUID("ArenaWorldAssembler").equals(pilot))g.discard();}
            if(oldInventory!=null){for(int i=0;i<oldInventory.size();i++)p.getInventory().setItem(i,oldInventory.get(i));p.getInventory().selected=oldSelected;
                p.inventoryMenu.broadcastChanges();p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(oldSelected));}
            if(oldMode!=null)p.setGameMode(oldMode);if(oldPosition!=null)p.connection.teleport(oldPosition.x,oldPosition.y,oldPosition.z,oldYaw,oldPitch);
            future.complete(null);
        }catch(Throwable e){future.completeExceptionally(e);}});next(7);
    }
    public static void cleanup(){NeoForge.EVENT_BUS.unregister(GUI);}
    private static Integer finish(){
        done=true;cleanup();try{var result=new JsonObject();result.addProperty("scenario",SCENARIO);result.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            result.addProperty("capturedAtUtc",Instant.now().toString());result.addProperty("passed",failures==0);result.addProperty("error",error);
            result.addProperty("cleanupPassed",restored);result.addProperty("originalParity",false);result.addProperty("connectedMultiplayer",false);
            result.addProperty("creativeSearchUnitCount",searchCount);result.addProperty("normalPlacementDriveCases",index);result.add("phases",new GsonBuilder().create().toJsonTree(PHASES));
            result.add("worldFrames",new GsonBuilder().create().toJsonTree(FRAMES));
            result.addProperty("scope","actual creative Screen/SearchTree all1111 IDs; normal inventory/use-on C2S and rider/world render/W for three units; not all1111-client-placement/combat/original parity");
            var path=directory.resolve("receipt.json");Files.writeString(path,new GsonBuilder().setPrettyPrinting().create().toJson(result)+"\n");artifact(path,"creative-search-placement-trace");
            CapsuleArena.LOGGER.info("[Arena creative placement] passed={} searchUnits={} placedDriven={} error={}",failures==0,searchCount,index,error);
        }catch(Exception e){failures++;CapsuleArena.LOGGER.error("creative placement receipt",e);}return failures;
    }
    private static void capture(String label)throws Exception{try(var image=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())){
        var path=directory.resolve(label+".png");image.writeToFile(path);artifact(path,"actual-creative-placement-framebuffer");}}
    private static void artifact(Path path,String kind)throws Exception{var row=new JsonObject();row.addProperty("kind",kind);row.addProperty("path",root().relativize(path).toString().replace('\\','/'));
        row.addProperty("sha256",HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(row);}
    private static void require(boolean value,String message){if(!value)throw new IllegalStateException(message);}
    private static void finite(JsonObject row,String key,float value){if(Float.isFinite(value))row.addProperty(key,value);else row.addProperty(key,Float.toString(value));}
}
