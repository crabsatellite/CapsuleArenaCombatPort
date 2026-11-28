package dev.capsulearena.client.animation;

import dev.capsulearena.format.ZoaAniFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link AnimationClip} — hierarchy building, keyframe expansion,
 * correction matrices, and per-frame local TM baking.
 */
class AnimationClipTest {

    private static final float EPSILON = 1e-4f;
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void sourceIntervalsHoldValuesAndInterpolateBetweenEndAndNextStart() {
        var keys = List.of(
                new ZoaAniFile.AniKeyframe(2, 4, new float[]{0, 0, 0}),
                new ZoaAniFile.AniKeyframe(8, 10, new float[]{8, 4, 0}));
        float[] unusedRest = {99, 99, 99};
        assertArrayEquals(new float[]{0, 0, 0},
                AnimationClip.sampleSourceTrack(keys, 0, 3, unusedRest), EPSILON);
        assertArrayEquals(new float[]{4, 2, 0},
                AnimationClip.sampleSourceTrack(keys, 6, 3, unusedRest), EPSILON);
        assertArrayEquals(new float[]{8, 4, 0},
                AnimationClip.sampleSourceTrack(keys, 10, 3, unusedRest), EPSILON);
        var rotation = List.of(
                new ZoaAniFile.AniKeyframe(0, 1, new float[]{0, 0, 0, 1}),
                new ZoaAniFile.AniKeyframe(3, 4, new float[]{0, 1, 0, 0}));
        assertArrayEquals(new float[]{0, (float)Math.sqrt(0.5), 0, (float)Math.sqrt(0.5)},
                AnimationClip.sampleSourceTrack(rotation, 2, 4, new float[]{0, 0, 0, 1}), EPSILON);
    }

    @Test
    void nativeRotationKeyGateRetainsStoredLocalMatrix() {
        float[] local = AnimationSamplerTest.translationMatrix(1, 7, 3);
        var bone = new ZoaAniFile.AniBone(0, "static", local, local.clone(),
                new float[]{1, 1, 1}, new float[]{0, 0, 0, 1}, new float[]{1, 7, 3},
                List.of(), List.of(),
                List.of(new ZoaAniFile.AniKeyframe(0, 5, new float[]{99, 99, 99})));
        var clip = new AnimationClip(new ZoaAniFile(3, 5, List.of(bone), "rotationless"));
        assertArrayEquals(local, clip.getBakedLocalTM(0, 3), EPSILON);
        var pose = new SkeletonPose(1);
        pose.computeFromClip(clip, 3.25f);
        assertArrayEquals(local, pose.getLocalTM(0), EPSILON);
    }

    // =========================================================================
    // Hierarchy building
    // =========================================================================

    @Nested
    @DisplayName("Hierarchy Building")
    class HierarchyTests {

        @Test
        @DisplayName("Root bone has parent -1")
        void rootHasNoParent() {
            AnimationClip clip = buildSimpleChain(3, 10);
            assertEquals(-1, clip.getParentIndex()[0]);
        }

        @Test
        @DisplayName("Linear chain: each bone parents to previous")
        void linearChainParents() {
            // Build A -> B -> C chain
            AnimationClip clip = buildSimpleChain(3, 10);
            int[] parents = clip.getParentIndex();
            assertEquals(-1, parents[0], "Root has no parent");
            assertEquals(0, parents[1], "Bone 1 parents to 0");
            assertEquals(1, parents[2], "Bone 2 parents to 1");
        }

        @Test
        @DisplayName("Branching hierarchy detected correctly")
        void branchingHierarchy() {
            // Root -> [LeftArm, RightArm] (two children of root)
            List<ZoaAniFile.AniBone> bones = new ArrayList<>();

            // Root at origin
            float[] rootLocal = AnimationSampler.identityCopy();
            float[] rootWorld = AnimationSampler.identityCopy();
            bones.add(makeBone(0, "Root", rootLocal, rootWorld, 10));

            // Left arm at (5, 0, 0) relative to root
            float[] leftLocal = AnimationSamplerTest.translationMatrix(5, 0, 0);
            float[] leftWorld = AnimationSampler.mulMat4(leftLocal, rootWorld);
            bones.add(makeBone(1, "LeftArm", leftLocal, leftWorld, 10));

            // Right arm at (-5, 0, 0) relative to root
            float[] rightLocal = AnimationSamplerTest.translationMatrix(-5, 0, 0);
            float[] rightWorld = AnimationSampler.mulMat4(rightLocal, rootWorld);
            bones.add(makeBone(2, "RightArm", rightLocal, rightWorld, 10));

            AnimationClip clip = new AnimationClip(new ZoaAniFile(3, 10, bones, "branch_test"));
            int[] parents = clip.getParentIndex();
            assertEquals(-1, parents[0], "Root parent");
            assertEquals(0, parents[1], "LeftArm parent = Root");
            assertEquals(0, parents[2], "RightArm parent = Root");
        }

