package dev.capsulearena.vfx;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable definition for a complete ZFX particle effect, deserialized from a {@code .zfx} file.
 * <p>
 * Maps to the top-level {@code CEffect} + {@code CEffectCommon} data structures.
 * Contains an ordered list of {@link ArenaEmitterDef} instances, one per emitter block in the file,
 * plus effect-level transform and flag data from the 52-byte header and 41-byte CEffectCommon block.
 * <p>
 * Loaded by {@link ZfxParser} and consumed by {@link ArenaEffectManager} to instantiate
 * {@link ArenaEffect} runtime instances.
 *
 * @see ZfxParser
 * @see ArenaEffect
 */
public final class ArenaEffectDef {

    // =========================================================================
    // Effect-level transform (ZFX header 0x000C – 0x003F, 52 bytes)
    // All observed original files have these as zero; effects use emitter-local coords.
    // =========================================================================

    /** Initial CEffect+0x148 emitter offset (ZFX 0x000C); not the owning world position. */
    public final Vec3 position;

    /** Serialized CEffect+0x130 owner-position seed (ZFX 0x001C); all packaged values are zero. */
    public final Vec3 scale;

    /** CEffect+0x13C owner-motion vector consumed as {@code owner + motion * birthTime}; not Euler rotation. */
    public final Vec3 rotation;

    /** Effect bounding box hint (CEffect this+0x158, ZFX 0x0034, 12 bytes). */
    public final Vec3 boundingBox;

    /** Unknown float at CEffect this+0x154, ZFX 0x0018. Always 0 in observed files. */
    public final float unknownFloat154;

    // =========================================================================
    // CEffectCommon flags (ZFX 0x0040 – 0x0068, 41 bytes)
    // All observed original files have these as zero/false.
    // =========================================================================

    /** CEffectCommon+0x0C — unknown bool flag. */
    public final boolean effectFlag0C;
    /** CEffectCommon+0x0D — unknown bool flag. */
    public final boolean effectFlag0D;
    /** Native all-emitter auto-reset controller at CEffectCommon+0x0D. */
    public final boolean sourceAutoResetAllEmitters;
    /** CEffectCommon+0x0E — unknown bool flag. */
    public final boolean effectFlag0E;
    /** CEffectCommon+0x0F — unknown bool flag. */
    public final boolean effectFlag0F;
    /** CEffectCommon+0x10 — unknown bool flag. */
    public final boolean effectFlag10;

    /** CEffectCommon+0x18, 6 x float (purpose unclear, always 0 in samples). */
    public final float[] effectFloats18;  // 6 floats
    /** Global-reset emitter-offset RangeVector at common+0x18. */
    public final float[] sourceAutoResetEmitterOffsetRange;

    /** CEffectCommon+0x30, 2 x float (purpose unclear, always 0 in samples). */
    public final float[] effectFloats30;  // 2 floats
    /** Global-reset countdown range at common+0x30. */
    public final float[] sourceAutoResetTimeRange;

    /** CEffectCommon+0x14, uint32 (detach option? always 0 in samples). */
    public final int effectUint14;

    // =========================================================================
    // Effect-level size keyframes (ZFX 0x0069, count + N*8 bytes)
    // All observed original files have count = 0.
    // =========================================================================

    /**
     * Effect-level size scale keyframes.
     * Each entry: {float relativeTime, float relativeSize}.
     * In practice always empty for original files.
     */
    public final List<float[]> effectSizeKeyframes;

    // =========================================================================
    // Version-dependent trailer flags (after all emitters)
    // =========================================================================

    /** Version 2+ trailer: CEffectCommon+0x38 (detach/global flag). Present when version > 1. */
    public final int trailerFlag38;
    /** Native CEffectCommon DetachOption at +0x38. */
    public final int detachOption;

    /**
     * Version 4+ trailer: CEffectCommon+0x39.
     * Controls how CEffect/CSpriteEmitter combine owner world transforms with
     * particle coordinates. Values 0/1 render through the owner world matrix;
     * value 2 updates particles through their local matrix and renders them
     * without the owner world transform.
     */
    public final int trailerFlag39;
    /** Native CEffectCommon GlobalOption at +0x39. */
    public final int globalOption;

    // =========================================================================
    // ZFX format metadata
    // =========================================================================

    /** ZFX format version (1–5). All original client files are version 5. */
    public final int version;

    /** Unknown byte at ZFX offset 0x000A (always 0 in observed files). */
    public final int unknownByte0A;

    // =========================================================================
    // Emitter definitions
    // =========================================================================

    /**
     * Ordered list of emitter definitions, matching the order in the ZFX file.
     * Immutable.
     */
    public final List<ArenaEmitterDef> emitters;

    // =========================================================================
    // Source path (for debugging/reload)
    // =========================================================================

    /** The resource path this def was loaded from (e.g. {@code "<root>/fxrs/NNNN.zfx"}). */
    public final String sourcePath;

    // =========================================================================
    // Constructor (package-private, constructed by ZfxParser)
    // =========================================================================

