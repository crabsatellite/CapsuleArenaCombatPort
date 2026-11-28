package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.render.SourceModelPlaybackState;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.BareMetalMovementLoadoutPayload;
import org.lwjgl.glfw.GLFW;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/** Real key/packet natural unit 16013 special and two unit 10001 Ctrl actions. Capture
 * completed world/stage frames and consumed/next rates separately. Not server
 * release timing or whole original scene/slot/pixel parity. */
public final class ArenaModelPlayRateClientTest {
    public static final String SCENARIO = "runtime_render_model_playrate";
    private static final List<JsonObject> ARTIFACTS = new ArrayList<>(), FRAMES = new ArrayList<>(), COMMANDS = new ArrayList<>();
    private static int stage, ticks, generation, ownerId = -1, failures, itemUse;
    private static boolean done, drawn, specialSeen;
    private static String phase = "", renderFailure = "";
    private static Path output;
    private ArenaModelPlayRateClientTest() { }
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static void resetForBatch() {
        cleanup();stage = ticks = generation = failures = itemUse = 0;ownerId = -1;
        done = drawn = specialSeen = false;phase = renderFailure = "";
        ARTIFACTS.clear();FRAMES.clear();COMMANDS.clear();
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/model-playrate-") + UUID.randomUUID() + ".json");
    }
    public static void cleanup() {
        ArenaRuntimeTests.releasePrimaryAttack();
        if (Minecraft.getInstance().player != null)
            ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(), GLFW.GLFW_RELEASE);
    }
    private static UnitEntity owner() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity unit
                && unit.getTestFixtureGeneration() == generation ? unit : null;
    }
    private static void begin(int value, String name) { stage = value;ticks = 0;phase = name; }
    private static boolean ready(UnitEntity unit, String form) {
        return form.equals(unit.getUnitId()) && unit.hasAppliedUnitDefinition()
                && unit.getSyncedAttackFsmState() == AttackState.IDLE
                && form.equals(UnitMeshRenderer.lastResolvedBodyUnit(unit.getId()))
                && UnitMeshRenderer.modelPlaybackSnapshot(unit, form) != null
                && UnitMeshRenderer.modelAppearanceSnapshot(unit, -1).stream().anyMatch(b -> b.form().equals(form) && b.initialized());
    }
    private static long count() { return FRAMES.stream().filter(r -> phase.equals(r.get("phase").getAsString())).count(); }
    private static boolean observed(String action, int frame, float rate) {
        return COMMANDS.stream().anyMatch(r -> phase.equals(r.get("phase").getAsString())
                && action.equals(r.get("action").getAsString()) && frame == r.get("sourceFrame").getAsInt()
                && rate == r.get("rate").getAsFloat());
    }
    private static void itemInput() {
        ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(), GLFW.GLFW_PRESS);
    }
    public static Integer tick() {
        if (done) return failures;
        try {
            if (!renderFailure.isEmpty()) throw new IllegalStateException(renderFailure);
            if (++ticks > 700) throw new IllegalStateException("PLAYRATE timeout stage=" + stage + " phase=" + phase);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload("16013", "special_melee");generation = request.generation();
                PacketDistributor.sendToServer(request);begin(1, "");return null;
            }
            var unit = owner();if (unit == null) return null;ownerId = unit.getId();
            if (stage == 1) {
                if (!ready(unit, "16013") || unit.getSourceSp() != 30000) return null;
                ArenaKeyboardFixture.tapSlot(3);begin(2, "");return null;
            }
            if (stage == 2) {
                if (unit.getWeaponSlot() != 3 || unit.getSyncedAttackFsmState() != AttackState.IDLE) return null;
                begin(3, "natural-unit16013-special");ArenaRuntimeTests.pressPrimaryAttack(1);return null;
            }
            if (stage == 3) {
                specialSeen |= dev.capsulearena.combat.AttackFSM.isSpecialState(unit.getSyncedAttackFsmState());
                if (!specialSeen || unit.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 50) return null;
                require(count() >= 20 && observed("atk0_stay02", 0, .7f) && observed("atk0_stay02", 3, 1),
                        "natural special missed original .7 -> 1 PLAYRATE");
                var request = new BareMetalCombatFixturePayload("10001", "named_missile_miss");generation = request.generation();
                PacketDistributor.sendToServer(request);begin(4, "");return null;
            }
            if (stage == 4) {
                if (!ready(unit, "10001")) return null;
                PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("item:51024:2"));begin(5, "");return null;
            }
            if (stage == 5) {
                if (unit.getSourceCombatItemId() != 51024 || unit.getSourceCombatItemRemain() != 2
                        || unit.isSourceCombatItemActionActive() || ticks < 8) return null;
                itemUse = 1;begin(6, "natural-item-1");itemInput();return null;
            }
            if (stage == 6) {
                if (ticks >= 3) ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(), GLFW.GLFW_RELEASE);
                if (unit.getSourceCombatItemUseSequence() != itemUse || unit.isSourceCombatItemActionActive() || ticks < 10) return null;
                require(count() >= 3 && observed("item_throw", 1, 1.6f) && observed("item_throw", 21, 1),
                        "natural item " + itemUse + " missed original frame 1/21 PLAYRATE");
                if (itemUse++ == 1) { begin(6, "natural-item-2");itemInput();return null; }
                save(true, "");cleanup();done = true;return 0;
            }
        } catch (Throwable error) { failures++;save(false, error.toString());cleanup();done = true;return failures; }
        return null;
    }
    private static boolean active() {
        return !done && ownerId >= 0 && !phase.isBlank() && SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""));
    }
    public static void observeSourceRate(UnitEntity entity, String form, String action, int sourceFrame, float rate,
            SourceModelPlaybackState.Snapshot before, SourceModelPlaybackState.Snapshot after) {
        if (!active() || entity.getId() != ownerId) return;
        var gson = new GsonBuilder().create();var row = new JsonObject();
        row.addProperty("phase", phase);row.addProperty("owner", ownerId);row.addProperty("form", form);
        row.addProperty("action", action);row.addProperty("sourceFrame", sourceFrame);row.addProperty("rate", rate);
        row.add("before", gson.toJsonTree(before));row.add("after", gson.toJsonTree(after));COMMANDS.add(row);
    }
    public static void beforeWorldFrame() { if (active()) drawn = false; }
    public static void observeDraw(UnitEntity entity) { if (active() && entity.getId() == ownerId) drawn = true; }
    public static void afterWorldFrame(net.minecraft.client.Camera camera, org.joml.Matrix4f view, org.joml.Matrix4f projection) {
        if (!active() || !drawn) return;
        var unit = owner();if (unit == null) return;
        try (var image = net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            var dir = output.getParent().resolve(output.getFileName().toString().replace(".json", ""));Files.createDirectories(dir);
            var file = dir.resolve(String.format(Locale.ROOT, "frame-%04d.png", FRAMES.size()));image.writeToFile(file);
            var gson = new GsonBuilder().create();var row = new JsonObject();
            row.addProperty("frame", FRAMES.size());row.addProperty("phase", phase);row.addProperty("owner", ownerId);
            row.addProperty("unit", unit.getUnitId());row.addProperty("actualBody", UnitMeshRenderer.lastResolvedBodyUnit(ownerId));
            var dispatch = UnitMeshRenderer.lastObsDispatch(unit);row.addProperty("action", dispatch == null ? "" : dispatch.action());
            row.add("playback", gson.toJsonTree(UnitMeshRenderer.modelPlaybackSnapshot(unit, unit.getUnitId())));
            row.add("advance", gson.toJsonTree(UnitMeshRenderer.lastPlaybackAdvance(unit)));
            row.addProperty("itemSequence", unit.getSourceCombatItemUseSequence());
            row.add("camera", gson.toJsonTree(camera.getPosition()));row.add("view", gson.toJsonTree(view.get(new float[16])));
            row.add("projection", gson.toJsonTree(projection.get(new float[16])));
            row.addProperty("framebuffer", root().relativize(file).toString().replace('\\', '/'));FRAMES.add(row);
            artifact(file, "actual-model-playrate-world-frame");
        } catch (Exception error) { renderFailure = "PLAYRATE completed-world framebuffer: " + error; }
    }
    private static void save(boolean passed, String error) {
        try {
            var gson = new GsonBuilder().setPrettyPrinting().create();var row = new JsonObject();
            row.addProperty("scenario", SCENARIO);row.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            row.addProperty("capturedAtUtc", Instant.now().toString());row.addProperty("passed", passed);row.addProperty("error", error);
            row.addProperty("renderFailure", renderFailure);row.add("commands", gson.toJsonTree(COMMANDS));row.add("worldFrames", gson.toJsonTree(FRAMES));
            row.addProperty("scope", "natural real-input special/two Ctrl actions; actual consumed/next rate and completed-world renderer; native slots, server completion, rush and original scene/pixels remain separate");
            Files.createDirectories(output.getParent());Files.writeString(output, gson.toJson(row) + "\n");artifact(output, "actual-model-playrate-trace");
        } catch (Exception writing) { throw new IllegalStateException("PLAYRATE evidence persistence", writing); }
    }
    private static void artifact(Path path, String kind) throws Exception {
        var row = new JsonObject();row.addProperty("kind", kind);row.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
        row.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(row);
    }
    private static void require(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
    private static Path root() { return Path.of(System.getProperty("capsulearena.tests.projectRoot", ".")).toAbsolutePath(); }
}
