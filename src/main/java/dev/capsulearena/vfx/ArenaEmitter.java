package dev.capsulearena.vfx;

import java.util.List;

/**
 * Runtime particle emitter instance, simulating one {@link ArenaEmitterDef}.
 * <p>
 * Implements the circular buffer pattern from {@code CParticleEmitter} in the ZOA engine.
 * The original engine allocates {@code maxParticles} slots and cycles through them
 * with a head pointer, overwriting the oldest particle when the buffer is full.
 * <p>
 * Reference: {@code CParticleEmitter::SpawnParticle @ 0x1003D500},
 * {@code CParticleEmitter::UpdateParticles @ 0x1003E670} in {@code zoa_graphics.dll}.
 */
public final class ArenaEmitter {

    // =========================================================================
    // Definition
    // =========================================================================

    /** Immutable emitter definition loaded from ZFX. */
    public final ArenaEmitterDef def;

    // =========================================================================
    // Circular particle buffer
    // CParticleEmitter uses a fixed-size ring of CParticle structs.
    // nextIndex cycles 0..maxParticles-1, overwriting oldest particle when full.
    // =========================================================================

    /** Pre-allocated circular particle buffer (size = def.maxParticles). */
    private final ArenaLiveParticle[] particles;

    /** Next slot index to overwrite on spawn (0..maxParticles-1). */
    private int nextIndex;

    /** Number of currently alive particles (for rendering iteration). */
    private int activeCount;

    // =========================================================================
    // Timing state
    // =========================================================================

    /**
     * Fractional particle accumulator.
     * Each tick, the current original spawn rate * deltaSeconds is added to this accumulator;
     * one particle is spawned for each whole unit consumed.
     * <p>
     * CParticleEmitter::UpdateParticles @ 0x1003E670: local_emission accumulator pattern.
     */
    private float accumulatedTime;

    /** Total elapsed time for this emitter instance (seconds). */
    private float elapsedTime;

    /** True once this emitter has finished its initial delay phase. */
    private boolean delayPassed;

    /** Remaining initial delay before first emission (sampled from InitialDelayRange). */
    private float initialDelay;

    /** Native emitter+0x190, sampled immediately after initial delay by Reset. */
    private float autoResetTime;
    private boolean sourceInitialized;

    /** Native emitter+0x188: one-shot pre-roll has been attempted for this reset cycle. */
    private boolean warmupComplete;

    /** Native emitter+0x189, observed by the next owning-effect update. */
    private boolean sourceInactive;
    /** Native emitter+0x178: effect controller has hidden this finished emitter. */
    private boolean sourceHidden;
    private int sourceResetCount;

    /** Emitter has been explicitly stopped (no new spawns, existing particles finish). */
    private boolean stopped;

    /** Reversible source controller flag (CEffect play/stop), separate from final stop(). */
    private boolean emissionEnabled;
    private final SourceEmitterControlState sourceControl;
    private SourceParticleSizeState sourceSizeState;
    private final SourceParticleColourState sourceColourState;

    /** True once at least one particle has been spawned (prevents premature autoDestroy finish). */
    private boolean hasSpawned;

    /** Current effect-level scale, updated each tick from the owning ArenaEffect. */
    private float currentEffectScale = 1.0f;

    /**
     * Current effect world position. CEffectCommon+0x39 decides whether particles
     * remain effect-local for sprite render or are transformed into world space
     * at birth/update time.
     */
    private double effectWorldX, effectWorldY, effectWorldZ;

    /** Current effect-local to world-space basis, owned by the parent effect. */
    private ArenaEffect effectTransform;
    private SourceParticleSpatialState.Frame sourceFrame;

    /**
     * Conditional source-engine linkage at emitter +0x170/+0x174. Binary ZFX loads in
     * the authenticated package leave both values at -1. Source LoadText can author
     * them for txt/TXT effects, which are absent from the shipped archive; an explicit
     * external controller may configure that conditional path through {@link ArenaEffect}.
     */
    private List<ArenaEmitter> sourceSiblingEmitters = List.of();
    private int sourcePositionTargetEmitterIndex = -1;
    private int sourceVelocityTargetEmitterIndex = -1;
    /** Native emitter +0x1BC, incremented before target-particle ring selection. */
    private int sourceBirthCounter;

    // =========================================================================
    // Random source
    // =========================================================================
    private final SourceCrtRandom rng;
    /** Per-outer-update observation of literal UpdateParticles deltas, including warmup calls. */
    private final float[] sourceUpdateDeltaTrace = new float[16];
    private int sourceUpdateDeltaCount;

    // =========================================================================
    // Constructor
    // =========================================================================

    /**
     * Create a new runtime emitter from a definition.
     *
     * @param def the immutable emitter definition (from ZFX)
     * @param rng shared random generator for this effect instance
     */
    /**
     * High water mark — highest initialized ring slot plus one, never the live count.
     * Mirrors ZOA engine's m_nHighWaterMark (+0x180).
     * Used to determine initial vs sustain emission rate.
     */
    private int highWaterMark;

