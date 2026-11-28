package dev.capsulearena.vfx;

import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/**
 * Parses original {@code .zfx} binary particle effect files into {@link ArenaEffectDef} instances.
 * <p>
 * ZFX is the binary serialization of ZOA engine's {@code CEffect} / {@code CEffectCommon} /
 * {@code CParticleEmitterCommon} data. The format is fully documented in
 * {@code RE-Analysis-Report/ZFX-FORMAT.md}.
 * <p>
 * Reference: {@code CEffect::LoadCommon @ 0x10035DC0} in {@code zoa_graphics.dll}.
 * <p>
 * All values are little-endian; floats are IEEE 754 single-precision.
 *
 * <h3>Format Summary</h3>
 * <pre>
 * 0x0000  10 bytes  Magic "ZOAEFFECT\0"
 * 0x000A   1 byte   Unknown byte (always 0)
 * 0x000B   1 byte   Version (1-5; original always 5)
 * 0x000C  52 bytes  Effect-level header (position, scale, rotation, bbox)
 * 0x0040  41 bytes  CEffectCommon flags
 * 0x0069   4 bytes  Effect-level size keyframe count
 * variable N*8      Effect-level size keyframes
 * variable  4 bytes Emitter count
 * variable  *       Per-emitter data (550 bytes fixed + variable keyframes)
 * variable  *       Version-dependent trailer
 * </pre>
 *
 * <h3>Per-emitter fixed block (550 bytes):</h3>
 * <pre>
 *  +0x000  4   EmitterType
 *  +0x004  32  TextureName
 *  +0x024  30  Boolean properties
 *  +0x042  64  Integer/float properties (16 x 4 bytes)
 *  +0x082  84  Vec3 properties (7 x 12 bytes)
 *  +0x0D6  64  Range properties (8 x 8 bytes)
 *  +0x116 240  RangeVector properties (10 x 24 bytes)
 *  +0x206  32  Color RGBA properties (2 x 16 bytes)
 *  Total = 36+30+64+84+64+240+32 = 550 bytes
 * </pre>
 */
public final class ZfxParser {

    private static final Logger LOGGER = LoggerFactory.getLogger(ZfxParser.class);

    private static final byte[] MAGIC = {
            'Z','O','A','E','F','F','E','C','T', 0
    };

    private ZfxParser() {}

    /**
     * Bytes the original loader leaves at their defaults for a ZFX that ends exactly before
     * the final emitter's subdivision count (0 when the file is not that case).
     * <p>
     * The loader (original client 0x00BFF5D0 LoadCommon, ZoaGraphics 0x10035DC0) never checks a
     * read: the pack readers copy only the bytes that exist, every keyframe count is zeroed
     * before it is read, emitter vectors start empty and the global-scale flag (+0x2C0) and
     * the effect trailer flags (+0x38/+0x39) default to 0. When the data ends at that
     * boundary and no mesh-type emitter (whose trailer defaults differ) is present, the
     * result equals reading zeros for the missing fields. Any other short file still fails.
     * The export generator applies the same rule.
     */
    static int nativeShortReadTail(byte[] raw, int version) {
        if (version < 1 || raw.length < 0x69 + 8) return 0;
        ByteBuffer b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        long position = 0x69;
        long effectKeys = Integer.toUnsignedLong(b.getInt((int) position));
        position += 4 + effectKeys * 8;
        if (position + 4 > raw.length) return 0;
        long emitterCount = Integer.toUnsignedLong(b.getInt((int) position));
        position += 4;
        boolean meshEmitter = false;
        for (long index = 0; index < emitterCount; index++) {
            long emitterStart = position;
            if (emitterStart + 550 > raw.length) return 0;
            meshEmitter |= b.getInt((int) emitterStart) == 2;
            position = emitterStart + 550;
            for (int stride : new int[]{8, 16, 8}) {
                if (position + 4 > raw.length) return 0;
                long count = Integer.toUnsignedLong(b.getInt((int) position));
                position += 4 + count * stride;
                if (position > raw.length) return 0;
            }
            if (index == emitterCount - 1 && position == raw.length) {
                if (version > 2 && meshEmitter) return 0;
                return 4 + (version > 4 ? 5 : 0) + (version > 1 ? 1 : 0) + (version > 3 ? 1 : 0);
            }
            if (position + 4 > raw.length) return 0;
            long count = Integer.toUnsignedLong(b.getInt((int) position));
            position += 4 + count * 4;
            if (version > 4) {
                if (position + 5 > raw.length) return 0;
                position += 1;
                long extra = Integer.toUnsignedLong(b.getInt((int) position));
                position += 4 + extra * 16;
            }
        }
        return 0;
    }

