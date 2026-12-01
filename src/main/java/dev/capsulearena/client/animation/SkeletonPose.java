package dev.capsulearena.client.animation;

/**
 * Holds the computed transforms for all bones of a skeleton at a single
 * point in time. This is the output of the animation pipeline and the
 * input to the renderer via {@link AnimationBinding}.
 * <p>
 * Stores both local TMs and world TMs in .ani space:
 * <ul>
 *   <li><b>Local TMs</b>: native keyed SQT or rotationless stored LocalTM</li>
 *   <li><b>World TMs</b>: bone-to-root transforms, computed by propagating local TMs
 *       through the bone hierarchy (worldTM = localTM * parentWorldTM). These are the
 *       diagnostic ANI-space transforms; rendering composes the MOD parent chain.</li>
 * </ul>
 * <p>
 * All matrices are 4x4 DX row-major (row-vector convention: v' = v * M).
 * Translation is stored in row 3 (indices [12..14]).
 */
public final class SkeletonPose {

    private final int boneCount;
    private final float[][] localTMs;        // [bone][16] -- corrected local TMs from animation
    private final float[][] worldTMs;        // [bone][16] -- propagated world TMs (.ani space)
    private final BoneTransform[] workSQTs;  // [bone] -- working buffer for interpolated SQTs
    private final boolean[] workSqtValid;
    private final float[] tempMatrix;        // [16] -- temp buffer for matrix composition
    private AnimationClip sampledSqtClip;
    private float sourceFrame;

    // =========================================================================
    // Constructor
    // =========================================================================

    /**
     * Create a pose buffer for a skeleton with the given bone count.
     *
     * @param boneCount number of bones
     */
    public SkeletonPose(int boneCount) {
        this.boneCount = boneCount;
        this.localTMs = new float[boneCount][16];
        this.worldTMs = new float[boneCount][16];
        this.workSQTs = new BoneTransform[boneCount];
        this.workSqtValid = new boolean[boneCount];
        this.tempMatrix = new float[16];

        for (int b = 0; b < boneCount; b++) {
            workSQTs[b] = new BoneTransform();
        }
    }

    // =========================================================================
    // Pose computation
    // =========================================================================

    /**
     * Compute the skeleton pose from an animation clip at a fractional frame.
     * Samples native local matrices and propagates the diagnostic ANI hierarchy.
     * <p>
     * For integer frames, uses the pre-baked local TM directly (fast path).
     * Fractional frames use the same source key-interval sampler.
     *
     * @param clip  the animation clip
     * @param frame fractional frame
     */
    public BoneTransform getSampledSQTIfMatching(AnimationClip clip, int boneIdx) {
        return clip == sampledSqtClip && boneIdx >= 0 && boneIdx < boneCount && workSqtValid[boneIdx]
                ? workSQTs[boneIdx] : null;
    }

    public void computeFromClip(AnimationClip clip, float frame) {
        sourceFrame = frame;
        sampledSqtClip = clip;
        int lowerFrame = (int) frame;
        float fraction = frame - lowerFrame;
        lowerFrame = Math.max(0, Math.min(lowerFrame, clip.getNumFrames()));
        int upperFrame = Math.min(lowerFrame + 1, clip.getNumFrames());

        int[] parents = clip.getParentIndex();
        int clipBoneCount = Math.min(clip.getBoneCount(), this.boneCount);

        for (int boneIdx = 0; boneIdx < clipBoneCount; boneIdx++) {
            float[] localTM;

            if (fraction == 0.0f || lowerFrame == upperFrame || !clip.hasSourceRotationKeys(boneIdx)) {
                // Integer frame (or at last frame) -- use the pre-baked local TM
                // directly. This is the fast path: no SQT interpolation or matrix
                // composition needed, since the constructor already baked these.
                workSqtValid[boneIdx] = false;
                localTM = clip.getBakedLocalTM(boneIdx, lowerFrame);
            } else {
                // Fractional frame -- must interpolate between the two bounding frames
                // at the source SQT level, then compose without renormalization.
                BoneTransform sampled = workSQTs[boneIdx];
                clip.sampleSQTInto(boneIdx, frame, sampled);
                workSqtValid[boneIdx] = true;
                sampled.toMatrix(tempMatrix);
                localTM = tempMatrix;
            }

            // Store the computed local TM for this bone
            System.arraycopy(localTM, 0, localTMs[boneIdx], 0, 16);

            // Propagate through hierarchy to compute the world TM.
            // DX row-vector convention: worldTM = localTM * parentWorldTM
            // Root bones (parentIndex == -1) have worldTM == localTM.
            if (parents[boneIdx] < 0) {
                System.arraycopy(localTM, 0, worldTMs[boneIdx], 0, 16);
            } else {
                AnimationSampler.mulMat4(localTM, worldTMs[parents[boneIdx]], worldTMs[boneIdx]);
            }
        }
    }

