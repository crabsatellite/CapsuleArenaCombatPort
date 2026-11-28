package dev.capsulearena.client.animation;

import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link AnimationBinding} — the retargeting layer that bridges
 * .ani rest poses and .mod rest poses.
 * <p>
 * These tests verify that the local-delta correction algorithm produces
 * correct world transforms for each bone, ensuring all body parts move
 * along the expected trajectories.
 */
class AnimationBindingTest {

    private static final float EPSILON = 1e-3f;

    // =========================================================================
    // Basic binding tests
    // =========================================================================

    @Nested
    @DisplayName("Bone Binding")
    class BoneBindingTests {

        @Test
        @DisplayName("All bones with matching names are bound")
        void allMatchingBonesBound() {
            AnimationClip clip = AnimationClipTest.buildSimpleChain(3, 10);
            BakedArenaModel model = buildMatchingModel(clip);
            AnimationBinding binding = new AnimationBinding(clip, model);

            assertEquals(3, binding.getBoneCount());
            for (int i = 0; i < 3; i++) {
                assertTrue(binding.isBoneBound(i), "Bone " + i + " should be bound");
            }
        }

        @Test
        @DisplayName("Source animation name matching is case-sensitive")
        void exactCaseSourceBinding() {
            // Create a clip with lowercase bone names
            AnimationClip clip = AnimationClipTest.buildSimpleChain(2, 5);

            // Create a model with different-case bone names
            List<ZoaBone> modBones = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                // Model uses uppercase "BONE0", "BONE1" while clip uses "Bone0", "Bone1"
                String name = "BONE" + i;
                float[] worldTM = AnimationSampler.identityCopy();
                worldTM[13] = i * 5.0f;
                modBones.add(createZoaBone(i, name, i == 0 ? -1 : 0, worldTM, createSimpleMesh()));
            }
            BakedArenaModel model = new BakedArenaModel(createZoaModFile(modBones));

            AnimationBinding binding = new AnimationBinding(clip, model);
            // getBoneByName in BakedArenaModel uses lowercase lookup
            assertFalse(binding.isBoneBound("Bone0"));
            assertFalse(binding.isBoneBound("bone0"));
        }

        @Test
        @DisplayName("Unmatched bones are not bound")
        void unmatchedBonesNotBound() {
            AnimationClip clip = AnimationClipTest.buildSimpleChain(3, 10);

            // Model only has 1 bone
            List<ZoaBone> modBones = new ArrayList<>();
            float[] worldTM = AnimationSampler.identityCopy();
            modBones.add(createZoaBone(0, "Bone0", -1, worldTM, createSimpleMesh()));
            BakedArenaModel model = new BakedArenaModel(createZoaModFile(modBones));

            AnimationBinding binding = new AnimationBinding(clip, model);
            assertTrue(binding.isBoneBound(0));
            assertFalse(binding.isBoneBound(1));
            assertFalse(binding.isBoneBound(2));
        }

