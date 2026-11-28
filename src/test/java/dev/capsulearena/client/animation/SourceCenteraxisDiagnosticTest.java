package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import dev.capsulearena.animation.obs.AnimEventType;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaAniParser;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceCenteraxisDiagnosticTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void literalModel0570CenteraxisRootRemainsIdentityAndFinite() throws Exception {
        byte[] modelBytes = Files.readAllBytes(ROOT.resolve(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/0570.mod")));
        var sourceModel = ZoaModParser.parse(modelBytes, "0570.mod");
        var sourceBone = sourceModel.getBones().stream()
                .filter(bone -> bone.getName().equalsIgnoreCase("centeraxis"))
                .findFirst().orElse(null);
        assertNotNull(sourceBone);
        var ani = ZoaAniParser.parse(Files.readAllBytes(ROOT.resolve(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/3856.ani"))), "3856.ani");
        var aniBone = ani.getBones().stream()
                .filter(bone -> bone.getName().equalsIgnoreCase("centeraxis"))
                .findFirst().orElse(null);
        BakedArenaModel baked = new BakedArenaModel(sourceModel);
        AnimationClip clip = new AnimationClip(ani);
        AnimationBinding binding = new AnimationBinding(clip, baked);

        assertFalse(sourceBone.hasMesh());
        assertTrue(allFinite(sourceBone.getWorldTM()));
        assertIdentity(sourceBone.getWorldTM());
        assertEquals(87, sourceBone.getIndex());
        assertEquals(-1, sourceBone.getParentId());
        assertTrue(aniBone == null,
                "centeraxis is a model helper, not an ANI-authored bone");
        for (float frame : new float[]{0.0f, clip.getNumFrames() * 0.5f,
                clip.getNumFrames()}) {
            SkeletonPose pose = new SkeletonPose(clip.getBoneCount());
            pose.computeFromClip(clip, frame);
            binding.applyToModel(pose);
            assertTrue(binding.isCurrentPoseFinite(), "non-finite frame " + frame);
            assertIdentity(binding.getCorrectedWorldTM("centeraxis"));
        }

        ObsDataStore obs = ObsDataStore.parse(modelBytes);
        long consumers = obs.getAnimations().values().stream()
                .flatMap(animation -> animation.getEvents().values().stream())
                .flatMap(java.util.Collection::stream)
                .filter(event -> event.boneName.equalsIgnoreCase("centeraxis"))
                .filter(event -> event.resolvedType() == AnimEventType.ATTACH_EFFECT_FORCED)
                .count();
        assertEquals(6, consumers,
                "source special effects must retain all centeraxis consumers");

        var audit = JsonParser.parseString(Files.readString(ROOT.resolve(
                (ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"0570-centeraxis-runtime.json")))).getAsJsonObject();
        assertEquals("source-serialized-identity-helper-consumed-native-post-update-transform-open",
                audit.get("claimStatus").getAsString());
        assertEquals(0, audit.getAsJsonObject("minecraftRuntime")
                .get("expectedPoseAnomalyCount").getAsInt());
    }

    private static boolean allFinite(float[] values) {
        for (float value : values) if (!Float.isFinite(value)) return false;
        return true;
    }

    private static void assertIdentity(float[] values) {
        for (int i = 0; i < values.length; i++) {
            assertEquals(i % 5 == 0 ? 1.0f : 0.0f, values[i], 0.0001f);
        }
    }
}
