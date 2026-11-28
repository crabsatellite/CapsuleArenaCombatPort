package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.animation.obs.*;
import dev.capsulearena.client.audio.*;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import org.lwjgl.glfw.GLFW;

import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/** Real R roundtrip + real sound resources on the literal same-asset form pair.
 * Explicit controlled sound dispatch tests model ownership, not weapon-input or original waveform parity. */
public final class ArenaSameAssetFormSoundClientTest {
    public static final String SCENARIO = "runtime_render_same_asset_form_sound";
    private static final List<JsonObject> ARTIFACTS = new ArrayList<>();
    private static final List<JsonObject> CHANNELS = new ArrayList<>();
    private static int stage, ticks, generation, ownerId = -1, failures, soundSlot, sourceFrame;
    private static ObsDataStore store;
    private static ObsAnimationData action;
    private static SourceObsSoundInstance normal, alternate, returned;
    private static List<Integer> normalGlobalEffects = List.of();
    private static int materialIndex = -1, worldFrames;
    private static boolean frameDrawn;
    private static final Set<Integer> frameParticleDraws = new LinkedHashSet<>();
    private static final List<JsonObject> WORLD_FRAMES = new ArrayList<>();
    private static boolean done;
    private static List<dev.capsulearena.client.audio.SourceSoundResources.Identity> initializedNormalSounds = List.of(), initializedAlternateSounds = List.of();
    private static dev.capsulearena.client.audio.SourceUnitAudio.Snapshot initialUnitSounds;
    private static List<dev.capsulearena.client.MechVfx.LoadedEffectSnapshot> initializedEffectResources = List.of();
    private static List<dev.capsulearena.client.render.SourceModelAppearanceBank.Snapshot> initializedModelBanks = List.of();
    private static List<dev.capsulearena.client.MechVfx.ObsModelEffectSnapshot> initializedGlobalEffectBanks = List.of();
    private static JsonObject frameNodeHistory;
    private static Path output;
    public static List<JsonObject> artifacts() { return List.copyOf(ARTIFACTS); }
    public static void cleanup() {
        if (ownerId >= 0) SourceObsSoundInstance.clearEntity(ownerId);
    }
    public static void resetForBatch() {
        cleanup(); stage = ticks = generation = failures = 0; ownerId = -1; done = false;
        store = null; action = null; normal = alternate = returned = null; ARTIFACTS.clear(); CHANNELS.clear();
        normalGlobalEffects = List.of(); materialIndex = -1; worldFrames = 0; WORLD_FRAMES.clear(); frameNodeHistory = null;
        initializedNormalSounds = initializedAlternateSounds = List.of(); initialUnitSounds = null;
        initializedEffectResources = List.of();
        initializedModelBanks = List.of(); initializedGlobalEffectBanks = List.of();
        output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/same-asset-form-sound-") + UUID.randomUUID() + ".json");
    }
    public static Integer tick() {
        if (done) return failures;
        var mc = Minecraft.getInstance();
        try {
            if (++ticks > 240) throw new IllegalStateException("same-asset form timeout stage=" + stage);
            if (stage == 0) {
                var request = new BareMetalCombatFixturePayload("11126", "named_missile_miss");
                generation = request.generation(); PacketDistributor.sendToServer(request); stage = 1; return null;
            }
            if (!(mc.player.getVehicle() instanceof UnitEntity owner)
                    || owner.getTestFixtureGeneration() != generation || !owner.hasAppliedUnitDefinition()) return null;
            if (stage == 1 && ready(owner, "11126")) {
                ownerId = owner.getId(); store = model(owner);
                // Query only: the test must not create the initialization it is verifying.
                initializedNormalSounds = SourceObsSoundInstance.loadedModelSoundTable(ownerId,
                        dev.capsulearena.client.audio.SourceSoundResources.unitFormKey("11126"), store);
                initializedAlternateSounds = SourceObsSoundInstance.loadedModelSoundTable(ownerId,
                        dev.capsulearena.client.audio.SourceSoundResources.unitFormKey("11127"), store);
                var expectedSounds = store.getSourceResources().resources().stream().filter(dev.capsulearena.animation.obs.ObsResourceTable.Resource::isSound).toList();
                require(!expectedSounds.isEmpty() && initializedNormalSounds.size() == expectedSounds.size()
                        && initializedAlternateSounds.size() == expectedSounds.size(), "normal/alternate complete sound tables were not loaded before first controlled SOUND");
                initialUnitSounds = dev.capsulearena.client.audio.SourceUnitAudio.snapshot(owner.getUUID());
                require(initialUnitSounds != null && initializedNormalSounds.getLast().allocationId() < initializedAlternateSounds.getFirst().allocationId()
                        && initializedAlternateSounds.getLast().allocationId() < initialUnitSounds.normal().allocationId(),
                        "native active-model/alternate-model/unitE50 sound allocation order differs");
                initializedEffectResources = dev.capsulearena.client.MechVfx.loadedEffectSnapshot(ownerId);
                initializedModelBanks = UnitMeshRenderer.modelAppearanceSnapshot(owner, -1);
                require(initializedModelBanks.size() == 2 && initializedModelBanks.stream()
                                .allMatch(bank -> bank.initialized() && bank.globalInitializations() == 1),
                        "parked form Global/material initialization was deferred until R");
                initializedGlobalEffectBanks = dev.capsulearena.client.MechVfx.obsModelEffectSnapshot(ownerId);
                for (String form : List.of("11126", "11127")) {
                    var global = initializedGlobalEffectBanks.stream().filter(effect -> effect.form().equals(form)
                            && effect.globalScope()).toList();
                    require(global.size() == 3 && global.stream().allMatch(effect -> effect.live() && effect.attached()),
                            "complete source Global children not initialized before first R: " + form);
                    if (form.equals("11127")) require(global.stream().allMatch(effect -> !effect.active()
                                    && effect.parked() && !effect.renderEnabled() && effect.elapsedSeconds() == 0),
                            "initial parked form entered a live queue before R");
                }
                long effectDescriptors = store.getSourceResources().resources().stream()
                        .filter(resource -> resource.type() == dev.capsulearena.animation.obs.ObsDataStore.RES_TYPE_EFFECT).count();
                for (String form : List.of("11126", "11127")) {
                    var effects = initializedEffectResources.stream().filter(effect -> effect.owner().equals("unit-form:" + form)).toList();
                    require(effects.size() == effectDescriptors, "complete CEffect table not constructed for form=" + form);
                    require(effects.stream().filter(effect -> !effect.everAttached()).allMatch(effect -> effect.parked() && !effect.renderEnabled() && effect.elapsed() == 0),
                            "unattached source resource started drawing/advancing before ATTACH");
                }
                for (var candidate : store.getAnimations().values()) {
                    if (candidate.isGlobalScript()) continue;
                    for (var frame : candidate.getEvents().entrySet()) for (var event : frame.getValue()) {
                        if (event.resolvedType() == AnimEventType.SOUND) {
                            action = candidate; soundSlot = event.resourceSlotIndex(); sourceFrame = frame.getKey(); break;
                        }
                    }
                    if (action != null) break;
                }
                require(action != null, "shared model has no literal SOUND descriptor");
                normal = play(owner, 0); stage = 2; return null;
            }
            if (stage == 2 && normal.channelStarted()) {
                if (materialIndex < 0) return null;
                if(!hasPositiveGlobalSubmission("11126",2))return null;
                normalGlobalEffects = dev.capsulearena.client.MechVfx.obsEffectSnapshot(ownerId).stream()
                        .filter(v -> v.globalScope() && v.live()).map(v -> v.id()).toList();
                require(normalGlobalEffects.size() == 3, "literal unit 11126 Global_Script resources were not attached");
                // Controlled material write is a lifecycle sentinel, not an invented source appearance.
                UnitMeshRenderer.applyObsMaterial(owner, materialIndex, 2, .125f, .25f, .375f, 1, 7);
                record(normal, owner); transform(); stage = 3; return null;
            }
            if (stage == 3 && ready(owner, "11127")) {
                require(model(owner) == store, "same-asset forms did not share the immutable model data");
                require(normalGlobalEffects.stream().allMatch(id -> dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(id) != null),
                        "R destroyed the parked model's Global_Script effect resources");
                alternate = play(owner, 1);
                require(!normal.resourceIdentity().equals(alternate.resourceIdentity())
                        && normal.resourceIdentity().commonIndex() == alternate.resourceIdentity().commonIndex(),
                        "two live form models merged their Sound3D ID");
                stage = 4; return null;
            }
            if (stage == 4 && alternate.channelStarted()) {
                if(!hasPositiveGlobalSubmission("11127",4))return null;
                record(alternate, owner); transform(); stage = 5; return null;
            }
            if (stage == 5 && ready(owner, "11126")) {
                var material = UnitMeshRenderer.materialSnapshot(owner, materialIndex, false);
                require(material != null && material.emissive().r() == .125f && material.emissive().g() == .25f
                        && material.emissive().b() == .375f, "R recreated the parked model's original material table");
                require(dev.capsulearena.client.MechVfx.obsEffectSnapshot(ownerId).stream().filter(e -> e.globalScope())
                        .map(e -> e.id()).toList().equals(normalGlobalEffects), "R replayed Global_Script instead of restoring its resources");
                returned = play(owner, 2);
                require(returned.resourceIdentity().equals(normal.resourceIdentity()), "R recreated the parked model's resource ID");
                stage = 6; return null;
            }
            if (stage == 6 && returned.channelStarted()) {
                // An audio callback can finish before this tick's world pass.
                // Seal only after the completed-return state has actually rendered.
                if (!hasPositiveGlobalSubmission("11126",6)) return null;
                record(returned, owner);
                require(CHANNELS.size() == 3 && CHANNELS.stream().allMatch(r -> !r.getAsJsonObject("channelStart")
                        .get("predecessorPlaying").getAsBoolean()), "physical sample predecessor overlapped");
                var appearances = UnitMeshRenderer.modelAppearanceSnapshot(owner, materialIndex);
                require(appearances.size() == 2 && appearances.stream().allMatch(v -> v.globalInitializations() == 1),
                        "Global_Script did not execute exactly once per live form model");
                require(WORLD_FRAMES.size() >= 10, "same-frame actual rendering window incomplete");
                var ages = new HashMap<Integer, Float>(); int parkedSamples = 0;
                for (var frame : WORLD_FRAMES) for (var value : frame.getAsJsonArray("modelEffectBanks")) {
                    var bank = value.getAsJsonObject();
                    if (bank.get("active").getAsBoolean()) ages.remove(bank.get("id").getAsInt());
                    if (!bank.get("active").getAsBoolean() && bank.get("attached").getAsBoolean()) {
                        int id = bank.get("id").getAsInt(); float age = bank.get("elapsedSeconds").getAsFloat();
                        require(bank.get("live").getAsBoolean() && bank.get("parked").getAsBoolean()
                                && !bank.get("renderEnabled").getAsBoolean(), "parked model child entered the live scene");
                        if (ages.containsKey(id)) require(ages.get(id) == age, "parked child clock advanced off-scene");
                        ages.put(id, age); parkedSamples++;
                    }
                }
                require(parkedSamples >= 6, "inactive model child window was not observed");
                require(hasPositiveGlobalSubmission("11126",2)&&hasPositiveGlobalSubmission("11127",4)
                        &&hasPositiveGlobalSubmission("11126",6),"active source-visible Global children did not actually submit across both live models and R return");
                save(true, ""); cleanup(); done = true; return 0;
            }
        } catch (Throwable error) {
            failures++; save(false, error.toString()); cleanup(); done = true;
            CapsuleArena.LOGGER.error("[Arena same-asset forms] FAIL", error); return failures;
        }
        return null;
    }
    private static ObsDataStore model(UnitEntity owner) {
        require(ArenaOriginalNames.sha256(owner.getUnitDefinition().getModelId()).equals("5cc10d9143b2cff082cf5fb373073b13d02d12c9a4d24a97d822d701404fb421"), "wrong source body model");
        return ArenaModelManager.getModel(owner.getUnitDefinition().getModelLocation()).getObsDataStore();
    }
    private static boolean ready(UnitEntity owner, String form) {
        return owner.getUnitId().equals(form) && owner.getTransformAnimationAction().isBlank()
                && owner.getSyncedAttackFsmState() == dev.capsulearena.combat.AttackState.IDLE
                && owner.isSourceTransformInputReady()
                && form.equals(UnitMeshRenderer.lastResolvedBodyUnit(owner.getId()))
                && UnitMeshRenderer.lastRenderedModel(owner.getId()) != null
                && "5cc10d9143b2cff082cf5fb373073b13d02d12c9a4d24a97d822d701404fb421".equals(ArenaOriginalNames.fileStemSha256(UnitMeshRenderer.lastRenderedModel(owner.getId()).getPath(), ".mod"));
    }
    private static void transform() {
        int key = dev.capsulearena.client.ClientSetup.TRANSFORM_KEY.getKey().getValue();
        ArenaKeyboardFixture.key(key, GLFW.GLFW_PRESS); ArenaKeyboardFixture.key(key, GLFW.GLFW_RELEASE);
    }
    private static SourceObsSoundInstance play(UnitEntity owner, int ordinal) {
        var p = owner.position();
        var source = new SourceObsSoundInstance.SourceEvent(owner.getId(), SourceSoundResources.unitFormKey(owner.getUnitId()),
                "form-model-resource-test", action.getAnimationName(), action.getAnimationPath(), sourceFrame, ordinal,
                sourceFrame - 1, sourceFrame, owner.level().getGameTime(), System.nanoTime(), -1, -1, p.x, p.y, p.z);
        var holder = dev.capsulearena.ModSounds.SOURCE_SOUNDS.get(ObsEventProcessor.soundEventIdFromPath(action.getResourcePath(soundSlot)));
        require(holder != null, "source sound is not registered"); var event = holder.get();
        var sound = SourceObsSoundInstance.playResource(event, p.x, p.y, p.z, source, store, action, soundSlot);
        require(sound != null, "source resource playback rejected"); return sound;
    }
    private static void record(SourceObsSoundInstance sound, UnitEntity owner) {
        var gson = new GsonBuilder().create(); var row = new JsonObject();
        row.add("resourceIdentity", gson.toJsonTree(sound.resourceIdentity())); row.add("sourceEvent", gson.toJsonTree(sound.sourceEvent()));
        row.add("channelStart", gson.toJsonTree(sound.channelStartObservation())); row.addProperty("sampleSlotIndex", sound.sampleSlotIndex());
        row.addProperty("actualRenderedBody", UnitMeshRenderer.lastResolvedBodyUnit(owner.getId()));
        row.addProperty("actualRenderedModel", UnitMeshRenderer.lastRenderedModel(owner.getId()).toString()); CHANNELS.add(row);
    }
    public static boolean observes(UnitEntity owner) {
        return !done && ownerId == owner.getId() && SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""));
    }
    public static void beforeWorldFrame() { if (active()) { frameDrawn = false; frameParticleDraws.clear(); frameNodeHistory=null; } }
    public static void observeParticleDraw(dev.capsulearena.vfx.ArenaEffect effect) {
        if (active() && effect.entityId == ownerId) frameParticleDraws.add(effect.effectId);
    }
    /** Real model-space matrices just applied by the production renderer. */
    public static void observeNodeHistory(UnitEntity owner,String form,long modelInstance,
            dev.capsulearena.client.model.BakedArenaModel model,dev.capsulearena.client.animation.AnimationBinding binding,
            float[][] previous,long revisionsBefore,float[][] previousSqt,float sourceFrame,
            boolean transitionDraw,float transitionWeight,boolean partitionDraw) {
        if(!observes(owner))return;
        var row=new JsonObject();row.addProperty("form",form);row.addProperty("modelInstance",modelInstance);
        row.addProperty("revisionsBefore",revisionsBefore);row.addProperty("hadPrevious",previous!=null);
        var locals=binding.copyCurrentLocalPose();var nodes=new java.util.ArrayList<JsonObject>();
        for(int index=0;index<model.getAllBones().size();index++){
            var bone=model.getAllBones().get(index);if(bone.parentIdx<=index)continue;
            float[] parent=previous==null?model.getAllBones().get(bone.parentIdx).restWorldTM:previous[bone.parentIdx];
            float[] expected=dev.capsulearena.vfx.SourceEffectParentState.multiply(locals[index],parent);
            float[] current=binding.getCorrectedWorldTM(index);float maximum=0;
            for(int k=0;k<16;k++)maximum=Math.max(maximum,Math.abs(expected[k]-current[k]));
            require(maximum<=1e-4f,"live forward-parent model state not retained: "+form+" "+bone.name);
            var n=new JsonObject();n.addProperty("index",index);n.addProperty("name",bone.name);n.addProperty("parent",bone.parentIdx);
            var gson=new GsonBuilder().create();n.add("local",gson.toJsonTree(locals[index]));n.add("previousParent",gson.toJsonTree(parent));n.add("currentWorld",gson.toJsonTree(current));
            n.add("currentParent",gson.toJsonTree(binding.getCorrectedWorldTM(bone.parentIdx)));
            n.add("loadParent",gson.toJsonTree(model.getAllBones().get(bone.parentIdx).restWorldTM));n.addProperty("maximumError",maximum);nodes.add(n);
        }
        row.add("forwardNodes",new GsonBuilder().create().toJsonTree(nodes));frameNodeHistory=row;
        // Observation only: actual inputs and outputs of this world-pass
        // production binding. Never drive/seek a pose to make the check pass.
        var gson=new GsonBuilder().create();var sqt=new JsonObject();
        sqt.add("previous",gson.toJsonTree(previousSqt));sqt.add("current",gson.toJsonTree(binding.copyCurrentSourceSqtPose()));
        var targets=new float[model.getAllBones().size()][10];
        for(int i=0;i<targets.length;i++){
            var bone=model.getAllBones().get(i);int track=binding.getClip().getSourceBoneIndexExact(bone.name);
            var t=track>=0?binding.getClip().sampleSQT(track,sourceFrame)
                    :new dev.capsulearena.client.animation.BoneTransform(bone.restScale,bone.restQuaternion,bone.restPosition);
            targets[i]=new float[]{t.sx,t.sy,t.sz,t.qx,t.qy,t.qz,t.qw,t.tx,t.ty,t.tz};
        }
        sqt.add("target",gson.toJsonTree(targets));sqt.addProperty("transitionDraw",transitionDraw);
        sqt.addProperty("weight",transitionWeight);sqt.addProperty("partitionDraw",partitionDraw);
        sqt.addProperty("frame",sourceFrame);sqt.addProperty("animation",binding.getClip().getFilename());row.add("sqtHistory",sqt);
    }
    private static boolean active() { return !done && ownerId >= 0 && SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "")); }
    public static void observeMaterial(UnitEntity owner, int index, dev.capsulearena.client.render.SourceModelMaterialState.Material material) {
        if (!observes(owner) || material == null) return;
        if (materialIndex < 0) materialIndex = index;
        if (index == materialIndex) frameDrawn = true;
    }
    /** A bounded same-world-pass framebuffer stream, never tick-polled old pixels. */
    public static void afterWorldFrame(net.minecraft.client.Camera camera, org.joml.Matrix4f view, org.joml.Matrix4f projection) {
        if (!active()) return;
        var mc = Minecraft.getInstance();
        if (!(mc.player.getVehicle() instanceof UnitEntity owner) || !observes(owner)) return;
        if (!frameDrawn || worldFrames >= 512) return;
        try (var image = net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            var dir = output.getParent().resolve(output.getFileName().toString().replace(".json", "")); Files.createDirectories(dir);
            var path = dir.resolve(String.format(Locale.ROOT, "frame-%04d.png", worldFrames++)); image.writeToFile(path);
            var gson = new GsonBuilder().create(); var row = new JsonObject();
            row.addProperty("stage", stage); row.addProperty("frame", worldFrames); row.addProperty("body", UnitMeshRenderer.lastResolvedBodyUnit(ownerId));
            row.addProperty("model", UnitMeshRenderer.lastRenderedModel(ownerId).toString()); row.addProperty("materialIndex", materialIndex);
            row.add("originalMaterial", gson.toJsonTree(UnitMeshRenderer.materialSnapshot(owner, materialIndex, false)));
            row.add("drawMaterial", gson.toJsonTree(UnitMeshRenderer.materialSnapshot(owner, materialIndex, true)));
            row.add("effects", gson.toJsonTree(dev.capsulearena.client.MechVfx.obsEffectSnapshot(ownerId)));
            row.add("modelEffectBanks", gson.toJsonTree(dev.capsulearena.client.MechVfx.obsModelEffectSnapshot(ownerId)));
            row.add("modelAppearances", gson.toJsonTree(UnitMeshRenderer.modelAppearanceSnapshot(owner, materialIndex)));
            require(frameNodeHistory!=null&&frameNodeHistory.get("form").getAsString().equals(UnitMeshRenderer.lastResolvedBodyUnit(ownerId)),"current actual form node-state observation missing");
            row.add("nodeHistory",frameNodeHistory.deepCopy());frameNodeHistory=null;
            row.add("playbackAdvance",gson.toJsonTree(UnitMeshRenderer.lastPlaybackAdvance(owner)));
            row.add("playbackRestore",gson.toJsonTree(UnitMeshRenderer.lastModelPlaybackRestore(owner)));
            row.add("actualParticleDrawIds", gson.toJsonTree(frameParticleDraws));
            row.add("camera", gson.toJsonTree(camera.getPosition())); row.add("view", gson.toJsonTree(view.get(new float[16])));
            row.add("projection", gson.toJsonTree(projection.get(new float[16])));
            row.addProperty("framebuffer", root().relativize(path).toString().replace('\\','/')); WORLD_FRAMES.add(row);
            var a = new JsonObject(); a.addProperty("kind", "actual-form-model-world-frame"); a.addProperty("path", row.get("framebuffer").getAsString());
            a.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)))); ARTIFACTS.add(a);
        } catch (Exception e) { throw new IllegalStateException("same-world-frame form capture failed", e); }
    }
    private static void require(boolean value, String error) { if (!value) throw new IllegalStateException(error); }
    /** Actual same-frame evidence, not a render-enable request. Hidden source
     * nodes stay hidden; only a nonempty visible subset must really submit. */
    private static boolean hasPositiveGlobalSubmission(String form,int phase){
        for(var frame:WORLD_FRAMES){
            if(frame.get("stage").getAsInt()!=phase||!frame.get("body").getAsString().equals(form))continue;
            var banks=new ArrayList<JsonObject>();
            for(var value:frame.getAsJsonArray("modelEffectBanks")){
                var bank=value.getAsJsonObject();if(bank.get("form").getAsString().equals(form)&&bank.get("active").getAsBoolean()&&bank.get("globalScope").getAsBoolean())banks.add(bank);
            }
            if(banks.size()!=3||banks.stream().anyMatch(b->!b.get("live").getAsBoolean()||!b.get("attached").getAsBoolean()||b.get("parked").getAsBoolean()))continue;
            var draws=new HashSet<Integer>();for(var id:frame.getAsJsonArray("actualParticleDrawIds"))draws.add(id.getAsInt());
            if(banks.stream().noneMatch(b->b.get("renderEnabled").getAsBoolean()))continue;
            if(banks.stream().allMatch(b->draws.contains(b.get("id").getAsInt())==b.get("renderEnabled").getAsBoolean()))return true;
        }return false;
    }
    private static Path root() { return Path.of(System.getProperty("capsulearena.tests.projectRoot", ".")).toAbsolutePath(); }
    private static void save(boolean passed, String error) {
        try {
            var gson = new GsonBuilder().setPrettyPrinting().create(); var r = new JsonObject();
            r.addProperty("scenario", SCENARIO); r.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            r.addProperty("capturedAtUtc", Instant.now().toString()); r.addProperty("passed", passed); r.addProperty("error", error);
            r.add("actualChannels", gson.toJsonTree(CHANNELS)); r.addProperty("scope", "actual R + actual body renderer + controlled source-resource audio; not weapon-input or original PCM parity");
            r.add("normalGlobalEffectIds", gson.toJsonTree(normalGlobalEffects)); r.add("worldFrames", gson.toJsonTree(WORLD_FRAMES));
            r.add("initializedNormalSoundTable", gson.toJsonTree(initializedNormalSounds));
            r.add("initializedAlternateSoundTable", gson.toJsonTree(initializedAlternateSounds));
            r.add("initializedUnitSoundBank", gson.toJsonTree(initialUnitSounds));
            r.add("initializedEffectResources", gson.toJsonTree(initializedEffectResources));
            r.add("initializedModelBanks", gson.toJsonTree(initializedModelBanks));
            r.add("initializedGlobalEffectBanks", gson.toJsonTree(initializedGlobalEffectBanks));
            r.addProperty("initializationScope", "ordered resource and all-group Global/model-material initialization before first R; native first-pose/OBB/full animation allocation/CRT remain open");
            r.addProperty("materialWriteScope", "controlled-emissive-lifecycle-sentinel-not-source-appearance-or-original-pixel-parity");
            Files.createDirectories(output.getParent()); Files.writeString(output, gson.toJson(r) + "\n");
            var a = new JsonObject(); a.addProperty("path", root().relativize(output).toString().replace('\\','/'));
            a.addProperty("kind", "actual-same-asset-form-sound-trace"); a.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(output))));
            ARTIFACTS.add(a); CapsuleArena.LOGGER.info("[Arena same-asset forms] passed={} channels={} receipt={}", passed, CHANNELS.size(), output);
        } catch (Exception e) { throw new IllegalStateException("form sound evidence failure", e); }
    }
}
