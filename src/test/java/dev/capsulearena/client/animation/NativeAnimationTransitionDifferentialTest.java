package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaAniParser;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;

class NativeAnimationTransitionDifferentialTest {
    private static final Path ASSETS = Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()));
    private static final Path FIXTURE = Path.of(
            (ContentIdentity.researchPrefix()+"map/native-animation/0209-0661-0618-transition.f32.gz"));

    @Test
    void modelNodeSnapshotTransitionMatchesCurrentDll() throws Exception {
        var model = new BakedArenaModel(ZoaModParser.parse(
                Files.readAllBytes(ASSETS.resolve("models/0209.mod")), "0209"));
        var outgoing = new AnimationClip(ZoaAniParser.parse(
                Files.readAllBytes(ASSETS.resolve("animations/0661.ani")), "0661"));
        var active = new AnimationClip(ZoaAniParser.parse(
                Files.readAllBytes(ASSETS.resolve("animations/0618.ani")), "0618"));
        var outgoingPose = new SkeletonPose(outgoing.getBoneCount());
        outgoingPose.computeFromClip(outgoing, 120.0f);
        var outgoingBinding = new AnimationBinding(outgoing, model);
        outgoingBinding.applyToModel(outgoingPose);
        float[][] localSnapshot = outgoingBinding.copyCurrentSourceSqtPose();
        float[][] worldSnapshot = outgoingBinding.copyCurrentWorldPose();
        var activePose = new SkeletonPose(active.getBoneCount());
        activePose.computeFromClip(active, 15.0f);
        var binding = new AnimationBinding(active, model);

        float maximumError = 0.0f;
        try (var input = new DataInputStream(new GZIPInputStream(
                Files.newInputStream(FIXTURE)))) {
            assertEquals(0x31544153, readInt(input)); // SAT1 little-endian
            assertEquals(10, readInt(input));
            assertEquals(65, readInt(input));
            assertEquals(16, readInt(input));
            for (int caseIndex = 0; caseIndex < 10; caseIndex++) {
                int x87 = readInt(input);
                float outgoingFrame = readFloat(input);
                float activeFrame = readFloat(input);
                float weight = readFloat(input);
                assertTrue(x87 == 0x027F || x87 == 0x037F);
                assertEquals(120.0f, outgoingFrame);
                assertEquals(15.0f, activeFrame);
                binding.applyTransitionToModel(
                        activePose, worldSnapshot, localSnapshot, weight);
                for (int node = 0; node < 65; node++) {
                    float[] actual = binding.getCorrectedWorldTM(node);
                    for (int component = 0; component < 16; component++) {
                        float expected = readFloat(input);
                        float error = Math.abs(actual[component] - expected);
                        maximumError = Math.max(maximumError, error);
                        assertTrue(error <= 0.00015f,
                                "node=" + node + " component=" + component
                                        + " weight=" + weight + " expected="
                                        + expected + " actual=" + actual[component]
                                        + " error=" + error);
                    }
                }
            }
            assertEquals(-1, input.read());
        }
        System.out.println("native animation transition maxError=" + maximumError);
    }

    private static int readInt(DataInputStream input) throws Exception {
        return Integer.reverseBytes(input.readInt());
    }
    private static float readFloat(DataInputStream input) throws Exception {
        return Float.intBitsToFloat(readInt(input));
    }
}
