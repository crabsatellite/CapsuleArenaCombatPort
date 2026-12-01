package dev.capsulearena.vfx;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable definition for a single particle emitter, deserialized from a ZFX binary file.
 * <p>
 * Maps 1:1 to {@code CParticleEmitterCommon} (0x2C4 bytes in ZOA engine memory).
 * All field names and enum values are sourced from the original decompiled ZFX property
 * descriptor tables at {@code zoa_graphics/chunk_012.c:4178} and the
 * {@code CEffect::LoadCommon} serialization path at {@code zoa_graphics/chunk_003.c:12186}.
 * <p>
 * Use {@link Builder} (via {@link ZfxParser}) to construct instances.
 */
public final class ArenaEmitterDef {

    // =========================================================================
    // Enums (from CEffect::LoadText property tables, chunk_012.c)
    // =========================================================================

    /**
     * Emitter geometry type (em+0x000 in CParticleEmitterCommon).
     * Values from ZFX file offset +0x000 of emitter block.
     */
    public enum EmitterType {
        GENERIC(0),  // CParticleEmitter base
        SPRITE(1),   // CSpriteEmitter
        MESH(2);     // CMeshEmitter

        public final int value;
        EmitterType(int v) { this.value = v; }

        public static EmitterType fromInt(int v) {
            for (EmitterType t : values()) if (t.value == v) return t;
            return GENERIC;
        }
    }

    /**
     * Particle blend mode (em+0x1BF in CParticleEmitterCommon).
     * PTDS_* enum from UE2-derived naming in the original source.
     * Values 0-6 match CSpriteEmitter::Render switch (chunk_003.c) and ZFX text parser.
     */
    public enum DrawStyle {
        REGULAR(0),           // PTDS_Regular - opaque, no blend (SRC=ONE, DST=ZERO)
        ALPHA_BLEND(1),       // PTDS_AlphaBlend (SRC=SRC_ALPHA, DST=ONE_MINUS_SRC_ALPHA)
        MODULATED(2),         // PTDS_Modulated (SRC=DST_COLOR, DST=SRC_COLOR)
        TRANSLUCENT(3),       // PTDS_Translucent - additive (SRC=ONE, DST=ONE)
        ALPHA_MODULATE(4),    // PTDS_AlphaModulate_MightNotFogCorrectly (SRC=ONE, DST=ONE_MINUS_SRC_ALPHA)
        DARKEN(5),            // PTDS_Darken (SRC=ZERO, DST=ONE_MINUS_SRC_COLOR)
        BRIGHTEN(6);          // PTDS_Brighten (SRC=ONE, DST=ONE_MINUS_SRC_COLOR)

        public final int value;
        DrawStyle(int v) { this.value = v; }

        public static DrawStyle fromInt(int v) {
            for (DrawStyle s : values()) if (s.value == v) return s;
            return REGULAR;
        }
    }

    /**
     * Spawn volume shape (em+0x0FC, ZFX file offset +0x03E).
     * PTLS_* enum.
     */
    public enum LocationShape {
        BOX(0),        // PTLS_Box — axis-aligned box volume
        SPHERE(1),     // PTLS_Sphere — random direction * random radius
        POLAR(2),      // PTLS_Polar — spherical coordinates (random theta/phi)
        SPHERE_XZ(3),  // PTLS_Sphere constrained to XZ plane (SpawnParticle switch case 3)
        SPHERE_YZ(4),  // PTLS_Sphere constrained to YZ plane (SpawnParticle switch case 4)
        SPHERE_XY(5);  // PTLS_Sphere constrained to XY plane (SpawnParticle switch case 5)

        public final int value;
        LocationShape(int v) { this.value = v; }

        public static LocationShape fromInt(int v) {
            for (LocationShape s : values()) if (s.value == v) return s;
            return BOX;
        }
    }

    /**
     * Coordinate system for particle simulation (em+0x0A1, ZFX file offset +0x03C).
     * PTCS_* enum values from the text parser: 0=Independent, 1=Relative, 2=Absolute.
     */
    public enum CoordinateSystem {
        INDEPENDENT(0),  // PTCS_Independent
        RELATIVE(1),     // PTCS_Relative
        ABSOLUTE(2);     // PTCS_Absolute

        public final int value;
        CoordinateSystem(int v) { this.value = v; }

        public static CoordinateSystem fromInt(int v) {
            for (CoordinateSystem c : values()) if (c.value == v) return c;
            return RELATIVE;
        }
    }

    /**
     * Velocity direction mode (em+0x230, ZFX file offset +0x040).
     * PTVD_* enum.
     */
    public enum VelocityDirection {
        NONE(0),                         // PTVD_None — no velocity direction modification
        START_POSITION_AND_OWNER(1),     // PTVD_StartPositionAndOwner — radial away from emitter
        OWNER_AND_START_POSITION(2),     // PTVD_OwnerAndStartPosition — toward emitter center
        ADD_RADIAL(3);                   // PTVD_AddRadial — add random-magnitude radial component

        public final int value;
        VelocityDirection(int v) { this.value = v; }

        public static VelocityDirection fromInt(int v) {
            for (VelocityDirection d : values()) if (d.value == v) return d;
            return NONE;
        }
    }

    /**
     * Original rotation selector (common+0x112, serialized emitter+0x03F).
     * All four branches in the pinned native binary construct identity frames;
     * the enum label alone does not authorize adding an actor/normal rotation.
     */
    public enum RotationSource {
        NONE(0),   // PTRS_None
        ACTOR(1),  // PTRS_Actor
        OFFSET(2), // PTRS_Offset
        NORMAL(3); // PTRS_Normal; preserve the 18 authored occurrences

        public final int value;
        RotationSource(int v) { this.value = v; }

        public static RotationSource fromInt(int v) {
            for (RotationSource r : values()) if (r.value == v) return r;
            throw new IllegalArgumentException("unsupported source particle rotation mode: " + v);
        }
    }

