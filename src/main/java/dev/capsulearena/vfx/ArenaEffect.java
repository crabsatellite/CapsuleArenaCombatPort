package dev.capsulearena.vfx;

import net.minecraft.world.phys.Vec3;
import dev.capsulearena.client.animation.AnimationBinding;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Runtime instance of a complete ZFX particle effect.
 * <p>
 * Owns a list of {@link ArenaEmitter} instances (one per emitter in the {@link ArenaEffectDef})
 * and a world-space transform. Optionally attached to a bone on a {@link AnimationBinding}
 * for live tracking of skeletal attachment points.
 * <p>
 * Reference: current original client CEffect::TruthUpdate at {@code 0x00BFE280}.
 */
public final class ArenaEffect {
    /** Persistent adapter ownership, not a native CEffect field. A prepared
     * resource can leave the legacy combined adapter once, never return to it.
     * The token is the exact live model-bank generation, not a form/path/id. */
    private Object sourceModelLogicalOwner;
    /** Authenticated Global CEffect children have no independent scene root.
     * Their exact live CModel instance, not an entity cleanup id, owns Push.
     * Ordinary logical ownership and CEffect Play/Stop remain independent. */
    private boolean sourceParentPushRequired,sourceParentPushAdmitted;
    private Object sourceParentPushOwner;
    public void requireSourceParentPush(Object owner){
        sourceParentPushRequired=true;sourceParentPushOwner=owner;sourceParentPushAdmitted=false;
    }
    public void beginSourceParentPushFrame(){if(sourceParentPushRequired)sourceParentPushAdmitted=false;}
    public void admitSourceParentPush(Object owner,boolean traversed){
        if(sourceParentPushRequired&&sourceParentPushOwner!=null&&sourceParentPushOwner==owner&&traversed&&isBoneAttached())
            sourceParentPushAdmitted=true;
    }
    public boolean requiresSourceParentPush(){return sourceParentPushRequired;}
    public boolean wasSourceParentPushAdmitted(){return !sourceParentPushRequired||sourceParentPushAdmitted;}
    public boolean isSourceAttachedToModel(Object model){return isBoneAttached()&&boneAttachment.getModel()==model;}

    public void claimSourceModelLogicalOwner(Object owner) {
        java.util.Objects.requireNonNull(owner, "exact live model-bank owner required");
        if (!sourceModelResourceOwned)
            throw new IllegalStateException("only a prepared model resource may change logical owner");
        if (sourceModelLogicalOwner != null && sourceModelLogicalOwner != owner)
            throw new IllegalStateException("effect already belongs to another logical model generation");
        sourceModelLogicalOwner = owner;
    }

    public boolean hasSourceModelLogicalOwner() { return sourceModelLogicalOwner != null; }
    public boolean belongsToSourceModelLogicalOwner(Object owner) {
        return owner != null && sourceModelLogicalOwner == owner;
    }

    /** Standalone ZFX source-world units use the shared 40:1 scene adapter. */
    public static final float STANDALONE_SOURCE_WORLD_UNIT_SCALE =
            dev.capsulearena.combat.ArenaCombatSpatialAdapter.SOURCE_RANGE_RAW_TO_BLOCKS;

    // =========================================================================
    // Identity
    // =========================================================================

    /** Unique ID assigned by {@link ArenaEffectManager}. */
    public final int effectId;

    /** The entity this effect belongs to (or -1 if world-space / unattached). */
    public final int entityId;

    /** Immutable definition this instance was created from. */
    public final ArenaEffectDef def;

    // =========================================================================
    // Emitters
    // =========================================================================

    /** One runtime emitter per emitter definition. Unmodifiable after construction. */
    private final List<ArenaEmitter> emitters;
    /** Shared visual CRT stream also consumed by effect-level reset ranges. */
    private final SourceCrtRandom rng;

    // =========================================================================
    // World transform
    // =========================================================================

    /**
     * World-space position of this effect.
     * Updated each tick when bone-attached (via {@link #boneAttachment}).
     */
    private Vec3 position;

    /**
     * Previous tick's world-space position, used for render-time interpolation.
     * Without this, particles snap to 20 TPS positions while the entity moves smoothly
     * at the render frame rate, causing visible lag during fast movement.
     */
    private Vec3 prevPosition;

    private final SourceEffectParentState sourceParentState = new SourceEffectParentState();
    private final SourceEffectOpacityState sourceOpacityState = new SourceEffectOpacityState();
    private Vec3 sourceWorldPositionSnapshot;
    private Vec3 sourcePreviousCommittedPosition;
    private float[] sourceWorldBasisSnapshot;
    private float sourceWorldScaleSnapshot;
    private Vec3 sourceScaleRatiosSnapshot;
    /** Committed +17C and +130 are valid independently of the Mode1 latch. */
    private float[] sourceCommittedWorld;
    private SourceParticleVelocityDirection.Vector sourceCommittedOwner;
    private SourceParticleVelocityDirection.Vector sourceOracleLocalOwner;
    /** Explicit free-scene input after a real parent release, not a fake detach. */
    private boolean sourceStandaloneAfterDetach;
    private boolean sourceStandaloneLinearComplete;
    private float[] sourceParentRenderRoot;
    /** Read-only evidence of the actual BFE280 parent read. Never used by
     * simulation, attachment or renderer decisions; populated only in tests. */
    public record ParentSample(boolean attached,List<Integer> node,List<Integer> root) {
        public ParentSample {node=List.copyOf(node);root=List.copyOf(root);}
    }
    private ParentSample lastParentSample;
    public ParentSample lastParentSample(){return lastParentSample;}

    /**
     * World-space rotation (Euler YXZ, degrees) — matches ZFX effect header rotation field.
     * Rarely used; most original effects are zero-rotation.
     */
    private Vec3 rotation;

    /**
     * World-space scale multiplier.
     * Applied on top of per-emitter particle size ranges.
     */
    private float scale;
    /** OBS child-resource transform applied before bone attachment. */
    private Vec3 sourceAttachmentPosition = Vec3.ZERO;
    private Vec3 sourceAttachmentRotationDegrees = Vec3.ZERO;
    private Vec3 sourceAttachmentScale = new Vec3(1.0, 1.0, 1.0);
    /** Native +13C owner motion and +148 emitter offset; all packaged definitions are zero. */
    private final SourceParticleVelocityDirection.Vector sourceOwnerMotion;
    private SourceParticleVelocityDirection.Vector sourceEmitterOffset;
    /** Native CEffect+0x154 global auto-reset countdown. */
    private float sourceEffectAutoResetTime;

    // =========================================================================
    // Bone attachment
    // =========================================================================

    /**
     * Name of the bone this effect is attached to (e.g. {@code "booster_01"}, {@code "GUN"}).
     * Null if the effect is free-standing (world-space position only).
     */
    private String boneName;

