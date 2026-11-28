package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.client.model.ArenaModelManager;
import dev.capsulearena.network.BareMetalTestControlPayload;
import dev.capsulearena.vfx.ArenaEffect;
import dev.capsulearena.vfx.ArenaEffectDef;
import dev.capsulearena.vfx.ArenaEffectManager;
import dev.capsulearena.vfx.ArenaEffectRenderer;
import dev.capsulearena.vfx.ArenaEmitter;
import dev.capsulearena.vfx.ArenaEmitterDef;
import dev.capsulearena.vfx.ArenaLiveParticle;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** Real-client proof that a source CMeshEmitter reaches model-backed draw submission. */
public final class ArenaBareMetalMeshParticleTest {
    public static final String CORPUS_SCENARIO = "runtime_render_mesh_particle_corpus";
    public static final String HEADER_SCENARIO = "runtime_render_model_header_mesh";
    private static final int CORPUS_MODEL_COUNT = 380;
    private static final int CORPUS_EFFECT_CASE_COUNT = 366;
    private static final String SOURCE_EMPTY_MODEL = "2528.mod";
    private static final SourceCase BASELINE = new SourceCase("0000", new String[] {"0398.mod"});
    private static final SourceCase SPINNING = new SourceCase("0089", new String[] {"0398.mod"});
    private static final SourceCase MESH_THEN_SPRITE = new SourceCase("0004", new String[] {"0802.mod"});
    private static final SourceCase[] RECOVERED = {
            new SourceCase("0559", new String[] {"2118.mod"}),
            new SourceCase("0578", new String[] {"2176.mod"}),
            new SourceCase("0928", new String[] {"2863.mod"}),
            new SourceCase("1150", new String[] {"3236.mod", "3237.mod"}),
            new SourceCase("2745", new String[] {"6841.mod"}),
            new SourceCase("2746", new String[] {"6842.mod"})
    };

    private static Stage stage = Stage.PREPARE;
    private static int stageTicks;
    private static int failures;
    private static int effectId = -1;
    private static int sourceCaseIndex;
    private static long[] drawsBefore = new long[0];
    private static SourceCase[] corpusCases;
    private static String corpusLoadFailure = "";
    private static int completedModelCount;
    private static boolean corpusParticleForced;
    /** Effects recreated because they finished before the corpus particle could be forced. */
    private static int finishedEffectRestarts;
    private static final int FINISHED_EFFECT_RESTART_LIMIT = 3;
    private static int completedSourceEmptyModelCount;
    private static final List<FramebufferCase> corpusFramebufferCases = new ArrayList<>();
    private static NativeImage corpusBeforeImage;
    private static Path corpusFramebufferDirectory;
    private static boolean corpusCaptureRequested;
    private static boolean corpusCaptureComplete;
    private static long[] corpusPendingDrawDeltas = new long[0];
    private static int corpusPendingParticles;
    private static boolean corpusPendingSpriteState;

    private ArenaBareMetalMeshParticleTest() {}

    static void resetForBatch() {
        if (corpusBeforeImage != null) {
            corpusBeforeImage.close();
            corpusBeforeImage = null;
        }
        stage = Stage.PREPARE;
        stageTicks = 0;
        failures = 0;
        effectId = -1;
        sourceCaseIndex = 0;
        drawsBefore = new long[0];
        completedModelCount = 0;
        corpusParticleForced = false;
        finishedEffectRestarts = 0;
        completedSourceEmptyModelCount = 0;
        corpusFramebufferCases.clear();
        corpusFramebufferDirectory = null;
        corpusCaptureRequested = false;
        corpusCaptureComplete = false;
        corpusPendingDrawDeltas = new long[0];
        corpusPendingParticles = 0;
        corpusPendingSpriteState = false;
    }