    ArenaEffectDef(Builder b) {
        this.position = b.position;
        this.scale = b.scale;
        this.rotation = b.rotation;
        this.boundingBox = b.boundingBox;
        this.unknownFloat154 = b.unknownFloat154;
        this.effectFlag0C = b.effectFlag0C;
        this.effectFlag0D = b.effectFlag0D;
        this.sourceAutoResetAllEmitters = b.effectFlag0D;
        this.effectFlag0E = b.effectFlag0E;
        this.effectFlag0F = b.effectFlag0F;
        this.effectFlag10 = b.effectFlag10;
        this.effectFloats18 = b.effectFloats18;
        this.sourceAutoResetEmitterOffsetRange = b.effectFloats18;
        this.effectFloats30 = b.effectFloats30;
        this.sourceAutoResetTimeRange = b.effectFloats30;
        this.effectUint14 = b.effectUint14;
        this.effectSizeKeyframes = Collections.unmodifiableList(new ArrayList<>(b.effectSizeKeyframes));
        this.trailerFlag38 = b.trailerFlag38;
        this.trailerFlag39 = b.trailerFlag39;
        this.detachOption = b.trailerFlag38;
        this.globalOption = b.trailerFlag39;
        this.version = b.version;
        this.unknownByte0A = b.unknownByte0A;
        this.emitters = Collections.unmodifiableList(new ArrayList<>(b.emitters));
        this.sourcePath = b.sourcePath;
    }

    // =========================================================================
    // Convenience accessors
    // =========================================================================

    /** Number of emitters in this effect. */
    public int emitterCount() {
        return emitters.size();
    }

    /**
     * True if any emitter in this effect has {@code autoDestroy = true}.
     * When all such emitters are done, the effect instance can be removed.
     */
    public boolean anyAutoDestroy() {
        for (ArenaEmitterDef em : emitters) {
            if (em.autoDestroy) return true;
        }
        return false;
    }

    /**
     * True if ALL emitters in this effect have {@code autoDestroy = true}.
     */
    public boolean allAutoDestroy() {
        for (ArenaEmitterDef em : emitters) {
            if (!em.autoDestroy) return false;
        }
        return !emitters.isEmpty();
    }

    /**
     * True when CSpriteEmitter::RenderCallback applies
     * translation(-effectOrigin) * ownerWorldMatrix before drawing sprites.
     */
    public boolean usesEffectTransformForSpriteRender() {
        return trailerFlag39 != 2;
    }

    /**
     * True when CParticleEmitter transforms birth/update vectors through the
     * effect-local particle matrix instead of leaving sprite render to the owner
     * world transform.
     */
    public boolean bakesParticleTransformAtSpawn() {
        return trailerFlag39 == 2;
    }

    @Override
    public String toString() {
        return "ArenaEffectDef[v=" + version + ", emitters=" + emitters.size()
                + ", src='" + sourcePath + "']";
    }

    // =========================================================================
    // Builder (package-private, used by ZfxParser)
    // =========================================================================

    static Builder builder() {
        return new Builder();
    }

    static final class Builder {
        Vec3 position = Vec3.ZERO;
        Vec3 scale = new Vec3(1, 1, 1);
        Vec3 rotation = Vec3.ZERO;
        Vec3 boundingBox = Vec3.ZERO;
        float unknownFloat154 = 0f;
        boolean effectFlag0C = false, effectFlag0D = false, effectFlag0E = false;
        boolean effectFlag0F = false, effectFlag10 = false;
        float[] effectFloats18 = new float[6];
        float[] effectFloats30 = new float[2];
        int effectUint14 = 0;
        final List<float[]> effectSizeKeyframes = new ArrayList<>();
        int trailerFlag38 = 0;
        int trailerFlag39 = 0;
        int version = 5;
        int unknownByte0A = 0;
        final List<ArenaEmitterDef> emitters = new ArrayList<>();
        String sourcePath = "";

        private Builder() {}

        Builder position(Vec3 v)            { position = v; return this; }
        Builder scale(Vec3 v)               { scale = v; return this; }
        Builder rotation(Vec3 v)            { rotation = v; return this; }
        Builder boundingBox(Vec3 v)         { boundingBox = v; return this; }
        Builder unknownFloat154(float v)    { unknownFloat154 = v; return this; }
        Builder effectFlag0C(boolean v)     { effectFlag0C = v; return this; }
        Builder effectFlag0D(boolean v)     { effectFlag0D = v; return this; }
        Builder effectFlag0E(boolean v)     { effectFlag0E = v; return this; }
        Builder effectFlag0F(boolean v)     { effectFlag0F = v; return this; }
        Builder effectFlag10(boolean v)     { effectFlag10 = v; return this; }
        Builder effectFloats18(float[] v)   { effectFloats18 = v; return this; }
        Builder effectFloats30(float[] v)   { effectFloats30 = v; return this; }
        Builder effectUint14(int v)         { effectUint14 = v; return this; }
        Builder trailerFlag38(int v)        { trailerFlag38 = v; return this; }
        Builder trailerFlag39(int v)        { trailerFlag39 = v; return this; }
        Builder version(int v)              { version = v; return this; }
        Builder unknownByte0A(int v)        { unknownByte0A = v; return this; }
        Builder sourcePath(String v)        { sourcePath = v; return this; }

        Builder addEffectSizeKeyframe(float time, float size) {
            effectSizeKeyframes.add(new float[]{time, size});
            return this;
        }

        Builder addEmitter(ArenaEmitterDef emitter) {
            emitters.add(emitter);
            return this;
        }

        ArenaEffectDef build() {
            return new ArenaEffectDef(this);
        }
    }
}
