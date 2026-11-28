package dev.capsulearena.format;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Parser for ZOA binary .mod model files used by the ZOA engine
 * (the original game).
 * <p>
 * Counts, record types and vertex strides follow current native C31B70,
 * authenticated at <research>map/<research>model-header.json. All binary reads use a
 * little-endian {@link ByteBuffer}; no colour/header scanning determines length.
 *
 * <h2>Binary layout</h2>
 * <pre>
 *   [Header 25B: file-version4 + ZOA3 + major1/minor1 + four int32 counts]
 *   [Name table: name_count * 256B, UTF-16LE]
 *   [Bone name table: bone_name_count *256B (may be 0)]
 *   [Material table: N * 580B]
 *   [Object section: exactly name_count common+typed payload records]
 *   [OBS section (animation/sound)]
 * </pre>
 *
 * @see ZoaModFile
 */
public final class ZoaModParser {
    private static final ThreadLocal<Long> DECODER_CALLS=ThreadLocal.withInitial(()->0L);
    public static long decoderCallsOnThisThread(){return DECODER_CALLS.get();}

    // ---- magic & sizes ----
    private static final int MAGIC_ZOA = 0x00414F5A; // "ZOA\0" little-endian u32
    private static final int HEADER_SIZE = 25;
    private static final int NAME_ENTRY_SIZE = 256;
    private static final int MATERIAL_ENTRY_SIZE = 580;
    private static final int MATERIAL_COLOR_SIZE = 68;
    private static final int MATERIAL_TEXTURE_SIZE = 512;
    private static final int MESH_HEADER_SIZE = 16;

    private ZoaModParser() { } // static-only

    // =========================================================================
    // Public entry point
    // =========================================================================

    /**
     * Parse a ZOA .mod file from a raw byte array.
     *
     * @param data     full file contents
     * @param filename original file name (used only for the returned model's
     *                 {@link ZoaModFile#getFilename()})
     * @return parsed model
     * @throws IllegalArgumentException if the data is too short or has invalid magic
     */
    public static ZoaModFile parse(byte[] data, String filename) {
        DECODER_CALLS.set(DECODER_CALLS.get()+1);
        if (data.length < HEADER_SIZE) {
            throw new IllegalArgumentException(
                    "File too short for ZOA header (" + data.length + " bytes)");
        }

        ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);

        // Current native C31B70 reads ZOA3, major/minor bytes, then four
        // independent int32 counts. Count fields are UNALIGNED, not name-table
        // byte lengths. In particular materials may outnumber node names.
        int magic = buf.getInt(4);
        if (magic != MAGIC_ZOA) {
            throw new IllegalArgumentException(String.format(
                    "Invalid ZOA magic: expected 0x%08X, got 0x%08X", MAGIC_ZOA, magic));
        }
        int minorVersion = Byte.toUnsignedInt(buf.get(8));
        int materialCount = buf.getInt(9);
        int nameCount = buf.getInt(13);
        int boneNameCount = buf.getInt(17);
        int declaredMeshCount = buf.getInt(21);
        long materialOffset = HEADER_SIZE + ((long)nameCount + boneNameCount) * NAME_ENTRY_SIZE;
        long materialEnd = materialOffset + (long)materialCount * MATERIAL_ENTRY_SIZE;
        if(materialCount<0||nameCount<0||boneNameCount<0||declaredMeshCount<0
                ||materialOffset>data.length||materialEnd>data.length) {
            throw new IllegalArgumentException("Invalid or truncated native model header counts: material="+materialCount
                    +" names="+nameCount+" boneNames="+boneNameCount+" meshes="+declaredMeshCount);
        }

        // ---- name table ----
        List<String> names = parseNameTable(data, nameCount);

        // ---- material table ----
        // The material table comes after BOTH name tables (object names + bone names).
        int matTableOffset = (int)materialOffset;
        List<ZoaMaterial> materials = parseMaterialTable(buf, data, matTableOffset, materialCount);