    /**
     * Live {@link AnimationBinding} of the entity this effect tracks.
     * Non-null only when {@link #boneName} is set. The binding is updated each render
     * frame by {@link dev.capsulearena.client.renderer.UnitMeshRenderer}, and we read
     * the bone's world TM here during {@link #tick} to keep position current.
     * <p>
     * Intentionally a direct reference rather than a weak ref — the binding is owned
     * by the renderer's per-entity anim state and lives as long as the entity renders.
     */
    private AnimationBinding boneAttachment;

    /**
     * Transform parameters used to convert from model-space bone TM to world position.
     * Must be set alongside {@link #boneAttachment} via {@link #attachToBone}.
     * Updated each render frame via {@link #updateBoneTransform}.
     * <p>
     * Transform chain (mirrors {@code UnitMeshRenderer::extractBoosterPositions}):
     * bone TM (model space) → floor offset → scale → DX→GL Z-negate → yaw → entity world pos.
     */
    private float boneModelScale;
    private float boneFloorMinY;
    private float boneEntityYaw;      // degrees (current tick)
    private float bonePrevEntityYaw;  // degrees (previous tick, for render interpolation)
    private Vec3 boneEntityPos;       // entity world position at last updateBoneTransform call

    /**
     * Full linear basis from effect-local ZFX coordinates to Minecraft world
     * coordinates. Bone-attached OBS effects derive this from the live bone world
     * matrix so sprite emitters inherit weapon/booster orientation, not just the
     * entity yaw.
     * <p>
     * Stored as three world-space local axes:
     * local X = (basisXX, basisXY, basisXZ), etc.
     */
    private float basisXX = 1f, basisXY = 0f, basisXZ = 0f;
    private float basisYX = 0f, basisYY = 1f, basisYZ = 0f;
    private float basisZX = 0f, basisZY = 0f, basisZZ = 1f;

    // =========================================================================
    // Lifecycle state
    // =========================================================================

    /** Total elapsed simulation time (seconds). */
    private float elapsedTime;
    private final SourceEffectFirstInitialization sourceFirstInitialization=new SourceEffectFirstInitialization();
    private FirstTruthUpdateSnapshot firstTruthUpdateSnapshot;
    public record FirstTruthUpdateSnapshot(SourceEffectFirstInitialization.Initialization initialization,
                                          float seconds,int randomAfterUpdate,List<EmitterFirstUpdate> emitters){}
    public record EmitterFirstUpdate(boolean initialized,int resets,float elapsed,List<Float> particleUpdateDeltas){}
    public FirstTruthUpdateSnapshot getFirstTruthUpdateSnapshot(){return firstTruthUpdateSnapshot;}
    /** Opaque reference identity, not an exposed mutable parent/effect handle. */
    public static final class IdentityToken {
        private final Object value;
        private IdentityToken(Object value){this.value=value;}
        public boolean matches(Object candidate){return value==candidate;}
        @Override public boolean equals(Object other){return other instanceof IdentityToken token&&token.value==value;}
        @Override public int hashCode(){return System.identityHashCode(value);}
    }
    /** Effect-level baseline only. No TruthUpdate, parent sampling, random
     * consumption, lifetime advance or initialization occurs during this read.
     * Not a reserved type-6 transaction or a particle-pool/host-clock receipt. */
    public record StateSnapshot(int effectId,int entityId,IdentityToken identity,IdentityToken definitionIdentity,String path,
            boolean attached,String bone,IdentityToken parentIdentity,boolean resourceOwned,boolean persistent,
            boolean parked,boolean everAttached,boolean standaloneAfterDetach,boolean childOwnsExpiry,boolean sceneOwnsExpiry,
            java.util.List<Long> pendingPosition,java.util.List<Long> pendingRotation,java.util.List<Long> pendingScale,
            java.util.List<Integer> committedWorld,SourceParticleVelocityDirection.Vector committedOwner,boolean mode1Latched,
            boolean initialized,boolean firstTruthUpdatePresent,float logicalLifetime,boolean logicalActive,
            boolean autoDestroy,boolean autoReset,boolean stopped,float autoResetCountdown,float elapsed,
            boolean renderEnabled,boolean childRenderAdmitted,java.util.List<Integer> parentRoot,
            float parentScale,float parentFloor,float parentYaw,float parentPreviousYaw,java.util.List<Long> parentPosition,
            long resets,long restores,long forcedEnds,long setForcedEnds,IdentityToken logicalOwnerIdentity,
            boolean parentPushRequired,boolean parentPushAdmitted,IdentityToken parentPushOwner){
        public StateSnapshot {
            pendingPosition=java.util.List.copyOf(pendingPosition);pendingRotation=java.util.List.copyOf(pendingRotation);
            pendingScale=java.util.List.copyOf(pendingScale);committedWorld=java.util.List.copyOf(committedWorld);
            parentRoot=java.util.List.copyOf(parentRoot);parentPosition=java.util.List.copyOf(parentPosition);
        }
    }
    private static java.util.List<Long> vectorBits(Vec3 value){return value==null?java.util.List.of():java.util.List.of(
            Double.doubleToRawLongBits(value.x),Double.doubleToRawLongBits(value.y),Double.doubleToRawLongBits(value.z));}
    private static java.util.List<Integer> matrixBits(float[] value){
        if(value==null)return java.util.List.of();var bits=new java.util.ArrayList<Integer>(value.length);
        for(float f:value)bits.add(Float.floatToRawIntBits(f));return java.util.List.copyOf(bits);
    }
    public StateSnapshot stateSnapshot(){
        return new StateSnapshot(effectId,entityId,new IdentityToken(this),new IdentityToken(def),def.sourcePath,
                isBoneAttached(),boneName,boneAttachment==null?null:new IdentityToken(boneAttachment),sourceModelResourceOwned,
                sourceControllerPersistent,sourceModelParked,sourceEverAttached,sourceStandaloneAfterDetach,
                sourceModelChildOwnsExpiry,sourceSceneObjectOwnsExpiry,vectorBits(sourceAttachmentPosition),
                vectorBits(sourceAttachmentRotationDegrees),vectorBits(sourceAttachmentScale),matrixBits(sourceCommittedWorld),
                sourceCommittedOwner,sourceParentState.isLocked(),sourceFirstInitialization.initialized(),firstTruthUpdateSnapshot!=null,
                sourceLogicalLifetimeSeconds,isSourceLogicalActive(),sourceAutoDestroy,sourceAutoReset,stopped,sourceEffectAutoResetTime,
                elapsedTime,renderEnabled,sourceChildRenderAdmitted,matrixBits(sourceParentRenderRoot),boneModelScale,boneFloorMinY,
                boneEntityYaw,bonePrevEntityYaw,vectorBits(boneEntityPos),sourceExplicitResetCount,sourceForcedRestoreCount,
                sourceForcedEndCount,sourceSetForcedEndCount,
                sourceModelLogicalOwner==null?null:new IdentityToken(sourceModelLogicalOwner),
                sourceParentPushRequired,sourceParentPushAdmitted,sourceParentPushOwner==null?null:new IdentityToken(sourceParentPushOwner));
    }
    public boolean isSourceInitialized(){return sourceFirstInitialization.initialized();}
    private float sourceLogicalLifetimeSeconds;
    private boolean sourceAutoDestroy, sourceAutoReset;
    private long sourceForcedEndCount, sourceSetForcedEndCount;
    public void advanceSourceLogicalLifetime(float seconds) {
        if (Float.isFinite(seconds) && seconds >= 0) sourceLogicalLifetimeSeconds += seconds;
    }

