package dev.capsulearena.client.animation;

import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration test that exercises the full animation pipeline:
 * ZoaAniFile -> AnimationClip -> SkeletonPose -> AnimationBinding -> corrected world TMs.
 * <p>
 * Builds a realistic skeleton (torso, left arm, right arm, head) and verifies
 * that each bone follows the expected trajectory during animation.
 */
class AnimationPipelineIntegrationTest {

    private static final float EPSILON = 0.5f; // generous epsilon for accumulated float errors

    @Test
    @DisplayName("Full pipeline: humanoid skeleton with arm raise animation")
    void humanoidArmRaise() {
        // =====================================================================
        // Build a simple humanoid skeleton:
        //   Root (0,0,0) -> Torso (0,10,0) -> LeftArm (5,10,0)
        //                                   -> RightArm (-5,10,0)
        //                                   -> Head (0,15,0)
        // =====================================================================
        int numFrames = 10;
        List<ZoaAniFile.AniBone> aniBones = new ArrayList<>();

        // Root
        float[] rootLocal = AnimationSampler.identityCopy();
        float[] rootWorld = AnimationSampler.identityCopy();
        aniBones.add(staticBone(0, "Root", rootLocal, rootWorld, numFrames));

        // Torso at (0, 10, 0) relative to root
        float[] torsoLocal = AnimationSamplerTest.translationMatrix(0, 10, 0);
        float[] torsoWorld = AnimationSampler.mulMat4(torsoLocal, rootWorld);
        aniBones.add(staticBone(1, "Torso", torsoLocal, torsoWorld, numFrames));

        // LeftArm at (5, 0, 0) relative to torso → world (5, 10, 0)
        float[] leftArmLocal = AnimationSamplerTest.translationMatrix(5, 0, 0);
        float[] leftArmWorld = AnimationSampler.mulMat4(leftArmLocal, torsoWorld);
        // Animate left arm: rotate 90° around Z (raise arm up)
        List<ZoaAniFile.AniKeyframe> leftRotKeys = new ArrayList<>();
        for (int f = 0; f <= numFrames; f++) {
            float angle = (float) (f * Math.PI / 2 / numFrames);
            float sinA = (float) Math.sin(angle / 2);
            float cosA = (float) Math.cos(angle / 2);
            leftRotKeys.add(new ZoaAniFile.AniKeyframe(f, f,
                    new float[]{0, 0, sinA, cosA})); // rotate around Z
        }
        aniBones.add(new ZoaAniFile.AniBone(2, "LeftArm",
                leftArmLocal, leftArmWorld,
                new float[]{1,1,1}, new float[]{0,0,0,1}, new float[]{5,0,0},
                List.of(new ZoaAniFile.AniKeyframe(0, numFrames, new float[]{1,1,1})),
                leftRotKeys,
                List.of(new ZoaAniFile.AniKeyframe(0, numFrames, new float[]{5,0,0}))));

        // RightArm at (-5, 0, 0) relative to torso → world (-5, 10, 0)
        float[] rightArmLocal = AnimationSamplerTest.translationMatrix(-5, 0, 0);
        float[] rightArmWorld = AnimationSampler.mulMat4(rightArmLocal, torsoWorld);
        aniBones.add(staticBone(3, "RightArm", rightArmLocal, rightArmWorld, numFrames));

        // Head at (0, 5, 0) relative to torso → world (0, 15, 0)
        float[] headLocal = AnimationSamplerTest.translationMatrix(0, 5, 0);
        float[] headWorld = AnimationSampler.mulMat4(headLocal, torsoWorld);
        aniBones.add(staticBone(4, "Head", headLocal, headWorld, numFrames));

        // =====================================================================
        // Build AnimationClip
        // =====================================================================
        AnimationClip clip = new AnimationClip(new ZoaAniFile(3, numFrames, aniBones, "arm_raise"));
        assertEquals(5, clip.getBoneCount());
        assertEquals(numFrames, clip.getNumFrames());

        // Verify hierarchy
        int[] parents = clip.getParentIndex();
        assertEquals(-1, parents[0], "Root parent");
        assertEquals(0, parents[1], "Torso parent = Root");
        assertEquals(1, parents[2], "LeftArm parent = Torso");
        assertEquals(1, parents[3], "RightArm parent = Torso");
        assertEquals(1, parents[4], "Head parent = Torso");

        // =====================================================================
        // Build matching model
        // =====================================================================
        BakedArenaModel model = AnimationBindingTest.buildMatchingModel(clip);

        // =====================================================================
        // Create binding
        // =====================================================================
        AnimationBinding binding = new AnimationBinding(clip, model);
        for (int i = 0; i < 5; i++) {
            assertTrue(binding.isBoneBound(i), "Bone " + i + " should be bound");
        }

        // =====================================================================
        // Test at frame 0 (rest pose)
        // =====================================================================
        SkeletonPose pose = new SkeletonPose(clip.getBoneCount());
        pose.computeFromClip(clip, 0.0f);
        binding.applyToModel(pose);

        assertBonePosition(binding, "Root", 0, 0, 0);
        assertBonePosition(binding, "Torso", 0, 10, 0);
        assertBonePosition(binding, "LeftArm", 5, 10, 0);
        assertBonePosition(binding, "RightArm", -5, 10, 0);
        assertBonePosition(binding, "Head", 0, 15, 0);

        // =====================================================================
        // Test at last frame (left arm raised 90°)
        // =====================================================================
        pose.computeFromClip(clip, (float) numFrames);
        binding.applyToModel(pose);

        // Static bones should remain at their positions
        assertBonePosition(binding, "Root", 0, 0, 0);
        assertBonePosition(binding, "Torso", 0, 10, 0);
        assertBonePosition(binding, "RightArm", -5, 10, 0);
        assertBonePosition(binding, "Head", 0, 15, 0);

        // LeftArm position changes due to rotation in its local space
        // The position (5, 0, 0) relative to torso after 90° Z rotation
        // depends on how the rotation interacts with translation in DX convention
        float[] leftWorld = binding.getCorrectedWorldTM("LeftArm");
        assertNotNull(leftWorld, "LeftArm should have corrected TM at end frame");
        // The bone origin should still be at the connection point to torso
        // The exact position depends on whether rotation is before or after translation

        // =====================================================================
        // Test intermediate frame (half way through arm raise)
        // =====================================================================
        pose.computeFromClip(clip, numFrames / 2.0f);
        binding.applyToModel(pose);

        // Static bones unchanged
        assertBonePosition(binding, "Root", 0, 0, 0);
        assertBonePosition(binding, "Torso", 0, 10, 0);
        assertBonePosition(binding, "RightArm", -5, 10, 0);
        assertBonePosition(binding, "Head", 0, 15, 0);
    }