    public ArenaEmitter(ArenaEmitterDef def, SourceCrtRandom rng) {
        this.def = def;
        this.rng = rng;
        this.sourceSizeState = SourceParticleSizeState.from(def, null);
        this.sourceColourState = SourceParticleColourState.from(def);
        this.sourceControl = new SourceEmitterControlState(def.autoDestroy, def.autoReset,
                def.respawnDeadParticles, def.lifetimeMin, def.lifetimeMax);

        int cap = Math.max(1, def.maxParticles);
        this.particles = new ArenaLiveParticle[cap];
        for (int i = 0; i < cap; i++) {
            this.particles[i] = new ArenaLiveParticle();
        }

        this.nextIndex = 0;
        this.activeCount = 0;
        this.highWaterMark = 0;
        this.sourceBirthCounter = 0;
        this.accumulatedTime = 0f;
        this.elapsedTime = 0f;
        this.stopped = false;
        this.emissionEnabled = true;
        this.hasSpawned = false;

        // C3E360 ctor has +18C/+190=0 and +1A0=false. C3E690 invokes
        // C3CA70 Reset only at first TruthUpdate, AFTER effect-level ranges.
        this.initialDelay = this.autoResetTime = 0f;
        this.delayPassed = false;
        this.warmupComplete = false;
        this.sourceInactive = false;
        this.sourceHidden = false;
        this.sourceResetCount = 0;

    }

    // =========================================================================
    // Simulation tick
    // CParticleEmitter::UpdateParticles @ 0x1003E670
    // =========================================================================

    /**
     * Advance simulation by {@code deltaSeconds}.
     * <p>
     * Steps:
     * <ol>
     *   <li>If not stopped, schedule births at their source subframe times.</li>
     *   <li>Update all alive particles; fresh births skip full-dt age/motion once.</li>
     *   <li>If autoReset and all particles dead, reset and restart.</li>
     * </ol>
     *
     * @param deltaSeconds   seconds since last tick (typically 1/20 for server, variable for client)
     * @param effectScale    effect-level scale multiplier applied to spawned particle sizes
     * @param effectWorldPos effect's current world position — used for ABSOLUTE coordinate mode
     *                       to spawn particles at the correct world location
     */
    public void tick(float deltaSeconds, float effectScale,
                     double effectWorldX, double effectWorldY, double effectWorldZ,
                     ArenaEffect effectTransform) {
        initializeSourceControllerIfNeeded();
        this.currentEffectScale = effectScale;
        this.effectWorldX = effectWorldX;
        this.effectWorldY = effectWorldY;
        this.effectWorldZ = effectWorldZ;
        this.effectTransform = effectTransform;
        if(effectTransform!=null)this.sourceFrame=effectTransform.sourceParticleFrame();
        else {
            float units=dev.capsulearena.combat.ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
            float[] world=SourceSpriteGeometry.identity();for(int axis=0;axis<3;axis++)world[axis*4]*=effectScale*units;
            world[12]=(float)effectWorldX*units;world[13]=(float)effectWorldY*units;world[14]=(float)-effectWorldZ*units;
            this.sourceFrame=new SourceParticleSpatialState.Frame(0,new SourceParticleVelocityDirection.Vector(world[12],world[13],world[14]),SourceParticleVelocityDirection.Vector.ZERO,SourceParticleVelocityDirection.Vector.ZERO,world,effectScale);
        }
        sourceUpdateDeltaCount=0;
        elapsedTime += deltaSeconds;

        // Current EXE C3B060 clamps configured sibling indices to emitterCount-1
        // before any births. Negative values remain the disabled sentinel.
        clampSourceTargetEmitterIndices();

        if(sourceHidden)return;

        // Initial delay is a separate outer-controller boundary.
        if (!delayPassed) {
            initialDelay -= deltaSeconds;
            if (initialDelay <= 0f) {initialDelay=0f;delayPassed = true;}
            else return;
        }

        // TruthUpdate observes +0x189 from the PREVIOUS UpdateParticles call.
        // The transition to inactive never starts the timer in the same frame.
        if(sourceInactive){
            boolean effectLevelReset=effectTransform!=null&&effectTransform.def.sourceAutoResetAllEmitters;
            if(def.autoReset&&!effectLevelReset){
                autoResetTime-=deltaSeconds;
                if(autoResetTime<=0f){
                    randRange(def.autoResetTimeMin,def.autoResetTimeMax); // pre-reset BFE5B8 sample
                    reset();
                }
            } else if(sourceControl.autoDestroy() && (effectTransform == null || !effectTransform.isSourceAutoDestroy())){
                sourceHidden=true;
            }
            return;
        }

        // Current EXE BFE459..BFE4F8 pre-rolls the real UpdateParticles path once,
        // immediately after initial delay, then still applies this frame's normal dt.
        if(!warmupComplete){
            float ticksPerSecond=def.warmupTicksPerSecond;
            if(def.relativeWarmupTime!=0f&&ticksPerSecond!=0f){
                float meanLifetime=(float)(((double)sourceControl.minimum()+(double)sourceControl.maximum())*0.5d);
                float warmDuration=meanLifetime+def.relativeWarmupTime;
                float warmDelta=(float)(1.0d/ticksPerSecond);
                int warmTicks=(int)((double)ticksPerSecond*warmDuration);
                for(int i=0;i<warmTicks;i++)updateParticles(warmDelta);
                warmupComplete=true;
            }
        }

        updateParticles(deltaSeconds);

    }

