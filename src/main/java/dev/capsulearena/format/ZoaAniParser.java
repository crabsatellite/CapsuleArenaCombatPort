package dev.capsulearena.format;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Binary parser for ZOA engine .ani animation files.
 * <p>
 * Format structure:
 * <pre>
 *   Header (13 bytes):
 *     [0x00..0x03] Magic: "ZOA\0"
 *     [0x04]       u8  version (typically 3)
 *     [0x05..0x08] u32 terminal frame N (AnimationEnd)
 *     [0x09..0x0C] u32 bone_count (read here as the u32 at 0x08 = bone_count * 256,
 *                  valid because the terminal frame stays below 2^24)
 *
 *   Name Table (bone_count * 256 bytes):
 *     Each bone: 256 bytes, UTF-16LE null-terminated, zero-padded.
 *
 *   Per-Bone Data (repeated bone_count times):
 *     Rest Pose (168 bytes = 42 floats):
 *       LocalTM    (64 bytes, 4x4 matrix)
 *       LocalScale (12 bytes, xyz)
 *       LocalQuat  (16 bytes, xyzw)
 *       LocalPos   (12 bytes, xyz)
 *       WorldTM    (64 bytes, 4x4 matrix)
 *
 *     Keyframe Counts (12 bytes): u32 scale, u32 rotation, u32 position
 *
 *     Scale Keys     (n * 16 bytes): u32 frame_desc + 3 floats
 *     Rotation Keys  (n * 20 bytes): u32 frame_desc + 4 floats
 *     Position Keys  (n * 16 bytes): u32 frame_desc + 3 floats
 *
 *   Frame descriptor: u32 = start_frame | (end_frame &lt;&lt; 16)
 * </pre>
 */
public final class ZoaAniParser {
    private static final ThreadLocal<long[]> CALLS=ThreadLocal.withInitial(()->new long[1]);
    /** Counts actual raw decoder entries on this thread, including rejected inputs. */
    public static long decoderCallsOnThisThread(){return CALLS.get()[0];}

    private static final byte[] MAGIC = { 'Z', 'O', 'A', 0 };
    private static final int HEADER_SIZE = 13;
    private static final int NAME_ENTRY_SIZE = 256;
    private static final int REST_POSE_SIZE = 168;  // 42 floats
    private static final int KEY_COUNTS_SIZE = 12;
    private static final int MAX_KEYS_PER_BONE = 2000;

    private ZoaAniParser() {}

    /**
     * Parse a .ani file from raw bytes.
     *
     * @param data     raw file bytes
     * @param filename file name for diagnostics
     * @return parsed animation file
     * @throws IllegalArgumentException on format errors
     */
    public static ZoaAniFile parse(byte[] data, String filename) {
        CALLS.get()[0]++;
        if (data.length < HEADER_SIZE) {
            throw new IllegalArgumentException(
                    filename + ": file too small (" + data.length + " bytes, need " + HEADER_SIZE + ")");
        }

        // Validate magic
        for (int i = 0; i < 4; i++) {
            if (data[i] != MAGIC[i]) {
                throw new IllegalArgumentException(
                        filename + ": bad magic (expected ZOA\\0)");
            }
        }

        ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);

        int version = Byte.toUnsignedInt(buf.get(4));
        // The original reader (ZoaGraphics CZoaBinaryReader::ReadAnimationBinary 0x100224C0)
        // reads bytes 5..8 as one int32 into CModelAniCommon+0x28 and bytes 9..12 as the
        // bone count; the writer 0x100217F0 mirrors it and CModel::Animate 0x10016E70
        // ends or loops a clip when its frame reaches that value. Clips of 256 frames or
        // more set byte 6, which a single-byte read would cut by 256 frames.
        int numFrames = buf.getInt(5);
        if (numFrames < 0 || (numFrames >>> 24) != 0) {
            throw new IllegalArgumentException(filename + ": terminal frame out of range: " + numFrames);
        }
        int nameTableSize = buf.getInt(8);

        if (nameTableSize % NAME_ENTRY_SIZE != 0) {
            throw new IllegalArgumentException(
                    filename + ": name_table_size " + nameTableSize + " not divisible by " + NAME_ENTRY_SIZE);
        }

        int boneCount = nameTableSize / NAME_ENTRY_SIZE;

        if (data.length < HEADER_SIZE + nameTableSize) {
            throw new IllegalArgumentException(
                    filename + ": file too small for " + boneCount + " bone names");
        }

