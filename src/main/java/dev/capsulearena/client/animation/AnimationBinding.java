package dev.capsulearena.client.animation;

import dev.capsulearena.client.model.BakedArenaModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Current ZOA CNode animation binding. Track names match exact source case.
 * Each node consumes a keyed ANI LocalTM, or its serialized MOD LocalTM when
 * unanimated, then multiplies by its MODEL parent in native node-vector order.
 * Forward parent references retain the preceding update's parent matrix.
 *
 * Native consumers: CModel::AnimateReal 0x100111C0 and CNode::Animate
 * 0x10006E80..0x1000713C. Full quarter-frame observations are recorded in
 * <research>map/<research>native-animation-matrices.json. This proves model-space pose
 * semantics, not world-input, crossfade, OBS or pixel parity.
 */
public final class AnimationBinding {

    private static final Logger LOGGER = LoggerFactory.getLogger(AnimationBinding.class);
    /** C133A0 initializes each live node by copying the serialized WorldTM.
     * LoadAnimation/GenerateOBB do not themselves run AnimateReal. The first
     * explicit scene animation update must not be fabricated before Global.
     * See <research>map/<research>model-load-pose.json; not an original pixel oracle. */
    public static AnimationBinding sourceModelLoadedPose(BakedArenaModel model) {
        return new AnimationBinding(AnimationClip.sourceModelRestOnly(), model);
    }

    // ---- References ----
    private final AnimationClip clip;
    private final BakedArenaModel model;
    private float[] cinematicRenderRoot;
    public void setCinematicRenderRoot(float[] value){cinematicRenderRoot=value==null?null:value.clone();}
    public float[] getCinematicRenderRoot(){return cinematicRenderRoot;}

    // ---- Mapping: .ani bone index → .mod bone index ----
    private final int aniBoneCount;
    private final int[] modIdxForAni;     // [aniIdx] → .mod bone index, or -1
    private final boolean[] boneBound;    // [aniIdx] true if .mod bone found

    // ---- Output buffers (indexed by .mod bone index, for renderer) ----
    private final int modBoneCount;
    private final float[][] correctedWorldTMs;  // [modIdx][16]
    private final float[][] currentLocalTMs;    // CNode current local SQT matrix
    private final BoneTransform[] currentSourceSqts;
    private final float[][] sourceRestWorldTMs;
    private final int[] sourceNodeOrder;

    // ---- Name lookup ----
    private final Map<String, Integer> modIdxByName;
    private final Map<String, Integer> modIdxByExactName;
    private final Map<String, Integer> aniIdxByName;
    /** Live world transforms for helpers/hardpoints that exist only in ANI. */
    private final float[][] aniWorldTMs;

    // =========================================================================
    // Constructor
    // =========================================================================

    /**
     * Build a binding between an animation clip and a baked model.
     * <p>
     * Maps .ani bones to .mod bones by case-insensitive name matching. Bones that
     * exist in the .ani but not the .mod (or vice versa) are simply skipped -- the
     * .ani typically has helper/IK bones that the .mod does not reference, and the
     * .mod may have mesh bones that the .ani does not animate (they keep rest pose).
     *
     * @param clip  the animation clip (from .ani file)
     * @param model the baked model (from .mod file)
     */
    // ---- Precomputed per-bone data for hierarchy propagation ----
    /** True if this .mod bone has a directly matching .ani bone. */
    private final boolean[] modBoneDirectlyAnimated;
    private final int[] aniIdxForMod;
    private final boolean[] sourceStaticNodes;

    /**
     * For each unbound .mod bone, the nearest animated ancestor in the literal
     * parent chain. Used as a compact parent for hierarchy propagation.
     * -1 if no virtual parent (e.g., the bone itself is animated).
     */
    private final int[] virtualParent;

    /**
     * For each unbound .mod bone, the precomputed local TM relative to its
     * virtual parent: {@code child.restWorldTM * inverse(parent.restWorldTM)}.
     * original matrices use DirectX row vectors, so this order is not interchangeable.
     * Null if no virtual parent needed.
     */
    private final float[][] virtualLocalTM;