        @Test
        @DisplayName("Single bone animation has valid hierarchy")
        void singleBone() {
            AnimationClip clip = buildSimpleChain(1, 5);
            assertEquals(1, clip.getBoneCount());
            assertEquals(-1, clip.getParentIndex()[0]);
        }
    }

    // =========================================================================
    // Keyframe expansion
    // =========================================================================

    @Nested
    @DisplayName("Keyframe Expansion")
    class KeyframeTests {

        @Test
        @DisplayName("Single constant keyframe covers all frames")
        void singleKeyCoversAll() {
            // One key from frame 0 to numFrames (constant)
            AnimationClip clip = buildSimpleChain(1, 10);
            // Scale should be {1,1,1} for all frames
            for (int f = 0; f <= 10; f++) {
                float[] scale = clip.getFrameScale(0, f);
                assertEquals(1.0f, scale[0], EPSILON);
                assertEquals(1.0f, scale[1], EPSILON);
                assertEquals(1.0f, scale[2], EPSILON);
            }
        }

        @Test
        @DisplayName("Per-frame rotation keyframes are preserved")
        void perFrameRotation() {
            int numFrames = 5;
            List<ZoaAniFile.AniKeyframe> rotKeys = new ArrayList<>();
            for (int f = 0; f <= numFrames; f++) {
                float angle = (float) (f * 0.1f);
                rotKeys.add(new ZoaAniFile.AniKeyframe(f, f,
                        new float[]{0, (float) Math.sin(angle), 0, (float) Math.cos(angle)}));
            }

            List<ZoaAniFile.AniBone> bones = new ArrayList<>();
            bones.add(new ZoaAniFile.AniBone(0, "Test",
                    AnimationSampler.identityCopy(), AnimationSampler.identityCopy(),
                    new float[]{1,1,1}, new float[]{0,0,0,1}, new float[]{0,0,0},
                    List.of(new ZoaAniFile.AniKeyframe(0, numFrames, new float[]{1,1,1})),
                    rotKeys,
                    List.of(new ZoaAniFile.AniKeyframe(0, numFrames, new float[]{0,0,0}))));

            AnimationClip clip = new AnimationClip(new ZoaAniFile(3, numFrames, bones, "rot_test"));

            for (int f = 0; f <= numFrames; f++) {
                float[] quat = clip.getFrameQuat(0, f);
                float expectedAngle = f * 0.1f;
                float expectedSin = (float) Math.sin(expectedAngle);
                assertEquals(expectedSin, quat[1], EPSILON,
                        "Frame " + f + " rotation Y component");
            }
        }

        @Test
        @DisplayName("Clamping: frame beyond numFrames returns last frame")
        void clampBeyondEnd() {
            AnimationClip clip = buildSimpleChain(1, 10);
            float[] last = clip.getFrameScale(0, 10);
            float[] beyond = clip.getFrameScale(0, 100);
            assertArrayEquals(last, beyond, EPSILON);
        }

        @Test
        @DisplayName("Clamping: negative frame returns first frame")
        void clampBeforeStart() {
            AnimationClip clip = buildSimpleChain(1, 10);
            float[] first = clip.getFrameScale(0, 0);
            float[] negative = clip.getFrameScale(0, -5);
            assertArrayEquals(first, negative, EPSILON);
        }
    }

    // =========================================================================
    // Correction matrix
    // =========================================================================

    @Nested
    @DisplayName("Correction Matrix")
    class CorrectionTests {

