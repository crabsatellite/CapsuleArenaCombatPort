package dev.capsulearena.client.model;

import dev.capsulearena.format.ZoaBone;
import dev.capsulearena.format.ZoaMaterial;
import dev.capsulearena.format.ZoaMesh;
import dev.capsulearena.format.ZoaModFile;
import dev.capsulearena.format.ZoaVertex;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.data.UnitDefinition;
import dev.capsulearena.vfx.SourceParticleVisibilityAdapter;
import dev.capsulearena.vfx.SourceWeaponVisibility;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pre-processed render-ready model baked from a parsed {@link ZoaModFile}.
 * <p>
 * <h3>.mod file format overview</h3>
 * A .mod file contains:
 * <ul>
 *   <li><b>Bone hierarchy</b>: a tree of bones, each with a name, parent index,
 *       rest-pose WorldTM (bone-to-model transform), and OffsetTM (inverse bind pose)</li>
 *   <li><b>Meshes</b>: each bone may carry a mesh with vertex data and one or more
 *       material groups. Vertices are stored in <b>bone-local space</b> (pre-multiplied
 *       by the inverse of the bone's WorldTM at export time)</li>
 *   <li><b>Materials</b>: diffuse color, emissive color, and texture path. The texture
 *       path references a .txr file by numeric ID (e.g. "txrs\\NNNN.txr")</li>
 * </ul>
 * <p>
 * <h3>Bone-local vertex storage</h3>
 * Vertices are stored in bone-local space (not model space). The renderer applies the
 * bone's WorldTM at render time via DX row-vector multiplication (v' = v * WorldTM).
 * During animation, the WorldTM is replaced with the animated world TM from the .ani
 * file, which is what makes the mesh move with the skeleton.
 * <p>
 * <h3>Winding and UV conventions</h3>
 * Triangle winding is pre-reversed at bake time (DX CW to GL CCW) by swapping indices
 * 1 and 2. This compensates for the Z-negate coordinate conversion done at render time.
 * UV coordinates are passed through unchanged since DX and MC both use V=0 at top.
 */
public class BakedArenaModel {

    // =========================================================================
    // Inner classes
    // =========================================================================

    /**
     * A mesh material group with vertex data in <b>bone-local space</b>.
     * Triangle winding is pre-reversed; UVs are unchanged.
     */
    public static final class BakedMeshGroup {
        /** Vertex positions in bone-local space, 3 floats per vertex (x, y, z). */
        public final float[] positions;
        /** Vertex normals in bone-local space, 3 floats per vertex (nx, ny, nz). */
        public final float[] normals;
        /** Texture UVs, 2 floats per vertex (u, v). */
        public final float[] uvs;
        /** Face indices, 3 unsigned short values per triangle. Winding already reversed. */
        public final short[] indices;
        /** Number of triangles in this group. */
        public final int faceCount;
        /** Packed ARGB color from the material's diffuse or emissive color. */
        public final int color;
        /** Raw source diffuse alpha; queue classification is not a rounded-byte test. */
        public final float sourceDiffuseAlpha;
        /** Literal CNode material slot; never infer it from texture or group order. */
        public final int materialIndex;
        /** True if this group uses emissive rendering (e.g., eye glow). */
        public final boolean emissive;
        /** Texture ID extracted from material path (e.g. "0487"), or null if no texture. */
        public final @Nullable String textureId;
        private transient @Nullable net.minecraft.resources.ResourceLocation cachedGroupTexture;
        private transient int cachedGroupTextureEpoch = -1;

        public @Nullable net.minecraft.resources.ResourceLocation resolveExistingGroupTexture() {
            if (textureId == null) return null;
            int epoch = dev.capsulearena.client.ArenaTextureManager.sourceTextureCacheEpoch();
            if (cachedGroupTextureEpoch == epoch) return cachedGroupTexture;
            var named = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                    dev.capsulearena.content.ContentIdentity.namespace(),
                    ("textures/" + dev.capsulearena.content.ContentIdentity.root() + "/") + textureId + ".png");
            net.minecraft.resources.ResourceLocation resolved =
                    dev.capsulearena.client.ArenaTextureManager.sourceTextureFileExists(named) ? named : null;
            cachedGroupTexture = resolved;
            cachedGroupTextureEpoch = epoch;
            return resolved;
        }

