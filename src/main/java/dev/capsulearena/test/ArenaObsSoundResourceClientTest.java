package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.ModSounds;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.animation.obs.*;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Actual SoundEngine/OpenAL replay and release gate, separate from gameplay/source parity. */
public final class ArenaObsSoundResourceClientTest {
    public static final String SCENARIO = "runtime_render_obs_resource_lifecycle";
    private static final List<SourceObsSoundInstance> VOICES = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> CHANNELS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> ARTIFACTS = new java.util.ArrayList<>();
    private static final Consumer<PlaySoundSourceEvent> LISTENER = event -> {
        if (!SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))
                || !(event.getSound() instanceof SourceObsSoundInstance sound)
                || sound.sourceEvent() == null || !sound.sourceEvent().producer().equals("resource-lifecycle-test")) return;
        var gson = new GsonBuilder().create(); var row = new JsonObject();
        row.add("resourceIdentity", gson.toJsonTree(sound.resourceIdentity()));
        row.addProperty("sampleSlotIndex", sound.sampleSlotIndex());
        row.add("channelStartObservation", gson.toJsonTree(sound.channelStartObservation()));
        row.add("sourceEvent", gson.toJsonTree(sound.sourceEvent()));
        row.addProperty("retired", sound.retired());
        row.addProperty("retireReason", sound.retireReason());
        row.addProperty("previousVoicePlayingAtStart", sound.previousVoicePlayingAtStart());
        row.addProperty("currentChannelPlaying", sound.channelPlayingOnAudioThread());
        row.addProperty("retiredPlayingCount", VOICES.stream().filter(v -> v.retired()
                && v.channelPlayingOnAudioThread()).count());
        row.addProperty("channelStartNanos", System.nanoTime());
        row.add("spatialParameters", gson.toJsonTree(sound.spatialParameters()));
        CHANNELS.add(row);
    };
    private static int stage, ticks, generation, localIndex, sharedLocalIndex, failures;
    private static int ownerId = -1, peerId = -1;
    private static ObsDataStore model;
    private static ObsAnimationData action, sharedAction;
    private static SourceObsSoundInstance first, peer, replay, pendingReplay, finalReplay, fence;
    private static boolean done;
    private static List<dev.capsulearena.client.audio.SourceSoundPool.Snapshot> preRebindSnapshot = List.of();
    private static Path output;

    private ArenaObsSoundResourceClientTest() {}
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static void resetForBatch() {
        cleanup(); stage = ticks = generation = failures = 0; ownerId = peerId = -1;
        first = peer = replay = pendingReplay = finalReplay = fence = null;
        model = null; action = sharedAction = null; done = false; CHANNELS.clear(); ARTIFACTS.clear();
        preRebindSnapshot = List.of();
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/obs-resource-") + UUID.randomUUID() + ".json");
        NeoForge.EVENT_BUS.addListener(LISTENER);
    }
    public static void cleanup() {
        NeoForge.EVENT_BUS.unregister(LISTENER);
        if (ownerId >= 0) SourceObsSoundInstance.clearEntity(ownerId);
        if (peerId >= 0) SourceObsSoundInstance.clearEntity(peerId);
        VOICES.clear();
    }
    public static Integer tick() {
        if (done) return failures;
        var mc = Minecraft.getInstance();
        try {
            if (++ticks > 160) throw new IllegalStateException("resource audio timeout stage=" + stage);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload("15017", "named_missile_hit");
                generation = request.generation(); PacketDistributor.sendToServer(request); stage = 1; return null;
            }
            if (!(mc.player.getVehicle() instanceof UnitEntity owner)
                    || owner.getTestFixtureGeneration() != generation || !owner.hasAppliedUnitDefinition()) return null;
            if (stage == 1) {
                var targets = mc.level.getEntitiesOfClass(UnitEntity.class, owner.getBoundingBox().inflate(60),
                        g -> g != owner && g.hasAppliedUnitDefinition());
                if (targets.size() != 1 || ticks < 12) return null;
                ownerId = owner.getId(); peerId = targets.getFirst().getId();
                model = ArenaModelManager.getModel(owner.getUnitDefinition().getModelLocation()).getObsDataStore();
                action = model.getAnimation("atk02_stay");
                localIndex = action.getEventsAtFrame(10).stream().filter(e -> e.resolvedType() == AnimEventType.SOUND)
                        .findFirst().orElseThrow().resourceSlotIndex();
                var resource = model.getSourceResource(action, localIndex);
                outer: for (var candidate : model.getAnimations().values()) {
                    if (candidate == action || candidate.isGlobalScript()) continue;
                    for (int i = 0; i < candidate.getResourceTable().size(); i++)
                        if (resource.equals(model.getSourceResource(candidate, i))) {
                            sharedAction = candidate; sharedLocalIndex = i; break outer;
                        }
                }
                require(sharedAction != null, "no literal shared action resource");
                String modelOwner = dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(owner.getUnitId());
                SourceObsSoundInstance.setSoundVolume(ownerId, modelOwner, model, action, localIndex, .35f);
                SourceObsSoundInstance.setSoundDistance(ownerId, modelOwner, model, action, localIndex, 1000, 3000);
                first = play(owner, action, localIndex, 0); peer = play(targets.getFirst(), action, localIndex, 1);
                stage = 2; return null;
            }
            if (stage == 2) {
                if (!first.channelStarted() || !peer.channelStarted()) return null;
                require(first.resourceIdentity().allocationId() != peer.resourceIdentity().allocationId(), "cross-entity resource alias");
                replay = play(owner, sharedAction, sharedLocalIndex, 2);
                require(first.retired() && !peer.retired(), "replay retired another entity");
                require(first.resourceIdentity().equals(replay.resourceIdentity()), "shared action allocated a second sound ID");
                require(replay.spatialParameters().sourceVolume() == .35f, "VOLUME-before-SOUND lost on replay");
                stage = 3; return null;
            }
            if (stage == 3) {
                if (!replay.channelStarted()) return null;
                require(!replay.previousVoicePlayingAtStart(), "replay overlaps its predecessor on actual channel");
                pendingReplay = play(owner, action, localIndex, 3);
                finalReplay = play(owner, action, localIndex, 4);
                require(pendingReplay.retired(), "same-update replay retained obsolete voice");
                stage = 4; return null;
            }
            if (stage == 4) {
                if (!finalReplay.channelStarted()) return null;
                require(!finalReplay.previousVoicePlayingAtStart(), "pending-buffer predecessor revived");
                var other = (UnitEntity) mc.level.getEntity(peerId);
                // Refresh the later sample while the earlier owner slot is busy.
                // Release the earlier slot, then register the same peer ID again
                // in THIS update. Native first-available lookup must preserve the
                // later playing sample, not globally deduplicate by resource ID.
                peer = play(other, action, localIndex, 5);
                SourceObsSoundInstance.clearEntity(ownerId);
                require(finalReplay.retired() && finalReplay.retireReason().equals("resource-release"), "Clear failed to release voice");
                require(!peer.retired() && SourceObsSoundInstance.trackedResourceCount(ownerId) == 0,
                        "Clear stopped peer or retained model resources");
                preRebindSnapshot = SourceObsSoundInstance.samplePoolSnapshot();
                // Independent ordered native lookup over the observed raw pool,
                // including ordinary model cues in slots preceding the test voice.
                var expected = preRebindSnapshot.stream().filter(s -> s.id() == 0
                        || s.id() == peer.resourceIdentity().allocationId() || !s.playing()).findFirst().orElseThrow();
                fence = play(other, action, localIndex, 6);
                require(peer.resourceIdentity().equals(fence.resourceIdentity())
                        && peer.sampleSlotIndex() != fence.sampleSlotIndex() && !peer.retired(),
                        "earlier free slot did not preserve the later same-ID sample");
                require(fence.sampleSlotIndex() == expected.index()
                        && fence.spatialParameters().sourceVolume() == expected.volume()
                        && fence.spatialParameters().nearRaw() == expected.nearRaw()
                        && fence.spatialParameters().farRaw() == expected.farRaw(),
                        "physical sample parameters did not survive rebind");
                stage = 5; return null;
            }
            if (stage == 5) {
                if (!fence.channelStarted() || CHANNELS.stream().noneMatch(r ->
                        r.getAsJsonObject("sourceEvent").get("eventOrdinal").getAsInt() == 6)) return null;
                require(CHANNELS.stream().allMatch(r -> !r.get("previousVoicePlayingAtStart").getAsBoolean()
                        && (!r.getAsJsonObject("channelStartObservation").get("retiredAtCallback").getAsBoolean()
                        || !r.getAsJsonObject("channelStartObservation").get("playbackRunningAfterFence").getAsBoolean())),
                        "obsolete buffer started after retirement or sample replay overlaps");
                require(CHANNELS.stream().filter(r -> r.getAsJsonObject("sourceEvent").get("eventOrdinal").getAsInt() == 6)
                        .allMatch(r -> r.get("retiredPlayingCount").getAsInt() == 0), "retired sample survived final audio-executor fence");
                var peerRow = CHANNELS.stream().filter(r -> r.getAsJsonObject("sourceEvent").get("eventOrdinal").getAsInt() == 1)
                        .findFirst().orElseThrow();
                require(peerRow.getAsJsonObject("spatialParameters").get("sourceVolume").getAsFloat() == 1,
                        "parameter update leaked to same-file peer");
                save(true, ""); cleanup(); done = true; return failures;
            }
        } catch (Throwable error) {
            failures++; save(false, error.toString()); cleanup(); done = true;
            CapsuleArena.LOGGER.error("[Arena obs resource] FAIL", error); return failures;
        }
        return null;
    }
    private static SourceObsSoundInstance play(UnitEntity entity, ObsAnimationData a, int index, int ordinal) {
        var mc = Minecraft.getInstance(); var p = entity.position();
        var source = new SourceObsSoundInstance.SourceEvent(entity.getId(),
                dev.capsulearena.client.audio.SourceSoundResources.unitFormKey(entity.getUnitId()), "resource-lifecycle-test", a.getAnimationName(),
                a.getAnimationPath(), 10, ordinal, -1, 10, mc.level.getGameTime(), System.nanoTime(), -1, -1, p.x, p.y, p.z);
        var sound = SourceObsSoundInstance.playResource(ModSounds.SOURCE_SOUNDS.get((ContentIdentity.root()+".sfx.0153")).get(),
                p.x, p.y, p.z, source, model, a, index);
        require(sound != null, "production source sound rejected"); VOICES.add(sound); return sound;
    }
    private static void require(boolean condition, String error) { if (!condition) throw new IllegalStateException(error); }
    private static Path root() { return Path.of(System.getProperty("capsulearena.tests.projectRoot", ".")).toAbsolutePath(); }
    private static void save(boolean passed, String error) {
        try {
            var gson = new GsonBuilder().setPrettyPrinting().create(); var receipt = new JsonObject();
            receipt.addProperty("scenario", SCENARIO); receipt.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("capturedAtUtc", Instant.now().toString()); receipt.addProperty("passed", passed);
            receipt.addProperty("error", error); receipt.addProperty("owner", ownerId); receipt.addProperty("peer", peerId);
            receipt.addProperty("sourceDispatches", VOICES.size()); receipt.add("actualChannels", gson.toJsonTree(CHANNELS));
            receipt.add("preRebindSnapshot", gson.toJsonTree(preRebindSnapshot));
            receipt.addProperty("claimScope", "actual Minecraft resource replay/release; not original Miles waveform or whole-combat parity");
            Files.createDirectories(output.getParent()); Files.writeString(output, gson.toJson(receipt) + "\n");
            var artifact = new JsonObject(); artifact.addProperty("path", root().relativize(output).toString().replace('\\','/'));
            artifact.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output))));
            artifact.addProperty("kind", "actual-source-sound-resource-channel-trace"); ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info("[Arena obs resource] passed={} dispatches={} channels={} receipt={}",
                    passed, VOICES.size(), CHANNELS.size(), output);
        } catch (Exception e) { throw new IllegalStateException("sound resource evidence write failed", e); }
    }
}
