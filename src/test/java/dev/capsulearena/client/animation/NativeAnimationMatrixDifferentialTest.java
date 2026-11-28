package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaAniParser;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.security.MessageDigest;
import static org.junit.jupiter.api.Assertions.*;

class NativeAnimationMatrixDifferentialTest {
    private static final Path ASSETS = Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
    private static final Path ORACLE = Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"native-animation-matrices.json"));
    private static final float MATRIX_TOLERANCE = 0.0001f;

    @Test
    void unanimatedSourceBranchesMatchNativeAcrossCompleteWindows() throws Exception {
        compare(true);
    }

    @Test
    void everyModelNodeMatchesNativeAtQuarterFrameIntervals() throws Exception {
        compare(false);
    }

    @Test
    void explicitInstanceHistorySurvivesInterleavedBindingUse() throws Exception {
        var audit = JsonParser.parseString(Files.readString(ORACLE)).getAsJsonObject();
        JsonObject fixture = null;
        for (var entry : audit.getAsJsonArray("fixtures")) {
            if (entry.getAsJsonObject().get("modelId").getAsString().equals(OriginalNames.modelId(11126))) fixture = entry.getAsJsonObject();
        }
        assertNotNull(fixture);
        var model = new BakedArenaModel(ZoaModParser.parse(Files.readAllBytes(ASSETS.resolve("models/" + OriginalNames.modelId(11126) + ".mod")), OriginalNames.modelId(11126)));
        var clip = new AnimationClip(ZoaAniParser.parse(Files.readAllBytes(ASSETS.resolve("animations/27434.ani")), "27434"));
        var shared = new AnimationBinding(clip, model);
        var pose = new SkeletonPose(clip.getBoneCount());
        pose.computeFromClip(clip, 0);
        shared.applyToModel(pose, null);
        float[][] firstInstance = shared.copyCurrentWorldPose();
        pose.computeFromClip(clip, 100);
        shared.applyToModel(pose, null);
        float[][] secondInstance = shared.copyCurrentWorldPose();
        float secondParentY = secondInstance[114][13];
        pose.computeFromClip(clip, 0.25f);
        shared.applyToModel(pose, firstInstance);
        try (var input = new java.io.DataInputStream(new java.util.zip.GZIPInputStream(
                Files.newInputStream(Path.of(fixture.get("matrixFile").getAsString()))))) {
            for (int i = 0; i < 1 + model.getAllBones().size() * 16; i++) readFloat(input);
            assertEquals(0.25f, readFloat(input));
            for (int node = 0; node < model.getAllBones().size(); node++) {
                for (int component = 0; component < 16; component++) {
                    assertEquals(readFloat(input), shared.getCorrectedWorldTM(node)[component], MATRIX_TOLERANCE);
                }
            }
        }
        assertEquals(secondParentY, secondInstance[114][13], "owned snapshots must not be mutated by another instance");
    }

    private static void compare(boolean unanimatedOnly) throws Exception {
        var audit = JsonParser.parseString(Files.readString(ORACLE)).getAsJsonObject();
        var failures = new ArrayList<String>();
        int comparisons = 0;
        float maximumError = 0;
        for (var entry : audit.getAsJsonArray("fixtures")) {
            JsonObject fixture = entry.getAsJsonObject();
            String modelId = fixture.get("modelId").getAsString();
            String animationId = fixture.get("animationId").getAsString();
            byte[] modelBytes = Files.readAllBytes(ASSETS.resolve("models/" + modelId + ".mod"));
            byte[] animationBytes = Files.readAllBytes(ASSETS.resolve("animations/" + animationId + ".ani"));
            assertEquals(fixture.get("modelSha256").getAsString(), sha(modelBytes));
            assertEquals(fixture.get("animationSha256").getAsString(), sha(animationBytes));
            var model = new BakedArenaModel(ZoaModParser.parse(modelBytes, modelId));
            var clip = new AnimationClip(ZoaAniParser.parse(animationBytes, animationId));
            var binding = new AnimationBinding(clip, model);
            for (var bone : model.getAllBones()) {
                for (String aniName : clip.getBoneNames()) {
                    if (aniName.equalsIgnoreCase(bone.name) && !aniName.equals(bone.name)) {
                        System.out.println("native-case " + modelId + " MOD=" + bone.name + " ANI=" + aniName);
                    }
                }
            }
            var pose = new SkeletonPose(clip.getBoneCount());
            var names = fixture.getAsJsonArray("nodeNames");
            assertEquals(names.size(), model.getAllBones().size());
            float pairMaximum = 0;
            var nodeErrors = new java.util.TreeMap<String, Float>();
            String worst = "";
            byte[] compressed = Files.readAllBytes(Path.of(fixture.get("matrixFile").getAsString()));
            assertEquals(fixture.get("matrixFileSha256").getAsString(), sha(compressed));
            try (var captured = new java.io.DataInputStream(new java.util.zip.GZIPInputStream(
                    new java.io.ByteArrayInputStream(compressed)))) {
            for (int sampleIndex = 0; sampleIndex < fixture.get("sampleCount").getAsInt(); sampleIndex++) {
                float frame = readFloat(captured);
                pose.computeFromClip(clip, frame);
                binding.applyToModel(pose);
                if (modelId.equals("5020") && frame == 199.25f && !unanimatedOnly) {
                    var sqt = clip.sampleSQT(clip.getBoneIndex("Bipcore"), frame);
                    System.out.println("javaSQT " + new com.google.gson.Gson().toJson(sqt));
                    System.out.println("javaRoot " + java.util.Arrays.toString(binding.getCorrectedWorldTM(1)));
                }
                for (int node = 0; node < names.size(); node++) {
                    String name = names.get(node).getAsString();
                    assertEquals(name, model.getAllBones().get(node).name);
                    float[] expected = new float[16];
                    for (int i = 0; i < 16; i++) expected[i] = readFloat(captured);
                    if (unanimatedOnly && !binding.getBoneBindingStatus(name).equals("source-static")) continue;
                    float[] actual = binding.getCorrectedWorldTM(node);
                    comparisons++;
                    for (int component = 0; component < 16; component++) {
                        float error = Math.abs(actual[component] - expected[component]);
                        assertTrue(Float.isFinite(error));
                        if (error > MATRIX_TOLERANCE) nodeErrors.merge(name, error, Math::max);
                        if (error > pairMaximum) {
                            pairMaximum = error;
                            worst = name + ":frame=" + frame + ":component=" + component
                                    + ":java=" + actual[component] + ":native=" + expected[component];
                        }
                    }
                }
            }
            assertEquals(-1, captured.read(), "native capture must have no unread rows");
            }
            System.out.println("native-matrix " + modelId + "/" + animationId
                    + " unanimatedOnly=" + unanimatedOnly + " maxError=" + pairMaximum + " " + worst);
            System.out.println("native-node-errors " + modelId + " " + nodeErrors);
            if (pairMaximum > MATRIX_TOLERANCE) failures.add(modelId + "/" + animationId + " " + worst);
            maximumError = Math.max(maximumError, pairMaximum);
        }
        assertTrue(comparisons > 0);
        assertTrue(failures.isEmpty(), "native matrix maxError=" + maximumError + ": " + failures);
    }

    private static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static float readFloat(java.io.DataInputStream input) throws Exception {
        return Float.intBitsToFloat(Integer.reverseBytes(input.readInt()));
    }
}