    /**
     * Blend two poses together (for crossfade transitions).
     * <p>
     * Decomposes each bone's local TM to extract the rotation quaternion and
     * translation, then uses SLERP for rotation and LERP for translation and
     * scale. This avoids the shearing artifacts produced by element-wise
     * matrix linear interpolation during large rotations.
     * <p>
     * Decomposition extracts:
     * <ul>
     *   <li>Translation: matrix elements [12], [13], [14] (row 3 in DX row-major)</li>
     *   <li>Scale: length of rows 0, 1, 2 of the upper 3x3</li>
     *   <li>Rotation quaternion: from the normalized upper 3x3 via
     *       Shepperd's method</li>
     * </ul>
     * After SLERP/LERP, the result is recomposed into a local TM and the
     * hierarchy is re-propagated to produce valid world TMs.
     *
     * @param poseA   first pose (weight = 1 - weight)
     * @param poseB   second pose (weight = weight)
     * @param weight  blend factor [0, 1]
     * @param clip    the animation clip (for hierarchy info)
     */
    public void blendFrom(SkeletonPose poseA, SkeletonPose poseB, float weight,
                          AnimationClip clip) {
        sampledSqtClip = null;
        int[] parents = clip.getParentIndex();
        int blendBoneCount = Math.min(clip.getBoneCount(), this.boneCount);

        // Temp arrays for SQT decomposition/interpolation
        float[] scaleA = new float[3], scaleB = new float[3], scaleR = new float[3];
        float[] quatA = new float[4], quatB = new float[4], quatR = new float[4];
        float[] posA = new float[3], posB = new float[3], posR = new float[3];

        for (int boneIdx = 0; boneIdx < blendBoneCount; boneIdx++) {
            float[] matA = poseA.localTMs[boneIdx];
            float[] matB = poseB.localTMs[boneIdx];

            // Decompose both matrices to SQT
            decomposeMatrix(matA, scaleA, quatA, posA);
            decomposeMatrix(matB, scaleB, quatB, posB);

            // LERP scale
            scaleR[0] = scaleA[0] + (scaleB[0] - scaleA[0]) * weight;
            scaleR[1] = scaleA[1] + (scaleB[1] - scaleA[1]) * weight;
            scaleR[2] = scaleA[2] + (scaleB[2] - scaleA[2]) * weight;

            // SLERP rotation (handles large angular differences correctly)
            AnimationSampler.slerp(quatA, quatB, weight, quatR);

            // LERP translation
            posR[0] = posA[0] + (posB[0] - posA[0]) * weight;
            posR[1] = posA[1] + (posB[1] - posA[1]) * weight;
            posR[2] = posA[2] + (posB[2] - posA[2]) * weight;

            // Recompose to matrix
            AnimationSampler.composeSQT(scaleR, quatR, posR, localTMs[boneIdx]);

            // Re-propagate hierarchy from the blended local TMs to produce
            // valid world TMs (cannot simply blend world TMs because the
            // hierarchy propagation is non-linear).
            if (parents[boneIdx] < 0) {
                System.arraycopy(localTMs[boneIdx], 0, worldTMs[boneIdx], 0, 16);
            } else {
                AnimationSampler.mulMat4(localTMs[boneIdx], worldTMs[parents[boneIdx]], worldTMs[boneIdx]);
            }
        }
    }

