package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.audio.SourceAcquiredSoundInstance;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.SourceChargeWeapons;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The charging weapon of 10121 (slot 2, weapon 28586) held by the real attack
 * key until its last stage, then released: the start effect the client draws
 * at each stage's nodes, the reached stages' one-time effects, the pilot's
 * start and reached sounds, and the release removing the start effect.
 */
public final class ArenaChargePresentationClientTest {
    public static final String SCENARIO = "runtime_render_charge_presentation";
    private static final String UNIT = "10121";
    private static final int SLOT = 2;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static int stage, ticks, generation, failures;
    private static boolean done;
    private static Path output;
    private static SourceChargeWeapons.Charge charge;
    private static final List<Integer> ATTACHED_RECORDS = new ArrayList<>();
    private static final Map<String, JsonObject> FIRST_ATTACHED = new LinkedHashMap<>();
    private static final List<JsonObject> TRACE = new ArrayList<>(), ARTIFACTS = new ArrayList<>();
    private static final List<JsonObject> SOUNDS = new CopyOnWriteArrayList<>();
    private static final Consumer<PlaySoundSourceEvent> AUDIO = event -> {
        if (done || !(event.getSound() instanceof SourceAcquiredSoundInstance sound)) return;
        var source = sound.sourceEvent();
        if (!source.producer().startsWith("source-charge-")) return;
        var row = new JsonObject();
        row.addProperty("producer", source.producer());
        row.addProperty("path", source.sourcePath());
        row.addProperty("owner", source.ownerId());
        row.addProperty("gameTick", source.gameTick());
        SOUNDS.add(row);
    };

