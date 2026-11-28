package dev.capsulearena.format;

import java.util.List;

/**
 * Top-level representation of a parsed ZOA .mod model file.
 * <p>
 * Holds the material table and the complete list of named objects (bones)
 * in the order they appear in the binary. Mesh objects carry embedded
 * {@link ZoaMesh} data accessible via {@link ZoaBone#getMesh()}.
 */
public final class ZoaModFile {

    private final String filename;
    private final List<ZoaMaterial> materials;
    private final List<ZoaBone> bones;
    private final int boneCount;
    private final int meshCount;
    private final SourceModelCommonBounds.Bounds sourceCommonBounds;

    /**
     * Byte offset within the .mod file where the Kudiz/OBS section begins
     * (the position of the {@code material_count} int32 at the start of the
     * Kudiz section). Set by {@link ZoaModParser} after all geometry parsing
     * completes. A value of {@code -1} means the offset is unknown.
     */
    private final int kudizOffset;

    /**
     * @param filename    original file name (for diagnostics)
     * @param materials   parsed material table
     * @param bones       all named objects in file order (Dummy and Mesh)
     * @param boneCount   number of Dummy (bone/helper) objects
     * @param meshCount   number of Mesh (Editable_mesh) objects
     * @param kudizOffset byte offset of the Kudiz section, or -1 if unknown
     */
    public ZoaModFile(String filename,
                      List<ZoaMaterial> materials,
                      List<ZoaBone> bones,
                      int boneCount, int meshCount,
                      int kudizOffset) {
        this.filename = filename;
        this.materials = materials;
        this.bones = bones;
        this.boneCount = boneCount;
        this.meshCount = meshCount;
        this.kudizOffset = kudizOffset;
        this.sourceCommonBounds=SourceModelCommonBounds.fromNodes(bones);
    }

    /**
     * Legacy constructor without kudizOffset (sets to -1).
     *
     * @param filename  original file name (for diagnostics)
     * @param materials parsed material table
     * @param bones     all named objects in file order (Dummy and Mesh)
     * @param boneCount number of Dummy (bone/helper) objects
     * @param meshCount number of Mesh (Editable_mesh) objects
     */
    public ZoaModFile(String filename,
                      List<ZoaMaterial> materials,
                      List<ZoaBone> bones,
                      int boneCount, int meshCount) {
        this(filename, materials, bones, boneCount, meshCount, -1);
    }

    /** Original filename (basename only). */
    public String getFilename() {
        return filename;
    }

    /** Immutable list of materials in slot order. */
    public List<ZoaMaterial> getMaterials() {
        return materials;
    }

    /**
     * All named objects in file order.
     * Dummy objects have {@code getMesh() == null}; Mesh objects carry geometry.
     */
    public List<ZoaBone> getBones() {
        return bones;
    }

    /** Total number of named objects ({@code bones.size()}). */
    public int getObjectCount() {
        return bones.size();
    }

    /** Number of Dummy (bone/helper) objects. */
    public int getBoneCount() {
        return boneCount;
    }

    /** Number of Mesh (Editable_mesh) objects. */
    public int getMeshCount() {
        return meshCount;
    }

    public SourceModelCommonBounds.Bounds getSourceCommonBounds() { return sourceCommonBounds; }

    /**
     * Byte offset of the Kudiz/OBS section within the .mod file, or {@code -1}
     * if unknown. The Kudiz section starts with a {@code material_count} int32
     * immediately after all CModel geometry data.
     */
    public int getKudizOffset() {
        return kudizOffset;
    }
}