    /** Literal CParticleEmitter::UpdateParticles entry, shared by warmup and normal time. */
    private void updateParticles(float deltaSeconds) {
        if(sourceUpdateDeltaCount<sourceUpdateDeltaTrace.length)sourceUpdateDeltaTrace[sourceUpdateDeltaCount++]=deltaSeconds;
        sourceControl.advance(deltaSeconds);
        // Native UpdateParticles @ 0x1003E670 spawns BEFORE iterating old particles.
        if (!stopped && emissionEnabled) {
            float spawnRate = sourceSpawnRate();
            if (spawnRate > 0) {
                var schedule = SourceParticleBirthTiming.schedule(accumulatedTime, spawnRate, deltaSeconds, particles.length);
                accumulatedTime = schedule.remaining();
                for (int index=0; index<schedule.count(); index++) spawnParticle(schedule.birthAge(index));
            }
        }

        activeCount = 0;
        for (int particleIndex=0;particleIndex<highWaterMark;particleIndex++) {
            ArenaLiveParticle particle=particles[particleIndex];
            if (!particle.alive) continue;
            updateParticle(particle, deltaSeconds);
            if (particle.alive) activeCount++;
        }

        int deadWithinHighWater=highWaterMark-activeCount;
        float selectedRate=sourceSpawnRate();
        sourceInactive=!sourceControl.respawn()&&(deadWithinHighWater>=particles.length
                || (deadWithinHighWater==highWaterMark&&selectedRate<=0f));

    }

    // =========================================================================
    // Per-particle update
    // CParticleEmitter::UpdateParticles @ 0x1003E670
    // =========================================================================

    /**
     * Update a single live particle by {@code deltaTime} seconds.
     * <ul>
     *   <li>Integrate velocity: pos += vel * dt</li>
     *   <li>Apply acceleration: vel += accel * dt</li>
     *   <li>Apply velocity drag/loss</li>
     *   <li>Advance spin: spin += spinRate * dt</li>
     *   <li>Advance age; expire only when age > lifetime</li>
     *   <li>Evaluate color and size keyframes at normalizedAge</li>
     *   <li>Apply fade in/out</li>
     * </ul>
     *
     * @param particle  the particle to advance
     * @param deltaTime elapsed time in seconds since last update
     */
    private void updateParticle(ArenaLiveParticle particle, float deltaTime) {
        boolean integrate = !particle.freshBirth;
        particle.freshBirth = false;
        if (integrate) particle.age += deltaTime;
        if (sourceControl.timeDecay()) particle.lifetime = SourceEmitterControlState.decay(particle.lifetime, deltaTime);
        if (SourceParticleBirthTiming.expired(particle.age, particle.lifetime)) {
            if (sourceControl.respawn() && !stopped && emissionEnabled) {
                // Native samples InitialTime once for the carried remainder and
                // again in SpawnParticle itself. RNG ordering beyond this remains open.
                float carry = SourceParticleBirthTiming.respawnTime(particle.age, particle.lifetime,
                        randRange(def.initialTimeMin, def.initialTimeMax));
                spawnIntoSlot(particle, carry, false,0,SourceParticleVelocityDirection.Vector.ZERO);
            } else particle.alive = false;
            if (!particle.alive) return;
        } else if (integrate) {
            requireSourceSpatial(particle).advance(new SourceParticleVelocityDirection.Vector(
                    (float)def.acceleration.x,(float)def.acceleration.y,(float)def.acceleration.z),deltaTime);
        }

        requireSourceSpatial(particle).constrainVelocity(new SourceParticleVelocityDirection.Vector(
                (float)def.unknown234.x,(float)def.unknown234.y,(float)def.unknown234.z));

        // Apply velocity drag/loss: vel -= vel * randomLoss * dt per axis.
        // original re-samples a random value from the loss range each frame via
        // FUN_10030690() (chunk_003.c:20601-20624), NOT a fixed midpoint.
        float[] vlr = def.velocityLossRange;
        if (vlr[0] != 0f || vlr[1] != 0f || vlr[2] != 0f
                || vlr[3] != 0f || vlr[4] != 0f || vlr[5] != 0f) {
            requireSourceSpatial(particle).applyLoss(rng.vector(vlr),deltaTime);
        }
        publishSourceSpatial(particle);

        // Sprite aliases are diagnostics; mesh consumes raw carriers and current age.
        if (def.spinParticles && def.emitterType != ArenaEmitterDef.EmitterType.MESH) {
            particle.spin = particle.rotationX = SourceSpriteGeometry.spinRadians(particle.sourceSpinStartX, particle.sourceSpinRateX, particle.age);
        }

        // Evaluate keyframe-driven color and size at the particle's normalized age [0..1]
        float normalizedAge = particle.normalizedAge();
        evaluateSourceSize(particle);
        float sizeScale=particle.sourceSpatial.worldBaked?1f/dev.capsulearena.combat.ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK:sourceFrame.displayScale();
        particle.sizeX=particle.sourceSizeX*sizeScale;particle.sizeY=particle.sourceSizeY*sizeScale;particle.sizeZ=particle.sourceSizeZ*sizeScale;
        updateTextureFrame(particle, normalizedAge);

        evaluateSourceColour(particle);
    }

    // =========================================================================
    // Particle spawn
    // CParticleEmitter::SpawnParticle @ 0x1003D500; SpawnParticles @ 0x1003CD80
    // =========================================================================

