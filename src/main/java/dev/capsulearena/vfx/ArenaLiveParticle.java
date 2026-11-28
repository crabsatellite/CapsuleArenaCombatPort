package dev.capsulearena.vfx;

/**
 * Mutable state for a single live particle in a {@link ArenaEmitter} circular buffer.
 * <p>
 * Kept as a plain class (not a record) so it can be pre-allocated in a fixed array
 * and mutated in-place during simulation — matching the ZOA engine's circular buffer
 * pattern in {@code CParticleEmitter} (see {@code zoa_graphics/chunk_003.c}).
 * <p>
 * All coordinates are in world-space or emitter-local space depending on
 * {@link ArenaEmitterDef.CoordinateSystem}.
 */
public final class ArenaLiveParticle {

    // --- Position (world or local space) ---
    public float posX, posY, posZ;
    /** Authoritative native coordinates; public block-space fields are observation aliases. */
    public SourceParticleSpatialState sourceSpatial;
    /** Native particle +0x0C previous position, distinct from velocity. */
    public float prevPosX, prevPosY, prevPosZ;
    /** Native shared spin carriers, in 65535 units per authored turn. Consumers differ. */
    public float sourceSpinStartX, sourceSpinStartY, sourceSpinStartZ;
    public float sourceSpinRateX, sourceSpinRateY, sourceSpinRateZ;

    // --- Velocity (units/sec) ---
    public float velX, velY, velZ;

    // --- Acceleration (units/sec^2), sampled in the particle coordinate space at birth ---
    public float accX, accY, accZ;

    // --- Current color (RGBA, normalized 0..1, interpolated over lifetime) ---
    public float colorR, colorG, colorB, colorA;
    public float sourceInverseFactor78, sourceRange228Sample;

    // --- Size (per-axis, for billboard quads sizeX=width, sizeY=height) ---
    public float sizeX, sizeY, sizeZ;
    /** Original spawn size per axis, preserved for keyframe evaluation (size = spawnSize * scale). */
    public float spawnSizeX, spawnSizeY, spawnSizeZ;
    /** Dimensionless native size; separate from block-space extents used for vertices. */
    public float sourceSizeX=1,sourceSizeY=1,sourceSizeZ=1;
    public float sourceSpawnSizeX=1,sourceSpawnSizeY=1,sourceSpawnSizeZ=1;

    // --- Per-particle color scale randomization (sampled at spawn from ColorRange) ---
    public float colorScaleR, colorScaleG, colorScaleB;

    // --- Rotation / spin (radians, for billboard quads) ---
    public float spin;          // current rotation angle (radians)
    public float spinRate;      // radians/sec (sampled from SpinsPerSecondRange at spawn)
    /** Legacy diagnostic aliases. Mesh rendering consumes sourceSpinStart/Rate and age, not these fields. */
    public float rotationX, rotationY, rotationZ;
    public float rotationRateX, rotationRateY, rotationRateZ;

    // --- Texture atlas frame ---
    public int textureFrame;

    // --- Lifetime tracking ---
    public float age;           // seconds since spawn
    public float lifetime;      // total lifetime in seconds (sampled at spawn)

    // --- State ---
    public boolean alive;
    /** Native particle flag 4: a freshly batched birth skips one full-dt age/motion update. */
    public boolean freshBirth;

    // =========================================================================
    // Constructor
    // =========================================================================

    public ArenaLiveParticle() {
        // Default-initialized, will be overwritten by ArenaEmitter::spawnParticle
    }

    // =========================================================================
    // Lifecycle helpers
    // =========================================================================

    /**
     * Normalized age in [0..1]: 0 = just spawned, 1 = at end of lifetime.
     * Clamped to [0..1].
     */
    public float normalizedAge() {
        if (lifetime <= 0f) return 1f;
        return Math.min(1f, age / lifetime);
    }

    /**
     * Reset all fields to a dead/unused state.
     * Called by {@link ArenaEmitter} when recycling a slot.
     */
    public void reset() {
        posX = posY = posZ = 0f;
        sourceSpatial = null;
        prevPosX = prevPosY = prevPosZ = 0f;
        sourceSpinStartX = sourceSpinStartY = sourceSpinStartZ = 0f;
        sourceSpinRateX = sourceSpinRateY = sourceSpinRateZ = 0f;
        velX = velY = velZ = 0f;
        accX = accY = accZ = 0f;
        colorR = colorG = colorB = colorA = 1f;
        sourceInverseFactor78 = sourceRange228Sample = 0f;
        sizeX = sizeY = sizeZ = 1f;
        spawnSizeX = spawnSizeY = spawnSizeZ = 1f;
        sourceSizeX = sourceSizeY = sourceSizeZ = 1f;
        sourceSpawnSizeX = sourceSpawnSizeY = sourceSpawnSizeZ = 1f;
        colorScaleR = colorScaleG = colorScaleB = 1f;
        spin = 0f;
        spinRate = 0f;
        rotationX = rotationY = rotationZ = 0f;
        rotationRateX = rotationRateY = rotationRateZ = 0f;
        textureFrame = 0;
        age = 0f;
        lifetime = 1f;
        alive = false;
        freshBirth = false;
    }

    @Override
    public String toString() {
        return "ArenaLiveParticle[pos=(" + posX + "," + posY + "," + posZ
                + ") age=" + age + "/" + lifetime + " alive=" + alive + "]";
    }
}
