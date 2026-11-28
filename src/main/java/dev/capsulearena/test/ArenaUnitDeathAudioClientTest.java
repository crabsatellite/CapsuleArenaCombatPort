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
import dev.capsulearena.client.SourceUnitDestructionVfx;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.client.audio.SourceUnitAudio;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Full source HP, real public rifle input -> natural55-block kill -> actual
 * source-pool death channel after immediate MC world removal. No damage helper.
 * Original unit persistence/first-load order/PCM are not claimed by this adapter. */
public final class ArenaUnitDeathAudioClientTest {
    public static final String SCENARIO = "runtime_render_unit_death_audio";
    private static int stage, ticks, generation, failures, victimId = -1, ownerId = -1;
    private static UUID victimUuid;
    private static SourceUnitAudio.Snapshot preloaded;
    private static CompletableFuture<Void> arrange;
    private static CompletableFuture<Sample> pending;
    private static boolean done, bankKeptAfterRemoval;
    private static float initialHp;
    private static long inputTick, baselineBirths;
    private static final List<JsonObject> CHANNELS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> ARTIFACTS = new ArrayList<>();
    private static final JsonArray SAMPLES = new JsonArray();
    private static Path output;
    private record Sample(long tick, boolean victimPresent, float hp, int ownerAmmo, int ownerReleaseSequence) { }
    private static final Consumer<PlaySoundSourceEvent> AUDIO = event -> {
        if (!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))
                || !(event.getSound() instanceof SourceObsSoundInstance sound) || sound.sourceEvent() == null
                || !sound.sourceEvent().producer().equals("unit-destruction") || sound.sourceEvent().entityId() != victimId) return;
        var gson = new GsonBuilder().create(); var row = new JsonObject();
        row.add("sourceEvent", gson.toJsonTree(sound.sourceEvent())); row.add("resourceIdentity", gson.toJsonTree(sound.resourceIdentity()));
        row.add("parameters", gson.toJsonTree(sound.spatialParameters())); row.add("start", gson.toJsonTree(sound.channelStartObservation()));
        row.addProperty("sampleIndex", sound.sampleSlotIndex()); row.addProperty("sound", sound.getLocation().getPath());
        row.addProperty("channelPlaying", sound.channelPlayingOnAudioThread()); row.addProperty("channelStartNanos", System.nanoTime()); CHANNELS.add(row);
    };
    private ArenaUnitDeathAudioClientTest() { }
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static void resetForBatch() {
        cleanup(); stage = ticks = generation = failures = 0; victimId = ownerId = -1; victimUuid = null;
        preloaded = null; arrange = null; pending = null; done = bankKeptAfterRemoval = false;
        CHANNELS.clear(); ARTIFACTS.clear(); SAMPLES.asList().clear();
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/unit-death-audio-") + UUID.randomUUID() + ".json");
        NeoForge.EVENT_BUS.addListener(AUDIO);
    }
    public static void cleanup() { ArenaRuntimeTests.releasePrimaryAttack(); NeoForge.EVENT_BUS.unregister(AUDIO); }
    private static void next(int value) { stage = value; ticks = 0; }
    private static UnitEntity owner() {
        var mc = Minecraft.getInstance(); return mc.player != null && mc.player.getVehicle() instanceof UnitEntity unit
                && unit.getTestFixtureGeneration() == generation ? unit : null;
    }
    public static Integer tick() {
        if (done) return failures; var mc = Minecraft.getInstance();
        try {
            if (++ticks > 600) throw new IllegalStateException("unit death audio timeout stage=" + stage);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload("10001", "beam_rifle"); generation = request.generation();
                PacketDistributor.sendToServer(request); next(1); return null;
            }
            var caster = owner(); if (caster == null || !caster.hasAppliedUnitDefinition()) return null;
            if (stage == 1) {
                if (ticks < 20) return null;
                var targets = mc.level.getEntitiesOfClass(UnitEntity.class, caster.getBoundingBox().inflate(65), g -> g != caster);
                require(targets.size() == 1, "natural death fixture has ambiguous targets");
                var victim = targets.getFirst(); victimId = victim.getId(); victimUuid = victim.getUUID(); ownerId = caster.getId();
                preloaded = SourceUnitAudio.snapshot(victimUuid); require(preloaded != null, "unit-owned bank not prepared before attack");
                initialHp = victim.getHealth(); require(initialHp == victim.getMaxHealth(), "victim does not start at full source HP");
                UUID casterUuid = caster.getUUID(); arrange = new CompletableFuture<>();
                mc.getSingleplayerServer().execute(() -> {
                    try {
                        var serverOwner = (UnitEntity)mc.getSingleplayerServer().overworld().getEntity(casterUuid);
                        var serverVictim = (UnitEntity)mc.getSingleplayerServer().overworld().getEntity(victimUuid);
                        // Scene arrangement only: source HP/damage/ammo unchanged.
                        serverVictim.setPos(serverOwner.getX(), serverOwner.getY(), serverOwner.getZ() + 55);
                        serverVictim.setNoGravity(false); arrange.complete(null);
                    } catch (Throwable error) { arrange.completeExceptionally(error); }
                });
                ArenaKeyboardFixture.tapSlot(1); next(2); return null;
            }
            if (stage == 2) {
                if (!arrange.isDone()) return null; arrange.join();
                var victim = mc.level.getEntity(victimId);
                if (victim == null || caster.distanceTo(victim) < 54 || caster.getWeaponSlot() != 1 || ticks < 14) return null;
                mc.player.setYRot(0); mc.player.setXRot(0); caster.setYRot(0); caster.setXRot(0);
                baselineBirths = SourceUnitDestructionVfx.births(); inputTick = mc.level.getGameTime();
                ArenaRuntimeTests.pressPrimaryAttack(500); next(3); return null;
            }
            Sample sample = poll(caster); if (sample == null) return null;
            var row = new GsonBuilder().create().toJsonTree(sample); SAMPLES.add(row);
            if (stage == 3) {
                if (sample.victimPresent()) {
                    if (sample.tick() - inputTick > 450) throw new IllegalStateException("natural rifle did not kill full-HP victim");
                    return null;
                }
                ArenaRuntimeTests.releasePrimaryAttack();
                if (CHANNELS.isEmpty()) return null;
                require(CHANNELS.size() == 1, "duplicate source death audio channels");
                var voice = CHANNELS.getFirst();
                require(voice.getAsJsonObject("resourceIdentity").get("allocationId").getAsLong() == preloaded.normal().allocationId(),
                        "death reloaded a filename instead of reusing the unit-owned E50 ID");
                require(voice.getAsJsonObject("parameters").get("nearRaw").getAsFloat() == 2000
                        && voice.getAsJsonObject("parameters").get("farRaw").getAsFloat() == 3000, "death lost literal source50..75-block range");
                require(voice.get("channelPlaying").getAsBoolean() && !voice.getAsJsonObject("start").get("retiredAtCallback").getAsBoolean(),
                        "world removal killed the pending source audio buffer");
                var bank = SourceUnitAudio.snapshot(victimUuid);
                bankKeptAfterRemoval |= bank != null && bank.removed() && bank.pendingOrPlaying();
                if (mc.level.getEntity(victimId) != null) return null;
                require(SourceUnitDestructionVfx.births() - baselineBirths == 1, "death explosion and sound do not have one shared birth");
                next(4); return null;
            }
            if (stage == 4) {
                if (SourceUnitAudio.snapshot(victimUuid) != null) return null;
                require(bankKeptAfterRemoval, "actual post-removal audio lease not observed");
                require(CHANNELS.size() == 1, "death played twice after model removal");
                save(true, ""); cleanup(); done = true; return failures;
            }
        } catch (Throwable error) {
            failures++; save(false, error.toString()); cleanup(); done = true;
            CapsuleArena.LOGGER.error("[Arena unit death audio] stage={}", stage, error); return failures;
        }
        return null;
    }
    private static Sample poll(UnitEntity owner) {
        if (pending != null) { if (!pending.isDone()) return null; var sample = pending.join(); pending = null; return sample; }
        var mc = Minecraft.getInstance(); pending = new CompletableFuture<>(); var future = pending; UUID uuid = owner.getUUID();
        mc.getSingleplayerServer().execute(() -> {
            try {
                var source = (UnitEntity)mc.getSingleplayerServer().overworld().getEntity(uuid);
                var victim = mc.getSingleplayerServer().overworld().getEntity(victimUuid);
                future.complete(new Sample(source.level().getGameTime(), victim != null, victim instanceof UnitEntity g ? g.getHealth() : 0,
                        source.getAttackFSM().getWeaponSlot(1).getAmmoCurrent(), source.getWeaponSoundSequence()));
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
            receipt.addProperty("owner", ownerId); receipt.addProperty("victim", victimId); receipt.addProperty("victimUuid", String.valueOf(victimUuid));
            receipt.addProperty("initialSourceHp", initialHp); receipt.add("preloadedBank", gson.toJsonTree(preloaded));
            receipt.add("actualChannels", gson.toJsonTree(CHANNELS)); receipt.add("samples", SAMPLES);
            receipt.addProperty("bankKeptAfterRemoval", bankKeptAfterRemoval);
            receipt.addProperty("bankReleasedAfterActualCompletion", victimUuid != null && SourceUnitAudio.snapshot(victimUuid) == null);
            receipt.addProperty("claimScope", "natural full-HP55-block MC kill/source-pool audio and explicit post-removal lease; not native persistence/preload order/PCM or original pixels");
            Files.createDirectories(output.getParent()); Files.writeString(output, gson.toJson(receipt) + "\n");
            var artifact = new JsonObject(); artifact.addProperty("path", root().relativize(output).toString().replace('\\', '/'));
            artifact.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output))));
            artifact.addProperty("kind", "actual-natural-unit-death-owned-resource-channel-trace"); ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena unit death audio] passed={} channels={} receipt={}", passed, CHANNELS.size(), output);
        } catch (Exception writing) { throw new IllegalStateException("unit death audio evidence failed", writing); }
    }
}