    /**
     * Spawn one particle into the next circular buffer slot.
     * Overwrites the oldest particle if the buffer is full.
     */
    private void spawnParticle(float birthTime) {
        // The circular buffer head (nextIndex) always advances forward, wrapping around.
        // If the slot at nextIndex holds a still-alive particle, it is overwritten (killed
        // and replaced), keeping activeCount unchanged. If the slot was dead, activeCount
        // increases by one.
        ArenaLiveParticle targetSlot = particles[nextIndex];
        highWaterMark = Math.max(highWaterMark, nextIndex + 1);
        nextIndex = (nextIndex + 1) % particles.length;
        spawnIntoSlot(targetSlot, birthTime, true,0,SourceParticleVelocityDirection.Vector.ZERO);
    }

    /**
     * Test-only bridge for the exhaustive actual-renderer corpus. Birth timing
     * is independently covered by the native schedule oracle; this method
     * creates one ordinary source particle so every packaged mesh resource can
     * reach the production GPU submission path in one bounded client session.
     */
    public boolean forceOneTestParticle() {
        if (!Boolean.getBoolean("capsulearena.tests.enabled")) {
            throw new IllegalStateException("test-only particle creation is disabled");
        }
        if (!hasSourceParticleFrame()) {
            throw new IllegalStateException("particle birth requires the owning effect's render update");
        }
        spawnParticle(0.0f);
        activeCount = 0;
        for (int index = 0; index < highWaterMark; index++) {
            if (particles[index].alive) activeCount++;
        }
        return activeCount > 0;
    }

    /** A logical client tick does not guarantee that the effect render queue has run. */
    public boolean hasSourceParticleFrame() {
        return sourceFrame != null;
    }