    /** True after {@link #stop()} is called — no new spawns, existing particles finish. */
    private boolean stopped;

    /**
     * Independent node-visibility adapter. Node-hidden effects retain identity
     * and keep simulating; inherited opacity separately gates the native queue.
     * Full source HIDE traversal is not certified by this adapter policy.
     */
    private boolean renderEnabled = true;
    /** BEA3E0 parent+108 is a traversal gate, not the effect's own visibility.
     * Logical BFD450 still runs; no BFE7C0/TruthUpdate call for that child. */
    private boolean sourceChildRenderAdmitted=true;
    public void setSourceChildRenderAdmission(boolean admitted){sourceChildRenderAdmitted=admitted;}
    public boolean isSourceChildRenderAdmitted(){return sourceChildRenderAdmitted;}
    public float getSourceLogicalLifetimeSeconds(){return sourceLogicalLifetimeSeconds;}
    /** A child of the parked CModel is retained, but not admitted to its scene/render queue. */
    private boolean sourceModelParked;
    private boolean sourceEverAttached;
    public boolean wasSourceEverAttached() { return sourceEverAttached; }
    public boolean isSourceModelParked() { return sourceModelParked; }
    public void setSourceModelParked(boolean parked) { sourceModelParked = parked; }

    /** Reversible CUnit weapon-light controller state. */
    /** Global_Script objects live until their owning model is destroyed. */
    private boolean sourceControllerPersistent;
    private boolean sourceModelResourceOwned;
    /** Direct new CEffect children (+109=0), e.g. CSkill activation flash,
     * are removed by BEA570 when BFD450's logical deadline returnsfalse. */
    private boolean sourceModelChildOwnsExpiry;
    private boolean sourceSceneObjectOwnsExpiry;
    /** 649A10 polls BFD450 even when an MC owner id is only a cleanup tag. */
    public void setSourceSceneObjectOwnsExpiry(boolean value){sourceSceneObjectOwnsExpiry=value;}
    public void setSourceModelChildOwnsExpiry(boolean value){sourceModelChildOwnsExpiry=value;}
    public void setSourceModelResourceOwned(boolean owned) {
        if (!owned && hasSourceModelLogicalOwner())
            throw new IllegalStateException("logical-owned resource cannot lose its prepared bank ownership");
        sourceModelResourceOwned = owned;
    }
    public boolean isSourceModelResourceOwned() { return sourceModelResourceOwned; }
    /** Explicit CEffect::Reset calls, distinct from automatic per-emitter reset. */
    private long sourceExplicitResetCount;
    /** Literal ForcedRestore calls, including reuse of an existing effect resource. */
    private long sourceForcedRestoreCount;

    // =========================================================================
    // Constructor
    // =========================================================================

    /**
     * Create a new effect instance.
     *
     * @param effectId unique ID from {@link ArenaEffectManager}
     * @param entityId owning entity ID, or -1 if world-space
     * @param def      immutable effect definition
     * @param position initial world position
     */
    public ArenaEffect(int effectId, int entityId, ArenaEffectDef def, Vec3 position) {
        this(effectId,entityId,def,position,new SourceCrtRandom((int)((long)effectId*6364136223846793005L+1442695040888963407L)));
    }

    ArenaEffect(int effectId,int entityId,ArenaEffectDef def,Vec3 position,SourceCrtRandom rng) {
        this.effectId = effectId;
        this.entityId = entityId;
        this.def = def;
        this.position = position;
        this.prevPosition = position;
        this.rotation = Vec3.ZERO;
        this.scale = defaultParticleScale();
        this.elapsedTime = 0f;
        this.stopped = false;
        this.rng = rng;
        this.sourceAutoDestroy = def.effectFlag0C;
        this.sourceAutoReset = def.sourceAutoResetAllEmitters;

        List<ArenaEmitter> emList = new ArrayList<>(def.emitters.size());
        for (ArenaEmitterDef emDef : def.emitters) {
            var emitter = new ArenaEmitter(emDef, rng);
            emitter.bindSourceEffectSize(def);
            emList.add(emitter);
        }
        this.emitters = Collections.unmodifiableList(emList);
        // Binary ZFX construction leaves CParticleEmitter +0x170/+0x174 at -1.
        // The source txt/TXT loader is the only authenticated nonnegative producer;
        // the shipped archive contains only binary ZFX. Keep sibling identity for
        // explicitly supplied text/controller effects without guessing package data.
        for (ArenaEmitter emitter : emList) emitter.bindSourceTargetEmitters(this.emitters,-1,-1);
        this.sourceOwnerMotion = new SourceParticleVelocityDirection.Vector(
                (float)def.rotation.x,(float)def.rotation.y,(float)def.rotation.z);
        this.sourceEmitterOffset = new SourceParticleVelocityDirection.Vector(
                (float)def.position.x,(float)def.position.y,(float)def.position.z);
        this.sourceEffectAutoResetTime=def.unknownFloat154;
        // Host creation placement is finite before Init, without latching Mode1
        // or pretending a constructor is a native TruthUpdate.
        commitSourceWorld(pendingStandaloneWorld(),scale);
        sourceCommittedOwner=SourceEffectParentState.particleOwner(def.trailerFlag39,
                standaloneOwner(),sourceCommittedWorld);
    }

    /**
     * Configure current-EXE emitter +0x170/+0x174 linkage for an authenticated
     * external text/controller producer. The packaged ZFX loader does not derive
     * these indices from unknown serialized floats, and all shipped effects are ZFX.
     */
    public void configureSourceTargetEmitters(int emitterIndex,int positionTargetIndex,int velocityTargetIndex) {
        if(emitterIndex<0||emitterIndex>=emitters.size())throw new IndexOutOfBoundsException("source emitter index");
        emitters.get(emitterIndex).bindSourceTargetEmitters(emitters,positionTargetIndex,velocityTargetIndex);
    }

    // =========================================================================
    // Bone attachment
    // =========================================================================

