package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.client.ClientSetup;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceFormDeployment;
import dev.capsulearena.combat.SourceStageRules;
import dev.capsulearena.combat.SourceTransformActionTimeline;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Actual-client transform corpus.  This is deliberately one integrated
 * server/world: each source edge is installed, requested, rendered and then
 * cleared before the next edge.  It does not treat the generated transform
 * table or a static model parse as visual evidence.
 */
public final class ArenaBareMetalTransformCorpusTest {
    public static final String SCENARIO = "runtime_render_transform_corpus";

    private record Edge(String source, String target, String carrier, String action,
                        String animationId, int duration, int condition) {}

    private static final List<Edge> EDGES = new ArrayList<>();
    private static JsonArray TRACE = new JsonArray();
    private static JsonArray FAILURES = new JsonArray();
    private static final List<JsonObject> ARTIFACTS = new ArrayList<>();
    private static final java.util.Set<String> OBSERVED_EDGES = new java.util.LinkedHashSet<>();
    private static final java.util.Set<String> COMPLETED_SCOPED_EDGES = new java.util.LinkedHashSet<>();
    private static Path output;
    private static int edgeIndex;
    private static int stageTicks;
    private static int failures;
    private static int observedFrames;
    private static int completedEdges;
    private static int entityId;
    private static int generation;
    private static volatile boolean requestSent;
    private static volatile boolean requestAccepted;
    private static volatile boolean conditionServerPrepared;
    private static boolean conditionScheduled;
    private static boolean scoped;
    private static int edgeStartFailures;
    private static String planFailure;
    private static boolean done;

    private ArenaBareMetalTransformCorpusTest() {}

    public static void resetForBatch() {
        EDGES.clear();
        String plan = System.getenv("CAPSULE_TRANSFORM_CORPUS_PLAN");
        scoped = plan != null && !plan.isBlank();
        planFailure = null;
        if (scoped) {
            try { readPlan(Path.of(plan)); }
            catch (Exception error) { planFailure = error.toString(); }
        } else {
            for (UnitDefinition definition : UnitRegistry.getAllUnits()) {
                UnitDefinition.Transformation t = definition.getTransformation();
                if (t == null || !t.hasResolvedSourceAnimation()
                        || UnitRegistry.getUnit(t.getTargetUnitId()) == null) continue;
                String carrier = t.getAnimationCarrierUnitId().isBlank()
                        ? definition.getUnitId() : t.getAnimationCarrierUnitId();
                EDGES.add(new Edge(definition.getUnitId(), t.getTargetUnitId(), carrier,
                        t.getAnimationAction(), t.getAnimationId(),
                        t.getSourceAnimationTicks20(), t.getTargetRequestConditionRaw()));
            }
        }
        EDGES.sort(Comparator.comparing(Edge::source).thenComparing(Edge::target));
        TRACE = new JsonArray();
        FAILURES = new JsonArray();
        ARTIFACTS.clear();
        OBSERVED_EDGES.clear();
        COMPLETED_SCOPED_EDGES.clear();
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/transform-corpus-") + UUID.randomUUID());
        edgeIndex = stageTicks = failures = observedFrames = completedEdges = 0;
        entityId = generation = 0;
        requestSent = requestAccepted = conditionServerPrepared = done = false;
        conditionScheduled = false;
        edgeStartFailures = 0;
    }

    private static void readPlan(Path file) throws java.io.IOException {
        var plan = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("edges");
        if (plan.isEmpty()) throw new IllegalArgumentException("The selected transform plan is empty");
        for (var item : plan.entrySet()) {
            String source = item.getKey();
            String target = item.getValue().getAsString();
            var definition = UnitRegistry.getUnit(source);
            var transform = definition == null ? null : definition.getTransformation();
            var profile = SourceTransformActionTimeline.get(source, SourceFormDeployment.alternateAtDeployment(source));
            if (transform == null || profile == null || !target.equals(profile.target()) || UnitRegistry.getUnit(target) == null
                    || UnitRegistry.getUnit(profile.carrier()) == null || SourceStageRules.managed(source)) {
                throw new IllegalArgumentException("The installed deployable transform differs from the plan: " + source + " -> " + target);
            }
            EDGES.add(new Edge(source, target, profile.carrier(), profile.action(), profile.animation(),
                    profile.frames(), transform.getTargetRequestConditionRaw()));
        }
    }

    private static void nextScopedEdge() {
        edgeIndex++;
        generation = entityId = stageTicks = 0;
        conditionScheduled = conditionServerPrepared = requestSent = requestAccepted = false;
        edgeStartFailures = failures;
    }

