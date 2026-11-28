package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.client.animation.ArenaAnimationManager;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.client.audio.SourceObsSoundInstance;
import dev.capsulearena.client.audio.SourceUnitAudio;
import dev.capsulearena.client.audio.SourceSoundResources;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.movement.MovementState;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Same-entity, same-resource-id production cache reloads, observed only after
 * the actual world renderer. No window/input/device control or source mutation. */
public final class ArenaAssetReloadClientTest {
    public static final String SCENARIO = "runtime_render_loaded_asset_reload";
    private static int stage, ticks, generation, failures, phaseFrames;
    private static int modelSoundCount;
    private static SourceObsSoundInstance epochVoice;
    private static SourceUnitAudio.Snapshot unitSounds;
    private static boolean afterReloadAttackSeen;
    private static boolean done, drawn;
    private static String error = "";
    private static Path output;
    private static final List<JsonObject> FRAMES = new ArrayList<>(), ARTIFACTS = new ArrayList<>();
    private static final java.util.Map<Integer,Long> OWNER_GENERATIONS=new java.util.HashMap<>();
    private ArenaAssetReloadClientTest() { }
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static void cleanup() {
        drawn = false; ArenaRuntimeTests.releasePrimaryAttack();
        var mc = Minecraft.getInstance();
        if (mc.player != null) ArenaKeyboardFixture.key(mc.options.keyLeft.getKey().getValue(), org.lwjgl.glfw.GLFW.GLFW_RELEASE);
    }
    public static void resetForBatch() {
        cleanup(); stage = ticks = generation = failures = phaseFrames = 0; done = false; error = "";
        FRAMES.clear(); ARTIFACTS.clear();
        OWNER_GENERATIONS.clear();
        modelSoundCount = -1; epochVoice = null; unitSounds = null; afterReloadAttackSeen = false;
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/loaded-asset-reload-") + UUID.randomUUID());
    }
    private static boolean active() {
        return !done && SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""));
    }
    private static UnitEntity owner() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof UnitEntity unit
                && unit.getTestFixtureGeneration() == generation ? unit : null;
    }
    private static void next(int value) { stage = value; ticks = phaseFrames = 0; }
    public static Integer tick() {
        if (done) return failures;
        try {
            if (!error.isEmpty()) throw new IllegalStateException(error);
            if (++ticks > 180) throw new IllegalStateException("loaded asset reload timeout stage=" + stage);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload("10058", "visual_melee_no_target");
                generation = request.generation(); PacketDistributor.sendToServer(request); next(1); return null;
            }
            var unit = owner(); if (unit == null || !unit.hasAppliedUnitDefinition()) return null;
            if (stage == 5) {
                if (unit.getVisualMovementFsmState() != MovementState.RUN || unit.getMovementDirection() != 4) return null;
                ArenaRuntimeTests.pressPrimaryAttack(2); next(6); return null;
            }
            if (stage == 6) {
                if (unit.getSyncedAttackFsmState() == AttackState.RANGE_ATTACK) {
                    afterReloadAttackSeen = true; ArenaRuntimeTests.releasePrimaryAttack(); return null;
                }
                if (afterReloadAttackSeen && phaseFrames >= 2) return finish("");
                return null;
            }
            if (phaseFrames < 2) return null;
            if (stage == 1) {
                if (epochVoice == null) {
                    modelSoundCount = SourceObsSoundInstance.trackedResourceCount(unit.getId());
                    unitSounds = SourceUnitAudio.snapshot(unit.getUUID());
                    if (modelSoundCount <= 0 || unitSounds == null) throw new IllegalStateException("model/unit sound tables absent before reload");
                    epochVoice = playModelVoice(unit); return null;
                }
                if (!epochVoice.channelStarted()) return null;
                ArenaAnimationManager.clearAll(); next(2);
            }
            else if (stage == 2) {
                if (epochVoice.retired()) { epochVoice = playModelVoice(unit); return null; }
                if (!epochVoice.channelStarted()) return null;
                ArenaModelManager.clearCache(); next(3);
            }
            else if (stage == 3) {
                UnitRegistry.loadFromResourceManager(Minecraft.getInstance().getResourceManager()); next(4);
            } else if (stage == 4) {
                ArenaKeyboardFixture.key(Minecraft.getInstance().options.keyLeft.getKey().getValue(), org.lwjgl.glfw.GLFW.GLFW_PRESS);
                next(5);
            }
        } catch (Throwable failure) { return finish(failure.toString()); }
        return null;
    }
    public static void beforeWorldFrame() { if (active()) drawn = false; }
    public static void observeDraw(UnitEntity unit) { if (active() && unit == owner()) drawn = true; }
    public static void afterWorldFrame() {
        if (!active() || stage < 1 || stage == 5 || !drawn || phaseFrames >= 2 || !error.isEmpty()) return;
        var unit = owner(); if (unit == null) return;
        if (stage == 6 && unit.getSyncedAttackFsmState() != AttackState.RANGE_ATTACK) return;
        try {
            var assets = UnitMeshRenderer.loadedAnimationAssets(unit);
            if (assets == null || assets.model() == null || assets.animation() == null || !assets.initialized()) return;
            Files.createDirectories(output);
            var imagePath = output.resolve("stage-" + stage + "-frame-" + phaseFrames + ".png");
            try (var image = net.minecraft.client.Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget())) {
                image.writeToFile(imagePath);
            }
            var row = new JsonObject(); row.addProperty("stage", stage); row.addProperty("frame", phaseFrames);
            row.addProperty("uuid", unit.getUUID().toString()); row.addProperty("unit", unit.getUnitId());
            row.addProperty("tick", unit.level().getGameTime());
            row.add("assets", new GsonBuilder().create().toJsonTree(assets)); FRAMES.add(row);
            var liveOwner=dev.capsulearena.client.renderer.SourceLiveUnitModelRegistry.inspect(unit);
            if(liveOwner==null)throw new IllegalStateException("asset draw has no actual live owner");
            Long samePhase=OWNER_GENERATIONS.putIfAbsent(stage,liveOwner.ownerGeneration());
            if(samePhase!=null&&samePhase!=liveOwner.ownerGeneration())throw new IllegalStateException("unchanged asset epoch replaced the live owner twice");
            if(stage>=2&&stage<=4&&java.util.Objects.equals(OWNER_GENERATIONS.get(stage-1),liveOwner.ownerGeneration()))
                throw new IllegalStateException("asset epoch retained the previous live owner");
            if(stage==6&&!java.util.Objects.equals(OWNER_GENERATIONS.get(4),liveOwner.ownerGeneration()))
                throw new IllegalStateException("post-reload ranged input replaced the live owner without an asset change");
            row.add("actualOwner",new GsonBuilder().create().toJsonTree(liveOwner));
            int resources = SourceObsSoundInstance.trackedResourceCount(unit.getId());
            row.addProperty("modelSoundResources", resources);
            var currentUnitSounds = SourceUnitAudio.snapshot(unit.getUUID());
            row.add("unitSounds", new GsonBuilder().create().toJsonTree(currentUnitSounds));
            row.addProperty("oldModelVoiceRetired", epochVoice != null && epochVoice.retired());
            row.addProperty("oldModelVoiceRetireReason", epochVoice == null ? "" : epochVoice.retireReason());
            row.add("loadedActionDisposition", new GsonBuilder().create().toJsonTree(UnitMeshRenderer.loadedActionDisposition(unit)));
            row.add("clock", new GsonBuilder().create().toJsonTree(UnitMeshRenderer.singleActionClock(unit)));
            artifact(imagePath, "actual-world-asset-reload-frame");
            if (assets.model().generation() != assets.modelGeneration())
                throw new IllegalStateException("actual renderer retained pre-reload MOD bytes");
            if (assets.animation().generation() != assets.animationGeneration())
                throw new IllegalStateException("actual renderer retained pre-reload ANI/mixer after same-id reload");
            if (assets.retainedDefinitionsGeneration() != assets.definitionsGeneration())
                throw new IllegalStateException("actual renderer retained pre-reload same-id unit definition banks");
            if (stage > 1 && (resources != modelSoundCount || currentUnitSounds == null
                    || !currentUnitSounds.normal().equals(unitSounds.normal()) || !currentUnitSounds.alternate().equals(unitSounds.alternate())))
                throw new IllegalStateException("model sound epoch leaked descriptors or released separate CUnit sounds");
            if ((stage == 2 || stage == 3) && (epochVoice == null || !epochVoice.retired()
                    || !"resource-release".equals(epochVoice.retireReason())))
                throw new IllegalStateException("previous model's actual voice survived its renderer lifetime");
            if (stage == 6 && (UnitMeshRenderer.loadedActionDisposition(unit)
                    != dev.capsulearena.combat.SourceLoadedActionBinding.Disposition.MATCHED
                    || UnitMeshRenderer.singleActionClock(unit) == null))
                throw new IllegalStateException("same entity did not reacquire the qualified ordinary ranged clock after reloads");
            phaseFrames++;
        } catch (Throwable failure) { error = failure.toString(); }
    }
    private static Integer finish(String failure) {
        error = failure; if (!failure.isEmpty()) failures++;
        try {
            Files.createDirectories(output);
            var row = new JsonObject(); var gson = new GsonBuilder().setPrettyPrinting().create();
            row.addProperty("scenario", SCENARIO); row.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            row.addProperty("passed", failures == 0); row.addProperty("error", error);
            row.addProperty("scope", "same entity/world, independent ANI/MOD/definition-render cache reload, controlled model-voice retirement and natural post-reload ranged input; same-ID changed definition materialization remains open; no original pixels/raw handles/STOPDELAY claim");
            row.add("worldFrames", gson.toJsonTree(FRAMES));
            var report = output.resolve("trace.json"); Files.writeString(report, gson.toJson(row) + "\n");
            artifact(report, "actual-world-asset-reload-trace");
        } catch (Exception writing) { throw new IllegalStateException("asset reload evidence persistence", writing); }
        done = true; cleanup(); return failures;
    }
    private static SourceObsSoundInstance playModelVoice(UnitEntity unit) {
        var store = ArenaModelManager.getModel(unit.getUnitDefinition().getModelLocation()).getObsDataStore();
        for (var action : store.getAnimations().values().stream()
                .sorted(java.util.Comparator.comparing(dev.capsulearena.animation.obs.ObsAnimationData::getAnimationName)).toList()) {
            if (action.isGlobalScript()) continue;
            for (var frame : action.getEvents().entrySet()) for (var event : frame.getValue()) {
                if (event.resolvedType() != dev.capsulearena.animation.obs.AnimEventType.SOUND) continue;
                int slot = event.resourceSlotIndex(); var p = unit.position();
                var sound = dev.capsulearena.ModSounds.SOURCE_SOUNDS.get(
                        dev.capsulearena.animation.obs.ObsEventProcessor.soundEventIdFromPath(action.getResourcePath(slot)));
                if (sound == null) throw new IllegalStateException("literal model sound unregistered");
                var source = new SourceObsSoundInstance.SourceEvent(unit.getId(), SourceSoundResources.unitFormKey(unit.getUnitId()),
                        "controlled-resource-epoch-test", action.getAnimationName(), action.getAnimationPath(), frame.getKey(), 0,
                        frame.getKey() - 1, frame.getKey(), unit.level().getGameTime(), System.nanoTime(), -1, -1, p.x, p.y, p.z);
                var voice = SourceObsSoundInstance.playResource(sound.get(), p.x, p.y, p.z, source, store, action, slot);
                if (voice == null) throw new IllegalStateException("controlled model sound allocation rejected");
                return voice;
            }
        }
        throw new IllegalStateException("no literal model SOUND available for epoch lifecycle control");
    }
    private static void artifact(Path path, String kind) throws Exception {
        var row = new JsonObject(); row.addProperty("kind", kind);
        row.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
        row.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
        ARTIFACTS.add(row);
    }
    private static Path root() { return Path.of(System.getProperty("capsulearena.tests.projectRoot", ".")).toAbsolutePath(); }
}