    /**
     * Attach this effect to a named bone on an animated entity.
     * <p>
     * Once attached, each call to {@link #tick} will read the bone's current world TM
     * from the binding and update {@link #position} accordingly.
     * <p>
     * The transform parameters must match those used in
     * {@link dev.capsulearena.client.renderer.UnitMeshRenderer} bone position extraction.
     *
     * @param binding      the entity's live animation binding
     * @param boneName     literal CModel node name (case/whitespace sensitive)
     * @param modelScale   renderer scale factor (e.g. 0.15f for standard units)
     * @param floorMinY    floor offset (Y minimum from idle pose, matching renderer)
     * @param entityPos    entity world position
     * @param entityYaw    current entity yaw in degrees
     */
    public boolean attachToBone(AnimationBinding binding, String boneName,
                                float modelScale, float floorMinY,
                                Vec3 entityPos, float entityYaw) {
        boolean changed = this.boneAttachment != binding
                || this.boneName == null
                || !this.boneName.equals(boneName)
                || Float.compare(this.boneModelScale, modelScale) != 0
                || Float.compare(this.boneFloorMinY, floorMinY) != 0;
        this.boneAttachment = binding;
        this.sourceEverAttached = true;
        this.boneName = boneName;
        this.boneModelScale = modelScale;
        this.boneFloorMinY = floorMinY;
        this.boneEntityPos = entityPos;
        this.sourceParentRenderRoot = null;
        this.bonePrevEntityYaw = this.boneEntityYaw;
        this.boneEntityYaw = entityYaw;
        return changed;
    }

    /**
     * Bone-attached ZFX local units pass through the same source model world
     * matrix as their parent node. OBS child scale is applied separately; there
     * is no extra particle-only 0.05 factor in the source renderer.
     */
    public static float particleScaleForModelScale(float modelScale) {
        if (!Float.isFinite(modelScale) || modelScale <= 0f) {
            return defaultParticleScale();
        }
        return modelScale;
    }

    public static float defaultParticleScale() {
        return STANDALONE_SOURCE_WORLD_UNIT_SCALE;
    }

    /** Apply source OBS POSITION/ROTATION/SCALE to this child effect resource. */
    public void setSourceAttachmentTransform(Vec3 position, Vec3 rotationDegrees,
                                             Vec3 scale) {
        this.sourceAttachmentPosition = finiteOr(position, Vec3.ZERO);
        this.sourceAttachmentRotationDegrees = finiteOr(rotationDegrees, Vec3.ZERO);
        Vec3 cleanScale = finiteOr(scale, new Vec3(1.0, 1.0, 1.0));
        this.sourceAttachmentScale = cleanScale;
        if(sourceEverAttached||sourceModelResourceOwned){sourceStandaloneAfterDetach=false;sourceStandaloneLinearComplete=false;}
        this.scale = particleScaleForModelScale(boneModelScale)
                * maximumSourceAttachmentScale();
    }

    private static Vec3 finiteOr(Vec3 value, Vec3 fallback) {
        return value != null && Double.isFinite(value.x)
                && Double.isFinite(value.y) && Double.isFinite(value.z)
                ? value : fallback;
    }

    private float maximumSourceAttachmentScale() {
        return (float) Math.max(1.0E-6,
                Math.max(Math.abs(sourceAttachmentScale.x),
                        Math.max(Math.abs(sourceAttachmentScale.y), Math.abs(sourceAttachmentScale.z))));
    }

    /**
     * Detach from the parent bone and restore the effect's own local transform.
     * <p>
     * Original {@code CEffect::TruthUpdate} composes {@code local * parentWorld}
     * into {@code CEffect+0x17c} only while {@code CSceneObject+0xf8} is non-null.
     * After either detach API clears that pointer, the next update copies the
     * unchanged local matrix at {@code +0x10} into {@code +0x17c}; it does not
     * retain the last composed bone-world transform.
     */
    public void detachFromBone() {
        if(sourceParentPushRequired)sourceParentPushAdmitted=false;
        this.boneAttachment = null;
        this.boneName = null;
        this.boneEntityPos = null;
        this.sourceParentRenderRoot = null;
    }

    private void restoreSourceLocalTransformAfterDetach() {
        float unit = defaultParticleScale();
        Vec3 localWorld = new Vec3(
                sourceAttachmentPosition.x * unit,
                sourceAttachmentPosition.y * unit,
                -sourceAttachmentPosition.z * unit);
        // Detach is an immediate matrix-parent change in the source frame, not
        // a Minecraft simulation interval to smooth from the old bone position.
        this.position = localWorld;
        this.prevPosition = localWorld;
        this.scale = unit * maximumSourceAttachmentScale();
        // Identity source local matrix observed through the DX -> Minecraft
        // coordinate adapter. Attachment rotation/scale remain applied by
        // sourceAttachmentVector().
        this.basisXX = 1f; this.basisXY = 0f; this.basisXZ = 0f;
        this.basisYX = 0f; this.basisYY = 1f; this.basisYZ = 0f;
        this.basisZX = 0f; this.basisZY = 0f; this.basisZZ = -1f;
        this.bonePrevEntityYaw = 0f;
        this.boneEntityYaw = 0f;
    }

    /**
     * Update the entity transform parameters for the bone attachment.
     * Called by {@link ArenaEffectManager} each tick/render frame for attached effects.
     *
     * @param entityPos current entity world position
     * @param entityYaw current entity yaw in degrees
     */
    public void updateBoneTransform(Vec3 entityPos, float entityYaw) {
        this.boneEntityPos = entityPos;
        this.bonePrevEntityYaw = this.boneEntityYaw;
        this.boneEntityYaw = entityYaw;
    }

    /** Additional rendered parent root (ordinary actor/Fang), not a final world
     * snapshot. The live node is still queried at the next TruthUpdate. */
    public void setSourceParentRenderRoot(float[] root){
        if(root==null||root.length!=16||!isBoneAttached())throw new IllegalArgumentException("complete attached parent root required");
        for(float value:root)if(!Float.isFinite(value))throw new IllegalArgumentException("finite parent root required");
        sourceParentRenderRoot=root.clone();
    }

    // =========================================================================
    // Simulation tick
    // Current original client CEffect::TruthUpdate @ 0x00BFE280
    // =========================================================================

    /**
     * Advance all emitters by {@code deltaSeconds}.
     * <p>
     * If bone-attached, the world position is updated from the live bone TM first.
     * CEffectCommon+0x39 decides whether emitter particles are rendered through
     * this effect transform or transformed into world space at birth/update time.
     *
     * @param deltaSeconds seconds since last tick
     */
    public void tick(float deltaSeconds) {
        if (sourceModelParked) return;
        truthUpdate(deltaSeconds);
    }