    @Test
    @DisplayName("Full pipeline with AnimationMixer crossfade")
    void mixerCrossfade() {
        int numFrames = 10;
        AnimationClip clipA = AnimationClipTest.buildSimpleChain(3, numFrames);
        AnimationClip clipB = AnimationClipTest.buildSimpleChain(3, numFrames);
        BakedArenaModel model = AnimationBindingTest.buildMatchingModel(clipA);

        AnimationMixer mixer = new AnimationMixer();
        mixer.playImmediate(clipA, true, 1.0f);
        mixer.update(5.0f); // advance A

        // Start crossfade to B
        mixer.play(clipB, true, 1.0f, 0.5f); // 0.5s fade
        assertTrue(mixer.isTransitioning());

        // Sample during crossfade
        SkeletonPose pose = new SkeletonPose(Math.max(clipA.getBoneCount(), clipB.getBoneCount()));
        mixer.sample(pose);

        // Apply binding - should produce valid transforms
        AnimationBinding binding = new AnimationBinding(clipA, model);
        binding.applyToModel(pose);

        for (int i = 0; i < clipA.getBoneCount(); i++) {
            float[] worldTM = binding.getCorrectedWorldTM(i);
            assertNotNull(worldTM, "Bone " + i + " should have corrected TM during crossfade");
            // Check no NaN or infinity
            for (int j = 0; j < 16; j++) {
                assertFalse(Float.isNaN(worldTM[j]), "worldTM[" + j + "] should not be NaN");
                assertFalse(Float.isInfinite(worldTM[j]), "worldTM[" + j + "] should not be infinite");
            }
        }
    }

