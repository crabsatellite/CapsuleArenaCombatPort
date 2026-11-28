package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Every actual world-render frame, one client/world. Bounded PNG ZIPs, never raw-video disk fallback.
 * Exact gate scope: real R with explicitly prepared source HP/ammo admission conditions; not original pixels. */
public final class ArenaTransformWindowCorpusTest {
    public static final String SCENARIO = "runtime_render_transform_full_windows";
    private static final int CORPUS_EDGES = 324, MAX_EDGE_FRAMES = 1024, MAX_TOTAL_FRAMES = 100_000;
    private static final long MAX_CAPTURE_BYTES = 4L * 1024 * 1024 * 1024;
    private record Edge(String source, String target, String carrier, String action, String animationId,
                        int duration, int condition, boolean earlyCommit) {}
    private static final List<Edge> EDGES = new ArrayList<>();
    private static final List<JsonObject> ARTIFACTS = new ArrayList<>();
    private static JsonArray windows, errors, frames;
    private static int edgeIndex, ticks, generation, entityId, failures, totalFrames, animationDraws, baselineFrames, recoveryFrames;
    private static int missingProductionFrames, completedEdges;
    private static long worldFrame, captureBytes;
    private static boolean done, captureActive, requestSent, observedTransform, requestAccepted;
    private static boolean includeReturnBanks;
    private static CompletableFuture<Boolean> prepared;
    private static Path output, archivePath;
    private static ZipOutputStream archive;
    private static JsonObject pending;
    private static UUID ownerUuid;
    private static final Set<Integer> particleDraws = new LinkedHashSet<>(), sourceFramesSeen = new LinkedHashSet<>();