    // =========================================================================
    // Keyframe data structs
    // =========================================================================

    /**
     * A single entry from the SizeScale keyframe vector.
     * ZFX stores 8 bytes per entry as { float relativeSize, float relativeTime }.
     */
    public record SizeKeyframe(float time, float scale) {}

    /**
     * A single color keyframe paired from original ColorScale timing data and RGBA vector data.
     */
    public record ColorKeyframe(float time, float r, float g, float b, float alpha,
                                float sourceR, float sourceG, float sourceB, float sourceAlpha) {
        /** Compatibility for explicitly authored normalized controller profiles. */
        public ColorKeyframe(float time, float r, float g, float b, float alpha) {
            this(time, r, g, b, alpha, r * 255, g * 255, b * 255, alpha * 255);
        }
    }

    /**
     * A single entry from the RevolutionScale keyframe vector (em+0x184 in struct).
     * ZFX: 8 bytes per entry { float relativeTime, float relativeScale }.
     */
    public record RevolutionKeyframe(float time, float scale) {}

    /**
     * Version 5 extra keyframe (em+0x2B4 vector): 16 bytes { vec3 xyz, float scalar }.
     * Purpose unclear from decompile but faithfully preserved.
     */
    public record ExtraKeyframe(float x, float y, float z, float scalar) {}

    // =========================================================================
    // Fields — all final, set via Builder
    // =========================================================================

    // --- Core identity (ZFX emitter header, offset +0x000) ---
    /** Emitter geometry type (em+0x000). */
    public final EmitterType emitterType;

    /** Texture filename, 32-char null-terminated ASCII from ZFX (em+0x004). */
    public final String textureName;

    // --- Blend/draw properties (ZFX boolean block, offset +0x02D) ---
    /** Particle blend mode (em+0x10C). */
    public final DrawStyle drawStyle;

    /** D3DRS_ALPHAREF byte threshold used when alphaTest is true (em+0x108). */
    public final int alphaRef;

    // --- Spawn volume (ZFX boolean block, offset +0x027, +0x03E) ---
    /** Primary spawn volume shape (em+0x0FC). */
    public final LocationShape startLocationShape;
    /** Preserved byte at em+0x0A0. */
    public final int startLocationShape2;

    // --- Particle count and rate ---
    /** Maximum live particles in circular buffer (em+0x0A4, ZFX offset +0x042). */
    public final int maxParticles;

    // --- Lifetime (ZFX range block, offset +0x0E6) ---
    /** Minimum particle lifetime in seconds (em+0x208, LifetimeRange.min). */
    public final float lifetimeMin;
    /** Maximum particle lifetime in seconds (em+0x208, LifetimeRange.max). */
    public final float lifetimeMax;

    /** Legacy single lifetime value for hand-authored definitions; ZFX uses lifetimeMin/lifetimeMax. */
    public final float lifetimeValue;
    /** If true, initial spawning uses maxParticles / average lifetime (em+0x1B3). */
    public final boolean automaticInitialSpawning;
    /** Initial spawn rate before the high-water mark reaches maxParticles (em+0x1B4). */
    public final float initialParticlesPerSecond;
    /** Sustain spawn rate after the high-water mark reaches maxParticles (em+0x1B8). */
    public final float particlesPerSecond;

    // --- Spawn delay (ZFX range block, offset +0x0D6, +0x0DE) ---
    /** Initial delay range min (em+0x1F8). */
    public final float initialDelayMin;
    /** Initial delay range max (em+0x1F8). */
    public final float initialDelayMax;
    /** Initial time range min (em+0x200). */
    public final float initialTimeMin;
    /** Initial time range max (em+0x200). */
    public final float initialTimeMax;

    // --- Size (ZFX range-vector block, offset +0x1A6) ---
    /** Start size range: { xMin, xMax, yMin, yMax, zMin, zMax } (em+0x198). */
    public final float startSizeXMin, startSizeXMax;
    public final float startSizeYMin, startSizeYMax;
    public final float startSizeZMin, startSizeZMax;

    /** SizeScaleRepeats — controls repeat period of size scale keyframes (em+0x194). */
    public final float sizeScaleRepeats;
    /** Native CParticleEmitterCommon+0x44, distinct from size repeats at +0x194. */
    public final float colorScaleRepeats;

    // --- Dynamics (ZFX vector3 block, offset +0x08E) ---
    /** Per-frame constant acceleration in model space (em+0x020). */
    public final Vec3 acceleration;

    /** Spawn location offset from emitter origin (em+0x0C0, ZFX offset +0x09A). */
    public final Vec3 startLocationOffset;

    /** Legacy raw rotation-offset storage at +0x120 / ZFX +0x082, not a spawn box. */
    public final Vec3 startLocationRange;

    // --- Velocity (ZFX range-vector block, offset +0x1D6) ---
    /** Start velocity range: { xMin, xMax, yMin, yMax, zMin, zMax } (em+0x248). */
    public final float startVelXMin, startVelXMax;
    public final float startVelYMin, startVelYMax;
    public final float startVelZMin, startVelZMax;

    // --- Color (ZFX color block, offset +0x206, +0x216) ---
    /** Fade-in RGBA factors (em+0x080), not birth color. */
    public final float colorAr, colorAg, colorAb, colorAa;
    /** Fade-out RGBA factors (em+0x090), not an end-color keyframe. */
    public final float colorBr, colorBg, colorBb, colorBa;

    /** Legacy field name: native StartLocationPolarRange at +0xCC. */
    public final float[] colorRangeCc;  // 6 floats
    /** Legacy field name: native StartLocationRange at +0xE4, six box bounds. */
    public final float[] colorRangeE4;  // 6 floats
    /** Native +0x2C: per-particle RGB multiplier range, not velocity. */
    public final float[] colorMultiplierRange;