    /** BFE280 itself has no model-parking gate. A direct BFD450 Init may
     * execute its recursive .001 call while the resource is detached. */
    private void truthUpdate(float deltaSeconds) {
        captureSourceWorldTransform();
        initializeSourceController();
        elapsedTime += deltaSeconds;

        boolean allInactiveBefore=!emitters.isEmpty();
        // BFE3D4 checks the live +210 BEFORE updating this frame. A completed
        // soft end becomes a hard end on the following TruthUpdate.
        boolean forceEndAfterUpdate=false;

        // Tick all emitters, passing effect-level scale, world position, and
        // effect-local orientation basis.
        for (ArenaEmitter em : emitters) {
            // BFE280 checks emitter+178 before Init, timers and particle work.
            // BFD450 below deliberately has a different, hidden-independent loop.
            if (em.isSourceHidden()) continue;
            // Native C3E690/Reset is interleaved with this emitter's FIRST
            // update. Pre-initializing every sibling would reorder shared RNG.
            em.initializeSourceControllerIfNeeded();
            allInactiveBefore &= em.isSourceInactive();
            if(!em.isSourceHidden()&&em.sourceControl().maximum()<=0)forceEndAfterUpdate=true;
            Vec3 committed=getPosition();
            em.tick(deltaSeconds, getScale(), committed.x, committed.y, committed.z, this);
        }
        if (forceEndAfterUpdate) forcedEndSourceController();
        // EffectCommon+0x0D owns a separate all-emitter reset controller. It
        // runs only when every emitter was already inactive on entry, never in
        // the same frame that UpdateParticles first sets +0x189.
        if(def.sourceAutoResetAllEmitters&&allInactiveBefore&&!sourceAutoDestroy&&!stopped){
            sourceEffectAutoResetTime-=deltaSeconds;
            if(sourceEffectAutoResetTime<=0f){
                var offset=rng.vector(def.sourceAutoResetEmitterOffsetRange);sourceEmitterOffset=offset;
                sourceEffectAutoResetTime=rng.range(def.sourceAutoResetTimeRange[0],def.sourceAutoResetTimeRange[1]);
                for(ArenaEmitter emitter:emitters)emitter.reset();
            }
        }
        // Native TruthUpdate refreshes root opacity AFTER the particle consumers.
        sourceOpacityState.refresh();
    }

    /** BFE8A0 is not InitTransform: range samples, clock reset, recursive .001.
     * Reset/ForcedRestore do not clear native +12D and therefore do not replay it.
     */
    public void initializeSourceControllerIfNeeded(){
        if(sourceModelParked)return;
        initializeSourceController();
    }

    private void initializeSourceController(){
        var admission=sourceFirstInitialization.begin(rng,def.sourceAutoResetEmitterOffsetRange,def.sourceAutoResetTimeRange);
        if(admission==null)return;
        sourceEmitterOffset=admission.offset();sourceEffectAutoResetTime=admission.countdown();
        sourceLogicalLifetimeSeconds=0;
        truthUpdate(SourceEffectFirstInitialization.FIRST_TRUTH_UPDATE_SECONDS);
        var rows=new ArrayList<EmitterFirstUpdate>();
        for(var emitter:emitters){
            var deltas=new ArrayList<Float>();for(int i=0;i<emitter.getSourceUpdateDeltaCount();i++)deltas.add(emitter.getSourceUpdateDelta(i));
            rows.add(new EmitterFirstUpdate(emitter.isSourceInitialized(),emitter.getSourceResetCount(),emitter.getElapsedTime(),List.copyOf(deltas)));
        }
        firstTruthUpdateSnapshot=new FirstTruthUpdateSnapshot(admission,SourceEffectFirstInitialization.FIRST_TRUTH_UPDATE_SECONDS,rng.state(),List.copyOf(rows));
    }

    /** Explicit initialized POD boundary for old source oracles whose native
     * fixtures supply +12D/+1A0=1 and execute Reset before their sampled window.
     */
    void restoreNativeInitializedOracleFixture(){
        if(!Boolean.getBoolean("capsulearena.tests.enabled")&&!Boolean.getBoolean("capsulearena.tests.isolatedWorld"))throw new IllegalStateException("native oracle fixture is test-only");
        sourceFirstInitialization.restoreInitializedOracleFixture();
        for(var emitter:emitters)emitter.initializeSourceControllerIfNeeded();
    }


    /** Render-queue entry point; kept separate from a single TruthUpdate step. */
    public float getSourceOpacity(){return sourceOpacityState.opacity();}
    public boolean wasSourceRenderQueueEntered(){return wasSourceParentPushAdmitted()&&sourceChildRenderAdmitted&&sourceOpacityState.queueEntered();}
    public void setSourceOpacity(float value){sourceOpacityState.setOpacity(value);}
    public void bindSourceOpacityRoot(SourceEffectOpacityState.Root root){sourceOpacityState.bind(root);}
    public void refreshSourceOpacityFromRoot(){sourceOpacityState.refresh();}

    /** BFD450 over a supplied logical +14 value. No render/parking gate and no
     * consume-once deduplication: type 6 may call this twice with the same value.
     * The caller owns clock admission; this method does not invent elapsed time.
     * Native root sort-depth is not represented by this adapter. */
    public boolean updateSourceLogical(float logicalSeconds) {
        if (!Float.isFinite(logicalSeconds) || logicalSeconds < 0)
            throw new IllegalArgumentException("finite nonnegative logical effect time required");
        initializeSourceController();
        advanceSourceLogicalLifetime(logicalSeconds);
        for (var emitter : emitters) emitter.initializeSourceLogicalControllerIfNeeded();
        if (isBoneAttached()) sourceOpacityState.refresh();
        return isSourceLogicalActive();
    }

    /** Existing Minecraft render-delta logical adapter, retained explicitly.
     * This is NOT the native timer+14 producer or native callback admission.
     * Keep that scheduling frontier separate from the real BFD450 body. */
    public void advanceRenderFrame(float deltaSeconds) {
        if (hasSourceModelLogicalOwner())
            throw new IllegalStateException("logical-owned resource cannot reenter combined render adapter");
        if (sourceModelParked) return;
        boolean logicalActive = updateSourceLogical(deltaSeconds);
        // BEA570 removes an expired owned child from its parent's list, clears
        // +F8, and retains the resource (+109=1). It cannot keep drawing or be
        // reattached by the passive bone-refresh bridge on the next frame.
        if (sourceModelResourceOwned && isBoneAttached() && !logicalActive) {
            detachFromBone(); sourceModelParked = true; return;
        }
        advanceRenderQueue(deltaSeconds);
    }

    /** BFE7C0 queue only. A render value never advances logical lifetime here. */
    public void advanceRenderQueue(float deltaSeconds) {
        if (sourceModelParked||!wasSourceParentPushAdmitted()) return;
        // Logical model publication can revive a queue which opacity previously
        // paused. The queue tests EC once, not again between its .2-second steps.
        sourceOpacityState.refreshPublishedLogicalUpdate();
        if(!sourceChildRenderAdmitted)return;
        sourceOpacityState.enterQueue();
        SourceEffectRenderClock.advance(deltaSeconds, sourceOpacityState.opacity(), seconds -> {
            tick(seconds);
            return !isFinished();
        });
    }

