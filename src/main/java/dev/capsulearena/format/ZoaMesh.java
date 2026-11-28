package dev.capsulearena.format;

/**
 * Mesh geometry data from a ZOA .mod Editable_mesh object.
 * <p>
 * Contains the vertex buffer, face index buffer, and material group assignments.
 * Face indices are stored as unsigned 16-bit values (kept as {@code short[]}
 * in Java; use {@code Short.toUnsignedInt()} when indexing into the vertex array).
 */
public final class ZoaMesh {

    /**
     * A material group within a mesh, mapping a range of face-vertices
     * to a material slot.
     *
     * @param startFaceVert starting face-vertex index (divide by 3 to get face index)
     * @param faceCount     number of triangles in this group
     * @param materialId    index into the file's material table
     */
    public record MaterialGroup(int startFaceVert, int faceCount, int materialId) {
        /** Byte size of one material group entry in the binary stream. */
        public static final int ENTRY_SIZE = 12;
    }

    private final ZoaVertex[] vertices;
    private final short[] indices;
    private final MaterialGroup[] matGroups;
    private final boolean isSkinned;
    private final int sourceVertexStride;
    private final java.util.List<String> sourceLocalNames;

    /**
     * @param vertices  expanded (face-vertex) vertex array
     * @param indices   triangle indices (face_count * 3 unsigned shorts)
     * @param matGroups material group assignments
     * @param isSkinned true if this mesh uses bone-weight vertex deformation
     *                  (native vertex type2), false for rigid bone attachment
     */
    public ZoaMesh(ZoaVertex[] vertices, short[] indices, MaterialGroup[] matGroups,
                   boolean isSkinned) {
        this(vertices,indices,matGroups,isSkinned,32,java.util.List.of());
    }

    public ZoaMesh(ZoaVertex[] vertices,short[] indices,MaterialGroup[] matGroups,
                   boolean isSkinned,int sourceVertexStride,java.util.List<String> sourceLocalNames) {
        this.vertices = vertices;
        this.indices = indices;
        this.matGroups = matGroups;
        this.isSkinned = isSkinned;
        this.sourceVertexStride=sourceVertexStride;
        this.sourceLocalNames=java.util.List.copyOf(sourceLocalNames);
    }

    /** All vertices in this mesh (one per face-vertex). */
    public ZoaVertex[] getVertices() {
        return vertices;
    }

    /**
     * Triangle indices. Every 3 consecutive values form one triangle.
     * Values are unsigned 16-bit; use {@code Short.toUnsignedInt(v)} to read.
     */
    public short[] getIndices() {
        return indices;
    }

    /** Material group table. */
    public MaterialGroup[] getMatGroups() {
        return matGroups;
    }

    /** Number of face-vertices (same as {@code vertices.length}). */
    public int getFaceVertCount() {
        return vertices.length;
    }

    /** Number of triangles (same as {@code indices.length / 3}). */
    public int getFaceCount() {
        return indices.length / 3;
    }

    /**
     * True if this mesh uses bone-weight skinned vertex deformation
     * (native vertex type2). Node property0x10 is cubemap, not skinning.
     */
    public boolean isSkinned() {
        return isSkinned;
    }
    public int getSourceVertexStride(){return sourceVertexStride;}
    public java.util.List<String> getSourceLocalNames(){return sourceLocalNames;}
}