    public AnimationBinding(AnimationClip clip, BakedArenaModel model) {
        this.clip = clip;
        this.model = model;

        List<BakedArenaModel.BakedBone> allModBones = model.getAllBones();
        this.modBoneCount = allModBones.size();
        this.aniBoneCount = clip.getBoneCount();

        // Build .mod bone lookup by lowercase name for case-insensitive matching.
        // This single map serves both the constructor's binding and the runtime
        // getCorrectedWorldTM(String) lookups.
        this.modIdxByName = new HashMap<>();
        this.modIdxByExactName = new HashMap<>();
        for (int modIdx = 0; modIdx < modBoneCount; modIdx++) {
            BakedArenaModel.BakedBone modBone = allModBones.get(modIdx);
            String lowerName = modBone.name.toLowerCase(Locale.ROOT);
            modIdxByName.put(lowerName, modIdx);
            modIdxByExactName.putIfAbsent(modBone.name, modIdx);
        }

        // Map each .ani bone to a .mod bone by name.
        // modIdxForAni[aniIdx] = the .mod bone index, or -1 if no match.
        this.modIdxForAni = new int[aniBoneCount];
        this.boneBound = new boolean[aniBoneCount];
        this.modBoneDirectlyAnimated = new boolean[modBoneCount];
        this.aniIdxForMod = new int[modBoneCount];
        this.sourceStaticNodes = new boolean[modBoneCount];
        java.util.Arrays.fill(aniIdxForMod, -1);
        int boundCount = 0;

        String[] aniBoneNames = clip.getBoneNames();
        this.aniIdxByName = new HashMap<>();
        this.aniWorldTMs = new float[aniBoneCount][16];
        for (int aniIdx = 0; aniIdx < aniBoneCount; aniIdx++) {
            String aniNameLower = aniBoneNames[aniIdx].toLowerCase(Locale.ROOT);
            aniIdxByName.put(aniNameLower, aniIdx);
            System.arraycopy(clip.getRestWorldTM(aniIdx), 0,
                    aniWorldTMs[aniIdx], 0, 16);
            // Native LinkAnimation is exact-case: 0223 model d3 must not take
            // the unrelated ANI D3 track (verified by native frame matrices).
            Integer matchedModIdx = modIdxByExactName.get(aniBoneNames[aniIdx]);
            modIdxForAni[aniIdx] = (matchedModIdx != null) ? matchedModIdx : -1;
            if (matchedModIdx != null) {
                boneBound[aniIdx] = true;
                modBoneDirectlyAnimated[matchedModIdx] = true;
                aniIdxForMod[matchedModIdx] = aniIdx;
                boundCount++;
            }
        }

        // Output buffer: one 4x4 world TM per .mod bone, written by applyToModel()
        this.correctedWorldTMs = new float[modBoneCount][16];
        this.currentLocalTMs = new float[modBoneCount][16];
        this.currentSourceSqts = new BoneTransform[modBoneCount];
        this.sourceRestWorldTMs = new float[modBoneCount][16];
        this.sourceNodeOrder = sourceNodeOrder(allModBones);
        for (int index : sourceNodeOrder) {
            var bone = allModBones.get(index);
            if (bone.parentIdx < 0) {
                System.arraycopy(bone.restLocalTM, 0, sourceRestWorldTMs[index], 0, 16);
            } else {
                AnimationSampler.mulMat4(bone.restLocalTM, sourceRestWorldTMs[bone.parentIdx], sourceRestWorldTMs[index]);
            }
            System.arraycopy(bone.restWorldTM, 0, correctedWorldTMs[index], 0, 16);
            System.arraycopy(bone.restLocalTM, 0, currentLocalTMs[index], 0, 16);
            currentSourceSqts[index] = new BoneTransform(
                    bone.restScale, bone.restQuaternion, bone.restPosition);
        }

        // Resolve the nearest animated ancestor through the literal MOD parent
        // chain. Root helpers remain roots; spatial proximity is not ownership.
        this.virtualParent = new int[modBoneCount];
        this.virtualLocalTM = new float[modBoneCount][];
        java.util.Arrays.fill(virtualParent, -1);

        for (int modIdx = 0; modIdx < modBoneCount; modIdx++) {
            if (modBoneDirectlyAnimated[modIdx]) continue;

            // Prefer the literal model hierarchy when it reaches an animated node.
            int bestIdx = -1;
            float[] localChain = allModBones.get(modIdx).restLocalTM.clone();
            int sourceParent = allModBones.get(modIdx).parentIdx;
            java.util.HashSet<Integer> visitedParents = new java.util.HashSet<>();
            while (sourceParent >= 0 && sourceParent < modBoneCount
                    && visitedParents.add(sourceParent)) {
                if (modBoneDirectlyAnimated[sourceParent]) {
                    bestIdx = sourceParent;
                    break;
                }
                localChain = mat4Multiply(localChain, allModBones.get(sourceParent).restLocalTM);
                sourceParent = allModBones.get(sourceParent).parentIdx;
            }
            sourceStaticNodes[modIdx] = bestIdx < 0 && sourceParent == -1;

            if (bestIdx >= 0) {
                virtualParent[modIdx] = bestIdx;
                BakedArenaModel.BakedBone bone = allModBones.get(modIdx);
                BakedArenaModel.BakedBone parentBone = allModBones.get(bestIdx);
                virtualLocalTM[modIdx] = localChain;

                LOGGER.debug("  unbound bone[{}] '{}' -> virtualParent[{}] '{}'",
                        modIdx, bone.name, bestIdx, parentBone.name);
            }
        }

        LOGGER.debug("AnimationBinding: {} of {} ani bones bound (clip='{}', model={} bones)",
                boundCount, aniBoneCount, clip.getFilename(), modBoneCount);
    }