    /** Crossfade two clips in the active clip's literal bone-name carrier.
     * Source ANI arrays are not required to share index order; mixing index N
     * with unrelated index N corrupts attachment origins during transitions. */
    public void blendFromByBoneName(SkeletonPose outgoingPose,AnimationClip outgoingClip,
                                    SkeletonPose activePose,float weight,AnimationClip activeClip) {
        sampledSqtClip = null;
        int[] parents=activeClip.getParentIndex();
        int count=Math.min(activeClip.getBoneCount(),boneCount);
        String[] names=activeClip.getBoneNames();
        float[] scaleA=new float[3],scaleB=new float[3],scaleR=new float[3];
        float[] quatA=new float[4],quatB=new float[4],quatR=new float[4];
        float[] posA=new float[3],posB=new float[3],posR=new float[3];
        for(int activeIndex=0;activeIndex<count;activeIndex++) {
            int outgoingIndex=outgoingClip.getBoneIndex(names[activeIndex]);
            float[] matA=outgoingIndex>=0 && outgoingIndex<outgoingPose.boneCount
                    ? outgoingPose.localTMs[outgoingIndex] : activePose.localTMs[activeIndex];
            float[] matB=activePose.localTMs[activeIndex];
            decomposeMatrix(matA,scaleA,quatA,posA);decomposeMatrix(matB,scaleB,quatB,posB);
            for(int axis=0;axis<3;axis++) {
                scaleR[axis]=scaleA[axis]+(scaleB[axis]-scaleA[axis])*weight;
                posR[axis]=posA[axis]+(posB[axis]-posA[axis])*weight;
            }
            AnimationSampler.slerp(quatA,quatB,weight,quatR);
            AnimationSampler.composeSQT(scaleR,quatR,posR,localTMs[activeIndex]);
            if(parents[activeIndex]<0)System.arraycopy(localTMs[activeIndex],0,worldTMs[activeIndex],0,16);
            else AnimationSampler.mulMat4(localTMs[activeIndex],worldTMs[parents[activeIndex]],worldTMs[activeIndex]);
        }
    }

    /**
     * Re-propagate the bone hierarchy to recompute world TMs from local TMs.
     * <p>
     * Called after external code has modified local TMs (e.g., body-part masking
     * in {@link AnimationMixer}) to ensure the world TMs remain consistent.
     *
     * @param parents   parent index array (-1 for root bones)
     * @param boneCount number of bones to propagate
     */
    public void propagateHierarchy(int[] parents, int boneCount) {
        int count = Math.min(boneCount, this.boneCount);
        for (int boneIdx = 0; boneIdx < count; boneIdx++) {
            if (parents[boneIdx] < 0) {
                System.arraycopy(localTMs[boneIdx], 0, worldTMs[boneIdx], 0, 16);
            } else {
                AnimationSampler.mulMat4(localTMs[boneIdx], worldTMs[parents[boneIdx]], worldTMs[boneIdx]);
            }
        }
    }

    // =========================================================================
    // Matrix SQT decomposition
    // =========================================================================

