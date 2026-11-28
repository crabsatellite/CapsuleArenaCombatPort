package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaAniFile;
import dev.capsulearena.format.ZoaAniParser;
import dev.capsulearena.format.ZoaModFile;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration test using REAL .mod and .ani files from the game.
 * Verifies the Java pipeline produces the same results as the verified
 * Python pipeline (verify_animation.py).
 * <p>
 * Python-verified reference values come from:
 *   Step 1c: stored LocalTM hierarchy → 55/55 parents
 *   Step 8:  correction_right pipeline → frame 0 matches stored WorldTM (err < 0.0001)
 *   Step 9:  Formula A frame 0 matches modRest (err=0.0000)
 *   Step 11: Local-delta frame 0 matches modRest (err=0.0000)
 */
class AnimationRealDataTest {

    private static final float EPSILON = 0.01f; // generous for float accumulation

    // Resolved from the original content root
    private static final String MOD_PATH = ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/0000.mod");
    private static final String ANI_PATH = ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/animations/0001.ani");

    private static AnimationClip clip;
    private static BakedArenaModel model;
    private static AnimationBinding binding;
    private static ZoaAniFile sourceAnimation;

    @BeforeAll
    static void loadRealData() throws IOException {
        Path modPath = Path.of(System.getProperty("user.dir")).resolve(MOD_PATH);
        Path aniPath = Path.of(System.getProperty("user.dir")).resolve(ANI_PATH);

        // Try project root first, then parent
        if (!Files.exists(modPath)) {
            modPath = Path.of(System.getProperty("user.dir")).getParent().resolve(MOD_PATH);
            aniPath = Path.of(System.getProperty("user.dir")).getParent().resolve(ANI_PATH);
        }

        if (!Files.exists(modPath) || !Files.exists(aniPath)) {
            // Test data files (.mod/.ani) are external assets not shipped in the repo.
            // Skip gracefully when not available.
            org.junit.jupiter.api.Assumptions.assumeTrue(false,
                    "Test data files not found (external asset). Skipping. Expected at: " + modPath);
            return;
        }

        byte[] modData = Files.readAllBytes(modPath);
        byte[] aniData = Files.readAllBytes(aniPath);

        ZoaModFile modFile = ZoaModParser.parse(modData, "0000.mod");
        ZoaAniFile aniFile = ZoaAniParser.parse(aniData, "0001.ani");
        sourceAnimation = aniFile;

        clip = new AnimationClip(aniFile);
        model = new BakedArenaModel(modFile);
        binding = new AnimationBinding(clip, model);
    }

    @Test
    @DisplayName("Parse .ani: 56 bones, 10 frames")
    void parseAni() {
        assertEquals(56, clip.getBoneCount(), "bone count");
        assertEquals(10, clip.getNumFrames(), "num frames");
        assertEquals(11, clip.getFrameCount(), "frame count (numFrames + 1)");
    }

    @Test
    @DisplayName("Parse .mod: 66 objects (28 meshes)")
    void parseMod() {
        assertEquals(66, model.getAllBones().size(), "all bones");
        assertEquals(28, model.getMeshBones().size(), "mesh bones");
    }

    @Test
    @DisplayName("Hierarchy: all .ani bones should have parents (stored LocalTM, threshold 0.5)")
    void hierarchyDetection() {
        int[] parents = clip.getParentIndex();
        int parentedCount = 0;
        for (int i = 1; i < clip.getBoneCount(); i++) {
            if (parents[i] >= 0) parentedCount++;
        }
        // Python Step 1c: 55/55 with stored LocalTM
        assertEquals(clip.getBoneCount() - 1, parentedCount,
                "All non-root bones should have parents with stored LocalTM");
    }

    @Test
    @DisplayName("Frame zero uses native keyed SQT or rotationless stored LocalTM")
    void correctionAtRestFrame() {
        // At frame 0: correction * composeSQT(restS, restQ, restP) should equal storedLocalTM
        // Python Step 8: max_err=0.00004794
        float maxErr = 0;
        for (int b = 0; b < clip.getBoneCount(); b++) {
            float[] bakedLocal = clip.getBakedLocalTM(b, 0);
            var source = sourceAnimation.getBones().get(b);
            float[] expected = source.getRotKeys().isEmpty() ? source.getRestLocalTM()
                    : AnimationSampler.composeSQT(
                            source.getScaleKeys().isEmpty() ? new float[]{1, 1, 1} : source.getScaleKeys().getFirst().values(),
                            source.getRotKeys().getFirst().values(),
                            source.getPosKeys().isEmpty() ? new float[3] : source.getPosKeys().getFirst().values());
            float err = AnimationSampler.matMaxError(bakedLocal, expected);
            if (err > maxErr) maxErr = err;
        }
        assertTrue(maxErr < 0.001f,
                "Frame 0 must match the native key consumer (max err: " + maxErr + ")");
    }