    // =========================================================================
    // Per-frame transform computation
    // =========================================================================

    /**
     * Apply the current source local pose using native CNode rules.
     * Exact-case ANI tracks replace node LocalTM; unanimated nodes retain their
     * literal model LocalTM. Nodes then consume model-parent world matrices in
     * serialized order, including preceding-update state for forward references.
     */
    public void applyToModel(SkeletonPose aniPose) {
        applyToModelInternal(aniPose, null, 1.0f);
    }

    private void applyToModelInternal(SkeletonPose aniPose,
                                      float[][] transitionSnapshot,
                                      float transitionWeight) {
        applyToModelInternal(aniPose,transitionSnapshot,transitionWeight,null,null,null,null,1);
    }
    private final BoneTransform scratchSqt = new BoneTransform();

    private void applyToModelInternal(SkeletonPose aniPose,float[][] transitionSnapshot,float transitionWeight,
            AnimationClip secondaryClip,SkeletonPose secondaryPose,SourceModelAnimationPartition.Mask partition,
            float[][] secondarySnapshot,float secondaryWeight) {
        // Current CNode::Animate 0x10006E80 samples an ANI local matrix or uses
        // the model's serialized LocalTM, then multiplies by the MODEL parent
        // at 0x10007113. ANI-inferred world ancestry is not this consumer.
        List<BakedArenaModel.BakedBone> allModBones = model.getAllBones();
        for (int aniIdx = 0; aniIdx < aniBoneCount; aniIdx++) {
            float[] aniWorldTM = aniPose.getWorldTM(aniIdx);
            System.arraycopy(aniWorldTM, 0, aniWorldTMs[aniIdx], 0, 16);
        }
        // Native AnimateReal visits the serialized node vector in order.
        // A forward parent reference therefore reads that parent's preceding
        // update, initially its serialized WorldTM (units 11126/11127 model: "mega cannon" -> BZ).
        for (int modIdx = 0; modIdx < modBoneCount; modIdx++) {
            var bone = allModBones.get(modIdx);
            boolean secondary=secondaryClip!=null&&partition!=null&&partition.enabled()&&!partition.primary(modIdx);
            AnimationClip nodeClip=secondary?secondaryClip:clip;
            SkeletonPose nodePose=secondary?secondaryPose:aniPose;
            int aniIdx=secondary?nodeClip.getSourceBoneIndexExact(bone.name):aniIdxForMod[modIdx];
            float[][] nodeSnapshot=secondary?secondarySnapshot:transitionSnapshot;
            float nodeWeight=secondary?secondaryWeight:transitionWeight;
            float[] target = aniIdx >= 0 ? nodePose.getLocalTM(aniIdx) : bone.restLocalTM;
            float[] local = currentLocalTMs[modIdx];
            if (nodeSnapshot != null && nodeSnapshot.length == modBoneCount
                    && nodeWeight < 1.0f) {
                BoneTransform targetSqt;
                if (aniIdx >= 0) {
                    BoneTransform preSampled = nodePose.getSampledSQTIfMatching(nodeClip, aniIdx);
                    if (preSampled != null) {
                        targetSqt = preSampled;
                    } else {
                        nodeClip.sampleSQTInto(aniIdx, nodePose.getSourceFrame(), scratchSqt);
                        targetSqt = scratchSqt;
                    }
                } else {
                    scratchSqt.setFromSQT(bone.restScale, bone.restQuaternion, bone.restPosition);
                    targetSqt = scratchSqt;
                }
                SourceAnimationTransition.blendSourceSqt(
                        nodeSnapshot[modIdx], targetSqt, nodeWeight,
                        local, currentSourceSqts[modIdx]);
            } else {
                System.arraycopy(target, 0, local, 0, 16);
                if (aniIdx < 0) {
                    currentSourceSqts[modIdx].setFromSQT(
                            bone.restScale, bone.restQuaternion, bone.restPosition);
                } else if (nodeClip.hasSourceRotationKeys(aniIdx)) {
                    BoneTransform preSampled = nodePose.getSampledSQTIfMatching(nodeClip, aniIdx);
                    if (preSampled != null) {
                        copySqt(preSampled, currentSourceSqts[modIdx]);
                    } else {
                        nodeClip.sampleSQTInto(aniIdx, nodePose.getSourceFrame(), currentSourceSqts[modIdx]);
                    }
                }
            }
            if (bone.parentIdx >= 0) {
                AnimationSampler.mulMat4(local, correctedWorldTMs[bone.parentIdx], correctedWorldTMs[modIdx]);
            } else {
                System.arraycopy(local, 0, correctedWorldTMs[modIdx], 0, 16);
            }
        }
    }