    // --- Fade (ZFX float block, offset +0x05E, +0x062; range block +0x0FE, +0x106) ---
    /** Time at which fade-in ends (em+0x074). */
    public final float fadeInEndTime;
    /** Time at which fade-out begins (em+0x078). */
    public final float fadeOutStartTime;
    /** Whether fade-in is enabled (em+0x07C, m_bFadeIn). */
    public final boolean bFadeIn;
    /** Whether fade-out is enabled (em+0x07D, m_bFadeOut). */
    public final boolean bFadeOut;
    /** Legacy field name: native AutoResetTimeRange at +0xB0. */
    public final float fadeInFactorMin, fadeInFactorMax;
    /** Legacy field name: native SphereRadiusRange at +0xB8. */
    public final float fadeOutFactorMin, fadeOutFactorMax;
    /** Legacy "opacity" name: sampled then inverted into particle+0x78 when nonzero. */
    public final float opacityMin, opacityMax;

    // --- Spin (ZFX range-vector block, offset +0x15E, +0x176) ---
    /** Start spin range: { xMin, xMax, yMin, yMax, zMin, zMax } (em+0x150). */
    public final float startSpinXMin, startSpinXMax;
    public final float startSpinYMin, startSpinYMax;
    public final float startSpinZMin, startSpinZMax;

    /** Spins-per-second range: { xMin, xMax, yMin, yMax, zMin, zMax } (em+0x138). */
    public final float spinsPerSecXMin, spinsPerSecXMax;
    public final float spinsPerSecYMin, spinsPerSecYMax;
    public final float spinsPerSecZMin, spinsPerSecZMax;

    /** Reserved spin scalar preserved for hand-authored definitions. */
    public final float spinsPerSecondXMin2;
    /** Reserved spin scalar preserved for hand-authored definitions. */
    public final float spinsPerSecondXMax2;
    /** Reserved spin scalar preserved for hand-authored definitions. */
    public final float spinsPerSecondYMin2;
    /** Reserved spin scalar preserved for hand-authored definitions. */
    public final float spinsPerSecondYMax2;

    /** Legacy spin-direction scalar retained for existing hand-authored definitions. */
    public final int spinCCWOrCW;

    // --- Behavior flags (ZFX boolean block, various offsets) ---
    /** If true, emitter and its effect auto-destroy when all particles die (em+0x0A9). */
    public final boolean autoDestroy;
    /** If true, automatically reset/respawn emitter when done (em+0x0A9). */
    public final boolean autoReset;
    /** If true, respawn dead particles (em+0x0AA). */
    public final boolean respawnDeadParticles;
    /** If true, discard sprite fragments below alphaRef (em+0x10D). */
    public final boolean alphaTest;
    /** If true, depth-test particles against the scene depth buffer (em+0x10E). */
    public final boolean zTest;
    /** If true, particle rendering writes depth (em+0x10F). */
    public final boolean zWrite;
    /** If true, apply damped rotation mode (em+0x110). */
    public final boolean dampRotation;
    /** If true, use per-particle size scaling via SizeScale keyframes (em+0x1B2). */
    public final boolean useSizeScale;
    /** If true, use color scale keyframes (em+0x048). */
    public final boolean useColorScale;
    /** If true, apply uniform (isotropic) size scaling (em+0x1B0). */
    public final boolean uniformSize;
    /** If true, particles spin (em+0x111). */
    public final boolean spinParticles;
    /** If true, use revolution keyframes (em+0x07C). */
    public final boolean useRevolution;
    /** If true, use revolution scale keyframes (em+0x07D). */
    public final boolean useRevolutionScale;
    /** Under +1B2, select inverse absolute-age size 1/(age+1), not keyframes (+1B1). */
    public final boolean useRegularSizeScale;
    /** If true, use size scale vector (em+0x1BD). */
    public final boolean useSizeScaleVec;

    // --- Coordinate system ---
    /** Particle simulation coordinate system (em+0x0A1). */
    public final CoordinateSystem coordinateSystem;

    /** Rotation source (em+0x112). */
    public final RotationSource useRotationFrom;

    /** Velocity direction mode (em+0x230). */
    public final VelocityDirection getVelocityDirectionFrom;

    // --- Texture subdivision (ZFX bool block, offsets +0x02E..+0x041) ---
    public final boolean blendBetweenSubdivisions;
    public final boolean useRandomSubdivision;
    public final boolean useSubdivisionScale;
    public final int subdivisionStart;
    public final int subdivisionEnd;
    public final int textureUSubdivisions;
    public final int textureVSubdivisions;

    // --- Revolution (ZFX range-vector block, offset +0x1D6) ---
    /** Revolution range: { xMin, xMax, yMin, yMax, zMin, zMax } (em+0x248). */
    public final float[] revolutionRange;  // 6 floats

    /**
     * Billboard facing mode (em+0x280).
     * Determines how particle quads are oriented relative to the camera.
     */
    public enum FacingDirection {
        FACE_CAMERA(0),
        FACE_CAMERA_X(1),
        FACE_CAMERA_Y(2),
        FACE_CAMERA_Z(3),
        FACING_4(4),
        FACING_5(5),
        FACING_6(6);

        public final int value;
        FacingDirection(int v) { this.value = v; }

        public static FacingDirection fromInt(int v) {
            for (FacingDirection f : values()) if (f.value == v) return f;
            return FACE_CAMERA;
        }
    }

