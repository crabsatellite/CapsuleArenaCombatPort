package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.client.audio.SourceCombatItemAudio;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.BareMetalMovementLoadoutPayload;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Actual Ctrl input -> C2S -> two item applications -> independent by-filename
 * source IDs/actual channels. Source full-count/zero-SP loadout is arranged,
 * never a direct apply/damage/sound action or original PCM/network parity. */
public final class ArenaCombatItemAudioClientTest {
    public static final String SCENARIO = "runtime_render_combat_item_audio";
    private record Sample(long tick, int uses, int sounds, int remain, int actionTicks, int sp, double x, double y, double z) { }
    private static int stage, ticks, generation, ownerId = -1, useIndex, failures;
    private static int beforeSound;
    private static boolean done, preReleaseSilenceObserved;
    private static long inputTick;
    private static CompletableFuture<Sample> pending;
    private static final List<JsonObject> CHANNELS = new CopyOnWriteArrayList<>(), ARTIFACTS = new ArrayList<>();
    private static final JsonArray SAMPLES = new JsonArray();
    private static Path output;
    private static final Consumer<PlaySoundSourceEvent> AUDIO = event -> {
        if (!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))
                || !(event.getSound() instanceof SourceObsSoundInstance sound) || sound.sourceEvent() == null
                || sound.sourceEvent().entityId() != ownerId || !sound.sourceEvent().producer().equals("combat-item-activation")) return;
        var gson = new GsonBuilder().create(); var row = new JsonObject();
        row.add("sourceEvent", gson.toJsonTree(sound.sourceEvent())); row.add("resourceIdentity", gson.toJsonTree(sound.resourceIdentity()));
        row.add("origin", gson.toJsonTree(SourceCombatItemAudio.origin(sound.resourceIdentity().allocationId())));
        row.add("parameters", gson.toJsonTree(sound.spatialParameters())); row.add("start", gson.toJsonTree(sound.channelStartObservation()));
        row.addProperty("sampleIndex", sound.sampleSlotIndex()); row.addProperty("channelPlaying", sound.channelPlayingOnAudioThread()); CHANNELS.add(row);
    };
    private ArenaCombatItemAudioClientTest() { }
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static void resetForBatch() {
        cleanup(); stage = ticks = generation = useIndex = failures = 0; ownerId = -1; done = preReleaseSilenceObserved = false;
        pending = null; CHANNELS.clear(); ARTIFACTS.clear(); SAMPLES.asList().clear();
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/combat-item-audio-") + UUID.randomUUID() + ".json");
        NeoForge.EVENT_BUS.addListener(AUDIO);
    }
    public static void cleanup() {
        if (Minecraft.getInstance().player != null) ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(), GLFW.GLFW_RELEASE);
        NeoForge.EVENT_BUS.unregister(AUDIO);
    }
    private static void next(int value) { stage = value; ticks = 0; }
    private static UnitEntity owner() {
        var mc = Minecraft.getInstance(); return mc.player != null && mc.player.getVehicle() instanceof UnitEntity unit
                && unit.getTestFixtureGeneration() == generation ? unit : null;
    }
    public static Integer tick() {
        if (done) return failures; var mc = Minecraft.getInstance();
        try {
            if (++ticks > 180) throw new IllegalStateException("item audio timeout stage=" + stage);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload("10001", "named_missile_miss"); generation = request.generation();
                PacketDistributor.sendToServer(request); next(1); return null;
            }
            var unit = owner(); if (unit == null || !unit.hasAppliedUnitDefinition()) return null;
            if (stage == 1) {
                if (ticks < 18) return null; ownerId = unit.getId();
                PacketDistributor.sendToServer(new BareMetalMovementLoadoutPayload("item:51024:2")); next(2); return null;
            }
            Sample sample = poll(unit); if (sample == null) return null;
            SAMPLES.add(new GsonBuilder().create().toJsonTree(sample));
            if (stage == 2) {
                if (unit.getSourceCombatItemId() != 51024 || sample.remain() != 2 || sample.actionTicks() != 0 || ticks < 8) return null;
                require(sample.sp() == 0 && sample.uses() == 0, "item fixture not initially zero-SP/unconsumed");
                beforeSound = sample.sounds(); inputTick = sample.tick();
                ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(), GLFW.GLFW_PRESS); next(3); return null;
            }
            if (stage == 3) {
                if (ticks >= 3) ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(), GLFW.GLFW_RELEASE);
                if (sample.uses() == useIndex + 1 && sample.actionTicks() > 6 && sample.sp() == useIndex * 10000) {
                    // This asynchronous server sample may be from the tick
                    // before an already-arrived channel. Judge its own source
                    // counter, then join channels by immutable applicationTick.
                    require(sample.sounds() == beforeSound + useIndex,
                            "CItem sound started at key admission before release/application"); preReleaseSilenceObserved = true;
                }
                if (sample.sp() != (useIndex + 1) * 10000 || sample.actionTicks() != 0 || CHANNELS.size() != useIndex + 1) return null;
                require(sample.remain() == 1 - useIndex && sample.sounds() == beforeSound + useIndex + 1, "item use/sound count mismatch");
                if (useIndex++ == 0) {
                    inputTick = sample.tick(); ArenaKeyboardFixture.key(ClientSetup.ITEM_SHORTCUT_KEY.getKey().getValue(), GLFW.GLFW_PRESS);
                    next(3); return null;
                }
                require(preReleaseSilenceObserved, "pre-release interval not observed");
                var ids = CHANNELS.stream().map(row -> row.getAsJsonObject("resourceIdentity").get("allocationId").getAsLong()).toList();
                require(new HashSet<>(ids).size() == 2, "same filename reused a source ID instead of fresh C4BC00 allocation");
                for (int i = 0; i < CHANNELS.size(); i++) {
                    var row = CHANNELS.get(i); var origin = row.getAsJsonObject("origin");
                    require(origin.get("itemId").getAsInt() == 51024 && origin.get("sequence").getAsInt() == i + 1,
                            "actual channel lost source item/application origin");
                    require(row.getAsJsonObject("parameters").get("nearRaw").getAsFloat() == 1000
                            && row.getAsJsonObject("parameters").get("farRaw").getAsFloat() == 2000, "item sound uses wrong distance bounds");
                    require(row.get("channelPlaying").getAsBoolean() && !row.getAsJsonObject("start").get("retiredAtCallback").getAsBoolean(),
                            "item source channel never played");
                }
                save(true, ""); cleanup(); done = true; return failures;
            }
        } catch (Throwable error) {
            failures++; save(false, error.toString()); cleanup(); done = true;
            CapsuleArena.LOGGER.error("[Arena combat item audio] stage={}", stage, error); return failures;
        }
        return null;
    }
    private static Sample poll(UnitEntity unit) {
        if (pending != null) { if (!pending.isDone()) return null; var result = pending.join(); pending = null; return result; }
        var mc = Minecraft.getInstance(); pending = new CompletableFuture<>(); var future = pending; UUID uuid = unit.getUUID();
        mc.getSingleplayerServer().execute(() -> {
            try {
                var server = (UnitEntity)mc.getSingleplayerServer().overworld().getEntity(uuid);
                future.complete(new Sample(server.level().getGameTime(), server.getSourceCombatItemUseSequence(), server.getWeaponSoundSequence(),
                        server.getSourceCombatItemRemain(), server.getSourceCombatItemActionTicks(), server.getSourceSp(), server.getX(), server.getY(), server.getZ()));
            } catch (Throwable error) { future.completeExceptionally(error); }
        }); return null;
    }
    private static void require(boolean value, String error) { if (!value) throw new IllegalStateException(error); }
    private static Path root() { return Path.of(System.getProperty("capsulearena.tests.projectRoot", ".")).toAbsolutePath(); }
    private static void save(boolean passed, String error) {
        try {
            var gson = new GsonBuilder().setPrettyPrinting().create(); var receipt = new JsonObject();
            receipt.addProperty("scenario", SCENARIO); receipt.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("capturedAtUtc", Instant.now().toString()); receipt.addProperty("passed", passed); receipt.addProperty("error", error);
            receipt.addProperty("owner", ownerId); receipt.addProperty("preReleaseSilenceObserved", preReleaseSilenceObserved);
            receipt.add("actualChannels", gson.toJsonTree(CHANNELS)); receipt.add("samples", SAMPLES);
            receipt.addProperty("claimScope", "real Ctrl applications/source timing/fresh shared IDs/actual channels; not all item routes or original PCM/network latency");
            Files.createDirectories(output.getParent()); Files.writeString(output, gson.toJson(receipt) + "\n");
            var artifact = new JsonObject(); artifact.addProperty("path", root().relativize(output).toString().replace('\\', '/'));
            artifact.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output))));
            artifact.addProperty("kind", "actual-source-combat-item-activation-channel-trace"); ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena combat item audio] passed={} channels={} receipt={}", passed, CHANNELS.size(), output);
        } catch (Exception writing) { throw new IllegalStateException("item audio evidence failed", writing); }
    }
}