    // =========================================================================
    // 4x4 matrix math (DX row-major layout)
    // =========================================================================

    /** Supply instance-owned history when an immutable binding map is shared. */
    public void applyToModel(SkeletonPose pose, float[][] previousWorldPose) {
        for (int i = 0; i < modBoneCount; i++) {
            float[] previous = previousWorldPose != null && previousWorldPose.length == modBoneCount
                    ? previousWorldPose[i] : model.getAllBones().get(i).restWorldTM;
            System.arraycopy(previous, 0, correctedWorldTMs[i], 0, 16);
        }
        applyToModel(pose);
    }

    /** Apply native CNode SQT-snapshot-to-active transition before model-parent propagation. */
    public void applyTransitionToModel(SkeletonPose pose, float[][] previousWorldPose,
                                       float[][] localSnapshot, float weight) {
        for (int i = 0; i < modBoneCount; i++) {
            float[] previous = previousWorldPose != null && previousWorldPose.length == modBoneCount
                    ? previousWorldPose[i] : model.getAllBones().get(i).restWorldTM;
            System.arraycopy(previous, 0, correctedWorldTMs[i], 0, 16);
        }
        applyToModelInternal(pose, localSnapshot, weight);
    }
    /** BECD30 chooses the raw slot per literal MOD index. Each clip has its own
     * name->ANI mapping and clock; never copy another clip's same-number bone. */
    public void applyPartitionToModel(SkeletonPose primary,AnimationClip secondaryClip,SkeletonPose secondary,
            SourceModelAnimationPartition.Mask partition,float[][] previousWorld,
            float[][] primarySnapshot,float primaryWeight,float[][] secondarySnapshot,float secondaryWeight){
        if(secondaryClip==null||secondary==null||partition==null||!partition.enabled())throw new IllegalArgumentException("missing enabled dual-source pose inputs");
        for(int i=0;i<modBoneCount;i++){
            float[] before=previousWorld!=null&&previousWorld.length==modBoneCount?previousWorld[i]:model.getAllBones().get(i).restWorldTM;
            System.arraycopy(before,0,correctedWorldTMs[i],0,16);
        }
        applyToModelInternal(primary,primarySnapshot,primaryWeight,secondaryClip,secondary,partition,secondarySnapshot,secondaryWeight);
    }

    public float[][] copyCurrentWorldPose() {
        float[][] result = new float[modBoneCount][];
        for (int i = 0; i < modBoneCount; i++) result[i] = correctedWorldTMs[i].clone();
        return result;
    }

    /** Restore this live model's already-owned cached node world, without ANI
     * evaluation or LocalTM hierarchy reconstruction. Not a history sampler. */
    public void restoreCurrentWorldPose(float[][] value) {
        if(value==null||value.length!=modBoneCount)throw new IllegalArgumentException("complete cached model world required");
        for(var row:value)if(row==null||row.length!=16)throw new IllegalArgumentException("complete cached node world required");
        for(int i=0;i<modBoneCount;i++)System.arraycopy(value[i],0,correctedWorldTMs[i],0,16);
    }

    public float[][] copyCurrentLocalPose() {
        float[][] result = new float[modBoneCount][];
        for (int i = 0; i < modBoneCount; i++) result[i] = currentLocalTMs[i].clone();
        return result;
    }

    public float[][] copyCurrentSourceSqtPose() {
        float[][] result = new float[modBoneCount][10];
        for (int i = 0; i < modBoneCount; i++) {
            BoneTransform value=currentSourceSqts[i];
            result[i]=new float[]{value.sx,value.sy,value.sz,value.qx,value.qy,
                    value.qz,value.qw,value.tx,value.ty,value.tz};
        }
        return result;
    }

    /** CNode current SQT is model-instance state, even when a keyed consumer
     * leaves it untouched. A new clip binding must not reload that state. */
    public void restoreCurrentSourceSqtPose(float[][] source) {
        if (source == null) return; // genuinely new CModel: constructor baseline
        if (source.length != modBoneCount) throw new IllegalArgumentException("model SQT count changed");
        for (float[] node : source) if (node == null || node.length != 10)
            throw new IllegalArgumentException("complete current CNode SQT required");
        for (int i=0;i<modBoneCount;i++) {
            float[] n=source[i]; BoneTransform t=currentSourceSqts[i];
            t.sx=n[0];t.sy=n[1];t.sz=n[2];t.qx=n[3];t.qy=n[4];t.qz=n[5];t.qw=n[6];
            t.tx=n[7];t.ty=n[8];t.tz=n[9];
        }
    }