        @Test
        @DisplayName("getCorrectedWorldTM returns null for unbound bones")
        void unboundBoneReturnsNull() {
            AnimationClip clip = AnimationClipTest.buildSimpleChain(3, 10);
            List<ZoaBone> modBones = new ArrayList<>();
            modBones.add(createZoaBone(0, "Bone0", -1, AnimationSampler.identityCopy(), createSimpleMesh()));
            BakedArenaModel model = new BakedArenaModel(createZoaModFile(modBones));

            AnimationBinding binding = new AnimationBinding(clip, model);

            SkeletonPose pose = new SkeletonPose(clip.getBoneCount());
            pose.computeFromClip(clip, 0.0f);
            binding.applyToModel(pose);

            assertNotNull(binding.getCorrectedWorldTM(0));
            assertNull(binding.getCorrectedWorldTM(1));
            assertNull(binding.getCorrectedWorldTM("NonExistent"));
        }
    }

    // =========================================================================
    // Retargeting correctness
    // =========================================================================

    @Nested
    @DisplayName("Retargeting Correctness")
    class RetargetTests {

        @Test
        @DisplayName("Rest pose: corrected world TM matches model rest world TM")
        void restPoseMatchesModel() {
            AnimationClip clip = AnimationClipTest.buildSimpleChain(3, 10);
            BakedArenaModel model = buildMatchingModel(clip);
            AnimationBinding binding = new AnimationBinding(clip, model);

            // Sample the clip at rest frame (frame 0)
            SkeletonPose pose = new SkeletonPose(clip.getBoneCount());
            pose.computeFromClip(clip, 0.0f);
            binding.applyToModel(pose);

            // At rest, each bone's corrected world TM should match the model's rest world TM
            for (BakedArenaModel.BakedBone bone : model.getMeshBones()) {
                float[] corrected = binding.getCorrectedWorldTM(bone.name);
                assertNotNull(corrected, "Bone '" + bone.name + "' should have corrected TM");
                float err = AnimationSampler.matMaxError(corrected, bone.restWorldTM);
                assertTrue(err < 0.01f,
                        "Bone '" + bone.name + "' rest pose error: " + err);
            }
        }

        @Test
        @DisplayName("Rest pose with different model rest poses uses animation TMs directly")
        void differentModelRestPose() {
            // Animation rest pose: bones at Y=0, 5, 10
            AnimationClip clip = AnimationClipTest.buildSimpleChain(3, 10);

            // Model rest pose: bones at Y=0, 7, 14 (different spacing)
            List<ZoaBone> modBones = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                float[] worldTM = AnimationSampler.identityCopy();
                worldTM[13] = i * 7.0f; // different Y spacing than animation
                modBones.add(createZoaBone(i, "Bone" + i, i == 0 ? -1 : i - 1, worldTM, createSimpleMesh()));
            }
            BakedArenaModel model = new BakedArenaModel(createZoaModFile(modBones));

            AnimationBinding binding = new AnimationBinding(clip, model);

            // AnimationBinding uses direct application: .ani world TMs are used directly.
            // So corrected TMs match the ANIMATION rest pose (i * 5), not model (i * 7).
            SkeletonPose pose = new SkeletonPose(clip.getBoneCount());
            pose.computeFromClip(clip, 0.0f);
            binding.applyToModel(pose);

            for (int i = 0; i < 3; i++) {
                float[] corrected = binding.getCorrectedWorldTM(i);
                assertNotNull(corrected);
                // Direct application: output is animation rest pose Y (i * 5)
                assertEquals(i * 5.0f, corrected[13], 0.1f,
                        "Bone " + i + " Y position should match animation rest (direct application)");
            }
        }

        @Test
        @DisplayName("Animation motion is correctly transferred to model space")
        void animationMotionTransferred() {
            // Create an animation where bone 1 translates +10 in X over the animation
            int numFrames = 10;
            List<ZoaAniFile.AniBone> aniBones = new ArrayList<>();

            // Root bone (static)
            aniBones.add(AnimationClipTest.makeBone(0, "Root",
                    AnimationSampler.identityCopy(), AnimationSampler.identityCopy(), numFrames));

            // Child bone that moves in X
            float[] childLocal = AnimationSamplerTest.translationMatrix(0, 5, 0);
            float[] childWorld = AnimationSampler.mulMat4(childLocal, AnimationSampler.identityCopy());
            float[] scale = {1, 1, 1};
            float[] quat = {0, 0, 0, 1};
            float[] pos = {0, 5, 0};

            List<ZoaAniFile.AniKeyframe> posKeys = List.of(
                    new ZoaAniFile.AniKeyframe(0, 0, new float[]{0, 5, 0}),
                    new ZoaAniFile.AniKeyframe(numFrames, numFrames, new float[]{10, 5, 0})
            );
            // Fill intermediate frames with linear step interpolation
            List<ZoaAniFile.AniKeyframe> fullPosKeys = new ArrayList<>();
            for (int f = 0; f <= numFrames; f++) {
                float x = 10.0f * f / numFrames;
                fullPosKeys.add(new ZoaAniFile.AniKeyframe(f, f, new float[]{x, 5, 0}));
            }

            aniBones.add(new ZoaAniFile.AniBone(1, "Child",
                    childLocal, childWorld, scale, quat, pos,
                    List.of(new ZoaAniFile.AniKeyframe(0, numFrames, scale.clone())),
                    List.of(new ZoaAniFile.AniKeyframe(0, numFrames, quat.clone())),
                    fullPosKeys));

            AnimationClip clip = new AnimationClip(new ZoaAniFile(3, numFrames, aniBones, "motion_test"));

            // Build a matching model
            BakedArenaModel model = buildMatchingModel(clip);
            AnimationBinding binding = new AnimationBinding(clip, model);

            // Sample at frame 0: child should be at rest (X=0, Y=5)
            SkeletonPose poseStart = new SkeletonPose(clip.getBoneCount());
            poseStart.computeFromClip(clip, 0.0f);
            binding.applyToModel(poseStart);
            float[] worldStart = binding.getCorrectedWorldTM(1);
            assertEquals(0.0f, worldStart[12], 0.1f, "Start X");
            assertEquals(5.0f, worldStart[13], 0.1f, "Start Y");

            // Sample at last frame: child should have moved +10 in X
            SkeletonPose poseEnd = new SkeletonPose(clip.getBoneCount());
            poseEnd.computeFromClip(clip, (float) numFrames);
            binding.applyToModel(poseEnd);
            float[] worldEnd = binding.getCorrectedWorldTM(1);
            assertEquals(10.0f, worldEnd[12], 0.1f, "End X");
            assertEquals(5.0f, worldEnd[13], 0.1f, "End Y");
        }

        @Test
        @DisplayName("Multiple bindings with same clip produce independent results")
        void independentBindings() {
            AnimationClip clip = AnimationClipTest.buildSimpleChain(2, 10);

            // Two models with different rest poses
            BakedArenaModel modelA = buildMatchingModel(clip);

            List<ZoaBone> modsB = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                float[] worldTM = AnimationSampler.identityCopy();
                worldTM[13] = i * 10.0f; // double spacing
                modsB.add(createZoaBone(i, "Bone" + i, i == 0 ? -1 : 0, worldTM, createSimpleMesh()));
            }
            BakedArenaModel modelB = new BakedArenaModel(createZoaModFile(modsB));

            AnimationBinding bindingA = new AnimationBinding(clip, modelA);
            AnimationBinding bindingB = new AnimationBinding(clip, modelB);

            SkeletonPose pose = new SkeletonPose(clip.getBoneCount());
            pose.computeFromClip(clip, 0.0f);

            // Apply to A
            bindingA.applyToModel(pose);
            float[] worldA = bindingA.getCorrectedWorldTM(1);

            // Apply to B
            bindingB.applyToModel(pose);
            float[] worldB = bindingB.getCorrectedWorldTM(1);

            // Direct application: both bindings use the same animation TMs,
            // so both output the animation rest pose Y (5.0), not their model rest poses.
            assertNotNull(worldA);
            assertNotNull(worldB);
            assertEquals(5.0f, worldA[13], 0.1f, "Model A bone 1 Y (from animation)");
            assertEquals(5.0f, worldB[13], 0.1f, "Model B bone 1 Y (from animation, direct application)");
        }
    }

    // =========================================================================
    // Bone trajectory verification
    // =========================================================================

    @Nested
    @DisplayName("Bone Trajectory Verification")
    class TrajectoryTests {

        @Test
        @DisplayName("Unbound attachment follows animated parent in DX row-vector order")
        void unboundAttachmentUsesRowVectorParentOrder() {
            int numFrames = 10;
            List<ZoaAniFile.AniKeyframe> rotations = new ArrayList<>();
            for (int frame = 0; frame <= numFrames; frame++) {
                float angle = (float) (frame * Math.PI / 2 / numFrames);
                rotations.add(new ZoaAniFile.AniKeyframe(
                        frame, frame,
                        new float[]{0.0f, (float) Math.sin(angle / 2.0),
                                0.0f, (float) Math.cos(angle / 2.0)}));
            }
            ZoaAniFile.AniBone root = new ZoaAniFile.AniBone(
                    0, "Root", AnimationSampler.identityCopy(),
                    AnimationSampler.identityCopy(),
                    new float[]{1, 1, 1}, new float[]{0, 0, 0, 1},
                    new float[]{0, 0, 0},
                    List.of(new ZoaAniFile.AniKeyframe(
                            0, numFrames, new float[]{1, 1, 1})),
                    rotations,
                    List.of(new ZoaAniFile.AniKeyframe(
                            0, numFrames, new float[]{0, 0, 0})));
            AnimationClip clip = new AnimationClip(
                    new ZoaAniFile(3, numFrames, List.of(root), "attachment_order"));

            float[] attachmentRest = AnimationSamplerTest.translationMatrix(10, 0, 0);
            BakedArenaModel model = new BakedArenaModel(createZoaModFile(List.of(
                    createZoaBone(0, "Root", -1,
                            AnimationSampler.identityCopy(), createSimpleMesh()),
                    createZoaBone(1, "weapon_attachment", 0,
                            attachmentRest, createSimpleMesh()),
                    createZoaBone(2, "independent_root_helper", -1,
                            attachmentRest, createSimpleMesh()))));
            AnimationBinding binding = new AnimationBinding(clip, model);
            SkeletonPose pose = new SkeletonPose(clip.getBoneCount());
            pose.computeFromClip(clip, numFrames);
            binding.applyToModel(pose);

            float[] attachment = binding.getCorrectedWorldTM("weapon_attachment");
            assertNotNull(attachment);
            assertEquals(0.0f, attachment[12], 0.5f,
                    "90-degree parent rotation must rotate the attachment X offset");
            assertEquals(10.0f,
                    Math.abs(attachment[14]), 0.5f,
                    "attachment must remain ten source units from its animated parent");
            assertEquals(10.0f, binding.getCorrectedWorldTM("independent_root_helper")[12],
                    0.0001f, "an unanimated root must not attach itself to a nearby bone");
        }

        @Test
        @DisplayName("Rotating bone traces correct arc")
        void rotatingBoneArc() {
            // Root at origin, child at (10, 0, 0)
            // Animate root to rotate 90° around Y
            int numFrames = 10;
            List<ZoaAniFile.AniBone> aniBones = new ArrayList<>();

            float[] rootLocal = AnimationSampler.identityCopy();
            float[] rootWorld = AnimationSampler.identityCopy();

            // Root bone with rotation animation
            List<ZoaAniFile.AniKeyframe> rootRotKeys = new ArrayList<>();
            for (int f = 0; f <= numFrames; f++) {
                float angle = (float) (f * Math.PI / 2 / numFrames); // 0 to 90°
                float sinA = (float) Math.sin(angle / 2);
                float cosA = (float) Math.cos(angle / 2);
                rootRotKeys.add(new ZoaAniFile.AniKeyframe(f, f,
                        new float[]{0, sinA, 0, cosA}));
            }

            aniBones.add(new ZoaAniFile.AniBone(0, "Root",
                    rootLocal, rootWorld,
                    new float[]{1,1,1}, new float[]{0,0,0,1}, new float[]{0,0,0},
                    List.of(new ZoaAniFile.AniKeyframe(0, numFrames, new float[]{1,1,1})),
                    rootRotKeys,
                    List.of(new ZoaAniFile.AniKeyframe(0, numFrames, new float[]{0,0,0}))));

            // Child bone offset at X=10 from root
            float[] childLocal = AnimationSamplerTest.translationMatrix(10, 0, 0);
            float[] childWorld = AnimationSampler.mulMat4(childLocal, rootWorld);
            aniBones.add(AnimationClipTest.makeBone(1, "Child", childLocal, childWorld, numFrames));

            AnimationClip clip = new AnimationClip(new ZoaAniFile(3, numFrames, aniBones, "arc_test"));
            BakedArenaModel model = buildMatchingModel(clip);
            AnimationBinding binding = new AnimationBinding(clip, model);

            // At frame 0: child should be at (10, 0, 0)
            SkeletonPose p0 = new SkeletonPose(clip.getBoneCount());
            p0.computeFromClip(clip, 0.0f);
            binding.applyToModel(p0);
            float[] w0 = binding.getCorrectedWorldTM(1);
            assertEquals(10.0f, w0[12], 0.5f, "Frame 0: child X should be ~10");
            assertEquals(0.0f, w0[14], 0.5f, "Frame 0: child Z should be ~0");

            // At last frame (90° rotation): child should be at (0, 0, -10) in DX coords
            // (In DX LH, 90° Y rotation: X->Z, Z->-X ... actually depends on convention)
            SkeletonPose pEnd = new SkeletonPose(clip.getBoneCount());
            pEnd.computeFromClip(clip, (float) numFrames);
            binding.applyToModel(pEnd);
            float[] wEnd = binding.getCorrectedWorldTM(1);

            // After 90° Y rotation, (10,0,0) should move to approximately (0,0,-10)
            // The exact result depends on DX rotation convention
            float endDist = (float) Math.sqrt(wEnd[12] * wEnd[12] + wEnd[14] * wEnd[14]);
            assertEquals(10.0f, endDist, 0.5f,
                    "Child should still be ~10 units from root (circular arc)");
        }

        @Test
        @DisplayName("Scale animation affects child bone position")
        void scaleAffectsChild() {
            int numFrames = 5;
            List<ZoaAniFile.AniBone> aniBones = new ArrayList<>();

            // Root with scale animation: scale from 1 to 2
            float[] rootLocal = AnimationSampler.identityCopy();
            List<ZoaAniFile.AniKeyframe> scaleKeys = new ArrayList<>();
            for (int f = 0; f <= numFrames; f++) {
                float s = 1.0f + (float) f / numFrames; // 1 to 2
                scaleKeys.add(new ZoaAniFile.AniKeyframe(f, f, new float[]{s, s, s}));
            }
            aniBones.add(new ZoaAniFile.AniBone(0, "Root",
                    rootLocal, rootLocal.clone(),
                    new float[]{1,1,1}, new float[]{0,0,0,1}, new float[]{0,0,0},
                    scaleKeys,
                    List.of(new ZoaAniFile.AniKeyframe(0, numFrames, new float[]{0,0,0,1})),
                    List.of(new ZoaAniFile.AniKeyframe(0, numFrames, new float[]{0,0,0}))));

            // Child at (0, 10, 0)
            float[] childLocal = AnimationSamplerTest.translationMatrix(0, 10, 0);
            float[] childWorld = AnimationSampler.mulMat4(childLocal, rootLocal);
            aniBones.add(AnimationClipTest.makeBone(1, "Child", childLocal, childWorld, numFrames));

            AnimationClip clip = new AnimationClip(new ZoaAniFile(3, numFrames, aniBones, "scale_test"));
            BakedArenaModel model = buildMatchingModel(clip);
            AnimationBinding binding = new AnimationBinding(clip, model);

            // At frame 0: child at Y=10
            SkeletonPose p0 = new SkeletonPose(clip.getBoneCount());
            p0.computeFromClip(clip, 0.0f);
            binding.applyToModel(p0);
            float[] w0 = binding.getCorrectedWorldTM(1);
            assertEquals(10.0f, w0[13], 0.5f, "Frame 0: child Y=10");

            // At last frame with scale=2: child should be at Y=20
            SkeletonPose pEnd = new SkeletonPose(clip.getBoneCount());
            pEnd.computeFromClip(clip, (float) numFrames);
            binding.applyToModel(pEnd);
            float[] wEnd = binding.getCorrectedWorldTM(1);
            assertEquals(20.0f, wEnd[13], 0.5f, "Last frame: child Y=20 (scaled 2x)");
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    /** Build a BakedArenaModel that matches a clip's bone names and rest poses. */
    static dev.capsulearena.client.model.BakedArenaModel buildMatchingModel(AnimationClip clip) {
        List<ZoaBone> modBones = new ArrayList<>();
        int[] parents = clip.getParentIndex();
        for (int i = 0; i < clip.getBoneCount(); i++) {
            String name = clip.getBoneNames()[i];
            float[] worldTM = clip.getRestWorldTM(i).clone();
            int parentId = parents[i]; // use clip's hierarchy for matching model
            ZoaMesh mesh = createSimpleMesh();
            modBones.add(createZoaBone(i, name, parentId, worldTM, mesh));
        }
        return new BakedArenaModel(createZoaModFile(modBones));
    }

    /** Create a ZoaBone with the full constructor signature. */
    static ZoaBone createZoaBone(int index, String name, int parentId, float[] worldTM, ZoaMesh mesh) {
        return new ZoaBone(index, name, parentId,
                mesh != null ? ZoaBone.CLASS_MESH : ZoaBone.CLASS_DUMMY, false,
                new float[]{worldTM[12], worldTM[13], worldTM[14]},
                new float[]{0, 0, 0, 1},
                new float[]{1, 1, 1},
                worldTM, AnimationSampler.identityCopy(), mesh);
    }

    /** Create a ZoaModFile with the full constructor signature. */
    static ZoaModFile createZoaModFile(List<ZoaBone> bones) {
        int meshCount = 0;
        int boneCount = 0;
        for (ZoaBone b : bones) {
            if (b.hasMesh()) meshCount++;
            else boneCount++;
        }
        return new ZoaModFile("test.mod", List.of(createDefaultMaterial()),
                bones, boneCount, meshCount);
    }

    /** Create a minimal mesh with one triangle for testing. */
    static ZoaMesh createSimpleMesh() {
        ZoaVertex[] verts = {
                new ZoaVertex(0, 0, 0, 0, 1, 0, 0, 0),
                new ZoaVertex(1, 0, 0, 0, 1, 0, 1, 0),
                new ZoaVertex(0, 0, 1, 0, 1, 0, 0, 1)
        };
        short[] indices = {0, 1, 2};
        ZoaMesh.MaterialGroup[] matGroups = {new ZoaMesh.MaterialGroup(0, 1, 0)};
        return new ZoaMesh(verts, indices, matGroups, false);
    }

    /** Create a default white material. */
    static ZoaMaterial createDefaultMaterial() {
        return new ZoaMaterial(0,
                new float[]{1, 1, 1, 1},
                new float[]{0, 0, 0, 0},
                new float[]{0, 0, 0, 0},
                new float[]{0, 0, 0, 0},
                0f, "");
    }
}