    // --- Miscellaneous raw fields preserved for completeness ---
    public final float unknown194;
    /** Legacy raw alias for {@link #particlesPerSecond}. */
    public final float unknown1B8;
    public final float unknown1F0;
    public final float unknown1F4;
    public final float unknown278;
    public final float unknown27C;
    /** Native SecondsBeforeInactive at common+0x1F4; zero for the packaged corpus. */
    public final float secondsBeforeInactive;
    /** Native RelativeWarmupTime at common+0x278. */
    public final float relativeWarmupTime;
    /** Native WarmupTicksPerSecond at common+0x27C. */
    public final float warmupTicksPerSecond;
    /** Native AutoResetTimeRange at common+0xB0; legacy fadeInFactor aliases remain below. */
    public final float autoResetTimeMin, autoResetTimeMax;
    public final float unknownRangeMin228, unknownRangeMax228;
    public final float unknownRangeMin240, unknownRangeMax240;
    public final Vec3 unknown114;
    public final Vec3 unknown234;
    public final Vec3 unknown284;
    public final float[] unknownRangeVec168;  // 6 floats
    public final float[] colorMultiplierRange210;  // 6 floats
    /** Velocity loss (drag) range per axis: { xMin, xMax, yMin, yMax, zMin, zMax } (em+0x260). */
    public final float[] velocityLossRange;  // 6 floats
    /** SpinCCWorCW sign-flip probabilities per axis (em+0x12C). */
    public final float[] spinCcwOrCw;
    /** Legacy alias for the em+0x12C vector kept for existing copy paths. */
    public final float[] colorMultiplierRange12C;
    public final int unknown1BF;
    public final int unknown0A2;
    public final int unknown0FC;
    public final int unknown112TextureU;  // duplicate of textureUSubdivisions at em+0x112
    public final int unknown230;
    /** Billboard facing direction mode (em+0x280). */
    public final FacingDirection facingDirection;
    public final int unknown281;

    // --- V5 extra fields (version > 4) ---
    /** True if this emitter uses global scale (em+0x2C0, v5+). */
    /** Native +2C0 enables vec3 size keys: replaces scalar with base size * XYZ. */
    public final boolean globalScale;

    // --- Mesh emitter extra (v3+, only when emitterType == MESH) ---
    /** Model filename (32-char, em+0x294, v3+ only). */
    public final String meshModelName;
    public final int meshFlag0;  // em+0x290
    public final int meshFlag1;  // em+0x291
    public final int meshFlag2;  // em+0x292

    // --- Keyframe vectors ---
    /** SizeScale keyframes. Binary order is normalized to { time, scale }. */
    public final List<SizeKeyframe> sizeScaleKeyframes;

    /** ColorScale keyframes paired from original timing and RGBA vectors. */
    public final List<ColorKeyframe> colorScaleKeyframes;

    /** RevolutionScale keyframes (em+0x184 vector). Each entry: { time, scale }. */
    public final List<RevolutionKeyframe> revolutionScaleKeyframes;

    /** SubdivisionScale keyframes (em+0x1D4 vector). Each entry: { scale } as float. */
    public final List<Float> subdivisionScaleKeyframes;
    private final float[] cachedSubdivisionScaleArray;

    /** V5 extra keyframes (em+0x2B4 vector). Each entry: { x, y, z, scalar }. */
    public final List<ExtraKeyframe> extraKeyframes;

    // =========================================================================
    // Private constructor — use Builder
    // =========================================================================

