package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.ModSounds;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.animation.obs.*;
import dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.HitConfirmationSoundPayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Controlled host-admission faults, not natural gameplay/native PCM evidence.
 * Real SoundEngine/SoundBufferLibrary/IO/channel paths execute in one loaded world. */
public final class ArenaSoundAdmissionClientTest {
    public static final String SCENARIO = "runtime_render_audio_admission";
    private record Case(String pool, String mode) { String id() { return pool + "-" + mode; } }
    private static final List<Case> CASES = List.of(
            new Case("3d", "muted"), new Case("3d", "canceled"), new Case("3d", "empty"),
            new Case("3d", "missing-static"), new Case("3d", "missing-stream"), new Case("3d", "recovered-stream"),
            new Case("2d", "muted"), new Case("2d", "canceled"), new Case("2d", "empty"),
            new Case("2d", "missing-static"), new Case("2d", "missing-stream"), new Case("2d", "recovered-static"));
    private static int stage, ticks, caseIndex, generation, ownerId = -1, failures;
    private static long sequence;
    private static boolean done, configured, configurationRestored, registryRestored, buffersRestored;
    private static double originalNeutral;
    private static ObsDataStore store;
    private static ObsAnimationData action;
    private static int localIndex;
    private static volatile SoundInstance currentVoice;
    private static dev.capsulearena.client.audio.Source2DSoundPreparation.Observation preparation;
    private static List<dev.capsulearena.client.audio.SourceHitSoundPool.Snapshot> poolBefore;
    private static final List<SoundInstance> VOICES = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> CHANNELS = new CopyOnWriteArrayList<>();
    private static final JsonArray RESULTS = new JsonArray();
    private static final List<JsonObject> ARTIFACTS = new ArrayList<>();
    private static final Map<ResourceLocation, WeighedSoundEvents> SAVED = new HashMap<>();
    private static final Set<ResourceLocation> OWNED_BUFFERS = new HashSet<>();
    private static CompletableFuture<Integer> audioFence;
    private static Path output;
    private static final Consumer<PlaySoundEvent> ADMISSION = event -> {
        var source = event.getOriginalSound();
        boolean owned = source instanceof SourceObsSoundInstance obs && obs.sourceEvent() != null
                && obs.sourceEvent().producer().equals("host-admission-controlled")
                || source instanceof SourceHitConfirmationSoundInstance hit && hit.sourceEvent() != null
                && hit.sourceEvent().contact().ownerId() == ownerId
                && hit.sourceEvent().contact().sequence() == sequence;
        if (!owned || !SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))) return;
        currentVoice = source; VOICES.add(source);
        if (CASES.get(caseIndex).mode().equals("canceled")) event.setSound(null);
    };
    private static final Consumer<PlaySoundSourceEvent> STATIC = event -> channel(event.getSound(), event.getChannel(), "static");
    private static final Consumer<PlayStreamingSourceEvent> STREAM = event -> channel(event.getSound(), event.getChannel(), "stream");

    private ArenaSoundAdmissionClientTest() { }
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    private static void channel(SoundInstance sound, com.mojang.blaze3d.audio.Channel channel, String kind) {
        if (!VOICES.contains(sound)) return;
        var gson = new GsonBuilder().create(); var row = new JsonObject();
        row.addProperty("case", CASES.get(caseIndex).id()); row.addProperty("kind", kind);
        row.addProperty("sound", sound.getLocation().toString()); row.addProperty("channelPlaying", channel.playing());
        if (sound instanceof SourceObsSoundInstance obs) {
            row.add("sourceEvent", gson.toJsonTree(obs.sourceEvent())); row.add("resourceIdentity", gson.toJsonTree(obs.resourceIdentity()));
            row.add("start", gson.toJsonTree(obs.channelStartObservation())); row.addProperty("sampleIndex", obs.sampleSlotIndex());
        } else if (sound instanceof SourceHitConfirmationSoundInstance hit) {
            row.add("sourceEvent", gson.toJsonTree(hit.sourceEvent())); row.add("start", gson.toJsonTree(hit.channelStartObservation()));
            row.addProperty("sampleIndex", hit.sampleSlotIndex()); row.addProperty("handle", hit.handle());
        }
        CHANNELS.add(row);
    }
    public static void resetForBatch() {
        cleanup(); stage = ticks = caseIndex = generation = failures = 0; ownerId = -1; sequence = 0;
        done = configured = configurationRestored = registryRestored = buffersRestored = false;
        store = null; action = null; currentVoice = null; audioFence = null; VOICES.clear(); CHANNELS.clear(); RESULTS.asList().clear(); ARTIFACTS.clear();
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/audio-admission-") + UUID.randomUUID() + ".json");
        NeoForge.EVENT_BUS.addListener(ADMISSION); NeoForge.EVENT_BUS.addListener(STATIC); NeoForge.EVENT_BUS.addListener(STREAM);
    }
    private static SourceSoundManagerTestAccess manager() { return (SourceSoundManagerTestAccess)(Object)Minecraft.getInstance().getSoundManager(); }
    private static SourceSoundEngineTestAccess engine() { return (SourceSoundEngineTestAccess)(Object)manager().capsulearena$engine(); }
    private static void restoreOverrides() {
        if (!configured) return;
        var mc = Minecraft.getInstance(); mc.options.getSoundSourceOptionInstance(SoundSource.NEUTRAL).set(originalNeutral);
        mc.getSoundManager().updateSourceVolume(SoundSource.NEUTRAL, (float)originalNeutral);
        for (var entry : SAVED.entrySet()) manager().capsulearena$registry().put(entry.getKey(), entry.getValue());
        registryRestored = SAVED.entrySet().stream().allMatch(e -> manager().capsulearena$registry().get(e.getKey()) == e.getValue());
        var cache = ((SourceSoundBufferTestAccess)(Object)engine().capsulearena$buffers()).capsulearena$cache();
        for (var path : OWNED_BUFFERS) cache.remove(path);
        buffersRestored = OWNED_BUFFERS.stream().noneMatch(cache::containsKey);
        configurationRestored = mc.options.getSoundSourceOptionInstance(SoundSource.NEUTRAL).get() == originalNeutral;
    }
    public static void cleanup() {
        NeoForge.EVENT_BUS.unregister(ADMISSION); NeoForge.EVENT_BUS.unregister(STATIC); NeoForge.EVENT_BUS.unregister(STREAM);
        restoreOverrides();
        if (ownerId >= 0) SourceObsSoundInstance.clearEntity(ownerId);
        SourceHitConfirmationSoundInstance.clearScene();
    }
    private static void next(int value) { stage = value; ticks = 0; }
    public static Integer tick() {
        if (done) return failures;
        var mc = Minecraft.getInstance();
        try {
            if (++ticks > 90) throw new IllegalStateException("host-admission timeout stage=" + stage + " case=" + caseIndex);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload("10001", "named_missile_miss"); generation = request.generation();
                PacketDistributor.sendToServer(request); next(1); return null;
            }
            if (!(mc.player.getVehicle() instanceof UnitEntity owner) || owner.getTestFixtureGeneration() != generation) return null;
            if (stage == 1) {
                if (!owner.hasAppliedUnitDefinition() || ticks < 24) return null;
                ownerId = owner.getId(); originalNeutral = mc.options.getSoundSourceOptionInstance(SoundSource.NEUTRAL).get(); configured = true;
                store = ArenaModelManager.getModel(owner.getUnitDefinition().getModelLocation()).getObsDataStore(); action = store.getAnimation("atk02_stay");
                localIndex = action.getEventsAtFrame(10).stream().filter(e -> e.resolvedType() == AnimEventType.SOUND).findFirst().orElseThrow().resourceSlotIndex();
                require(store.getSourceResource(action, localIndex).path().equals("sdrs\\0003.zsd"), "wrong controlled OBS descriptor");
                next(2); return null;
            }
            if (stage == 2) {
                restoreOverrides(); currentVoice = null;preparation=null; var current = CASES.get(caseIndex);
                poolBefore=SourceHitConfirmationSoundInstance.samplePoolSnapshot();
                ResourceLocation event = ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), current.pool().equals("3d") ? (ContentIdentity.root()+".sfx.0003") : (ContentIdentity.root()+".sfx.0126"));
                SAVED.putIfAbsent(event, manager().capsulearena$registry().get(event)); require(SAVED.get(event) != null, "original sound event absent");
                if (current.mode().equals("muted")) {
                    mc.options.getSoundSourceOptionInstance(SoundSource.NEUTRAL).set(0.0); mc.getSoundManager().updateSourceVolume(SoundSource.NEUTRAL, 0);
                } else if (current.mode().equals("empty")) manager().capsulearena$registry().put(event, new WeighedSoundEvents(event, null));
                else if (current.mode().startsWith("missing") || current.mode().equals("recovered-stream")) {
                    Sound original = SAVED.get(event).getSound(RandomSource.create(0));
                    ResourceLocation file = current.mode().startsWith("missing")
                            ? ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), "test-owned-missing/" + UUID.randomUUID()) : original.getLocation();
                    var replacement = new WeighedSoundEvents(event, null);
                    Sound sound = new Sound(file, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE,
                            current.mode().endsWith("stream"), false, 16);
                    replacement.addSound(sound); manager().capsulearena$registry().put(event, replacement);
                    if (current.mode().startsWith("missing")) OWNED_BUFFERS.add(sound.getPath());
                }
                if (current.pool().equals("3d")) {
                    var p = owner.position(); var provenance = new SourceObsSoundInstance.SourceEvent(ownerId,
                            dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(owner.getUnitId()), "host-admission-controlled", action.getAnimationName(),
                            action.getAnimationPath(), 10, caseIndex, -1, 10, mc.level.getGameTime(), System.nanoTime(), -1, -1, p.x, p.y, p.z);
                    currentVoice = SourceObsSoundInstance.playResource(ModSounds.SOURCE_SOUNDS.get((ContentIdentity.root()+".sfx.0003")).get(), p.x, p.y, p.z,
                            provenance, store, action, localIndex);
                } else {
                    sequence++;
                    SourceHitConfirmationSoundInstance.receive(new HitConfirmationSoundPayload(ownerId, owner.getUUID(), ownerId, 41002,
                            sequence, mc.level.getGameTime(), System.nanoTime(), "sdrs\\0126.zsd", false));
                    preparation=dev.capsulearena.client.audio.Source2DSoundPreparation.lastObservation();
                }
                require(sourceRejected(current)?currentVoice==null:currentVoice!=null,
                        "source-load versus real host-admission voice phase differs"); next(3); return null;
            }
            if (stage == 3) {
                var current = CASES.get(caseIndex); boolean recovered = current.mode().startsWith("recovered");
                var gson = new GsonBuilder().create(); var result = new JsonObject();
                if(sourceRejected(current)) {
                    String expected=current.mode().equals("empty")?"source-empty-sound":current.mode().equals("missing-stream")?"source-stream-unqualified":"source-buffer-failed";
                    require(preparation!=null&&preparation.disposition().equals(expected),"source 2D pre-admission disposition differs");
                    require(poolBefore.equals(SourceHitConfirmationSoundInstance.samplePoolSnapshot()),"source-load failure mutated the native bank");
                    result.addProperty("id",current.id());result.addProperty("controlledFixture",true);result.addProperty("passed",true);
                    result.addProperty("phase","source-load");result.addProperty("started",false);result.addProperty("noHostPlayObserved",currentVoice==null);
                    result.add("load",gson.toJsonTree(preparation));result.add("poolBefore",gson.toJsonTree(poolBefore));
                    result.add("poolAfter",gson.toJsonTree(SourceHitConfirmationSoundInstance.samplePoolSnapshot()));RESULTS.add(result);
                    restoreOverrides();caseIndex++;next(2);return null;
                }
                Object rejected = currentVoice instanceof SourceObsSoundInstance obs ? obs.hostRejectionObservation()
                        : ((SourceHitConfirmationSoundInstance)currentVoice).hostRejectionObservation();
                boolean started = currentVoice instanceof SourceObsSoundInstance obs ? obs.channelStarted()
                        : ((SourceHitConfirmationSoundInstance)currentVoice).channelStarted();
                if (recovered && !started || !recovered && rejected == null) return null;
                result.addProperty("id", current.id()); result.addProperty("controlledFixture", true); result.addProperty("started", started);
                result.addProperty("phase","host-admission");
                result.add("rejection", gson.toJsonTree(rejected)); result.addProperty("sound", currentVoice.getLocation().toString());
                if (currentVoice instanceof SourceObsSoundInstance obs) {
                    result.add("sourceEvent", gson.toJsonTree(obs.sourceEvent())); result.add("resourceIdentity", gson.toJsonTree(obs.resourceIdentity()));
                    result.addProperty("sampleIndex", obs.sampleSlotIndex()); result.addProperty("retired", obs.retired());
                    require(recovered || !SourceObsSoundInstance.samplePoolSnapshot().get(obs.sampleSlotIndex()).playing(), "failed OBS sample remains reserved playing");
                } else {
                    var hit = (SourceHitConfirmationSoundInstance)currentVoice; result.add("sourceEvent", gson.toJsonTree(hit.sourceEvent()));
                    result.addProperty("handle", hit.handle()); result.addProperty("sampleIndex", hit.sampleSlotIndex()); result.addProperty("retired", hit.retired());
                    require(recovered || !SourceHitConfirmationSoundInstance.samplePoolSnapshot().get(hit.sampleSlotIndex()).playing(), "failed 2D sample remains reserved playing");
                }
                require(recovered ? rejected == null : !started, "rejection/start disposition differs");
                if (recovered && CHANNELS.stream().noneMatch(r -> r.get("case").getAsString().equals(current.id()))) return null;
                result.addProperty("passed", true); RESULTS.add(result); restoreOverrides();
                if (caseIndex++ < CASES.size() - 1) { next(2); return null; }
                cleanup(); audioFence = new CompletableFuture<>();
                engine().capsulearena$channels().executeOnChannels(ignored -> audioFence.complete((int)VOICES.stream().filter(v ->
                        v instanceof SourceObsSoundInstance obs ? obs.channelPlayingOnAudioThread()
                                : ((SourceHitConfirmationSoundInstance)v).channelPlayingOnAudioThread()).count()));
                next(4); return null;
            }
            if (stage == 4) {
                if (!audioFence.isDone()) return null;
                require(audioFence.join() == 0, "owned live audio channel survived cleanup executor fence");
                require(configurationRestored && registryRestored && buffersRestored, "test overrides not restored");
                save(true, ""); done = true; return failures;
            }
        } catch (Throwable error) {
            failures++; cleanup(); save(false, error.toString()); done = true;
            CapsuleArena.LOGGER.error("[Arena audio admission] case={} stage={}", caseIndex, stage, error); return failures;
        }
        return null;
    }
    private static void require(boolean value, String error) { if (!value) throw new IllegalStateException(error); }
    private static boolean sourceRejected(Case c){return c.pool().equals("2d")&&(c.mode().equals("empty")||c.mode().startsWith("missing"));}
    private static Path root() { return Path.of(System.getProperty("capsulearena.tests.projectRoot", ".")).toAbsolutePath(); }
    private static void save(boolean passed, String error) {
        try {
            var gson = new GsonBuilder().setPrettyPrinting().create(); var receipt = new JsonObject();
            receipt.addProperty("scenario", SCENARIO); receipt.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("capturedAtUtc", Instant.now().toString()); receipt.addProperty("passed", passed); receipt.addProperty("error", error);
            receipt.addProperty("claimScope", "controlled host faults/recovery in actual SoundEngine; not natural gameplay or native PCM parity");
            receipt.add("cases", RESULTS); receipt.add("actualChannels", gson.toJsonTree(CHANNELS));
            receipt.addProperty("configurationRestored", configurationRestored); receipt.addProperty("registryRestored", registryRestored);
            receipt.addProperty("ownedBufferEntriesRemoved", buffersRestored);
            receipt.addProperty("activeOwnedChannelsAfterCleanup", audioFence != null && audioFence.isDone() ? audioFence.join() : -1);
            Files.createDirectories(output.getParent()); Files.writeString(output, gson.toJson(receipt) + "\n");
            var artifact = new JsonObject(); artifact.addProperty("path", root().relativize(output).toString().replace('\\', '/'));
            artifact.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output))));
            artifact.addProperty("kind", "actual-host-audio-admission-fault-and-recovery-trace"); ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena audio admission] passed={} cases={} channels={} receipt={}", passed, RESULTS.size(), CHANNELS.size(), output);
        } catch (Exception writing) { throw new IllegalStateException("host-admission evidence write failed", writing); }
    }
}