    /** @return null while running, otherwise the final failure count. */
    public static Integer tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || minecraft.getSingleplayerServer() == null) return null;
        stageTicks++;

        return switch (stage) {
            case PREPARE -> {
                PacketDistributor.sendToServer(new BareMetalTestControlPayload("10001"));
                advance(Stage.WAIT_SOURCE);
                yield null;
            }
            case WAIT_SOURCE -> waitForSource();
            case SAMPLE -> sample();
            case COMPLETE -> finish();
        };
    }

    private static Integer waitForSource() {
        UnitEntity entity = currentMachine();
        int minimumWait = sourceCaseIndex == 0 ? 20 : 1;
        if (entity == null || !"10001".equals(entity.getUnitId())
                || stageTicks < minimumWait) return null;
        SourceCase[] cases = sourceCases();
        if (cases.length == 0) {
            fail(corpusLoadFailure.isBlank()
                    ? "source mesh corpus is empty" : corpusLoadFailure);
            return finish();
        }
        if (corpusSourceMode() && corpusFramebufferDirectory == null) {
            try {
                corpusFramebufferDirectory = project().resolve(
                        ("run/"+ContentIdentity.researchPrefix()+"tests/mesh-corpus-framebuffer-") + UUID.randomUUID());
                Files.createDirectories(corpusFramebufferDirectory);
            } catch (Exception exception) {
                fail("could not create mesh corpus framebuffer directory: "
                        + exception.getMessage());
                return finish();
            }
        }
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        SourceCase sourceCase = currentSourceCase();
        String effectPath = "Fxrs\\" + sourceCase.zfxId() + ".zfx";
        ArenaEffectDef definition = manager.getOrLoadEffectDef(effectPath);
        if (definition == null) {
            fail("source " + effectPath + " did not load");
            return finish();
        }
        drawsBefore = new long[sourceCase.modelNames().length];
        for (int index = 0; index < sourceCase.modelNames().length; index++) {
            String modelName = sourceCase.modelNames()[index];
            boolean sourceMesh = definition.emitters.stream().anyMatch(emitter ->
                    emitter.emitterType == ArenaEmitterDef.EmitterType.MESH
                            && emitter.meshModelName.equalsIgnoreCase(modelName));
            if (!sourceMesh) {
                fail(effectPath + " lost source mesh emitter model " + modelName);
                return finish();
            }
            drawsBefore[index] = ArenaEffectRenderer.renderedMeshParticleDrawCount(modelName);
        }
        Vec3 position = entity.position().add(0.0, entity.getBbHeight() + 1.0, 0.0);
        effectId = manager.createEffect(definition, entity.getId(), position);
        corpusParticleForced = false;
        advance(Stage.SAMPLE);
        return null;
    }

    private static Integer sample() {
        if (corpusSourceMode() && corpusCaptureComplete) {
            corpusCaptureComplete = false;
            return completeCurrentSourceCase(
                    corpusPendingDrawDeltas, corpusPendingParticles,
                    corpusPendingSpriteState);
        }
        if (corpusSourceMode() && corpusCaptureRequested) return null;
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        ArenaEffect effect = manager.getEffect(effectId);
        SourceCase sourceCase = currentSourceCase();
        if (corpusSourceMode() && !corpusParticleForced && effect == null) {
            // A short effect can finish within one long render frame before this tick forces its
            // corpus particle (0048 under load). Recreate it for the same case (bounded).
            if (++finishedEffectRestarts > FINISHED_EFFECT_RESTART_LIMIT) {
                fail("source " + sourceCase.zfxId() + " finished before its corpus particle in every attempt");
                return finish();
            }
            advance(Stage.WAIT_SOURCE);
            return null;
        }
        if (corpusSourceMode() && !corpusParticleForced) {
            // Several client ticks may execute before one render frame. Wait
            // for the real owning-effect update; an identity frame would hide
            // the missing parent transform and invalidate the spatial probe.
            if (effect != null && effect.getEmitters().stream()
                    .anyMatch(emitter -> !emitter.hasSourceParticleFrame())) {
                if (stageTicks > 30) {
                    fail("source " + sourceCase.zfxId()
                            + " never entered its owning-effect render update");
                    return finish();
                }
                return null;
            }
            boolean forced = false;
            if (effect != null) {
                var selected = java.util.Set.of(sourceCase.modelNames());
                for (ArenaEmitter emitter : effect.getEmitters()) {
                    if (emitter.def.emitterType == ArenaEmitterDef.EmitterType.MESH
                            && selected.contains(emitter.def.meshModelName.toLowerCase())) {
                        forced |= emitter.forceOneTestParticle();
                    }
                }
            }
            if (!forced) {
                fail("source " + sourceCase.zfxId()
                        + " could not create a source mesh corpus particle after one production tick");
                return finish();
            }
            corpusParticleForced = true;
            forceSourcePitchProbe(effect);
            return null;
        }
        forceSourcePitchProbe(effect);
        boolean allDrawn = true;
        boolean allRotated = true;
        boolean spriteState = corpusSourceMode() || !"0004".equals(sourceCase.zfxId()) ||
                ArenaEffectRenderer.spriteCullDisabled(effectId)&&ArenaEffectRenderer.spriteFogDisabled(effectId);
        long[] drawDeltas = new long[sourceCase.modelNames().length];
        for (int index = 0; index < sourceCase.modelNames().length; index++) {
            drawDeltas[index] = ArenaEffectRenderer.renderedMeshParticleDrawCount(
                    sourceCase.modelNames()[index]) - drawsBefore[index];
            ArenaEffectRenderer.MeshRotationProbe probe =
                    ArenaEffectRenderer.meshRotationProbe(sourceCase.modelNames()[index]);
            String modelName = sourceCase.modelNames()[index];
            if (SOURCE_EMPTY_MODEL.equals(modelName)) {
                var modelLocation = ResourceLocation.fromNamespaceAndPath(
                        ContentIdentity.namespace(), (ContentIdentity.root()+"/models/2528.mod"));
                var baked = ArenaModelManager.getModel(modelLocation);
                allDrawn &= drawDeltas[index] == 0 && baked != null
                        && baked.getMeshBones().isEmpty();
            } else {
                allDrawn &= drawDeltas[index] > 0;
            }
            boolean spinEnabled = effect != null && effect.getEmitters().stream().anyMatch(em ->
                    em.def.emitterType == ArenaEmitterDef.EmitterType.MESH && em.def.meshModelName.equalsIgnoreCase(modelName) && em.def.spinParticles);
            float expectedY = spinEnabled ? (float)Math.cos(1) : 1;
            float expectedZ = spinEnabled ? -(float)Math.sin(1) : 0;
            if (corpusSourceMode()) {
                allRotated &= probe != null
                        && Float.isFinite(probe.x())
                        && Float.isFinite(probe.y())
                        && Float.isFinite(probe.z());
            } else {
                allRotated &= probe != null
                        && Math.abs(probe.x()) < 0.0001f
                        && Math.abs(probe.y() - expectedY) < 0.0001f
                        && Math.abs(probe.z() - expectedZ) < 0.0001f;
            }
        }
        int minimumSampleTicks = corpusSourceMode() ? 2 : 10;
        if (stageTicks >= minimumSampleTicks && allDrawn && allRotated && spriteState) {
            if (!corpusSourceMode() && !recoveredSourceMode()) {
                try {
                    ArenaParticleShaderClientProbe.capture(sourceCase.zfxId(), effect);
                } catch (Exception exception) {
                    fail("actual particle shader framebuffer probe: " + exception);
                    return finish();
                }
            }
            int particles = effect != null ? effect.activeParticleCount() : 0;
            if (corpusSourceMode()) {
                corpusPendingDrawDeltas = drawDeltas.clone();
                corpusPendingParticles = particles;
                corpusPendingSpriteState = spriteState;
                corpusCaptureRequested = true;
                return null;
            }
            return completeCurrentSourceCase(drawDeltas, particles, spriteState);
        }
        if (stageTicks > (corpusSourceMode() ? 30 : 80)) {
            fail("source " + sourceCase.zfxId() + " models "
                    + String.join(",", sourceCase.modelNames())
                    + " did not all produce model-backed draw submissions; deltas="
                    + java.util.Arrays.toString(drawDeltas));
            return finish();
        }
        return null;
    }

    private static Integer completeCurrentSourceCase(
            long[] drawDeltas, int particles, boolean spriteState) {
        ArenaEffectManager manager = ArenaEffectManager.getInstance();
        ArenaEffect effect = manager.getEffect(effectId);
        SourceCase sourceCase = currentSourceCase();
        CapsuleArena.LOGGER.info(
                "[ArenaBareMetalMeshParticleTest] source={} models={} drawDeltas={} "
                        + "liveParticles={} sourcePitchProbe=trunc(1.99)-or-disabled-identity spriteCullDisabled={}",
                sourceCase.zfxId(), String.join(",", sourceCase.modelNames()),
                Arrays.toString(drawDeltas), particles, spriteState);
        completedModelCount += sourceCase.modelNames().length;
        if (Arrays.asList(sourceCase.modelNames()).contains(SOURCE_EMPTY_MODEL)) {
            completedSourceEmptyModelCount++;
        }
        if (effect != null) {
            if (corpusSourceMode()) manager.destroyEffect(effectId);
            else manager.stopEffect(effectId);
        }
        sourceCaseIndex++;
        if (sourceCaseIndex < sourceCases().length) {
            advance(Stage.WAIT_SOURCE);
        } else {
            advance(Stage.COMPLETE);
        }
        return null;
    }

    private static void forceSourcePitchProbe(ArenaEffect effect) {
        if (effect == null) return;
        for (ArenaEmitter emitter : effect.getEmitters()) {
            if (emitter.def.emitterType != ArenaEmitterDef.EmitterType.MESH) continue;
            for (ArenaLiveParticle particle : emitter.getParticles()) {
                if (!particle.alive) continue;
                particle.sourceSpinStartX = particle.sourceSpinStartZ = 0;
                particle.sourceSpinStartY = 1.99f;
                particle.sourceSpinRateX = particle.sourceSpinRateY = particle.sourceSpinRateZ = 0;
                particle.rotationX = 101; particle.rotationY = 103; particle.rotationZ = 107;
            }
        }
    }

    /** Capture the already-rendered world immediately before the isolated corpus effect. */
    public static void beforeCorpusRender() {
        if (!corpusSourceMode() || !corpusCaptureRequested
                || corpusBeforeImage != null) return;
        corpusBeforeImage = Screenshot.takeScreenshot(
                Minecraft.getInstance().getMainRenderTarget());
    }

    /** Render only the currently selected corpus effect through the production renderer. */
    public static void renderCorpus(Camera camera, float partialTick) {
        if (!corpusSourceMode()) return;
        ArenaEffect effect = ArenaEffectManager.getInstance().getEffect(effectId);
        if (effect != null) ArenaEffectRenderer.render(List.of(effect), camera, partialTick);
    }

    /** Capture the same framebuffer after the isolated corpus effect and persist all pixels. */
    public static void afterCorpusRender() {
        if (!corpusSourceMode() || !corpusCaptureRequested
                || corpusBeforeImage == null) return;
        NativeImage before = corpusBeforeImage;
        corpusBeforeImage = null;
        SourceCase sourceCase = currentSourceCase();
        try (before; NativeImage after = Screenshot.takeScreenshot(
                Minecraft.getInstance().getMainRenderTarget())) {
            int width = after.getWidth();
            int height = after.getHeight();
            if (width != before.getWidth() || height != before.getHeight()) {
                throw new IllegalStateException("framebuffer resized inside corpus effect pass");
            }
            int changed = 0;
            int minX = width, minY = height, maxX = -1, maxY = -1;
            String stem = String.format("case-%03d-%s", sourceCaseIndex, sourceCase.zfxId());
            Path beforePath = corpusFramebufferDirectory.resolve(stem + "-before.png");
            Path afterPath = corpusFramebufferDirectory.resolve(stem + "-after.png");
            Path diffPath = corpusFramebufferDirectory.resolve(stem + "-diff.png");
            try (NativeImage diff = new NativeImage(width, height, true)) {
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        boolean different = before.getPixelRGBA(x, y)
                                != after.getPixelRGBA(x, y);
                        diff.setPixelRGBA(x, y, different ? 0xffffffff : 0xff000000);
                        if (different) {
                            changed++;
                            minX = Math.min(minX, x);
                            minY = Math.min(minY, y);
                            maxX = Math.max(maxX, x);
                            maxY = Math.max(maxY, y);
                        }
                    }
                }
                before.writeToFile(beforePath);
                after.writeToFile(afterPath);
                diff.writeToFile(diffPath);
            }
            corpusFramebufferCases.add(new FramebufferCase(
                    sourceCaseIndex, sourceCase.zfxId(), List.of(sourceCase.modelNames()),
                    width, height, changed,
                    changed == 0 ? 0 : minX, changed == 0 ? 0 : minY,
                    changed == 0 ? 0 : maxX - minX + 1,
                    changed == 0 ? 0 : maxY - minY + 1,
                    corpusPendingParticles, corpusPendingDrawDeltas.clone(),
                    relative(beforePath), relative(afterPath), relative(diffPath),
                    hash(beforePath), hash(afterPath), hash(diffPath)));
            corpusCaptureRequested = false;
            corpusCaptureComplete = true;
        } catch (Exception exception) {
            corpusCaptureRequested = false;
            fail("mesh corpus framebuffer capture failed: " + exception.getMessage());
            advance(Stage.COMPLETE);
        }
    }

    private static Path project() {
        return Path.of(System.getProperty(
                ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath().normalize();
    }

    private static String relative(Path path) {
        return project().relativize(path.toAbsolutePath().normalize())
                .toString().replace('\\', '/');
    }

    private static String hash(Path path) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(Files.readAllBytes(path)));
    }

    private static UnitEntity currentMachine() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && minecraft.player.getVehicle() instanceof UnitEntity machine
                ? machine : null;
    }

    private static boolean recoveredSourceMode() {
        return "runtime_render_recovered_mesh_particle".equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, "").trim());
    }

    private static boolean corpusSourceMode() {
        String current=System.getProperty(ArenaScenarioTests.SCENARIOS_PROP," ").trim();
        return CORPUS_SCENARIO.equals(current)||HEADER_SCENARIO.equals(current);
    }
    private static boolean headerSourceMode(){return HEADER_SCENARIO.equals(System.getProperty(ArenaScenarioTests.SCENARIOS_PROP,"").trim());}

    private static SourceCase[] sourceCases() {
        if(headerSourceMode())return new SourceCase[]{new SourceCase("0130",new String[]{"0506.mod"})};
        if (corpusSourceMode()) return loadCorpusCases();
        return recoveredSourceMode() ? RECOVERED
                : new SourceCase[] {BASELINE, SPINNING, MESH_THEN_SPRITE};
    }

    private static SourceCase[] loadCorpusCases() {
        if (corpusCases != null) return corpusCases;
        try {
            // A table of the original content: read through the content boundary, which serves it from
            // the class path, the original folder or the content packs alike.
            String location = "assets/" + ContentIdentity.namespace() + ("/"+ContentIdentity.root()+"/mesh-client-corpus.json");
            var stream = dev.capsulearena.content.PrivateContentStreams.open(location);
            if (stream == null) throw new IllegalStateException("missing " + location);
            List<SourceCase> cases = new ArrayList<>();
            int modelCount = 0;
            try (var reader = new InputStreamReader(
                    stream, StandardCharsets.UTF_8)) {
                var root = JsonParser.parseReader(reader).getAsJsonObject();
                if (root.get("modelCount").getAsInt() != CORPUS_MODEL_COUNT
                        || root.get("effectCaseCount").getAsInt()
                        != CORPUS_EFFECT_CASE_COUNT) {
                    throw new IllegalStateException("mesh corpus header drift");
                }
                for (var value : root.getAsJsonArray("cases")) {
                    var item = value.getAsJsonObject();
                    List<String> models = new ArrayList<>();
                    for (var model : item.getAsJsonArray("models")) {
                        models.add(model.getAsString().toLowerCase());
                    }
                    modelCount += models.size();
                    cases.add(new SourceCase(item.get("effectId").getAsString(),
                            models.toArray(String[]::new)));
                }
            }
            if (cases.size() != CORPUS_EFFECT_CASE_COUNT
                    || modelCount != CORPUS_MODEL_COUNT) {
                throw new IllegalStateException("mesh corpus body drift");
            }
            corpusCases = cases.toArray(SourceCase[]::new);
        } catch (Exception exception) {
            corpusLoadFailure = "could not load exhaustive source mesh corpus: "
                    + exception.getMessage();
            corpusCases = new SourceCase[0];
        }
        return corpusCases;
    }

    private static SourceCase currentSourceCase() {
        return sourceCases()[sourceCaseIndex];
    }

    private static void advance(Stage next) {
        stage = next;
        stageTicks = 0;
        CapsuleArena.LOGGER.info("[ArenaBareMetalMeshParticleTest] stage={}", next);
    }

    private static void fail(String message) {
        failures++;
        CapsuleArena.LOGGER.error("[ArenaBareMetalMeshParticleTest] {}", message);
    }

    private static Integer finish() {
        if (failures == 0) {
            if (corpusSourceMode()) {
                int cases=headerSourceMode()?1:CORPUS_EFFECT_CASE_COUNT,models=headerSourceMode()?1:CORPUS_MODEL_COUNT;
                if (sourceCaseIndex != cases
                        || completedModelCount != models
                        || completedSourceEmptyModelCount != (headerSourceMode()?0:1)
                        || corpusFramebufferCases.size() != cases
                        ||headerSourceMode()&&corpusFramebufferCases.getFirst().changedPixels()<=0) {
                    fail("exhaustive corpus completion drift: cases=" + sourceCaseIndex
                            + " models=" + completedModelCount
                            + " sourceEmpty=" + completedSourceEmptyModelCount
                            + " framebufferCases=" + corpusFramebufferCases.size());
                } else if(headerSourceMode()) {
                    CapsuleArena.LOGGER.info("[ArenaBareMetalMeshParticleTest] PASS source model-header subset effects=1 models=1 drawableModels=1 sourceEmptyModels=0 actualRenderer=true imposedParticleFixture=true originalPixelParity=false");
                } else {
                    CapsuleArena.LOGGER.info(
                            "[ArenaBareMetalMeshParticleTest] PASS exhaustive source ZFX mesh corpus effects={} models={} drawableModels=379 sourceEmptyModels=1 sourceEmptyId=2528.mod actualRenderer=true finiteRotationProbe=true oneClientOneWorld=true",
                            sourceCaseIndex, completedModelCount);
                }
            } else {
                CapsuleArena.LOGGER.info(
                        "[ArenaBareMetalMeshParticleTest] PASS source ZFX mesh model rendering "
                                + "+ native integer yaw/pitch/roll conversion mode={}",
                        recoveredSourceMode() ? "recovered-all-seven" : "baseline-0398");
            }
        }
        if (corpusSourceMode()) {
            FramebufferResult result = new FramebufferResult(
                    1, headerSourceMode()?HEADER_SCENARIO:CORPUS_SCENARIO, Instant.now().toString(),
                    failures == 0, failures == 0 ? "" : "mesh corpus test failure",
                    headerSourceMode()?1:CORPUS_EFFECT_CASE_COUNT, headerSourceMode()?1:CORPUS_MODEL_COUNT,
                    corpusFramebufferDirectory == null ? ""
                            : relative(corpusFramebufferDirectory),
                    List.copyOf(corpusFramebufferCases));
            try {
                Files.writeString(project().resolve(
                                headerSourceMode()?(ContentIdentity.researchPrefix()+"status/model-header-mesh-framebuffer.json"):(ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"mesh-particle-corpus-framebuffer.json")),
                        new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n");
            } catch (Exception exception) {
                fail("cannot persist mesh corpus framebuffer evidence: "
                        + exception.getMessage());
            }
        }
        if (corpusBeforeImage != null) {
            corpusBeforeImage.close();
            corpusBeforeImage = null;
        }
        return failures;
    }

    private enum Stage { PREPARE, WAIT_SOURCE, SAMPLE, COMPLETE }

    private record SourceCase(String zfxId, String[] modelNames) {}

    public record FramebufferCase(
            int caseIndex, String effectId, List<String> models,
            int framebufferWidth, int framebufferHeight, int changedPixels,
            int changedBoundsX, int changedBoundsY,
            int changedBoundsWidth, int changedBoundsHeight,
            int liveParticles, long[] drawDeltas,
            String beforePath, String afterPath, String diffPath,
            String beforeSha256, String afterSha256, String diffSha256) {}

    public record FramebufferResult(
            int schemaVersion, String scenario, String capturedAtUtc,
            boolean passed, String failure, int effectCaseCount, int modelCount,
            String artifactDirectory, List<FramebufferCase> cases) {}
}