        @Test
        @DisplayName("Correction is identity when LocalTM == composeSQT(restSQT)")
        void correctionIsIdentityWhenConsistent() {
            // Create a bone where the stored LocalTM exactly matches composeSQT
            float[] scale = {1, 1, 1};
            float[] quat = {0, 0, 0, 1};
            float[] pos = {5, 10, 15};
            float[] localTM = AnimationSampler.composeSQT(scale, quat, pos);

            List<ZoaAniFile.AniBone> bones = new ArrayList<>();
            bones.add(new ZoaAniFile.AniBone(0, "Test",
                    localTM, localTM.clone(),
                    scale, quat, pos,
                    List.of(new ZoaAniFile.AniKeyframe(0, 5, scale.clone())),
                    List.of(new ZoaAniFile.AniKeyframe(0, 5, quat.clone())),
                    List.of(new ZoaAniFile.AniKeyframe(0, 5, pos.clone()))));

            AnimationClip clip = new AnimationClip(new ZoaAniFile(3, 5, bones, "corr_test"));
            float[] correction = clip.getCorrection(0);

            // Should be (close to) identity
            AnimationSamplerTest.assertMatEquals(AnimationSampler.IDENTITY, correction);
        }

        @Test
        @DisplayName("Correction compensates LocalTM != composeSQT")
        void correctionCompensatesMismatch() {
            // Create a bone with a LocalTM that differs from composeSQT
            float[] scale = {1, 1, 1};
            float[] quat = {0, 0, 0, 1};
            float[] pos = {5, 10, 15};
            float[] composedTM = AnimationSampler.composeSQT(scale, quat, pos);

            // Deliberately use a different LocalTM (add a small rotation)
            float sin5 = (float) Math.sin(Math.toRadians(5));
            float cos5 = (float) Math.cos(Math.toRadians(5));
            float[] differentQuat = AnimationSamplerTest.normalizeQuat(0, sin5, 0, cos5);
            float[] storedLocalTM = AnimationSampler.composeSQT(scale, differentQuat, pos);

            List<ZoaAniFile.AniBone> bones = new ArrayList<>();
            bones.add(new ZoaAniFile.AniBone(0, "Test",
                    storedLocalTM, storedLocalTM.clone(),
                    scale, quat, pos,
                    List.of(new ZoaAniFile.AniKeyframe(0, 5, scale.clone())),
                    List.of(new ZoaAniFile.AniKeyframe(0, 5, quat.clone())),
                    List.of(new ZoaAniFile.AniKeyframe(0, 5, pos.clone()))));

            AnimationClip clip = new AnimationClip(new ZoaAniFile(3, 5, bones, "corr_test2"));

            // Native keyed playback composes the authored SQT, without adding
            // a correction to force it onto the separate stored rest matrix.
            float[] bakedAtRest = clip.getBakedLocalTM(0, 0);
            float err = AnimationSampler.matMaxError(bakedAtRest, composedTM);
            assertTrue(err < 0.01f,
                    "Baked keyed local TM must match source SQT, error=" + err);
        }
    }

    // =========================================================================
    // SQT sampling
    // =========================================================================

    @Nested
    @DisplayName("SQT Sampling")
    class SQTSamplingTests {

        @Test
        @DisplayName("sampleSQT at integer frame returns exact keyframe")
        void sampleAtIntegerFrame() {
            AnimationClip clip = buildSimpleChain(1, 10);
            BoneTransform bt = clip.sampleSQT(0, 0.0f);
            assertNotNull(bt);
            assertEquals(1.0f, bt.sx, EPSILON);
            assertEquals(1.0f, bt.sy, EPSILON);
            assertEquals(1.0f, bt.sz, EPSILON);
        }