    // =========================================================================
    // Public entry point
    // =========================================================================

    /**
     * Parse a ZFX effect file from an input stream.
     *
     * @param stream     the raw byte stream of the {@code .zfx} file
     * @param sourcePath resource path for error messages (e.g. {@code "<root>/fxrs/NNNN.zfx"})
     * @return parsed {@link ArenaEffectDef}
     * @throws IOException if the magic is wrong, the data is truncated, or the format is invalid
     */
    public static ArenaEffectDef parse(InputStream stream, String sourcePath) throws IOException {
        byte[] raw = stream.readAllBytes();
        int shortTail = raw.length > 11 ? nativeShortReadTail(raw, raw[11] & 0xFF) : 0;
        if (shortTail > 0) raw = java.util.Arrays.copyOf(raw, raw.length + shortTail);
        ByteBuffer buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);

        // --- Magic (10 bytes: "ZOAEFFECT\0") ---
        for (int i = 0; i < 10; i++) {
            byte b = buf.get();
            if (b != MAGIC[i]) {
                throw new IOException("ZFX: bad magic at offset " + i
                        + " in '" + sourcePath + "' (got 0x"
                        + Integer.toHexString(b & 0xFF) + ")");
            }
        }

        // --- Unknown byte at 0x000A ---
        int unknownByte0A = buf.get() & 0xFF;

        // --- Version at 0x000B ---
        int version = buf.get() & 0xFF;
        LOGGER.debug("ZFX: parsing '{}' version={}", sourcePath, version);

        ArenaEffectDef.Builder effectBuilder = ArenaEffectDef.builder()
                .version(version)
                .unknownByte0A(unknownByte0A)
                .sourcePath(sourcePath);

        // =====================================================================
        // Effect-level header (0x000C, 52 bytes)
        // =====================================================================
        // this+0x148: initial emitter offset (12 bytes)
        float posX = buf.getFloat(), posY = buf.getFloat(), posZ = buf.getFloat();
        effectBuilder.position(new Vec3(posX, posY, posZ));

        // this+0x154: unknown float (4 bytes)
        float unk154 = buf.getFloat();
        effectBuilder.unknownFloat154(unk154);

        // this+0x130: serialized owner-position seed (12 bytes)
        float scX = buf.getFloat(), scY = buf.getFloat(), scZ = buf.getFloat();
        effectBuilder.scale(new Vec3(scX, scY, scZ));

        // this+0x13C: owner-motion vector (12 bytes), not Euler rotation
        float rotX = buf.getFloat(), rotY = buf.getFloat(), rotZ = buf.getFloat();
        effectBuilder.rotation(new Vec3(rotX, rotY, rotZ));

        // this+0x158: bounding box (12 bytes)
        float bbX = buf.getFloat(), bbY = buf.getFloat(), bbZ = buf.getFloat();
        effectBuilder.boundingBox(new Vec3(bbX, bbY, bbZ));

        // =====================================================================
        // CEffectCommon fields (0x0040, 41 bytes)
        // =====================================================================
        effectBuilder.effectFlag0C(buf.get() != 0);  // common+0x0C
        effectBuilder.effectFlag0D(buf.get() != 0);  // common+0x0D all-emitter auto reset
        effectBuilder.effectFlag0E(buf.get() != 0);  // common+0x0E
        effectBuilder.effectFlag0F(buf.get() != 0);  // common+0x0F
        effectBuilder.effectFlag10(buf.get() != 0);  // common+0x10

        // common+0x18: 6 floats
        float[] floats18 = new float[6];
        for (int i = 0; i < 6; i++) floats18[i] = buf.getFloat();
        effectBuilder.effectFloats18(floats18);

        // common+0x30: 2 floats
        float[] floats30 = new float[2];
        for (int i = 0; i < 2; i++) floats30[i] = buf.getFloat();
        effectBuilder.effectFloats30(floats30);

        // common+0x14: uint32 (4 bytes)
        effectBuilder.effectUint14(buf.getInt());

        // =====================================================================
        // Effect-level size keyframe vector (0x0069)
        // =====================================================================
        int effectSizeKeyframeCount = buf.getInt();
        for (int kfIdx = 0; kfIdx < effectSizeKeyframeCount; kfIdx++) {
            float relativeSize = buf.getFloat();
            float relativeTime = buf.getFloat();
            effectBuilder.addEffectSizeKeyframe(relativeTime, relativeSize);
        }