    private static void copySqt(BoneTransform source,BoneTransform target){
        target.sx=source.sx;target.sy=source.sy;target.sz=source.sz;
        target.qx=source.qx;target.qy=source.qy;target.qz=source.qz;target.qw=source.qw;
        target.tx=source.tx;target.ty=source.ty;target.tz=source.tz;
    }

    private static int[] sourceNodeOrder(List<BakedArenaModel.BakedBone> bones) {
        var result = new java.util.ArrayList<Integer>();
        byte[] visited = new byte[bones.size()];
        for (int i = 0; i < bones.size(); i++) visitSourceNode(i, bones, visited, result);
        return result.stream().mapToInt(Integer::intValue).toArray();
    }

    private static void visitSourceNode(int node, List<BakedArenaModel.BakedBone> bones,
                                        byte[] visited, java.util.List<Integer> result) {
        if (visited[node] == 2) return;
        if (visited[node] == 1) throw new IllegalArgumentException("cyclic source model hierarchy");
        visited[node] = 1;
        int parent = bones.get(node).parentIdx;
        if (parent >= bones.size()) throw new IllegalArgumentException("missing source model parent");
        if (parent >= 0) visitSourceNode(parent, bones, visited, result);
        visited[node] = 2;
        result.add(node);
    }

    /**
     * Multiply two 4x4 matrices in DX row-major layout: result = A * B.
     * <p>
     * Row-major layout: M[row][col] stored as {@code m[row * 4 + col]}.
     * Element (i,j) of the result = dot(row i of A, column j of B).
     */
    private static float[] mat4Multiply(float[] a, float[] b) {
        float[] r = new float[16];
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                r[i * 4 + j] = a[i * 4]     * b[j]
                              + a[i * 4 + 1] * b[4 + j]
                              + a[i * 4 + 2] * b[8 + j]
                              + a[i * 4 + 3] * b[12 + j];
            }
        }
        return r;
    }

    private static boolean allFinite(float[] values) {
        for (float value : values) if (!Float.isFinite(value)) return false;
        return true;
    }

    private static float[] verifiedInverseForAttachment(
            float[] childRest, float[] parentRest) {
        float[] inverse = AnimationSampler.invertMat4(parentRest);
        if (inverse == null || !allFinite(inverse)) return null;
        float[] local = mat4Multiply(childRest, inverse);
        if (!allFinite(local)) return null;
        float[] restored = mat4Multiply(local, parentRest);
        return AnimationSampler.matMaxError(restored, childRest) < 0.001f
                ? inverse : null;
    }

    // =========================================================================
    // Accessors
    // =========================================================================

    /**
     * Get the world TM for a bone by name (case-insensitive).
     *
     * @param boneName bone name
     * @return 16-float DX row-major world transform, or null if not found
     */
    public float[] getCorrectedWorldTM(String boneName) {
        Integer exactModIdx = modIdxByExactName.get(boneName);
        if (exactModIdx != null) return correctedWorldTMs[exactModIdx];
        String normalized = boneName.toLowerCase(Locale.ROOT);
        Integer modIdx = modIdxByName.get(normalized);
        if (modIdx != null) return correctedWorldTMs[modIdx];
        Integer aniIdx = aniIdxByName.get(normalized);
        return aniIdx != null ? aniWorldTMs[aniIdx] : null;
    }

    /** Literal CModel::GetNode result: model nodes only, exact case/whitespace. */
    public float[] getSourceNodeWorldTMExact(String nodeName) {
        Integer modIdx = modIdxByExactName.get(nodeName);
        return modIdx != null ? correctedWorldTMs[modIdx] : null;
    }

    /**
     * Get the world TM for a bone by .mod bone index.
     *
     * @param modBoneIdx bone index in the model's allBones list
     * @return 16-float DX row-major world transform, or null if out of range
     */
    public float[] getCorrectedWorldTM(int modBoneIdx) {
        if (modBoneIdx < 0 || modBoneIdx >= modBoneCount) return null;
        return correctedWorldTMs[modBoneIdx];
    }

    /**
     * Check if a bone (by name, case-insensitive) was successfully bound.
     */
    public boolean isBoneBound(String boneName) {
        Integer modIdx = modIdxByName.get(boneName.toLowerCase(Locale.ROOT));
        if (modIdx == null) return false;
        for (int aniIdx = 0; aniIdx < aniBoneCount; aniIdx++) {
            if (modIdxForAni[aniIdx] == modIdx && boneBound[aniIdx]) return true;
        }
        return false;
    }

    /**
     * Check if a bone (by .mod bone index) was successfully bound.
     */
    public boolean isBoneBound(int modBoneIdx) {
        if (modBoneIdx < 0 || modBoneIdx >= modBoneCount) return false;
        for (int aniIdx = 0; aniIdx < aniBoneCount; aniIdx++) {
            if (modIdxForAni[aniIdx] == modBoneIdx && boneBound[aniIdx]) return true;
        }
        return false;
    }

    /** Get the animation clip. */
    public AnimationClip getClip() {
        return clip;
    }

    /** Get the model. */
    public BakedArenaModel getModel() {
        return model;
    }

    /** Number of .mod bones in this binding. */
    public int getBoneCount() {
        return modBoneCount;
    }

    /** Number of source model nodes carried by an authenticated animated ancestor. */
    public int getVirtualAttachmentCount() {
        int count = 0;
        for (int parent : virtualParent) if (parent >= 0) count++;
        return count;
    }

    /** Visible mesh nodes that are neither directly animated nor attached to one. */
    public int getUnresolvedMeshBoneCount() {
        int unresolved = 0;
        List<BakedArenaModel.BakedBone> all = model.getAllBones();
        for (int index = 0; index < modBoneCount; index++) {
            if (all.get(index).meshGroups != null
                    && !modBoneDirectlyAnimated[index]
                    && virtualParent[index] < 0 && !sourceStaticNodes[index]) {
                unresolved++;
            }
        }
        return unresolved;
    }

    /**
     * Visible mesh nodes that remain at their serialized source pose because
     * neither the ANI nor an animated ancestor owns them.  This is distinct
     * from an unresolved node: native data can legitimately contain static
     * geometry, but a non-empty count is a review signal for detached parts.
     */
    public int getSourceStaticMeshBoneCount() {
        int staticCount = 0;
        List<BakedArenaModel.BakedBone> all = model.getAllBones();
        for (int index = 0; index < modBoneCount; index++) {
            if (all.get(index).meshGroups != null
                    && sourceStaticNodes[index]
                    && !modBoneDirectlyAnimated[index]) {
                staticCount++;
            }
        }
        return staticCount;
    }

    /** Names of visible mesh nodes held at serialized pose for diagnostics. */
    public List<String> getSourceStaticMeshBoneNames() {
        List<String> names = new java.util.ArrayList<>();
        List<BakedArenaModel.BakedBone> all = model.getAllBones();
        for (int index = 0; index < modBoneCount; index++) {
            if (all.get(index).meshGroups != null
                    && sourceStaticNodes[index]
                    && !modBoneDirectlyAnimated[index]) {
                names.add(all.get(index).name);
            }
        }
        return List.copyOf(names);
    }

    /**
     * Row-vector reconstruction error at the source model rest pose. This is a
     * hard assembly invariant: local * parentWorld must reproduce childWorld.
     */
    public float getMaximumVirtualRestPoseError() {
        float maximum = 0.0f;
        List<BakedArenaModel.BakedBone> all = model.getAllBones();
        for (int index = 0; index < modBoneCount; index++) {
            int parent = virtualParent[index];
            if (parent < 0 || virtualLocalTM[index] == null) continue;
            float[] restored = mat4Multiply(
                    virtualLocalTM[index], sourceRestWorldTMs[parent]);
            maximum = Math.max(maximum, AnimationSampler.matMaxError(
                    restored, sourceRestWorldTMs[index]));
        }
        return maximum;
    }

    /** Stored WorldTM may disagree with the LocalTM chain the native animator consumes. */
    public float getMaximumSerializedRestMismatch() {
        float maximum = 0;
        for (int i = 0; i < modBoneCount; i++) {
            maximum = Math.max(maximum, AnimationSampler.matMaxError(
                    sourceRestWorldTMs[i], model.getAllBones().get(i).restWorldTM));
        }
        return maximum;
    }

    /** True when every model-space transform produced for the current pose is finite. */
    public boolean isCurrentPoseFinite() {
        for (float[] matrix : correctedWorldTMs) {
            for (float value : matrix) if (!Float.isFinite(value)) return false;
        }
        return true;
    }

    /** True when every transform that can move rendered source faces is finite. */
    public boolean isCurrentRenderedPoseFinite() {
        List<BakedArenaModel.BakedBone> all = model.getAllBones();
        for (int index = 0; index < correctedWorldTMs.length; index++) {
            if (all.get(index).meshGroups != null
                    && !allFinite(correctedWorldTMs[index])) return false;
        }
        return true;
    }

    /** First model node with a non-finite current matrix, or an empty string. */
    public String getFirstNonFiniteBoneName() {
        List<BakedArenaModel.BakedBone> all = model.getAllBones();
        for (int index = 0; index < correctedWorldTMs.length; index++) {
            if (!allFinite(correctedWorldTMs[index])) return all.get(index).name;
        }
        return "";
    }

    /** First rendered mesh node with a non-finite current matrix, or empty. */
    public String getFirstNonFiniteMeshBoneName() {
        List<BakedArenaModel.BakedBone> all = model.getAllBones();
        for (int index = 0; index < correctedWorldTMs.length; index++) {
            if (all.get(index).meshGroups != null
                    && !allFinite(correctedWorldTMs[index])) {
                return all.get(index).name;
            }
        }
        return "";
    }

    /** Direct ANI, virtual attachment parent, or unresolved for diagnostics. */
    public String getBoneBindingStatus(String boneName) {
        Integer index = modIdxByName.get(boneName.toLowerCase(Locale.ROOT));
        if (index == null) return "missing";
        if (modBoneDirectlyAnimated[index]) return "direct-ani";
        if (sourceStaticNodes[index]) return "source-static";
        int parent = virtualParent[index];
        return parent >= 0
                ? "virtual:" + model.getAllBones().get(parent).name
                : "unresolved";
    }

    /**
     * Symmetric ratio between current and rest attachment radii. Values near one
     * mean rigid parts stay connected; a large value is a scattered-part signal.
     */
    public float getMaximumVirtualAttachmentRadiusRatio() {
        float maximum = 1.0f;
        List<BakedArenaModel.BakedBone> all = model.getAllBones();
        for (int index = 0; index < modBoneCount; index++) {
            int parent = virtualParent[index];
            if (parent < 0) continue;
            float rest = translationDistance(
                    all.get(index).restWorldTM, all.get(parent).restWorldTM);
            float current = translationDistance(
                    correctedWorldTMs[index], correctedWorldTMs[parent]);
            if (rest <= 0.0001f || current <= 0.0001f) continue;
            float ratio = current / rest;
            maximum = Math.max(maximum, Math.max(ratio, 1.0f / ratio));
        }
        return maximum;
    }

    /**
     * Current animated mesh AABB versus source model rest AABB. Combines a
     * symmetric diagonal-size ratio with normalized center displacement so a
     * single detached body part cannot hide behind a large vehicle chassis.
     */
    public float getCurrentToRestMeshBoundsRatio() {
        Bounds rest = meshBounds(false);
        Bounds current = meshBounds(true);
        if (!rest.finite() || !current.finite()) return Float.POSITIVE_INFINITY;
        float restDiagonal = rest.diagonal();
        float currentDiagonal = current.diagonal();
        if (restDiagonal <= 0.0001f || currentDiagonal <= 0.0001f) return 1.0f;
        float sizeRatio = Math.max(
                currentDiagonal / restDiagonal, restDiagonal / currentDiagonal);
        float centerShift = translationDistance(
                rest.centerMatrix(), current.centerMatrix()) / restDiagonal;
        return Math.max(sizeRatio, 1.0f + centerShift);
    }

    /**
     * Axis-scale spread after allowing a global uniform scale. A uniformly
     * authored idle scale is not a detached-part error; one axis exploding
     * relative to the others is.
     */
    public float getCurrentToRestMeshShapeDistortion() {
        Bounds rest = meshBounds(false);
        Bounds current = meshBounds(true);
        if (!rest.finite() || !current.finite()) return Float.POSITIVE_INFINITY;
        float[] restExtent = rest.extents();
        float[] currentExtent = current.extents();
        float minimum = Float.POSITIVE_INFINITY;
        float maximum = 0.0f;
        for (int axis = 0; axis < 3; axis++) {
            if (restExtent[axis] <= 0.0001f || currentExtent[axis] <= 0.0001f) continue;
            float ratio = currentExtent[axis] / restExtent[axis];
            minimum = Math.min(minimum, ratio);
            maximum = Math.max(maximum, ratio);
        }
        return minimum == Float.POSITIVE_INFINITY || minimum <= 0.0f
                ? 1.0f : maximum / minimum;
    }

    /** Exact first source/render value that makes mesh-bounds telemetry non-finite. */
    public String getCurrentMeshBoundsFailure() {
        List<BakedArenaModel.BakedBone> all = model.getAllBones();
        for (int index = 0; index < all.size(); index++) {
            BakedArenaModel.BakedBone bone = all.get(index);
            if (bone.meshGroups == null) continue;
            if (!allFinite(bone.restWorldTM)) return "rest-matrix:" + bone.name;
            if (!allFinite(correctedWorldTMs[index])) return "current-matrix:" + bone.name
                    + ":" + getBoneBindingStatus(bone.name);
            for (BakedArenaModel.BakedMeshGroup group : bone.meshGroups) {
                for (short rawIndex : group.indices) {
                    int offset = Short.toUnsignedInt(rawIndex) * 3;
                    float x = group.positions[offset];
                    float y = group.positions[offset + 1];
                    float z = group.positions[offset + 2];
                    if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) {
                        return "source-position:" + bone.name + ":vertex="
                                + Short.toUnsignedInt(rawIndex);
                    }
                    if (!transformedPositionFinite(x, y, z, bone.restWorldTM)) {
                        return "rest-world-position:" + bone.name;
                    }
                    if (!transformedPositionFinite(x, y, z, correctedWorldTMs[index])) {
                        return "current-world-position:" + bone.name + ":"
                                + getBoneBindingStatus(bone.name);
                    }
                }
            }
        }
        return "unknown";
    }

    private static boolean transformedPositionFinite(
            float x, float y, float z, float[] matrix) {
        float worldX = x * matrix[0] + y * matrix[4]
                + z * matrix[8] + matrix[12];
        float worldY = x * matrix[1] + y * matrix[5]
                + z * matrix[9] + matrix[13];
        float worldZ = x * matrix[2] + y * matrix[6]
                + z * matrix[10] + matrix[14];
        return Float.isFinite(worldX) && Float.isFinite(worldY)
                && Float.isFinite(worldZ);
    }

    private Bounds meshBounds(boolean currentPose) {
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        float maxZ = Float.NEGATIVE_INFINITY;
        List<BakedArenaModel.BakedBone> all = model.getAllBones();
        for (int index = 0; index < all.size(); index++) {
            BakedArenaModel.BakedBone bone = all.get(index);
            if (bone.meshGroups == null) continue;
            float[] matrix = currentPose ? correctedWorldTMs[index] : bone.restWorldTM;
            if (!allFinite(matrix)) return Bounds.NON_FINITE;
            for (BakedArenaModel.BakedMeshGroup group : bone.meshGroups) {
                // Material groups compact the full min..max vertex span; holes in
                // that span are not rendered and some source models leave sentinel
                // floats there. Measure only vertices referenced by source faces.
                for (short rawIndex : group.indices) {
                    int offset = Short.toUnsignedInt(rawIndex) * 3;
                    float x = group.positions[offset];
                    float y = group.positions[offset + 1];
                    float z = group.positions[offset + 2];
                    float worldX = x * matrix[0] + y * matrix[4]
                            + z * matrix[8] + matrix[12];
                    float worldY = x * matrix[1] + y * matrix[5]
                            + z * matrix[9] + matrix[13];
                    float worldZ = x * matrix[2] + y * matrix[6]
                            + z * matrix[10] + matrix[14];
                    if (!Float.isFinite(worldX) || !Float.isFinite(worldY)
                            || !Float.isFinite(worldZ)) return Bounds.NON_FINITE;
                    minX = Math.min(minX, worldX);
                    minY = Math.min(minY, worldY);
                    minZ = Math.min(minZ, worldZ);
                    maxX = Math.max(maxX, worldX);
                    maxY = Math.max(maxY, worldY);
                    maxZ = Math.max(maxZ, worldZ);
                }
            }
        }
        return new Bounds(minX, minY, minZ, maxX, maxY, maxZ);
    }

    private record Bounds(float minX, float minY, float minZ,
                          float maxX, float maxY, float maxZ) {
        private static final Bounds NON_FINITE = new Bounds(
                Float.NaN, Float.NaN, Float.NaN,
                Float.NaN, Float.NaN, Float.NaN);

        boolean finite() {
            return Float.isFinite(minX) && Float.isFinite(minY)
                    && Float.isFinite(minZ) && Float.isFinite(maxX)
                    && Float.isFinite(maxY) && Float.isFinite(maxZ);
        }

        float diagonal() {
            float x = maxX - minX;
            float y = maxY - minY;
            float z = maxZ - minZ;
            return (float) Math.sqrt(x * x + y * y + z * z);
        }


        float[] extents() {
            return new float[]{maxX - minX, maxY - minY, maxZ - minZ};
        }

        float[] centerMatrix() {
            float[] result = AnimationSampler.identityCopy();
            result[12] = (minX + maxX) * 0.5f;
            result[13] = (minY + maxY) * 0.5f;
            result[14] = (minZ + maxZ) * 0.5f;
            return result;
        }
    }

    private static float translationDistance(float[] a, float[] b) {
        float x = a[12] - b[12];
        float y = a[13] - b[13];
        float z = a[14] - b[14];
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}
