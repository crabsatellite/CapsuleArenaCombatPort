package dev.capsulearena.client.animation;

import dev.capsulearena.format.ZoaAniFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Immutable source ANI tracks and local matrices.
 *
 * The native 0x1001B530 sampler holds values inside a key interval and
 * interpolates from previous.end to next.start between intervals. It selects
 * the first key before the first interval. Quaternion interpolation follows
 * native 0x1007B86E, including FLT_EPSILON and no extra normalization.
 *
 * When there are no rotation keys, 0x1001BD50 returns the serialized LocalTM.
 * Otherwise it composes keyed SQT without an invented rest-pose correction.
 * ANI-inferred WorldTMs remain useful diagnostics; CNode playback uses the MOD
 * parent chain through AnimationBinding instead.
 */
public final class AnimationClip {
    private static final dev.combatcontent.protocol.IntervalSampling.Access<ZoaAniFile.AniKeyframe> INTERVAL_ACCESS =
            new dev.combatcontent.protocol.IntervalSampling.Access<>(ZoaAniFile.AniKeyframe::startFrame,
                    ZoaAniFile.AniKeyframe::endFrame, ZoaAniFile.AniKeyframe::values);
    private static final float[] SOURCE_KEYED_EMPTY_SCALE = {1,1,1};
    private static final float[] SOURCE_KEYED_EMPTY_POSITION = {0,0,0};

    private static final Logger LOGGER = LoggerFactory.getLogger(AnimationClip.class);
    /** No invented idle ANI. Constructing a binding retains the loaded WorldTM;
     * only an explicit applyToModel updates its serialized LocalTM parent chain. */
    public static AnimationClip sourceModelRestOnly() {
        return new AnimationClip(new ZoaAniFile(0, 0, List.of(), "source-mod-local-rest-only"));
    }

    // ---- Identity ----
    private final String filename;
    private final dev.capsulearena.data.SourceAssetIdentity loadedAssetIdentity;
    private final SourceAniCurveInputs.Provenance curveInput;
    /** Last valid frame index (0-based). An animation with 31 frames has numFrames=30. */
    private final int numFrames;
    /** Total number of frames = numFrames + 1. Used for array sizing. */
    private final int frameCount;

    // ---- Skeleton structure ----
    private final int boneCount;
    private final String[] boneNames;        // Original case from .ani file
    private final int[] parentIndex;         // -1 for root bones (no explicit parent in .ani)
    /** Rest-pose local transforms from .ani. LocalTM = bone-to-parent space. */
    private final float[][] restLocalTMs;    // [bone][16]
    /** Rest-pose world transforms from .ani. WorldTM = bone-to-root (model) space. */
    private final float[][] restWorldTMs;    // [bone][16]
    /** Inverse of rest WorldTM, pre-computed for world-space retargeting if needed. */
    private final float[][] invRestWorldTMs; // [bone][16]
    private final float[][] restScales;
    private final float[][] restQuaternions;
    private final float[][] restPositions;

    // ---- Per-bone correction matrices ----
    // Reconciles the stored LocalTM with the composed SQT rest matrix.
    // correctionC[b] = storedLocalTM[b] * inv(composeSQT(restScale[b], restQuat[b], restPos[b]))
    private final float[][] corrections;  // [bone][16]

    // ---- Per-bone per-frame SQT values from the native interval sampler ----
    private final float[][][] frameScales;    // [bone][frame][3] — (sx, sy, sz)
    private final float[][][] frameQuats;     // [bone][frame][4] — (qx, qy, qz, qw) XYZW
    private final float[][][] framePositions; // [bone][frame][3] — (tx, ty, tz)

    // ---- Pre-baked per-frame local matrices ----
    // Keyed SQT, or serialized LocalTM for a rotationless node.
    private final float[][][] localTMs;   // [bone][frame][16]
    private final List<List<ZoaAniFile.AniKeyframe>> sourceScaleKeys;
    private final List<List<ZoaAniFile.AniKeyframe>> sourceRotationKeys;
    private final List<List<ZoaAniFile.AniKeyframe>> sourcePositionKeys;

    // ---- Bone name lookup (lowercase -> bone index) ----
    private final Map<String, Integer> boneIndexByName;
    private final Map<String,Integer> sourceBoneIndexByExactName=new HashMap<>();

    // =========================================================================
    // Constructor
    // =========================================================================