    @Test
    @DisplayName("Frame zero model pose matches the current native CModel")
    void frame0Propagation() throws Exception {
        var audit = com.google.gson.JsonParser.parseString(Files.readString(
                Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"native-animation-matrices.json")))).getAsJsonObject();
        com.google.gson.JsonObject fixture = null;
        for (var entry : audit.getAsJsonArray("fixtures")) {
            if (entry.getAsJsonObject().get("modelId").getAsString().equals("0000")) {
                fixture = entry.getAsJsonObject();
            }
        }
        assertNotNull(fixture);
        var pose = new SkeletonPose(clip.getBoneCount());
        pose.computeFromClip(clip, 0);
        var nativeBinding = new AnimationBinding(clip, model);
        nativeBinding.applyToModel(pose);
        try (var input = new java.io.DataInputStream(new java.util.zip.GZIPInputStream(
                Files.newInputStream(Path.of(fixture.get("matrixFile").getAsString()))))) {
            assertEquals(0, Float.intBitsToFloat(Integer.reverseBytes(input.readInt())));
            for (int node = 0; node < model.getAllBones().size(); node++) {
                for (int component = 0; component < 16; component++) {
                    float expected = Float.intBitsToFloat(Integer.reverseBytes(input.readInt()));
                    assertEquals(expected, nativeBinding.getCorrectedWorldTM(node)[component], 0.0001f,
                            model.getAllBones().get(node).name + ":component=" + component);
                }
            }
        }
    }

    @Test
    @DisplayName("AnimationBinding: frame 0 correctedWorldTM matches ANI worldTM for bound bones")
    void bindingFrame0MatchesAniWorldForBoundBones() {
        SkeletonPose pose = new SkeletonPose(clip.getBoneCount());
        pose.computeFromClip(clip, 0.0f);
        binding.applyToModel(pose);

        float maxErr = 0;
        String worstBone = "";
        int checkedCount = 0;

        for (int aniIdx = 0; aniIdx < clip.getBoneCount(); aniIdx++) {
            String boneName = clip.getBoneNames()[aniIdx];
            if (!binding.isBoneBound(boneName)) continue;
            float[] corrected = binding.getCorrectedWorldTM(boneName);
            if (corrected == null) continue;

            float err = AnimationSampler.matMaxError(corrected, pose.getWorldTM(aniIdx));
            if (err > maxErr) {
                maxErr = err;
                worstBone = boneName;
            }
            checkedCount++;
        }

        assertTrue(checkedCount > 0, "At least some bones should be bound");
        assertTrue(maxErr < 0.001f,
                "Frame 0 corrected WorldTM should match ANI worldTM for bound bones. " +
                "Worst: '" + worstBone + "' err=" + maxErr + " (checked " + checkedCount + " bones)");
    }

    @Test
    @DisplayName("Diagnostic: dump frame 0 and frame 5 bone positions")
    void dumpBonePositions() {
        assumeAnimationDiagnostics();
        SkeletonPose pose = new SkeletonPose(clip.getBoneCount());
        String[] keyBones = {"01", "02", "03",
                "l00", "l01", "l02", "l03", "l04",  // left arm
                "r00", "r01", "r02", "r03", "r04",  // right arm
                "l11", "l12", "l13",                 // left leg
                "r11", "r12", "r13"};                // right leg

        // Frame 0
        pose.computeFromClip(clip, 0.0f);
        binding.applyToModel(pose);
        System.out.println("=== FRAME 0 ===");
        for (String name : keyBones) {
            float[] wt = binding.getCorrectedWorldTM(name);
            BakedArenaModel.BakedBone mod = model.getBoneByName(name);
            if (wt != null && mod != null) {
                System.out.printf("  %-8s corrected=(%8.3f,%8.3f,%8.3f) modRest=(%8.3f,%8.3f,%8.3f) err=%.6f%n",
                        name, wt[12], wt[13], wt[14],
                        mod.restWorldTM[12], mod.restWorldTM[13], mod.restWorldTM[14],
                        AnimationSampler.matMaxError(wt, mod.restWorldTM));
            } else {
                System.out.println("  " + name + ": wt=" + (wt != null) + " mod=" + (mod != null));
            }
        }

        // Frame 5
        pose.computeFromClip(clip, 5.0f);
        binding.applyToModel(pose);
        System.out.println("=== FRAME 5 ===");
        for (String name : keyBones) {
            float[] wt = binding.getCorrectedWorldTM(name);
            BakedArenaModel.BakedBone mod = model.getBoneByName(name);
            if (wt != null && mod != null) {
                float dx = wt[12] - mod.restWorldTM[12];
                float dy = wt[13] - mod.restWorldTM[13];
                float dz = wt[14] - mod.restWorldTM[14];
                System.out.printf("  %-8s pos=(%8.3f,%8.3f,%8.3f) delta=(%8.3f,%8.3f,%8.3f)%n",
                        name, wt[12], wt[13], wt[14], dx, dy, dz);
            }
        }

        // Also dump bound bone count
        int bound = 0;
        for (int i = 0; i < binding.getBoneCount(); i++) {
            if (binding.isBoneBound(i)) bound++;
        }
        System.out.println("Bound: " + bound + "/" + binding.getBoneCount());

        // Dump UNBOUND mesh bones
        System.out.println("=== UNBOUND MESH BONES ===");
        for (BakedArenaModel.BakedBone b : model.getMeshBones()) {
            if (!binding.isBoneBound(b.name)) {
                System.out.printf("  UNBOUND mesh: %-20s%n", b.name);
            }
        }

        // Dump ANI bone names
        System.out.println("=== ANI BONE NAMES ===");
        for (int i = 0; i < clip.getBoneCount(); i++) {
            System.out.printf("  [%2d] %s%n", i, clip.getBoneNames()[i]);
        }

        // Show which mesh bones are bound and to which ani bone
        System.out.println("=== MESH BONE BINDING ===");
        for (BakedArenaModel.BakedBone b : model.getMeshBones()) {
            boolean isBound = binding.isBoneBound(b.name);
            int aniIdx = clip.getBoneIndex(b.name);
            System.out.printf("  mesh %-20s bound=%s aniIdx=%d%n", b.name, isBound, aniIdx);
        }

        // Check if mesh bone ani entries are actually animated vs static
        System.out.println("=== ANI BONE ANIMATION STATUS ===");
        String[] checkBones = {"BipL11", "L11", "BipL12", "L12", "BipL13", "L13",
                "BipR11", "R11", "BipL00", "L00", "BipL01", "L01", "BipL02", "L02",
                "BipL03", "L03", "L04"};
        for (String name : checkBones) {
            int idx = clip.getBoneIndex(name);
            if (idx < 0) { System.out.println("  " + name + ": not in ani"); continue; }
            float[] f0 = clip.getBakedLocalTM(idx, 0);
            float[] f5 = clip.getBakedLocalTM(idx, 5);
            float diff = AnimationSampler.matMaxError(f0, f5);
            int parentIdx = clip.getParentIndex()[idx];
            String parentName = parentIdx >= 0 ? clip.getBoneNames()[parentIdx] : "ROOT";
            // Check if this ani bone's parent has a mod counterpart
            boolean parentHasMod = parentIdx >= 0 &&
                    model.getBoneByName(clip.getBoneNames()[parentIdx]) != null;
            System.out.printf("  %-20s aniIdx=%2d parent=%-15s parentInMod=%s f0-f5_diff=%.6f%n",
                    name, idx, parentName, parentHasMod, diff);
        }

        // Check propagation chain for L11 specifically
        System.out.println("=== L11 PROPAGATION TRACE ===");
        pose.computeFromClip(clip, 5.0f);
        binding.applyToModel(pose);
        // Compare L11 corrected vs BipL11 corrected
        float[] l11corr = binding.getCorrectedWorldTM("L11");
        float[] bipL11corr = binding.getCorrectedWorldTM("BipL11");
        BakedArenaModel.BakedBone l11mod = model.getBoneByName("L11");
        BakedArenaModel.BakedBone bipL11mod = model.getBoneByName("BipL11");
        if (l11corr != null)
            System.out.printf("  L11    corrected=(%8.3f,%8.3f,%8.3f)%n", l11corr[12], l11corr[13], l11corr[14]);
        if (bipL11corr != null)
            System.out.printf("  BipL11 corrected=(%8.3f,%8.3f,%8.3f)%n", bipL11corr[12], bipL11corr[13], bipL11corr[14]);
        if (l11mod != null)
            System.out.printf("  L11    modRest  =(%8.3f,%8.3f,%8.3f)%n", l11mod.restWorldTM[12], l11mod.restWorldTM[13], l11mod.restWorldTM[14]);
        if (bipL11mod != null)
            System.out.printf("  BipL11 modRest  =(%8.3f,%8.3f,%8.3f)%n", bipL11mod.restWorldTM[12], bipL11mod.restWorldTM[13], bipL11mod.restWorldTM[14]);

        // Dump mod file info
        System.out.println("=== MOD FILE INFO ===");
        try {
            Path modPath2 = Path.of(System.getProperty("user.dir")).resolve(MOD_PATH);
            if (!Files.exists(modPath2)) modPath2 = Path.of(System.getProperty("user.dir")).getParent().resolve(MOD_PATH);
            byte[] modData2 = Files.readAllBytes(modPath2);
            java.nio.ByteBuffer hdr = java.nio.ByteBuffer.wrap(modData2).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            int nameTableSize = hdr.getInt(12);
            int nameCount = nameTableSize / 256;
            System.out.println("nameTableSize=" + nameTableSize + " nameCount=" + nameCount);

            // Check the Java material table parsing by probing
            ZoaModFile modFile2 = ZoaModParser.parse(modData2, "0000.mod");
            System.out.println("Java materials: " + modFile2.getMaterials().size());
            System.out.println("Java bones: " + modFile2.getBones().size());
            System.out.println("Java meshCount: " + modFile2.getMeshCount());
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
        }

        // Dump ALL mod bones with names and positions
        System.out.println("=== ALL MOD BONES ===");
        for (int i = 0; i < model.getAllBones().size(); i++) {
            BakedArenaModel.BakedBone b = model.getAllBones().get(i);
            System.out.printf("  [%2d] parent=%2d %-20s pos=(%8.3f,%8.3f,%8.3f)%n",
                    i, b.parentIdx, b.name,
                    b.restWorldTM[12], b.restWorldTM[13], b.restWorldTM[14]);
        }
    }

    @Test
    @DisplayName("AnimationBinding: frame 5 produces reasonable walk animation")
    void bindingFrame5WalkAnimation() {
        SkeletonPose restPose = new SkeletonPose(clip.getBoneCount());
        restPose.computeFromClip(clip, 0.0f);
        binding.applyToModel(restPose);

        java.util.Map<String, float[]> frame0 = new java.util.HashMap<>();
        for (BakedArenaModel.BakedBone bone : model.getAllBones()) {
            float[] tm = binding.getCorrectedWorldTM(bone.name);
            if (tm != null) frame0.put(bone.name, tm.clone());
        }

        SkeletonPose pose = new SkeletonPose(clip.getBoneCount());
        pose.computeFromClip(clip, 5.0f);
        binding.applyToModel(pose);

        int movedBones = 0;
        float maxTranslationDelta = 0.0f;
        String mostMoved = "";
        for (BakedArenaModel.BakedBone bone : model.getAllBones()) {
            if (!binding.isBoneBound(bone.name)) continue;
            float[] before = frame0.get(bone.name);
            float[] after = binding.getCorrectedWorldTM(bone.name);
            if (before == null || after == null) continue;
            float dx = after[12] - before[12];
            float dy = after[13] - before[13];
            float dz = after[14] - before[14];
            float delta = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (delta > 0.05f) movedBones++;
            if (delta > maxTranslationDelta) {
                maxTranslationDelta = delta;
                mostMoved = bone.name;
            }
        }

        assertTrue(movedBones >= 3, "Real animation should move several bound bones");
        assertTrue(maxTranslationDelta > 0.5f,
                "Frame 5 should visibly differ from frame 0; mostMoved=" + mostMoved
                        + " delta=" + maxTranslationDelta);
    }

    @Test
    @DisplayName("AnimationBinding: all corrected WorldTMs should have no NaN/Inf")
    void noNaNOrInf() {
        SkeletonPose pose = new SkeletonPose(clip.getBoneCount());

        for (int frame = 0; frame <= clip.getNumFrames(); frame++) {
            pose.computeFromClip(clip, (float) frame);
            binding.applyToModel(pose);

            for (int i = 0; i < binding.getBoneCount(); i++) {
                float[] wt = binding.getCorrectedWorldTM(i);
                if (wt == null) continue;
                for (int j = 0; j < 16; j++) {
                    assertFalse(Float.isNaN(wt[j]),
                            "Frame " + frame + " bone " + i + " worldTM[" + j + "] is NaN");
                    assertFalse(Float.isInfinite(wt[j]),
                            "Frame " + frame + " bone " + i + " worldTM[" + j + "] is Inf");
                }
            }
        }
    }

    @Test
    @DisplayName("AnimationBinding: frame 0 position check for specific key bones")
    void frame0KeyBonePositions() {
        SkeletonPose pose = new SkeletonPose(clip.getBoneCount());
        pose.computeFromClip(clip, 0.0f);
        binding.applyToModel(pose);

        assertBoneMatchesAniPose("01", pose);
        assertBoneMatchesAniPose("02", pose);
        assertBoneMatchesAniPose("l11", pose);
        assertBoneMatchesAniPose("r11", pose);
        assertBoneMatchesAniPose("l12", pose);
        assertBoneMatchesAniPose("l13", pose);
    }

    @Test
    @DisplayName("Diagnostic: dump material boundary data")
    void dumpMaterialBoundary() throws IOException {
        assumeAnimationDiagnostics();
        Path modPath2 = Path.of(System.getProperty("user.dir")).resolve(MOD_PATH);
        if (!Files.exists(modPath2)) modPath2 = Path.of(System.getProperty("user.dir")).getParent().resolve(MOD_PATH);
        byte[] modData = Files.readAllBytes(modPath2);
        java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(modData).order(java.nio.ByteOrder.LITTLE_ENDIAN);

        int nameTableSize = buf.getInt(12);
        int nameCount = nameTableSize / 256;
        int matTableOffset = 24 + nameTableSize; // HEADER_SIZE=24
        int off = matTableOffset + 1; // skip 1-byte padding
        int MATERIAL_ENTRY_SIZE = 580;

        System.out.println("=== MATERIAL BOUNDARY DUMP ===");
        System.out.println("matTableOffset=" + matTableOffset + " nameCount=" + nameCount);
        for (int i = 0; i < Math.min(nameCount, 20); i++) {
            if (off + MATERIAL_ENTRY_SIZE > modData.length) {
                System.out.println("  mat[" + i + "]: past EOF");
                break;
            }
            float dr = buf.getFloat(off);
            float dg = buf.getFloat(off + 4);
            float db = buf.getFloat(off + 8);
            float da = buf.getFloat(off + 12);

            // Check with Java float precision
            boolean rgbOkJava = !(dr < -0.1f || dr > 1.1f) && !(dg < -0.1f || dg > 1.1f) && !(db < -0.1f || db > 1.1f);
            boolean alphaOkJava = !(Math.abs(da) >= 0.1f && Math.abs(da - 1.0f) >= 0.1f);
            boolean javaAccepts = rgbOkJava && alphaOkJava;

            // Check with Python double precision
            double drd = dr, dgd = dg, dbd = db, dad = da;
            boolean rgbOkPy = (drd >= -0.1 && drd <= 1.1) && (dgd >= -0.1 && dgd <= 1.1) && (dbd >= -0.1 && dbd <= 1.1);
            boolean alphaOkPy = (Math.abs(dad) < 0.1 || Math.abs(dad - 1.0) < 0.1);
            boolean pyAccepts = rgbOkPy && alphaOkPy;

            System.out.printf("  mat[%2d] diffuse=(%.10f, %.10f, %.10f, %.10f) java=%s python=%s%n",
                    i, dr, dg, db, da, javaAccepts, pyAccepts);

            if (!javaAccepts) {
                System.out.println("    ^^^ Java STOPS here");
                break;
            }
            if (!pyAccepts) {
                System.out.println("    ^^^ Python would STOP here, but Java continues");
            }
            off += MATERIAL_ENTRY_SIZE;
        }
    }

    private void assertBoneMatchesAniPose(String name, SkeletonPose pose) {
        float[] wt = binding.getCorrectedWorldTM(name);
        assertNotNull(wt, "Bone '" + name + "' not found in binding");
        int aniIdx = clip.getBoneIndex(name);
        assertTrue(aniIdx >= 0, "Bone '" + name + "' not found in ANI clip");
        float[] expected = pose.getWorldTM(aniIdx);
        assertEquals(expected[12], wt[12], 0.001f, "Bone '" + name + "' X");
        assertEquals(expected[13], wt[13], 0.001f, "Bone '" + name + "' Y");
        assertEquals(expected[14], wt[14], 0.001f, "Bone '" + name + "' Z");
    }

    private static void assumeAnimationDiagnostics() {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                Boolean.getBoolean("capsulearena.animationDiagnostics"),
                "Verbose animation diagnostics are opt-in.");
    }
}
