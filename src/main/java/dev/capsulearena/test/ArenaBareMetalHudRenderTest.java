package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.ArenaBattleHudLayout;
import dev.capsulearena.client.hud.ArenaWeaponCursorRenderer;
import dev.capsulearena.client.hud.ArenaBattleHudRenderer;
import dev.capsulearena.network.BareMetalTestControlPayload;
import dev.capsulearena.network.BareMetalMovementLoadoutPayload;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;

/**
 * Brackets the production GUI renderer with two reads of the actual main
 * framebuffer. The before/after pair proves that the source HUD atlases reach
 * the real client render target; it is deliberately not an original-client
 * pixel-parity oracle.
 */
public final class ArenaBareMetalHudRenderTest {
    public static final String SCENARIO = "runtime_render_battle_hud";
    public static final String SKILLS_SCENARIO = "runtime_render_skill_hud";
    public static final String SKILL_PROGRESS_SCENARIO="runtime_render_skill_progress";
    // Explicit UI SP/HP fixtures, not natural combat gains.
    private static final int[][] PROGRESS_CASES={
        {0,100,-1},{1234,100,-1},{5001,100,0},{5001,100,1},{5001,100,2},
        {9999,100,2},{10000,100,2},{15001,100,0},{19999,100,0},{20000,100,0},
        {25001,100,1},{29999,100,1},{30000,100,1},{30000,25,1},{0,100,1}};

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final List<Region> REQUIRED_REGIONS = List.of(
            new Region("player-info", 0, 0, 340, 145,
                    ArenaBattleHudLayout.Anchor.TOP_LEFT, 64),
            new Region("radar-minimap", 690, 0, 334, 310,
                    ArenaBattleHudLayout.Anchor.TOP_RIGHT, 64),
            new Region("sundry-boost", 285, 596, 395, 36,
                    ArenaBattleHudLayout.Anchor.BOOST_GAUGE, 16),
            new Region("weapon-strip", 150, 660, 590, 120,
                    ArenaBattleHudLayout.Anchor.WEAPON_STRIP, 64));

    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static volatile boolean captureRequested;
    private static volatile boolean captureInProgress;
    private static volatile CaptureResult captureResult;
    private static NativeImage beforeImage;
    private static NativeImage beforeSkillsImage, afterSkillsImage;
    private static int skillCase;
    private static final int[][] VIEWPORT_CASES = {
            {1280, 720, 2}, {1280, 960, 3}, {1600, 720, 3}
    };
    private static final List<CaptureResult> captures = new ArrayList<>();
    private static final List<CaptureResult> weaponCaptures = new ArrayList<>();
    private static final List<CaptureResult> affinityCaptures = new ArrayList<>();
    private static final List<List<Integer>> AFFINITY_LOADOUTS = List.of(
            List.of(30468), List.of(30484), List.of(30500), List.of(30299, 30500),
            List.of(30449), List.of(30500, 30468), List.of());
    private static final int[] AFFINITY_RAW_TYPES = {2, 3, 4, 1, 6, 4, 0};
    private static int affinityCaseIndex = -1;
    private static int affinityEntityId = -1;
    private static int selectedSlotCase;
    private static int viewportIndex = -1;
    private static int originalWidth, originalHeight, originalGuiScale;
    private static boolean originalFullscreen, displaySaved, displayRestored;

    private ArenaBareMetalHudRenderTest() {}

