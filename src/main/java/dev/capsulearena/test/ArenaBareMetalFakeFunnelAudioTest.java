package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.ModEntities;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.ArenaProjectileRenderer;
import dev.capsulearena.combat.SourceFakeFunnelSpecialRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Isolated production actor renderer + audio-channel check, not original pixel parity. */
public final class ArenaBareMetalFakeFunnelAudioTest {
    public static final String SCENARIO = "runtime_render_fake_funnel_audio";
    // ANI 45868 ends at 20. CFrameEventSys::GetEventFrameList (0x10003A20)
    // clamps its end argument to duration: literal OBS row 25 is unreachable.
    private static final List<Integer> EXPECTED_FRAMES = List.of(8, 10, 12, 14, 16);
    private static final AtomicInteger SOUND_STARTS = new AtomicInteger();
    private static final java.util.Queue<JsonObject> SOUND_PARAMETERS = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private static final java.util.List<JsonObject> ARTIFACTS = new java.util.ArrayList<>();
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    private static final Consumer<PlaySoundSourceEvent> SOUND_LISTENER = event -> {
        if (SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))
                && event.getSound().getLocation().toString().equals((ContentIdentity.namespace()+":"+ContentIdentity.root()+".sfx.0039"))) {
            SOUND_STARTS.incrementAndGet();
            if (event.getSound() instanceof dev.capsulearena.client.audio.SourceObsSoundInstance obs) {
                var parameters = obs.spatialParameters();
                var row = new JsonObject();
                row.addProperty("nearRaw", parameters.nearRaw());
                row.addProperty("farRaw", parameters.farRaw());
                row.addProperty("sourceVolume", parameters.sourceVolume());
                row.addProperty("channelStartNanos",System.nanoTime());
                row.addProperty("channelStartTick",Minecraft.getInstance().level == null ? -1L
                        : Minecraft.getInstance().level.getGameTime());
                row.add("sourceEvent",new GsonBuilder().create().toJsonTree(obs.sourceEvent()));
                row.add("resourceIdentity",new GsonBuilder().create().toJsonTree(obs.resourceIdentity()));
                row.addProperty("sampleSlotIndex",obs.sampleSlotIndex());
                row.addProperty("previousVoicePlayingAtStart",obs.previousVoicePlayingAtStart());
                // The physical slot's stored range at channel start. Register3DSound (0xC4AF40) keeps the
                // previous occupant's volume and min/max distance (+0x18/+0x1C/+0x20) and Play (0xC49F90)
                // applies them; this actor's action sets no distance, so the voice must use the slot's.
                dev.capsulearena.client.audio.SourceObsSoundInstance.samplePoolSnapshot().stream()
                        .filter(slot -> slot.index() == obs.sampleSlotIndex()).findFirst().ifPresent(slot -> {
                            row.addProperty("slotNearRaw", slot.nearRaw());
                            row.addProperty("slotFarRaw", slot.farRaw());
                        });
                SOUND_PARAMETERS.add(row);
            }
        }
    };
    private static int stage;
    private static int ticks;
    private static int generation;
    private static int failures;
    private static int maximumRenderedFrames;
    private static int maximumSoundEvents;
    private static int maximumAttackPoints;
    private static List<Integer> observedSoundFrames = List.of();
    private static boolean listenerRegistered;
    private static boolean finished;
    private static CompletableFuture<Fixture> fixture;

    private ArenaBareMetalFakeFunnelAudioTest() {}

    public static void resetForBatch() {
        if (listenerRegistered) NeoForge.EVENT_BUS.unregister(SOUND_LISTENER);
        listenerRegistered = false;
        stage = ticks = generation = failures = maximumRenderedFrames = 0;
        maximumSoundEvents = maximumAttackPoints = 0;
        observedSoundFrames = List.of();
        SOUND_STARTS.set(0);
        SOUND_PARAMETERS.clear();
        ARTIFACTS.clear();
        finished = false;
        fixture = null;
    }

    public static Integer tick() {
        if (finished) return failures;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        if (++ticks > 240) return fail("timeout stage=" + stage);
        if (stage == 0) {
            SOUND_STARTS.set(0);
            NeoForge.EVENT_BUS.addListener(SOUND_LISTENER);
            listenerRegistered = true;
            var request = new BareMetalCombatFixturePayload("10238", "visual_boost_no_target");
            generation = request.generation();
            PacketDistributor.sendToServer(request);
            stage = 1;
            ticks = 0;
            return null;
        }
        if (stage == 1) {
            if (!(minecraft.player.getVehicle() instanceof UnitEntity owner)
                    || owner.getTestFixtureGeneration() != generation
                    || !owner.hasAppliedUnitDefinition() || ticks < 12) return null;
            minecraft.player.setYRot(0.0f);
            minecraft.player.setXRot(0.0f);
            UUID playerId = minecraft.player.getUUID();
            fixture = new CompletableFuture<>();
            minecraft.getSingleplayerServer().execute(() -> {
                try {
                    var player = minecraft.getSingleplayerServer().getPlayerList().getPlayer(playerId);
                    if (player == null || !(player.getVehicle() instanceof UnitEntity serverOwner)
                            || serverOwner.getTestFixtureGeneration() != generation) {
                        throw new IllegalStateException("fixture owner changed");
                    }
                    var level = serverOwner.level();
                    var target = EntityType.COW.create(level);
                    var proxy = ModEntities.PROJECTILE.get().create(level);
                    if (target == null || proxy == null) throw new IllegalStateException("entity factory");
                    target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000.0);
                    target.setHealth(1000.0f);
                    target.setNoAi(true);
                    target.setNoGravity(true);
                    Vec3 origin = serverOwner.getSourceCombatOrigin().add(0.0, 0.0, 8.0);
                    target.setPos(origin);
                    target.addTag("arena_bare_metal_fixture");
                    if (!level.addFreshEntity(target)) throw new IllegalStateException("target spawn");
                    serverOwner.setSourceAttackRandomSeedForTest(1);
                    proxy.configureFakeFunnelPresentation(serverOwner,
                            serverOwner.getAttackFSM().getWeaponSlot(3), origin,
                            new Vec3(0.0, 0.0, 1.0), target.getId(), 1,
                            SourceFakeFunnelSpecialRegistry.forWeapon(46027));
                    proxy.addTag("arena_bare_metal_fixture");
                    if (!level.addFreshEntity(proxy)) throw new IllegalStateException("actor spawn");
                    fixture.complete(new Fixture(proxy.getId(), target.getId(), target.getHealth()));
                } catch (Throwable error) {
                    fixture.completeExceptionally(error);
                }
            });
            stage = 2;
            ticks = 0;
            return null;
        }
        if (!fixture.isDone()) return null;
        if (fixture.isCompletedExceptionally()) return fail("server fixture failed");
        Fixture active = fixture.join();
        if (minecraft.level.getEntity(active.actorId()) instanceof ArenaProjectileEntity proxy) {
            maximumRenderedFrames = Math.max(maximumRenderedFrames, proxy.getClientRenderedFrames());
            maximumSoundEvents = Math.max(maximumSoundEvents,
                    ArenaProjectileRenderer.sourceActorSoundEvents(proxy.getId()));
            maximumAttackPoints = Math.max(maximumAttackPoints,
                    proxy.getSourceFakeFunnelVisualAttackCount());
            observedSoundFrames = ArenaProjectileRenderer.sourceActorSoundFrames(proxy.getId());
        }
        // Observe past the last source event and audio-thread scheduling, so a
        // duplicated first pulse cannot be hidden by an early success.
        if (ticks < 80) return null;
        var target = minecraft.level.getEntity(active.targetId());
        if (!(target instanceof net.minecraft.world.entity.LivingEntity living)
                || living.getHealth() != active.initialHealth()) {
            return fail("presentation actor changed target health");
        }
        if (maximumRenderedFrames == 0 || maximumAttackPoints != EXPECTED_FRAMES.size()
                || maximumSoundEvents != EXPECTED_FRAMES.size()
                || SOUND_STARTS.get() != EXPECTED_FRAMES.size()
                || SOUND_PARAMETERS.size() != EXPECTED_FRAMES.size()
                || SOUND_PARAMETERS.stream().anyMatch(row -> !row.has("slotNearRaw")
                        || row.get("nearRaw").getAsFloat() != row.get("slotNearRaw").getAsFloat()
                        || row.get("farRaw").getAsFloat() != row.get("slotFarRaw").getAsFloat()
                        || row.get("previousVoicePlayingAtStart").getAsBoolean()
                        || !row.has("resourceIdentity") || row.get("resourceIdentity").isJsonNull())
                || SOUND_PARAMETERS.stream().map(row -> row.getAsJsonObject("resourceIdentity")
                        .get("allocationId").getAsLong()).distinct().count() != 1
                || !observedSoundFrames.equals(EXPECTED_FRAMES)) {
            return fail("rendered=" + maximumRenderedFrames + " pulses=" + maximumAttackPoints
                    + " OBS sounds=" + maximumSoundEvents + " audio starts=" + SOUND_STARTS.get()
                    + " frames=" + observedSoundFrames + " channels=" + SOUND_PARAMETERS.size()
                    + " ranges=" + SOUND_PARAMETERS.stream().map(row -> row.get("nearRaw").getAsFloat()
                            + "/" + row.get("farRaw").getAsFloat()).toList()
                    + " slotRanges=" + SOUND_PARAMETERS.stream().map(row -> !row.has("slotNearRaw") ? "absent"
                            : row.get("slotNearRaw").getAsFloat() + "/" + row.get("slotFarRaw").getAsFloat()).toList()
                    + " previousPlaying=" + SOUND_PARAMETERS.stream().map(row ->
                            row.get("previousVoicePlayingAtStart").getAsBoolean()).toList()
                    + " allocations=" + SOUND_PARAMETERS.stream().map(row -> row.has("resourceIdentity")
                            && !row.get("resourceIdentity").isJsonNull()
                            ? row.getAsJsonObject("resourceIdentity").get("allocationId").getAsLong() : -1L).toList());
        }
        if (minecraft.level.getEntity(active.actorId()) == null
                && dev.capsulearena.client.audio.SourceObsSoundInstance.trackedResourceCount(active.actorId()) != 0) {
            return fail("removed actor retained OBS sound resource aliases");
        }
        // The host's sound thread may open two voices of adjacent pulses in either order;
        // the original fixes each event's dispatch frame, so channels are compared in that order.
        var channelFrames = new java.util.ArrayList<Integer>();
        for (var row : SOUND_PARAMETERS) {
            if (!row.has("sourceEvent") || row.get("sourceEvent").isJsonNull())
                return fail("actor channel has no original OBS event provenance");
            var p = row.getAsJsonObject("sourceEvent");
            int frame = p.get("sourceFrame").getAsInt();
            if (p.get("entityId").getAsInt() != active.actorId()
                    || !p.get("producer").getAsString().equals("actor-obs")
                    || p.get("previousFrame").getAsInt() >= frame || p.get("currentFrame").getAsInt() < frame
                    || row.get("channelStartNanos").getAsLong() < p.get("dispatchNanos").getAsLong())
                return fail("actor channel owner/crossed event window differs: " + row);
            channelFrames.add(frame);
        }
        var dispatched = channelFrames.stream().sorted().toList();
        if (!dispatched.equals(EXPECTED_FRAMES)) return fail("actual channel source frames=" + channelFrames);
        return finish();
    }

    private static Integer fail(String reason) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalFakeFunnelAudioTest] {}", reason);
        return finish();
    }

    private static Integer finish() {
        if (finished) return failures;
        finished = true;
        if (listenerRegistered) {
            NeoForge.EVENT_BUS.unregister(SOUND_LISTENER);
            listenerRegistered = false;
        }
        try {
            Minecraft minecraft = Minecraft.getInstance();
            var directory = minecraft.gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests"));
            Files.createDirectories(directory);
            String name = "fake-funnel-audio-" + UUID.randomUUID();
            var imagePath = directory.resolve(name + ".png");
            try (var image = Screenshot.takeScreenshot(minecraft.getMainRenderTarget())) {
                image.writeToFile(imagePath);
            }
            JsonObject receipt = new JsonObject();
            receipt.addProperty("scenario", SCENARIO);
            receipt.addProperty("sessionId",System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("capturedAtUtc",java.time.Instant.now().toString());
            receipt.addProperty("audioDispatchPolicy","immediate-ordered-crossed-OBS-window-no-future-wall-clock-delay");
            receipt.addProperty("weaponId", 46027);
            receipt.addProperty("actorModel", "6759");
            receipt.addProperty("renderedFrames", maximumRenderedFrames);
            receipt.addProperty("sourceAttackPoints", maximumAttackPoints);
            receipt.addProperty("obsSoundEvents", maximumSoundEvents);
            receipt.addProperty("audioChannelStarts", SOUND_STARTS.get());
            var parameterRows = new com.google.gson.JsonArray(); SOUND_PARAMETERS.forEach(parameterRows::add);
            receipt.add("actualObsAudioChannelParameters", parameterRows);
            if (fixture != null && fixture.isDone() && !fixture.isCompletedExceptionally()) {
                receipt.addProperty("actorRemovedAtObservationEnd", minecraft.level.getEntity(fixture.join().actorId()) == null);
                receipt.addProperty("remainingActorSoundResourceAliases", dev.capsulearena.client.audio.SourceObsSoundInstance
                        .trackedResourceCount(fixture.join().actorId()));
            }
            var gson = new GsonBuilder().setPrettyPrinting().create();
            receipt.add("soundFrames", gson.toJsonTree(observedSoundFrames));
            receipt.add("expectedReachableFrames", gson.toJsonTree(EXPECTED_FRAMES));
            receipt.add("literalObsFrames", gson.toJsonTree(List.of(8, 10, 12, 14, 16, 25)));
            receipt.addProperty("animationTerminalFrame", 20);
            receipt.addProperty("sourceRule", "zoa_obs.dll 0x10003A20 clamps events to animation duration");
            receipt.addProperty("passed", failures == 0);
            receipt.addProperty("scope", "isolated actual-client actor/render/audio; not input or original-pixel parity");
            receipt.addProperty("reviewImage", imagePath.getFileName().toString());
            receipt.addProperty("reviewImageSha256", HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(imagePath))));
            var receiptPath=directory.resolve(name + ".json");
            Files.writeString(receiptPath,
                    new GsonBuilder().setPrettyPrinting().create().toJson(receipt) + "\n");
            for (var path : List.of(receiptPath,imagePath)) {
                var artifact=new JsonObject();artifact.addProperty("path",path.toAbsolutePath().normalize().toString());
                artifact.addProperty("sha256",HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
                ARTIFACTS.add(artifact);
            }
            CapsuleArena.LOGGER.info("[Arena fake funnel audio] {}", receipt);
        } catch (Exception error) {
            failures++;
            CapsuleArena.LOGGER.error("[ArenaBareMetalFakeFunnelAudioTest] cannot save evidence", error);
        }
        return failures;
    }

    private record Fixture(int actorId, int targetId, float initialHealth) {}
}
