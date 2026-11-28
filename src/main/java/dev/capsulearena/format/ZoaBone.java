package dev.capsulearena.format;

import org.jetbrains.annotations.Nullable;

/**
 * A named object (bone or mesh) in the ZOA .mod skeleton hierarchy.
 * <p>
 * In the ZOA format every named object shares a common 274-byte base:
 * 10-byte header followed by 264 bytes of transform data (LocalTM, Scale,
 * Quat, Pos, WorldTM, OffsetTM, node ID, parent ID, BBox). The hierarchy
 * parent is at object+246, not the opaque header bytes at object+6.
 * <p>
 * Objects whose class resolves to "Dummy" are pure bones/helpers with no
 * geometry. Objects whose class resolves to "Mesh" carry an additional
 * {@link ZoaMesh} with vertex/index/material-group data.
 */
public final class ZoaBone {

    /** Object class: bone/helper (no geometry). */
    public static final String CLASS_DUMMY = "Dummy";
    /** Object class: editable mesh (has geometry). */
    public static final String CLASS_MESH = "Mesh";

    private final int index;
    private final String name;
    private final int parentId;
    private final String objClass;
    private final boolean isSkinned;
    /** CNodeCommon+74 / live CRigidMesh+204, serialized at record+2. */
    private final int sourceProperties;
    /** CNodeCommon+78 / live CRigidMesh+208 (texture factor/cubemap data). */
    private final int sourceTextureFactor;
    /** Literal header node-format byte ->CNodeCommon+70, bounds admission. */
    private final int sourceNodeType;
    /** Serialized minXYZ,maxXYZ ->CNodeCommon+1AC, before static WorldTM. */
    private final SourceModelCommonBounds.Bounds sourceBounds;

    // Local decomposed transforms
    private final float[] localPos;   // 3 floats  (x, y, z)
    private final float[] localQuat;  // 4 floats  (x, y, z, w)
    private final float[] localScale; // 3 floats  (x, y, z)

    // Full 4x4 matrices stored row-major (DirectX convention) as flat arrays
    private final @Nullable float[] localTM;
    private final float[] worldTM;    // 16 floats
    private final float[] offsetTM;   // 16 floats

    // Optional mesh data (null for Dummy objects)
    private final @Nullable ZoaMesh mesh;

    /**
     * Full constructor.
     *
     * @param index      0-based index in the name table
     * @param name       object name from the name table
     * @param parentId   parent index (-1 for root)
     * @param objClass   {@link #CLASS_DUMMY} or {@link #CLASS_MESH}
     * @param isSkinned  true if the mesh has skin weights (class flag 0x0010)
     * @param localPos   local position (3 floats)
     * @param localQuat  local rotation quaternion XYZW (4 floats)
     * @param localScale local scale (3 floats)
     * @param worldTM    world transform 4x4 row-major (16 floats)
     * @param offsetTM   offset (inverse bind) transform 4x4 row-major (16 floats)
     * @param mesh       mesh data, or null for Dummy objects
     */
    public ZoaBone(int index, String name, int parentId,
                   String objClass, boolean isSkinned,
                   float[] localPos, float[] localQuat, float[] localScale,
                   float[] worldTM, float[] offsetTM,
                   @Nullable ZoaMesh mesh) {
        this(index, name, parentId, objClass, isSkinned, localPos, localQuat,
                localScale, null, worldTM, offsetTM, mesh);
    }

    public ZoaBone(int index, String name, int parentId,
                   String objClass, boolean isSkinned,
                   float[] localPos, float[] localQuat, float[] localScale,
                   @Nullable float[] localTM, float[] worldTM, float[] offsetTM,
                   @Nullable ZoaMesh mesh) {
        this(index,name,parentId,objClass,isSkinned,localPos,localQuat,localScale,localTM,worldTM,offsetTM,mesh,0,0);
    }

    public ZoaBone(int index,String name,int parentId,String objClass,boolean isSkinned,
                   float[] localPos,float[] localQuat,float[] localScale,@Nullable float[] localTM,
                   float[] worldTM,float[] offsetTM,@Nullable ZoaMesh mesh,
                   int sourceProperties,int sourceTextureFactor) {
        this(index,name,parentId,objClass,isSkinned,localPos,localQuat,localScale,localTM,
                worldTM,offsetTM,mesh,sourceProperties,sourceTextureFactor,0,SourceModelCommonBounds.Bounds.initial());
    }

    public ZoaBone(int index,String name,int parentId,String objClass,boolean isSkinned,
                   float[] localPos,float[] localQuat,float[] localScale,@Nullable float[] localTM,
                   float[] worldTM,float[] offsetTM,@Nullable ZoaMesh mesh,
                   int sourceProperties,int sourceTextureFactor,int sourceNodeType,SourceModelCommonBounds.Bounds sourceBounds) {
        this.index = index;
        this.name = name;
        this.parentId = parentId;
        this.objClass = objClass;
        this.isSkinned = isSkinned;
        this.localPos = localPos;
        this.localQuat = localQuat;
        this.localScale = localScale;
        this.localTM = localTM;
        this.worldTM = worldTM;
        this.offsetTM = offsetTM;
        this.mesh = mesh;
        this.sourceProperties=sourceProperties;
        this.sourceTextureFactor=sourceTextureFactor;
        this.sourceNodeType=sourceNodeType;
        this.sourceBounds=sourceBounds;
    }

    /** 0-based index in the name table (and in {@link ZoaModFile#getBones()}). */
    public int getIndex() {
        return index;
    }

    /** Object name as read from the UTF-16LE name table. */
    public String getName() {
        return name;
    }

    /** Parent object index, or -1 for root-level objects. */
    public int getParentId() {
        return parentId;
    }

    /** {@link #CLASS_DUMMY} or {@link #CLASS_MESH}. */
    public String getObjClass() {
        return objClass;
    }

    /** True if this is a skinned mesh (class upper-16 flag 0x0010 set). */
    public boolean isSkinned() {
        return isSkinned;
    }

    /** Local position, 3 floats (x, y, z). */
    public float[] getLocalPos() {
        return localPos;
    }

    /** Local rotation quaternion, 4 floats (x, y, z, w). */
    public float[] getLocalQuat() {
        return localQuat;
    }

    /** Local scale, 3 floats (x, y, z). */
    public float[] getLocalScale() {
        return localScale;
    }

    /** World transform, 4x4 row-major (16 floats). */
    public @Nullable float[] getLocalTM() {
        return localTM;
    }

    public int getSourceProperties() { return sourceProperties; }
    public int getSourceTextureFactor() { return sourceTextureFactor; }
    public int getSourceNodeType() { return sourceNodeType; }
    public SourceModelCommonBounds.Bounds getSourceBounds() { return sourceBounds; }

    /** World transform, 4x4 row-major (16 floats). */
    public float[] getWorldTM() {
        return worldTM;
    }

    /** Offset (inverse-bind) transform, 4x4 row-major (16 floats). */
    public float[] getOffsetTM() {
        return offsetTM;
    }

    /** Mesh data, or null if this is a Dummy/bone object. */
    public @Nullable ZoaMesh getMesh() {
        return mesh;
    }

    /** True if this object carries mesh geometry. */
    public boolean hasMesh() {
        return mesh != null;
    }
}