        // Read bone names (UTF-16LE, 256 bytes each)
        String[] names = new String[boneCount];
        for (int i = 0; i < boneCount; i++) {
            int nameOffset = HEADER_SIZE + i * NAME_ENTRY_SIZE;
            names[i] = SourceAniLayout.name(data, nameOffset);
        }

        // Parse per-bone data
        int dataStart = HEADER_SIZE + nameTableSize;
        buf.position(dataStart);

        List<ZoaAniFile.AniBone> bones = new ArrayList<>();

        for (int boneIdx = 0; boneIdx < boneCount; boneIdx++) {
            if (buf.remaining() < REST_POSE_SIZE + KEY_COUNTS_SIZE) {
                throw new IllegalArgumentException(
                        filename + ": bone " + boneIdx + " '" + names[boneIdx] +
                        "': insufficient data (need " + (REST_POSE_SIZE + KEY_COUNTS_SIZE) +
                        ", have " + buf.remaining() + ")");
            }

            // Read LocalTM (16 floats = 64 bytes) - needed for hierarchy detection
            float[] restLocalTM = new float[16];
            for (int j = 0; j < 16; j++) restLocalTM[j] = buf.getFloat();

            // Read LocalScale (3 floats)
            float[] restScale = new float[3];
            for (int j = 0; j < 3; j++) restScale[j] = buf.getFloat();

            // Read LocalQuat (4 floats: x, y, z, w)
            float[] restQuat = new float[4];
            for (int j = 0; j < 4; j++) restQuat[j] = buf.getFloat();

            // Read LocalPos (3 floats)
            float[] restPos = new float[3];
            for (int j = 0; j < 3; j++) restPos[j] = buf.getFloat();

            // Read WorldTM (16 floats = 64 bytes)
            float[] restWorldTM = new float[16];
            for (int j = 0; j < 16; j++) restWorldTM[j] = buf.getFloat();

            // Read key counts
            int nScale = buf.getInt();
            int nRot = buf.getInt();
            int nPos = buf.getInt();

            if (nScale > MAX_KEYS_PER_BONE || nRot > MAX_KEYS_PER_BONE || nPos > MAX_KEYS_PER_BONE) {
                throw new IllegalArgumentException(
                        filename + ": bone " + boneIdx + " '" + names[boneIdx] +
                        "': unreasonable key counts (s=" + nScale + ", r=" + nRot + ", p=" + nPos + ")");
            }

            // Read scale keyframes (16 bytes each: u32 frame_desc + 3 floats)
            List<ZoaAniFile.AniKeyframe> scaleKeys = new ArrayList<>(nScale);
            for (int k = 0; k < nScale; k++) {
                int fd = buf.getInt();
                int start = fd & 0xFFFF;
                int end = (fd >>> 16) & 0xFFFF;
                float[] vals = new float[] { buf.getFloat(), buf.getFloat(), buf.getFloat() };
                scaleKeys.add(new ZoaAniFile.AniKeyframe(start, end, vals));
            }

            // Read rotation keyframes (20 bytes each: u32 frame_desc + 4 floats)
            List<ZoaAniFile.AniKeyframe> rotKeys = new ArrayList<>(nRot);
            for (int k = 0; k < nRot; k++) {
                int fd = buf.getInt();
                int start = fd & 0xFFFF;
                int end = (fd >>> 16) & 0xFFFF;
                float[] vals = new float[] {
                        buf.getFloat(), buf.getFloat(), buf.getFloat(), buf.getFloat()
                };
                rotKeys.add(new ZoaAniFile.AniKeyframe(start, end, vals));
            }

            // Read position keyframes (16 bytes each: u32 frame_desc + 3 floats)
            List<ZoaAniFile.AniKeyframe> posKeys = new ArrayList<>(nPos);
            for (int k = 0; k < nPos; k++) {
                int fd = buf.getInt();
                int start = fd & 0xFFFF;
                int end = (fd >>> 16) & 0xFFFF;
                float[] vals = new float[] { buf.getFloat(), buf.getFloat(), buf.getFloat() };
                posKeys.add(new ZoaAniFile.AniKeyframe(start, end, vals));
            }

            bones.add(new ZoaAniFile.AniBone(
                    boneIdx, names[boneIdx],
                    restLocalTM, restWorldTM, restScale, restQuat, restPos,
                    scaleKeys, rotKeys, posKeys));
        }

        return new ZoaAniFile(version, numFrames, bones, filename);
    }

}