    private ArenaEmitterDef(Builder b) {
        this.emitterType = b.emitterType;
        this.textureName = b.textureName;
        this.drawStyle = b.drawStyle;
        this.alphaRef = b.alphaRef;
        this.startLocationShape = b.startLocationShape;
        this.startLocationShape2 = b.startLocationShape2;
        this.maxParticles = b.maxParticles;
        this.lifetimeMin = b.lifetimeMin;
        this.lifetimeMax = b.lifetimeMax;
        this.lifetimeValue = b.lifetimeValue;
        this.automaticInitialSpawning = b.automaticInitialSpawning;
        this.initialParticlesPerSecond = b.initialParticlesPerSecond;
        this.particlesPerSecond = b.particlesPerSecond;
        this.initialDelayMin = b.initialDelayMin;
        this.initialDelayMax = b.initialDelayMax;
        this.initialTimeMin = b.initialTimeMin;
        this.initialTimeMax = b.initialTimeMax;
        this.startSizeXMin = b.startSizeXMin;
        this.startSizeXMax = b.startSizeXMax;
        this.startSizeYMin = b.startSizeYMin;
        this.startSizeYMax = b.startSizeYMax;
        this.startSizeZMin = b.startSizeZMin;
        this.startSizeZMax = b.startSizeZMax;
        this.sizeScaleRepeats = b.sizeScaleRepeats;
        this.colorScaleRepeats = b.colorScaleRepeats;
        this.acceleration = b.acceleration;
        this.startLocationOffset = b.startLocationOffset;
        this.startLocationRange = b.startLocationRange;
        this.startVelXMin = b.startVelXMin;
        this.startVelXMax = b.startVelXMax;
        this.startVelYMin = b.startVelYMin;
        this.startVelYMax = b.startVelYMax;
        this.startVelZMin = b.startVelZMin;
        this.startVelZMax = b.startVelZMax;
        this.colorAr = b.colorAr;
        this.colorAg = b.colorAg;
        this.colorAb = b.colorAb;
        this.colorAa = b.colorAa;
        this.colorBr = b.colorBr;
        this.colorBg = b.colorBg;
        this.colorBb = b.colorBb;
        this.colorBa = b.colorBa;
        this.colorRangeCc = b.colorRangeCc;
        this.colorRangeE4 = b.colorRangeE4;
        this.colorMultiplierRange = b.colorMultiplierRange;
        this.fadeInEndTime = b.fadeInEndTime;
        this.fadeOutStartTime = b.fadeOutStartTime;
        this.bFadeIn = b.bFadeIn;
        this.bFadeOut = b.bFadeOut;
        this.fadeInFactorMin = b.fadeInFactorMin;
        this.fadeInFactorMax = b.fadeInFactorMax;
        this.fadeOutFactorMin = b.fadeOutFactorMin;
        this.fadeOutFactorMax = b.fadeOutFactorMax;
        this.opacityMin = b.opacityMin;
        this.opacityMax = b.opacityMax;
        this.startSpinXMin = b.startSpinXMin;
        this.startSpinXMax = b.startSpinXMax;
        this.startSpinYMin = b.startSpinYMin;
        this.startSpinYMax = b.startSpinYMax;
        this.startSpinZMin = b.startSpinZMin;
        this.startSpinZMax = b.startSpinZMax;
        this.spinsPerSecXMin = b.spinsPerSecXMin;
        this.spinsPerSecXMax = b.spinsPerSecXMax;
        this.spinsPerSecYMin = b.spinsPerSecYMin;
        this.spinsPerSecYMax = b.spinsPerSecYMax;
        this.spinsPerSecZMin = b.spinsPerSecZMin;
        this.spinsPerSecZMax = b.spinsPerSecZMax;
        this.spinsPerSecondXMin2 = b.spinsPerSecondXMin2;
        this.spinsPerSecondXMax2 = b.spinsPerSecondXMax2;
        this.spinsPerSecondYMin2 = b.spinsPerSecondYMin2;
        this.spinsPerSecondYMax2 = b.spinsPerSecondYMax2;
        this.spinCCWOrCW = b.spinCCWOrCW;
        this.autoDestroy = b.autoDestroy;
        this.autoReset = b.autoReset;
        this.respawnDeadParticles = b.respawnDeadParticles;
        this.alphaTest = b.alphaTest;
        this.zTest = b.zTest;
        this.zWrite = b.zWrite;
        this.dampRotation = b.dampRotation;
        this.useSizeScale = b.useSizeScale;
        this.useColorScale = b.useColorScale;
        this.uniformSize = b.uniformSize;
        this.spinParticles = b.spinParticles;
        this.useRevolution = b.useRevolution;
        this.useRevolutionScale = b.useRevolutionScale;
        this.useRegularSizeScale = b.useRegularSizeScale;
        this.useSizeScaleVec = b.useSizeScaleVec;
        this.coordinateSystem = b.coordinateSystem;
        this.useRotationFrom = b.useRotationFrom;
        this.getVelocityDirectionFrom = b.getVelocityDirectionFrom;
        this.blendBetweenSubdivisions = b.blendBetweenSubdivisions;
        this.useRandomSubdivision = b.useRandomSubdivision;
        this.useSubdivisionScale = b.useSubdivisionScale;
        this.subdivisionStart = b.subdivisionStart;
        this.subdivisionEnd = b.subdivisionEnd;
        this.textureUSubdivisions = b.textureUSubdivisions;
        this.textureVSubdivisions = b.textureVSubdivisions;
        this.revolutionRange = b.revolutionRange;
        this.unknown194 = b.unknown194;
        this.unknown1B8 = b.particlesPerSecond;
        this.unknown1F0 = b.unknown1F0;
        this.unknown1F4 = b.unknown1F4;
        this.unknown278 = b.unknown278;
        this.unknown27C = b.unknown27C;
        this.secondsBeforeInactive = b.unknown1F4;
        this.relativeWarmupTime = b.unknown278;
        this.warmupTicksPerSecond = b.unknown27C;
        this.autoResetTimeMin = b.fadeInFactorMin;
        this.autoResetTimeMax = b.fadeInFactorMax;
        this.unknownRangeMin228 = b.unknownRangeMin228;
        this.unknownRangeMax228 = b.unknownRangeMax228;
        this.unknownRangeMin240 = b.unknownRangeMin240;
        this.unknownRangeMax240 = b.unknownRangeMax240;
        this.unknown114 = b.unknown114;
        this.unknown234 = b.unknown234;
        this.unknown284 = b.unknown284;
        this.unknownRangeVec168 = b.unknownRangeVec168;
        this.colorMultiplierRange210 = b.colorMultiplierRange210;
        this.velocityLossRange = b.velocityLossRange;
        this.spinCcwOrCw = b.spinCcwOrCw;
        this.colorMultiplierRange12C = b.colorMultiplierRange12C;
        this.unknown1BF = b.unknown1BF;
        this.unknown0A2 = b.unknown0A2;
        this.unknown0FC = b.unknown0FC;
        this.unknown112TextureU = b.unknown112TextureU;
        this.unknown230 = b.unknown230;
        this.facingDirection = FacingDirection.fromInt(b.facingDirection);
        this.unknown281 = b.unknown281;
        this.globalScale = b.globalScale;
        this.meshModelName = b.meshModelName;
        this.meshFlag0 = b.meshFlag0;
        this.meshFlag1 = b.meshFlag1;
        this.meshFlag2 = b.meshFlag2;
        this.sizeScaleKeyframes = Collections.unmodifiableList(new ArrayList<>(b.sizeScaleKeyframes));
        this.colorScaleKeyframes = Collections.unmodifiableList(new ArrayList<>(b.colorScaleKeyframes));
        this.revolutionScaleKeyframes = Collections.unmodifiableList(new ArrayList<>(b.revolutionScaleKeyframes));
        this.subdivisionScaleKeyframes = Collections.unmodifiableList(new ArrayList<>(b.subdivisionScaleKeyframes));
        this.cachedSubdivisionScaleArray = new float[this.subdivisionScaleKeyframes.size()];
        for (int i = 0; i < this.cachedSubdivisionScaleArray.length; i++) {
            this.cachedSubdivisionScaleArray[i] = this.subdivisionScaleKeyframes.get(i);
        }
        this.extraKeyframes = Collections.unmodifiableList(new ArrayList<>(b.extraKeyframes));
    }

    public float[] cachedSubdivisionScaleArray() {
        return cachedSubdivisionScaleArray;
    }

    // =========================================================================
    // Convenience accessors
    // =========================================================================

    /** Average particle lifetime (midpoint of lifetimeMin..lifetimeMax). */
    public float lifetimeMidpoint() {
        return (lifetimeMin + lifetimeMax) * 0.5f;
    }

    /** Initial auto-rate used by CParticleEmitter before the high-water mark fills. */
    public float automaticInitialSpawnRate() {
        float avgLifetime = lifetimeMidpoint();
        if (avgLifetime <= 0f) return maxParticles;
        return maxParticles / avgLifetime;
    }