    /**
     * Initialize all fields of a particle slot for a fresh spawn.
     * <p>
     * Samples position, velocity, size, spin, lifetime, and color from the
     * emitter definition's ranges using the shared RNG.
     * Sampling ranges are source-backed; complete native RNG ordering remains open.
     */
    private void spawnIntoSlot(ArenaLiveParticle particle,float birthTime,boolean freshBirth,int sourceFlags,SourceParticleVelocityDirection.Vector callerOffset) {
        // Native rejects nonpositive maximum lifetime before touching the slot.
        // A zero value is not permission to invent a 1ms fallback particle.
        if (sourceControl.maximum() <= 0) return;
        for (;;) {
            particle.freshBirth = freshBirth;

            // --- Position: offset + random within location shape ---
            spawnPosition(particle);
            sourceBirthCounter++;
            inheritSourceTargetPosition(particle);

            // Native BFD0D0 vector calls are Z -> Y -> X.
            var colourScale=rng.vector(def.colorMultiplierRange);
            particle.colorScaleR=colourScale.x();particle.colorScaleG=colourScale.y();particle.colorScaleB=colourScale.z();

            // --- Velocity: sample from StartVelocityRange ---
            var sampledVelocity=rng.vector(new float[]{def.startVelXMin,def.startVelXMax,def.startVelYMin,def.startVelYMax,def.startVelZMin,def.startVelZMax});
            particle.velX=sampledVelocity.x();particle.velY=sampledVelocity.y();particle.velZ=sampledVelocity.z();
            particle.lifetime=randRange(sourceControl.minimum(),sourceControl.maximum());
            particle.age=randRange(def.initialTimeMin,def.initialTimeMax)+birthTime;
            particle.sourceInverseFactor78=randRange(def.opacityMin,def.opacityMax);

            var sampledSize=rng.vector(new float[]{def.startSizeXMin,def.startSizeXMax,def.startSizeYMin,def.startSizeYMax,def.startSizeZMin,def.startSizeZMax});
            particle.sourceSizeX=sampledSize.x();particle.sourceSizeY=def.uniformSize?sampledSize.x():sampledSize.y();particle.sourceSizeZ=def.uniformSize?sampledSize.x():sampledSize.z();
            particle.sourceSpawnSizeX=particle.sourceSizeX;particle.sourceSpawnSizeY=particle.sourceSizeY;particle.sourceSpawnSizeZ=particle.sourceSizeZ;
            particle.sourceRange228Sample=randRange(def.unknownRangeMin228,def.unknownRangeMax228);

            // Source common+0x112 is a proven identity consumer for selectors 0..3,
            // not permission to infer a rotation from ACTOR/OFFSET/NORMAL labels.
            var rotatedPosition = SourceParticleVelocityDirection.resolveRotationSource(def.useRotationFrom.value,
                    new SourceParticleVelocityDirection.Vector(particle.posX, particle.posY, particle.posZ));
            var rotatedVelocity = SourceParticleVelocityDirection.resolveRotationSource(def.useRotationFrom.value,
                    new SourceParticleVelocityDirection.Vector(particle.velX, particle.velY, particle.velZ));
            particle.posX = rotatedPosition.x(); particle.posY = rotatedPosition.y(); particle.posZ = rotatedPosition.z();
            particle.velX = rotatedVelocity.x(); particle.velY = rotatedVelocity.y(); particle.velZ = rotatedVelocity.z();

            var offset=new SourceParticleVelocityDirection.Vector((float)def.startLocationOffset.x,(float)def.startLocationOffset.y,(float)def.startLocationOffset.z);
            var sampled=new SourceParticleVelocityDirection.Vector(particle.posX,particle.posY,particle.posZ).subtract(offset);
            if(def.startLocationShape==ArenaEmitterDef.LocationShape.POLAR)sampled=sampled.add(offset); // native applies serialized offset twice in this branch
            float radial=def.getVelocityDirectionFrom.value==3?randRange(def.unknownRangeMin240,def.unknownRangeMax240):0;
            var targetVelocity=sourceTargetVelocity(particle);
            particle.sourceSpatial=SourceParticleSpatialState.birth(def.emitterType.value,def.coordinateSystem.value,sourceFrame,offset,sampled,
                    new SourceParticleVelocityDirection.Vector(particle.velX,particle.velY,particle.velZ),
                    new SourceParticleVelocityDirection.Vector((float)def.acceleration.x,(float)def.acceleration.y,(float)def.acceleration.z),
                    def.getVelocityDirectionFrom.value,radial,birthTime,sourceFlags,callerOffset,targetVelocity);
            if(particle.sourceInverseFactor78!=0)particle.sourceInverseFactor78=1f/particle.sourceInverseFactor78;
            publishSourceSpatial(particle);

            particle.sizeX = particle.sourceSizeX * currentEffectScale;
            particle.sizeY = particle.sourceSizeY * currentEffectScale;
            particle.sizeZ = particle.sourceSizeZ * currentEffectScale;
            particle.spawnSizeX = particle.sizeX;
            particle.spawnSizeY = particle.sizeY;
            particle.spawnSizeZ = particle.sizeZ;

            // --- Spin ---
            var starts=rng.vector(new float[]{def.startSpinXMin,def.startSpinXMax,def.startSpinYMin,def.startSpinYMax,def.startSpinZMin,def.startSpinZMax});
            var rates=rng.vector(new float[]{def.spinsPerSecXMin,def.spinsPerSecXMax,def.spinsPerSecYMin,def.spinsPerSecYMax,def.spinsPerSecZMin,def.spinsPerSecZMax});
            float rx=rates.x(),ry=rates.y(),rz=rates.z();
            if(rng.unit()<def.spinCcwOrCw[0])rx=-rx;if(rng.unit()<def.spinCcwOrCw[1])ry=-ry;if(rng.unit()<def.spinCcwOrCw[2])rz=-rz;
            particle.sourceSpinStartX=starts.x()*SourceSpriteGeometry.SPIN_UNITS_PER_TURN;particle.sourceSpinStartY=starts.y()*SourceSpriteGeometry.SPIN_UNITS_PER_TURN;particle.sourceSpinStartZ=starts.z()*SourceSpriteGeometry.SPIN_UNITS_PER_TURN;
            particle.sourceSpinRateX=rx*SourceSpriteGeometry.SPIN_UNITS_PER_TURN;particle.sourceSpinRateY=ry*SourceSpriteGeometry.SPIN_UNITS_PER_TURN;particle.sourceSpinRateZ=rz*SourceSpriteGeometry.SPIN_UNITS_PER_TURN;
            if(def.spinParticles){
                particle.spin = particle.rotationX = def.emitterType == ArenaEmitterDef.EmitterType.MESH ? 0 : SourceSpriteGeometry.spinRadians(particle.sourceSpinStartX, particle.sourceSpinRateX, particle.age);
                particle.rotationY = particle.rotationZ = 0;
                particle.spinRate = particle.rotationRateX = particle.rotationRateY = particle.rotationRateZ = 0;
            } else {
                particle.spin = 0f;
                particle.spinRate = 0f;
                particle.rotationX = particle.rotationY = particle.rotationZ = 0f;
                particle.rotationRateX = particle.rotationRateY = particle.rotationRateZ = 0f;
            }

            // --- Initial color: white (255,255,255,255) ---
            // chunk_003.c:20230-20232: fColorR=255, fColorG=255, fColorB=255.
            // original initializes particles at full white; colorA/B are fade factors,
            // NOT base colors. C3B060 owns the subsequent packed appearance update.
            particle.colorR = 1.0f;
            particle.colorG = 1.0f;
            particle.colorB = 1.0f;
            particle.colorA = 1.0f;
            particle.textureFrame = initialTextureFrame();

            // C3A020 samples base/current size only. C3B060 runs all size writers
            // once after birth; an effect-only writer must not multiply twice here.

            var sourceAcceleration=new SourceParticleVelocityDirection.Vector((float)def.acceleration.x,(float)def.acceleration.y,(float)def.acceleration.z);
            if(particle.sourceSpatial.worldBaked)sourceAcceleration=SourceParticleSpatialState.transform(sourceAcceleration,particle.sourceSpatial.birthMatrix);
            float accelerationScale=particle.sourceSpatial.worldBaked?1f/dev.capsulearena.combat.ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK:sourceFrame.displayScale();
            particle.accX=sourceAcceleration.x()*accelerationScale;particle.accY=sourceAcceleration.y()*accelerationScale;
            particle.accZ=sourceAcceleration.z()*accelerationScale*(particle.sourceSpatial.worldBaked?-1:1);

            particle.alive = true;
            hasSpawned = true;
            if (!SourceParticleBirthTiming.requiresBirthRecycling(particle.age, particle.lifetime, birthTime)) return;
            float nextBirth = SourceParticleBirthTiming.recycleBirthTime(birthTime, particle.lifetime);
            if (nextBirth == birthTime && sourceControl.minimum() == sourceControl.maximum()
                    && def.initialTimeMin == def.initialTimeMax && def.initialTimeMin > particle.lifetime)
                throw new IllegalStateException("source constant initial age exceeds lifetime and would recurse forever");
            birthTime = nextBirth;
            freshBirth = false; // original recursive SpawnParticle passes flags=0
        }
    }