    /** Matrix-latch reset only; full native ForcedRestore lifecycle remains separate. */
    public void clearSourceWorldTransformSnapshot() {
        sourceParentState.clearWorldMatrixLatch();
    }

    private boolean hasSourceWorldCache() {
        return sourceCommittedWorld != null;
    }

    private void captureSourceWorldTransform() {
        boolean modelLocal=(sourceEverAttached||sourceModelResourceOwned)&&!sourceStandaloneAfterDetach;
        float[] local=modelLocal?pendingAttachmentLocal():pendingStandaloneWorld();
        if(sourceParentState.shouldSampleWorld(def.trailerFlag39)){
            float[] world=local;
            float scalar=modelLocal?defaultParticleScale()*maximumSourceAttachmentScale():scale;
            if(Boolean.getBoolean("capsulearena.tests.enabled")&&!isBoneAttached())lastParentSample=new ParentSample(false,List.of(),List.of());
            if(isBoneAttached()){
                float[] node=boneAttachment.getSourceNodeWorldTMExact(boneName);
                if(node==null||boneEntityPos==null)throw new IllegalStateException("attached effect has no exact live parent sample: "+boneName);
                float[] root=sourceParentRenderRoot!=null?sourceParentRenderRoot:boneAttachment.getCinematicRenderRoot();
                if(root==null)root=dev.capsulearena.client.render.SourceCinematicParentMatrix.meshRoot(boneModelScale,boneEntityYaw,boneFloorMinY,boneEntityPos.x,boneEntityPos.y,boneEntityPos.z);
                if(Boolean.getBoolean("capsulearena.tests.enabled"))lastParentSample=new ParentSample(true,matrixBits(node),matrixBits(root));
                float[] mesh=dev.capsulearena.client.render.SourceCinematicParentMatrix.meshNode(root,SourceEffectParentState.multiply(local,node));
                world=mesh.clone();
                for(int r=0;r<4;r++)for(int c=0;c<3;c++)world[r*4+c]=mesh[r*4+c]*((r==2)!=(c==2)?-40:40);
                scalar=boneModelScale*(modelLocal?maximumSourceAttachmentScale():scale*40);
            }
            commitSourceWorld(world,scalar);
            sourceParentState.commitWorldSample(def.trailerFlag39);
        }
        var owner=sourceOracleLocalOwner!=null?sourceOracleLocalOwner:new SourceParticleVelocityDirection.Vector(local[12],local[13],local[14]);
        sourceCommittedOwner=SourceEffectParentState.particleOwner(def.trailerFlag39,owner,sourceCommittedWorld);
    }

    private float[] pendingAttachmentLocal(){
        float[] m=SourceSpriteGeometry.identity();
        for(int axis=0;axis<3;axis++){
            var v=SourceObsAttachmentTransform.transform(axis==0?(float)sourceAttachmentScale.x:0,axis==1?(float)sourceAttachmentScale.y:0,axis==2?(float)sourceAttachmentScale.z:0,(float)sourceAttachmentRotationDegrees.x,(float)sourceAttachmentRotationDegrees.y,(float)sourceAttachmentRotationDegrees.z);
            m[axis*4]=v.x();m[axis*4+1]=v.y();m[axis*4+2]=v.z();
        }
        m[12]=(float)sourceAttachmentPosition.x;m[13]=(float)sourceAttachmentPosition.y;m[14]=(float)sourceAttachmentPosition.z;return m;
    }
    private float[] pendingStandaloneWorld(){
        float[] m=SourceSpriteGeometry.identity();float factor=scale*40;
        for(int axis=0;axis<3;axis++){
            var v=liveWorldVector(axis==0?1:0,axis==1?1:0,axis==2?1:0);
            m[axis*4]=v.x()*factor;m[axis*4+1]=v.y()*factor;m[axis*4+2]=-v.z()*factor;
        }
        m[12]=(float)(position.x*40);m[13]=(float)(position.y*40);m[14]=(float)(-position.z*40);return m;
    }
    private SourceParticleVelocityDirection.Vector standaloneOwner(){return new SourceParticleVelocityDirection.Vector((float)(position.x*40),(float)(position.y*40),(float)(-position.z*40));}
    private void commitSourceWorld(float[] world,float scalar){
        for(float value:world)if(!Float.isFinite(value))throw new IllegalArgumentException("finite committed effect matrix required");
        if(!Float.isFinite(scalar))throw new IllegalArgumentException("finite effect scalar required");
        sourcePreviousCommittedPosition=sourceWorldPositionSnapshot==null?new Vec3(world[12]/40.,world[13]/40.,-world[14]/40.):sourceWorldPositionSnapshot;
        sourceCommittedWorld=world.clone();sourceWorldPositionSnapshot=new Vec3(world[12]/40.,world[13]/40.,-world[14]/40.);sourceWorldScaleSnapshot=scalar;
        sourceScaleRatiosSnapshot=sourceAttachmentScale.scale(1.0/maximumSourceAttachmentScale());
        if(sourceWorldBasisSnapshot==null)sourceWorldBasisSnapshot=new float[9];
        float denominator=scalar*40;if(denominator==0)denominator=1;
        for(int axis=0;axis<3;axis++){sourceWorldBasisSnapshot[axis*3]=world[axis*4]/denominator;sourceWorldBasisSnapshot[axis*3+1]=world[axis*4+1]/denominator;sourceWorldBasisSnapshot[axis*3+2]=-world[axis*4+2]/denominator;}
    }
    /** Explicit replacement for the old oracle's non-native fake detach. */
    void supplyNativeLocalOwnerForOracle(Vec3 owner){
        if(!Boolean.getBoolean("capsulearena.tests.enabled")&&!Boolean.getBoolean("capsulearena.tests.isolatedWorld"))throw new IllegalStateException("supplied parent fixture is test-only");
        sourceOracleLocalOwner=new SourceParticleVelocityDirection.Vector((float)owner.x,(float)owner.y,(float)owner.z);
    }
    private void stageStandaloneAfterParentRelease(){
        if(isBoneAttached()||!sourceEverAttached||sourceStandaloneAfterDetach)return;
        restoreSourceLocalTransformAfterDetach();
        float[] basis=new float[9];
        for(int axis=0;axis<3;axis++){var v=liveWorldVector(axis==0?1:0,axis==1?1:0,axis==2?1:0);basis[axis*3]=v.x();basis[axis*3+1]=v.y();basis[axis*3+2]=v.z();}
        basisXX=basis[0];basisXY=basis[1];basisXZ=basis[2];basisYX=basis[3];basisYY=basis[4];basisYZ=basis[5];basisZX=basis[6];basisZY=basis[7];basisZZ=basis[8];
        sourceStandaloneAfterDetach=true;sourceStandaloneLinearComplete=true;
    }