    /**
     * Decompose a 4x4 DX row-major matrix into Scale, Quaternion, Translation.
     * <p>
     * Extracts:
     * <ul>
     *   <li>Translation from row 3 (indices 12, 13, 14)</li>
     *   <li>Scale as the length of each row of the upper 3x3</li>
     *   <li>Rotation quaternion from the normalized upper 3x3 using Shepperd's method</li>
     * </ul>
     *
     * @param mat   16-float DX row-major matrix
     * @param scale output 3-float scale (sx, sy, sz)
     * @param quat  output 4-float quaternion (qx, qy, qz, qw) XYZW
     * @param pos   output 3-float translation (tx, ty, tz)
     */
    private static void decomposeMatrix(float[] mat, float[] scale, float[] quat, float[] pos) {
        // Translation: row 3
        pos[0] = mat[12];
        pos[1] = mat[13];
        pos[2] = mat[14];

        // Scale: length of each row of the upper 3x3
        float sx = (float) Math.sqrt(mat[0] * mat[0] + mat[1] * mat[1] + mat[2] * mat[2]);
        float sy = (float) Math.sqrt(mat[4] * mat[4] + mat[5] * mat[5] + mat[6] * mat[6]);
        float sz = (float) Math.sqrt(mat[8] * mat[8] + mat[9] * mat[9] + mat[10] * mat[10]);

        // Handle zero scale (degenerate bone)
        if (sx < 1e-6f) sx = 1e-6f;
        if (sy < 1e-6f) sy = 1e-6f;
        if (sz < 1e-6f) sz = 1e-6f;

        scale[0] = sx;
        scale[1] = sy;
        scale[2] = sz;

        // Normalized rotation matrix (upper 3x3 / scale)
        float invSx = 1.0f / sx, invSy = 1.0f / sy, invSz = 1.0f / sz;
        float r00 = mat[0] * invSx, r01 = mat[1] * invSx, r02 = mat[2] * invSx;
        float r10 = mat[4] * invSy, r11 = mat[5] * invSy, r12 = mat[6] * invSy;
        float r20 = mat[8] * invSz, r21 = mat[9] * invSz, r22 = mat[10] * invSz;

        // Quaternion from rotation matrix using Shepperd's method.
        // DX row-vector convention: the rotation matrix rows are the basis vectors.
        float trace = r00 + r11 + r22;
        if (trace > 0.0f) {
            float s = (float) Math.sqrt(trace + 1.0f) * 2.0f; // s = 4*qw
            quat[3] = 0.25f * s;
            quat[0] = (r12 - r21) / s;
            quat[1] = (r20 - r02) / s;
            quat[2] = (r01 - r10) / s;
        } else if (r00 > r11 && r00 > r22) {
            float s = (float) Math.sqrt(1.0f + r00 - r11 - r22) * 2.0f; // s = 4*qx
            quat[3] = (r12 - r21) / s;
            quat[0] = 0.25f * s;
            quat[1] = (r01 + r10) / s;
            quat[2] = (r20 + r02) / s;
        } else if (r11 > r22) {
            float s = (float) Math.sqrt(1.0f + r11 - r00 - r22) * 2.0f; // s = 4*qy
            quat[3] = (r20 - r02) / s;
            quat[0] = (r01 + r10) / s;
            quat[1] = 0.25f * s;
            quat[2] = (r12 + r21) / s;
        } else {
            float s = (float) Math.sqrt(1.0f + r22 - r00 - r11) * 2.0f; // s = 4*qz
            quat[3] = (r01 - r10) / s;
            quat[0] = (r20 + r02) / s;
            quat[1] = (r12 + r21) / s;
            quat[2] = 0.25f * s;
        }

        // Normalize quaternion
        float len = (float) Math.sqrt(quat[0] * quat[0] + quat[1] * quat[1]
                + quat[2] * quat[2] + quat[3] * quat[3]);
        if (len > 1e-6f) {
            float inv = 1.0f / len;
            quat[0] *= inv;
            quat[1] *= inv;
            quat[2] *= inv;
            quat[3] *= inv;
        } else {
            quat[0] = 0;
            quat[1] = 0;
            quat[2] = 0;
            quat[3] = 1;
        }
    }

    // =========================================================================
    // Accessors
    // =========================================================================

    /**
     * Get the final world TM for a bone (.ani-space).
     *
     * @param boneIdx bone index
     * @return 16-float DX row-major world transform
     */
    public float[] getWorldTM(int boneIdx) {
        return worldTMs[boneIdx];
    }

    /**
     * Get the local TM for a bone (corrected animation local transform).
     *
     * @param boneIdx bone index
     * @return 16-float DX row-major local transform
     */
    public float[] getLocalTM(int boneIdx) {
        return localTMs[boneIdx];
    }

    /**
     * Get the number of bones this pose can hold.
     */
    public int getBoneCount() {
        return boneCount;
    }

    public float getSourceFrame() { return sourceFrame; }
}