    // =========================================================================
    // Spawn location shapes
    // =========================================================================

    /**
     * Compute spawn position based on StartLocationShape.
     * Writes directly into particle.posX/Y/Z.
     */
    private void spawnPosition(ArenaLiveParticle particle) {
        var p=SourceParticleLocationSampler.sample(def,rng);particle.posX=p.x();particle.posY=p.y();particle.posZ=p.z();
    }

    // =========================================================================
    // Keyframe evaluation
    // =========================================================================

    /** Original colour/fade/root opacity, packed before either sprite or mesh submission. */
    private void evaluateSourceColour(ArenaLiveParticle particle) {
        float opacity = effectTransform == null ? 1 : effectTransform.getSourceOpacity();
        int argb = sourceColourState.packed(particle.age, particle.lifetime,
                particle.colorScaleR, particle.colorScaleG, particle.colorScaleB, opacity);
        // Native renderers consume particle+6C bytes, not the unquantized
        // intermediate colour. Keep public shader/diagnostic aliases of those bytes.
        particle.colorR = ((argb >>> 16) & 255) / 255f;
        particle.colorG = ((argb >>> 8) & 255) / 255f;
        particle.colorB = (argb & 255) / 255f;
        particle.colorA = (argb >>> 24) / 255f;
    }

    /** C3B060: scalar/inverse age, vec3 override, then effect-level multiply. */
    private void evaluateSourceSize(ArenaLiveParticle particle) {
        var value = sourceSizeState.update(
                new SourceParticleSizeState.Size(particle.sourceSpawnSizeX, particle.sourceSpawnSizeY, particle.sourceSpawnSizeZ),
                new SourceParticleSizeState.Size(particle.sourceSizeX, particle.sourceSizeY, particle.sourceSizeZ),
                particle.age, particle.lifetime);
        particle.sourceSizeX = value.x();
        particle.sourceSizeY = value.y();
        particle.sourceSizeZ = value.z();
    }

    /** Native emitter+19C owns this effect-common size profile, not its world scale. */
    void bindSourceEffectSize(ArenaEffectDef effect) {
        sourceSizeState = SourceParticleSizeState.from(def, effect);
    }

    // =========================================================================
    // Texture subdivision
    // =========================================================================

    private void updateTextureFrame(ArenaLiveParticle particle, float normalizedAge) {
        // Native stores -1 for age-driven/static traversal. FillVertexBuffer
        // derives that frame from age; only random traversal stores an index.
        if(!def.useRandomSubdivision)particle.textureFrame=-1;
    }

    private int initialTextureFrame() {
        if(!def.useRandomSubdivision)return -1;
        int start = clampedTextureFrame(def.subdivisionStart);
        int end = clampedTextureFrame(def.subdivisionEnd);
        if (end < start) {
            end = start;
        }
        float value=rng.unit();if(end!=0)return (int)(value*(end-start)+start);
        return (int)(value*Math.max(1,def.textureUSubdivisions*def.textureVSubdivisions));
    }

    private int textureFrameAt(float normalizedAge) {
        if (def.useSubdivisionScale && !def.subdivisionScaleKeyframes.isEmpty()) {
            int keyIndex = Math.min(
                    def.subdivisionScaleKeyframes.size() - 1,
                    Math.max(0, (int) (Math.clamp(normalizedAge, 0f, 1f)
                            * def.subdivisionScaleKeyframes.size())));
            return clampedTextureFrame(Math.round(def.subdivisionScaleKeyframes.get(keyIndex)));
        }

        int start = clampedTextureFrame(def.subdivisionStart);
        int end = clampedTextureFrame(def.subdivisionEnd);
        if (end < start) {
            end = start;
        }
        if (start == end) {
            return start;
        }
        float t = Math.clamp(normalizedAge, 0f, 1f);
        return clampedTextureFrame(Math.round(lerp(start, end, t)));
    }

    private boolean hasTextureSubdivision() {
        return def.textureUSubdivisions > 1 || def.textureVSubdivisions > 1;
    }

    private int clampedTextureFrame(int frame) {
        int maxFrame = Math.max(1, def.textureUSubdivisions)
                * Math.max(1, def.textureVSubdivisions) - 1;
        return Math.clamp(frame, 0, maxFrame);
    }

    // =========================================================================
    // Fade in/out
    // =========================================================================


    // =========================================================================
    // State queries
    // =========================================================================

    /**
     * True when this emitter is finished and can be safely removed by the owning effect.
     * <p>
     * Emitters without {@code autoDestroy} never report as finished (they run indefinitely
     * until the parent effect is explicitly stopped or destroyed).
     * <p>
     * An autoDestroy emitter is considered finished in two cases:
     * <ol>
     *   <li>Explicitly stopped via {@link #stop()} and all particles have died.</li>
     *   <li>One-shot mode: not set to autoReset, has spawned at least once, and all
     *       particles have naturally expired (e.g. explosion, muzzle flash).</li>
     * </ol>
     *
     * @return true if this emitter is done and can be cleaned up
     */
    public boolean isFinished() {
        if (!sourceControl.autoDestroy()) return false;
        // Case 1: explicitly stopped and all particles dead
        if (stopped && activeCount == 0) return true;
        // Case 2: one-shot (non-looping) emitter that has played through completely
        if (!sourceControl.autoReset() && activeCount == 0 && hasSpawned) return true;
        return false;
    }