    public static boolean handles(String scenario) {
        return SCENARIO.equals(scenario) || SKILLS_SCENARIO.equals(scenario)||SKILL_PROGRESS_SCENARIO.equals(scenario);
    }
    private static boolean skillsOnly() {
        return SKILLS_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""))||progressOnly();
    }
    private static boolean progressOnly(){return SKILL_PROGRESS_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));}
    private static void requestProgressCase(){
        var row=PROGRESS_CASES[skillCase];var mc=Minecraft.getInstance();viewportIndex=row[2];
        if(viewportIndex>=0){var v=VIEWPORT_CASES[viewportIndex];mc.options.guiScale().set(v[2]);mc.getWindow().setWindowed(v[0],v[1]);mc.resizeDisplay();}
        requestSkills(75001,row[1],row[0]);advance(Stage.WAIT_SKILLS);
    }
    public static void resetForBatch() {
        stage=Stage.PREPARE;stageTicks=failures=skillCase=selectedSlotCase=0;
        captureRequested=captureInProgress=displaySaved=displayRestored=false;
        captureResult=null;viewportIndex=affinityCaseIndex=-1;affinityEntityId=-1;
        captures.clear();weaponCaptures.clear();affinityCaptures.clear();
        if(beforeImage!=null)beforeImage.close();beforeImage=null;
        closeSkillImages();
    }
    private static void closeSkillImages() {
        if(beforeSkillsImage!=null)beforeSkillsImage.close();beforeSkillsImage=null;
        if(afterSkillsImage!=null)afterSkillsImage.close();afterSkillsImage=null;
    }
    public static List<JsonObject> artifacts() {
        var result=new ArrayList<JsonObject>();
        Path root=Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP,".")).toAbsolutePath().normalize();
        try {
            for(var capture:captures) {
                Path path=root.resolve(capture.evidencePath());
                var raw=com.google.gson.JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                for(String key:List.of("before","after","diff","skillsBefore","skillsAfter")) {
                    if(raw.has(key+"Path")) {
                        var item=new JsonObject();item.addProperty("path",raw.get(key+"Path").getAsString());
                        item.addProperty("sha256",raw.get(key+"Sha256").getAsString());result.add(item);
                    }
                }
                var item=new JsonObject();item.addProperty("path",capture.evidencePath());
                item.addProperty("sha256",sha256(path));result.add(item);
            }
        }catch(IOException error){throw new IllegalStateException("HUD artifact binding failed",error);}
        return List.copyOf(result);
    }

    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        if (++stageTicks > 240) {
            fail("stage timed out: " + stage);
            return finish();
        }
        return switch (stage) {
            case PREPARE -> {
                originalWidth = minecraft.getWindow().getScreenWidth();
                originalHeight = minecraft.getWindow().getScreenHeight();
                originalFullscreen = minecraft.getWindow().isFullscreen();
                originalGuiScale = minecraft.options.guiScale().get();
                displaySaved = true;
                PacketDistributor.sendToServer(new BareMetalTestControlPayload("10001"));
                KeyMapping.click(minecraft.options.keyHotbarSlots[0].getKey());
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> {
                UnitEntity entity = currentMachine();
                if (entity != null && "10001".equals(entity.getUnitId())
                        && entity.hasAppliedUnitDefinition()
                        && minecraft.screen == null && minecraft.getOverlay() == null) {
                    if(skillsOnly()) {
                        if(progressOnly())requestProgressCase();else{requestSkills(75001,100,0);advance(Stage.WAIT_SKILLS);}
                    }else advance(Stage.WARMUP);
                }
                yield null;
            }
            case WARMUP -> {
                if (stageTicks == 1 && currentMachine() != null) {
                    // Keep the source full-boost frame inside its authenticated
                    // one-second hold for each deterministic viewport capture.
                    ArenaBattleHudRenderer.resetTestAnimationState(currentMachine());
                }
                int sizeIndex = Math.min(viewportIndex, VIEWPORT_CASES.length - 1);
                boolean expectedSize = viewportIndex < 0
                        || (minecraft.getWindow().getWidth() == VIEWPORT_CASES[sizeIndex][0]
                        && minecraft.getWindow().getHeight() == VIEWPORT_CASES[sizeIndex][1]);
                // Capture the real special-entry ring while it is still large
                // enough to intersect the weapon buttons. Waiting eight ticks
                // can miss the regression and make a wrong layer order pass.
                var cursor = ArenaWeaponCursorRenderer.lastDraw();
                boolean entryRingReady = selectedSlotCase != 3
                        || (cursor != null && cursor.specialPhase() == 2
                        && cursor.sprites().size() >= 3
                        && cursor.sprites().get(1).alpha() > 0
                        && cursor.sprites().get(1).scale() >= 1.64f);
                if (stageTicks >= (selectedSlotCase == 3 ? 1 : 8)
                        && entryRingReady && expectedSize && currentMachine() != null
                        && currentMachine().getWeaponSlot() == selectedSlotCase
                        && minecraft.player.getInventory().selected == selectedSlotCase) {
                    captureRequested = true;
                    advance(Stage.WAIT_CAPTURE);
                }
                yield null;
            }
            case WAIT_CAPTURE -> {
                CaptureResult result = captureResult;
                if (result == null) yield null;
                if (!result.passed()) fail(result.failure());
                if(skillsOnly()) {
                    captures.add(result);captureResult=null;
                    if(progressOnly()){
                        if(++skillCase<PROGRESS_CASES.length&&failures==0)requestProgressCase();
                        else{requestSkills(0,100,0);restoreDisplay();advance(Stage.RESTORE);}
                        yield null;
                    }
                    viewportIndex++;
                    if(failures==0 && skillCase==0 && viewportIndex<VIEWPORT_CASES.length) {
                        int[] next=VIEWPORT_CASES[viewportIndex];
                        minecraft.options.guiScale().set(next[2]);
                        minecraft.getWindow().setWindowed(next[0],next[1]);
                        minecraft.resizeDisplay();advance(Stage.WARMUP);
                    }else if(failures==0 && skillCase==0) {
                        skillCase=1;requestSkills(75001,25,30000);advance(Stage.WAIT_SKILLS);
                    }else {
                        requestSkills(0,100,0);restoreDisplay();advance(Stage.RESTORE);
                    }
                    yield null;
                }
                if (affinityCaseIndex >= 0) {
                    affinityCaptures.add(result);
                    affinityCaseIndex++;
                    captureResult = null;
                    if (failures == 0 && affinityCaseIndex < AFFINITY_LOADOUTS.size()) {
                        requestAffinity();
                        advance(Stage.WAIT_AFFINITY);
                    } else {
                        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload(""));
                        restoreDisplay();
                        advance(Stage.RESTORE);
                    }
                    yield null;
                }
                if (selectedSlotCase == 0) {
                    captures.add(result);
                    viewportIndex++;
                }
                if (viewportIndex < VIEWPORT_CASES.length && failures == 0) {
                    int[] next = VIEWPORT_CASES[viewportIndex];
                    minecraft.options.guiScale().set(next[2]);
                    minecraft.getWindow().setWindowed(next[0], next[1]);
                    minecraft.resizeDisplay();
                    captureResult = null;
                    advance(Stage.WARMUP);
                } else if (failures == 0 && selectedSlotCase < 3) {
                    weaponCaptures.add(result);
                    selectedSlotCase++;
                    KeyMapping.click(minecraft.options.keyHotbarSlots[selectedSlotCase].getKey());
                    captureResult = null;
                    advance(Stage.WARMUP);
                } else {
                    if (failures == 0) weaponCaptures.add(result);
                    KeyMapping.click(minecraft.options.keyHotbarSlots[0].getKey());
                    if (failures == 0) {
                        selectedSlotCase = 0;
                        affinityCaseIndex = 0;
                        affinityEntityId = currentMachine().getId();
                        captureResult = null;
                        requestAffinity();
                        advance(Stage.WAIT_AFFINITY);
                    } else {
                        restoreDisplay();
                        advance(Stage.RESTORE);
                    }
                }
                yield null;
            }
            case WAIT_AFFINITY -> {
                UnitEntity entity = currentMachine();
                if (entity != null && entity.getId() != affinityEntityId) {
                    fail("CS icon test must reuse the same live entity");
                    yield finish();
                }
                if (stageTicks >= 8 && entity != null && entity.getWeaponSlot() == 0
                        && minecraft.player.getInventory().selected == 0
                        && entity.getSourceCustomMovementSkillIds().equals(AFFINITY_LOADOUTS.get(affinityCaseIndex))
                        && entity.getSourceAffinityTypeRaw() == AFFINITY_RAW_TYPES[affinityCaseIndex]) {
                    captureRequested = true;
                    advance(Stage.WAIT_CAPTURE);
                }
                yield null;
            }
            case WAIT_SKILLS -> {
                var entity=currentMachine();
                int sp=progressOnly()?PROGRESS_CASES[skillCase][0]:skillCase==0?0:30000;
                float percent=progressOnly()?PROGRESS_CASES[skillCase][1]:skillCase==0?100:25;
                if(stageTicks>=4 && entity!=null && entity.getSourceEquipmentSkillId()==75001
                        && entity.getSourceSp()==sp
                        && Math.abs(entity.getHealth()/entity.getMaxHealth()*100-percent)<0.01f) {
                    advance(Stage.WARMUP);
                }
                yield null;
            }
            case RESTORE -> {
                if (stageTicks >= 4
                        && minecraft.getWindow().getScreenWidth() == originalWidth
                        && minecraft.getWindow().getScreenHeight() == originalHeight
                        && minecraft.getWindow().isFullscreen() == originalFullscreen
                        && minecraft.options.guiScale().get() == originalGuiScale
                        && minecraft.player.getInventory().selected == 0
                        && currentMachine() != null && currentMachine().getWeaponSlot() == 0
                        && currentMachine().getSourceCustomMovementSkillIds().isEmpty()) {
                    if(skillsOnly() && (currentMachine().getSourceEquipmentSkillId()!=0
                            || currentMachine().getSourceSp()!=0
                            || currentMachine().getHealth()!=currentMachine().getMaxHealth()))yield null;
                    displayRestored = true;
                    advance(Stage.COMPLETE);
                }
                yield null;
            }
            case COMPLETE -> finish();
        };
    }

    /** Called immediately before the production original HUD renderer. */
    public static void beforeHudRender(GuiGraphics graphics, UnitEntity entity) {
        if (!isActive() || !captureRequested || captureInProgress
                || beforeImage != null || !"10001".equals(entity.getUnitId())) return;
        captureInProgress = true;
        graphics.flush();
        beforeImage = Screenshot.takeScreenshot(
                Minecraft.getInstance().getMainRenderTarget());
    }

    /** Independent GPU baseline after the frames but before source skill crops. */
    public static void beforeSkillRender(GuiGraphics graphics) {
        if(!isActive() || !captureInProgress || beforeImage==null)return;
        graphics.flush();beforeSkillsImage=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }
    public static void afterSkillRender(GuiGraphics graphics) {
        if(!isActive() || !captureInProgress || beforeSkillsImage==null)return;
        graphics.flush();afterSkillsImage=Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }

    /** Called immediately after the production original HUD renderer. */
    public static void afterHudRender(GuiGraphics graphics, UnitEntity entity) {
        if (!isActive() || beforeImage == null || !captureInProgress
                || !"10001".equals(entity.getUnitId())) return;
        graphics.flush();
        NativeImage before = beforeImage;
        beforeImage = null;
        try (before; NativeImage after = Screenshot.takeScreenshot(
                Minecraft.getInstance().getMainRenderTarget())) {
            captureResult = analyzeAndPersist(graphics, before, after);
        } catch (Throwable t) {
            captureResult = new CaptureResult(false,
                    "framebuffer capture failed: " + t.getClass().getSimpleName()
                            + ": " + t.getMessage(), "", 0, List.of());
        } finally {
            closeSkillImages();
            captureRequested = false;
            captureInProgress = false;
        }
    }

    private static CaptureResult analyzeAndPersist(
            GuiGraphics graphics, NativeImage before, NativeImage after)
            throws IOException {
        if (before.getWidth() != after.getWidth()
                || before.getHeight() != after.getHeight()) {
            return new CaptureResult(false, "framebuffer dimensions changed inside one GUI event",
                    "", 0, List.of());
        }
        int width = after.getWidth();
        int height = after.getHeight();
        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        ArenaBattleHudLayout.Viewport viewport = ArenaBattleHudLayout.fit(
                (float) (width / guiScale), (float) (height / guiScale), selectedSlotCase);
        double framebufferScaleX = guiScale;
        double framebufferScaleY = guiScale;
        int totalChanged = 0;
        try (NativeImage diff = new NativeImage(width, height, true)) {
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    boolean changed = before.getPixelRGBA(x, y) != after.getPixelRGBA(x, y);
                    diff.setPixelRGBA(x, y, changed ? 0xFFFFFFFF : 0xFF000000);
                    if (changed) totalChanged++;
                }
            }

            // Full HUD cases retain every family gate. The later live-CS cases
            // change only the icon; an idle boost gauge may legitimately fade.
            List<RegionResult> regions = REQUIRED_REGIONS.stream()
                    .filter(region -> (!skillsOnly() && affinityCaseIndex < 0) || region.id().equals("player-info"))
                    .map(region -> inspectRegion(region, viewport,
                            framebufferScaleX, framebufferScaleY,
                            width, height, before, after))
                    .toList();
            String failure = regions.stream()
                    .filter(result -> result.changedPixels() < result.minimumChangedPixels()
                            && !(result.id().equals("sundry-boost")
                            && ArenaBattleHudRenderer.lastSundryBoostFrameDrawn()))
                    .map(result -> result.id() + " changed only "
                            + result.changedPixels() + "/" + result.sampledPixels()
                            + " pixels; minimum=" + result.minimumChangedPixels())
                    .findFirst().orElse("");
            if (totalChanged < 256 && failure.isBlank()) {
                failure = "source HUD changed only " + totalChanged
                        + " pixels in the actual framebuffer";
            }

            Path root = Path.of(System.getProperty(
                    ArenaScenarioTests.PROJECT_ROOT_PROP, "."))
                    .toAbsolutePath().normalize();
            Path outputDir = root.resolve(("run/"+ContentIdentity.researchPrefix()+"tests"));
            Files.createDirectories(outputDir);
            String stem = "battle-hud-framebuffer-" + UUID.randomUUID();
            Path beforePath = outputDir.resolve(stem + "-before.png");
            Path afterPath = outputDir.resolve(stem + "-after.png");
            Path diffPath = outputDir.resolve(stem + "-diff.png");
            Path resultPath = outputDir.resolve(stem + ".json");
            before.writeToFile(beforePath);
            after.writeToFile(afterPath);
            diff.writeToFile(diffPath);

            JsonObject json = new JsonObject();
            json.addProperty("schemaVersion", 1);
            json.addProperty("scenario", System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,""));
            json.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            json.addProperty("skillCase",skillCase);
            json.addProperty("health",currentMachine().getHealth());
            json.addProperty("maximumHealth",currentMachine().getMaxHealth());
            json.addProperty("equipmentSkillId",currentMachine().getSourceEquipmentSkillId());
            json.add("sourceUnitSkillRefs",GSON.toJsonTree(currentMachine().getUnitDefinition().getSourceSkillRefs()));
            json.add("renderedSkillIcons",GSON.toJsonTree(ArenaBattleHudRenderer.lastSkillIconDraws()));
            json.add("renderedSkillProgress",GSON.toJsonTree(ArenaBattleHudRenderer.lastSkillProgressDraws()));
            if(skillsOnly() && (beforeSkillsImage==null || afterSkillsImage==null
                    || ArenaBattleHudRenderer.lastSkillIconDraws().size()!=4)) {
                failure="missing actual four-icon skill draw/baseline";
            }
            if(beforeSkillsImage!=null && afterSkillsImage!=null) {
                Path skillsBeforePath=outputDir.resolve(stem+"-skills-before.png");
                Path skillsAfterPath=outputDir.resolve(stem+"-skills-after.png");
                beforeSkillsImage.writeToFile(skillsBeforePath);afterSkillsImage.writeToFile(skillsAfterPath);
                json.addProperty("skillsBeforePath",relative(root,skillsBeforePath));
                json.addProperty("skillsBeforeSha256",sha256(skillsBeforePath));
                json.addProperty("skillsAfterPath",relative(root,skillsAfterPath));
                json.addProperty("skillsAfterSha256",sha256(skillsAfterPath));
            }
            json.addProperty("capturedAtUtc", Instant.now().toString());
            json.addProperty("unitId", "10001");
            json.addProperty("entityId", currentMachine().getId());
            json.addProperty("nominalUnitRole", currentMachine().getUnitType().getId());
            json.addProperty("sourceAffinityTypeRaw", currentMachine().getSourceAffinityTypeRaw());
            json.add("sourceCustomSkillIds", GSON.toJsonTree(currentMachine().getSourceCustomMovementSkillIds()));
            json.addProperty("affinityCaseIndex", affinityCaseIndex);
            json.addProperty("captureScope", progressOnly()?"native-skill-inactive-suffix-UI-fixture-not-natural-SP":skillsOnly()?"native-skill-icons-hp-sp-admission"
                    :affinityCaseIndex < 0?"full-hud-families":"live-first-cs-icon");
            var typeIconDraw = ArenaBattleHudRenderer.lastTypeIconDraw();
            if (typeIconDraw == null || typeIconDraw.entityId() != currentMachine().getId()
                    || typeIconDraw.sourceAffinityTypeRaw() != currentMachine().getSourceAffinityTypeRaw()) {
                failure = "type icon draw must consume this live synchronized entity";
            }
            json.add("renderedTypeIcon", GSON.toJsonTree(typeIconDraw));
            json.addProperty("selectedWeaponSlot", currentMachine().getWeaponSlot());
            var cursor = ArenaWeaponCursorRenderer.lastDraw();
            if (cursor == null || cursor.sprites().isEmpty()) {
                failure = "selected source weapon produced no central cursor draw";
            }
            json.addProperty("cursorWeaponId", ArenaWeaponCursorRenderer.lastWeaponId());
            json.addProperty("cursorAcquired", ArenaWeaponCursorRenderer.lastAcquired());
            json.add("weaponCursor", GSON.toJsonTree(cursor));
            json.addProperty("physicalHotbarSlot", Minecraft.getInstance()
                    .player.getInventory().selected);
            json.addProperty("specialPoints", currentMachine().getSourceSp());
            JsonArray weaponStates = new JsonArray();
            for (int slot = 0; slot < 4; slot++) {
                JsonObject weapon = new JsonObject();
                weapon.addProperty("enabled", currentMachine().isSyncedWeaponHudSlotEnabled(slot));
                weapon.addProperty("ammo", currentMachine().getSyncedWeaponHudAmmoCurrent(slot));
                weapon.addProperty("maxAmmo", currentMachine().getSyncedWeaponHudAmmoMax(slot));
                weaponStates.add(weapon);
            }
            json.add("weaponStates", weaponStates);
            json.addProperty("guiWidth", graphics.guiWidth());
            json.addProperty("guiHeight", graphics.guiHeight());
            json.addProperty("framebufferGuiScale", guiScale);
            json.addProperty("renderGuiWidth", width / guiScale);
            json.addProperty("renderGuiHeight", height / guiScale);
            json.addProperty("framebufferWidth", width);
            json.addProperty("framebufferHeight", height);
            json.addProperty("guiScaleSetting", Minecraft.getInstance().options.guiScale().get());
            json.addProperty("sourceViewportScale", viewport.scale());
            json.addProperty("sourceViewportOffsetX", viewport.offsetX());
            json.addProperty("sourceViewportOffsetY", viewport.offsetY());
            json.addProperty("weaponAnchorOffsetX", viewport.anchorOffsetX(
                    ArenaBattleHudLayout.Anchor.WEAPON_STRIP));
            json.addProperty("weaponAnchorOffsetY", viewport.anchorOffsetY(
                    ArenaBattleHudLayout.Anchor.WEAPON_STRIP));
            json.addProperty("presentationAdapter", "component-centered-selected-weapon-hud-v2");
            json.addProperty("changedPixels", totalChanged);
            json.addProperty("beforePath", relative(root, beforePath));
            json.addProperty("beforeSha256", sha256(beforePath));
            json.addProperty("afterPath", relative(root, afterPath));
            json.addProperty("afterSha256", sha256(afterPath));
            json.addProperty("diffPath", relative(root, diffPath));
            json.addProperty("diffSha256", sha256(diffPath));
            JsonArray regionJson = new JsonArray();
            for (RegionResult region : regions) {
                JsonObject item = new JsonObject();
                item.addProperty("id", region.id());
                item.addProperty("framebufferX", region.framebufferX());
                item.addProperty("framebufferY", region.framebufferY());
                item.addProperty("framebufferWidth", region.framebufferWidth());
                item.addProperty("framebufferHeight", region.framebufferHeight());
                item.addProperty("sampledPixels", region.sampledPixels());
                item.addProperty("changedPixels", region.changedPixels());
                item.addProperty("minimumChangedPixels", region.minimumChangedPixels());
                item.addProperty("staticSourceFrameDrawn",
                        region.id().equals("sundry-boost")
                                && ArenaBattleHudRenderer.lastSundryBoostFrameDrawn());
                item.addProperty("passed",
                        region.changedPixels() >= region.minimumChangedPixels()
                                || (region.id().equals("sundry-boost")
                                && ArenaBattleHudRenderer.lastSundryBoostFrameDrawn()));
                regionJson.add(item);
            }
            json.add("regions", regionJson);
            json.addProperty("claimStatus",
                    "actual-client-framebuffer-source-hud-draw-verified-original-client-pixel-differential-open");
            json.addProperty("passed", failure.isBlank());
            json.addProperty("failure", failure);
            Files.writeString(resultPath, GSON.toJson(json) + System.lineSeparator(),
                    StandardCharsets.UTF_8);
            // Compact skill tests have their own immutable join; don't replace
            // the older full-HUD oracle with a narrower passing observation.
            if(!skillsOnly()) {
                Path currentPath=root.resolve((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"battle-hud-client-render.json"));
                Files.writeString(currentPath,GSON.toJson(json)+System.lineSeparator(),StandardCharsets.UTF_8);
            }
            return new CaptureResult(failure.isBlank(), failure,
                    relative(root, resultPath), totalChanged, regions);
        }
    }

    private static RegionResult inspectRegion(
            Region region, ArenaBattleHudLayout.Viewport viewport,
            double framebufferScaleX, double framebufferScaleY,
            int framebufferWidth, int framebufferHeight,
            NativeImage before, NativeImage after) {
        int x0 = clamp((int) Math.floor((viewport.anchorOffsetX(region.anchor())
                        + region.sourceX() * viewport.scale()) * framebufferScaleX),
                0, framebufferWidth);
        int y0 = clamp((int) Math.floor((viewport.anchorOffsetY(region.anchor())
                        + region.sourceY() * viewport.scale()) * framebufferScaleY),
                0, framebufferHeight);
        int x1 = clamp((int) Math.ceil((viewport.anchorOffsetX(region.anchor())
                        + (region.sourceX() + region.sourceWidth()) * viewport.scale())
                        * framebufferScaleX), 0, framebufferWidth);
        int y1 = clamp((int) Math.ceil((viewport.anchorOffsetY(region.anchor())
                        + (region.sourceY() + region.sourceHeight()) * viewport.scale())
                        * framebufferScaleY), 0, framebufferHeight);
        int changed = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                if (before.getPixelRGBA(x, y) != after.getPixelRGBA(x, y)) changed++;
            }
        }
        return new RegionResult(region.id(), x0, y0, x1 - x0, y1 - y0,
                (x1 - x0) * (y1 - y0), changed, region.minimumChangedPixels());
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static String relative(Path root, Path path) {
        return root.relativize(path.toAbsolutePath().normalize())
                .toString().replace('\\', '/');
    }

    private static String sha256(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var input = Files.newInputStream(path)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) >= 0) {
                    if (read > 0) digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static boolean isActive() {
        return handles(System.getProperty(
                ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null
                && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalHudRenderTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalHudRenderTest] {}", message);
    }

    private static Integer finish() {
        if (!displayRestored) {
            restoreDisplay();
            if (failures == 0) fail("display restoration fence did not complete");
        }
        if(skillsOnly()) {
            if(failures==0 && captures.size()!=(progressOnly()?PROGRESS_CASES.length:5))fail("source skill HUD capture matrix incomplete");
            if(failures==0)CapsuleArena.LOGGER.info("[Arena skill HUD] PASS captures={} restored=true evidence={}",
                    captures.size(),String.join(";",captures.stream().map(CaptureResult::evidencePath).toList()));
            return failures;
        }
        CaptureResult result = captures.isEmpty() ? null : captures.getFirst();
        if (failures == 0 && result != null) {
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHudRenderTest] PASS actual framebuffer changedPixels={} regions={} evidence={} scope=source-hud-render-not-original-client-pixel-parity",
                    result.changedPixels(), result.regions().size(), result.evidencePath());
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHudRenderTest] MATRIX PASS captures={} restored=true evidence={}",
                    captures.size(), String.join(";", captures.stream()
                            .map(CaptureResult::evidencePath).toList()));
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHudRenderTest] WEAPONS PASS captures={} physicalKeys=1,2,3,4 restored=true evidence={}",
                    weaponCaptures.size(), String.join(";", weaponCaptures.stream()
                            .map(CaptureResult::evidencePath).toList()));
            CapsuleArena.LOGGER.info(
                    "[ArenaBareMetalHudRenderTest] AFFINITY PASS captures={} sameEntity={} restored=true evidence={}",
                    affinityCaptures.size(), affinityEntityId, String.join(";", affinityCaptures.stream()
                            .map(CaptureResult::evidencePath).toList()));
        }
        return failures;
    }

    private static void restoreDisplay() {
        if (!displaySaved) return;
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.options.guiScale().set(originalGuiScale);
        minecraft.getWindow().setWindowed(originalWidth, originalHeight);
        if (originalFullscreen && !minecraft.getWindow().isFullscreen()) {
            minecraft.getWindow().toggleFullScreen();
        }
        minecraft.resizeDisplay();
    }

    private static void requestAffinity() {
        String serialized = String.join(",", AFFINITY_LOADOUTS.get(affinityCaseIndex).stream()
                .map(String::valueOf).toList());
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload(serialized));
    }
    private static void requestSkills(int equipment,float hp,int sp) {
        PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("hud-skills:"+equipment+":"+hp+":"+sp));
    }

    private enum Stage { PREPARE, WAIT_SOURCE, WARMUP, WAIT_CAPTURE, WAIT_AFFINITY, WAIT_SKILLS, RESTORE, COMPLETE }

    private record Region(String id, int sourceX, int sourceY,
                          int sourceWidth, int sourceHeight,
                          ArenaBattleHudLayout.Anchor anchor,
                          int minimumChangedPixels) {}

    private record RegionResult(String id, int framebufferX, int framebufferY,
                                int framebufferWidth, int framebufferHeight,
                                int sampledPixels, int changedPixels,
                                int minimumChangedPixels) {}

    private record CaptureResult(boolean passed, String failure,
                                 String evidencePath, int changedPixels,
                                 List<RegionResult> regions) {}
}