    public static Integer tick() {
        if (done) return failures;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (planFailure != null) {
                fail(planFailure);
                return finish();
            }
            if (scoped && failures != edgeStartFailures) nextScopedEdge();
            int limit = scoped && edgeIndex < EDGES.size() ? Math.max(100, EDGES.get(edgeIndex).duration() + 80) : 100;
            if (++stageTicks > limit) {
                fail("edge timeout index=" + edgeIndex + " edge="
                        + (edgeIndex < EDGES.size() ? EDGES.get(edgeIndex) : "done"));
                if (scoped) { nextScopedEdge(); return null; }
                return finish();
            }
            if (!scoped && EDGES.size() != 544) {
                fail("resolved transform edge count=" + EDGES.size() + " expected=544");
                return finish();
            }
            if (edgeIndex >= EDGES.size()) return finish();
            Edge edge = EDGES.get(edgeIndex);
            if (generation == 0) {
                var request = scoped ? new BareMetalCombatFixturePayload(edge.source(), "visual_deployed_transform")
                        : new BareMetalCombatFixturePayload("10001", "visual_melee_no_target");
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                stageTicks = 0;
                return null;
            }
            UnitEntity owner = current();
            if (owner == null) return null;
            if (owner.getTestFixtureGeneration() != generation) return null;
            if (entityId == 0) entityId = owner.getId();

            // The synchronized transform envelope may clear before the next
            // client tick while the renderer's last draw still carries the
            // actual change_ma/change_ms frame. Join that production frame to
            // the edge before evaluating completion.
            String currentEdgeKey = edge.source() + "->" + edge.target();
            if (scoped && requestSent && (edge.action().equals(owner.getTransformAnimationAction())
                    || (!edge.source().equals(edge.target()) && edge.target().equals(owner.getUnitId())))) {
                requestAccepted = true;
            }
            if (requestSent && requestAccepted && !OBSERVED_EDGES.contains(currentEdgeKey)) {
                var draw = UnitMeshRenderer.lastActionDraw(owner);
                if (draw != null && edge.action().equals(draw.sourceAction())
                        && draw.movement() == dev.capsulearena.movement.MovementState.TRANSFORM) {
                    observeFrame(owner, edge);
                }
            }

            // Immediate-before-animation edges commit UNIT_ID before the
            // animation envelope is cleared. Consume that target completion
            // before the source-install branch can reset it.
            if (requestSent && requestAccepted && edge.target().equals(owner.getUnitId())
                    && owner.getTransformAnimationAction().isBlank()
                    && owner.getSyncedAttackFsmState() == AttackState.IDLE) {
                String edgeKey = edge.source() + "->" + edge.target();
                // Immediate-before-animation edges can clear the synchronized
                // action envelope in the same client tick that the production
                // renderer finishes its final change_ma frame.  Consume that
                // already-rendered frame before treating the blank envelope as
                // an unobserved transform.
                if (!OBSERVED_EDGES.contains(edgeKey)) {
                    var draw = UnitMeshRenderer.lastActionDraw(owner);
                    if (draw != null && edge.action().equals(draw.sourceAction())
                            && draw.movement() == dev.capsulearena.movement.MovementState.TRANSFORM) {
                        observeFrame(owner, edge);
                    }
                }
                if (!OBSERVED_EDGES.contains(edgeKey)) {
                    var draw = UnitMeshRenderer.lastActionDraw(owner);
                    fail("transform completed without a production renderer frame edge=" + edgeKey
                            + " clientUnit=" + owner.getUnitId()
                            + " movementState=" + owner.getMovementState()
                            + " action=" + owner.getTransformAnimationAction()
                            + " resolvedBody=" + UnitMeshRenderer.lastResolvedBodyUnit(owner.getId())
                            + " model=" + UnitMeshRenderer.lastRenderedModel(owner.getId())
                            + " draw=" + draw);
                    if (scoped) { nextScopedEdge(); return null; }
                    return finish();
                }
                completedEdges++;
                if (scoped) {
                    COMPLETED_SCOPED_EDGES.add(edgeKey);
                    nextScopedEdge();
                    return null;
                }
                edgeIndex++;
                requestSent = false;
                requestAccepted = false;
                conditionServerPrepared = false;
                stageTicks = 0;
                return null;
            }

            if (!scoped && !edge.source().equals(owner.getUnitId())
                    && owner.getTransformAnimationAction().isBlank()) {
                String requested = edge.source();
                mc.getSingleplayerServer().execute(() -> {
                    if (mc.getSingleplayerServer().getPlayerList()
                            .getPlayer(mc.player.getUUID()).getVehicle() instanceof UnitEntity g) {
                        g.setUnitId(requested);
                        CapsuleArena.LOGGER.info("[Arena transform corpus] install edge={} source={}", edgeIndex, requested);
                    }
                });
                stageTicks = 0;
                return null;
            }
            if (!edge.source().equals(owner.getUnitId())) return null;
            if (!conditionServerPrepared) {
                if (scoped && conditionScheduled) return null;
                if (scoped) conditionScheduled = true;
                if (!scoped) conditionServerPrepared = true;
                int condition = edge.condition();
                int preparedGeneration = generation;
                mc.getSingleplayerServer().execute(() -> {
                    if (mc.getSingleplayerServer().getPlayerList()
                            .getPlayer(mc.player.getUUID()).getVehicle() instanceof UnitEntity g
                            && (!scoped || g.getTestFixtureGeneration() == preparedGeneration)) {
                        prepareConditionServer(g, condition);
                        if (scoped) conditionServerPrepared = true;
                    }
                });
                return null;
            }

            if (!requestSent && owner.getSourceTransformLocalReadyTicks() >= 9
                    && owner.getSyncedAttackFsmState() == AttackState.IDLE
                    && owner.getTransformAnimationAction().isBlank()) {
                requestSent = true;
                if (scoped) {
                    net.minecraft.client.KeyMapping.click(ClientSetup.TRANSFORM_KEY.getKey());
                    stageTicks = 0;
                    return null;
                }
                mc.getSingleplayerServer().execute(() -> {
                    if (mc.getSingleplayerServer().getPlayerList()
                            .getPlayer(mc.player.getUUID()).getVehicle() instanceof UnitEntity g
                            && g.requestTransform()) {
                        requestAccepted = true;
                        CapsuleArena.LOGGER.info("[Arena transform corpus] request accepted edge={} {}", edgeIndex, edge);
                    } else {
                        fail("request rejected edge=" + edge);
                    }
                });
                stageTicks = 0;
                return null;
            }

            if (!owner.getTransformAnimationAction().isBlank()) {
                observeFrame(owner, edge);
                return null;
            }
            return null;
        } catch (Throwable error) {
            fail("edge=" + edgeIndex + " " + error);
            if (scoped && edgeIndex < EDGES.size()) { nextScopedEdge(); return null; }
            return finish();
        }
    }

    private static void prepareConditionServer(UnitEntity owner, int condition) {
        if (condition == 1) {
            owner.setHealth(Math.max(1.0f, owner.getMaxHealth() * 0.30f));
        } else {
            owner.setHealth(owner.getMaxHealth());
        }
        if (owner.getAttackFSM() == null) return;
        for (int i = 0; i < 4; i++) {
            var slot = owner.getAttackFSM().getWeaponSlot(i);
            if (slot != null && slot.ammoMax > 0) slot.reloadAmmo();
        }
        var bankDefinition = dev.capsulearena.combat.SourceWeaponBank.definition(owner.getUnitId());
        if (bankDefinition != null && !bankDefinition.alternateFormId().isBlank()) {
            var alternate = owner.getSourceWeaponBank(bankDefinition.alternateFormId());
            if (alternate != null) {
                for (int i = 0; i < 4; i++) {
                    var slot = alternate.slot(i);
                    if (slot != null && slot.ammoMax > 0) slot.reloadAmmo();
                }
            }
        }
    }

    private static void observeFrame(UnitEntity owner, Edge edge) {
        var draw = UnitMeshRenderer.lastActionDraw(owner);
        if (draw == null) return;
        var expectedAnimation = UnitRegistry.getUnit(edge.carrier())
                .getRuntimeResource("animation." + edge.action());
        if (expectedAnimation == null || !expectedAnimation.equals(draw.animation())
                || !edge.action().equals(draw.sourceAction())) {
            // Entity-data and renderer clocks cross on different client
            // updates.  Keep waiting for the production transform action;
            // timeout is the failure gate if it never arrives.
            return;
        }
        String body = UnitMeshRenderer.lastResolvedBodyUnit(owner.getId());
        var bodyDefinition = UnitRegistry.getUnit(body);
        var renderedModel = UnitMeshRenderer.lastRenderedModel(owner.getId());
        if (bodyDefinition == null || renderedModel == null
                || !renderedModel.equals(bodyDefinition.getModelLocation())) {
            fail("body/model mismatch edge=" + edge + " body=" + body
                    + " model=" + renderedModel);
            return;
        }
        boolean commitsBeforeAnimation = scoped ? edge.action().equals("change_ma") : owner.getTransformCommitTick() == 0;
        String expectedBody = commitsBeforeAnimation ? edge.target() : edge.source();
        if (!expectedBody.equals(body)) {
            fail("transform body phase mismatch edge=" + edge.source() + "->" + edge.target()
                    + " commitBefore=" + commitsBeforeAnimation + " expected=" + expectedBody
                    + " actual=" + body + " frame=" + draw.frame());
            return;
        }
        observedFrames++;
        OBSERVED_EDGES.add(edge.source() + "->" + edge.target());
        if (observedFrames <= 6000) {
            JsonObject row = new JsonObject();
            row.addProperty("edge", edge.source() + "->" + edge.target());
            row.addProperty("carrier", edge.carrier());
            row.addProperty("bodyUnit", body);
            row.addProperty("expectedBodyUnit", expectedBody);
            row.addProperty("model", renderedModel.toString());
            row.addProperty("action", edge.action());
            row.addProperty("animation", draw.animation().toString());
            row.addProperty("frame", draw.frame());
            row.addProperty("tick", draw.renderTick());
            TRACE.add(row);
        }
    }

    private static Integer finish() {
        done = true;
        try {
            Files.createDirectories(output);
            JsonObject receipt = new JsonObject();
            receipt.addProperty("schemaVersion", 1);
            receipt.addProperty("scenario", SCENARIO);
            receipt.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("capturedAtUtc", Instant.now().toString());
            receipt.addProperty("edgeCount", EDGES.size());
            receipt.addProperty("completedEdges", completedEdges);
            receipt.addProperty("observedFrames", observedFrames);
            receipt.addProperty("observedEdgeCount", OBSERVED_EDGES.size());
            JsonArray missingEdges = new JsonArray();
            for (Edge edge : EDGES) {
                String key = edge.source() + "->" + edge.target();
                if (!OBSERVED_EDGES.contains(key)) missingEdges.add(key);
            }
            if (failures == 0 && OBSERVED_EDGES.size() != EDGES.size()) {
                fail("production renderer did not observe every transform edge: observed="
                        + OBSERVED_EDGES.size() + " expected=" + EDGES.size());
            }
            receipt.add("missingObservedEdges", missingEdges);
            if (scoped) {
                var planned = new JsonArray();
                for (Edge edge : EDGES) planned.add(edge.source() + "->" + edge.target());
                var complete = new JsonArray();
                COMPLETED_SCOPED_EDGES.forEach(complete::add);
                receipt.add("plannedEdges", planned);
                receipt.add("completedEdgeKeys", complete);
            }
            receipt.addProperty("passed", failures == 0 && completedEdges == EDGES.size()
                    && observedFrames > 0 && OBSERVED_EDGES.size() == EDGES.size());
            receipt.addProperty("scope", scoped ? "explicit-plan; item-deployed-form; real-transform-key-route-and-production-renderer"
                    : "all-resolved-transform-edges; every-edge-actual-production-renderer-body-and-carrier-per-tick; representative-framebuffer-gate-separate");
            receipt.add("trace", TRACE);
            receipt.add("failures", FAILURES);
            Path path = output.resolve("receipt.json");
            Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(receipt) + "\n");
            JsonObject artifact = new JsonObject();
            artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("sha256", HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            ARTIFACTS.add(artifact);
            if (failures == 0 && completedEdges == EDGES.size()
                    && OBSERVED_EDGES.size() == EDGES.size()) {
                CapsuleArena.LOGGER.info("[Arena transform corpus] PASS edges={} observedFrames={}",
                        completedEdges, observedFrames);
            }
        } catch (Exception error) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena transform corpus] receipt failed", error);
        }
        return failures;
    }

    private static void fail(String message) {
        failures++;
        JsonObject row = new JsonObject();
        if (scoped && edgeIndex < EDGES.size()) {
            Edge edge = EDGES.get(edgeIndex);
            row.addProperty("edge", edge.source() + "->" + edge.target());
        }
        row.addProperty("message", message);
        FAILURES.add(row);
        CapsuleArena.LOGGER.error("[Arena transform corpus] {}", message);
    }

    private static UnitEntity current() {
        return Minecraft.getInstance().player != null
                && Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g ? g : null;
    }

    private static Path root() {
        return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, "."))
                .toAbsolutePath().normalize();
    }

    public static List<JsonObject> artifacts() {
        return List.copyOf(ARTIFACTS);
    }
}