        // ---- object section ----
        int objSectionOffset = (int)materialEnd;
        int objectHeaderSize = 2+(minorVersion>3?4:0)+(minorVersion>4?4:0);
        ObjectParseResult objResult = parseObjects(buf, data, objSectionOffset, names,
                objectHeaderSize);
        List<ZoaBone> bones = objResult.bones;

        // parseObjects consumes every object plus the trailing geometry/LOD
        // carrier and stops exactly at Kudiz's material_count. Adding another
        // geometry or 0x144 override table here skips real OBS bytes.
        int kudizOffset = objResult.endOffset;
        if (kudizOffset > data.length) {
            kudizOffset = -1; // safety: offset beyond file means no Kudiz section
        }

        // ---- counts ----
        int meshCount = 0;
        int dummyCount = 0;
        for (ZoaBone b : bones) {
            if (b.hasMesh()) {
                meshCount++;
            } else {
                dummyCount++;
            }
        }
        // The same native 10021B40 reader retains header meshCount separately
        // at CModelCommon+10 but consumes all nameCount object records (+0C).
        // It does not use that historical summary to truncate/reject nodes.
        // Count actual mesh payloads here; the exact original header survives
        // independently in SourceModelGeometryProjection's layout binding.

        return new ZoaModFile(
                filename,
                Collections.unmodifiableList(materials),
                Collections.unmodifiableList(bones),
                dummyCount,
                meshCount,
                kudizOffset);
    }

    // =========================================================================
    // Name table
    // =========================================================================

    /**
     * Parse the name table immediately after the native 25-byte header.
     * Each entry is 256 bytes of UTF-16LE (up to 128 wchars), null-terminated.
     */
    private static List<String> parseNameTable(byte[] data, int count) {
        List<String> names = new ArrayList<>(count);
        int base = HEADER_SIZE;
        for (int i = 0; i < count; i++) {
            int entryOff = base + i * NAME_ENTRY_SIZE;
            StringBuilder sb = new StringBuilder();
            for (int j = 0; j < 128; j++) { // 128 wchars max in 256 bytes
                int lo = data[entryOff + j * 2] & 0xFF;
                int hi = data[entryOff + j * 2 + 1] & 0xFF;
                int wchar = lo | (hi << 8); // little-endian (Windows wchar_t)
                if (wchar == 0) {
                    break;
                }
                sb.append((char) wchar);
            }
            names.add(sb.toString());
        }
        return names;
    }

    // =========================================================================
    // Material table
    // =========================================================================

    /**
     * Consume exactly the independent native material count at {@code startOffset}.
     * Each material is 580 bytes: 68 bytes colors + 512 bytes UTF-16LE texture path.
     * Native Fread copies all17 float fields; colour/alpha values are data, not
     * table terminators. Do not scan into geometry or cap by the name count.
     */
    private static List<ZoaMaterial> parseMaterialTable(ByteBuffer buf, byte[] data,
                                                         int startOffset, int materialCount) {
        List<ZoaMaterial> materials = new ArrayList<>();
        int off = startOffset;

        for (int i = 0; i < materialCount; i++) {

            // Diffuse RGBA at +0
            float dr = buf.getFloat(off);
            float dg = buf.getFloat(off + 4);
            float db = buf.getFloat(off + 8);
            float da = buf.getFloat(off + 12);

            // Ambient RGBA at +16
            float[] ambient = readFloats(buf, off + 16, 4);

            // Specular RGBA at +32
            float[] specular = readFloats(buf, off + 32, 4);

            // Emissive RGBA at +48
            float[] emissive = readFloats(buf, off + 48, 4);

            // Specular power at +64
            float specularPower = buf.getFloat(off + 64);

            // Texture path: native fixed512-byte UTF16 field, first NUL terminates
            // the string. Its contents/padding do not determine the table length.
            int texOff = off + MATERIAL_COLOR_SIZE;
            String texPath = readUtf16LE(data, texOff, MATERIAL_TEXTURE_SIZE);

            materials.add(new ZoaMaterial(i,
                    new float[]{dr, dg, db, da},
                    ambient, specular, emissive,
                    specularPower, texPath));
            off += MATERIAL_ENTRY_SIZE;
        }
        return materials;
    }

    // =========================================================================
    // Object section
    // =========================================================================

    /**
     * Result of parsing the object section, including the byte offset
     * immediately after the last parsed object (used to locate the second
     * material table and Kudiz/OBS section).
     */
    private static final class ObjectParseResult {
        final List<ZoaBone> bones;
        final int endOffset;

        ObjectParseResult(List<ZoaBone> bones, int endOffset) {
            this.bones = bones;
            this.endOffset = endOffset;
        }
    }

    /**
     * Parse all objects in the object section.
     * Native C31B70 consumes ONE record per name. The first byte is vertex
     * type, the second vertex format, not a combined3ds-Max class ID. Type1/2
     * mesh records have counted local names and24/32-byte vertices; type6
     * carries132 collision bytes after the common transform. No forward scan.
     *
     * @return result containing the parsed bones and the byte offset after the last object
     */
    private static ObjectParseResult parseObjects(ByteBuffer buf, byte[] data,
                                                   int startOffset, List<String> names,
                                                   int objectHeaderSize) {
        List<ZoaBone> bones = new ArrayList<>();
        int off = startOffset;
        int nObjects = names.size();
        for (int nameIdx = 0; nameIdx < nObjects; nameIdx++) {
            if ((long)off+objectHeaderSize+264>data.length)
                throw new IllegalArgumentException("Truncated native node "+nameIdx+" at "+off);
            int vertexType=Byte.toUnsignedInt(buf.get(off));
            int vertexFormat=Byte.toUnsignedInt(buf.get(off+1));
            // Native Load/Save: vertex type byte, node type byte, uint properties,
            // then (version>4) uint texture factor. The upper 16 bits of cls
            // These properties are not skinning/class flags.
            int sourceProperties=objectHeaderSize>=6?buf.getInt(off+2):0;
            int sourceTextureFactor=objectHeaderSize>=10?buf.getInt(off+6):0;

            // ---- Named object ----
            String name = (nameIdx < names.size()) ? names.get(nameIdx) : ("object_" + nameIdx);
            // The two integers after OffsetTM are node ID and parent ID, not
            // unused bytes. All 65 links in 0209 match the current native
            // CModel::LoadModel -> CNode::GetParentNode result exactly.
            int serializedNodeId = buf.getInt(off + objectHeaderSize + 232);
            int parentId = buf.getInt(off + objectHeaderSize + 236);
            // Native DLL 7f0a8a8a: LoadModel reader 10021B40 stores this ID
            // separately at CNodeCommon+9C and appends by read ordinal. Both
            // MakeHierachy 100142F0 and LinkNodes 10015CB0 index the node array
            // with parent +A0, never with that serialized ID. Exported IDs can
            // therefore have gaps/duplicates without changing parent identity.
            // REA ev_c0cd91fa194a339b9a5e34db0b2158c7dba106b3db5ec015dfab597607b7499f.
            if (parentId < -1 || parentId >= nObjects || parentId == nameIdx) {
                throw new IllegalArgumentException("Invalid source node hierarchy for "
                        + name + " at " + off + ": id=" + serializedNodeId
                        + ", expected=" + nameIdx + ", parent=" + parentId);
            }

            TransformBlock tr = parseTransforms(buf,off+objectHeaderSize);
            off+=objectHeaderSize+264;
            ZoaMesh mesh=null;
            if(vertexType==1||vertexType==2) {
                MeshParseResult parsed=parseMeshData(buf,data,off,vertexType==2,vertexFormat);
                mesh=parsed.mesh;off+=parsed.dataSize;
            } else if(vertexType==6) {
                if((long)off+132>data.length)throw new IllegalArgumentException("Truncated native collision payload "+name);
                off+=132;
            }
            bones.add(new ZoaBone(nameIdx,name,parentId,mesh==null?ZoaBone.CLASS_DUMMY:ZoaBone.CLASS_MESH,
                    vertexType==2,tr.localPos,tr.localQuat,tr.localScale,tr.localTM,tr.worldTM,tr.offsetTM,
                    mesh,sourceProperties,sourceTextureFactor,vertexFormat,tr.sourceBounds));
        }

        return new ObjectParseResult(bones, off);
    }

    // =========================================================================
    // Transform block (264 bytes after the 10-byte object header)
    // =========================================================================

    /**
     * Parsed transform data common to every named object.
     */
    private static final class TransformBlock {
        final float[] localTM;   // 16, literal bone-to-parent transform
        final float[] localPos;   // 3
        final float[] localQuat;  // 4 (xyzw)
        final float[] localScale; // 3
        final float[] worldTM;    // 16
        final float[] offsetTM;   // 16
        final SourceModelCommonBounds.Bounds sourceBounds;

        TransformBlock(float[] localPos, float[] localQuat, float[] localScale,
                       float[] localTM, float[] worldTM, float[] offsetTM,
                       SourceModelCommonBounds.Bounds sourceBounds) {
            this.localTM = localTM;
            this.localPos = localPos;
            this.localQuat = localQuat;
            this.localScale = localScale;
            this.worldTM = worldTM;
            this.offsetTM = offsetTM;
            this.sourceBounds=sourceBounds;
        }
    }

    /**
     * Parse the 264-byte transform block at the given offset.
     * Layout: 64B LocalTM, 12B Scale, 16B Quat, 12B Pos,
     *         64B WorldTM, 64B OffsetTM, i32 node ID, i32 parent ID,
     *         12B bboxMin, 12B bboxMax (native common+1AC..1C0).
     */
    private static TransformBlock parseTransforms(ByteBuffer buf, int off) {
        int p = off;
        float[] localTM = readFloats(buf, p, 16);
        p += 64;

        // localScale: vec3 (12 bytes)
        float[] localScale = readFloats(buf, p, 3);
        p += 12;

        // localQuat: vec4 (16 bytes, xyzw)
        float[] localQuat = readFloats(buf, p, 4);
        p += 16;

        // localPos: vec3 (12 bytes)
        float[] localPos = readFloats(buf, p, 3);
        p += 12;

        // worldTM: 4x4 floats (64 bytes)
        float[] worldTM = readFloats(buf, p, 16);
        p += 64;

        // offsetTM: 4x4 floats (64 bytes)
        float[] offsetTM = readFloats(buf, p, 16);
        // Node/parent IDs are consumed by parseObjects. BEBBA0 subsequently
        // transforms these literal serialized bounds, not render vertices.
        var bounds=SourceModelCommonBounds.Bounds.of(readFloats(buf,off+240,6));

        return new TransformBlock(localPos, localQuat, localScale, localTM, worldTM, offsetTM,bounds);
    }

    // =========================================================================
    // Mesh data
    // =========================================================================

    /**
     * Result of parsing mesh geometry data.
     */
    private static final class MeshParseResult {
        final ZoaMesh mesh;
        final int dataSize; // total bytes consumed by the mesh section

        MeshParseResult(ZoaMesh mesh, int dataSize) {
            this.mesh = mesh;
            this.dataSize = dataSize;
        }
    }

    /**
     * Parse mesh geometry starting at {@code off}.
     * Layout:
     * <pre>
     *   16B header: vertex_count, face_count, mat_group_count, local_name_count
     *   local_name_count * 256B UTF16 names
     *   vertex_count * (24B position/normal or32B position/normal/UV)
     *   face_count * 6B index buffer (3 * u16 each)
     *   mat_group_count * 12B material groups (u32 start_fv, u32 num_faces, u32 mat_id)
     * </pre>
     */
    private static MeshParseResult parseMeshData(ByteBuffer buf, byte[] data, int off,
                                                     boolean skinned,int vertexFormat) {
        if((long)off+MESH_HEADER_SIZE>data.length)throw new IllegalArgumentException("Truncated native mesh header at "+off);
        int facevertCount = buf.getInt(off);
        int faceCount = buf.getInt(off + 4);
        int matGroupCount = buf.getInt(off + 8);
        int localNameCount=buf.getInt(off+12);
        int stride=switch(vertexFormat){case 1->24;case 2->32;
            default->throw new IllegalArgumentException("Unsupported native vertex format "+vertexFormat+" at "+off);};
        long size=MESH_HEADER_SIZE+(long)localNameCount*256+(long)facevertCount*stride
                +(long)faceCount*6+(long)matGroupCount*12;
        if(facevertCount<0||faceCount<0||matGroupCount<0||localNameCount<0||size>Integer.MAX_VALUE
                ||(long)off+size>data.length)throw new IllegalArgumentException("Invalid/truncated native mesh counts at "+off);

        int p = off + MESH_HEADER_SIZE;
        var localNames=new ArrayList<String>();
        for(int i=0;i<localNameCount;i++){localNames.add(readUtf16LE(data,p,256));p+=256;}

        // ---- Vertex buffer ----
        ZoaVertex[] vertices = new ZoaVertex[facevertCount];
        for (int i = 0; i < facevertCount; i++) {
            float px = buf.getFloat(p);
            float py = buf.getFloat(p + 4);
            float pz = buf.getFloat(p + 8);
            float nx = buf.getFloat(p + 12);
            float ny = buf.getFloat(p + 16);
            float nz = buf.getFloat(p + 20);
            // Format1 has no UV data. Zero is an explicit host representation,
            // not a read of the following vertex/index bytes or invented mapping.
            float u  = stride==32?buf.getFloat(p+24):0;
            float v  = stride==32?buf.getFloat(p+28):0;
            vertices[i] = new ZoaVertex(px, py, pz, nx, ny, nz, u, v);
            p += stride;
        }

        // ---- Index buffer ----
        short[] indices = new short[faceCount * 3];
        for (int i = 0; i < faceCount * 3; i++) {
            indices[i] = buf.getShort(p);
            p += 2;
        }

        // ---- Material groups ----
        ZoaMesh.MaterialGroup[] matGroups = new ZoaMesh.MaterialGroup[matGroupCount];
        for (int g = 0; g < matGroupCount; g++) {
            int startFV = buf.getInt(p);
            int numFaces = buf.getInt(p + 4);
            int matId = buf.getInt(p + 8);
            matGroups[g] = new ZoaMesh.MaterialGroup(startFV, numFaces, matId);
            p += ZoaMesh.MaterialGroup.ENTRY_SIZE;
        }

        return new MeshParseResult(
                new ZoaMesh(vertices,indices,matGroups,skinned,stride,localNames),
                (int)size);
    }

    // =========================================================================
    // Low-level helpers
    // =========================================================================

    /** Read {@code count} little-endian floats starting at {@code off}. */
    private static float[] readFloats(ByteBuffer buf, int off, int count) {
        float[] out = new float[count];
        for (int i = 0; i < count; i++) {
            out[i] = buf.getFloat(off + i * 4);
        }
        return out;
    }

    /**
     * Read a null-terminated UTF-16LE string from {@code data[off..off+maxBytes)}.
     */
    private static String readUtf16LE(byte[] data, int off, int maxBytes) {
        // Find the first null terminator (pair of zero bytes on an even boundary)
        int end = off;
        int limit = off + maxBytes;
        while (end + 1 < limit) {
            int lo = data[end] & 0xFF;
            int hi = data[end + 1] & 0xFF;
            if (lo == 0 && hi == 0) break;
            end += 2;
        }
        int len = end - off;
        if (len <= 0) return "";
        return new String(data, off, len, StandardCharsets.UTF_16LE);
    }

}