    /**
     * Process a parsed .ani file into a ready-to-use animation clip.
     *
     * @param aniFile the parsed animation data
     */
    public AnimationClip(ZoaAniFile aniFile) {
        this(aniFile, null);
    }

    AnimationClip(ZoaAniFile aniFile, dev.capsulearena.data.SourceAssetIdentity loadedAssetIdentity) {
        this(aniFile,loadedAssetIdentity,null);
    }
    AnimationClip(ZoaAniFile aniFile, dev.capsulearena.data.SourceAssetIdentity loadedAssetIdentity,SourceAniCurveInputs.Provenance curveInput) {
        this.loadedAssetIdentity = loadedAssetIdentity;
        this.curveInput=curveInput;
        this.filename = aniFile.getFilename();
        this.numFrames = aniFile.getNumFrames();
        this.frameCount = numFrames + 1;

        List<ZoaAniFile.AniBone> bones = aniFile.getBones();
        sourceScaleKeys = bones.stream().map(b -> List.copyOf(b.getScaleKeys())).toList();
        sourceRotationKeys = bones.stream().map(b -> List.copyOf(b.getRotKeys())).toList();
        sourcePositionKeys = bones.stream().map(b -> List.copyOf(b.getPosKeys())).toList();
        this.boneCount = bones.size();

        // ---- Store bone names and rest-pose data ----
        this.boneNames = new String[boneCount];
        this.restLocalTMs = new float[boneCount][];
        this.restWorldTMs = new float[boneCount][];
        this.restScales = new float[boneCount][];
        this.restQuaternions = new float[boneCount][];
        this.restPositions = new float[boneCount][];
        this.boneIndexByName = new HashMap<>();

        this.invRestWorldTMs = new float[boneCount][];

        for (int boneIdx = 0; boneIdx < boneCount; boneIdx++) {
            ZoaAniFile.AniBone bone = bones.get(boneIdx);
            boneNames[boneIdx] = bone.getName();
            restLocalTMs[boneIdx] = bone.getRestLocalTM().clone();
            restWorldTMs[boneIdx] = bone.getRestWorldTM().clone();
            restScales[boneIdx] = bone.getRestScale().clone();
            restQuaternions[boneIdx] = bone.getRestQuat().clone();
            restPositions[boneIdx] = bone.getRestPos().clone();
            boneIndexByName.put(bone.getName().toLowerCase(Locale.ROOT), boneIdx);
            sourceBoneIndexByExactName.putIfAbsent(bone.getName(),boneIdx);

            // Pre-compute inverse rest WorldTM (used if world-space retargeting is needed)
            float[] inv = AnimationSampler.invertMat4(restWorldTMs[boneIdx]);
            invRestWorldTMs[boneIdx] = (inv != null) ? inv : AnimationSampler.identityCopy();
        }

        // ---- Build hierarchy using stored LocalTM (not composeSQT) ----
        this.parentIndex = buildHierarchy(bones, filename);

        // ---- Compute correction matrices per bone ----
        // The stored LocalTM and the SQT-composed matrix may differ. The correction
        // matrix captures this difference so that animated SQT values produce local TMs
        // consistent with the stored rest LocalTM:
        //   correctionC = storedLocalTM * inv(composeSQT(restScale, restQuat, restPos))
        // Retained for historical diagnostics only; never applied to playback.
        this.corrections = new float[boneCount][];
        for (int boneIdx = 0; boneIdx < boneCount; boneIdx++) {
            ZoaAniFile.AniBone bone = bones.get(boneIdx);
            float[] restSQTMatrix = AnimationSampler.composeSQT(
                    bone.getRestScale(), bone.getRestQuat(), bone.getRestPos());
            float[] invRestSQT = AnimationSampler.invertMat4(restSQTMatrix);
            if (invRestSQT != null) {
                corrections[boneIdx] = AnimationSampler.mulMat4(bone.getRestLocalTM(), invRestSQT);
            } else {
                // Singular SQT matrix (degenerate bone) -- identity correction is safe
                corrections[boneIdx] = AnimationSampler.identityCopy();
            }
        }

        // ---- Expand keyframes to per-frame SQT arrays ----
        // Hold authored intervals and interpolate their gaps using the same
        // sampler for integer and fractional animation frames.
        this.frameScales = new float[boneCount][][];
        this.frameQuats = new float[boneCount][][];
        this.framePositions = new float[boneCount][][];

        for (int boneIdx = 0; boneIdx < boneCount; boneIdx++) {
            ZoaAniFile.AniBone bone = bones.get(boneIdx);
            boolean sourceKeyed = !bone.getRotKeys().isEmpty();
            // Current C24520 uses rotation-key presence as the LocalTM gate.
            // Inside C23D70 a missing scale/position channel starts at identity/
            // zero, not the serialized rest SQT (original isolated controls).
            frameScales[boneIdx] = expandKeys(bone.getScaleKeys(), numFrames, 3,
                    sourceKeyed ? SOURCE_KEYED_EMPTY_SCALE : bone.getRestScale());
            frameQuats[boneIdx] = expandKeys(bone.getRotKeys(), numFrames, 4, bone.getRestQuat());
            framePositions[boneIdx] = expandKeys(bone.getPosKeys(), numFrames, 3,
                    sourceKeyed ? SOURCE_KEYED_EMPTY_POSITION : bone.getRestPos());
        }

        // ---- Pre-bake per-frame local matrices ----
        // Compose native keyed SQT, with no rest correction. Preserve the exact
        // stored LocalTM when the native rotation-key gate is empty.
        this.localTMs = new float[boneCount][frameCount][];
        for (int boneIdx = 0; boneIdx < boneCount; boneIdx++) {
            for (int frame = 0; frame < frameCount; frame++) {
                float[] animatedSQT = AnimationSampler.composeSQT(
                        frameScales[boneIdx][frame],
                        frameQuats[boneIdx][frame],
                        framePositions[boneIdx][frame]);
                localTMs[boneIdx][frame] = sourceRotationKeys.get(boneIdx).isEmpty()
                        ? restLocalTMs[boneIdx].clone() : animatedSQT;
            }
        }

        // Log summary
        int animatedCount = 0;
        for (ZoaAniFile.AniBone bone : bones) {
            if (bone.isAnimated()) animatedCount++;
        }
        LOGGER.debug("AnimationClip '{}': {} frames, {} bones ({} animated)",
                filename, numFrames, boneCount, animatedCount);
    }

