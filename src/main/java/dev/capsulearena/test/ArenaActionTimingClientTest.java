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
import dev.capsulearena.combat.*;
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

/** Natural initial cannon/scoped shots: real key/packet, authoritative clock,
 * actual renderer and audio channel. Later native factory pulses/ammo are NOT
 * proved by this initial-release gate. No original scene/PCM/pixel claim. */
public final class ArenaActionTimingClientTest {
    public static final String SCENARIO = "runtime_render_action_timing";
    private record Sample(long gameTick, AttackState state, String token, int duration, int remaining,
            int releaseTick, String releaseProducer, int releases, float initialRate, int sourceFrames,
            SourceActionTiming.Plan plan, int sourceUpdates) { }
    private static final List<JsonObject> ARTIFACTS = new ArrayList<>(), FRAMES = new ArrayList<>(), SAMPLES = new ArrayList<>(), PHASES = new ArrayList<>();
    private static final List<JsonObject> CHANNELS = new CopyOnWriteArrayList<>();
    private static final List<JsonObject> RELEASE_POSES = new CopyOnWriteArrayList<>(), ENTITY_BIRTHS = new CopyOnWriteArrayList<>();
    private static int phaseIndex, stage, ticks, generation, ownerId = -1, failures, beforeReleases;
    private static boolean done, drawn, attackSeen;
    private static String phase = "", renderFailure = "";
    private static CompletableFuture<Sample> pending;
    private static Sample activeClock, firstRelease;
    private static final Set<UUID> PROJECTILE_BIRTHS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static Path output;
    private static final Consumer<PlaySoundSourceEvent> AUDIO = event -> {
        if (!active() || !(event.getSound() instanceof SourceObsSoundInstance sound) || sound.sourceEvent() == null
                || sound.sourceEvent().entityId() != ownerId || !sound.sourceEvent().producer().equals("attack-obs")) return;
        var gson = new GsonBuilder().create();var row = new JsonObject();row.addProperty("phase", phase);
        row.add("sourceEvent", gson.toJsonTree(sound.sourceEvent()));row.add("start", gson.toJsonTree(sound.channelStartObservation()));
        row.addProperty("playing", sound.channelPlayingOnAudioThread());CHANNELS.add(row);
    };
    private static final Consumer<net.neoforged.neoforge.event.entity.EntityJoinLevelEvent> BIRTH = event -> {
        if (!active() || !(event.getEntity() instanceof ArenaProjectileEntity projectile)
                || !(projectile.getOwner() instanceof UnitEntity g) || g.getId() != ownerId) return;
        var gson = new GsonBuilder().create(); var row = new JsonObject();
        row.addProperty("phase", phase); row.addProperty("uuid", projectile.getUUID().toString());
        row.addProperty("entity", projectile.getId()); row.addProperty("owner", ownerId);
        row.addProperty("client", event.getLevel().isClientSide());
        row.addProperty("gameTick", event.getLevel().getGameTime());
        row.add("position", gson.toJsonTree(projectile.position())); ENTITY_BIRTHS.add(row);
    };
    /** Read-only source-selection observation. Never injects a pose or changes input/timing. */
    public static void observeOrdinaryReleaseSelection(UnitEntity g, int slot, int member, String node,
            SourceActionTiming.Message message, SourceOrdinaryRangedPose.Sample cpuPose,
            SourceHardpointSnapshot bank, net.minecraft.world.phys.Vec3 selected) {
        ArenaRangedInitClientTest.observeOrdinaryReleaseSelection(
                g, slot, member, node, message, cpuPose, bank, selected);
        if (!active() || phaseIndex != 0 || g.getId() != ownerId) return;
        var gson = new GsonBuilder().create(); var row = new JsonObject();
        row.addProperty("phase", phase); row.addProperty("owner", g.getId()); row.addProperty("form", g.getUnitId());
        row.addProperty("slot", slot); row.addProperty("member", member); row.addProperty("node", node);
        row.addProperty("serverTick", g.level().getGameTime());
        row.addProperty("producer", cpuPose == null ? "renderer-transport" : "current-message-cpu");
        row.add("message", gson.toJsonTree(message)); row.add("cpuPose", gson.toJsonTree(cpuPose));
        row.add("transportPose", gson.toJsonTree(bank)); row.add("ownerPosition", gson.toJsonTree(g.position()));
        row.add("selectedOrigin", gson.toJsonTree(selected)); RELEASE_POSES.add(row);
    }
    private ArenaActionTimingClientTest() { }
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static void resetForBatch() {
        cleanup();phaseIndex = stage = ticks = generation = failures = beforeReleases = 0;ownerId = -1;
        done = drawn = attackSeen = false;phase = renderFailure = "";pending = null;activeClock = firstRelease = null;
        ARTIFACTS.clear();FRAMES.clear();SAMPLES.clear();PHASES.clear();CHANNELS.clear();
        PROJECTILE_BIRTHS.clear(); RELEASE_POSES.clear(); ENTITY_BIRTHS.clear();
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/action-timing-") + UUID.randomUUID() + ".json");
        NeoForge.EVENT_BUS.addListener(AUDIO); NeoForge.EVENT_BUS.addListener(BIRTH);
    }
    public static void cleanup() { ArenaRuntimeTests.releasePrimaryAttack();ArenaKeyboardFixture.scope(false);NeoForge.EVENT_BUS.unregister(AUDIO);NeoForge.EVENT_BUS.unregister(BIRTH); }
    private static String unitId() { return phaseIndex == 0 ? "10004" : "10002"; }
    private static AttackState attackState() { return phaseIndex == 0 ? AttackState.RANGE_ATTACK : AttackState.SNIPER_ATTACK; }
    private static String token() { return phaseIndex == 0 ? "range_fire" : "snipe_fire"; }
    private static String name() { return phaseIndex == 0 ? "cannon-native-first-point" : "unit10002-sniper-rate-three"; }
    private static void next(int value) { stage = value;ticks = 0; }
    private static UnitEntity owner() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity g && g.getTestFixtureGeneration() == generation ? g : null;
    }
    public static Integer tick() {
        if (done) return failures;
        try {
            if (!renderFailure.isEmpty()) throw new IllegalStateException(renderFailure);
            if (++ticks > 400) throw new IllegalStateException("action timing timeout phase=" + phaseIndex + " stage=" + stage);
            if (stage == 0) {
                phase = "";pending = null;activeClock = firstRelease = null;attackSeen = false;
                PROJECTILE_BIRTHS.clear();
                var request = new BareMetalCombatFixturePayload(unitId(), "named_missile_miss");generation = request.generation();
                PacketDistributor.sendToServer(request);next(1);return null;
            }
            var g = owner();if (g == null) return null;ownerId = g.getId();
            if (stage == 1) {
                if (!unitId().equals(g.getUnitId()) || !g.hasAppliedUnitDefinition() || ticks < 12
                        || !unitId().equals(UnitMeshRenderer.lastResolvedBodyUnit(ownerId))) return null;
                // Immutable asset warm-up before the action, not a changed pose
                // or a forged source command. Short 3x clips still need draw evidence.
                var ani = g.getUnitDefinition().getCombatWeapon(2).getAnimations().get(token());
                require(ArenaAnimationManager.getClip(ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(), (ContentIdentity.root()+"/animations/") + ani + ".ani")) != null,
                        "literal firing clip not ready");
                ArenaKeyboardFixture.tapSlot(2);next(2);return null;
            }
            if (stage == 2) {
                if (g.getWeaponSlot() != 2 || g.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 8) return null;
                if (phaseIndex == 1) { ArenaKeyboardFixture.tapScope();next(3); } else next(4);
                return null;
            }
            if (stage == 3) {
                if (!g.isSourceCameraScoped() || g.getSyncedAttackFsmState() != AttackState.SNIPING || ticks < 50) return null;
                next(4);return null;
            }
            var sample = poll(g);if (sample == null) return null;
            if (stage == 4) {
                beforeReleases = sample.releases();phase = name();ArenaRuntimeTests.pressPrimaryAttack(1);next(5);return null;
            }
            var gson = new GsonBuilder().create();var row = new JsonObject();row.addProperty("phase", phase);
            row.addProperty("owner", ownerId);row.add("server", gson.toJsonTree(sample));SAMPLES.add(row);
            if (sample.state() == attackState()) {
                attackSeen = true;if (activeClock == null) activeClock = sample;
                if (sample.releases() == beforeReleases) require(sample.remaining() > sample.duration() - sample.releaseTick(), "source release was missed after its due tick");
            }
            if (sample.releases() > beforeReleases && firstRelease == null) firstRelease = sample;
            if (!attackSeen || activeClock == null || firstRelease == null || ticks < 25 || sample.state() == attackState()) return null;
            require(sample.releases() == beforeReleases + 1, "initial-release scope duplicated/lost a shot");
            require(activeClock.plan() != null && activeClock.releaseTick() == activeClock.plan().firstFactoryTick20()
                            && activeClock.duration() == activeClock.plan().durationTicks20()
                            && activeClock.releaseProducer().equals("source-ThisEvent-message-first-factory-time"), "actual server did not use source controls");
            long frameCount = FRAMES.stream().filter(f -> phase.equals(f.get("phase").getAsString())).count();
            require(frameCount >= 3, "natural actual-world render window missing");
            long clockFrames = FRAMES.stream().filter(f -> phase.equals(f.get("phase").getAsString()) && f.has("singleActionClock")).count();
            long lateFrames = FRAMES.stream().filter(f -> phase.equals(f.get("phase").getAsString()) && f.has("singleActionClock")
                    && f.getAsJsonObject("singleActionClock").get("replicatedUpdates").getAsInt() >= 6).count();
            require(clockFrames >= 3 && lateFrames >= 2, "actual replicated ordinary action clock window missing");
            require(CHANNELS.stream().anyMatch(c -> phase.equals(c.get("phase").getAsString()) && c.get("playing").getAsBoolean()), "natural shot never started an actual OBS audio channel");
            if (phaseIndex == 0) {
                require(RELEASE_POSES.size() == 1 && "current-message-cpu".equals(RELEASE_POSES.getFirst().get("producer").getAsString()),
                        "natural cannon release did not consume its current source-message node pose");
                var born = ENTITY_BIRTHS.stream().filter(b -> phase.equals(b.get("phase").getAsString())).toList();
                require(born.stream().filter(b -> !b.get("client").getAsBoolean()).count() == 1
                                && born.stream().filter(b -> b.get("client").getAsBoolean()).count() == 1,
                        "natural cannon needs exactly one server birth and its real client spawn");
            }
            var result = new JsonObject();result.addProperty("id", phase);result.addProperty("unit", unitId());result.addProperty("owner", ownerId);
            result.add("activeClock", gson.toJsonTree(activeClock));result.add("firstObservedRelease", gson.toJsonTree(firstRelease));
            result.addProperty("actualInitialReleases", sample.releases() - beforeReleases);result.addProperty("worldFrames", frameCount);PHASES.add(result);
            result.addProperty("singleActionClockFrames",clockFrames);result.addProperty("lateSnapshotClockFrames",lateFrames);
            if (++phaseIndex < 2) { ArenaKeyboardFixture.scope(false);next(0);return null; }
            save(true, "");cleanup();done = true;return 0;
        } catch (Throwable error) { failures++;save(false, error.toString());cleanup();done = true;return failures; }
    }
    private static Sample poll(UnitEntity g) {
        if (pending != null) { if (!pending.isDone()) return null;var result = pending.join();pending = null;return result; }
        pending = new CompletableFuture<>();var future = pending;UUID uuid = g.getUUID();
        var server = Minecraft.getInstance().getSingleplayerServer();server.execute(() -> {
            try {
                var owner = (UnitEntity) server.overworld().getEntity(uuid);var attack = owner.getAttackFSM();
                for (var projectile : server.overworld().getEntitiesOfClass(ArenaProjectileEntity.class,
                        owner.getBoundingBox().inflate(180), p -> p.getOwner() == owner))
                    PROJECTILE_BIRTHS.add(projectile.getUUID());
                future.complete(new Sample(owner.level().getGameTime(), attack.getCurrentState(), attack.getActiveAnimationToken(),
                        attack.getActiveAnimationDurationTicks(), attack.getAttackTimer(), attack.getActiveReleaseTick(),
                        attack.getActiveReleaseTimingProducer(), PROJECTILE_BIRTHS.size(), attack.getActivePlaybackRate(),
                        attack.getWeaponSlot(2).getSourceAnimationFrames(token()), attack.getActiveSourceActionTiming(),attack.getOwnerAxisActionSourceUpdate()));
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
            var gson = new GsonBuilder().create();var row = new JsonObject();row.addProperty("phase", phase);row.addProperty("frame", FRAMES.size());
            row.addProperty("owner", ownerId);row.addProperty("unit", g.getUnitId());row.addProperty("actualBody", UnitMeshRenderer.lastResolvedBodyUnit(ownerId));
            var dispatch = UnitMeshRenderer.lastObsDispatch(g);row.addProperty("action", dispatch == null ? "" : dispatch.action());
            row.addProperty("sourceFrame", UnitMeshRenderer.lastRenderedAnimationFrame(ownerId));row.addProperty("consumedRate", UnitMeshRenderer.lastRenderedAnimationRate(ownerId));
            row.addProperty("releaseTelemetry", g.getWeaponSoundSequence());row.addProperty("attackState", g.getSyncedAttackFsmState().name());
            row.addProperty("clientGameTick",g.level().getGameTime());row.addProperty("actionSequence",g.getCombatActionSequence());
            var clock=UnitMeshRenderer.singleActionClock(g);
            if(clock!=null&&clock.renderTick()==g.level().getGameTime()&&g.getSyncedAttackFsmState()==attackState()){
                var slot=g.getAttackFSM().getWeaponSlot(2);
                var plan=slot.getSourceSingleActionDrawTiming(g.getCombatPlaybackToken(),g.getSourceCombatPlaybackEntryRate());
                require(plan!=null,"actual single-action plan absent");
                require(Math.abs(g.getSourceCombatAnimationPlaybackRate()-g.getSourceCombatPlaybackEntryRate())<1e-6,
                        "fresh logical action rate was aliased to its live OBS raw-slot rate");
                require(Math.abs(clock.sampledFrame()-plan.delayedFrameAtSourceUpdates(clock.drawSourceUpdates()))<1e-4,
                        "actual draw sampled a different source frame");
                require(clock.retainedPredictionLead()?clock.actualFrame()>=clock.sampledFrame():Math.abs(clock.actualFrame()-clock.sampledFrame())<1e-4,
                        "actual primary did not consume the replicated sample/prediction floor");
                row.add("singleActionClock",gson.toJsonTree(clock));
                row.addProperty("logicalEntryRate",g.getSourceCombatAnimationPlaybackRate());
                row.addProperty("rawEntryRate",g.getSourceCombatPlaybackEntryRate());
                row.addProperty("liveRawRate",g.getSourceCombatPlaybackRate());
            }
            row.add("playback", gson.toJsonTree(UnitMeshRenderer.modelPlaybackSnapshot(g, g.getUnitId())));
            row.add("camera", gson.toJsonTree(camera.getPosition()));row.add("view", gson.toJsonTree(view.get(new float[16])));row.add("projection", gson.toJsonTree(projection.get(new float[16])));
            row.addProperty("framebuffer", root().relativize(file).toString().replace('\\', '/'));FRAMES.add(row);artifact(file, "actual-action-timing-world-frame");
        } catch (Exception error) { renderFailure = "action timing completed-world capture: " + error; }
    }
    private static void save(boolean passed, String error) {
        try {
            var gson = new GsonBuilder().setPrettyPrinting().create();var row = new JsonObject();
            row.addProperty("scenario", SCENARIO);row.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));row.addProperty("capturedAtUtc", Instant.now().toString());
            row.addProperty("passed", passed);row.addProperty("error", error);row.addProperty("renderFailure", renderFailure);
            row.add("phases", gson.toJsonTree(PHASES));row.add("samples", gson.toJsonTree(SAMPLES));row.add("worldFrames", gson.toJsonTree(FRAMES));row.add("actualObsChannels", gson.toJsonTree(CHANNELS));
            row.add("ordinaryReleasePoses", gson.toJsonTree(RELEASE_POSES)); row.add("actualProjectileBirths", gson.toJsonTree(ENTITY_BIRTHS));
            row.addProperty("scope", "natural initial cannon/scoped release, server controls, actual world renderer/audio; not later native pulses/ammo/7-8 factory modes/whole original scene or pixels");
            row.addProperty("releaseObservation", "unique actual server ArenaProjectileEntity UUID births; not the deliberately excluded scoped sound telemetry counter");
            Files.createDirectories(output.getParent());Files.writeString(output, gson.toJson(row) + "\n");artifact(output, "natural-action-timing-trace");
        } catch (Exception writing) { throw new IllegalStateException("action timing evidence persistence", writing); }
    }
    private static void artifact(Path path, String kind) throws Exception {
        var row = new JsonObject();row.addProperty("kind", kind);row.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
        row.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));ARTIFACTS.add(row);
    }
    private static void require(boolean value, String text) { if (!value) throw new IllegalStateException(text); }
    private static Path root() { return Path.of(System.getProperty("capsulearena.tests.projectRoot", ".")).toAbsolutePath(); }
}