    private void setBasisAxis(int axis, double dx, double dy, double dz, double cosY, double sinY) {
        double wx = dx * cosY + dz * sinY;
        double wz = -dx * sinY + dz * cosY;
        if (!Double.isFinite(wx) || !Double.isFinite(dy) || !Double.isFinite(wz))
            throw new IllegalArgumentException("non-finite source effect linear transform");
        // CEffect stores the full local*parent matrix. Axis length and literal
        // zero-scale axes are data, not directions to normalize or ignore.
        float x = (float) wx;
        float y = (float) dy;
        float z = (float) wz;
        switch (axis) {
            case 0 -> {
                basisXX = x; basisXY = y; basisXZ = z;
            }
            case 1 -> {
                basisYX = x; basisYY = y; basisYZ = z;
            }
            case 2 -> {
                basisZX = x; basisZY = y; basisZZ = z;
            }
            default -> {
                // unreachable
            }
        }
    }

    // =========================================================================
    // Finish / stop
    // =========================================================================

    /** BFD450 logical return, independent of CModelObs resource ownership and
     * emitter-pool exhaustion. Type-6 ATTACH consults this before ForcedRestore. */
    public boolean isSourceLogicalActive() {
        if (!sourceAutoDestroy || sourceAutoReset) return true;
        // BFD4A0 scans every common+20C, not emitter autoDestroy/pool state.
        for (var emitter : emitters) {
            if (!SourceEffectLifetime.expired(true, false, sourceLogicalLifetimeSeconds,
                    emitter.def.lifetimeMax)) return true;
        }
        return false;
    }

    /**
     * True when the effect is finished and safe to remove.
     * <p>
     * An effect is finished when:
     * <ul>
     *   <li>All emitters with {@code autoDestroy=true} have no alive particles, AND</li>
     *   <li>Either all emitters are autoDestroy, or the effect was explicitly stopped.</li>
     * </ul>
     * Effects that have no autoDestroy emitters run indefinitely until explicitly stopped.
     * <p>
     * Free game-object retirement also consumes CEffect logical Update at
     * BFD450 through 649A10. Attached model controllers retain their existing
     * ownership protocol; a false logical return must not delete their handles.
     */
    public boolean isFinished() {
        if(sourceModelChildOwnsExpiry||sourceSceneObjectOwnsExpiry)return !isSourceLogicalActive();
        if (sourceModelResourceOwned) return false; // CModelObs resource table, not emitter return, owns destruction
        if (emitters.isEmpty()) return true;
        if (sourceControllerPersistent && !stopped) return false;
        if (entityId < 0 && sourceAutoDestroy && !sourceAutoReset) {
            return !isSourceLogicalActive();
        }

        boolean anyNonAutoDestroy = false;
        for (ArenaEmitter em : emitters) {
            if (!em.def.autoDestroy) {
                anyNonAutoDestroy = true;
                continue;
            }
            if (!em.isFinished()) return false;
        }

        // If all autoDestroy emitters are done: finish only if stopped or no persistent emitters
        if (!anyNonAutoDestroy) return true;

        // Has persistent emitters — only finish when explicitly stopped
        return stopped && activeParticleCount() == 0;
    }

    /** Count of all alive particles across all emitters. */
    public int activeParticleCount() {
        int total = 0;
        for (ArenaEmitter em : emitters) total += em.getActiveCount();
        return total;
    }

    /**
     * Stop all emitters (no new particle spawns). Existing particles finish their lifetime.
     */
    public void stop() {
        stopped = true;
        for (ArenaEmitter em : emitters) em.stop();
    }

    // =========================================================================
    // Accessors
    // =========================================================================

    /** Current world-space position of this effect. */
    public Vec3 getPosition() { return sourceWorldPositionSnapshot; }

    /** Previous tick's world-space position (for render interpolation). */
    public Vec3 getPrevPosition() { return sourcePreviousCommittedPosition; }

    /**
     * Attached positions already include the animation/rider partial tick from
     * UnitMeshRenderer. Interpolating those again toward prevPosition (which
     * was the original spawn point) displaced the effect from its nozzle.
     * All modes consume the last committed native TruthUpdate frame. This
     * accessor never interpolates pending transforms or samples a live parent.
     *
     * @param partialTick interpolation factor [0..1]
     * @return last committed position
     */
    public Vec3 getInterpolatedPosition(float partialTick) {
        return sourceWorldPositionSnapshot;
    }

    /**
     * Set world-space position (used when not bone-attached, or by effect manager).
     * Also updates prevPosition on first set to avoid teleport artifacts.
     */
    public void setPosition(Vec3 pos) {
        stageStandaloneAfterParentRelease();
        if (this.position.equals(pos)) return;
        this.prevPosition = this.position;
        this.position = pos;
    }

    /** Entity yaw in degrees (for rotating RELATIVE particle offsets). */
    public float getEntityYaw() { return boneEntityYaw; }

    /** Transform an effect-local vector X component into Minecraft world space. */
    public float transformLocalVectorX(float x, float y, float z) {
        if (hasSourceWorldCache()) return x * sourceWorldBasisSnapshot[0] + y * sourceWorldBasisSnapshot[3] + z * sourceWorldBasisSnapshot[6];
        return liveWorldVector(x, y, z).x();
    }

    /** Transform an effect-local vector Y component into Minecraft world space. */
    public float transformLocalVectorY(float x, float y, float z) {
        if (hasSourceWorldCache()) return x * sourceWorldBasisSnapshot[1] + y * sourceWorldBasisSnapshot[4] + z * sourceWorldBasisSnapshot[7];
        return liveWorldVector(x, y, z).y();
    }

    /** Transform an effect-local vector Z component into Minecraft world space. */
    public float transformLocalVectorZ(float x, float y, float z) {
        if (hasSourceWorldCache()) return x * sourceWorldBasisSnapshot[2] + y * sourceWorldBasisSnapshot[5] + z * sourceWorldBasisSnapshot[8];
        return liveWorldVector(x, y, z).z();
    }

    private SourceMeshParticleRenderState.RotatedVector liveWorldVector(float x, float y, float z) {
        var local = sourceStandaloneLinearComplete?new SourceObsAttachmentTransform.Vector(x,y,z):sourceAttachmentVector(x, y, z);
        return new SourceMeshParticleRenderState.RotatedVector(
                local.x() * basisXX + local.y() * basisYX + local.z() * basisZX,
                local.x() * basisXY + local.y() * basisYY + local.z() * basisZY,
                local.x() * basisXZ + local.y() * basisYZ + local.z() * basisZZ);
    }