    // =========================================================================
    // Public API
    // =========================================================================

    /** Total animation frame count (numFrames + 1). */
    public int getFrameCount() {
        return frameCount;
    }

    /** Null for parsed-only/synthetic callers; never reconstruct from filename. */
    public dev.capsulearena.data.SourceAssetIdentity loadedAssetIdentity() { return loadedAssetIdentity; }
    public SourceAniCurveInputs.Provenance curveInput() { return curveInput; }

    /** Last frame index. */
    public int getNumFrames() {
        return numFrames;
    }

    /** Number of bones in this animation. */
    public int getBoneCount() {
        return boneCount;
    }

    /** Bone names array (original case). */
    public String[] getBoneNames() {
        return boneNames;
    }

    /** Parent index array (-1 for roots). */
    public int[] getParentIndex() {
        return parentIndex;
    }

    /** Get the original filename of this animation. */
    public String getFilename() {
        return filename;
    }

    /**
     * Get bone index by name (case-insensitive). Returns -1 if not found.
     */
    public int getBoneIndex(String name) {
        Integer idx = boneIndexByName.get(name.toLowerCase(Locale.ROOT));
        return idx != null ? idx : -1;
    }
    public int getSourceBoneIndexExact(String name){return sourceBoneIndexByExactName.getOrDefault(name,-1);}

    /**
     * Check if this animation has a bone with the given name (case-insensitive).
     */
    public boolean hasBone(String name) {
        return boneIndexByName.containsKey(name.toLowerCase(Locale.ROOT));
    }

    /**
     * Get the pre-baked local TM for a bone at an integer frame.
     * This is native keyed SQT, or the rotationless stored LocalTM.
     *
     * @param boneIdx bone index
     * @param frame   frame index (clamped to [0, numFrames])
     * @return 16-float DX row-major local transform
     */
    public float[] getBakedLocalTM(int boneIdx, int frame) {
        frame = Math.max(0, Math.min(frame, numFrames));
        return localTMs[boneIdx][frame];
    }

    /**
     * Get rest-pose LocalTM for a bone (stored matrix from .ani file).
     */
    public float[] getRestLocalTM(int boneIdx) {
        return restLocalTMs[boneIdx];
    }