        public BakedMeshGroup(float[] positions, float[] normals, float[] uvs,
                              short[] indices, int faceCount, int color, boolean emissive,
                              @Nullable String textureId) {
            this(positions,normals,uvs,indices,faceCount,color,emissive,textureId,((color>>>24)&255)/255f);
        }

        public BakedMeshGroup(float[] positions,float[] normals,float[] uvs,short[] indices,
                              int faceCount,int color,boolean emissive,@Nullable String textureId,float sourceDiffuseAlpha) {
            this(positions,normals,uvs,indices,faceCount,color,emissive,textureId,sourceDiffuseAlpha,-1);
        }

        public BakedMeshGroup(float[] positions,float[] normals,float[] uvs,short[] indices,
                              int faceCount,int color,boolean emissive,@Nullable String textureId,
                              float sourceDiffuseAlpha,int materialIndex) {
            this.positions = positions;
            this.normals = normals;
            this.uvs = uvs;
            this.indices = indices;
            this.faceCount = faceCount;
            this.color = color;
            this.sourceDiffuseAlpha=sourceDiffuseAlpha;
            this.materialIndex=materialIndex;
            this.emissive = emissive;
            this.textureId = textureId;
        }
    }

    /**
     * A node in the baked bone hierarchy. May optionally carry mesh groups
     * for rendering.
     */
    public static final class BakedBone {
        /** Bone name from the original model file. */
        public final String name;
        /** Parent bone index in the allBones list, or -1 for root. */
        public final int parentIdx;
        public final float[] restLocalTM;
        /** Rest-pose WorldTM (4x4 DX row-major, 16 floats). Used as default transform. */
        public final float[] restWorldTM;
        /** Offset (inverse bind-pose) TM (4x4 DX row-major, 16 floats). For skinning. */
        public final float[] offsetTM;
        public final float[] restPosition;
        public final float[] restQuaternion;
        public final float[] restScale;
        /** Preserve literal node header flags through baking to the renderer. */
        public final int sourceProperties;
        public final dev.capsulearena.client.render.SourceNodeRenderPolicy nodePolicy;
        public final int sourceTextureFactor;
        /** Mesh groups for rendering (bone-local vertices), or null if no geometry. */
        public final @Nullable List<BakedMeshGroup> meshGroups;

        public BakedBone(String name, int parentIdx, float[] restLocalTM, float[] restWorldTM, float[] offsetTM,
                         float[] restPosition, float[] restQuaternion, float[] restScale,
                         @Nullable List<BakedMeshGroup> meshGroups) {
            this(name,parentIdx,restLocalTM,restWorldTM,offsetTM,restPosition,restQuaternion,restScale,meshGroups,0,0);
        }

        public BakedBone(String name, int parentIdx, float[] restLocalTM, float[] restWorldTM, float[] offsetTM,
                         float[] restPosition, float[] restQuaternion, float[] restScale,
                         @Nullable List<BakedMeshGroup> meshGroups,int sourceProperties,int sourceTextureFactor) {
            this.name = name;
            this.parentIdx = parentIdx;
            this.restLocalTM = restLocalTM;
            this.restWorldTM = restWorldTM;
            this.offsetTM = offsetTM;
            this.restPosition = restPosition;
            this.restQuaternion = restQuaternion;
            this.restScale = restScale;
            this.meshGroups = meshGroups;
            this.sourceProperties = sourceProperties;
            this.nodePolicy = dev.capsulearena.client.render.SourceNodeRenderPolicy.fromProperties(sourceProperties);
            this.sourceTextureFactor = sourceTextureFactor;
        }
    }

    // =========================================================================
    // Fields
    // =========================================================================

    /** All nodes in serialized order, including helpers and possible forward-parent references. */
    private final List<BakedBone> allBones;

    /** All bones with mesh geometry (flat list for iteration). */
    private final List<BakedBone> meshBones;

    /** Bone lookup by name (for animation matching). */
    private final Map<String, BakedBone> bonesByName;
    /** CModel::GetNode lookup: literal case/whitespace, first occurrence wins. */
    private final Map<String, BakedBone> sourceNodesByExactName;

    /** Source-order hierarchy used to restore recursive visibility for ZFX attachments. */
    private final List<SourceParticleVisibilityAdapter.BoneNode> particleVisibilityHierarchy;
    private final Map<String, SourceWeaponVisibility.Mask[]> weaponVisibility = new HashMap<>();
    private final Map<String, SourceWeaponVisibility.Mask> funnelAmmoVisibility = new HashMap<>();
    private final Map<BakedBone, Integer> sourceNodeIndices = new java.util.IdentityHashMap<>();

    /** Minimum Y coordinate in model-world space (for feet offset). */
    private final float minY;
    /** Native resource common+68; independent of renderer floor minY. */
    private final dev.capsulearena.format.SourceModelCommonBounds.Bounds sourceCommonBounds;

    /** Parsed OBS/Kudiz event table for this model. */
    private final ObsDataStore obsDataStore;
    private final dev.capsulearena.data.SourceAssetIdentity loadedAssetIdentity;
    private final SourceModelInputs.Provenance rigInput;
    /** Adapter identity of the loaded asset; not an inferred current entity form. */
    private final String sourceAssetModelKey;
    private final List<dev.capsulearena.client.render.SourceModelMaterialState.Material> sourceMaterials;

    // =========================================================================
    // Constructor
    // =========================================================================

    /**
     * Bakes a parsed ZoaModFile into render-ready per-bone mesh data.
     * Vertices are stored in bone-local space; WorldTM is stored on each bone
     * for the renderer to apply at render time.
     *
     * @param modFile the parsed .mod file to bake
     */
    public BakedArenaModel(ZoaModFile modFile) {
        this(modFile, ObsDataStore.empty());
    }

    public BakedArenaModel(ZoaModFile modFile, ObsDataStore obsDataStore) {
        this(modFile, obsDataStore, null);
    }

    BakedArenaModel(ZoaModFile modFile, ObsDataStore obsDataStore,
            dev.capsulearena.data.SourceAssetIdentity loadedAssetIdentity) {
        this(modFile,obsDataStore,loadedAssetIdentity,null);
    }
    BakedArenaModel(ZoaModFile modFile, ObsDataStore obsDataStore,
            dev.capsulearena.data.SourceAssetIdentity loadedAssetIdentity,SourceModelInputs.Provenance rigInput) {
        this.loadedAssetIdentity = loadedAssetIdentity;
        this.rigInput=rigInput;
        String modelKey=dev.capsulearena.data.SourceAssetNamespace.modelKeyFromFilename(modFile.getFilename());
        this.sourceAssetModelKey=modelKey;
        this.sourceCommonBounds=modFile.getSourceCommonBounds();
        this.obsDataStore = obsDataStore != null ? obsDataStore : ObsDataStore.empty();
        List<ZoaBone> srcBones = modFile.getBones();
        List<ZoaMaterial> materials = new ArrayList<>(modFile.getMaterials());
        for(ZoaMaterial override:this.obsDataStore.getMaterialOverrides()) {
            if(override.index()<0||override.index()>=materials.size())
                throw new IllegalArgumentException("Kudiz material outside base table: "+override.index());
            ZoaMaterial base=materials.get(override.index());
            String texture=override.texturePath();
            if(texture.isEmpty()||texture.equals("-1"))texture=base.texturePath();
            materials.set(override.index(),new ZoaMaterial(override.index(),override.diffuse(),override.ambient(),
                    override.specular(),override.emissive(),override.specularPower(),texture));
        }
        this.sourceMaterials=materials.stream().map(dev.capsulearena.client.render.SourceModelMaterialState.Material::from).toList();

        List<BakedBone> allList = new ArrayList<>();
        List<BakedBone> meshList = new ArrayList<>();
        Map<String, BakedBone> nameMap = new HashMap<>();
        Map<String, BakedBone> exactNameMap = new HashMap<>();
        List<SourceParticleVisibilityAdapter.BoneNode> visibilityHierarchy = new ArrayList<>();

        for (ZoaBone src : srcBones) {
            // Bake mesh groups (bone-local vertices, no WorldTM applied)
            List<BakedMeshGroup> meshGroups = null;
            if (src.hasMesh()) {
                meshGroups = bakeMeshGroups(src.getMesh(), materials, modelKey);
            }

            float[] local = src.getLocalTM();
            if (local == null) {
                // Compatibility for programmatically constructed test models;
                // parsed source MODs always supply the serialized LocalTM.
                local = src.getWorldTM().clone();
                if (src.getParentId() >= 0) {
                    float[] inverse = dev.capsulearena.client.animation.AnimationSampler.invertMat4(
                            srcBones.get(src.getParentId()).getWorldTM());
                    if (inverse == null) throw new IllegalArgumentException("synthetic local matrix is missing");
                    local = dev.capsulearena.client.animation.AnimationSampler.mulMat4(local, inverse);
                }
            }
            BakedBone baked = new BakedBone(src.getName(), src.getParentId(),
                    local, src.getWorldTM(), src.getOffsetTM(),
                    src.getLocalPos().clone(), src.getLocalQuat().clone(),
                    src.getLocalScale().clone(), meshGroups,src.getSourceProperties(),src.getSourceTextureFactor());
            allList.add(baked);
            nameMap.put(src.getName().toLowerCase(Locale.ROOT), baked);
            exactNameMap.putIfAbsent(src.getName(), baked);
            visibilityHierarchy.add(new SourceParticleVisibilityAdapter.BoneNode(
                    src.getName(), src.getParentId()));

            if (meshGroups != null && !meshGroups.isEmpty()) {
                meshList.add(baked);
            }
        }

        this.allBones = allList;
        this.meshBones = meshList;
        this.bonesByName = nameMap;
        this.sourceNodesByExactName = exactNameMap;
        this.particleVisibilityHierarchy = List.copyOf(visibilityHierarchy);

        // Compute the minimum world-space Y across all mesh vertices using the
        // rest-pose WorldTM. This gives the lowest point of the model (feet) in
        // the T-pose, used as a floor offset so the model sits on the ground plane.
        // Only the Y column of the WorldTM is needed for the Y output of the
        // DX row-vector multiply: worldY = vx*M[0][1] + vy*M[1][1] + vz*M[2][1] + M[3][1]
        float minWorldY = Float.MAX_VALUE;
        for (BakedBone bone : meshList) {
            float[] worldTM = bone.restWorldTM;
            float yCol0 = worldTM[1];   // M[0][1]
            float yCol1 = worldTM[5];   // M[1][1]
            float yCol2 = worldTM[9];   // M[2][1]
            float yTrans = worldTM[13]; // M[3][1] (translation Y)

            for (BakedMeshGroup meshGroup : bone.meshGroups) {
                for (int vertOffset = 0; vertOffset < meshGroup.positions.length; vertOffset += 3) {
                    float localX = meshGroup.positions[vertOffset];
                    float localY = meshGroup.positions[vertOffset + 1];
                    float localZ = meshGroup.positions[vertOffset + 2];
                    float worldY = localX * yCol0 + localY * yCol1 + localZ * yCol2 + yTrans;
                    if (worldY < minWorldY) minWorldY = worldY;
                }
            }
        }
        this.minY = (minWorldY == Float.MAX_VALUE) ? 0.0f : minWorldY;
    }

    // =========================================================================
    // Public API
    // =========================================================================

    /**
     * Returns all nodes in serialized update order, including non-mesh nodes.
     * Used by the animation binding to propagate transforms through the skeleton.
     */
    public List<BakedBone> getAllBones() {
        return allBones;
    }

    /**
     * Returns a flat list of all bones that have mesh geometry.
     * Used by the renderer to iterate over renderable bones.
     */
    public List<BakedBone> getMeshBones() {
        return meshBones;
    }

    /** Literal rendered triangle count after source material-group baking. */
    public int getRenderableFaceCount() {
        int count = 0;
        for (BakedBone bone : meshBones) {
            for (BakedMeshGroup group : bone.meshGroups) count += group.faceCount;
        }
        return count;
    }

    /**
     * Look up a bone by name (case-insensitive, for animation bone matching).
     */
    public @Nullable BakedBone getBoneByName(String name) {
        BakedBone exact = sourceNodesByExactName.get(name);
        return exact != null ? exact : bonesByName.get(name.toLowerCase(Locale.ROOT));
    }

    /** Literal CModel::GetNode semantics; no trim or case folding. */
    public @Nullable BakedBone getSourceNodeByExactName(String name) {
        return name == null ? null : sourceNodesByExactName.get(name);
    }

    public boolean hasSourceNodeExact(String name) {
        return getSourceNodeByExactName(name) != null;
    }

    public @Nullable String getRootBoneName() {
        return allBones.isEmpty() ? null : allBones.getFirst().name;
    }

    /**
     * Apply source recursive node visibility and weapon-parent visibility to an
     * effect attached in the separate Minecraft ZFX render pass.
     */
    public boolean isEffectAttachmentVisible(UnitDefinition definition,
                                             String attachmentBone,
                                             int activeWeaponSlot,
                                             Set<String> hiddenNodeRoots) {
        return isEffectAttachmentVisible(definition, attachmentBone, activeWeaponSlot, hiddenNodeRoots, -1);
    }

    public boolean isEffectAttachmentVisible(UnitDefinition definition,
                                             String attachmentBone, int activeWeaponSlot,
                                             Set<String> hiddenNodeRoots, int currentAmmo) {
        return isEffectAttachmentVisible(definition, attachmentBone, activeWeaponSlot,
                hiddenNodeRoots, definition == null ? null : weaponMask(definition, activeWeaponSlot, currentAmmo));
    }

    public boolean isEffectAttachmentVisible(UnitDefinition definition,
                                             String attachmentBone, int activeWeaponSlot,
                                             Set<String> hiddenNodeRoots, SourceWeaponVisibility.Mask visibility) {
        return (definition == null || visibility
                .attachmentVisible(sourceIndex(getSourceNodeByExactName(attachmentBone))))
                && SourceParticleVisibilityAdapter.isAttachmentVisible(
                attachmentBone,
                activeWeaponSlot,
                particleVisibilityHierarchy,
                null,
                hiddenNodeRoots);
    }

    /** Live flags after ordered weapon, link and OBS writes. No ancestor veto. */
    public boolean isEffectAttachmentVisible(String attachmentBone, SourceWeaponVisibility.Mask visibility) {
        return visibility != null
                && visibility.attachmentVisible(sourceIndex(getSourceNodeByExactName(attachmentBone)));
    }

    public String getSourceAssetModelKey() { return sourceAssetModelKey; }

    /** Compiled once per source form/slot, using actual model hierarchy. */
    public SourceWeaponVisibility.Mask weaponMask(UnitDefinition definition, int slot) {
        return weaponMask(definition.getUnitId(), slot);
    }

    public SourceWeaponVisibility.Mask weaponMask(UnitDefinition definition, int slot, int currentAmmo) {
        var base = weaponMask(definition, slot);
        var weapon = definition.getCombatWeapon(slot);
        if (weapon == null || weapon.getDeliveryKind() != dev.capsulearena.combat.WeaponDeliveryKind.FUNNEL
                || currentAmmo < 0) return base;
        int ammo = Math.clamp(currentAmmo, 0, weapon.getAmmo());
        String key = definition.getUnitId() + "/" + slot + "/" + ammo;
        return funnelAmmoVisibility.computeIfAbsent(key, ignored -> SourceWeaponVisibility.hide(
                base, dev.capsulearena.combat.SourceFunnelDeployment.hiddenNodes(
                        definition.getUnitId(), slot, ammo, weapon.getAmmo()),
                allBones.stream().map(b -> new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList()));
    }

    public SourceWeaponVisibility.Mask weaponMask(String unitId, int slot) {
        var masks = weaponVisibility.computeIfAbsent(unitId, ignored -> {
            var nodes = allBones.stream()
                    .map(b -> new SourceWeaponVisibility.Node(b.name, b.parentIdx)).toList();
            SourceWeaponVisibility.Mask[] result = new SourceWeaponVisibility.Mask[5];
            for (int i = 0; i < result.length; i++)
                result[i] = SourceWeaponVisibility.select(new SourceWeaponVisibility.Mask(Set.of(), Set.of()),
                        unitId, i < 4 ? i : -1, nodes);
            return result;
        });
        return masks[slot >= 0 && slot < 4 ? slot : 4];
    }

    public boolean isWeaponNodeVisible(UnitDefinition definition, String nodeName, int slot) {
        return isWeaponNodeVisible(definition, getSourceNodeByExactName(nodeName), slot);
    }

    public boolean isWeaponNodeVisible(UnitDefinition definition, BakedBone bone, int slot) {
        return weaponMask(definition, slot).nodeVisible(sourceIndex(bone));
    }

    public boolean isWeaponNodeVisible(UnitDefinition definition, BakedBone bone, int slot, int currentAmmo) {
        return weaponMask(definition, slot, currentAmmo).nodeVisible(sourceIndex(bone));
    }

    public int sourceIndex(BakedBone bone) {
        if (bone == null) return -1;
        if (sourceNodeIndices.isEmpty())
            for (int i = 0; i < allBones.size(); i++) sourceNodeIndices.put(allBones.get(i), i);
        return sourceNodeIndices.getOrDefault(bone, -1);
    }

    /** True when an OBS HIDE event has not hidden this node or an ancestor. */
    public boolean isObsNodeVisible(String nodeName, Set<String> hiddenNodeRoots) {
        return SourceParticleVisibilityAdapter.isModelNodeVisible(
                nodeName, particleVisibilityHierarchy, hiddenNodeRoots);
    }

    /**
     * Returns the minimum Y coordinate across all mesh vertices in model-world
     * space (after rest-pose WorldTM transform), used to offset the model so
     * feet sit at Y=0.
     */
    public float getMinY() {
        return minY;
    }

    public dev.capsulearena.format.SourceModelCommonBounds.Bounds getSourceCommonBounds() { return sourceCommonBounds; }

    public ObsDataStore getObsDataStore() {
        return obsDataStore;
    }

    /** Null for parsed-only/synthetic callers that did not retain input bytes. */
    public dev.capsulearena.data.SourceAssetIdentity loadedAssetIdentity() { return loadedAssetIdentity; }
    public SourceModelInputs.Provenance rigInput() { return rigInput; }

    public List<dev.capsulearena.client.render.SourceModelMaterialState.Material> getSourceMaterials() {
        return sourceMaterials;
    }

    // =========================================================================
    // Baking helpers
    // =========================================================================

    /**
     * Bake all material groups of a ZoaMesh into render-ready BakedMeshGroups.
     * <p>
     * Each material group in the .mod file references a contiguous range of indices
     * within the mesh's global index buffer. This method:
     * <ol>
     *   <li>Scans the index range to find the min/max vertex indices used</li>
     *   <li>Copies the referenced vertices into a compact, zero-based array</li>
     *   <li>Re-bases the indices to the new zero-based vertex array</li>
     *   <li>Reverses triangle winding (swap indices 1 and 2) to convert from
     *       DX clockwise to GL counter-clockwise front-face convention</li>
     * </ol>
     * Vertices remain in bone-local space; the WorldTM is applied at render time.
     *
     * @param mesh      the parsed mesh data (global vertex and index buffers)
     * @param materials the parsed material list (for color/texture resolution)
     * @return list of baked mesh groups, one per material group
     */
    private static List<BakedMeshGroup> bakeMeshGroups(ZoaMesh mesh, List<ZoaMaterial> materials, String modelKey) {
        List<BakedMeshGroup> groups = new ArrayList<>();
        ZoaVertex[] globalVertices = mesh.getVertices();
        short[] globalIndices = mesh.getIndices();

        for (ZoaMesh.MaterialGroup matGroup : mesh.getMatGroups()) {
            int faceCount = matGroup.faceCount();
            int indexStart = matGroup.startFaceVert();
            int indexCount = faceCount * 3;

            // Scan the index range to find the min/max vertex indices referenced
            // by this material group. This defines the vertex subset to copy.
            int minVertIndex = Integer.MAX_VALUE;
            int maxVertIndex = Integer.MIN_VALUE;
            for (int indexOffset = 0; indexOffset < indexCount; indexOffset++) {
                int vertIndex = Short.toUnsignedInt(globalIndices[indexStart + indexOffset]);
                if (vertIndex < minVertIndex) minVertIndex = vertIndex;
                if (vertIndex > maxVertIndex) maxVertIndex = vertIndex;
            }

            if (faceCount == 0 || minVertIndex > maxVertIndex) {
                continue;
            }

            int localVertCount = maxVertIndex - minVertIndex + 1;

            // Copy referenced vertices into compact, zero-based arrays (bone-local space)
            float[] positions = new float[localVertCount * 3];
            float[] normals = new float[localVertCount * 3];
            float[] uvs = new float[localVertCount * 2];

            for (int localIdx = 0; localIdx < localVertCount; localIdx++) {
                int globalIdx = minVertIndex + localIdx;
                if (globalIdx >= globalVertices.length) break;
                ZoaVertex vert = globalVertices[globalIdx];

                // Store bone-local coordinates directly (no WorldTM applied here --
                // that happens at render time so the transform can be animated)
                positions[localIdx * 3]     = vert.x();
                positions[localIdx * 3 + 1] = vert.y();
                positions[localIdx * 3 + 2] = vert.z();

                normals[localIdx * 3]     = vert.nx();
                normals[localIdx * 3 + 1] = vert.ny();
                normals[localIdx * 3 + 2] = vert.nz();

                // UV coordinates: DX and MC both use V=0 at top, no flip needed
                uvs[localIdx * 2]     = vert.u();
                uvs[localIdx * 2 + 1] = vert.v();
            }

            // Re-base indices to the local vertex array and reverse winding order.
            // DX uses clockwise front-face; GL uses counter-clockwise. The Z-negate
            // at render time (DX->GL coordinate conversion) also flips winding, so we
            // pre-swap indices 1 and 2 to restore correct front-face orientation.
            short[] rebasedIndices = new short[indexCount];
            for (int triOffset = 0; triOffset < indexCount; triOffset += 3) {
                int globalV0 = Short.toUnsignedInt(globalIndices[indexStart + triOffset]);
                int globalV1 = Short.toUnsignedInt(globalIndices[indexStart + triOffset + 1]);
                int globalV2 = Short.toUnsignedInt(globalIndices[indexStart + triOffset + 2]);
                rebasedIndices[triOffset]     = (short) (globalV0 - minVertIndex);
                rebasedIndices[triOffset + 1] = (short) (globalV2 - minVertIndex); // swapped (1<->2)
                rebasedIndices[triOffset + 2] = (short) (globalV1 - minVertIndex); // swapped (1<->2)
            }

            // Resolve material properties: color, emissive flag, and texture ID
            int materialId = matGroup.materialId();
            boolean isEmissive = isEmissiveMaterial(materialId, materials);
            int packedColor = isEmissive
                    ? packEmissiveColor(materialId, materials)
                    : packMaterialColor(materialId, materials);
            String textureId = dev.capsulearena.data.SourceAssetNamespace.textureKey(
                    modelKey, extractTextureId(materialId, materials));

            groups.add(new BakedMeshGroup(positions, normals, uvs,
                    rebasedIndices, faceCount, packedColor, isEmissive, textureId,
                    materialId>=0&&materialId<materials.size()?materials.get(materialId).diffuseA():1f,materialId));
        }

        return groups;
    }

    /**
     * Pack a material's color into a single ARGB int.
     * <p>
     * original textures are grayscale detail maps; the material diffuse color provides
     * the actual tint. MC's entitySolid shader multiplies texture × vertex color,
     * so passing the diffuse color as vertex color replicates the original D3D9
     * rendering: {@code finalColor = diffuseColor × textureDetail × lighting}.
     */
    private static int packMaterialColor(int materialId, List<ZoaMaterial> materials) {
        if (materialId < 0 || materialId >= materials.size()) {
            return 0xFFFFFFFF; // default white opaque
        }
        ZoaMaterial mat = materials.get(materialId);

        return dev.capsulearena.client.render.SourceModelMaterialAlpha.pack(
                mat.diffuseR(),mat.diffuseG(),mat.diffuseB(),mat.diffuseA());
    }

    /**
     * Check if a material is emissive (near-black diffuse but non-zero emissive).
     * Used for self-illuminated parts like eye/sensor glow.
     */
    private static boolean isEmissiveMaterial(int materialId, List<ZoaMaterial> materials) {
        if (materialId < 0 || materialId >= materials.size()) return false;
        ZoaMaterial mat = materials.get(materialId);
        float diffuseSum = mat.diffuseR() + mat.diffuseG() + mat.diffuseB();
        float emissiveSum = mat.emissiveR() + mat.emissiveG() + mat.emissiveB();
        return diffuseSum < 0.1f && emissiveSum > 0.1f;
    }

    /**
     * Pack an emissive material's emissive color into ARGB.
     */
    private static int packEmissiveColor(int materialId, List<ZoaMaterial> materials) {
        if (materialId < 0 || materialId >= materials.size()) return 0xFF00FF00;
        ZoaMaterial mat = materials.get(materialId);
        int r = clampByte(mat.emissiveR());
        int g = clampByte(mat.emissiveG());
        int b = clampByte(mat.emissiveB());
        int a = clampByte(mat.diffuseA());
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * Extract the texture name from a material's texture path.
     * <p>
     * .mod materials and action-table material overrides reference textures via
     * relative paths like "txrs\NNNN.txr" or "txrs\skinN.txr"; native LoadKudiz
     * passes the path to SetTexture whatever the leaf is. This extracts the
     * basename (e.g. "0487"), which maps to the corresponding PNG in the resource
     * system (textures/<root>/0487.png). A leaf that is not a plain resource name
     * (for example one with spaces) is not resolved.
     *
     * @param materialId material index
     * @param materials  material list
     * @return texture name (e.g. "0487"), or null if no valid texture
     */
    private static String extractTextureId(int materialId, List<ZoaMaterial> materials) {
        if (materialId < 0 || materialId >= materials.size()) return null;
        String texturePath = materials.get(materialId).texturePath();
        if (texturePath == null || texturePath.isEmpty()) return null;

        // Normalize path separators and extract the filename without extension.
        // Example: "txrs\NNNN.txr" -> "txrs/NNNN.txr" -> "NNNN.txr" -> "NNNN"
        String normalized = texturePath.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String filename = (lastSlash >= 0) ? normalized.substring(lastSlash + 1) : normalized;
        int lastDot = filename.lastIndexOf('.');
        String baseName = (lastDot >= 0) ? filename.substring(0, lastDot) : filename;

        // Numeric ids and named TXRS leaves; SourceAssetNamespace folds the case.
        if (baseName.isEmpty()) return null;
        for (int i = 0; i < baseName.length(); i++) {
            char c = baseName.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '-')) {
                return null;
            }
        }
        return baseName;
    }

    /**
     * Convert a 0.0-1.0 float color component to a 0-255 int, clamped.
     */
    private static int clampByte(float f) {
        return Math.max(0, Math.min(255, Math.round(f * 255.0f)));
    }
}