    private SourceObsAttachmentTransform.Vector sourceAttachmentVector(
            float x, float y, float z) {
        float maximum = maximumSourceAttachmentScale();
        float scaledX = x * (float) sourceAttachmentScale.x / maximum;
        float scaledY = y * (float) sourceAttachmentScale.y / maximum;
        float scaledZ = z * (float) sourceAttachmentScale.z / maximum;
        return SourceObsAttachmentTransform.transform(scaledX, scaledY, scaledZ,
                (float) sourceAttachmentRotationDegrees.x,
                (float) sourceAttachmentRotationDegrees.y,
                (float) sourceAttachmentRotationDegrees.z);
    }

    /** True when sprites use the effect transform (live for mode 0, latched for mode 1). */
    public boolean usesEffectTransformForSpriteRender() {
        return def.usesEffectTransformForSpriteRender();
    }

    /** True when particle vectors are transformed into world space at spawn/update. */
    public boolean bakesParticleTransformAtSpawn() {
        return def.bakesParticleTransformAtSpawn();
    }

    /** Get interpolated entity yaw for smooth render-time rotation. */
    public float getInterpolatedYaw(float partialTick) {
        // Handle yaw wraparound (e.g., 350° → 10° should interpolate through 360°/0°)
        float diff = boneEntityYaw - bonePrevEntityYaw;
        if (diff > 180f) diff -= 360f;
        if (diff < -180f) diff += 360f;
        return bonePrevEntityYaw + diff * partialTick;
    }

    /** World-space rotation (Euler YXZ, degrees). */
    public Vec3 getRotation() { return rotation; }
    public void setRotation(Vec3 rot) { this.rotation = rot; }

    /**
     * Install a world-space linear basis, preserving axis lengths. Ranged trace effects
     * use this for the current-client start-to-end orientation assembled by
     * {@code original client:0x006958E0}; it is independent from bone yaw.
     */
    public void setWorldBasis(Vec3 right, Vec3 up, Vec3 forward) {
        if (right == null || up == null || forward == null) return;
        stageStandaloneAfterParentRelease();
        setBasisAxis(0, right.x, right.y, right.z, 1.0, 0.0);
        setBasisAxis(1, up.x, up.y, up.z, 1.0, 0.0);
        setBasisAxis(2, forward.x, forward.y, forward.z, 1.0, 0.0);
    }

    /** World-space scale multiplier. */
    public float getScale() { return hasSourceWorldCache() ? sourceWorldScaleSnapshot : scale; }

    /** Complete native particle frame: raw owner, current world matrix and unit adapter. */
    public SourceParticleSpatialState.Frame sourceParticleFrame() {
        return new SourceParticleSpatialState.Frame(def.trailerFlag39,sourceCommittedOwner,sourceOwnerMotion,sourceEmitterOffset,sourceCommittedWorld.clone(),getScale());
    }
    public void setScale(float s) { stageStandaloneAfterParentRelease();this.scale = s; }
    public Vec3 getSourceAttachmentPosition() { return sourceAttachmentPosition; }
    public Vec3 getSourceAttachmentRotationDegrees() {
        return sourceAttachmentRotationDegrees;
    }
    public Vec3 getSourceAttachmentScale() { return sourceAttachmentScale; }
    public float getSourceAttachmentScaleRatioX() {
        if (hasSourceWorldCache()) return (float) sourceScaleRatiosSnapshot.x;
        return (float) sourceAttachmentScale.x / maximumSourceAttachmentScale();
    }
    public float getSourceAttachmentScaleRatioY() {
        if (hasSourceWorldCache()) return (float) sourceScaleRatiosSnapshot.y;
        return (float) sourceAttachmentScale.y / maximumSourceAttachmentScale();
    }
    public float getSourceAttachmentScaleRatioZ() {
        if (hasSourceWorldCache()) return (float) sourceScaleRatiosSnapshot.z;
        return (float) sourceAttachmentScale.z / maximumSourceAttachmentScale();
    }

    /** The bone name this effect is attached to, or null if free-standing. */
    public String getBoneName() { return boneName; }

    /** True if this effect is attached to a bone. */
    public boolean isBoneAttached() { return boneAttachment != null && boneName != null; }

    /** All emitter instances (unmodifiable). */
    public List<ArenaEmitter> getEmitters() { return emitters; }

    /** Total elapsed simulation time in seconds. */
    public float getElapsedTime() { return elapsedTime; }

    /** True after {@link #stop()} is called. */
    public boolean isStopped() { return stopped; }

    public boolean isRenderEnabled() { return !sourceModelParked && renderEnabled && wasSourceRenderQueueEntered(); }

    public void setRenderEnabled(boolean renderEnabled) {
        this.renderEnabled = renderEnabled;
    }

    /** Literal CEffect::ForcedRestore reset of all emitter controllers. */
    public void forcedRestoreSourceController(){
        sourceForcedRestoreCount++;
        sourceLogicalLifetimeSeconds = 0;
        sourceAutoDestroy = def.effectFlag0C; sourceAutoReset = def.sourceAutoResetAllEmitters;
        stopped=false;
        clearSourceWorldTransformSnapshot();
        for(ArenaEmitter emitter:emitters)emitter.forcedRestoreSourceController();
    }

    /**
     * BFD5C0 Reset, not BFE150 ForcedRestore: retire particles and clear +B4C
     * world-matrix latch without restoring effect flags, replacing the resource,
     * detaching its node, or rewinding the shared random stream.
     */
    public void resetSourceController() {
        sourceLogicalLifetimeSeconds = 0;
        clearSourceWorldTransformSnapshot();
        for (ArenaEmitter emitter : emitters) emitter.reset();
        sourceExplicitResetCount++;
    }

    public long getSourceExplicitResetCount() { return sourceExplicitResetCount; }
    public long getSourceForcedRestoreCount() { return sourceForcedRestoreCount; }
    public void forcedEndSourceController() {
        sourceForcedEndCount++; sourceAutoDestroy = true; sourceAutoReset = false;
        for (var emitter : emitters) emitter.forcedEndSourceController();
    }
    public void setForcedEndSourceController() {
        sourceSetForcedEndCount++;
        for (var emitter : emitters) emitter.setForcedEndSourceController();
    }
    public boolean isSourceAutoDestroy() { return sourceAutoDestroy; }
    public boolean isSourceAutoReset() { return sourceAutoReset; }
    public long getSourceForcedEndCount() { return sourceForcedEndCount; }
    public long getSourceSetForcedEndCount() { return sourceSetForcedEndCount; }

    public float getSourceEffectAutoResetTime(){return sourceEffectAutoResetTime;}
    public SourceParticleVelocityDirection.Vector getSourceEmitterOffset(){return sourceEmitterOffset;}

    public void setSourceControllerPersistent(boolean persistent) {
        this.sourceControllerPersistent = persistent;
    }

    public boolean isSourceControllerPersistent() {
        return sourceControllerPersistent;
    }

    @Override
    public String toString() {
        return "ArenaEffect[id=" + effectId + ", entity=" + entityId
                + ", emitters=" + emitters.size()
                + ", alive=" + activeParticleCount()
                + ", pos=" + position + "]";
    }
}