    /** Stop emitting new particles (existing particles complete their lifetime). */
    public void stop() {
        stopped = true;
    }

    /**
     * Mirror original client's reversible effect controller at 0x00C2B3C0/0x00C2B3E0.
     * Enabling resets emission counters; disabling stops new births without
     * destroying the attached source object.
     */
    public void setEmissionEnabled(boolean enabled) {
        if (this.emissionEnabled == enabled) return;
        if (enabled) {
            forcedRestoreSourceController();
        } else this.emissionEnabled = false;
    }

    public boolean isEmissionEnabled() {
        return emissionEnabled;
    }

    void initializeSourceControllerIfNeeded(){
        if(sourceInitialized||sourceHidden)return;
        initializeSourceLogicalControllerIfNeeded();
    }

    /** BFD450 tests +1A0 only; hidden +178 does not suppress logical Init. */
    void initializeSourceLogicalControllerIfNeeded(){
        if(sourceInitialized)return;
        reset();
        sourceInitialized=true;
    }
    public boolean isSourceInitialized(){return sourceInitialized;}

    /** Reset the emitter to its initial state (for autoReset). */
    public void reset() {
        sourceResetCount++;
        sourceControl.reset();
        // Source Reset retires the ring through high-water=0; old slot bytes are
        // stale and unobservable. Retire them without synthesizing new carriers.
        for (ArenaLiveParticle p : particles){p.alive=false;p.freshBirth=false;}
        nextIndex = 0;
        activeCount = 0;
        highWaterMark = 0;
        sourceBirthCounter = 0;
        // Current C3CA70 deliberately preserves emitter+0x198 fractional
        // SpawnParticles remainder across Reset/ForcedRestore.
        elapsedTime = 0f;
        stopped = false;
        emissionEnabled = true;
        hasSpawned = false;
        initialDelay = randRange(def.initialDelayMin, def.initialDelayMax);
        autoResetTime = randRange(def.autoResetTimeMin,def.autoResetTimeMax);
        delayPassed = (initialDelay <= 0f);
        warmupComplete = false;
        sourceInactive = false;
        sourceHidden = false;
    }

    // =========================================================================
    // Accessors for renderer
    // =========================================================================

    /** The full particle buffer (some entries may be dead — check {@code alive} flag). */
    public ArenaLiveParticle[] getParticles() {
        return particles;
    }

    /** Number of currently alive particles. */
    public int getActiveCount() {
        return activeCount;
    }

    /** Literal ring-buffer diagnostics used by native update differential tests. */
    public int getNextParticleIndex() { return nextIndex; }
    public int getHighWaterMark() { return highWaterMark; }
    public int getSourceBirthCounter() { return sourceBirthCounter; }
    public float getSpawnAccumulator() { return accumulatedTime; }
    public float getSourceInitialDelay() { return initialDelay; }
    public float getSourceAutoResetTime() { return autoResetTime; }
    public boolean isSourceWarmupComplete() { return warmupComplete; }
    public boolean isSourceInactive(){return sourceInactive;}
    public boolean isSourceHidden(){return sourceHidden;}
    public int getSourceResetCount(){return sourceResetCount;}
    public int getSourceUpdateDeltaCount(){return sourceUpdateDeltaCount;}
    public float getSourceUpdateDelta(int index){if(index<0||index>=sourceUpdateDeltaCount)throw new IndexOutOfBoundsException(index);return sourceUpdateDeltaTrace[index];}
    void setNativeLiveFixtureHighWater(int value){highWaterMark=Math.clamp(value,0,particles.length);}

    /** CEffect::ForcedRestore invokes the emitter reset vtable after flag restore. */
    void forcedRestoreSourceController(){sourceControl.forcedRestore();reset();}
    void forcedEndSourceController(){sourceControl.forcedEnd();}
    void setForcedEndSourceController(){sourceControl.setForcedEnd();}
    public SourceEmitterControlState sourceControl() { return sourceControl; }
    private float sourceSpawnRate() {
        if (highWaterMark < particles.length) {
            if (def.automaticInitialSpawning) {
                float midpoint = (float) (((double) sourceControl.minimum() + sourceControl.maximum()) * .5);
                return def.maxParticles / midpoint;
            }
            return def.initialParticlesPerSecond;
        }
        return def.particlesPerSecond;
    }

    /** Supplied-frame entry used only by the authenticated native spatial oracle. */
    ArenaLiveParticle runNativeSpatialFixture(SourceParticleSpatialState.Frame frame,float birthTime,int flags,
                                              SourceParticleVelocityDirection.Vector callerOffset,float updateTime) {
        sourceFrame=frame;currentEffectScale=frame.displayScale();effectTransform=null;
        ArenaLiveParticle p=particles[0];p.reset();spawnIntoSlot(p,birthTime,true,flags,callerOffset);
        p.freshBirth=false;if(updateTime!=0)updateParticle(p,updateTime);return p;
    }

    /** Conditional script/controller entry; the packaged binary loader never infers these indices. */
    void bindSourceTargetEmitters(List<ArenaEmitter> siblings,int positionIndex,int velocityIndex) {
        sourceSiblingEmitters=List.copyOf(siblings);
        sourcePositionTargetEmitterIndex=positionIndex;
        sourceVelocityTargetEmitterIndex=velocityIndex;
    }

