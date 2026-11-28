package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.animation.ArenaAnimationManager;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceActionTiming;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Natural one-click and held RX-78 Vulcan: real input, UUID births, native
 * message/ammo, actual channels and completed world frames. Not mode7/8. */
public final class ArenaPrimaryBurstClientTest {
    public static final String SCENARIO = "runtime_render_primary_burst";
    private record Sample(long tick, AttackState state, int ammo, int births, int releaseTelemetry,
            int actionSequence, boolean messageDriven, int pointCount, SourceActionTiming.Plan plan) { }
    private static final List<JsonObject> ARTIFACTS = new ArrayList<>(), FRAMES = new ArrayList<>(), SAMPLES = new ArrayList<>(), PHASES = new ArrayList<>();
    private static final List<JsonObject> CHANNELS = new CopyOnWriteArrayList<>();
    private static final Set<UUID> BIRTHS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static int phaseIndex, stage, ticks, generation, ownerId = -1, failures, initialAmmo;
    private static boolean done, drawn, seen, heldReleased;
    private static String phase = "", renderFailure = "";
    private static CompletableFuture<Sample> pending;
    private static Path output;
    private static final Consumer<PlaySoundSourceEvent> AUDIO = event -> {
        if (!active() || !(event.getSound() instanceof SourceObsSoundInstance sound) || sound.sourceEvent() == null
                || sound.sourceEvent().entityId() != ownerId || !sound.sourceEvent().producer().equals("attack-obs")) return;
        var gson = new GsonBuilder().create();var row = new JsonObject();row.addProperty("phase", phase);
        row.add("sourceEvent", gson.toJsonTree(sound.sourceEvent()));row.add("start", gson.toJsonTree(sound.channelStartObservation()));
        row.addProperty("playing", sound.channelPlayingOnAudioThread());CHANNELS.add(row);
    };
    private ArenaPrimaryBurstClientTest() { }
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static void resetForBatch() {
        cleanup();phaseIndex = stage = ticks = generation = failures = initialAmmo = 0;ownerId = -1;
        done = drawn = seen = heldReleased = false;phase = renderFailure = "";pending = null;
        ARTIFACTS.clear();FRAMES.clear();SAMPLES.clear();PHASES.clear();CHANNELS.clear();BIRTHS.clear();
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/primary-burst-") + UUID.randomUUID() + ".json");NeoForge.EVENT_BUS.addListener(AUDIO);
    }
    public static void cleanup() { ArenaRuntimeTests.releasePrimaryAttack();NeoForge.EVENT_BUS.unregister(AUDIO); }
    private static void next(int value) { stage = value;ticks = 0; }
    private static UnitEntity owner() {
        var p = Minecraft.getInstance().player;
        return p != null && p.getVehicle() instanceof UnitEntity g && g.getTestFixtureGeneration() == generation ? g : null;
    }
    public static Integer tick() {
        if (done) return failures;
        try {
            if (!renderFailure.isEmpty()) throw new IllegalStateException(renderFailure);
            if (++ticks > 500) throw new IllegalStateException("primary burst timeout phase=" + phaseIndex + " stage=" + stage);
            if (stage == 0) {
                phase = "";pending = null;BIRTHS.clear();seen = heldReleased = false;
                var request = new BareMetalCombatFixturePayload("10001", "named_missile_miss");generation = request.generation();
                PacketDistributor.sendToServer(request);next(1);return null;
            }
            var g = owner();if (g == null) return null;ownerId = g.getId();
            if (stage == 1) {
                if (!g.hasAppliedUnitDefinition() || !"10001".equals(UnitMeshRenderer.lastResolvedBodyUnit(ownerId)) || ticks < 12) return null;
                var ani = g.getUnitDefinition().getCombatWeapon(2).getAnimations().get("range_fire");
                require(ArenaAnimationManager.getClip(ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), (ContentIdentity.root()+"/animations/") + ani + ".ani")) != null, "literal Vulcan clip warm-up");
                ArenaKeyboardFixture.tapSlot(2);next(2);return null;
            }
            var sample = poll(g);if (sample == null) return null;
            if (stage == 2) {
                if (g.getWeaponSlot() != 2 || sample.state() != AttackState.IDLE || ticks < 10) return null;
                initialAmmo = sample.ammo();phase = phaseIndex == 0 ? "single-click-five" : "held-native-actions";
                ArenaRuntimeTests.pressPrimaryAttack(phaseIndex == 0 ? 1 : 1000);next(3);return null;
            }
            var gson = new GsonBuilder().create();var row = new JsonObject();row.addProperty("phase", phase);row.addProperty("owner", ownerId);
            row.add("server", gson.toJsonTree(sample));SAMPLES.add(row);
            seen |= sample.messageDriven();
            if (phaseIndex == 1 && !heldReleased && sample.births() >= 10) { heldReleased = true;ArenaRuntimeTests.releasePrimaryAttack();next(4);return null; }
            if (!seen || sample.state() != AttackState.IDLE || ticks < 16 || sample.births() == 0 || phaseIndex == 1 && !heldReleased) return null;
            int expected = sample.births();
            require((phaseIndex == 0 ? expected == 5 : expected >= 10 && expected % 5 == 0), "source burst is not five points per completed action: " + expected);
            require(initialAmmo - sample.ammo() == expected && sample.releaseTelemetry() == expected, "native points/births/ammo diverged");
            var sounds = CHANNELS.stream().filter(c -> phase.equals(c.get("phase").getAsString())).toList();
            require(sounds.size() == expected && sounds.stream().allMatch(c -> c.get("playing").getAsBoolean()), "every actual point needs its independent original OBS channel");
            long frames = FRAMES.stream().filter(f -> phase.equals(f.get("phase").getAsString())).count();require(frames >= 6, "actual burst framebuffer window missing");
            var result = new JsonObject();result.addProperty("id", phase);result.addProperty("owner", ownerId);result.addProperty("initialAmmo", initialAmmo);
            result.addProperty("finalAmmo", sample.ammo());result.addProperty("actualBirths", expected);result.addProperty("actualFiringChannels", sounds.size());
            result.addProperty("worldFrames", frames);PHASES.add(result);
            if (++phaseIndex < 2) { next(0);return null; }
            save(true, "");cleanup();done = true;return 0;
        } catch (Throwable error) { failures++;save(false, error.toString());cleanup();done = true;return failures; }
    }
    private static Sample poll(UnitEntity g) {
        if (pending != null) { if (!pending.isDone()) return null;var result = pending.join();pending = null;return result; }
        pending = new CompletableFuture<>();var future = pending;UUID uuid = g.getUUID();
        var server = Minecraft.getInstance().getSingleplayerServer();server.execute(() -> {
            try {
                var owner = (UnitEntity) server.overworld().getEntity(uuid);var attack = owner.getAttackFSM();
                for (var p : server.overworld().getEntitiesOfClass(ArenaProjectileEntity.class, owner.getBoundingBox().inflate(180), p -> p.getOwner() == owner)) BIRTHS.add(p.getUUID());
                future.complete(new Sample(owner.level().getGameTime(), attack.getCurrentState(), attack.getWeaponSlot(2).getAmmoCurrent(),
                        BIRTHS.size(), owner.getWeaponSoundSequence(), owner.getCombatActionSequence(), attack.usesSourcePrimaryMessages(),
                        attack.getSourcePrimaryMessageCount(), attack.getActiveSourceActionTiming()));
            } catch (Throwable error) { future.completeExceptionally(error); }
        });return null;
    }
    private static boolean active() { return !done && !phase.isBlank() && ownerId >= 0 && SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "")); }
    public static void beforeWorldFrame() { if (active()) drawn = false; }
    public static void observeDraw(UnitEntity g) { if (active() && g.getId() == ownerId) drawn = true; }
    public static void afterWorldFrame(net.minecraft.client.Camera camera, org.joml.Matrix4f view, org.joml.Matrix4f projection) {
        if (!active() || !drawn) return;var g = owner();if (g == null) return;
        try (var image = net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            var dir = output.getParent().resolve(output.getFileName().toString().replace(".json", ""));Files.createDirectories(dir);
            var file = dir.resolve(String.format(Locale.ROOT, "frame-%04d.png", FRAMES.size()));image.writeToFile(file);
            var row = new JsonObject();var gson = new GsonBuilder().create();row.addProperty("phase", phase);row.addProperty("frame", FRAMES.size());row.addProperty("owner", ownerId);
            var dispatch = UnitMeshRenderer.lastObsDispatch(g);row.addProperty("action", dispatch == null ? "" : dispatch.action());
            row.addProperty("actualBody", UnitMeshRenderer.lastResolvedBodyUnit(ownerId));row.addProperty("sourceFrame", UnitMeshRenderer.lastRenderedAnimationFrame(ownerId));
            row.addProperty("sourceSequence", g.getCombatActionSequence());row.addProperty("releaseTelemetry", g.getWeaponSoundSequence());
            row.add("camera", gson.toJsonTree(camera.getPosition()));row.add("view", gson.toJsonTree(view.get(new float[16])));row.add("projection", gson.toJsonTree(projection.get(new float[16])));
            row.addProperty("framebuffer", root().relativize(file).toString().replace('\\', '/'));FRAMES.add(row);artifact(file, "actual-primary-burst-world-frame");
        } catch (Exception error) { renderFailure = "primary burst completed-world capture: " + error; }
    }
    private static void save(boolean passed, String error) {
        try {
            var gson = new GsonBuilder().setPrettyPrinting().create();var row = new JsonObject();row.addProperty("scenario", SCENARIO);
            row.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("capturedAtUtc", Instant.now().toString());
            row.addProperty("passed", passed);row.addProperty("error", error);row.addProperty("renderFailure", renderFailure);
            row.add("phases", gson.toJsonTree(PHASES));row.add("samples", gson.toJsonTree(SAMPLES));row.add("worldFrames", gson.toJsonTree(FRAMES));row.add("actualObsChannels", gson.toJsonTree(CHANNELS));
            row.addProperty("scope", "real click/held RX-78 primary messages, unique actual projectile births, message ammo and actual renderer/channels; mixed7/8 and original scene remain open");
            Files.createDirectories(output.getParent());Files.writeString(output, gson.toJson(row) + "\n");artifact(output, "natural-primary-burst-trace");
        } catch (Exception writing) { throw new IllegalStateException("primary burst evidence persistence", writing); }
    }
    private static void artifact(Path path, String kind) throws Exception {
        var row = new JsonObject();row.addProperty("kind", kind);row.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
        row.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(row);
    }
    private static void require(boolean value, String text) { if (!value) throw new IllegalStateException(text); }
    private static Path root() { return Path.of(System.getProperty("capsulearena.tests.projectRoot", ".")).toAbsolutePath(); }
}