    /**
     * Get rest-pose WorldTM for a bone (stored matrix from .ani file).
     */
    public float[] getRestWorldTM(int boneIdx) {
        return restWorldTMs[boneIdx];
    }

    /**
     * Get pre-computed inv(restWorldTM) for a bone. Used for world-space retargeting.
     */
    public float[] getInvRestWorldTM(int boneIdx) {
        return invRestWorldTMs[boneIdx];
    }

    /**
     * Get the correction matrix for a bone.
     */
    public float[] getCorrection(int boneIdx) {
        return corrections[boneIdx];
    }

    /**
     * Get the per-frame scale values for a bone.
     */
    public float[] getFrameScale(int boneIdx, int frame) {
        frame = Math.max(0, Math.min(frame, numFrames));
        return frameScales[boneIdx][frame];
    }

    /**
     * Get the per-frame quaternion values for a bone.
     */
    public float[] getFrameQuat(int boneIdx, int frame) {
        frame = Math.max(0, Math.min(frame, numFrames));
        return frameQuats[boneIdx][frame];
    }

    /**
     * Get the per-frame position values for a bone.
     */
    public float[] getFramePosition(int boneIdx, int frame) {
        frame = Math.max(0, Math.min(frame, numFrames));
        return framePositions[boneIdx][frame];
    }

    /**
     * Sample an interpolated BoneTransform at a fractional frame.
     * Holds values within inclusive intervals and interpolates their gaps.
     * Rotation uses the shared raw binary32 spherical profile without normalization.
     *
     * @param boneIdx bone index
     * @param frame   fractional frame (e.g., 5.3)
     * @return BoneTransform with interpolated S, Q, T (raw, before correction)
     */
    public boolean hasSourceRotationKeys(int boneIdx) {
        return !sourceRotationKeys.get(boneIdx).isEmpty();
    }

    public BoneTransform sampleSQT(int boneIdx, float frame) {
        float clamped = Math.max(0, Math.min(frame, numFrames));
        boolean sourceKeyed = hasSourceRotationKeys(boneIdx);
        return new BoneTransform(
                sampleSourceTrack(sourceScaleKeys.get(boneIdx), clamped, 3,
                        sourceKeyed ? SOURCE_KEYED_EMPTY_SCALE : restScales[boneIdx]),
                sampleSourceTrack(sourceRotationKeys.get(boneIdx), clamped, 4, restQuaternions[boneIdx]),
                sampleSourceTrack(sourcePositionKeys.get(boneIdx), clamped, 3,
                        sourceKeyed ? SOURCE_KEYED_EMPTY_POSITION : restPositions[boneIdx]));
    }

    public void sampleSQTInto(int boneIdx, float frame, BoneTransform out) {
        float clamped = Math.max(0, Math.min(frame, numFrames));
        int lower = (int) clamped;
        float[] s;
        float[] q;
        float[] p;
        if (clamped == lower || lower >= numFrames) {
            int f = Math.min(lower, numFrames);
            s = frameScales[boneIdx][f];
            q = frameQuats[boneIdx][f];
            p = framePositions[boneIdx][f];
        } else {
            boolean sourceKeyed = hasSourceRotationKeys(boneIdx);
            s = sampleSourceTrack(sourceScaleKeys.get(boneIdx), clamped, 3,
                    sourceKeyed ? SOURCE_KEYED_EMPTY_SCALE : restScales[boneIdx]);
            q = sampleSourceTrack(sourceRotationKeys.get(boneIdx), clamped, 4, restQuaternions[boneIdx]);
            p = sampleSourceTrack(sourcePositionKeys.get(boneIdx), clamped, 3,
                    sourceKeyed ? SOURCE_KEYED_EMPTY_POSITION : restPositions[boneIdx]);
        }
        out.setFromSQT(s, q, p);
    }

    /** Duration in seconds at 30 FPS. */
    public float getDurationSeconds() {
        return numFrames / 30.0f;
    }

    /** Duration in the original frames (= numFrames). */
    public int getDurationFrames() {
        return numFrames;
    }

    // =========================================================================
    // Hierarchy detection
    // =========================================================================