        // =====================================================================
        // Emitter count
        // =====================================================================
        int emitterCount = buf.getInt();
        LOGGER.debug("ZFX: '{}' has {} emitter(s)", sourcePath, emitterCount);

        // =====================================================================
        // Per-emitter data
        // =====================================================================
        for (int emIdx = 0; emIdx < emitterCount; emIdx++) {
            ArenaEmitterDef emDef = parseEmitter(buf, version, emIdx, sourcePath);
            effectBuilder.addEmitter(emDef);
        }

        // =====================================================================
        // Version-dependent trailer
        // =====================================================================

        // Version 2+: 1 byte CEffectCommon+0x38
        if (version > 1) {
            effectBuilder.trailerFlag38(buf.get() & 0xFF); // CEffectCommon+0x38 DetachOption
        }

        // Version 3+: mesh emitter extra data per MESH-type emitter
        if (version > 2) {
            // Re-iterate emitters to patch mesh data
            List<ArenaEmitterDef> emList = effectBuilder.emitters;
            for (int emIdx = 0; emIdx < emList.size(); emIdx++) {
                ArenaEmitterDef existing = emList.get(emIdx);
                if (existing.emitterType == ArenaEmitterDef.EmitterType.MESH) {
                    int mFlag0 = buf.get() & 0xFF;  // MeshEmitter+0x21C
                    int mFlag1 = buf.get() & 0xFF;  // MeshEmitter+0x21D
                    int mFlag2 = buf.get() & 0xFF;  // MeshEmitter+0x21E
                    String meshName = readFixedString(buf, 32);
                    // Rebuild emitter with mesh extra fields
                    // We use a fresh builder seeded from existing fields
                    emList.set(emIdx, rebuildWithMeshData(existing, mFlag0, mFlag1, mFlag2, meshName));
                }
            }
        }

        // Version 4+: 1 byte CEffectCommon+0x39
        if (version > 3) {
            effectBuilder.trailerFlag39(buf.get() & 0xFF); // CEffectCommon+0x39 GlobalOption
        }

        int remaining = buf.remaining();
        if (remaining > 0) {
            LOGGER.warn("ZFX: '{}' has {} unexpected trailing bytes", sourcePath, remaining);
        }