    /** Native target-emitter fixture entry used by the complete C3A020 differential. */
    void setNativeTargetFixtureParticles(SourceParticleVelocityDirection.Vector[] positions,
                                         SourceParticleVelocityDirection.Vector[] velocities,
                                         int highWater) {
        if(positions.length!=velocities.length||positions.length>particles.length)throw new IllegalArgumentException("target fixture capacity");
        for(int i=0;i<positions.length;i++)particles[i].sourceSpatial=new SourceParticleSpatialState(false,positions[i],positions[i],velocities[i],SourceSpriteGeometry.identity());
        highWaterMark=Math.clamp(highWater,0,positions.length);
    }

    ArenaLiveParticle runNativeTargetFixture(SourceParticleSpatialState.Frame frame,List<ArenaEmitter> siblings,
                                            int positionIndex,int velocityIndex,int preCounter,float birthTime) {
        sourceFrame=frame;currentEffectScale=frame.displayScale();effectTransform=null;
        bindSourceTargetEmitters(siblings,positionIndex,velocityIndex);sourceBirthCounter=preCounter;
        ArenaLiveParticle p=particles[0];p.reset();highWaterMark=Math.max(highWaterMark,1);
        spawnIntoSlot(p,birthTime,true,0,SourceParticleVelocityDirection.Vector.ZERO);return p;
    }

    /** Total elapsed time for this emitter in seconds. */
    public float getElapsedTime() {
        return elapsedTime;
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    /**
     * Sample a uniformly-distributed random float in [{@code min}, {@code max}].
     * Returns {@code min} if the range is degenerate (min >= max).
     */
    private float randRange(float min, float max) {return rng.range(min,max);}

    private void clampSourceTargetEmitterIndices() {
        int maximum=sourceSiblingEmitters.size()-1;
        if(sourcePositionTargetEmitterIndex>=0)sourcePositionTargetEmitterIndex=Math.min(sourcePositionTargetEmitterIndex,maximum);
        if(sourceVelocityTargetEmitterIndex>=0)sourceVelocityTargetEmitterIndex=Math.min(sourceVelocityTargetEmitterIndex,maximum);
    }

    private record SourceTargetSelection(ArenaEmitter emitter,ArenaLiveParticle particle) {}

    private SourceTargetSelection sourceTargetSelection(int emitterIndex) {
        if(emitterIndex<0||emitterIndex>=sourceSiblingEmitters.size())return null;
        ArenaEmitter target=sourceSiblingEmitters.get(emitterIndex);
        if(target.highWaterMark<=0)return null;
        int slot=sourceBirthCounter%target.highWaterMark;
        if(slot<0||slot>=target.particles.length)return null; // source would address outside the ring only after signed counter overflow
        return new SourceTargetSelection(target,target.particles[slot]);
    }

    private void inheritSourceTargetPosition(ArenaLiveParticle current) {
        SourceTargetSelection selected=sourceTargetSelection(sourcePositionTargetEmitterIndex);
        if(selected==null)return;
        SourceParticleVelocityDirection.Vector target;
        if(selected.emitter==this&&selected.particle==current)target=new SourceParticleVelocityDirection.Vector(current.posX,current.posY,current.posZ);
        else target=selected.particle.sourceSpatial==null?SourceParticleVelocityDirection.Vector.ZERO:selected.particle.sourceSpatial.position;
        var delta=target.subtract(sourceFrame.owner());
        current.posX+=delta.x();current.posY+=delta.y();current.posZ+=delta.z();
    }

    private SourceParticleSpatialState.TargetVelocity sourceTargetVelocity(ArenaLiveParticle current) {
        SourceTargetSelection selected=sourceTargetSelection(sourceVelocityTargetEmitterIndex);
        if(selected==null)return SourceParticleSpatialState.TargetVelocity.NONE;
        var multiplier=rng.vector(def.colorMultiplierRange210);
        boolean self=selected.emitter==this&&selected.particle==current;
        var velocity=self||selected.particle.sourceSpatial==null?SourceParticleVelocityDirection.Vector.ZERO:selected.particle.sourceSpatial.velocity;
        return new SourceParticleSpatialState.TargetVelocity(velocity,multiplier,self);
    }

    private SourceParticleSpatialState requireSourceSpatial(ArenaLiveParticle p){
        if(p.sourceSpatial==null)throw new IllegalStateException("live source particle lacks native spatial carriers");return p.sourceSpatial;
    }

    private void publishSourceSpatial(ArenaLiveParticle p){
        var position=p.sourceSpatial.displayPosition(sourceFrame.displayScale());var previous=p.sourceSpatial.displayPrevious(sourceFrame.displayScale());var velocity=p.sourceSpatial.displayVelocity(sourceFrame.displayScale());
        p.posX=position.x();p.posY=position.y();p.posZ=position.z();p.prevPosX=previous.x();p.prevPosY=previous.y();p.prevPosZ=previous.z();p.velX=velocity.x();p.velY=velocity.y();p.velZ=velocity.z();
    }


    /**
     * Linear interpolation between {@code a} and {@code b} by factor {@code t}.
     * When {@code t}=0 returns {@code a}, when {@code t}=1 returns {@code b}.
     */
    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