    /**
     * Infer the bone hierarchy from rest-pose transforms.
     * <p>
     * The .ani format does not store parent indices explicitly. Instead, we
     * reconstruct the hierarchy by testing each bone against all preceding bones:
     * if {@code childLocalTM * candidateParentWorldTM ≈ childWorldTM} (within a
     * tolerance of 0.5 in max element-wise error), the candidate is accepted as
     * the parent.
     * <p>
     * Uses the stored LocalTM (not the composed SQT matrix) for accuracy, since
     * the stored LocalTM is the authoritative bone-to-parent transform.
     *
     * @param bones    the parsed bone list from the .ani file
     * @param filename animation filename (for log messages)
     * @return array of parent indices, -1 for root bones
     */
    private static int[] buildHierarchy(List<ZoaAniFile.AniBone> bones, String filename) {
        int boneCount = bones.size();
        int[] parents = new int[boneCount];
        if (boneCount == 0) return parents;
        parents[0] = -1; // First bone is always root

        int matchedCount = 0;
        for (int childIdx = 1; childIdx < boneCount; childIdx++) {
            ZoaAniFile.AniBone child = bones.get(childIdx);
            float[] childLocalTM = child.getRestLocalTM();
            float[] childWorldTM = child.getRestWorldTM();

            int bestParentIdx = -1;
            float bestError = Float.MAX_VALUE;

            // Test every preceding bone as a candidate parent. The correct parent
            // is the one where childLocalTM * parentWorldTM most closely matches
            // childWorldTM (the identity: WorldTM = LocalTM * ParentWorldTM).
            for (int candidateIdx = 0; candidateIdx < childIdx; candidateIdx++) {
                float[] candidateWorldTM = bones.get(candidateIdx).getRestWorldTM();
                float[] recomputedWorldTM = AnimationSampler.mulMat4(childLocalTM, candidateWorldTM);
                float error = AnimationSampler.matMaxError(recomputedWorldTM, childWorldTM);
                if (error < bestError) {
                    bestError = error;
                    bestParentIdx = candidateIdx;
                }
            }

            if (bestError < 0.5f) {
                parents[childIdx] = bestParentIdx;
                matchedCount++;
            } else {
                // No plausible parent found; treat as a secondary root
                parents[childIdx] = -1;
                LOGGER.warn("{}: bone {} '{}' no parent found (best error: {})",
                        filename, childIdx, child.getName(), String.format("%.4f", bestError));
            }
        }

        LOGGER.debug("{}: hierarchy built, {}/{} bones have parents",
                filename, matchedCount, boneCount - 1);
        return parents;
    }

    // =========================================================================
    // Keyframe expansion
    // =========================================================================

    /**
     * Expand .ani keyframe ranges into a dense per-frame array.
     * <p>
     * Holds each inclusive interval, interpolates gaps and uses the first key
     * before the first interval. Only an empty channel consumes its explicit fallback.
     *
     * @param keys       keyframe ranges from the .ani bone channel
     * @param numFrames  last frame index (total frames = numFrames + 1)
     * @param valueCount number of floats per value (3 for scale/position, 4 for quaternion)
     * @param restValue  rest-pose value for leading unkeyed slots
     * @return dense array [frameCount][valueCount], guaranteed non-null at every index
     */
    private static float[][] expandKeys(List<ZoaAniFile.AniKeyframe> keys, int numFrames,
                                         int valueCount, float[] restValue) {
        float[][] result = new float[numFrames + 1][];
        for (int frame = 0; frame <= numFrames; frame++) {
            result[frame] = sampleSourceTrack(keys, frame, valueCount, restValue);
        }
        return result;
    }

    /**
     * Native 0x1001B530: hold a key within its interval; interpolate gaps from
     * previous.end to next.start. Before the first interval use the first key,
     * not the rest pose. Rotation uses the native spherical interpolation path.
     */
    static float[] sampleSourceTrack(List<ZoaAniFile.AniKeyframe> keys, float frame,
                                    int valueCount, float[] emptyValue) {
        if (keys.isEmpty()) return emptyValue;
        if (keys.size() == 1) return keys.getFirst().values();
        return dev.combatcontent.protocol.IntervalSampling.sample(keys, INTERVAL_ACCESS, frame, valueCount,
                emptyValue, valueCount == 4 ? dev.combatcontent.protocol.IntervalSampling.Interpolation.SPHERICAL_RAW32
                        : dev.combatcontent.protocol.IntervalSampling.Interpolation.LINEAR32);
    }
}