    private ArenaTransformWindowCorpusTest() {}
    public static void resetForBatch() {
        EDGES.clear(); ARTIFACTS.clear(); windows = new JsonArray(); errors = new JsonArray();
        for (var profile : dev.capsulearena.combat.SourceTransformActionTimeline.profiles().values()) {
            if (profile.bank() != 0) continue;
            var definition=UnitRegistry.getUnit(profile.source());
            var t=definition==null?null:definition.getTransformation();
            if(t==null||UnitRegistry.getUnit(profile.target())==null)continue;
            EDGES.add(new Edge(profile.source(),profile.target(),profile.carrier(),profile.action(),profile.animation(),
                    profile.durationTicks20(1.0f),t.getTargetRequestConditionRaw(),true));
        }
        EDGES.sort(Comparator.comparing(Edge::source).thenComparing(Edge::target));
        if (EDGES.size() != CORPUS_EDGES) throw new IllegalStateException(
                "resolved constructor-bank transform edge count=" + EDGES.size() + " expected="+CORPUS_EDGES);
        String selection = System.getenv("ARENA_TRANSFORM_WINDOW_SOURCES");
        if (selection != null && !selection.isBlank()) {
            var requested = new LinkedHashSet<>(Arrays.asList(selection.split(",")));
            var known = new HashSet<>(EDGES.stream().map(Edge::source).toList());
            if (!known.containsAll(requested)) throw new IllegalArgumentException("unknown subset transform source");
            EDGES.removeIf(e -> !requested.contains(e.source()));
        }
        includeReturnBanks="true".equals(System.getenv("ARENA_TRANSFORM_WINDOW_RETURN_BANKS"));
        if(includeReturnBanks){
            var roundtrip=new ArrayList<Edge>();
            for(var edge:EDGES){
                roundtrip.add(edge);
                var back=dev.capsulearena.combat.SourceTransformActionTimeline.get(edge.target(),true);
                var target=UnitRegistry.getUnit(edge.target());var transform=target==null?null:target.getTransformation();
                if(back!=null&&transform!=null&&edge.source().equals(transform.getTargetUnitId())&&edge.source().equals(back.target()))
                    roundtrip.add(new Edge(back.source(),back.target(),back.carrier(),back.action(),back.animation(),
                            back.durationTicks20(1.0f),transform.getTargetRequestConditionRaw(),false));
            }
            EDGES.clear();EDGES.addAll(roundtrip);
        }
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/transform-windows-") + UUID.randomUUID());
        edgeIndex = ticks = generation = entityId = failures = totalFrames = completedEdges = missingProductionFrames = 0;
        worldFrame = captureBytes = 0; done = captureActive = requestSent = observedTransform = requestAccepted = false;
        prepared = null; ownerUuid = null; pending = null; archive = null;
    }
    public static Integer tick() {
        if (done) return failures;
        var mc = Minecraft.getInstance();
        try {
            if (failures > 0 || edgeIndex >= EDGES.size()) return finish();
            Edge edge = EDGES.get(edgeIndex);
            if (++ticks > 240) throw new IllegalStateException("edge timeout " + key(edge));
            if (generation == 0) {
                var fixture = new BareMetalCombatFixturePayload(edge.source(), "visual_melee_no_target");
                generation = fixture.generation(); PacketDistributor.sendToServer(fixture); return null;
            }
            var owner = current();
            if (owner == null || owner.getTestFixtureGeneration() != generation || !owner.hasAppliedUnitDefinition()) return null;
            if (ownerUuid == null) { ownerUuid = owner.getUUID(); entityId = owner.getId(); }
            if (!ownerUuid.equals(owner.getUUID())) throw new IllegalStateException("window owner replaced mid-edge");
            if (prepared == null) {
                UUID player = mc.player.getUUID(); prepared = new CompletableFuture<>();
                mc.getSingleplayerServer().execute(() -> {
                    try {
                        var serverPlayer = mc.getSingleplayerServer().getPlayerList().getPlayer(player);
                        if (serverPlayer == null || !(serverPlayer.getVehicle() instanceof UnitEntity g)
                                || g.getTestFixtureGeneration() != generation) throw new IllegalStateException("condition fixture changed");
                        prepareConditionServer(g, edge.condition()); prepared.complete(true);
                    } catch (Throwable error) { prepared.completeExceptionally(error); }
                });
                return null;
            }
            if (!prepared.isDone()) return null;
            prepared.join();
            if (!captureActive) {
                if (!edge.source().equals(owner.getUnitId()) || !owner.isSourceTransformInputReady() || ticks < 12
                        || !edge.source().equals(UnitMeshRenderer.lastResolvedBodyUnit(entityId))) return null;
                beginWindow(edge); return null;
            }
            if (!requestSent && baselineFrames >= 2) {
                requestSent = true;
                int key = dev.capsulearena.client.ClientSetup.TRANSFORM_KEY.getKey().getValue();
                ArenaKeyboardFixture.key(key, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                ArenaKeyboardFixture.key(key, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                return null;
            }
            if (requestSent && (!owner.getTransformAnimationAction().isBlank() || edge.target().equals(owner.getUnitId()))) requestAccepted = true;
            if (requestSent && requestAccepted && edge.target().equals(owner.getUnitId())
                    && owner.getTransformAnimationAction().isBlank() && owner.getSyncedAttackFsmState() == AttackState.IDLE
                    && observedTransform && recoveryFrames >= 4) {
                closeWindow(edge); completedEdges++; edgeIndex++;
                CapsuleArena.LOGGER.info("[Arena transform windows] completed={}/{} edge={} frames={} animationDraws={}",
                        completedEdges, EDGES.size(), key(edge), frames.size(), animationDraws);
                boolean liveReturn=includeReturnBanks&&edgeIndex<EDGES.size()
                        &&EDGES.get(edgeIndex).source().equals(edge.target())&&!EDGES.get(edgeIndex).earlyCommit();
                ticks=0;prepared=null;
                // Keep the same live controller/bank for the reverse R; a fresh
                // target constructor would be bank0 and is not a return oracle.
                if(!liveReturn){generation=entityId=0;ownerUuid=null;}
                captureActive = requestSent = observedTransform = requestAccepted = false;
            }
        } catch (Throwable error) { fail(error.toString()); return finish(); }
        return null;
    }
    private static void beginWindow(Edge edge) throws Exception {
        Files.createDirectories(output);
        archivePath = output.resolve(String.format(Locale.ROOT, "%03d-%s.zip", edgeIndex, key(edge)));
        archive = new ZipOutputStream(Files.newOutputStream(archivePath, StandardOpenOption.CREATE_NEW));
        archive.setLevel(0); // Each PNG is already compressed; avoid redundant shared-desktop CPU work.
        frames = new JsonArray(); animationDraws = baselineFrames = recoveryFrames = 0;
        sourceFramesSeen.clear(); captureActive = true;
    }
    public static boolean observesProductionDraw(UnitEntity entity) { return active() && entityId == entity.getId() && entity.getUUID().equals(ownerUuid); }
    private static boolean active() { return captureActive && !done && SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "")); }
    public static void beforeWorldFrame() { if (active()) { pending = null; particleDraws.clear(); worldFrame++; } }
    public static void observeParticleDraw(dev.capsulearena.vfx.ArenaEffect effect) { if (active() && effect.entityId == entityId) particleDraws.add(effect.effectId); }
    public static void observeProductionDraw(UnitEntity owner, UnitDefinition body, ResourceLocation model,
            ResourceLocation animation, String obsAction, float sourceFrame, boolean finite, int displayedSlot,
            List<String> nodes, boolean attachmentsMatch,float partialTick,float actualModelScale) {
        if (!observesProductionDraw(owner)) return;
        Edge edge = EDGES.get(edgeIndex);
        float expectedScale=UnitRegistry.getUnit(edge.source()).getScale();
        // Native BF5540 copies the source's live scale to the activated form.
        // This fixture starts from a fresh source controller, with no item scale.
        if(Math.abs(actualModelScale-expectedScale)>1e-7f
                ||Math.abs(owner.getSourceModelBaseScaleBlocks()-expectedScale)>1e-7f){
            fail("native copied scale replaced by target initializer "+key(edge));return;
        }
        boolean transforming = owner.getMovementState() == UnitEntity.STATE_TRANSFORM && !owner.getTransformAnimationAction().isBlank();
        if (!finite || !attachmentsMatch || !model.equals(body.getModelLocation())) { fail("actual pose/model/attachment identity mismatch " + key(edge)); return; }
        if (transforming) {
            var expectedAni = UnitRegistry.getUnit(edge.carrier()).getRuntimeResource("animation." + edge.action());
            String expectedBody = edge.earlyCommit() ? edge.target() : edge.source();
            if (!expectedBody.equals(body.getUnitId()) || !edge.action().equals(obsAction) || !Objects.equals(expectedAni, animation)) {
                fail("actual transform body/ANI/OBS phase differs " + key(edge) + " body=" + body.getUnitId() + " action=" + obsAction); return;
            }
            observedTransform = true; animationDraws++; sourceFramesSeen.add((int)sourceFrame);
        }
        var row = new JsonObject(); var gson = new GsonBuilder().create();
        row.addProperty("worldFrame", worldFrame); row.addProperty("entity", entityId); row.addProperty("entityUuid", ownerUuid.toString());
        row.addProperty("edge", key(edge)); row.addProperty("phase", transforming ? "animation" : !requestSent ? "baseline" : observedTransform ? "recovery" : "request");
        row.addProperty("body", body.getUnitId()); row.addProperty("model", model.toString()); row.addProperty("animation", animation == null ? "" : animation.toString());
        row.addProperty("obsAction", obsAction); row.addProperty("sourceFrame", sourceFrame); row.addProperty("gameTick", owner.level().getGameTime());
        row.addProperty("partialTick",partialTick);row.addProperty("clockStartTick",owner.getTransformSourceStartTick());
        var presentation=owner.getLastSourceAutoFormDraw();
        row.addProperty("clockDomain",presentation==null?"replicated-transform-source-updates":"client-form-start-command");
        row.add("presentationCommand",gson.toJsonTree(owner.getSourceFormPresentationCommand()));
        row.add("presentationSample",gson.toJsonTree(presentation));
        row.addProperty("entityTick",owner.tickCount);
        row.addProperty("sourceUpdates",owner.getTransformSourceUpdates());
        row.addProperty("actualModelScaleBlocks",actualModelScale);
        row.addProperty("replicatedModelBaseScaleRaw",owner.getSourceModelBaseScaleRaw());
        row.addProperty("sourceInitializerScaleBlocks",expectedScale);
        row.addProperty("bodyInitializerScaleBlocks",body.getScale());
        row.addProperty("clockInitialRate",owner.getTransformSourceInitialRate());row.addProperty("clockDuration",owner.getTransformDurationTicks());
        row.addProperty("liveMotiveRate",owner.getSourceMovementMotionRate());row.addProperty("liveMotiveBonus",owner.getSourceMovementAnimationRateBonus());
        row.addProperty("finitePose", finite); row.addProperty("attachmentModelMatches", attachmentsMatch);
        row.addProperty("displayedWeaponSlot", displayedSlot); var weapon = body.getCombatWeapon(displayedSlot);
        row.addProperty("displayedWeapon", weapon == null ? -1 : weapon.getSourceWeaponId()); row.add("visibleMeshNodes", gson.toJsonTree(nodes));
        row.addProperty("distanceOpacity", UnitMeshRenderer.lastRenderedDistanceOpacityEc(entityId));
        row.addProperty("hurtOpacity", UnitMeshRenderer.lastRenderedHurtOpacity368(entityId)); pending = row;
        row.add("floorAnchor",gson.toJsonTree(UnitMeshRenderer.modelFloorAnchorSnapshot(owner)));
        row.addProperty("modelOriginForm",owner.getModelOriginFormId());
        row.addProperty("modelOriginPolicy","initializer-feet-conversion-retained-on-R-v1");
    }
    public static void afterWorldFrame(net.minecraft.client.Camera camera, org.joml.Matrix4f view, org.joml.Matrix4f projection) {
        if (!active()) return;
        if (pending == null) { missingProductionFrames++; fail("actual world pass omitted window owner " + key(EDGES.get(edgeIndex))); return; }
        var row = pending; pending = null;
        try (var image = net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
            if (frames.size() >= MAX_EDGE_FRAMES || totalFrames >= MAX_TOTAL_FRAMES) throw new IllegalStateException("bounded corpus framebuffer frame limit");
            String entry = String.format(Locale.ROOT, "frame-%04d.png", frames.size());
            byte[] png = image.asByteArray(); captureBytes += png.length;
            if (captureBytes > MAX_CAPTURE_BYTES) throw new IllegalStateException("bounded compressed corpus capture exceeds 4GiB");
            archive.putNextEntry(new ZipEntry(entry)); archive.write(png); archive.closeEntry();
            var gson = new GsonBuilder().create(); row.addProperty("pngEntry", entry); row.addProperty("pngSha256", digest(png));
            row.addProperty("width", image.getWidth()); row.addProperty("height", image.getHeight());
            row.add("camera", gson.toJsonTree(camera.getPosition())); row.add("view", gson.toJsonTree(view.get(new float[16])));
            row.add("projection", gson.toJsonTree(projection.get(new float[16]))); row.add("attachedObsEffects", gson.toJsonTree(MechVfx.obsEffectSnapshot(entityId)));
            row.add("modelEffectBanks", gson.toJsonTree(MechVfx.obsModelEffectSnapshot(entityId)));
            row.add("modelAppearances", gson.toJsonTree(UnitMeshRenderer.modelAppearanceSnapshot(current(), 0)));
            row.add("actualParticleDrawIds", gson.toJsonTree(particleDraws)); frames.add(row); totalFrames++;
            switch (row.get("phase").getAsString()) {
                case "baseline" -> baselineFrames++;
                case "recovery" -> { if (EDGES.get(edgeIndex).target().equals(row.get("body").getAsString())) recoveryFrames++; }
                default -> {}
            }
        } catch (Throwable error) { fail("actual framebuffer archive failure: " + error); }
    }
    private static void closeWindow(Edge edge) throws Exception {
        if (baselineFrames < 2 || animationDraws < 2 || recoveryFrames < 4 || sourceFramesSeen.size() < 2)
            throw new IllegalStateException("incomplete advancing animation window " + key(edge)
                    + " baseline=" + baselineFrames + " animationDraws=" + animationDraws
                    + " recovery=" + recoveryFrames + " sourceFrames=" + sourceFramesSeen);
        byte[] trace = new GsonBuilder().setPrettyPrinting().create().toJson(frames).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        archive.putNextEntry(new ZipEntry("frames.json")); archive.write(trace); archive.closeEntry(); archive.close(); archive = null;
        var window = new JsonObject(); window.addProperty("edge", key(edge)); window.addProperty("source", edge.source()); window.addProperty("target", edge.target());
        window.addProperty("carrier", edge.carrier()); window.addProperty("action", edge.action()); window.addProperty("animationId", edge.animationId());
        window.addProperty("commitBeforeAnimation", edge.earlyCommit()); window.addProperty("frameCount", frames.size()); window.addProperty("animationDraws", animationDraws);
        window.addProperty("baselineFrames", baselineFrames); window.addProperty("recoveryFrames", recoveryFrames); window.addProperty("archive", relative(archivePath));
        window.addProperty("archiveSha256", digest(Files.readAllBytes(archivePath))); window.addProperty("entityUuid", ownerUuid.toString()); windows.add(window);
        ARTIFACTS.add(artifact("actual-transform-full-window-archive", archivePath));
    }
    private static Integer finish() {
        done = true; captureActive = false;
        try {
            if (archive != null) {
                // Preserve the diagnostic row stream even when a gate fails;
                // a PNG-only failed archive cannot distinguish a frozen ANI
                // from a missing recovery window.
                byte[] trace = new GsonBuilder().setPrettyPrinting().create()
                        .toJson(frames).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                archive.putNextEntry(new ZipEntry("frames.json"));
                archive.write(trace); archive.closeEntry();
                archive.close(); archive = null;
                ARTIFACTS.add(artifact("failed-transform-window-archive", archivePath));
            }
            Files.createDirectories(output); var receipt = new JsonObject();
            receipt.addProperty("schemaVersion", 2); receipt.addProperty("scenario", SCENARIO); receipt.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("capturedAtUtc", Instant.now().toString()); receipt.addProperty("declaredCorpusEdges", CORPUS_EDGES); receipt.addProperty("edgeCount", EDGES.size());
            receipt.addProperty("subset", EDGES.size() != CORPUS_EDGES); receipt.addProperty("completedEdges", completedEdges); receipt.addProperty("framebufferFrames", totalFrames);
            receipt.addProperty("includesLiveReturnBanks",includeReturnBanks);
            receipt.addProperty("missingProductionFrames", missingProductionFrames); receipt.addProperty("compressedPixelBytes", captureBytes);
            receipt.addProperty("passed", failures == 0 && completedEdges == EDGES.size()); receipt.add("windows", windows); receipt.add("failures", errors);
            receipt.addProperty("scope", "every actual world-pass baseline/real-R/transform/recovery frame; condition preparation is a fixture; not original pixel/audio parity");
            Path path = output.resolve("receipt.json"); Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(receipt) + "\n");
            ARTIFACTS.add(artifact("actual-transform-full-window-receipt", path));
            CapsuleArena.LOGGER.info("[Arena transform windows] passed={} edges={} completed={} framebufferFrames={} receipt={}", failures == 0 && completedEdges == EDGES.size(), EDGES.size(), completedEdges, totalFrames, path);
        } catch (Exception error) { failures++; CapsuleArena.LOGGER.error("[Arena transform windows] receipt failed", error); }
        return failures;
    }
    private static JsonObject artifact(String kind, Path path) throws Exception {
        var a = new JsonObject(); a.addProperty("kind", kind); a.addProperty("path", relative(path)); a.addProperty("sha256", digest(Files.readAllBytes(path))); return a;
    }
    private static String relative(Path path) { return root().relativize(path).toString().replace('\\', '/'); }
    private static String digest(byte[] bytes) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
    private static String key(Edge edge) { return edge.source() + "-to-" + edge.target(); }
    private static void fail(String message) { failures++; var row = new JsonObject(); row.addProperty("message", message); errors.add(row); CapsuleArena.LOGGER.error("[Arena transform windows] {}", message); }
    private static UnitEntity current() { var player = Minecraft.getInstance().player; return player != null && player.getVehicle() instanceof UnitEntity g ? g : null; }
    private static Path root() { return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath().normalize(); }
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    private static void prepareConditionServer(UnitEntity owner, int condition) {
        owner.setHealth(condition == 1 ? Math.max(1, owner.getMaxHealth() * .30f) : owner.getMaxHealth());
        if (owner.getAttackFSM() == null) return;
        for (int i = 0; i < 4; i++) { var slot = owner.getAttackFSM().getWeaponSlot(i); if (slot != null && slot.ammoMax > 0) slot.reloadAmmo(); }
        var definition = dev.capsulearena.combat.SourceWeaponBank.definition(owner.getUnitId());
        if (definition != null && !definition.alternateFormId().isBlank()) {
            var alternate = owner.getSourceWeaponBank(definition.alternateFormId());
            if (alternate != null) for (int i = 0; i < 4; i++) { var slot = alternate.slot(i); if (slot != null && slot.ammoMax > 0) slot.reloadAmmo(); }
        }
    }
}