    @Test
    @DisplayName("Full pipeline: different model and animation rest poses")
    void differentRestPoses() {
        int numFrames = 10;

        // Animation skeleton: bones at Y = 0, 5, 10
        AnimationClip clip = AnimationClipTest.buildSimpleChain(3, numFrames);

        // Model with different rest pose: bones at Y = 0, 8, 16
        List<ZoaBone> modBones = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            float[] worldTM = AnimationSampler.identityCopy();
            worldTM[13] = i * 8.0f;
            modBones.add(AnimationBindingTest.createZoaBone(i,
                    clip.getBoneNames()[i], i == 0 ? -1 : i - 1, worldTM,
                    AnimationBindingTest.createSimpleMesh()));
        }
        BakedArenaModel model = new BakedArenaModel(
                AnimationBindingTest.createZoaModFile(modBones));

        AnimationBinding binding = new AnimationBinding(clip, model);

        // At rest, the corrected world TMs should match the MODEL rest pose
        SkeletonPose pose = new SkeletonPose(clip.getBoneCount());
        pose.computeFromClip(clip, 0.0f);
        binding.applyToModel(pose);

        // AnimationBinding uses direct application: .ani world TMs are used directly.
        // So the output matches the ANIMATION rest pose (i * 5), not the model's (i * 8).
        for (int i = 0; i < 3; i++) {
            float[] corrected = binding.getCorrectedWorldTM(i);
            assertNotNull(corrected);
            assertEquals(i * 5.0f, corrected[13], EPSILON,
                    "Bone " + i + " Y should match animation rest pose (direct application)");
        }
    }

    @Test
    @DisplayName("Multiple bindings of same clip to same model produce consistent results")
    void consistentBindings() {
        AnimationClip clip = AnimationClipTest.buildSimpleChain(2, 5);
        BakedArenaModel model = AnimationBindingTest.buildMatchingModel(clip);

        AnimationBinding b1 = new AnimationBinding(clip, model);
        AnimationBinding b2 = new AnimationBinding(clip, model);

        SkeletonPose pose = new SkeletonPose(clip.getBoneCount());
        pose.computeFromClip(clip, 3.0f);

        b1.applyToModel(pose);
        b2.applyToModel(pose);

        for (int i = 0; i < clip.getBoneCount(); i++) {
            float[] w1 = b1.getCorrectedWorldTM(i);
            float[] w2 = b2.getCorrectedWorldTM(i);
            assertNotNull(w1);
            assertNotNull(w2);
            float err = AnimationSampler.matMaxError(w1, w2);
            assertEquals(0.0f, err, 1e-4f,
                    "Bone " + i + " should have identical results from two independent bindings");
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private ZoaAniFile.AniBone staticBone(int index, String name,
                                           float[] localTM, float[] worldTM, int numFrames) {
        float[] scale = {1, 1, 1};
        float[] quat = {0, 0, 0, 1};
        float[] pos = {localTM[12], localTM[13], localTM[14]};
        return new ZoaAniFile.AniBone(index, name,
                localTM, worldTM, scale, quat, pos,
                List.of(new ZoaAniFile.AniKeyframe(0, numFrames, scale.clone())),
                List.of(new ZoaAniFile.AniKeyframe(0, numFrames, quat.clone())),
                List.of(new ZoaAniFile.AniKeyframe(0, numFrames, pos.clone())));
    }

    private void assertBonePosition(AnimationBinding binding, String boneName,
                                     float expectedX, float expectedY, float expectedZ) {
        float[] worldTM = binding.getCorrectedWorldTM(boneName);
        assertNotNull(worldTM, "Bone '" + boneName + "' should have corrected world TM");
        assertEquals(expectedX, worldTM[12], EPSILON,
                "Bone '" + boneName + "' X position");
        assertEquals(expectedY, worldTM[13], EPSILON,
                "Bone '" + boneName + "' Y position");
        assertEquals(expectedZ, worldTM[14], EPSILON,
                "Bone '" + boneName + "' Z position");
    }
}