        @Test
        @DisplayName("sampleSQT at fractional frame interpolates")
        void sampleAtFractionalFrame() {
            // Build a clip with different positions at frames 0 and 1
            List<ZoaAniFile.AniBone> bones = new ArrayList<>();
            float[] localTM = AnimationSampler.identityCopy();
            bones.add(new ZoaAniFile.AniBone(0, "Test",
                    localTM, localTM.clone(),
                    new float[]{1,1,1}, new float[]{0,0,0,1}, new float[]{0,0,0},
                    List.of(new ZoaAniFile.AniKeyframe(0, 1, new float[]{1,1,1})),
                    List.of(new ZoaAniFile.AniKeyframe(0, 1, new float[]{0,0,0,1})),
                    List.of(
                            new ZoaAniFile.AniKeyframe(0, 0, new float[]{0, 0, 0}),
                            new ZoaAniFile.AniKeyframe(1, 1, new float[]{10, 20, 30})
                    )));

            AnimationClip clip = new AnimationClip(new ZoaAniFile(3, 1, bones, "interp_test"));

            BoneTransform bt = clip.sampleSQT(0, 0.5f);
            assertEquals(5.0f, bt.tx, EPSILON, "Interpolated X position");
            assertEquals(10.0f, bt.ty, EPSILON, "Interpolated Y position");
            assertEquals(15.0f, bt.tz, EPSILON, "Interpolated Z position");
        }
    }

    // =========================================================================
    // Bone name lookup
    // =========================================================================

    @Nested
    @DisplayName("Bone Name Lookup")
    class BoneNameTests {

        @Test
        @DisplayName("getBoneIndex is case-insensitive")
        void caseInsensitiveLookup() {
            AnimationClip clip = buildSimpleChain(2, 5);
            int idx = clip.getBoneIndex("bone0");
            assertEquals(0, idx);
            assertEquals(0, clip.getBoneIndex("BONE0"));
            assertEquals(0, clip.getBoneIndex("Bone0"));
        }

        @Test
        @DisplayName("getBoneIndex returns -1 for unknown name")
        void unknownBoneReturnsNegative() {
            AnimationClip clip = buildSimpleChain(2, 5);
            assertEquals(-1, clip.getBoneIndex("NonExistent"));
        }

        @Test
        @DisplayName("hasBone is case-insensitive")
        void hasBoneCaseInsensitive() {
            AnimationClip clip = buildSimpleChain(2, 5);
            assertTrue(clip.hasBone("bone1"));
            assertTrue(clip.hasBone("BONE1"));
            assertFalse(clip.hasBone("NonExistent"));
        }
    }

    // =========================================================================
    // Duration
    // =========================================================================

    @Test
    @DisplayName("getDurationSeconds correct for 30fps")
    void durationSeconds() {
        AnimationClip clip = buildSimpleChain(1, 30);
        assertEquals(1.0f, clip.getDurationSeconds(), EPSILON);
    }

    @Test
    @DisplayName("getFrameCount = numFrames + 1")
    void frameCount() {
        AnimationClip clip = buildSimpleChain(1, 10);
        assertEquals(11, clip.getFrameCount());
        assertEquals(10, clip.getNumFrames());
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    /** Build a simple linear bone chain at progressively offset Y positions. */
    static AnimationClip buildSimpleChain(int boneCount, int numFrames) {
        List<ZoaAniFile.AniBone> bones = new ArrayList<>();
        for (int b = 0; b < boneCount; b++) {
            float[] pos = {0, b == 0 ? 0 : 5.0f, 0};
            float[] localTM = AnimationSamplerTest.translationMatrix(0, 5.0f, 0);
            if (b == 0) localTM = AnimationSampler.identityCopy();

            // WorldTM = product of all local TMs up to this bone
            float[] worldTM = AnimationSampler.identityCopy();
            worldTM[13] = b * 5.0f; // cumulative Y offset

            float[] scale = {1, 1, 1};
            float[] quat = {0, 0, 0, 1};

            bones.add(new ZoaAniFile.AniBone(b, "Bone" + b,
                    localTM, worldTM, scale, quat, pos,
                    List.of(new ZoaAniFile.AniKeyframe(0, numFrames, scale.clone())),
                    List.of(new ZoaAniFile.AniKeyframe(0, numFrames, quat.clone())),
                    List.of(new ZoaAniFile.AniKeyframe(0, numFrames, pos.clone()))));
        }
        return new AnimationClip(new ZoaAniFile(3, numFrames, bones, "chain_" + boneCount));
    }

    /** Helper to create a single AniBone with minimal keyframes. */
    static ZoaAniFile.AniBone makeBone(int index, String name,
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

    private void assertArrayEquals(float[] expected, float[] actual, float epsilon) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], actual[i], epsilon, "Element [" + i + "]");
        }
    }
}
