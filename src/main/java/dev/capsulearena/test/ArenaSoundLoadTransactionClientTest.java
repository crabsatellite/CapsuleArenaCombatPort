package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.audio.SoundBuffer;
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
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.ModSounds;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.audio.Source2DSoundPreparation;
import dev.capsulearena.client.audio.SourceAcquiredSoundInstance;
import dev.capsulearena.client.audio.SourceHitConfirmationSoundInstance;
import dev.capsulearena.client.audio.SourceHitSoundPool;
import dev.capsulearena.client.audio.SourceSharedSound2D;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import dev.capsulearena.network.HitConfirmationSoundPayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * One loaded-world proof of C4B500's source load-before-select boundary.
 *
 * <p>This is controlled client evidence, not original PCM or natural collision
 * timing. It deliberately keeps real 0126 channels unpaused and finishes the
 * admission sequence before the 1.938 s source one-shot can end naturally.</p>
 */
public final class ArenaSoundLoadTransactionClientTest {
    public static final String SCENARIO = "runtime_render_sound2d_load_transaction";
    private static final String UNIT = "10001";
    private static final String SOURCE_PATH = "sdrs\\0126.zsd";
    private static final String COLD_GUARD_SOURCE_PATH = "sdrs\\0128.zsd";
    private static final ResourceLocation EVENT =
            ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), (ContentIdentity.root()+".sfx.0126"));
    private static final ResourceLocation COLD_GUARD_EVENT =
            ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), (ContentIdentity.root()+".sfx.0128"));
    private static final ResourceLocation ACQUIRED_EVENT =
            ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), (ContentIdentity.root()+".sfx.0010"));
    private static final Gson GSON = new GsonBuilder().create();
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().create();

    private record CacheState(boolean present, CompletableFuture<SoundBuffer> future) { }

    private static final class CountingEvents extends WeighedSoundEvents {
        private final Sound selected;
        private final AtomicInteger selections = new AtomicInteger();
        private volatile RandomSource selectedWith;

        private CountingEvents(ResourceLocation event, Sound selected) {
            super(event, null);
            this.selected = selected;
            addSound(selected);
        }

        @Override
        public Sound getSound(RandomSource random) {
            selectedWith = random;
            selections.incrementAndGet();
            return super.getSound(random);
        }
    }

    private static int stage;
    private static int ticks;
    private static int generation;
    private static int ownerId = -1;
    private static int failures;
    private static long sequence;
    private static boolean done;
    private static boolean listenersRegistered;
    private static boolean registryRestored;
    private static boolean cacheRestored;
    private static boolean configurationRestored;
    private static boolean configurationCaptured,cleanupIncomplete;
    private static int cleanupWaitTicks;
    private static String requestedError="";
    private static JsonObject failureAt=new JsonObject();
    private static boolean controlledAbortExercised;
    private static final class ControlledCleanupAbort extends RuntimeException { }
    private static double originalNeutralVolume;
    private static UUID ownerUuid;
    private static UUID retainedCaller;
    private static UUID fillerCallerOne;
    private static UUID fillerCallerTwo;
    private static UUID fullDropCaller;
    private static UUID threadGuardCaller;
    private static Path output;

    private static CountingEvents countingEvents;
    private static Sound controlledSound;
    private static ResourceLocation validFile;
    private static ResourceLocation acquiredFile;
    private static ResourceLocation missingFile;
    private static ResourceLocation coldGuardFile;
    private static CompletableFuture<SoundBuffer> warmedAcquiredFuture;
    private static SourceHitConfirmationSoundInstance firstVoice;
    private static SourceHitConfirmationSoundInstance recoveredVoice;
    private static Source2DSoundPreparation.Observation fullDropObservation;
    private static List<SourceHitSoundPool.Snapshot> fullPool;
    private static int fullDropAdmissions;
    private static int fullDropVoices;
    private static int fullDropChannels;
    private static int fullDropEntityTick;

    private static final Map<ResourceLocation, WeighedSoundEvents> SAVED_REGISTRY = new HashMap<>();
    private static final Map<ResourceLocation, CacheState> SAVED_CACHE = new HashMap<>();
    private static final Set<UUID> OWNED_CALLERS = new HashSet<>();
    private static final List<SoundInstance> VOICES = new CopyOnWriteArrayList<>();
    private static final List<SourceHitConfirmationSoundInstance> HIT_VOICES = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> CHANNELS = new CopyOnWriteArrayList<>();
    private static final AtomicInteger ADMISSIONS = new AtomicInteger();
    private static final JsonArray FAILED_LOADS = new JsonArray();
    private static final List<JsonObject> ARTIFACTS = new ArrayList<>();
    private static JsonObject weightedSelection = new JsonObject();
    private static JsonObject first = new JsonObject();
    private static JsonObject recovered = new JsonObject();
    private static JsonObject full = new JsonObject();
    private static JsonObject threadGuards = new JsonObject();
    private static JsonObject cleanupEvidence = new JsonObject();
    private static CompletableFuture<JsonObject> audioProbe;
    private static CompletableFuture<JsonObject> delayedProbe;
    private static CompletableFuture<JsonObject> cleanupProbe;

    private static final Consumer<PlaySoundEvent> ADMISSION = event -> {
        SoundInstance source = event.getOriginalSound();
        if (!active() || !owned(source)) return;
        VOICES.add(source);
        if (source instanceof SourceHitConfirmationSoundInstance hit) HIT_VOICES.add(hit);
        ADMISSIONS.incrementAndGet();
    };

    private static final Consumer<PlaySoundSourceEvent> STATIC = event -> {
        SoundInstance source = event.getSound();
        if (!active() || !VOICES.contains(source)) return;
        JsonObject row = new JsonObject();
        row.addProperty("observedAtNanos", System.nanoTime());
        row.addProperty("voiceIdentity", System.identityHashCode(source));
        row.addProperty("event", source.getLocation().toString());
        row.addProperty("file", source.getSound().getPath().toString());
        row.addProperty("channelPlaying", event.getChannel().playing());
        row.addProperty("pausedByFixture", false);
        if (source instanceof SourceHitConfirmationSoundInstance hit) {
            row.addProperty("caller", hit.sourceEvent().contact().callerUuid().toString());
            row.addProperty("sequence", hit.sourceEvent().contact().sequence());
            row.addProperty("requestedHandle", hit.requestedHandle());
            row.addProperty("handle", hit.handle());
            row.addProperty("slot", hit.sampleSlotIndex());
            row.add("sourceEvent", GSON.toJsonTree(hit.sourceEvent()));
            row.add("preparation", GSON.toJsonTree(hit.preparedSource().observation()));
            row.add("hostObservation", GSON.toJsonTree(hit.preparedSource().hostObservation()));
        } else if (source instanceof SourceAcquiredSoundInstance acquired) {
            row.addProperty("caller", "acquired");
            row.addProperty("handle", acquired.handle());
            row.addProperty("slot", acquired.sampleSlotIndex());
            row.add("sourceEvent", GSON.toJsonTree(acquired.sourceEvent()));
            row.add("preparation", GSON.toJsonTree(acquired.preparedSource().observation()));
            row.add("hostObservation", GSON.toJsonTree(acquired.preparedSource().hostObservation()));
        }
        CHANNELS.add(row);
    };

    private ArenaSoundLoadTransactionClientTest() { }

    public static List<JsonObject> artifacts() {
        return List.copyOf(ARTIFACTS);
    }

    public static void resetForBatch() {
        cleanup();
        stage = ticks = generation = failures = 0;
        ownerId = -1;
        sequence = 0;
        done = false;
        registryRestored = cacheRestored = configurationRestored = false;
        configurationCaptured=cleanupIncomplete=controlledAbortExercised=false;cleanupWaitTicks=0;requestedError="";failureAt=new JsonObject();
        ownerUuid = retainedCaller = fillerCallerOne = fillerCallerTwo = fullDropCaller = threadGuardCaller = null;
        countingEvents = null;
        controlledSound = null;
        validFile = acquiredFile = missingFile = coldGuardFile = null;
        warmedAcquiredFuture = null;
        firstVoice = recoveredVoice = null;
        fullDropObservation = null;
        fullPool = null;
        fullDropAdmissions = fullDropVoices = fullDropChannels = 0;
        audioProbe = delayedProbe = cleanupProbe = null;
        SAVED_REGISTRY.clear();
        SAVED_CACHE.clear();
        OWNED_CALLERS.clear();
        VOICES.clear();
        HIT_VOICES.clear();
        CHANNELS.clear();
        ADMISSIONS.set(0);
        FAILED_LOADS.asList().clear();
        ARTIFACTS.clear();
        weightedSelection = new JsonObject();
        first = new JsonObject();
        recovered = new JsonObject();
        full = new JsonObject();
        threadGuards = new JsonObject();
        cleanupEvidence = new JsonObject();
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/sound2d-load-transaction-") + UUID.randomUUID() + ".json");
        NeoForge.EVENT_BUS.addListener(ADMISSION);
        NeoForge.EVENT_BUS.addListener(STATIC);
        listenersRegistered = true;
    }

    public static Integer tick() {
        if (done) return failures;
        Minecraft mc = Minecraft.getInstance();
        try {
            if(stage==5)return drainAndFinish();
            if (++ticks > 120) throw new IllegalStateException("source2D load transaction timeout stage=" + stage);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload(UNIT, "visual_melee_no_target");
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                next(1);
                return null;
            }
            if (!(mc.player.getVehicle() instanceof UnitEntity owner)
                    || owner.getTestFixtureGeneration() != generation
                    || !owner.hasAppliedUnitDefinition()) return null;
            if (stage == 1) {
                if (ticks < 24) return null;
                prepare(owner);
                runLoadFailureBoundary(owner);
                audioProbe = audioState("failed-load-predecessor");
                next(2);
                return null;
            }
            if (stage == 2) {
                if (!audioProbe.isDone()) return null;
                JsonObject probe = audioProbe.join();
                require(probe.get("firstPlaying").getAsBoolean(), "failed load stopped the actual predecessor channel");
                require(probe.get("playingOwnedVoices").getAsInt() == 1,
                        "failed load changed the actual owned channel count");
                for (var element : FAILED_LOADS) {
                    element.getAsJsonObject().addProperty("predecessorPlayingOnAudioThread", true);
                    element.getAsJsonObject().add("audioProbe", probe.deepCopy());
                }
                runRecoveryFullPoolAndThreadGuards(owner);
                next(3);
                return null;
            }
            if (stage == 3) {
                if (!audioProbe.isDone()) return null;
                JsonObject probe = audioProbe.join();
                finishThreadGuardEvidence(probe);
                delayedProbe = audioState("full-pool-second-audio-executor-fence");
                next(4);
                return null;
            }
            if (stage == 4) {
                if (!delayedProbe.isDone()) return null;
                require(ADMISSIONS.get() == fullDropAdmissions
                                && VOICES.size() == fullDropVoices
                                && CHANNELS.size() == fullDropChannels,
                        "full-pool drop queued a later host retry");
                require(fullPool.equals(SourceSharedSound2D.snapshot()),
                        "full-pool drop changed the bank after two audio-executor fences");
                JsonObject probe = delayedProbe.join();
                require(probe.get("playingOwnedVoices").getAsInt() == 4,
                        "controlled unpaused one-shots ended before the second executor fence");
                require(owner.tickCount>fullDropEntityTick,"no-retry window lacks an actual client entity tick fence");
                full.addProperty("noQueuedRetryWindowTicks", owner.tickCount-fullDropEntityTick);
                full.addProperty("dropEntityTick",fullDropEntityTick);
                full.addProperty("observedEntityTick",owner.tickCount);
                full.addProperty("noQueuedRetryAudioExecutorFences", 2);
                full.addProperty("noQueuedRetry", true);
                full.add("delayedAudioProbe", probe);
                // Deliberately enter the same failure-cleanup path after every
                // source assertion has succeeded. The test passes only if the
                // actual still-playing voices/handles/cache are then reclaimed.
                controlledAbortExercised=true;
                throw new ControlledCleanupAbort();
            }
        } catch (Throwable error) {
            boolean expectedAbort=error instanceof ControlledCleanupAbort&&controlledAbortExercised&&stage==4;
            if(!expectedAbort){
                failures++;
                CapsuleArena.LOGGER.error("[Arena source2D load transaction] stage={} failed",stage,error);
                if(requestedError.isEmpty())requestedError=error.toString();
            } else CapsuleArena.LOGGER.info("[Arena source2D cleanup] entering controlled abort drain with four actual voices");
            if(failureAt.size()==0){
                failureAt.addProperty("stage",stage);failureAt.addProperty("observedAtNanos",System.nanoTime());
                failureAt.addProperty("expectedControlledAbort",expectedAbort);
                failureAt.addProperty("exceptionClass",error.getClass().getName());
                failureAt.add("poolBeforeCleanup",GSON.toJsonTree(SourceSharedSound2D.snapshot()));
                failureAt.addProperty("admissions",ADMISSIONS.get());failureAt.addProperty("channels",CHANNELS.size());
            }
            unregisterListeners();stopOwned();restoreRegistryOverrides();
            next(5);cleanupIncomplete=true;
            return null;
        }
        return null;
    }

    private static void prepare(UnitEntity owner) {
        ownerId = owner.getId();
        ownerUuid = owner.getUUID();
        retainedCaller = UUID.randomUUID();
        fillerCallerOne = UUID.randomUUID();
        fillerCallerTwo = UUID.randomUUID();
        fullDropCaller = UUID.randomUUID();
        threadGuardCaller = UUID.randomUUID();
        OWNED_CALLERS.addAll(List.of(retainedCaller, fillerCallerOne, fillerCallerTwo,
                fullDropCaller, threadGuardCaller));
        originalNeutralVolume = Minecraft.getInstance().options
                .getSoundSourceOptionInstance(SoundSource.NEUTRAL).get();
        configurationCaptured=true;
        SourceHitConfirmationSoundInstance.clearScene();

        var registry = manager().capsulearena$registry();
        saveRegistry(EVENT);
        saveRegistry(COLD_GUARD_EVENT);
        WeighedSoundEvents original = SAVED_REGISTRY.get(EVENT);
        require(original != null, "0126 sound event absent");
        controlledSound = original.getSound(RandomSource.create(0));
        require(controlledSound != null && !controlledSound.shouldStream(), "0126 is not a static source sound");
        validFile = controlledSound.getPath();
        saveCache(validFile);

        WeighedSoundEvents acquired = registry.get(ACQUIRED_EVENT);
        require(acquired != null, "0010 acquired sound event absent");
        Sound acquiredSound = acquired.getSound(RandomSource.create(0));
        require(acquiredSound != null && !acquiredSound.shouldStream(), "0010 acquired cue is not static");
        acquiredFile = acquiredSound.getPath();
        saveCache(acquiredFile);
        warmedAcquiredFuture = engine().capsulearena$buffers().getCompleteBuffer(acquiredFile);
        require(await(warmedAcquiredFuture)!=null, "0010 warm-cache preparation failed");

        countingEvents = new CountingEvents(EVENT, controlledSound);
        registry.put(EVENT, countingEvents);

        Sound coldMissing = missingSound("thread-guard-cold");
        coldGuardFile = coldMissing.getPath();
        saveCache(coldGuardFile);
        require(!bufferCache().containsKey(coldGuardFile), "unique cold guard path was already cached");
        WeighedSoundEvents cold = new WeighedSoundEvents(COLD_GUARD_EVENT, null);
        cold.addSound(coldMissing);
        registry.put(COLD_GUARD_EVENT, cold);
    }

    private static void runLoadFailureBoundary(UnitEntity owner) {
        dispatch(owner, retainedCaller, SOURCE_PATH);
        require(HIT_VOICES.size() == 1 && CHANNELS.size() == 1 && ADMISSIONS.get() == 1,
                "first valid 0126 did not create exactly one actual voice/channel");
        firstVoice = HIT_VOICES.getFirst();
        require(firstVoice.channelStarted() && !firstVoice.retired(), "first valid 0126 did not start unpaused");
        WeighedSoundEvents explicit = firstVoice.resolve(Minecraft.getInstance().getSoundManager());
        var preparation = firstVoice.preparedSource();
        var observation = preparation.observation();
        var host = preparation.hostObservation();
        require(countingEvents.selections.get() == 1, "weighted event selected more than once");
        require(countingEvents.selectedWith == preparation.random(), "prepared random source changed");
        require(explicit == countingEvents && firstVoice.getSound() == controlledSound,
                "explicit resolve changed the prepared event or Sound object");
        require(host != null && host.sameFuture() && host.sameDecodedBuffer() && host.resolvedCalls() == 1,
                "actual SoundEngine did not reuse the prepared cached future/buffer");

        weightedSelection.addProperty("weightedSelections", countingEvents.selections.get());
        weightedSelection.addProperty("selectedSoundIdentity", System.identityHashCode(controlledSound));
        weightedSelection.addProperty("preparedSelectedSoundIdentity", observation.selectedSoundIdentity());
        weightedSelection.addProperty("selectedSoundSameObject", firstVoice.getSound() == controlledSound);
        weightedSelection.addProperty("randomSameObject", countingEvents.selectedWith == preparation.random());
        weightedSelection.addProperty("explicitResolveSameEvents", explicit == countingEvents);
        weightedSelection.addProperty("explicitResolveSameSound", firstVoice.getSound() == controlledSound);
        weightedSelection.add("preparation", GSON.toJsonTree(observation));
        weightedSelection.add("hostObservation", GSON.toJsonTree(host));

        first = voiceEvidence(firstVoice);
        first.add("pool", GSON.toJsonTree(SourceSharedSound2D.snapshot()));
        first.addProperty("actualAdmissions", ADMISSIONS.get());
        first.addProperty("actualChannels", CHANNELS.size());

        Sound missing = missingSound("retained-load");
        missingFile = missing.getPath();
        saveCache(missingFile);
        require(!bufferCache().containsKey(missingFile), "unique missing path was already cached");
        WeighedSoundEvents missingEvents = new WeighedSoundEvents(EVENT, null);
        missingEvents.addSound(missing);
        manager().capsulearena$registry().put(EVENT, missingEvents);

        List<SourceHitSoundPool.Snapshot> before = SourceSharedSound2D.snapshot();
        int beforeAdmissions = ADMISSIONS.get();
        int beforeVoices = VOICES.size();
        int beforeChannels = CHANNELS.size();
        for (int attempt = 1; attempt <= 2; attempt++) {
            long started = System.nanoTime();
            dispatch(owner, retainedCaller, SOURCE_PATH);
            long returned = System.nanoTime();
            Source2DSoundPreparation.Observation failure = Source2DSoundPreparation.lastObservation();
            require(failure != null && failure.disposition().equals("source-buffer-failed"),
                    "missing static file did not fail at the source load phase");
            require(failure.bufferFutureIdentity() != 0 && !failure.failure().isBlank(),
                    "failed source load lacks actual future/error evidence");
            require(before.equals(SourceSharedSound2D.snapshot()), "failed source load changed the four-sample bank");
            require(ADMISSIONS.get() == beforeAdmissions && VOICES.size() == beforeVoices
                            && CHANNELS.size() == beforeChannels,
                    "failed source load entered host admission");
            require(!firstVoice.retired(), "failed source load retired its predecessor");
            JsonObject row = new JsonObject();
            row.addProperty("attempt", attempt);
            row.addProperty("callStartedNanos", started);
            row.addProperty("callReturnedNanos", returned);
            row.addProperty("noPlaySoundEvent", ADMISSIONS.get() == beforeAdmissions);
            row.addProperty("noVoice", VOICES.size() == beforeVoices);
            row.addProperty("noChannel", CHANNELS.size() == beforeChannels);
            row.addProperty("predecessorRetired", firstVoice.retired());
            row.add("poolBefore", GSON.toJsonTree(before));
            row.add("poolAfter", GSON.toJsonTree(SourceSharedSound2D.snapshot()));
            row.add("load", GSON.toJsonTree(failure));
            FAILED_LOADS.add(row);
        }
        int firstFuture = FAILED_LOADS.get(0).getAsJsonObject().getAsJsonObject("load")
                .get("bufferFutureIdentity").getAsInt();
        int secondFuture = FAILED_LOADS.get(1).getAsJsonObject().getAsJsonObject("load")
                .get("bufferFutureIdentity").getAsInt();
        require(firstFuture == secondFuture, "repeat failed load did not reuse the same cached failed future");
        var failedFuture = bufferCache().get(missingFile);
        require(failedFuture != null && failedFuture.isCompletedExceptionally()
                        && System.identityHashCode(failedFuture) == firstFuture,
                "missing path cache does not contain the observed exceptional future");
    }

    private static void runRecoveryFullPoolAndThreadGuards(UnitEntity owner) {
        manager().capsulearena$registry().put(EVENT, SAVED_REGISTRY.get(EVENT));
        dispatch(owner, retainedCaller, SOURCE_PATH);
        require(HIT_VOICES.size() == 2 && CHANNELS.size() == 2 && ADMISSIONS.get() == 2,
                "restored 0126 did not start one new actual voice");
        recoveredVoice = HIT_VOICES.getLast();
        require(recoveredVoice.requestedHandle() == 0, "failed load did not clear the caller's retained handle");
        require(recoveredVoice.handle() != firstVoice.handle()
                        && recoveredVoice.sampleSlotIndex() != firstVoice.sampleSlotIndex(),
                "restored call restarted the old predecessor slot");
        require(!firstVoice.retired(), "restored call retired the old predecessor");
        recovered = voiceEvidence(recoveredVoice);
        recovered.addProperty("predecessorHandle", firstVoice.handle());
        recovered.addProperty("predecessorSlot", firstVoice.sampleSlotIndex());
        recovered.addProperty("predecessorRetired", firstVoice.retired());
        recovered.add("pool", GSON.toJsonTree(SourceSharedSound2D.snapshot()));

        dispatch(owner, fillerCallerOne, SOURCE_PATH);
        dispatch(owner, fillerCallerTwo, SOURCE_PATH);
        require(HIT_VOICES.size() == 4 && CHANNELS.size() == 4 && ADMISSIONS.get() == 4,
                "four controlled unpaused slots did not all start");
        fullPool = SourceSharedSound2D.snapshot();
        require(fullPool.size() == 4 && fullPool.stream().allMatch(SourceHitSoundPool.Snapshot::playing),
                "the source2D bank is not full with four actual channels");
        fullDropAdmissions = ADMISSIONS.get();
        fullDropVoices = VOICES.size();
        fullDropChannels = CHANNELS.size();
        long started = System.nanoTime();
        dispatch(owner, fullDropCaller, SOURCE_PATH);
        long returned = System.nanoTime();
        fullDropObservation = Source2DSoundPreparation.lastObservation();
        fullDropEntityTick=owner.tickCount;
        require(fullDropObservation != null && fullDropObservation.disposition().equals("static-buffer-ready"),
                "full-pool caller did not complete source load before admission");
        require(ADMISSIONS.get() == fullDropAdmissions && VOICES.size() == fullDropVoices
                        && CHANNELS.size() == fullDropChannels,
                "full-pool caller entered host admission");
        require(fullPool.equals(SourceSharedSound2D.snapshot()), "full-pool caller changed the bank");
        full.addProperty("callStartedNanos", started);
        full.addProperty("callReturnedNanos", returned);
        full.addProperty("immediateDrop", true);
        full.addProperty("noPlaySoundEvent", true);
        full.addProperty("noVoice", true);
        full.addProperty("noChannel", true);
        full.add("poolBefore", GSON.toJsonTree(fullPool));
        full.add("poolAfterImmediate", GSON.toJsonTree(SourceSharedSound2D.snapshot()));
        full.add("load", GSON.toJsonTree(fullDropObservation));

        long guardSequence = ++sequence;
        long guardTick = owner.level().getGameTime();
        int admissionsBefore = ADMISSIONS.get();
        int voicesBefore = VOICES.size();
        int channelsBefore = CHANNELS.size();
        List<SourceHitSoundPool.Snapshot> poolBefore = SourceSharedSound2D.snapshot();
        Source2DSoundPreparation.Observation observationBefore = Source2DSoundPreparation.lastObservation();
        audioProbe = new CompletableFuture<>();
        engine().capsulearena$channels().executeOnChannels(channels -> {
            JsonObject result = audioStateOnExecutor("full-pool-and-thread-guards", channels.count());
            JsonArray guards = new JsonArray();
            long hitStarted = System.nanoTime();
            Throwable hitFailure = null;
            try {
                SourceHitConfirmationSoundInstance.receive(new HitConfirmationSoundPayload(
                        ownerId, ownerUuid, ownerId, 41002, guardSequence, guardTick,
                        hitStarted, COLD_GUARD_SOURCE_PATH, false, threadGuardCaller));
            } catch (Throwable failure) {
                hitFailure = failure;
            }
            guards.add(guard("hit-confirmation-cold", hitStarted, System.nanoTime(), hitFailure));

            long acquiredStarted = System.nanoTime();
            Throwable acquiredFailure = null;
            try {
                SourceAcquiredSoundInstance.play(ownerId);
            } catch (Throwable failure) {
                acquiredFailure = failure;
            }
            guards.add(guard("acquired-warm", acquiredStarted, System.nanoTime(), acquiredFailure));
            result.add("guards", guards);
            result.addProperty("admissionsBefore", admissionsBefore);
            result.addProperty("admissionsAfter", ADMISSIONS.get());
            result.addProperty("voicesBefore", voicesBefore);
            result.addProperty("voicesAfter", VOICES.size());
            result.addProperty("channelsBefore", channelsBefore);
            result.addProperty("channelsAfter", CHANNELS.size());
            result.add("poolBefore", GSON.toJsonTree(poolBefore));
            result.add("poolAfter", GSON.toJsonTree(SourceSharedSound2D.snapshot()));
            result.addProperty("preparationObservationIdentityBefore",
                    System.identityHashCode(observationBefore));
            result.addProperty("preparationObservationIdentityAfter",
                    System.identityHashCode(Source2DSoundPreparation.lastObservation()));
            audioProbe.complete(result);
        });
    }

    private static void finishThreadGuardEvidence(JsonObject probe) {
        JsonArray guards = probe.getAsJsonArray("guards");
        require(guards.size() == 2, "two source2D thread guards were not exercised");
        for (var element : guards) {
            JsonObject guard = element.getAsJsonObject();
            require(guard.get("rejected").getAsBoolean()
                            && guard.get("exceptionClass").getAsString().equals(IllegalStateException.class.getName()),
                    "source2D non-client-thread entry was not rejected immediately");
        }
        require(probe.get("admissionsBefore").getAsInt() == probe.get("admissionsAfter").getAsInt()
                        && probe.get("voicesBefore").getAsInt() == probe.get("voicesAfter").getAsInt()
                        && probe.get("channelsBefore").getAsInt() == probe.get("channelsAfter").getAsInt(),
                "thread guard reached host admission");
        require(probe.get("poolBefore").equals(probe.get("poolAfter")),
                "thread guard changed the source2D bank");
        require(probe.get("preparationObservationIdentityBefore").getAsInt()
                        == probe.get("preparationObservationIdentityAfter").getAsInt(),
                "thread guard reached source buffer preparation");
        boolean coldAbsent = !bufferCache().containsKey(coldGuardFile);
        boolean warmSame = bufferCache().get(acquiredFile) == warmedAcquiredFuture
                && warmedAcquiredFuture.isDone() && !warmedAcquiredFuture.isCompletedExceptionally();
        require(coldAbsent, "cold thread guard created a buffer future");
        require(warmSame, "warm thread guard replaced or consumed the cached future");
        require(probe.get("playingOwnedVoices").getAsInt() == 4,
                "thread-guard probe lost an unpaused controlled voice");
        probe.addProperty("coldCacheAbsentAfterGuard", coldAbsent);
        probe.addProperty("warmCacheSameFutureAfterGuard", warmSame);
        threadGuards = probe;
    }

    private static JsonObject guard(String entry, long started, long returned, Throwable failure) {
        JsonObject row = new JsonObject();
        row.addProperty("entry", entry);
        row.addProperty("startedNanos", started);
        row.addProperty("returnedNanos", returned);
        row.addProperty("rejected", failure != null);
        row.addProperty("exceptionClass", failure == null ? "" : failure.getClass().getName());
        row.addProperty("exceptionMessage", failure == null ? "" : String.valueOf(failure.getMessage()));
        return row;
    }

    private static CompletableFuture<JsonObject> audioState(String phase) {
        CompletableFuture<JsonObject> result = new CompletableFuture<>();
        engine().capsulearena$channels().executeOnChannels(channels ->
                result.complete(audioStateOnExecutor(phase, channels.count())));
        return result;
    }

    private static JsonObject audioStateOnExecutor(String phase, long actualHostPlayingOrAllocated) {
        JsonObject row = new JsonObject();
        row.addProperty("phase", phase);
        row.addProperty("observedAtNanos", System.nanoTime());
        row.addProperty("actualHostChannelHandles", actualHostPlayingOrAllocated);
        row.addProperty("firstPlaying", firstVoice != null && firstVoice.channelPlayingOnAudioThread());
        row.addProperty("recoveredPlaying", recoveredVoice != null && recoveredVoice.channelPlayingOnAudioThread());
        row.addProperty("playingOwnedVoices", HIT_VOICES.stream()
                .filter(SourceHitConfirmationSoundInstance::channelPlayingOnAudioThread).count());
        row.addProperty("retiredOwnedVoices", HIT_VOICES.stream()
                .filter(SourceHitConfirmationSoundInstance::retired).count());
        return row;
    }

    private static CompletableFuture<JsonObject> cleanupAudioProbe() {
        require(Minecraft.getInstance().isSameThread(),"cache snapshot requires client thread");
        require(VOICES.stream().noneMatch(Minecraft.getInstance().getSoundManager()::isActive),
                "owned host voice handles still registered before buffer cleanup");
        var discard=new ArrayList<SoundBuffer>();
        // Snapshot the client-owned HashMap here. The audio executor only sees
        // completed buffer objects and uses its current OpenAL context.
        for(var entry:SAVED_CACHE.entrySet()) {
            if(entry.getValue().present())continue;
            CompletableFuture<SoundBuffer> current=bufferCache().get(entry.getKey());
            if(current!=null)require(bufferCache().remove(entry.getKey(),current),"owned buffer cache changed during cleanup snapshot");
            if(current!=null&&current.isDone()&&!current.isCompletedExceptionally()) {
                SoundBuffer buffer=current.getNow(null);if(buffer!=null)discard.add(buffer);
            }
        }
        CompletableFuture<JsonObject> result = new CompletableFuture<>();
        engine().capsulearena$channels().executeOnChannels(channels -> {
            JsonObject row = audioStateOnExecutor("cleanup-fence", channels.count());
            row.addProperty("activeOwnedChannels", HIT_VOICES.stream()
                    .filter(SourceHitConfirmationSoundInstance::channelPlayingOnAudioThread).count());
            int discarded = 0;
            for(SoundBuffer buffer:discard){buffer.discardAlBuffer();discarded++;}
            row.addProperty("newCompletedBuffersDiscarded", discarded);
            row.addProperty("ownedHostVoiceHandlesInactiveBeforeBufferCleanup",true);
            result.complete(row);
        });
        return result;
    }

    private static JsonObject voiceEvidence(SourceHitConfirmationSoundInstance voice) {
        JsonObject row = new JsonObject();
        row.addProperty("voiceIdentity", System.identityHashCode(voice));
        row.addProperty("requestedHandle", voice.requestedHandle());
        row.addProperty("handle", voice.handle());
        row.addProperty("slot", voice.sampleSlotIndex());
        row.addProperty("retired", voice.retired());
        row.addProperty("channelStarted", voice.channelStarted());
        row.addProperty("soundIdentity", System.identityHashCode(voice.getSound()));
        row.add("sourceEvent", GSON.toJsonTree(voice.sourceEvent()));
        row.add("channelStart", GSON.toJsonTree(voice.channelStartObservation()));
        row.add("preparation", GSON.toJsonTree(voice.preparedSource().observation()));
        row.add("hostObservation", GSON.toJsonTree(voice.preparedSource().hostObservation()));
        return row;
    }

    private static void dispatch(UnitEntity owner, UUID caller, String path) {
        SourceHitConfirmationSoundInstance.receive(new HitConfirmationSoundPayload(
                ownerId, ownerUuid, ownerId, 41002, ++sequence,
                owner.level().getGameTime(), System.nanoTime(), path, false, caller));
        // The production listener legitimately completes its start fence before
        // this test's later event listener. Drain the whole event callback before
        // reading counters; never weaken an exactly-one-channel assertion.
        var listenersDone=new CompletableFuture<Boolean>();
        engine().capsulearena$channels().executeOnChannels(ignored->listenersDone.complete(true));
        require(await(listenersDone),"audio listener completion fence failed");
    }
    private static <T>T await(CompletableFuture<T> future) {
        try{return future.get(5,TimeUnit.SECONDS);}
        catch(InterruptedException failure){Thread.currentThread().interrupt();throw new IllegalStateException("test audio fence interrupted",failure);}
        catch(Exception failure){throw new IllegalStateException("test audio fence failed",failure);}
    }

    private static Sound missingSound(String label) {
        return new Sound(ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),
                "test-owned/sound-load-transaction/" + label + "-" + UUID.randomUUID()),
                ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE,
                false, false, 16);
    }

    private static boolean owned(SoundInstance source) {
        if (source instanceof SourceHitConfirmationSoundInstance hit) {
            return hit.sourceEvent() != null
                    && hit.sourceEvent().contact().ownerId() == ownerId
                    && OWNED_CALLERS.contains(hit.sourceEvent().contact().callerUuid());
        }
        return source instanceof SourceAcquiredSoundInstance acquired
                && acquired.sourceEvent().ownerId() == ownerId;
    }

    private static boolean active() {
        return !done && SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""));
    }

    private static SourceSoundManagerTestAccess manager() {
        return (SourceSoundManagerTestAccess) (Object) Minecraft.getInstance().getSoundManager();
    }

    private static SourceSoundEngineTestAccess engine() {
        return (SourceSoundEngineTestAccess) (Object) manager().capsulearena$engine();
    }

    private static Map<ResourceLocation, CompletableFuture<SoundBuffer>> bufferCache() {
        return ((SourceSoundBufferTestAccess) (Object) engine().capsulearena$buffers()).capsulearena$cache();
    }

    private static void saveRegistry(ResourceLocation event) {
        SAVED_REGISTRY.putIfAbsent(event, manager().capsulearena$registry().get(event));
    }

    private static void saveCache(ResourceLocation file) {
        if (SAVED_CACHE.containsKey(file)) return;
        var cache = bufferCache();
        SAVED_CACHE.put(file, new CacheState(cache.containsKey(file), cache.get(file)));
    }

    private static void restoreRegistryOverrides() {
        try {
            if (Minecraft.getInstance().getSoundManager() == null) return;
            for (var entry : SAVED_REGISTRY.entrySet()) {
                if (entry.getValue() == null) manager().capsulearena$registry().remove(entry.getKey());
                else manager().capsulearena$registry().put(entry.getKey(), entry.getValue());
            }
            registryRestored = SAVED_REGISTRY.entrySet().stream().allMatch(entry ->
                    manager().capsulearena$registry().get(entry.getKey()) == entry.getValue());
            configurationRestored = !configurationCaptured||Minecraft.getInstance().options
                    .getSoundSourceOptionInstance(SoundSource.NEUTRAL).get() == originalNeutralVolume;
        } catch (Throwable restoreFailure) {
            CapsuleArena.LOGGER.error("[Arena source2D load transaction] restore failed", restoreFailure);
        }
    }

    private static void stopOwned() {
        for (var voice : HIT_VOICES) voice.retireSource();
        SourceHitConfirmationSoundInstance.clearScene();
    }

    public static void cleanup() {
        unregisterListeners();
        try {
            stopOwned();
        } catch (Throwable ignored) {
        }
        restoreRegistryOverrides();
        // Forced reset must not evict a still-attached AL buffer. Ordinary and
        // failed cases both finish their asynchronous drain before returning.
        cacheRestored=cacheMatchesBaseline();
        cleanupIncomplete=!cacheRestored||VOICES.stream().anyMatch(Minecraft.getInstance().getSoundManager()::isActive);
    }
    private static boolean cacheMatchesBaseline(){
        if(SAVED_CACHE.isEmpty())return true;
        var cache=bufferCache();
        return SAVED_CACHE.entrySet().stream().allMatch(entry->entry.getValue().present()
                ?cache.get(entry.getKey())==entry.getValue().future():!cache.containsKey(entry.getKey()));
    }
    public static boolean cleanupIncomplete(){return cleanupIncomplete;}
    private static Integer drainAndFinish(){
        if(++cleanupWaitTicks>120){
            if(failures==0)failures++;
            requestedError+=(requestedError.isEmpty()?"":"; ")+"owned audio reclamation/cleanup timed out";
            cleanupIncomplete=true;restoreRegistryOverrides();save(false,requestedError);done=true;return failures;
        }
        if(cleanupProbe==null){
            if(VOICES.stream().anyMatch(Minecraft.getInstance().getSoundManager()::isActive))return null;
            cleanupProbe=cleanupAudioProbe();return null;
        }
        if(!cleanupProbe.isDone())return null;
        JsonObject probe=cleanupProbe.join();
        require(probe.get("activeOwnedChannels").getAsInt()==0,"owned channel survived cleanup");
        restoreRegistryOverrides();cacheRestored=cacheMatchesBaseline();
        require(registryRestored&&cacheRestored&&configurationRestored,"registry/cache/configuration did not restore by identity");
        cleanupEvidence=probe;cleanupEvidence.addProperty("registryRestored",registryRestored);
        cleanupEvidence.addProperty("cacheRestored",cacheRestored);cleanupEvidence.addProperty("configurationRestored",configurationRestored);
        cleanupEvidence.addProperty("listenersUnregistered",unregisterListeners());
        cleanupEvidence.addProperty("controlledAbortExercised",controlledAbortExercised);
        cleanupIncomplete=false;save(failures==0,requestedError);done=true;return failures;
    }

    private static boolean unregisterListeners() {
        if (!listenersRegistered) return true;
        NeoForge.EVENT_BUS.unregister(ADMISSION);
        NeoForge.EVENT_BUS.unregister(STATIC);
        listenersRegistered = false;
        return true;
    }

    private static void next(int next) {
        stage = next;
        ticks = 0;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new IllegalStateException(message);
    }

    private static Path root() {
        return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, "."))
                .toAbsolutePath().normalize();
    }

    private static void save(boolean passed, String error) {
        try {
            JsonObject raw = new JsonObject();
            raw.addProperty("schemaVersion", 1);
            raw.addProperty("scenario", SCENARIO);
            raw.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            raw.addProperty("capturedAtUtc", Instant.now().toString());
            raw.addProperty("passed", passed);
            raw.addProperty("error", error);
            raw.addProperty("claimScope",
                    "controlled actual static source2D load-before-select/failure/predecessor/handle/full-bank/thread-guard behavior in one loaded world; not native PCM or natural collision timing");
            JsonObject fixture = new JsonObject();
            fixture.addProperty("unitId", UNIT);
            fixture.addProperty("generation", generation);
            fixture.addProperty("ownerId", ownerId);
            fixture.addProperty("sourcePath", SOURCE_PATH);
            fixture.addProperty("sourceDurationSeconds", 1.938);
            raw.add("fixture", fixture);
            raw.add("weightedSelection", weightedSelection);
            raw.add("first", first);
            raw.add("failedLoads", FAILED_LOADS);
            raw.add("recovered", recovered);
            raw.add("fullPool", full);
            raw.add("threadGuards", threadGuards);
            raw.add("actualChannels", GSON.toJsonTree(CHANNELS));
            raw.add("cleanup", cleanupEvidence);
            raw.add("failureAt",failureAt);
            Files.createDirectories(output.getParent());
            Files.writeString(output, PRETTY.toJson(raw) + "\n");
            JsonObject artifact = new JsonObject();
            artifact.addProperty("path", root().relativize(output).toString().replace('\\', '/'));
            artifact.addProperty("sha256", HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output))));
            artifact.addProperty("kind", "source2d-load-transaction-trace");
            ARTIFACTS.add(artifact);
            CapsuleArena.LOGGER.info(
                    "[Arena source2D load transaction] passed={} controlledFailedLoads={} voices={} channels={} receipt={}",
                    passed, FAILED_LOADS.size(), VOICES.size(), CHANNELS.size(), output);
        } catch (Exception writing) {
            throw new IllegalStateException("source2D load transaction evidence write failed", writing);
        }
    }
}