    private ArenaChargePresentationClientTest() { }

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = failures = 0;
        done = false;
        charge = null;
        ATTACHED_RECORDS.clear();
        FIRST_ATTACHED.clear();
        TRACE.clear();
        ARTIFACTS.clear();
        SOUNDS.clear();
        output = root().resolve("run/" + ContentIdentity.researchPrefix() + "tests/charge-presentation-" + UUID.randomUUID());
        NeoForge.EVENT_BUS.addListener(AUDIO);
    }

    public static void cleanup() {
        ArenaRuntimeTests.releasePrimaryAttack();
        NeoForge.EVENT_BUS.unregister(AUDIO);
    }

    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }

    public static Integer tick() {
        if (done) return failures;
        try {
            if (++ticks > 600) throw new IllegalStateException("charge presentation timeout stage=" + stage);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload(UNIT, "visual_melee_no_target");
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                next(1);
                return null;
            }
            var owner = current();
            if (owner == null || owner.getTestFixtureGeneration() != generation || !owner.hasAppliedUnitDefinition()) return null;
            if (stage == 1) {
                if (ticks < 16 || UnitMeshRenderer.lastActionDraw(owner) == null) return null;
                charge = SourceChargeWeapons.of(owner.getUnitDefinition().getCombatWeapon(SLOT).getSourceWeaponId());
                require(charge != null && charge.lastStage() == 2, "10121 slot 2 charges through two stages");
                ArenaKeyboardFixture.tapSlot(SLOT);
                next(2);
                return null;
            }
            if (stage == 2) {
                if (owner.getWeaponSlot() != SLOT || ticks < 10) return null;
                ArenaRuntimeTests.pressPrimaryAttack(500);
                next(3);
                return null;
            }
            sample(owner);
            int last = charge.stages().get(charge.lastStage()).record();
            if (stage == 3) {
                if (!FIRST_ATTACHED.containsKey(key(true, last, nodeOf(last, true)))) return null;
                ArenaRuntimeTests.releasePrimaryAttack();
                next(4);
                return null;
            }
            boolean startShown = MechVfx.chargeEffectSnapshot(owner.getId()).stream().anyMatch(row -> !row.reached());
            if (owner.getSourceChargeAttachedRecord() != 0 || startShown || ticks < 10) return null;
            verify();
            return finish();
        } catch (Throwable error) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena charge presentation] failed", error);
            return finish();
        }
    }

    private static void sample(UnitEntity owner) {
        int record = owner.getSourceChargeAttachedRecord();
        if (ATTACHED_RECORDS.isEmpty() || ATTACHED_RECORDS.getLast() != record) ATTACHED_RECORDS.add(record);
        var rows = MechVfx.chargeEffectSnapshot(owner.getId());
        for (var row : rows) {
            String key = key(row.reached(), row.record(), row.node());
            if (row.attached() && !FIRST_ATTACHED.containsKey(key)) {
                var first = GSON.toJsonTree(row).getAsJsonObject();
                first.addProperty("gameTick", owner.level().getGameTime());
                FIRST_ATTACHED.put(key, first);
            }
        }
        var trace = new JsonObject();
        trace.addProperty("stage", stage);
        trace.addProperty("gameTick", owner.level().getGameTime());
        trace.addProperty("attachedRecord", record);
        trace.add("effects", GSON.toJsonTree(rows));
        TRACE.add(trace);
    }

    /** Stage 0's start effect, then stage 1's; stage 1 and 2 play their reached effects; the release removes it. */
    private static void verify() {
        var stages = charge.stages();
        int first = stages.get(0).record(), middle = stages.get(1).record(), last = stages.get(2).record();
        require(ATTACHED_RECORDS.equals(List.of(0, first, middle, 0)), "attached records " + ATTACHED_RECORDS);
        requireShown(false, stages.get(0), stages.get(0).start());
        requireShown(false, stages.get(1), stages.get(1).start());
        requireShown(true, stages.get(1), stages.get(1).reached());
        requireShown(true, stages.get(2), stages.get(2).reached());
        require(FIRST_ATTACHED.size() == 4, "only the four charge effects attach: " + FIRST_ATTACHED.keySet());
        var expected = List.of(
                "source-charge-start-2D " + stages.get(0).start().sound(),
                "source-charge-reached-2D " + stages.get(1).reached().sound(),
                "source-charge-start-2D " + stages.get(1).start().sound(),
                "source-charge-reached-2D " + stages.get(2).reached().sound());
        var heard = SOUNDS.stream().map(row -> row.get("producer").getAsString() + " " + row.get("path").getAsString()).toList();
        require(heard.equals(expected), "pilot charge sounds " + heard);
    }

    private static void requireShown(boolean reached, SourceChargeWeapons.Stage stage, SourceChargeWeapons.Effect effect) {
        var row = FIRST_ATTACHED.get(key(reached, stage.record(), effect.nodeNames().getFirst()));
        require(row != null, (reached ? "reached" : "start") + " effect of " + stage.record() + " never attached");
        var scale = row.getAsJsonObject("localScale");
        require(scale.get("x").getAsFloat() == effect.scale(), "effect scale of " + stage.record() + ": " + scale);
    }

    private static String nodeOf(int record, boolean reached) {
        var stage = SourceChargeWeapons.stage(record);
        return (reached ? stage.reached() : stage.start()).nodeNames().getFirst();
    }

    private static String key(boolean reached, int record, String node) {
        return (reached ? "reached:" : "start:") + record + ":" + node;
    }

    private static Integer finish() {
        done = true;
        cleanup();
        try {
            Files.createDirectories(output);
            var receipt = new JsonObject();
            receipt.addProperty("scenario", SCENARIO);
            receipt.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("passed", failures == 0);
            receipt.addProperty("unit", UNIT);
            receipt.add("attachedRecords", GSON.toJsonTree(ATTACHED_RECORDS));
            receipt.add("firstAttached", GSON.toJsonTree(FIRST_ATTACHED));
            receipt.add("sounds", GSON.toJsonTree(List.copyOf(SOUNDS)));
            receipt.add("trace", GSON.toJsonTree(TRACE));
            receipt.addProperty("scope", "real attack key and slot input, server charge, synchronized attached record, "
                    + "charge cues, client effect attachment by exact node, pilot 2D sounds; original pixels OPEN");
            var path = output.resolve("receipt.json");
            Files.writeString(path, GSON.toJson(receipt) + "\n");
            var artifact = new JsonObject();
            artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("sha256", HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            artifact.addProperty("kind", "charge-presentation-trace");
            ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena charge presentation] passed={} attached={} effects={} sounds={}",
                    failures == 0, ATTACHED_RECORDS, FIRST_ATTACHED.keySet(), SOUNDS.size());
        } catch (Exception error) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena charge presentation] receipt failed", error);
        }
        return failures;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void next(int value) { stage = value; ticks = 0; }

    private static UnitEntity current() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity unit ? unit : null;
    }

    private static Path root() {
        return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath().normalize();
    }
}