    /** Spawn rate selected by CParticleEmitter::Tick for the current high-water mark. */
    public float spawnRateForHighWater(int highWaterMark) {
        if (highWaterMark < Math.max(1, maxParticles)) {
            return automaticInitialSpawning ? automaticInitialSpawnRate() : initialParticlesPerSecond;
        }
        return particlesPerSecond;
    }

    /** True if this emitter uses additive blending (matches ZOA zoa_graphics/chunk_004.c). */
    public boolean isAdditive() {
        return drawStyle == DrawStyle.TRANSLUCENT
            || drawStyle == DrawStyle.BRIGHTEN;
    }

    // =========================================================================
    // Builder
    // =========================================================================

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        // Defaults matching "all-zero" ZFX files observed in the original
        EmitterType emitterType = EmitterType.SPRITE;
        String textureName = "";
        DrawStyle drawStyle = DrawStyle.REGULAR;
        LocationShape startLocationShape = LocationShape.BOX;
        int startLocationShape2 = 0;
        int maxParticles = 1;
        float lifetimeMin = 1f, lifetimeMax = 1f, lifetimeValue = 1f;
        boolean automaticInitialSpawning = true;
        float initialParticlesPerSecond = 0f, particlesPerSecond = 0f;
        float initialDelayMin = 0f, initialDelayMax = 0f;
        float initialTimeMin = 0f, initialTimeMax = 0f;
        float startSizeXMin = 1f, startSizeXMax = 1f;
        float startSizeYMin = 1f, startSizeYMax = 1f;
        float startSizeZMin = 1f, startSizeZMax = 1f;
        float sizeScaleRepeats = 1f;
        float colorScaleRepeats = 1f;
        Vec3 acceleration = Vec3.ZERO;
        Vec3 startLocationOffset = Vec3.ZERO;
        Vec3 startLocationRange = Vec3.ZERO;
        float startVelXMin = 0f, startVelXMax = 0f;
        float startVelYMin = 0f, startVelYMax = 0f;
        float startVelZMin = 0f, startVelZMax = 0f;
        float colorAr = 1f, colorAg = 1f, colorAb = 1f, colorAa = 1f;
        float colorBr = 1f, colorBg = 1f, colorBb = 1f, colorBa = 1f;
        float[] colorRangeCc = new float[6];
        float[] colorRangeE4 = new float[6];
        float[] colorMultiplierRange = {1, 1, 1, 1, 1, 1};
        float fadeInEndTime = 0f, fadeOutStartTime = 1f;
        boolean bFadeIn = false, bFadeOut = false;
        float fadeInFactorMin = 1f, fadeInFactorMax = 1f;
        float fadeOutFactorMin = 1f, fadeOutFactorMax = 1f;
        float opacityMin = 1f, opacityMax = 1f;
        float startSpinXMin = 0f, startSpinXMax = 0f;
        float startSpinYMin = 0f, startSpinYMax = 0f;
        float startSpinZMin = 0f, startSpinZMax = 0f;
        float spinsPerSecXMin = 0f, spinsPerSecXMax = 0f;
        float spinsPerSecYMin = 0f, spinsPerSecYMax = 0f;
        float spinsPerSecZMin = 0f, spinsPerSecZMax = 0f;
        float spinsPerSecondXMin2 = 0f, spinsPerSecondXMax2 = 0f;
        float spinsPerSecondYMin2 = 0f, spinsPerSecondYMax2 = 0f;
        int spinCCWOrCW = 0;
        boolean autoDestroy = false, autoReset = false, respawnDeadParticles = false;
        boolean alphaTest = true, zTest = true, zWrite = false, dampRotation = false;
        boolean useSizeScale = false, useColorScale = false, uniformSize = false;
        boolean spinParticles = false, useRevolution = false, useRevolutionScale = false;
        boolean useRegularSizeScale = false, useSizeScaleVec = false;
        CoordinateSystem coordinateSystem = CoordinateSystem.RELATIVE;
        RotationSource useRotationFrom = RotationSource.NONE;
        VelocityDirection getVelocityDirectionFrom = VelocityDirection.NONE;
        boolean blendBetweenSubdivisions = false, useRandomSubdivision = false, useSubdivisionScale = false;
        int subdivisionStart = 0, subdivisionEnd = 0;
        int textureUSubdivisions = 0, textureVSubdivisions = 0;
        float[] revolutionRange = new float[6];
        float unknown194 = 0f, unknown1F0 = 0f, unknown1F4 = 0f;
        float unknown278 = 0f, unknown27C = 0f;
        float unknownRangeMin228 = 0f, unknownRangeMax228 = 0f;
        float unknownRangeMin240 = 0f, unknownRangeMax240 = 0f;
        Vec3 unknown114 = Vec3.ZERO, unknown234 = Vec3.ZERO, unknown284 = Vec3.ZERO;
        float[] unknownRangeVec168 = new float[6];
        float[] colorMultiplierRange210 = new float[6];
        float[] velocityLossRange = new float[6];
        float[] spinCcwOrCw = new float[3];
        float[] colorMultiplierRange12C = new float[3];
        int unknown1BF = 0, unknown0A2 = 0, unknown0FC = 0, unknown112TextureU = 0;
        int alphaRef = 0;
        int unknown230 = 0, facingDirection = 0, unknown281 = 0;
        boolean globalScale = false;
        String meshModelName = "";
        int meshFlag0 = 0, meshFlag1 = 0, meshFlag2 = 0;
        final List<SizeKeyframe> sizeScaleKeyframes = new ArrayList<>();
        final List<ColorKeyframe> colorScaleKeyframes = new ArrayList<>();
        final List<RevolutionKeyframe> revolutionScaleKeyframes = new ArrayList<>();
        final List<Float> subdivisionScaleKeyframes = new ArrayList<>();
        final List<ExtraKeyframe> extraKeyframes = new ArrayList<>();