        return effectBuilder.build();
    }

    // =========================================================================
    // Per-emitter parser (550-byte fixed block + variable keyframes)
    // CEffect::LoadCommon emitter parsing @ 0x10035DC0 in zoa_graphics.dll
    // =========================================================================

    private static ArenaEmitterDef parseEmitter(ByteBuffer buf, int version,
                                                int emIdx, String sourcePath) throws IOException {
        ArenaEmitterDef.Builder b = ArenaEmitterDef.builder();

        int emitterStart = buf.position();

        // -------------------------------------------------------------------
        // Emitter header (36 bytes)
        // +0x000: EmitterType (int32)
        // +0x004: TextureName (32 bytes, null-terminated ASCII)
        // -------------------------------------------------------------------
        int emTypInt = buf.getInt();  // +0x000
        b.emitterType(ArenaEmitterDef.EmitterType.fromInt(emTypInt));

        String texName = readFixedString(buf, 32);  // +0x004
        b.textureName(texName);

        // -------------------------------------------------------------------
        // Boolean properties (30 bytes, +0x024)
        // See ZFX-FORMAT.md: "Boolean Properties" section
        // -------------------------------------------------------------------
        b.useColorScale(buf.get() != 0);           // +0x024 em+0x048
        b.bFadeIn(buf.get() != 0);                 // +0x025 em+0x07C
        b.bFadeOut(buf.get() != 0);                // +0x026 em+0x07D
        int startLocationShape2Value = buf.get() & 0xFF; // +0x027 em+0x0A0
        b.startLocationShape2(startLocationShape2Value);
        buf.get();                                 // +0x028 em+0x0A8
        b.autoDestroy(buf.get() != 0);             // +0x029 em+0x0A9
        b.autoReset(buf.get() != 0);               // +0x02A em+0x0AA
        buf.get();                                 // +0x02B em+0x0AB disable fogging
        b.respawnDeadParticles(buf.get() != 0);    // +0x02C em+0x0AC
        buf.get();                                 // +0x02D em+0x10C
        b.alphaTest(buf.get() != 0);               // +0x02E em+0x10D
        b.zTest(buf.get() != 0);                   // +0x02F em+0x10E
        b.zWrite(buf.get() != 0);                  // +0x030 em+0x10F
        b.dampRotation(buf.get() != 0);            // +0x031 em+0x110
        b.spinParticles(buf.get() != 0);           // +0x032 em+0x111
        b.uniformSize(buf.get() != 0);             // +0x033 em+0x1B0
        b.useRegularSizeScale(buf.get() != 0);     // +0x034 em+0x1B1
        b.useSizeScale(buf.get() != 0);            // +0x035 em+0x1B2
        b.automaticInitialSpawning(buf.get() != 0); // +0x036 em+0x1B3
        b.blendBetweenSubdivisions(buf.get() != 0); // +0x037 em+0x1BC
        b.useRandomSubdivision(buf.get() != 0);    // +0x038 em+0x1BD
        b.useSubdivisionScale(buf.get() != 0);     // +0x039 em+0x1BE
        b.unknown281(buf.get() & 0xFF);            // +0x03A em+0x281
        int drawStyleValue = buf.get() & 0xFF;     // +0x03B em+0x1BF
        b.unknown1BF(drawStyleValue);
        b.drawStyle(ArenaEmitterDef.DrawStyle.fromInt(drawStyleValue));
        int coordinateSystemValue = buf.get() & 0xFF; // +0x03C em+0x0A1
        b.coordinateSystem(ArenaEmitterDef.CoordinateSystem.fromInt(coordinateSystemValue));
        b.unknown0A2(buf.get() & 0xFF);            // +0x03D em+0x0A2
        b.startLocationShape(ArenaEmitterDef.LocationShape.fromInt(buf.get() & 0xFF)); // +0x03E em+0x0FC
        b.useRotationFrom(ArenaEmitterDef.RotationSource.fromInt(buf.get() & 0xFF)); // +0x03F em+0x112
        int velocityDirectionValue = buf.get() & 0xFF; // +0x040 em+0x230
        b.unknown230(velocityDirectionValue);
        b.getVelocityDirectionFrom(ArenaEmitterDef.VelocityDirection.fromInt(velocityDirectionValue));
        b.facingDirection(buf.get() & 0xFF);        // +0x041 em+0x280

        // -------------------------------------------------------------------
        // Integer/Float properties (16 x 4 bytes = 64 bytes, +0x042)
        // -------------------------------------------------------------------
        b.maxParticles(buf.getInt());              // +0x042 em+0x0A4 uint32
        b.alphaRef(buf.getInt());                  // +0x046 em+0x108 alpha ref
        b.subdivisionStart(buf.getInt());          // +0x04A em+0x1C0
        b.subdivisionEnd(buf.getInt());            // +0x04E em+0x1C4
        b.textureUSubdivisions(buf.getInt());      // +0x052 em+0x1C8
        b.textureVSubdivisions(buf.getInt());      // +0x056 em+0x1CC
        b.colorScaleRepeats(buf.getFloat());       // +0x05A em+0x044
        b.fadeInEndTime(buf.getFloat());           // +0x05E em+0x074
        b.fadeOutStartTime(buf.getFloat());        // +0x062 em+0x078
        float sizeRepeats = buf.getFloat();         // +0x066 em+0x194
        b.sizeScaleRepeats(sizeRepeats).unknown194(sizeRepeats);
        b.initialParticlesPerSecond(buf.getFloat()); // +0x06A em+0x1B4
        b.particlesPerSecond(buf.getFloat());      // +0x06E em+0x1B8
        b.unknown1F0(buf.getFloat());              // +0x072 em+0x1F0
        b.secondsBeforeInactive(buf.getFloat());   // +0x076 em+0x1F4
        b.relativeWarmupTime(buf.getFloat());      // +0x07A em+0x278
        b.warmupTicksPerSecond(buf.getFloat());    // +0x07E em+0x27C

        // -------------------------------------------------------------------
        // Vec3 properties (7 x 12 bytes = 84 bytes, +0x082)
        // -------------------------------------------------------------------
        // +0x082 RotationOffset storage (em+0x120), NOT a spawn box.
        b.rotationOffsetRaw(readVec3(buf));

        // +0x08E Acceleration (em+0x020)
        b.acceleration(readVec3(buf));

        // +0x09A StartLocationOffset (em+0x0C0)
        b.startLocationOffset(readVec3(buf));

        // +0x0A6 Unknown_114 (em+0x114)
        b.unknown114(readVec3(buf));

        // +0x0B2 SpinCCWorCW sign-flip probabilities (em+0x12C)
        Vec3 spinCcwOrCw = readVec3(buf);
        float[] spinCcwOrCwValues = new float[]{(float)spinCcwOrCw.x, (float)spinCcwOrCw.y, (float)spinCcwOrCw.z};
        b.spinCcwOrCw(spinCcwOrCwValues);
        b.colorMultiplierRange12C(spinCcwOrCwValues);

        // +0x0BE Unknown_234 (em+0x234)
        b.unknown234(readVec3(buf));

        // +0x0CA Unknown_284 directional (em+0x284)
        b.unknown284(readVec3(buf));

        // -------------------------------------------------------------------
        // Range properties (8 x 8 bytes = 64 bytes, +0x0D6)
        // Each: { float min, float max }
        // -------------------------------------------------------------------
        b.initialDelayMin(buf.getFloat()); b.initialDelayMax(buf.getFloat());  // +0x0D6 em+0x1F8
        b.initialTimeMin(buf.getFloat());  b.initialTimeMax(buf.getFloat());   // +0x0DE em+0x200
        b.lifetimeMin(buf.getFloat());     b.lifetimeMax(buf.getFloat());      // +0x0E6 em+0x208
        b.unknownRange228(buf.getFloat(),  buf.getFloat());                    // +0x0EE em+0x228
        b.unknownRange240(buf.getFloat(),  buf.getFloat());                    // +0x0F6 em+0x240
        b.autoResetTime(buf.getFloat(),    buf.getFloat());                    // +0x0FE em+0x0B0
        b.fadeOutFactor(buf.getFloat(),    buf.getFloat());                    // +0x106 em+0x0B8
        b.opacity(buf.getFloat(),          buf.getFloat());                    // +0x10E em+0x100

        // -------------------------------------------------------------------
        // RangeVector properties (10 x 24 bytes = 240 bytes, +0x116)
        // Each: { float xMin, xMax, yMin, yMax, zMin, zMax }
        // -------------------------------------------------------------------
        // +0x116 ColorMultiplierRange (em+0x02C), confirmed by exported getter.
        b.colorMultiplierRange(readRangeVec3(buf));

        // +0x12E StartLocationPolarRange (em+0x0CC), legacy raw field name.
        b.colorRangeCc(readRangeVec3(buf));

        // +0x146 StartLocationRange (em+0x0E4), legacy raw field name.
        b.colorRangeE4(readRangeVec3(buf));

        // +0x15E SpinsPerSecondRange (em+0x138)
        float[] spinsPerSecRange = readRangeVec3(buf);
        b.spinsPerSecRange(spinsPerSecRange[0], spinsPerSecRange[1], spinsPerSecRange[2], spinsPerSecRange[3], spinsPerSecRange[4], spinsPerSecRange[5]);

        // +0x176 StartSpinRange (em+0x150)
        float[] spinRange = readRangeVec3(buf);
        b.startSpinRange(spinRange[0], spinRange[1], spinRange[2], spinRange[3], spinRange[4], spinRange[5]);

        // +0x18E Unknown_168 (em+0x168)
        b.unknownRangeVec168(readRangeVec3(buf));

        // +0x1A6 StartSizeRange (em+0x198)
        float[] sizeRange = readRangeVec3(buf);
        b.startSizeRange(sizeRange[0], sizeRange[1], sizeRange[2], sizeRange[3], sizeRange[4], sizeRange[5]);

        // +0x1BE ColorMultiplierRange_210 (em+0x210)
        b.colorMultiplierRange210(readRangeVec3(buf));

        // +0x1D6 StartVelocityRange (em+0x248); retain raw alias for compatibility.
        float[] velocityRange = readRangeVec3(buf);
        b.startVelocityRange(velocityRange[0], velocityRange[1], velocityRange[2], velocityRange[3], velocityRange[4], velocityRange[5]);
        b.revolutionRange(velocityRange);

        // +0x1EE VelocityLossRange (em+0x260) — per-axis velocity drag
        b.velocityLossRange(readRangeVec3(buf));

        // -------------------------------------------------------------------
        // Color properties (2 x 16 bytes = 32 bytes, +0x206)
        // Each: { float r, float g, float b, float a }
        // -------------------------------------------------------------------
        // +0x206 ColorMultiplier_A / start color (em+0x080) — particle color at birth
        float startR = buf.getFloat(), startG = buf.getFloat(), startB = buf.getFloat(), startA = buf.getFloat();
        b.colorA(startR, startG, startB, startA);

        // +0x216 ColorMultiplier_B / end color (em+0x090) — particle color at death
        float endR = buf.getFloat(), endG = buf.getFloat(), endB = buf.getFloat(), endA = buf.getFloat();
        b.colorB(endR, endG, endB, endA);

        // Verify we read exactly 550 bytes of fixed data
        int fixedBytesRead = buf.position() - emitterStart;
        if (fixedBytesRead != 550) {
            throw new IOException("ZFX: emitter " + emIdx + " fixed block = " + fixedBytesRead
                    + " bytes (expected 550) in '" + sourcePath + "'");
        }

        // -------------------------------------------------------------------
        // Variable-length keyframe vectors (immediately after fixed block)
        // -------------------------------------------------------------------

        // 1. ColorScale timing entries (em+0x050, 8 bytes/entry).
        // The original update path reads relative time from the second float.
        int colorTimeCount = buf.getInt();
        float[] colorTimes = new float[colorTimeCount];
        for (int kfIdx = 0; kfIdx < colorTimeCount; kfIdx++) {
            buf.getFloat();
            colorTimes[kfIdx] = buf.getFloat();
        }

        // 2. ColorScale RGBA vectors (em+0x064, 16 bytes/entry).
        // Observed original files store these color keyframe channels in byte space.
        int colorVectorCount = buf.getInt();
        float[][] colorVectors = new float[colorVectorCount][4];
        for (int kfIdx = 0; kfIdx < colorVectorCount; kfIdx++) {
            colorVectors[kfIdx][0] = sourceKeyframeColor(buf.getFloat());
            colorVectors[kfIdx][1] = sourceKeyframeColor(buf.getFloat());
            colorVectors[kfIdx][2] = sourceKeyframeColor(buf.getFloat());
            colorVectors[kfIdx][3] = sourceKeyframeColor(buf.getFloat());
        }
        if (colorTimeCount != colorVectorCount) {
            LOGGER.warn("ZFX: emitter {} color timing/vector count mismatch {}/{} in '{}'",
                    emIdx, colorTimeCount, colorVectorCount, sourcePath);
        }
        int colorKeyframeCount = Math.min(colorTimeCount, colorVectorCount);
        for (int kfIdx = 0; kfIdx < colorKeyframeCount; kfIdx++) {
            float[] color = colorVectors[kfIdx];
            b.addSourceColorKeyframe(colorTimes[kfIdx], color[0], color[1], color[2], color[3]);
        }

        // 3. SizeScale keyframes (em+0x184, 8 bytes/entry: {relativeSize, relativeTime})
        int sizeKeyframeCount = buf.getInt();
        for (int kfIdx = 0; kfIdx < sizeKeyframeCount; kfIdx++) {
            float relativeSize = buf.getFloat();
            float relativeTime = buf.getFloat();
            b.addSizeKeyframe(relativeTime, relativeSize);
        }

        // 4. SubdivisionScale keyframes (em+0x1D4, 4 bytes/entry: {scale})
        int subdivisionKeyframeCount = buf.getInt();
        for (int kfIdx = 0; kfIdx < subdivisionKeyframeCount; kfIdx++) {
            b.addSubdivisionScaleKeyframe(buf.getFloat());
        }

        // -------------------------------------------------------------------
        // Version 5+ extra per-emitter data (version > 4)
        // em+0x2C0: bGlobalScale (1 byte)
        // uint32 count + N * 16-byte {vec3, scalar} entries
        // -------------------------------------------------------------------
        if (version > 4) {
            b.globalScale(buf.get() != 0);  // em+0x2C0
            int extraKeyframeCount = buf.getInt();
            for (int kfIdx = 0; kfIdx < extraKeyframeCount; kfIdx++) {
                float extraX = buf.getFloat();
                float extraY = buf.getFloat();
                float extraZ = buf.getFloat();
                float extraScalar = buf.getFloat();
                b.addExtraKeyframe(extraX, extraY, extraZ, extraScalar);
            }
        }

        return b.build();
    }

    // =========================================================================
    // Mesh emitter rebuild (v3+ trailer data)
    // Called after initial emitter parse to inject mesh-specific fields
    // =========================================================================

    /**
     * Rebuild an existing emitter definition with mesh-specific extra fields injected.
     * <p>
     * In ZFX v3+, mesh emitter data (model name and flags) is stored in a separate
     * trailer section after all emitters, not inline. This method clones the already-parsed
     * emitter and patches in the mesh fields. The rebuild is necessary because
     * {@link ArenaEmitterDef} is immutable.
     *
     * @param src       the previously parsed emitter definition to clone
     * @param flag0     MeshEmitter+0x21C flag
     * @param flag1     MeshEmitter+0x21D flag
     * @param flag2     MeshEmitter+0x21E flag
     * @param modelName 32-char mesh model filename from the trailer
     * @return a new {@link ArenaEmitterDef} identical to {@code src} but with mesh fields set
     */
    private static ArenaEmitterDef rebuildWithMeshData(ArenaEmitterDef src,
                                                       int flag0, int flag1, int flag2,
                                                       String modelName) {
        // Clone all fields from existing def with mesh overrides injected.
        // This is done by re-creating via builder since ArenaEmitterDef is immutable.
        // We seed every field from the existing instance.
        ArenaEmitterDef.Builder b = ArenaEmitterDef.builder()
                .emitterType(src.emitterType)
                .textureName(src.textureName)
                .drawStyle(src.drawStyle)
                .startLocationShape(src.startLocationShape)
                .startLocationShape2(src.startLocationShape2)
                .maxParticles(src.maxParticles)
                .lifetimeMin(src.lifetimeMin).lifetimeMax(src.lifetimeMax).lifetimeValue(src.lifetimeValue)
                .automaticInitialSpawning(src.automaticInitialSpawning)
                .initialParticlesPerSecond(src.initialParticlesPerSecond)
                .particlesPerSecond(src.particlesPerSecond)
                .initialDelayMin(src.initialDelayMin).initialDelayMax(src.initialDelayMax)
                .initialTimeMin(src.initialTimeMin).initialTimeMax(src.initialTimeMax)
                .startSizeRange(src.startSizeXMin, src.startSizeXMax,
                        src.startSizeYMin, src.startSizeYMax,
                        src.startSizeZMin, src.startSizeZMax)
                .sizeScaleRepeats(src.sizeScaleRepeats)
                .colorScaleRepeats(src.colorScaleRepeats)
                .colorMultiplierRange(src.colorMultiplierRange)
                .acceleration(src.acceleration)
                .startLocationOffset(src.startLocationOffset)
                .rotationOffsetRaw(src.startLocationRange)
                .startVelocityRange(src.startVelXMin, src.startVelXMax,
                        src.startVelYMin, src.startVelYMax,
                        src.startVelZMin, src.startVelZMax)
                .colorA(src.colorAr, src.colorAg, src.colorAb, src.colorAa)
                .colorB(src.colorBr, src.colorBg, src.colorBb, src.colorBa)
                .colorRangeCc(src.colorRangeCc).colorRangeE4(src.colorRangeE4)
                .fadeInEndTime(src.fadeInEndTime).fadeOutStartTime(src.fadeOutStartTime)
                .fadeInFactor(src.fadeInFactorMin, src.fadeInFactorMax)
                .fadeOutFactor(src.fadeOutFactorMin, src.fadeOutFactorMax)
                .opacity(src.opacityMin, src.opacityMax)
                .startSpinRange(src.startSpinXMin, src.startSpinXMax,
                        src.startSpinYMin, src.startSpinYMax,
                        src.startSpinZMin, src.startSpinZMax)
                .spinsPerSecRange(src.spinsPerSecXMin, src.spinsPerSecXMax,
                        src.spinsPerSecYMin, src.spinsPerSecYMax,
                        src.spinsPerSecZMin, src.spinsPerSecZMax)
                .spinsPerSecondXMin2(src.spinsPerSecondXMin2).spinsPerSecondXMax2(src.spinsPerSecondXMax2)
                .spinsPerSecondYMin2(src.spinsPerSecondYMin2).spinsPerSecondYMax2(src.spinsPerSecondYMax2)
                .spinCCWOrCW(src.spinCCWOrCW)
                .autoDestroy(src.autoDestroy).autoReset(src.autoReset)
                .respawnDeadParticles(src.respawnDeadParticles)
                .alphaTest(src.alphaTest).alphaRef(src.alphaRef).zTest(src.zTest)
                .zWrite(src.zWrite).dampRotation(src.dampRotation)
                .useSizeScale(src.useSizeScale).useColorScale(src.useColorScale)
                .uniformSize(src.uniformSize).spinParticles(src.spinParticles)
                .bFadeIn(src.bFadeIn).bFadeOut(src.bFadeOut)
                .useRegularSizeScale(src.useRegularSizeScale).useSizeScaleVec(src.useSizeScaleVec)
                .coordinateSystem(src.coordinateSystem).useRotationFrom(src.useRotationFrom)
                .getVelocityDirectionFrom(src.getVelocityDirectionFrom)
                .blendBetweenSubdivisions(src.blendBetweenSubdivisions)
                .useRandomSubdivision(src.useRandomSubdivision)
                .useSubdivisionScale(src.useSubdivisionScale)
                .subdivisionStart(src.subdivisionStart).subdivisionEnd(src.subdivisionEnd)
                .textureUSubdivisions(src.textureUSubdivisions)
                .textureVSubdivisions(src.textureVSubdivisions)
                .revolutionRange(src.revolutionRange)
                .unknown194(src.unknown194).particlesPerSecond(src.particlesPerSecond)
                .unknown1F0(src.unknown1F0).unknown1F4(src.unknown1F4)
                .unknown278(src.unknown278).unknown27C(src.unknown27C)
                .unknownRange228(src.unknownRangeMin228, src.unknownRangeMax228)
                .unknownRange240(src.unknownRangeMin240, src.unknownRangeMax240)
                .unknown114(src.unknown114).unknown234(src.unknown234).unknown284(src.unknown284)
                .unknownRangeVec168(src.unknownRangeVec168)
                .colorMultiplierRange210(src.colorMultiplierRange210)
                .velocityLossRange(src.velocityLossRange)
                .spinCcwOrCw(src.spinCcwOrCw)
                .colorMultiplierRange12C(src.colorMultiplierRange12C)
                .unknown1BF(src.unknown1BF).unknown0A2(src.unknown0A2).unknown0FC(src.unknown0FC)
                .unknown112TextureU(src.unknown112TextureU).unknown230(src.unknown230)
                .facingDirection(src.facingDirection.value).unknown281(src.unknown281)
                .globalScale(src.globalScale)
                // Mesh-specific override
                .meshModelName(modelName).meshFlag0(flag0).meshFlag1(flag1).meshFlag2(flag2);

        // Re-add all keyframe lists
        for (ArenaEmitterDef.SizeKeyframe kf : src.sizeScaleKeyframes)
            b.addSizeKeyframe(kf.time(), kf.scale());
        for (ArenaEmitterDef.ColorKeyframe kf : src.colorScaleKeyframes)
            b.addSourceColorKeyframe(kf.time(), kf.sourceR(), kf.sourceG(), kf.sourceB(), kf.sourceAlpha());
        for (ArenaEmitterDef.RevolutionKeyframe kf : src.revolutionScaleKeyframes)
            b.addRevolutionKeyframe(kf.time(), kf.scale());
        for (float s : src.subdivisionScaleKeyframes)
            b.addSubdivisionScaleKeyframe(s);
        for (ArenaEmitterDef.ExtraKeyframe kf : src.extraKeyframes)
            b.addExtraKeyframe(kf.x(), kf.y(), kf.z(), kf.scalar());

        return b.build();
    }

    // =========================================================================
    // ByteBuffer helpers
    // =========================================================================

    /**
     * Read a null-terminated ASCII string from a fixed-size byte buffer.
     * The buffer is always advanced by exactly {@code length} bytes regardless of the
     * null position (matching the ZFX format's fixed-size string fields).
     */
    private static String readFixedString(ByteBuffer buf, int length) {
        byte[] bytes = new byte[length];
        buf.get(bytes);
        int nullPos = 0;
        while (nullPos < length && bytes[nullPos] != 0) nullPos++;
        return new String(bytes, 0, nullPos, java.nio.charset.StandardCharsets.US_ASCII);
    }

    /** Read a D3DXVECTOR3 as a Minecraft {@link Vec3}. */
    private static Vec3 readVec3(ByteBuffer buf) {
        float x = buf.getFloat();
        float y = buf.getFloat();
        float z = buf.getFloat();
        return new Vec3(x, y, z);
    }

    /** Preserve literal byte-space values; never infer a normalized colour from magnitude. */
    private static float sourceKeyframeColor(float value) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("non-finite source colour key");
        }
        return value;
    }

    /**
     * Read a FloatRangeVec3 as a 6-element float array.
     * Format: { xMin, xMax, yMin, yMax, zMin, zMax }
     */
    private static float[] readRangeVec3(ByteBuffer buf) {
        float[] v = new float[6];
        for (int i = 0; i < 6; i++) v[i] = buf.getFloat();
        return v;
    }

}