        private Builder() {}

        public Builder emitterType(EmitterType v)          { emitterType = v; return this; }
        public Builder textureName(String v)                { textureName = v; return this; }
        public Builder drawStyle(DrawStyle v)               { drawStyle = v; return this; }
        public Builder alphaRef(int v)                      { alphaRef = v; return this; }
        public Builder startLocationShape(LocationShape v)  { startLocationShape = v; return this; }
        public Builder startLocationShape2(int v)           { startLocationShape2 = v; return this; }
        public Builder maxParticles(int v)                  { maxParticles = v; return this; }
        public Builder lifetimeMin(float v)                 { lifetimeMin = v; return this; }
        public Builder lifetimeMax(float v)                 { lifetimeMax = v; return this; }
        public Builder lifetimeValue(float v)               { lifetimeValue = v; return this; }
        public Builder automaticInitialSpawning(boolean v)  { automaticInitialSpawning = v; return this; }
        public Builder initialParticlesPerSecond(float v)   { initialParticlesPerSecond = v; return this; }
        public Builder particlesPerSecond(float v)          { particlesPerSecond = v; return this; }
        public Builder initialDelayMin(float v)             { initialDelayMin = v; return this; }
        public Builder initialDelayMax(float v)             { initialDelayMax = v; return this; }
        public Builder initialTimeMin(float v)              { initialTimeMin = v; return this; }
        public Builder initialTimeMax(float v)              { initialTimeMax = v; return this; }
        public Builder startSizeRange(float xMin, float xMax, float yMin, float yMax, float zMin, float zMax) {
            startSizeXMin = xMin; startSizeXMax = xMax;
            startSizeYMin = yMin; startSizeYMax = yMax;
            startSizeZMin = zMin; startSizeZMax = zMax;
            return this;
        }
        public Builder sizeScaleRepeats(float v)            { sizeScaleRepeats = v; return this; }
        public Builder colorScaleRepeats(float v)           { colorScaleRepeats = v; return this; }
        public Builder acceleration(Vec3 v)                 { acceleration = v; return this; }
        public Builder startLocationOffset(Vec3 v)          { startLocationOffset = v; return this; }
        /** Compatibility authoring helper: a symmetric box, not the serialized +0x120 field. */
        public Builder startLocationRange(Vec3 v)           {
            startLocationRange = v;
            colorRangeE4 = new float[]{-(float)v.x,(float)v.x,-(float)v.y,(float)v.y,-(float)v.z,(float)v.z};
            return this;
        }
        public Builder rotationOffsetRaw(Vec3 v)            { startLocationRange = v; return this; }
        public Builder colorMultiplierRange(float[] v)      { colorMultiplierRange = v; return this; }
        public Builder startVelocityRange(float xMin, float xMax, float yMin, float yMax, float zMin, float zMax) {
            startVelXMin = xMin; startVelXMax = xMax;
            startVelYMin = yMin; startVelYMax = yMax;
            startVelZMin = zMin; startVelZMax = zMax;
            return this;
        }
        public Builder colorA(float r, float g, float b, float a) {
            colorAr = r; colorAg = g; colorAb = b; colorAa = a; return this;
        }
        public Builder colorB(float r, float g, float b, float a) {
            colorBr = r; colorBg = g; colorBb = b; colorBa = a; return this;
        }
        public Builder colorRangeCc(float[] v)             { colorRangeCc = v; return this; }
        public Builder colorRangeE4(float[] v)             { colorRangeE4 = v; return this; }
        public Builder fadeInEndTime(float v)               { fadeInEndTime = v; return this; }
        public Builder fadeOutStartTime(float v)            { fadeOutStartTime = v; return this; }
        public Builder bFadeIn(boolean v)                   { bFadeIn = v; return this; }
        public Builder bFadeOut(boolean v)                  { bFadeOut = v; return this; }
        public Builder fadeInFactor(float min, float max)   { fadeInFactorMin = min; fadeInFactorMax = max; return this; }
        public Builder fadeOutFactor(float min, float max)  { fadeOutFactorMin = min; fadeOutFactorMax = max; return this; }
        public Builder opacity(float min, float max)        { opacityMin = min; opacityMax = max; return this; }
        public Builder startSpinRange(float xMin, float xMax, float yMin, float yMax, float zMin, float zMax) {
            startSpinXMin = xMin; startSpinXMax = xMax;
            startSpinYMin = yMin; startSpinYMax = yMax;
            startSpinZMin = zMin; startSpinZMax = zMax;
            return this;
        }
        public Builder spinsPerSecRange(float xMin, float xMax, float yMin, float yMax, float zMin, float zMax) {
            spinsPerSecXMin = xMin; spinsPerSecXMax = xMax;
            spinsPerSecYMin = yMin; spinsPerSecYMax = yMax;
            spinsPerSecZMin = zMin; spinsPerSecZMax = zMax;
            return this;
        }
        public Builder spinsPerSecondXMin2(float v)         { spinsPerSecondXMin2 = v; return this; }
        public Builder spinsPerSecondXMax2(float v)         { spinsPerSecondXMax2 = v; return this; }
        public Builder spinsPerSecondYMin2(float v)         { spinsPerSecondYMin2 = v; return this; }
        public Builder spinsPerSecondYMax2(float v)         { spinsPerSecondYMax2 = v; return this; }
        public Builder spinCCWOrCW(int v)                   { spinCCWOrCW = v; return this; }
        public Builder autoDestroy(boolean v)               { autoDestroy = v; return this; }
        public Builder autoReset(boolean v)                 { autoReset = v; return this; }
        public Builder respawnDeadParticles(boolean v)      { respawnDeadParticles = v; return this; }
        public Builder alphaTest(boolean v)                 { alphaTest = v; return this; }
        public Builder zTest(boolean v)                     { zTest = v; return this; }
        public Builder zWrite(boolean v)                    { zWrite = v; return this; }
        public Builder dampRotation(boolean v)              { dampRotation = v; return this; }
        public Builder useSizeScale(boolean v)              { useSizeScale = v; return this; }
        public Builder useColorScale(boolean v)             { useColorScale = v; return this; }
        public Builder uniformSize(boolean v)               { uniformSize = v; return this; }
        public Builder spinParticles(boolean v)             { spinParticles = v; return this; }
        public Builder useRevolution(boolean v)             { useRevolution = v; return this; }
        public Builder useRevolutionScale(boolean v)        { useRevolutionScale = v; return this; }
        public Builder useRegularSizeScale(boolean v)       { useRegularSizeScale = v; return this; }
        public Builder useSizeScaleVec(boolean v)           { useSizeScaleVec = v; return this; }
        public Builder coordinateSystem(CoordinateSystem v) { coordinateSystem = v; return this; }
        public Builder useRotationFrom(RotationSource v)    { useRotationFrom = v; return this; }
        public Builder getVelocityDirectionFrom(VelocityDirection v) { getVelocityDirectionFrom = v; return this; }
        public Builder blendBetweenSubdivisions(boolean v)  { blendBetweenSubdivisions = v; return this; }
        public Builder useRandomSubdivision(boolean v)      { useRandomSubdivision = v; return this; }
        public Builder useSubdivisionScale(boolean v)       { useSubdivisionScale = v; return this; }
        public Builder subdivisionStart(int v)              { subdivisionStart = v; return this; }
        public Builder subdivisionEnd(int v)                { subdivisionEnd = v; return this; }
        public Builder textureUSubdivisions(int v)          { textureUSubdivisions = v; return this; }
        public Builder textureVSubdivisions(int v)          { textureVSubdivisions = v; return this; }
        public Builder revolutionRange(float[] v)           { revolutionRange = v; return this; }
        public Builder unknown194(float v)                  { unknown194 = v; return this; }
        public Builder unknown1B8(float v)                  { particlesPerSecond = v; return this; }
        public Builder unknown1F0(float v)                  { unknown1F0 = v; return this; }
        public Builder unknown1F4(float v)                  { unknown1F4 = v; return this; }
        public Builder unknown278(float v)                  { unknown278 = v; return this; }
        public Builder unknown27C(float v)                  { unknown27C = v; return this; }
        public Builder secondsBeforeInactive(float v)       { unknown1F4 = v; return this; }
        public Builder relativeWarmupTime(float v)          { unknown278 = v; return this; }
        public Builder warmupTicksPerSecond(float v)        { unknown27C = v; return this; }
        public Builder autoResetTime(float min,float max)    { fadeInFactorMin=min;fadeInFactorMax=max;return this; }
        public Builder unknownRange228(float min, float max){ unknownRangeMin228 = min; unknownRangeMax228 = max; return this; }
        public Builder unknownRange240(float min, float max){ unknownRangeMin240 = min; unknownRangeMax240 = max; return this; }
        public Builder unknown114(Vec3 v)                   { unknown114 = v; return this; }
        public Builder unknown234(Vec3 v)                   { unknown234 = v; return this; }
        public Builder unknown284(Vec3 v)                   { unknown284 = v; return this; }
        public Builder unknownRangeVec168(float[] v)        { unknownRangeVec168 = v; return this; }
        public Builder colorMultiplierRange210(float[] v)   { colorMultiplierRange210 = v; return this; }
        public Builder velocityLossRange(float[] v)          { velocityLossRange = v; return this; }
        public Builder spinCcwOrCw(float[] v)                { spinCcwOrCw = v; return this; }
        public Builder colorMultiplierRange12C(float[] v)   { colorMultiplierRange12C = v; return this; }
        public Builder unknown1BF(int v)                    { unknown1BF = v; return this; }
        public Builder unknown0A2(int v)                    { unknown0A2 = v; return this; }
        public Builder unknown0FC(int v)                    { unknown0FC = v; return this; }
        public Builder unknown112TextureU(int v)            { unknown112TextureU = v; return this; }
        public Builder unknown230(int v)                    { unknown230 = v; return this; }
        public Builder facingDirection(int v)                 { facingDirection = v; return this; }
        public Builder unknown281(int v)                    { unknown281 = v; return this; }
        public Builder globalScale(boolean v)               { globalScale = v; return this; }
        public Builder meshModelName(String v)              { meshModelName = v; return this; }
        public Builder meshFlag0(int v)                     { meshFlag0 = v; return this; }
        public Builder meshFlag1(int v)                     { meshFlag1 = v; return this; }
        public Builder meshFlag2(int v)                     { meshFlag2 = v; return this; }

        public Builder addSizeKeyframe(float time, float scale) {
            sizeScaleKeyframes.add(new SizeKeyframe(time, scale));
            return this;
        }
        public Builder addColorKeyframe(float time, float r, float g, float b, float alpha) {
            colorScaleKeyframes.add(new ColorKeyframe(time, r, g, b, alpha));
            return this;
        }
        /** Binary ZFX channels are byte-space floats, including literal values <=1. */
        public Builder addSourceColorKeyframe(float time, float r, float g, float b, float alpha) {
            colorScaleKeyframes.add(new ColorKeyframe(time, r / 255, g / 255, b / 255, alpha / 255, r, g, b, alpha));
            return this;
        }
        public Builder addRevolutionKeyframe(float time, float scale) {
            revolutionScaleKeyframes.add(new RevolutionKeyframe(time, scale));
            return this;
        }
        public Builder addSubdivisionScaleKeyframe(float scale) {
            subdivisionScaleKeyframes.add(scale);
            return this;
        }
        public Builder addExtraKeyframe(float x, float y, float z, float scalar) {
            extraKeyframes.add(new ExtraKeyframe(x, y, z, scalar));
            return this;
        }

        public ArenaEmitterDef build() {
            return new ArenaEmitterDef(this);
        }
    }
}
