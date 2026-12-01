package dev.capsulearena.movement;

import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

/**
 * Port of {@code CUnitMoveFSM} from the original's {@code original client}.
 *
 * <p>Encapsulates all movement state, velocity integration, and state-transition logic for a
 * single unit entity. Designed to replace the inline movement code in
 * {@code UnitEntity.clientTickMovement()}.
 *
 * <h2>Architecture</h2>
 * Each original state is implemented as an <em>Init + Update</em> pair -- matching the original
 * function pairs in {@code client/chunk_014.c}. Init sets up state-entry invariants
 * (VFX, animation, initial velocity). Update runs every tick and handles phase transitions,
 * friction, and state-exit conditions.
 *
 * <h2>Velocity model</h2>
 * {@link #velocity} is an <em>explicit original velocity vector</em> maintained independently of
 * Minecraft's {@code deltaMovement}. It is integrated onto {@link #position} each tick via
 * {@link FrictionModel#applyFriction}. Callers are responsible for writing the resulting
 * position delta back to the entity's actual position.
 *
 * <h2>Tick entry point</h2>
 * Call {@link #tick(InputState, float)} once per Minecraft tick, supplying the current
 * {@link InputState} snapshot and the entity's current boost gauge value.
 *
 * <p>Reference: {@code client/chunk_014.c} (0x006D9910 - 0x006DFAD0),
 * {@code MC-IMPLEMENTATION-REFERENCE.md} section 1.
 */
public class MovementFSM {

    /** Used for velocity-overflow sanity logging in boostDashUpdate (FUN_006d9f40). */
    static final Logger LOGGER = LoggerFactory.getLogger(MovementFSM.class);

    private static final RuntimeBridge INERT_RUNTIME_BRIDGE = new RuntimeBridge() {};

    /**
     * Runtime hooks emitted by the original movement FSM.
     *
     * <p>The FSM owns state transitions and physics. The owning entity/renderer can use
     * these hooks to bind the selected OBS animation, attach generated ZFX effects, and
     * account for boost energy without making movement state depend on client-only classes.
     */
    public interface RuntimeBridge {
        /** Unit MODEL opportunity before this Move update. A client may
         * interleave its derived Jump here; server scheduling owns its own hook. */
        default void beforeSourceUpdate(int sourceStep) {}
        /** Native Attack+0xB38 locomotion gate (-1=unresolved, 0=locked until MESSAGE 3/Idle, 1=open). */
        default int attackB38() { return -1; }
        /**6DB218 pending-first query. UNKNOWN is not the normal native branch. */
        default SourceGaugeRuntime.Truth boostEndJump48Membership(int sourceStep){return SourceGaugeRuntime.Truth.UNKNOWN;}
        /** Known boost C571F0 site, but no inferred raw-slot control from a
         * legacy name/loop. Owners must lose unmodeled membership provenance. */
        default void sourceBoostAnimationRequest(MovementState state,int sourceStep) {}
        default int jumpMovementState() { return SourceJumpActionRuntime.UNKNOWN; }

        /** Retained-model WAIT/RUN requests require the actual source-step
         * controller/contact snapshot. Unknown is not onGround/neutral. */
        default SourceMovementAnimationWriter.Gates movementAnimationGates(SourceMovementAnimationWriter.Site site) {
            return SourceMovementAnimationWriter.Gates.unknown();
        }
        /** step1..3 denotes the current MOVE phase;0 is an explicit initializer
         * outside that batch, not a fabricated observed native source update.
         * The owner must preserve NO_WRITE vs UNRESOLVED, bind the raw index
         * and retain the same model ledger. This callback is not raw ownership. */
        default void movementAnimationDecision(SourceMovementAnimationWriter.Site site,int step,
                SourceMovementAnimationWriter.Decision decision) {}
        /** Legacy non-WAIT/RUN presentation hook. Never infer a wrapper request
         * from this name/loop pair; it lacks native command/control/gates. */
        default void playMovementAnimation(String animationName, boolean looping) {}
        /** Hurt (0x6DBD90) or Knockdown (0x6DC0E0) init's model request for this action. */
        default void sourceReactionModelRequest(String action, boolean knockdown) {}
        /** HurtRelease (0x6D7E70) or KnockUpRelease (0x6D8040) is leaving {@code state}. */
        default void sourceReactionRelease(MovementState state) {}
        /** Negative only for an unbound/synthetic FSM; real owners resolve their ANI. */
        default int movementAnimationTerminalFrame(String animationName) { return -1; }
        default float movementAnimationPlaybackRate(String animationName) { return 1.0f; }
        default dev.capsulearena.combat.SourceTransformActionTimeline.Profile transformAnimationProfile(String action) {return null;}
        default float transformAnimationInitialRate() {return 1.0f;}
        default boolean advanceTransformSourceClock() {return true;}
        default void beginTransformSourceClock(float initialRate,int durationTicks,boolean earlyCommit) {}
        default void publishTransformSourceUpdates(int sourceUpdates) {}
        default void attachBoostTrail(int direction) {}
        /** Feature 33 drag: the attacker's current base position, or null once it is gone. */
        default Vec3 sourcePullAttackerPosition(int attackerId) { return null; }
        /** SuperBoost init 0x6DD010 presentation: fxrs7.zfx and sdrs)6.zsd along the drag. */
        default void sourcePullStarted(Vec3 direction, int weaponId) {}
        /** SuperBoost exit 0x6D7360 removes the arm-head object. */
        default void sourcePullEnded() {}
        default void detachBoostTrail(int direction) {}
        default void consumeBoostEnergy(float amount) {}
        /** MC availability boundary, not a native gauge eligibility shortcut.
         * Missing live source state must reject the input before state install. */
        default boolean sideThrustInputsObserved(){return true;}
        /**6DB630/6DB66C calls671D40(0,1,0), BEFORE29C/ANI. The owner
         * supplies raw gates/BA4, not a flat cost. step1..3 is Move;0 is init. */
        default void sideThrustEntryGauge(int sourceStep) {}
        /**6DF69A/671D40(1,0,0), actual state4 only, before motion and depletion.
         * True means native APPLIED/NO_WRITE, false is unqualified compatibility.
         * It does not admit unknown gates or qualify the rest of body4. */
        default boolean boostDashUpdateGauge(int sourceStep){return false;}
        /** 6DF744 writes Run to Unit+DC0 and 6DF757 zeros the live gauge. */
        default void onSustainedBoostDepleted() {}
        /** 0x6D9090 after the position step of the update that just ran ({@code executed}).
         * True means the native regeneration resolved (applied or proven no-write); false
         * leaves this source update's regeneration to the owner's compatibility accounting. */
        default boolean moveTailGaugeRegeneration(MovementState executed){return false;}
        /** An owning source scheduler supplies writes from earlier phases. */
        default float liveBoostEnergy(float buffered){return buffered;}
        default void setTransformMode(boolean targetIsMA) {}
        /** Commit the pending directed unit/form edge after the transform animation window. */
        default void commitTransformTarget() {}
        default void finishTransformVisual() {}
        default dev.capsulearena.combat.SourceReactionTimeline.Profile reactionAnimationProfile(String action) { return null; }
        default void beginReactionSourceClock(dev.capsulearena.combat.SourceReactionTimeline.Clock clock,
                                              String requestedAction,int sourceStep) {}
        default void reactionSourceClockCleared(dev.capsulearena.combat.SourceReactionTimeline.Clock oldClock,
                                               dev.capsulearena.combat.SourceReactionModelJournal.ClearReason reason) {}
        /** Ordered actual model opportunity, before pending MOVE replacement.
         * No receipt is fabricated for the action entered later in this step. */
        default void publishReactionModelWindow(int sourceStep, dev.capsulearena.combat.SourceReactionTimeline.ModelReceipt receipt) {}
        default boolean reactionStatusUsesTriangleWave() { return true; }
        default boolean reactionPrimaryNullActionRequested() { return false; }
        default void publishReactionSample(dev.capsulearena.combat.SourceReactionTimeline.Sample sample) {}
        default void publishReactionStatusCounter(int counter) {}
        default void requestReactionNormalStatus() {}
        default void setHidden(boolean hidden) {}
        default void setBurrowed(boolean burrowed) {}
        /** Post-MOVE snapshot, index1..3 within this MC sample. Native Attack
         * and CBattleShipAttackFSM run before JUMP; this hook is not proof those
         * controllers cannot change state. Consumers require their own exact
         * admission and must not substitute the final state for earlier steps.
         * This hook does not move the world twice. */
        default void afterSourceUpdate(int index, MovementState effectiveState) {}
    }

    // =========================================================================
    // Physics constants (from decompiled CUnitMoveFSM)
    // =========================================================================

    /**
     * Default friction per-tick multiplier. original uses 0.9 per 60fps frame for
     * ALL movement states (wait, run, hurt, knockdown). The raw per-tick overload
     * {@link FrictionModel#applyFriction(Vec3, float)} does NOT cube the value,
     * so we must pre-compute: {@code 0.9^3 = 0.729} for MC's 20 TPS.
     * Only terrain type modifies friction (ice=0.97, space=0.99).
     */
    private static final float DEFAULT_FRICTION = 0.729f;

    /** Gravity applied per tick to vertical velocity (MC standard). */
    private static final float GRAVITY = 0.04f;

    /** Simulation delta time (1/20 for Minecraft's 20 TPS). */
    private static final float DELTA_TIME = 0.05f;

    /** Speed threshold below which velocity is zeroed in WAIT state. */
    private static final float VELOCITY_EPSILON = 0.001f;

    /** Default maximum run speed (blocks per tick). */
    private float maxRunSpeed = 0.25f;

    /** Default boost dash speed (blocks per tick). */
    private float boostDashSpeed = 0.6f;

    /** Default quick-step speed (blocks per tick). */
    private float quickStepSpeed = 0.6f;

    /** Central timing truth for movement phase windows. */
    private final MovementTimingProfile timingProfile;

    /** Duration in ticks for hurt recovery. */
    private int hurtRecoveryTicks;

    /** Duration in ticks for knockdown recovery (from KnockbackCalculator). */
    private int knockdownRecoveryTicks;
    private dev.capsulearena.combat.SourceTransformActionTimeline.Clock transformAnimationClock;
    private dev.capsulearena.combat.SourceReactionTimeline.Clock reactionClock;
    private final dev.capsulearena.combat.SourceReactionTimeline.StatusClock reactionStatusClock =
            new dev.capsulearena.combat.SourceReactionTimeline.StatusClock();
    private dev.capsulearena.combat.SourceReactionTimeline.ModelReceipt sourceReactionModelReceipt;
    // BE3920 owns one pointer, not a hit queue. Input fields below are shared
    // and are read only when the pending state actually enters at MOVE.
    // Legacy field name: native side-thrust requests share this SAME slot.
    private MovementState pendingReactionState;
    private boolean pendingSourceReaction;
    private boolean consumingPendingSourceEntry;
    /** An attack state's STOP (0x6D6FB0 at its init, 0x6D7010 at its exit). */
    private boolean sourceAttackStopRequested;
    private int depletedBoostDirection = -1;
    private int reactionCommandTypeRaw;
    private long reactionRequestVersion,enteredReactionRequestVersion;
    private boolean consumingPendingReaction,reactionEnteredSourceStep;

    /** Speed threshold to end boost-end deceleration and return to WAIT. */
    private static final float BOOST_END_SPEED_THRESHOLD = 0.05f;

    // =========================================================================
    // Fields -- mirrors CUnitMoveFSM member layout
    // =========================================================================

    /** Current movement state. Equivalent to original vtable dispatch index. */
    private MovementState currentState = MovementState.WAIT;

    /** State occupied during the previous tick, for transition edge detection. */
    private MovementState previousState = MovementState.WAIT;

    /**
     * Explicit original velocity vector (NOT Minecraft's {@code deltaMovement}).
     * Updated each tick by per-state logic and damped by {@link FrictionModel}.
     * Corresponds to CUnitMoveFSM offsets +0x19C/+0x1A0/+0x1A4 (velX/Y/Z).
     */
    private Vec3 velocity = Vec3.ZERO;

    /**
     * Tracked world position driven by this FSM's velocity integration.
     * Callers must synchronise this with the entity's actual Minecraft position each tick.
     */
    private Vec3 position = Vec3.ZERO;

    /** Message 0x1E stored by 0x6DD5E0: MOVE+1F4 step and +1F8 count (source
     * units and updates), +1FC direction, +20C attacker, +208 delay, weapon. */
    private double pullStepRaw, pullCount;
    /** Jump state 7's vertical step of the previous drag update (blocks per MC tick). */
    private double pullVerticalPrevious;
    /** A vertical step this source update translates instead of the velocity's (NaN: none). */
    private double sourceStepVertical = Double.NaN;
    private Vec3 pullDirection = Vec3.ZERO;
    private int pullAttackerId = -1, pullDelay, pullWeaponId;

    /**
     * Current boost direction enum (CUnitMoveFSM +0x1A8 / [0x6a]).
     * Values: 1=fwd, 2=back, 3=right, 4=left, 5-8=diagonals.
     * See {@code MC-IMPLEMENTATION-REFERENCE.md} section 1.9.
     */
    private int boostDirection = 0;

    /**
     * Boost animation phase (CUnitMoveFSM [0x73]).
     * 0 = start ({@code boost_*_01}), 1 = loop ({@code boost_*_02}),
     * 2 = deceleration end ({@code boost_*_03}).
     */
    private int boostPhase = 0;
    private final SourceMovementPhaseClock boostAnimationClock = new SourceMovementPhaseClock();
    private int sideThrustRemainingUpdates;
    private boolean sourceSideThrustBodyExecuted;
    private boolean sourceNativeBoostGaugeHandled;
    public boolean didHandleSourceBoostGauge(){return sourceNativeBoostGaugeHandled;}
    private boolean sourceBoostStartBodyExecuted;
    public boolean didExecuteSourceBoostStartBody(){return sourceBoostStartBodyExecuted;}
    private boolean sourceBoostEndBodyExecuted;
    public boolean didExecuteSourceBoostEndBody(){return sourceBoostEndBodyExecuted;}
    /** What this source update did about the gauge regeneration 0x6D9090. */
    public enum SourceRegeneration {
        /** The executed state's update never calls 0x6D9090. */
        NOT_CALLED,
        /** The call ran with every fact known: applied, or proven to write nothing. */
        RESOLVED,
        /** A call site whose facts, or a state whose source update, are not known here. */
        UNRESOLVED
    }
    private SourceRegeneration sourceRegeneration=SourceRegeneration.UNRESOLVED;
    /** This source update's record, read once: a source update whose Move did not run reads
     * UNRESOLVED rather than the previous update's record. */
    public SourceRegeneration takeSourceRegeneration(){
        var result=sourceRegeneration;sourceRegeneration=SourceRegeneration.UNRESOLVED;return result;
    }
    private SourceGaugeRuntime.Truth boostEndJump48=SourceGaugeRuntime.Truth.UNKNOWN;
    public SourceGaugeRuntime.Truth getBoostEndJump48Membership(){return boostEndJump48;}
    public boolean isBoostEndNoNewAnimation(){return currentState==MovementState.BOOST_END&&boostEndJump48==SourceGaugeRuntime.Truth.YES;}
    // MC legacy bridge lifetime only, NOT the four original model handles.
    // Keep the attached direction even when WAIT resets Move+1A8 before exit.
    private boolean boostTrailAttached;
    private int boostTrailDirection;
    private boolean sourceStepTranslates=true,sourceStepHorizontalOnly;

    /** Ticks elapsed in the current state. Reset to 0 on every state transition. */
    private double stateTimer = 0;
    private int stateSourceFrames;
    /** Integrated displacement, distinct from the final velocity sample. */
    private Vec3 tickDisplacement = Vec3.ZERO;
    private final Vec3[] observedStepFacings = Boolean.getBoolean("capsulearena.tests.enabled") ? new Vec3[3] : null;
    private boolean sourceTickOpen,sourceTickFailed;
    private int nextSourceStep;
    private InputState firstSourceInput,heldSourceInput;
    private float sourceTickFriction;
    /** Edge-owned 6D6FB0(0)/6D7010 STOP request, not a global input lock. */
    private boolean sourceActionStopRequested;

    /**
     * Cached boost energy from the owning entity's gauge, passed into {@link #tick}.
     * Used by canBoost() / canDash() without holding an entity reference.
     */
    private float boostEnergy = 0f;

    /**
     * Desired movement direction retained by quick-step and other action handlers.
     * Active boost recomputes its world heading; BoostEnd uses source friction,
     * not the {@code 0.6 * vel + 0.3 * desiredDir} knockdown recurrence.
     * Corresponds to CUnitMoveFSM target/desired direction fields [0x6e]/[0x6f]/[0x70].
     */
    private Vec3 desiredDirection = Vec3.ZERO;

    /**
     * Knockback direction set during {@link #hurtInit} / {@link #knockdownInit}.
     * Retained for per-tick velocity blending in the hurt/knockdown update handlers.
     */
    private Vec3 knockbackDirection = Vec3.ZERO;

    /** Knockback speed magnitude from the incoming damage event (CUnit damage data +0x1C8). */
    private float knockbackSpeed = 0f;

    /**
     * Whether the current knockdown was from behind ({@code knockdown_back} animation).
     * Computed by {@link KnockbackCalculator#isHitFromBehind} during knockdownInit.
     */
    private boolean knockdownFromBehind = false;

    /**
     * Unit's current facing direction (XZ plane, normalised).
     * Updated by the caller each tick to match the entity's yaw.
     * Used for hit-direction determination in knockback/knockdown.
     */
    private Vec3 facingDirection = new Vec3(0, 0, 1);
    private Vec3 flightMovementView;
    private boolean flightRunUsesView;

    /** Whether the entity is currently on the ground (set by caller each tick). */
    private boolean isOnGround = true;

    /**
     * Current terrain friction factor (set by caller each tick via {@link #setTerrainFriction}).
     * original queries terrain type at the unit's position via FUN_004090d0 every frame.
     * Default: NORMAL terrain (0.9^3 = 0.729 per MC tick).
     */
    private float terrainFriction = DEFAULT_FRICTION;

    /** Runtime bridge used for animation, VFX, visibility, and energy side effects. */
    private RuntimeBridge runtimeBridge = INERT_RUNTIME_BRIDGE;

    /** Direction-specific RUN animation selected from the last movement input. */
    private String currentRunAnimation = "run_forward";

    /** Current transform animation selected at transformInit. */
    private String currentTransformAnimation = "change_ms";
    private int currentTransformDurationTicks = MovementTimingProfile.DEFAULT.transformTicks();
    private boolean transformCommitted;
    private boolean transformReleaseHandled;

    // =========================================================================
    // Constructor
    // =========================================================================

    /** Creates an FSM in the {@link MovementState#WAIT} state with zero velocity. */
    public MovementFSM() {
        this(MovementTimingProfile.DEFAULT);
    }

    MovementFSM(MovementTimingProfile timingProfile) {
        this.timingProfile = Objects.requireNonNull(timingProfile, "timingProfile");
        this.hurtRecoveryTicks = timingProfile.hurtRecoveryTicks();
        this.knockdownRecoveryTicks = timingProfile.knockdownRecoveryTicks();
        waitInit();
    }

    // =========================================================================
    // Main tick dispatch
    // =========================================================================

    /**
     * Main FSM tick -- must be called exactly once per Minecraft tick.
     *
     * <p>Corresponds to the main update dispatch in {@code CUnitMoveFSM::Initialize()} at
     * 0x006DD980 and {@code WaitUpdate()} at 0x006DE3E0 / {@code BoostDashUpdate()} at
     * 0x006DF560.
     *
     * <p>Each MC tick executes three source updates. State age counts integer
     * source frames, converted to MC ticks for the existing duration profiles.
     *
     * @param input       current-tick player input snapshot (from {@code InputState})
     * @param boostEnergy entity's current boost gauge value
     */
    public void tick(InputState input, float boostEnergy) {
        tick(input, input, boostEnergy);
    }

    /** One pressed source poll, then two held polls from the same MC sample.
     * Native 00670B70 -> vtable+34 precedes 006899B0 -> MoveFSM vtable+4;
     * repeating the final direction erases the first command's consumer. */
    public void tick(InputState first, InputState held, float boostEnergy) {
        tick(first, held, boostEnergy, null);
    }

    /** Applies the direction produced before each source Move update when supplied. */
    public void tick(InputState first, InputState held, float boostEnergy, Vec3[] stepFacings) {
        if (stepFacings != null && stepFacings.length != 3)
            throw new IllegalArgumentException("Expected a facing for each of the three source movement updates");
        beginMinecraftTick(first,held,boostEnergy);
        try {
            if (stepFacings == null) {
                for (int frame = 0; frame < 3; frame++) advanceSourceStep(frame);
            } else {
                for (int frame = 0; frame < 3; frame++) {
                    setFacingDirection(stepFacings[frame]);
                    advanceSourceStep(frame);
                }
            }
            endMinecraftTick();
        } finally {
            abortMinecraftTick();
        }
    }

    /** Executes three distinct per-substep inputs in order inside one Minecraft tick. */
    public void tickSubsteps(InputState step0, InputState step1, InputState step2, float boostEnergy, Vec3[] stepFacings) {
        if (stepFacings != null && stepFacings.length != 3)
            throw new IllegalArgumentException("Expected a facing for each of the three source movement updates");
        beginMinecraftTick(step0, step2, boostEnergy);
        try {
            InputState[] steps = {step0, step1, step2};
            for (int frame = 0; frame < 3; frame++) {
                if (stepFacings != null) setFacingDirection(stepFacings[frame]);
                advanceSourceStep(frame, steps[frame]);
            }
            endMinecraftTick();
        } finally {
            abortMinecraftTick();
        }
    }

    /** Prepare the existing 20TPS movement adapter once. The owning source
     * scheduler may interleave other controllers between its three steps.
     * This API does not choose native gauge, terrain, or networking phases. */
    public void beginMinecraftTick(InputState first,InputState held,float boostEnergy){
        if(sourceTickOpen)throw new IllegalStateException("movement source tick is already open");
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(held, "held");
        this.boostEnergy = boostEnergy;
        firstSourceInput=first;heldSourceInput=held;
        sourceTickOpen=true;sourceTickFailed=false;nextSourceStep=0;
        tickDisplacement = Vec3.ZERO;
        sourceTickFriction=terrainFriction;
        terrainFriction = (float) Math.cbrt(sourceTickFriction);
    }

    /** Exactly one Move update and its displacement receipt, index0..2. */
    public void advanceSourceStep(int sourceStep){
        advanceSourceStep(sourceStep, sourceStep == 0 ? firstSourceInput : heldSourceInput);
    }

    /** The match scheduler can sample actor input immediately before each Move update. */
    public void advanceSourceStep(int sourceStep, InputState input){
        if(!sourceTickOpen||sourceTickFailed||sourceStep!=nextSourceStep||sourceStep>=3){
            if(sourceTickOpen)sourceTickFailed=true;
            throw new IllegalStateException("movement source phase is missing, repeated, or out of order");
        }
        nextSourceStep++;
        try {
            sourceSideThrustBodyExecuted=false;sourceNativeBoostGaugeHandled=false;sourceBoostStartBodyExecuted=false;sourceBoostEndBodyExecuted=false;
            sourceRegeneration=SourceRegeneration.UNRESOLVED;
            sourceStepTranslates=true;sourceStepHorizontalOnly=false;sourceStepVertical=Double.NaN;
            runtimeBridge.beforeSourceUpdate(sourceStep+1);
            if (observedStepFacings != null) observedStepFacings[sourceStep] = facingDirection;
            boostEnergy=runtimeBridge.liveBoostEnergy(boostEnergy);
            if(!Float.isFinite(boostEnergy))throw new IllegalStateException("live movement gauge is not finite");
            // C59700 updates A before BE38A0 can release A and install B.
            sourceReactionModelReceipt = reactionClock == null ? null : reactionClock.advanceModelPhase();
            if (sourceReactionModelReceipt != null)
                runtimeBridge.publishReactionModelWindow(sourceStep + 1, sourceReactionModelReceipt);
            reactionStatusClock.beforeMove(runtimeBridge.reactionStatusUsesTriangleWave());
            reactionEnteredSourceStep=consumePendingReaction();
            // Inputs/velocity are blocks per MC tick, but native acceleration
            // and state transitions run at 60 Hz. Sum intermediate steps.
            stateTimer = reactionEnteredSourceStep ? 0 : ++stateSourceFrames / 3.0;
            tickSourceFrame(Objects.requireNonNull(input,"source step input"));
            reactionStatusClock.afterMove(runtimeBridge.reactionStatusUsesTriangleWave());
            runtimeBridge.publishReactionStatusCounter(reactionStatusClock.counter());
            if (reactionClock != null) {
                reactionClock.finishStatusPhase();
                runtimeBridge.publishReactionSample(reactionClock.sample());
            }
            if (reactionStatusClock.normalRequested() && runtimeBridge.reactionStatusUsesTriangleWave())
                runtimeBridge.requestReactionNormalStatus();
            if(sourceStepTranslates)tickDisplacement = tickDisplacement.add(
                    (!Double.isNaN(sourceStepVertical)?new Vec3(velocity.x,sourceStepVertical,velocity.z)
                    :sourceStepHorizontalOnly?new Vec3(velocity.x,0,velocity.z):velocity).scale(1.0 / 3.0));
            runtimeBridge.afterSourceUpdate(sourceStep + 1, currentState);
        }catch(RuntimeException|Error exception){
            sourceTickFailed=true;throw exception;
        }finally{
            reactionEnteredSourceStep=false;
            sourceReactionModelReceipt=null;
        }
    }

    public void endMinecraftTick(){
        if(!sourceTickOpen)throw new IllegalStateException("movement source tick is not open");
        boolean complete=!sourceTickFailed&&nextSourceStep==3;
        abortMinecraftTick();
        if(!complete)throw new IllegalStateException("movement source tick did not complete three valid steps");
    }

    /** Failure cleanup restores configuration; it never manufactures steps. */
    public void abortMinecraftTick(){
        if(!sourceTickOpen)return;
        terrainFriction=sourceTickFriction;
        sourceTickOpen=false;firstSourceInput=heldSourceInput=null;
    }

    private void tickSourceFrame(InputState input) {
        // The server may still receive the old held boost samples while the
        // client learns the gauge reached zero. They belong to the spent command.
        if (!input.boost || input.dashDirection != depletedBoostDirection) {
            depletedBoostDirection = -1;
        } else {
            input = new InputState(input.forward, input.strafe, input.jump, false,
                    input.dash, input.guard, input.dashDirection, input.jumpEdge);
        }
        MovementState executed = currentState;
        if (reactionClock != null && reactionClock.sample().movementLocked()) {
            var request = reactionClock.advanceMovePhase(sourceReactionModelReceipt,
                    input.isMoving() || input.boost || runtimeBridge.reactionPrimaryNullActionRequested(), reactionCommandTypeRaw);
            if (request == dev.capsulearena.combat.SourceReactionTimeline.MoveRequest.GETUP)
                queueSourceState(MovementState.KNOCK_UP,true);
            else if (request == dev.capsulearena.combat.SourceReactionTimeline.MoveRequest.WAIT)
                queueSourceState(MovementState.WAIT,true);
            // Requests do not run their enter callback until the next MOVE.
            // Player axes request recovery only; they never move a downed unit.
            velocity = FrictionModel.applyFriction(velocity, terrainFriction);
            finishSourceRegeneration(executed);
            return;
        }
        switch (currentState) {
            case WAIT               -> waitUpdate(input);
            case RUN                -> runUpdate(input);
            case BOOST_START        -> boostStartUpdate(input);
            case BOOST_DASH         -> boostDashUpdate(input);
            case BOOST_END          -> boostEndUpdate(input);
            case THRUST_START       -> thrustStartUpdate();
            case THRUST_DASH        -> thrustDashUpdate();
            case THRUST_END         -> thrustEndUpdate();
            case TRANSFORM          -> transformUpdate();
            case TRANSFORM_RECOVERY -> transformRecoveryUpdate();
            case DASH               -> dashUpdate();
            case HURT               -> hurtUpdate(input);
            case KNOCKDOWN          -> knockdownUpdate();
            case KNOCKDOWN_RECOVERY -> knockdownRecoveryUpdate();
            case KNOCK_UP           -> knockUpUpdate();
            case SUPER_BOOST        -> superBoostUpdate();
            case DEATH              -> deathUpdate();
            case TAG_WAIT           -> tagWaitUpdate();
            case APPEAR             -> appearUpdate();
            case BURROW             -> burrowUpdate();
            case HIDE               -> hideUpdate();
        }
        finishSourceRegeneration(executed);
    }

    /** 0x6D9090 is called by the updates of WAIT 0x6DE3E0, RUN 0x6DE800 (and the RUN variant
     * 0x65D900), STOP 0x6D9280, HURT 0x6D9D50, KNOCKDOWN 0x6D9F40 and state 13 0x6DA420 (the
     * legacy KNOCKDOWN_RECOVERY runs the same body) after their position step, and by no
     * other state's update. */
    private void finishSourceRegeneration(MovementState executed) {
        sourceRegeneration = switch (executed) {
            case WAIT, RUN, TRANSFORM_RECOVERY, HURT, KNOCKDOWN, KNOCK_UP, KNOCKDOWN_RECOVERY ->
                    runtimeBridge.moveTailGaugeRegeneration(executed)
                            ? SourceRegeneration.RESOLVED : SourceRegeneration.UNRESOLVED;
            case BOOST_START, BOOST_DASH, BOOST_END, THRUST_START, THRUST_DASH, THRUST_END,
                    TRANSFORM, SUPER_BOOST, DEATH, TAG_WAIT, APPEAR, BURROW, HIDE ->
                    SourceRegeneration.NOT_CALLED;
            // DASH is a Minecraft-only state with no source update.
            default -> SourceRegeneration.UNRESOLVED;
        };
    }

    // =========================================================================
    // State transition helper
    // =========================================================================

    /**
     * Transitions to a new state if the transition is permitted by
     * {@link MovementState#canTransitionTo(MovementState)}.
     * Resets {@link #stateTimer} and records the previous state.
     *
     * <p>Package-private so that per-state update logic added in future passes
     * (e.g., from UnitEntity or a dedicated state handler class) can call it
     * without reflection, while still enforcing the original transition-rules gate.
     *
     * @param next the state to enter
     * @return true if the transition was performed, false if it was blocked
     */
    boolean transitionTo(MovementState next) {
        if (!currentState.canTransitionTo(next)) {
            return false;
        }
        releaseBoostDashBeforeExit();
        releaseReactionBeforeExit(next);
        previousState = currentState;
        currentState = next;
        stateTimer = 0;
        stateSourceFrames = 0;
        return true;
    }

    /**
     * Unconditional state transition -- bypasses {@link MovementState#canTransitionTo} gate.
     * Use only for forced transitions (e.g., damage-induced knockback overriding any state).
     */
    private void forceTransitionTo(MovementState next) {
        // A newer explicit interrupt must not resurrect an older queued step.
        pendingReactionState=null;pendingSourceReaction=false;
        releaseBoostDashBeforeExit();
        releaseSuperBoostBeforeExit();
        releaseTransformBeforeExit(next);
        releaseReactionBeforeExit(next);
        previousState = currentState;
        currentState = next;
        stateTimer = 0;
        stateSourceFrames = 0;
    }

    // =========================================================================
    // WAIT -- FUN_006da740 (WaitInit), FUN_006de3e0 (WaitUpdate)
    // =========================================================================

    /**
     * WaitInit -- enters the idle state.
     *
     * <p>From FUN_006da740 (0x006DA740):
     * After the actual Jump/Attack blockers, requests {@code jump_02} only
     * for D48 bit0x400 with independent D8C contact absent; otherwise requests
     * {@code wait_01}. Minecraft onGround does not select this source action.
     * Unknown gate snapshots do not authorize either request.
     * Velocity is not zeroed on entry -- momentum carries over.
     */
    public void waitInit() {
        // original: FUN_006da740 line 1137: *(undefined4 *)(in_ECX + 0x1a8) = 0;
        // Explicitly reset boost direction on entering idle.
        this.boostDirection = 0;
        transitionInternal(MovementState.WAIT);
        runtimeBridge.setHidden(false);
        runtimeBridge.setBurrowed(false);
        var site=SourceMovementAnimationWriter.Site.WAIT_INIT;
        var gate=runtimeBridge.movementAnimationGates(site);
        runtimeBridge.movementAnimationDecision(site,sourceTickOpen?nextSourceStep:0,
                SourceMovementAnimationWriter.waitInit(gate));
    }

    /**
     * WaitUpdate -- idle state tick handler.
     *
     * <p>From FUN_006de3e0 (0x006DE3E0). Applies friction to velocity, then polls input:
     * <ul>
     *   <li>Movement input -> RUN (command 1)</li>
     *   <li>Boost held + energy >= 10.0 -> BOOST_START (command 3)</li>
     *   <li>MC dash edge + energy>=15 -> pending native state6; WAIT raw input4,
     *       distinct from6D7030 explicit Move-router command6</li>
     *   <li>Knockdown flag (cmd 0xB) -> KNOCKDOWN</li>
     * </ul>
     *
     * @param input current-tick input snapshot
     */
    public void waitUpdate(InputState input) {
        int jump = runtimeBridge.jumpMovementState();
        if (jump == SourceJumpActionRuntime.START || jump == SourceJumpActionRuntime.LANDING)
            input = InputState.NEUTRAL;
        boolean moveLockedByB38 = runtimeBridge.attackB38() == 0;
        // original (FUN_006de3e0, chunk_014.c:4018-4114): input dispatch does NOT return early.
        // Friction is applied UNCONDITIONALLY every frame, even on the transition frame.
        // original command dispatch is mutually exclusive if-else on command type:
        //   cmd 2 (run) -> runInit; cmd 3 (boost) -> boostInit if energy ok, else stay in WAIT;
        //   raw input4 -> queued side state6 if energy ok (router command6).
        // Failed boost does NOT fall through to run.
        if (!moveLockedByB38) {
            if (input.boost && canBoost()) {
                requestBoost(input.dashDirection > 0 ? input.dashDirection : 1);
            } else if (input.boost) {
                // original keeps WAIT when boost is requested without enough energy.
            } else if (input.dash && canDash()) {
                dashInit(input.dashDirection > 0 ? input.dashDirection : 1);
            } else if (input.isMoving()) {
                runInit(input);
            }
        }

        // Friction applied UNCONDITIONALLY (chunk_014.c:4086-4105 — no return before this).
        // Even if a state transition fired above, original still damps velocity this frame.
        velocity = FrictionModel.applyFriction(velocity, terrainFriction);
        if (velocityMagnitude() < VELOCITY_EPSILON) {
            zeroVelocity();
        }
    }

    // =========================================================================
    // RUN -- (inlined init), FUN_006de800 (RunUpdate)
    // =========================================================================

    /**
     * RunInit -- enters 8-directional ground movement.
     *
     * <p>The label is retained for compatibility queries. Native 006D77F0
     * does not write an animation; gated command2 writes occur on each
     * 006DE800 source update after that update's velocity recurrence.
     */
    public void runInit() {
        runInit(new InputState(1.0f, 0.0f, false, false, false, false, 1, false));
    }

    /** RunInit with the input direction that selected the state. */
    public void runInit(InputState input) {
        currentRunAnimation = runAnimationName(input);
        transitionInternal(MovementState.RUN);
        // 6D77F0 RUN entry and 6D8F10 direction notification issue no wrapper
        // animation call. 6DE800 owns the gated, per-source-update writer.
    }

    /**
     * RunUpdate -- running state tick handler.
     *
     * <p>From FUN_006de800 (0x006DE800). Calls FUN_006d79f0(velocity, facingDir,
     * runSpeed, direction). FUN_006d79f0 behavior depends on direction param:
     * <ul>
     *   <li>direction != 0: {@code vel = vel * 0.6 + speed * dir} (additive blend)</li>
     *   <li>direction == 0: apply terrain friction (0.9/0.97/0.99), no velocity set</li>
     * </ul>
     * The 0.6 retain factor creates momentum/inertia for smooth steering.
     * Backward directions use 0.8x speed multiplier (constant at 0xe2ed68).
     *
     * @param input current-tick input snapshot
     */
    public void runUpdate(InputState input) {
        int jump = runtimeBridge.jumpMovementState();
        if (jump == SourceJumpActionRuntime.START) {
            zeroVelocity();
            return;
        }
        if (jump == SourceJumpActionRuntime.LANDING) {
            velocity = FrictionModel.applyFriction(velocity, terrainFriction);
            sourceStepHorizontalOnly = true;
            return;
        }
        var site=SourceMovementAnimationWriter.Site.RUN_UPDATE;
        var gate=runtimeBridge.movementAnimationGates(site);
        if (input.isMoving()) {
            String nextAnimation = runAnimationName(input);
            if (!nextAnimation.equals(currentRunAnimation)) {
                currentRunAnimation = nextAnimation;
            }
            // FUN_006d79f0 with direction != 0: vel = vel * 0.6 + speed * dir
            // Assembly proof: fadd [esi] at 0x006d7b15 — ADDS to 0.6-damped velocity.
            // Prior momentum is preserved at 60%, creating inertial steering.
            velocity = velocity.scale(0.6);
            if (flightMovementView != null && flightRunUsesView) {
                velocity = velocity.add(cameraMovementImpulse(input.dashDirection, maxRunSpeed));
            } else {
                float[] desiredDir = getMovementDirectionFromInput(input);
                // Backward directions use 0.8x speed multiplier (original constant at 0xe2ed68)
                float speedMul = (input.forward < -0.05f) ? 0.8f : 1.0f;
                float effectiveSpeed = maxRunSpeed * speedMul;
                velocity = velocity.add(desiredDir[0] * effectiveSpeed, 0, desiredDir[1] * effectiveSpeed);
            }
        } else {
            // FUN_006d79f0 with direction == 0: apply terrain friction only
            velocity = FrictionModel.applyFriction(velocity, terrainFriction);
        }

        // Native rate consumes THIS source recurrence's carrier, not entry
        // speed or final MC-tick displacement. Retain-control1 is reissued on
        // every eligible update, including an unchanged action name.
        runtimeBridge.movementAnimationDecision(site,sourceTickOpen?nextSourceStep:0,
                SourceMovementAnimationWriter.runUpdate(gate,input.dashDirection,velocity.horizontalDistance()));

        // State transitions (original priority: RUN continues > BOOST > DASH > stop)
        if (runtimeBridge.attackB38() != 0) {
            if (!input.isMoving()) {
                waitInit();
            } else if (input.boost && canBoost()) {
                requestBoost(input.dashDirection > 0 ? input.dashDirection : 1);
            } else if (input.dash && canDash()) {
                dashInit(input.dashDirection > 0 ? input.dashDirection : 1);
            }
        }
    }

    // =========================================================================
    // BOOST -- FUN_006da9a0 (BoostInit), FUN_006df560 (BoostDashUpdate)
    // =========================================================================

    /**
     * BoostInit -- enters the thruster boost state (BOOST_START phase).
     *
     * <p>From FUN_006da9a0 (0x006DA9A0). Activates boost VFX nodes:
     * <ul>
     *   <li>+0x2A0: forward trail node</li>
     *   <li>+0x2A4: backward trail node</li>
     *   <li>+0x2A8: right trail node</li>
     *   <li>+0x2AC: left trail node</li>
     * </ul>
     * Sets boost phase to 0 (start) and plays {@code boost_<dir>_01} animation.
     *
     * @param direction original boost direction enum (1=fwd, 2=back, 3=right, 4=left, 5-8=diag)
     */
    private void requestBoost(int direction){
        if(!canBoost())return;
        boostDirection=direction;
        queueSourceState(MovementState.BOOST_START,false);
    }

    public void boostInit(int direction) {
        // The10-point predicate belongs to WAIT/RUN request admission, not
        //6DA9A0 entry after intervening controllers may have changed the store.
        // Preserve the guard only for the explicit unbound/MC initializer API.
        if (!consumingPendingSourceEntry && !canBoost()) return;
        this.boostDirection = direction;
        this.boostPhase = 0; // original: 0=start, 1=loop, 2=deceleration
        // Keep the existing end-phase carrier separate from active steering.
        // 006DF885..006DF8A6 reads the live scene heading for every active
        // ground boost update; locking this world vector for active boost made
        // mouse turns rotate the model without rotating its acceleration.
        this.desiredDirection = computeBoostDirection(direction);
        transitionInternal(MovementState.BOOST_START);
        beginBoostAnimation();
        boostTrailAttached=true;boostTrailDirection=direction;
        runtimeBridge.attachBoostTrail(direction);
        // 006DE3E0 requires gauge >= 10 before admission; 006DA9A0 does not
        // subtract it. Sustained usage belongs to BoostUpdate, not this gate.
        runtimeBridge.playMovementAnimation("boost_" + directionName(direction) + "_01", false);
    }

    /**
     * BoostStartUpdate -- boost start phase tick handler.
     *
     * <p>6D98B0 only observes matching ANI completion and queues state4.
     * It retains velocity but has no recurrence or position integration.
     * only an unbound FSM uses the timing-profile fallback.
     *
     * @param input current-tick input snapshot
     */
    public void boostStartUpdate(InputState input) {
        sourceBoostStartBodyExecuted=true;sourceStepTranslates=false;
        // Model preceded MOVE: a newly entered_01 cannot advance in its own
        // entry dispatch. Completion queues4 and never runs body4 early.
        if(!reactionEnteredSourceStep&&advanceBoostAnimation(timingProfile.boostStartTicks()))
            queueSourceState(MovementState.BOOST_DASH,false);
    }

    /**6DF480/6DB440 installs_02; it does not reset Move+1AC's old completion
     * carrier. The state4 update (including P1) follows once in this dispatch. */
    public void boostDashInit(){
        boostPhase=1;transitionInternal(MovementState.BOOST_DASH);
        runtimeBridge.sourceBoostAnimationRequest(currentState,sourceTickOpen?nextSourceStep:0);
        runtimeBridge.playMovementAnimation("boost_"+directionName(boostDirection)+"_02",true);
    }

    /**
     * BoostDashUpdate -- boost dash (phase 1/loop) tick handler.
     *
     * <p>From FUN_006df560 (0x006DF560). Active boost uses the additive
     * 0.6/input recurrence. The 0.3 factor in 006D9F40 is knockdown, not BoostEnd.
     *
     * <p>Velocity sanity check from original code: log a warning if any axis >= 1000.
     *
     * @param input current-tick input snapshot
     */
    public void boostDashUpdate(InputState input) {
        if(currentState==MovementState.BOOST_DASH){
            sourceNativeBoostGaugeHandled=runtimeBridge.boostDashUpdateGauge(sourceTickOpen?nextSourceStep:0);
            boostEnergy=runtimeBridge.liveBoostEnergy(boostEnergy);
            if(!Float.isFinite(boostEnergy))throw new IllegalStateException("post-P1 gauge is not finite");
            //6DF70B..6DF773 queue5, BEFORE the old active recurrence. These
            // MC input fields retain their existing unqualified admission;
            // they are not a recovered Attack+B38/transform gate snapshot.
            if (boostEnergy <= 0) {
                boostEnergy = 0;
                if (input.boost) depletedBoostDirection = input.dashDirection;
                runtimeBridge.onSustainedBoostDepleted();
            }
            // 6DF6C4 checks command 1 for idle. Commands 2 (Run) and 3
            // (Boost) both keep the active boost when their direction matches.
            boolean idle = !input.boost && !input.isMoving();
            if (boostEnergy <= 0
                    || (runtimeBridge.attackB38() != 0 && !input.dash && (idle || input.dashDirection != boostDirection)))
                queueSourceState(MovementState.BOOST_END,false);
        }
        // FUN_006d79f0 with direction != 0: vel = vel * 0.6 + speed * dir (ADDITIVE).
        // Assembly: fadd [esi] at 0x006d7b15 confirms additive blend.
        // The relative direction enum stays latched, not its world heading.
        integrateActiveBoostHeading();

        // Velocity overflow sanity check (FUN_006d9f40 lines 660-664)
        if (FrictionModel.isVelocityOverflow(velocity)) {
            LOGGER.warn("Velocity overflow in boostDashUpdate -- likely desync");
        }

    }

    /** The active boost keeps its relative input and reads the current movement basis. */
    private void integrateActiveBoostHeading() {
        Vec3 activeDirection = flightMovementView == null
                ? computeBoostDirection(boostDirection) : cameraMovementImpulse(boostDirection, boostDashSpeed);
        velocity = velocity.scale(0.6).add(activeDirection);
    }

    // =========================================================================
    // BOOST_END -- FUN_006db1c0 (BoostEndInit)
    // =========================================================================

    /**
     * BoostEndInit -- enters boost deceleration phase.
     *
     * <p>From FUN_006db1c0 (0x006DB1C0). Plays {@code boost_*_03} animation.
     * Source4 release belongs to the dispatcher, not this entry. A trustworthy
     * Jump+48 query skips the new ANI. The real Entity lacks the later contact
     * receipt forYES, so UNKNOWN retains explicitly unqualified compatibility.
     */
    public void boostEndInit() {
        boostPhase = 2; // original: 2=deceleration phase
        transitionInternal(MovementState.BOOST_END);
        detachBoostTrail();
        boostEndJump48=Objects.requireNonNull(runtimeBridge.boostEndJump48Membership(sourceTickOpen?nextSourceStep:0));
        if(boostEndJump48==SourceGaugeRuntime.Truth.YES){
            //6DB227 queues WAIT; no C571F0 or Move+1AC write. The dispatcher
            // still executes this installed END once, then consumes WAIT later.
            queueSourceState(MovementState.WAIT,false);return;
        }
        // NO is the proved alternative. UNKNOWN preserves the pre-existing,
        // explicitly unqualified compatibility presentation, not native coverage.
        beginBoostAnimation();
        runtimeBridge.playMovementAnimation("boost_" + directionName(boostDirection) + "_03", false);
    }

    /**
     * BoostEndUpdate -- deceleration tick handler (phase 2).
     *
     * <p>The actual 00E75904 vtable +0x44 binds 006D9910, which applies terrain
     * friction and exits on the matching ANI completion. The old 0.6/0.3
     * carrier was misattributed from the knockdown callback at vtable +0x88.
     *
     * @param input current-tick input snapshot
     */
    public void boostEndUpdate(InputState input) {
        sourceBoostEndBodyExecuted=true;sourceStepHorizontalOnly=true;
        // Model preceded MOVE.6D9910 queues WAIT, never directly RUN, and
        // completion does not skip the final friction/XZ (literalY+=0) work.
        if (boostEndJump48!=SourceGaugeRuntime.Truth.YES&&!reactionEnteredSourceStep&&advanceBoostAnimation(timingProfile.boostEndTicks()))
            queueSourceState(MovementState.WAIT,false);
        velocity = velocity.scale(terrainFriction);
    }

    private void beginBoostAnimation() {
        runtimeBridge.sourceBoostAnimationRequest(currentState,sourceTickOpen?nextSourceStep:0);
        boostAnimationClock.reset(runtimeBridge.movementAnimationTerminalFrame(getAnimationName()));
    }

    private boolean advanceBoostAnimation(int syntheticFallbackTicks) {
        if (!boostAnimationClock.bound()) return stateTimer >= syntheticFallbackTicks;
        float rate = runtimeBridge.movementAnimationPlaybackRate(getAnimationName());
        if (!Float.isFinite(rate) || rate <= 0.0f) {
            throw new IllegalStateException("Invalid source movement animation rate: " + rate);
        }
        // Source simulation is 60 Hz, while ANI playback is 30 fps. Integrate
        // live rates: an equipment/skill change must not retroactively retime it.
        return boostAnimationClock.advance(rate);
    }

    public double getBoostAnimationFrame() { return boostAnimationClock.frame(); }
    public int getBoostAnimationTerminalFrame() { return boostAnimationClock.terminal(); }

    // =========================================================================
    // Side6/7/8 --6DB630/6D9A70,6DB7C0/6D8FE0,6DBA20/6D9910
    // =========================================================================

    /**
     * ThrustInit -- enters lateral side-thrust, phase 1 (initiation burst).
     *
     * <p>From6DB630, not6DB440. Plays {@code boost_right_01} or
     * {@code boost_left_01} depending on direction.
     *
     * @param direction original direction enum (3=right, 4=left)
     */
    public void thrustInit(int direction) {
        if(direction!=3&&direction!=4)throw new IllegalArgumentException("ordinary lateral input requires direction3/4");
        if(!runtimeBridge.sideThrustInputsObserved())return;
        transitionInternal(MovementState.THRUST_START);
        // Command admission was already>=15. Entry must not repeat that
        // predicate after intervening controllers changed the live gauge.
        runtimeBridge.sideThrustEntryGauge(sourceTickOpen?nextSourceStep:0);
        this.boostDirection = direction;
        this.boostPhase = 0;
        this.desiredDirection = computeMovementDirection(direction,quickStepSpeed);
        beginBoostAnimation();
        boostTrailAttached=true;boostTrailDirection=direction;
        runtimeBridge.attachBoostTrail(direction);
        runtimeBridge.playMovementAnimation("boost_" + directionName(direction) + "_01", false);
    }

    /** ThrustStart tick -- waits for animation end, then transitions to THRUST_DASH. */
    public void thrustStartUpdate() {
        sourceSideThrustBodyExecuted=true;sourceStepTranslates=false;
        //6D9A70 has no velocity/position integration. New ANI cannot have
        // advanced in the model phase preceding its own Move entry.
        if(!reactionEnteredSourceStep&&advanceBoostAnimation(timingProfile.thrustStartTicks()))
            queueSourceState(MovementState.THRUST_DASH,false);
    }

    /**
     * ThrustDashInit -- side thrust deceleration phase.
     *
     * <p>6DB7C0 writes the20-source-update counter and plays side*_02.
     */
    public void thrustDashInit() {
        boostPhase = 1; // original: 1=loop/dash phase
        transitionInternal(MovementState.THRUST_DASH);
        sideThrustRemainingUpdates=20;
        runtimeBridge.sourceBoostAnimationRequest(currentState,sourceTickOpen?nextSourceStep:0);
        runtimeBridge.playMovementAnimation("boost_" + directionName(boostDirection) + "_02", true);
    }

    /**6D8FE0:20 quick-speed updates, then pending THRUST_END. */
    public void thrustDashUpdate() {
        sourceSideThrustBodyExecuted=true;sourceStepHorizontalOnly=true;
        //6D8FE0 queues first, but update20 still integrates the old body.
        if(--sideThrustRemainingUpdates<1)queueSourceState(MovementState.THRUST_END,false);
        desiredDirection=computeMovementDirection(boostDirection,quickStepSpeed);
        velocity=velocity.scale(.6).add(desiredDirection);
    }

    /**
     * ThrustEndInit -- side thrust end/recovery phase.
     *
     * <p>6DBA20 is state8 ENTRY;6D7950 is the prior state7 release.
     */
    public void thrustEndInit() {
        boostPhase = 2; // original: 2=deceleration/end phase
        transitionInternal(MovementState.THRUST_END);
        beginBoostAnimation();
        detachBoostTrail();
        runtimeBridge.playMovementAnimation("boost_" + directionName(boostDirection) + "_03", false);
    }

    /** ThrustEnd tick -- waits for recovery animation, then transitions to WAIT. */
    public void thrustEndUpdate() {
        sourceSideThrustBodyExecuted=true;sourceStepHorizontalOnly=true;
        //6D9910 queues WAIT before friction, but retains this final displacement.
        if(!reactionEnteredSourceStep&&advanceBoostAnimation(timingProfile.thrustEndTicks()))
            queueSourceState(MovementState.WAIT,false);
        velocity = FrictionModel.applyFriction(velocity, terrainFriction);
    }

    public int getSideThrustRemainingSourceUpdates(){return sideThrustRemainingUpdates;}
    public boolean didExecuteSourceSideThrustBody(){return sourceSideThrustBodyExecuted;}

    // =========================================================================
    // TRANSFORM -- FUN_006dbb90 (TransformInit), FUN_006d9ad0 (TransformUpdate)
    // =========================================================================

    /**
     * TransformInit -- enters MA-MS transformation state.
     *
     * <p>From FUN_006dbb90 (0x006DBB90). Plays {@code change_ma} for live
     * {@code CUnit+0xE34 == 0}, or {@code change_ms} for nonzero.  E34 is the
     * active model/weapon-bank bit cleared by the constructor and toggled only
     * by {@code CUnit::Transform}; it is not GridData {@code +0x131}.
     *
     * @param targetIsMA true if transforming toward MA mode, false for MS mode
     */
    public void transformInit(boolean targetIsMA) {
        transformInit(targetIsMA, timingProfile.transformTicks(), false);
    }

    /** Source-driven transform entry with direction-specific commit semantics. */
    public void transformInit(boolean targetIsMA, int sourceAnimationTicks,
                              boolean commitBeforeAnimation) {
        currentTransformAnimation = targetIsMA ? "change_ma" : "change_ms";
        currentTransformDurationTicks = Math.max(1, sourceAnimationTicks);
        transformCommitted = false;
        transformReleaseHandled = false;
        // Host adapter enters an admitted automatic Transform immediately.
        // It is newer than an earlier reaction WAIT/GETUP (or hit) request:
        // preserve BE3920's one-slot/last-write-wins boundary. Clear BEFORE
        // old.exit so a genuinely later exit/enter request can still survive.
        pendingReactionState = null;
        transitionInternal(MovementState.TRANSFORM);
        detachBoostTrail();
        runtimeBridge.setTransformMode(targetIsMA);
        if (commitBeforeAnimation) {
            runtimeBridge.commitTransformTarget();
            transformCommitted = true;
        }
        // 6DBB90's early direction swaps the model/stats BEFORE reading C18+
        // C1C and ChangeAni. The other direction captures the current form.
        float initialRate=runtimeBridge.transformAnimationInitialRate();
        var profile=runtimeBridge.transformAnimationProfile(currentTransformAnimation);
        transformAnimationClock=profile==null?null:new dev.capsulearena.combat.SourceTransformActionTimeline.Clock(
                profile,initialRate);
        if(transformAnimationClock!=null) {
            currentTransformDurationTicks=profile.durationTicks20(transformAnimationClock.initialRate());
            runtimeBridge.publishTransformSourceUpdates(0);
        }
        // A missing exact model/action is a native null animation handle, not
        // evidence for a next-tick completion event. Normal MC admission
        // refuses this unresolved domain before mutating the model/bank.
        runtimeBridge.beginTransformSourceClock(initialRate,currentTransformDurationTicks,commitBeforeAnimation);
        runtimeBridge.playMovementAnimation(currentTransformAnimation, false);
    }

    /**
     * TransformUpdate -- transform state tick handler.
     *
     * <p>From FUN_006d9ad0 (0x006D9AD0). Plays the transformation animation,
     * then releases directly to WAIT on the matching completion event. The
     * current client has no fixed post-transform recovery timer.
     */
    public void transformUpdate() {
        // Apply terrain-based friction during transform
        velocity = FrictionModel.applyFriction(velocity, terrainFriction);

        // original client 0x006D9AD0 dispatches Wait in the same matching-event update.
        boolean completed=false;
        if (transformAnimationClock != null && runtimeBridge.advanceTransformSourceClock()) {
            completed = transformAnimationClock.advanceSourceUpdate();
            runtimeBridge.publishTransformSourceUpdates(transformAnimationClock.sourceUpdates());
        }
        if (completed) {
            waitInit();
        }
    }

    /** Backward-compatible entry; current source release returns directly to WAIT. */
    public void transformRecoveryInit() {
        waitInit();
    }

    /** Raw state 9 is native MOVE STOP; the enum retains its legacy name. */
    public void transformRecoveryUpdate() {
        if (sourceActionStopRequested || sourceAttackStopRequested) {
            // 6D9280 -> 6D79F0 with +1F0=0: no input acceleration, retained
            // momentum, ordinary terrain friction at each 60 Hz source step.
            velocity = FrictionModel.applyFriction(velocity, terrainFriction);
        } else waitInit();
    }

    /**
     * 6D6FB0(0) preserves velocity and queues STOP unless dead. 6D7010 releases
     * only STOP, never a later hurt/knockdown/death state. Repeated synchronized
     * samples are not new entry requests. Jump STOP is a separate consumer.
     */
    public void setSourceActionStop(boolean requested) {
        if (requested == sourceActionStopRequested) return;
        sourceActionStopRequested = requested;
        if (requested) {
            if (currentState != MovementState.DEATH) {
                pendingReactionState=null;pendingSourceReaction=false;
                forceTransitionTo(MovementState.TRANSFORM_RECOVERY);
            }
        } else if (currentState == MovementState.TRANSFORM_RECOVERY && !sourceAttackStopRequested) {
            waitInit();
        }
    }

    /**
     * The STOP an attack state holds (SourceAttackMoveStop): its init's 6D6FB0 enters STOP
     * unless Move is dying, and its exit's 6D7010 returns a STOP Move to Wait. A Move that
     * left STOP meanwhile (a Hurt) is not put back: the request is one entry, not a level.
     */
    public void setSourceAttackStop(boolean requested) {
        if (requested == sourceAttackStopRequested) return;
        sourceAttackStopRequested = requested;
        if (requested) {
            if (currentState != MovementState.DEATH && currentState != MovementState.TRANSFORM_RECOVERY) {
                pendingReactionState=null;pendingSourceReaction=false;
                forceTransitionTo(MovementState.TRANSFORM_RECOVERY);
            }
        } else if (currentState == MovementState.TRANSFORM_RECOVERY && !sourceActionStopRequested) {
            waitInit();
        }
    }

    public boolean isSourceAttackStopRequested() {
        return sourceAttackStopRequested;
    }

    public boolean isSourceActionStopped() {
        return sourceActionStopRequested && currentState == MovementState.TRANSFORM_RECOVERY;
    }

    // =========================================================================
    // DASH -- (inlined, side-step variant of BoostSide), energy gate = 15.0
    // =========================================================================

    /**
     * DashInit -- enters the quick step/dodge state.
     *
     * <p>Adapts the MC dash field to the native side-step request. Requires
     * boost energy >= 15.0 ({@link KnockbackCalculator} reference section 1.6).
     * No invulnerability is inferred from this movement request.
     *
     * @param direction original direction enum (1-8)
     */
    public void dashInit(int direction) {
        // PhysicalQ/E produces direction3/4. WAIT raw input4 queues state6
        // (explicit Move-router command6); it does not
        // enter the fabricated legacy DASH20 or inject an immediate impulse.
        if(!canDash()||direction!=3&&direction!=4||!runtimeBridge.sideThrustInputsObserved())return;
        boostDirection=direction;
        this.desiredDirection = computeMovementDirection(direction, quickStepSpeed);
        queueSourceState(MovementState.THRUST_START,false);
    }

    /**
     * DashUpdate -- short fixed-duration state, then transitions to WAIT or RUN.
     *
     * <p>Applies friction during the dash. Transitions out after the dash duration.
     */
    public void dashUpdate() {
        velocity = FrictionModel.applyFriction(velocity, terrainFriction);

        // Dash is a short fixed-duration state.
        if (stateTimer >= timingProfile.dashTicks()) {
            waitInit();
        }
    }

    // =========================================================================
    // HURT -- FUN_006dbd90 (HurtInit), FUN_006d9d50 (HurtUpdate)
    // =========================================================================

    /**
     * HurtInit -- enters the knockback/flinch state.
     *
     * <p>From FUN_006dbd90 (0x006DBD90). Applies the original hurt velocity formula:
     * <pre>
     *   velocity = currentVelocity * 0.6 + kbDir * kbSpeed
     * </pre>
     * The knockback speed is taken from incoming damage event data (CUnit field +0x1C8).
     * This is a forced transition -- it overrides any current state.
     *
     * @param knockbackDir   normalized direction of the incoming hit
     * @param knockbackSpeed magnitude from the damage event (+0x1C8)
     */
    public void hurtInit(Vec3 knockbackDir, float knockbackSpeed) {
        writeReactionInput(knockbackDir,knockbackSpeed);
        forceTransitionTo(MovementState.HURT);
        enterHurtFromSharedInput();
    }

    private void enterHurtFromSharedInput(){
        knockbackDirection=KnockbackCalculator.safeNormalize(knockbackDirection);
        this.velocity = KnockbackCalculator.calculateHurtVelocity(velocity, knockbackDirection, knockbackSpeed);
        detachBoostTrail();
        String action=reactionCommandTypeRaw==3?"hurt_special":"hurt_melee";
        beginReaction(action, false);
        runtimeBridge.sourceReactionModelRequest(action, false);
        runtimeBridge.playMovementAnimation(action, false);
    }

    /**
     * HurtUpdate -- hurt/flinch tick handler.
     *
     * <p>From FUN_006d9d50 (0x006D9D50). Applies velocity friction each tick.
     * Checks if the player presses any input button for an early cancel back to WAIT.
     * Transitions to WAIT when recovery timer expires.
     *
     * @param input current-tick input snapshot
     */
    public void hurtUpdate(InputState input) {
        // Apply terrain-based friction (FUN_006d9d50 lines 474-492)
        velocity = FrictionModel.applyFriction(velocity, terrainFriction);

        // Unbound/synthetic FSM compatibility only. Real owners execute the
        // source ANI. +110/+124/+138 are controller-state records, not raw
        // boost/dash/guard buttons; those keys must not fabricate a cancel.
        if (stateTimer >= hurtRecoveryTicks) {
            waitInit();
        }
    }

    // =========================================================================
    // KNOCKDOWN -- FUN_006dc0e0 (KnockdownInit)
    // =========================================================================

    /**
     * KnockdownInit -- enters full knockdown state.
     *
     * <p>From FUN_006dc0e0 (0x006DC0E0). Applies the 3x force knockdown velocity:
     * <pre>
     *   velocity = currentVelocity * 0.6 + kbDir * kbSpeed * 3.0
     * </pre>
     * Animation is selected based on hit direction (dot-product test):
     * {@code knockdown_back} if {@code dot(facing, kbDir) >= 0.3}, else {@code knockdown}.
     * Matching MESSAGE(4)/completion owns the pause/get-up window, not packet 0x7A.
     *
     * @param kbDir         normalized knockback direction
     * @param kbSpeed       knockback speed magnitude from damage data
     * @param fromBehind    pre-computed hit direction flag (use
     *                      {@link KnockbackCalculator#isHitFromBehind} for the value)
     */
    public void knockdownInit(Vec3 kbDir, float kbSpeed, boolean fromBehind) {
        writeReactionInput(kbDir,kbSpeed);
        this.knockdownFromBehind = fromBehind;
        forceTransitionTo(MovementState.KNOCKDOWN);
        enterKnockdownFromSharedInput();
    }

    private void enterKnockdownFromSharedInput(){
        knockbackDirection=KnockbackCalculator.safeNormalize(knockbackDirection);
        this.velocity = KnockbackCalculator.calculateKnockdownVelocity(velocity, knockbackDirection, knockbackSpeed);
        detachBoostTrail();
        beginReaction(knockdownFromBehind ? "knockdown_back" : "knockdown", true);
        runtimeBridge.sourceReactionModelRequest(knockdownFromBehind ? "knockdown_back" : "knockdown", true);
        runtimeBridge.playMovementAnimation(getAnimationName(), false);
    }

    /** Shared command inputs, not a payload captured by the pending pointer.
     * Callers must establish their native producer's write/admission boundary. */
    public void writeReactionInput(Vec3 direction,float speed){
        knockbackDirection=direction;knockbackSpeed=speed;
    }
    /** Literal command0C byte+18 -> MOVE+1C4, not weapon GDT HurtType. */
    public void writeReactionInput(Vec3 direction,float speed,int commandTypeRaw){
        writeReactionInput(direction,speed);reactionCommandTypeRaw=commandTypeRaw;
    }
    public int getReactionCommandTypeRaw(){return reactionCommandTypeRaw;}

    /** Request, never enter. There is deliberately no KD priority or same-state
     * suppression. The version is diagnostic attribution, not simulation input. */
    public void requestHitReaction(Vec3 direction,float speed,boolean knockdown){
        writeReactionInput(direction,speed);
        queueSourceState(knockdown?MovementState.KNOCKDOWN:MovementState.HURT,true);
        reactionRequestVersion++;
    }
    /** Unit command1C/state2 (6D84B0): request only, retaining shared MOVE input. */
    public void requestStateOnlyKnockdown(){
        queueSourceState(MovementState.KNOCKDOWN,true);
        reactionRequestVersion++;
    }
    private void queueSourceState(MovementState state,boolean reaction){pendingReactionState=state;pendingSourceReaction=reaction;}
    public boolean hasPendingReaction(){return pendingReactionState!=null&&pendingSourceReaction;}
    public MovementState getPendingSourceState(){return pendingReactionState;}
    public long getReactionRequestVersion(){return reactionRequestVersion;}
    public long getEnteredReactionRequestVersion(){return enteredReactionRequestVersion;}
    public boolean isConsumingPendingReaction(){return consumingPendingReaction;}
    /** Native BE38F0 queries pending first, current only when no request exists. */
    public boolean isEffectiveState(MovementState state){return (pendingReactionState!=null?pendingReactionState:currentState)==state;}

    private boolean consumePendingReaction(){
        if(pendingReactionState==null)return false;
        if(pendingReactionState==MovementState.THRUST_START&&!runtimeBridge.sideThrustInputsObserved()){
            // Knowledge can be lost between request and next Move (reload or
            // explicit import). Reject before release/entry/cost, not mid-entry.
            pendingReactionState=null;pendingSourceReaction=false;return false;
        }
        releaseBoostDashBeforeExit();
        releaseSuperBoostBeforeExit();
        releaseTransformBeforeExit(pendingReactionState);
        releaseReactionBeforeExit(pendingReactionState);
        // BE38A0 rereads after exit; exit callbacks may overwrite the slot.
        var selected=Objects.requireNonNull(pendingReactionState,"reaction exit cleared pending state");
        if(selected==MovementState.THRUST_START&&!runtimeBridge.sideThrustInputsObserved()){
            // Exit may have redirected the one slot or invalidated knowledge.
            // Recheck the REREAD selection before installing any new state.
            pendingReactionState=null;pendingSourceReaction=false;return false;
        }
        boolean selectedReaction=pendingSourceReaction;
        boolean enteringReaction = selected == MovementState.HURT || selected == MovementState.KNOCKDOWN;
        if (enteringReaction) enteredReactionRequestVersion=reactionRequestVersion;
        pendingReactionState=null;pendingSourceReaction=false;
        previousState=currentState;currentState=selected;stateTimer=0;stateSourceFrames=0;
        consumingPendingReaction=enteringReaction;
        consumingPendingSourceEntry=true;
        try{
            if(selected==MovementState.KNOCKDOWN){
                knockdownFromBehind=KnockbackCalculator.isHitFromBehind(facingDirection,knockbackDirection);
                enterKnockdownFromSharedInput();
            }else if(selected==MovementState.HURT) enterHurtFromSharedInput();
            else if(selected==MovementState.BOOST_START)boostInit(boostDirection);
            else if(selected==MovementState.BOOST_DASH)boostDashInit();
            else if(selected==MovementState.BOOST_END)boostEndInit();
            else if(selected==MovementState.KNOCK_UP) reactionClock.enterGetup();
            else if(selected==MovementState.WAIT) {
                if(selectedReaction&&reactionClock!=null)reactionClock.completeMovementOwner();
                waitInit();
            }else if(selected==MovementState.THRUST_START)thrustInit(boostDirection);
            else if(selected==MovementState.THRUST_DASH)thrustDashInit();
            else if(selected==MovementState.THRUST_END)thrustEndInit();
            else if(selected==MovementState.SUPER_BOOST)superBoostInit();
            else throw new IllegalStateException("unsupported pending MOVE request");
        }finally{consumingPendingReaction=false;consumingPendingSourceEntry=false;}
        // Entry-created requests remain pending for the NEXT source update.
        // advanceSourceStep still executes this installed state's update once.
        return true;
    }

    private void beginReaction(String action, boolean knockdown) {
        var profile = runtimeBridge.reactionAnimationProfile(action);
        reactionClock = profile == null ? null : new dev.capsulearena.combat.SourceReactionTimeline.Clock(profile, knockdown, reactionStatusClock);
        if (reactionClock != null) runtimeBridge.beginReactionSourceClock(reactionClock,action,sourceTickOpen?nextSourceStep:0);
    }
    public dev.capsulearena.combat.SourceReactionTimeline.Clock getReactionClock() { return reactionClock; }
    public boolean isReactionMovementLocked() { return reactionClock != null && reactionClock.sample().movementLocked(); }
    public void acceptNormalReactionStatus() {
        reactionStatusClock.acceptNormal();
        if (reactionClock != null) runtimeBridge.publishReactionSample(reactionClock.acceptNormalStatus());
    }
    /** Explicit MC respawn/cinematic replacement, not BE3920 consume logic. */
    public void clearReactionClock(dev.capsulearena.combat.SourceReactionModelJournal.ClearReason reason) {
        Objects.requireNonNull(reason);var oldClock=reactionClock;
        reactionClock = null; pendingReactionState=null; reactionStatusClock.reset();
        if(oldClock!=null)runtimeBridge.reactionSourceClockCleared(oldClock,reason);
    }

    /**
     * KnockdownUpdate -- full knockdown tick handler.
     *
     * <p>Applies gravity and friction each tick. Transitions to KNOCKDOWN_RECOVERY
     * when the duration expires and the unit is on the ground.
     */
    public void knockdownUpdate() {
        // original: Gravity is handled by a separate ground-detection/physics system
        // (FUN_006d7630, FUN_006d9090), NOT by the movement FSM state handler.
        // The knockdown state only applies friction — no gravity here.

        // original applies friction to all 3 axes including Y (chunk_014.c line 252:
        // velY *= friction). Y velocity IS damped by friction.
        // NOTE: In the original, knockdown states write posY += 0 (gravity handles Y position
        // externally). The caller must NOT integrate velY into position for knockdown;
        // only horizontal (XZ) velocity should be integrated into position.
        velocity = FrictionModel.applyFriction(velocity, terrainFriction);

        // Check recovery condition
        if (stateTimer >= knockdownRecoveryTicks && isOnGround) {
            knockdownRecoveryInit();
        }
    }

    // =========================================================================
    // KNOCKDOWN_RECOVERY -- FUN_006da420
    // =========================================================================

    /**
     * KnockdownRecoveryInit -- enters the get-up animation state.
     *
     * <p>From FUN_006da420 (0x006DA420). Plays a recovery animation while
     * velocity continues to damp toward zero.
     */
    public void knockdownRecoveryInit() {
        if (reactionClock != null) {
            // Resume is owned by the original-handle source clock. Never
            // restart an invented second get-up ANI here.
            return;
        }
        transitionInternal(MovementState.KNOCKDOWN_RECOVERY);
        runtimeBridge.playMovementAnimation(knockdownFromBehind ? "knockdown_back" : "knockdown", false);
    }

    /**
     * KnockdownRecoveryUpdate -- get-up tick handler.
     *
     * <p>From FUN_006da420 (0x006DA420). Applies velocity friction with the standard
     * ground friction (0.9/0.97/0.99 terrain-based in the original). Transitions to WAIT
     * when the get-up animation timer expires.
     */
    public void knockdownRecoveryUpdate() {
        // Apply terrain-based friction (FUN_006da420 lines 768-794)
        velocity = FrictionModel.applyFriction(velocity, terrainFriction);

        // Transition to WAIT when get-up animation completes
        if (stateTimer >= timingProfile.knockdownGetupTicks()) {
            waitInit();
        }
    }

    // =========================================================================
    // KNOCK_UP -- vertical launch state
    // =========================================================================

    /**
     * KnockUpUpdate -- vertical launch tick handler.
     *
     * <p>Similar to knockdown but the unit is airborne. Applies gravity until
     * the unit reaches the ground, then transitions to KNOCKDOWN or KNOCKDOWN_RECOVERY.
     */
    public void knockUpUpdate() {
        // Unbound synthetic fallback only; real state13 is driven above by
        // the same-handle clock. There is no extra launch/gravity phase.
        knockdownRecoveryUpdate();
    }

    // =========================================================================
    // DEATH -- terminal state
    // =========================================================================

    /** Map-defeat Move 15 entry. Jump's vertical carrier belongs to its own controller. */
    public void mapDefeatInit() {
        zeroVelocity();
        forceTransitionTo(MovementState.DEATH);
    }

    /**
     * DeathUpdate -- does nothing. Unit stays in death state until respawned.
     * The caller (UnitEntity) is responsible for triggering respawn logic.
     */
    public void deathUpdate() {
        // Terminal state -- zero velocity, do nothing
        zeroVelocity();
    }

    // =========================================================================
    // TAG / APPEAR / BURROW / HIDE
    // =========================================================================

    /** Enter tag-wait: the unit is held off-screen until it appears. */
    public void tagWaitInit() {
        zeroVelocity();
        transitionInternal(MovementState.TAG_WAIT);
        runtimeBridge.setHidden(true);
        runtimeBridge.playMovementAnimation("wait_01", true);
    }

    /** Tag-wait update keeps the unit stationary and hidden. */
    public void tagWaitUpdate() {
        zeroVelocity();
        runtimeBridge.setHidden(true);
    }

    /** Enter the appear animation and make the unit visible again. */
    public void appearInit() {
        transitionInternal(MovementState.APPEAR);
        runtimeBridge.setHidden(false);
        runtimeBridge.setBurrowed(false);
        runtimeBridge.playMovementAnimation("appear", false);
    }

    /** Return to wait after the appear animation window. */
    public void appearUpdate() {
        zeroVelocity();
        if (stateTimer >= timingProfile.appearTicks()) {
            waitInit();
        }
    }

    /** Enter a burrowed terrain state. */
    public void burrowInit() {
        zeroVelocity();
        transitionInternal(MovementState.BURROW);
        runtimeBridge.setBurrowed(true);
        runtimeBridge.playMovementAnimation("burrow", true);
    }

    /** Burrow update keeps the unit stationary below terrain. */
    public void burrowUpdate() {
        zeroVelocity();
        runtimeBridge.setBurrowed(true);
    }

    /** Enter hidden/invisible state. */
    public void hideInit() {
        zeroVelocity();
        transitionInternal(MovementState.HIDE);
        runtimeBridge.setHidden(true);
        runtimeBridge.playMovementAnimation("hide", true);
    }

    /** Hidden update keeps the unit stationary and hidden. */
    public void hideUpdate() {
        zeroVelocity();
        runtimeBridge.setHidden(true);
    }

    // =========================================================================
    // Internal helpers
    // =========================================================================

    /**
     * Internal transition that bypasses the {@link MovementState#canTransitionTo} guard.
     * Used by Init methods which are themselves already called only when a transition is valid.
     */
    private void transitionInternal(MovementState next) {
        // Dispatcher already installed this pending state before calling Init.
        if(consumingPendingSourceEntry&&currentState==next)return;
        releaseBoostDashBeforeExit();
        releaseSuperBoostBeforeExit();
        releaseTransformBeforeExit(next);
        releaseReactionBeforeExit(next);
        previousState = currentState;
        currentState = next;
        stateTimer = 0;
        stateSourceFrames = 0;
    }

    /**6DAF70 boundary: only on actual dispatcher/explicit replacement, never
     * when5 is merely queued. The legacy bridge has no raw2A0..2AC owner. */
    /** Message 0x1E (6832F0 case 0x1E -> 0x6DD5E0): store the drag and request
     * SuperBoost, replacing any pending request as BE3920 does. */
    public void requestSourcePull(dev.capsulearena.combat.SourceStatusPull.Command command) {
        pullStepRaw = command.stepRaw();
        pullCount = command.count();
        pullDirection = command.direction();
        pullAttackerId = command.attackerId();
        pullDelay = command.delay();
        pullWeaponId = command.weaponId();
        queueSourceState(MovementState.SUPER_BOOST, false);
    }

    public int getPullAttackerId() { return pullAttackerId; }
    public int getPullWeaponId() { return pullWeaponId; }
    public double getPullCount() { return pullCount; }
    public double getPullStepRaw() { return pullStepRaw; }
    public Vec3 getPullDirection() { return pullDirection; }

    /** One source update's step as this FSM's velocity (blocks per MC tick,
     * of which each of the three source updates translates a third). */
    private Vec3 pullVelocity() {
        return dev.capsulearena.combat.SourceStatusPull.stepBlocks(pullDirection, pullStepRaw).scale(3.0);
    }

    /** SuperBoost init 0x6DD010: jump_02, the first step along the stored
     * direction (none while a delay is pending), effect and sound. */
    private void superBoostInit() {
        runtimeBridge.playMovementAnimation(MovementState.SUPER_BOOST.animationName(), false);
        velocity = pullDelay != 0 ? Vec3.ZERO : pullVelocity();
        pullVerticalPrevious = 0.0;
        runtimeBridge.sourcePullStarted(pullDirection, pullWeaponId);
    }

    /** SuperBoost update 0x6D8860, once per source update: it re-aims the step at the
     * live attacker (the stored direction stays) and coasts it. The update that finds
     * the count spent requests Wait and still moves once with the coasted velocity,
     * because the request takes effect next dispatch. It moves X and Z only.
     * The vertical part is jump state 7 (0x6D4980), which updates after the move: it
     * adds this update's vertical velocity while the count lasts, the previous one in
     * the update that first sees the count spent, and nothing after. */
    private void superBoostUpdate() {
        if (pullDelay >= 1) {
            pullDelay--;
            sourceStepTranslates = false;
            return;
        }
        boolean stepping = pullCount > 0;
        if (!stepping) {
            queueSourceState(MovementState.WAIT, false);
        } else {
            Vec3 aim = pullDirection;
            Vec3 attacker = runtimeBridge.sourcePullAttackerPosition(pullAttackerId);
            if (attacker != null)
                aim = dev.capsulearena.combat.SourceStatusPull.direction(attacker, position.add(tickDisplacement));
            velocity = dev.capsulearena.combat.SourceStatusPull.stepBlocks(aim, pullStepRaw).scale(3.0);
            pullCount -= 1.0;
        }
        // 0x6D79F0 with direction 0: the terrain coast only.
        velocity = FrictionModel.applyFriction(velocity, terrainFriction);
        if (stepping && pullCount > 0) sourceStepVertical = pullVerticalPrevious = velocity.y;
        else if (stepping) sourceStepVertical = pullVerticalPrevious;
        else {
            sourceStepVertical = 0.0;
            velocity = new Vec3(velocity.x, 0.0, velocity.z);
        }
    }

    /** SuperBoost exit 0x6D7360: remove the arm head and clear the drag. */
    private void releaseSuperBoostBeforeExit() {
        if (currentState != MovementState.SUPER_BOOST) return;
        runtimeBridge.sourcePullEnded();
        pullAttackerId = -1;
        pullDelay = 0;
        pullWeaponId = 0;
        pullCount = 0;
    }

    private void releaseBoostDashBeforeExit(){
        if(currentState==MovementState.BOOST_DASH)detachBoostTrail();
    }
    private void detachBoostTrail(){
        if(!boostTrailAttached)return;
        boostTrailAttached=false;
        runtimeBridge.detachBoostTrail(boostTrailDirection);
    }

    private void releaseReactionBeforeExit(MovementState next) {
        if (currentState == MovementState.HURT || currentState == MovementState.KNOCK_UP)
            runtimeBridge.sourceReactionRelease(currentState);
        if (reactionClock == null || !reactionClock.sample().movementLocked()) return;
        boolean reactionOwner = currentState == MovementState.HURT || currentState == MovementState.KNOCKDOWN
                || currentState == MovementState.KNOCK_UP;
        // Native Knockdown -> Getup resumes the same handle, not a replacement.
        if (!reactionOwner || (currentState == MovementState.KNOCKDOWN && next == MovementState.KNOCK_UP)) return;
        runtimeBridge.publishReactionSample(reactionClock.exitMovementOwner());
    }

    /**
     * Current-client TransformRelease (0x006D8E40) guarantees the target form
     * before every early exit: if the target ID differs and commit flag +0x21A
     * is still zero, it calls CUnit::Transform and sets the flag, then clears
     * the transform mode. This is a commit-on-release invariant, not rollback.
     */
    private void releaseTransformBeforeExit(MovementState next) {
        if (currentState != MovementState.TRANSFORM
                || next == MovementState.TRANSFORM || transformReleaseHandled) return;
        if (!transformCommitted) {
            runtimeBridge.commitTransformTarget();
            transformCommitted = true;
        }
        runtimeBridge.finishTransformVisual();
        transformAnimationClock=null;
        transformReleaseHandled = true;
    }

    /**
     * Computes horizontal (XZ) velocity magnitude.
     *
     * @return the magnitude of the velocity vector projected onto the XZ plane
     */
    public double velocityMagnitude() {
        return Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
    }

    /**
     * Sets all velocity components to zero.
     */
    public void zeroVelocity() {
        velocity = Vec3.ZERO;
    }

    /**
     * Clamps horizontal (XZ) velocity to the given maximum speed.
     * If the horizontal magnitude exceeds {@code max}, the XZ components are
     * scaled down proportionally. Y velocity is not affected.
     *
     * @param max maximum horizontal speed (blocks per tick)
     */
    public void clampHorizontalSpeed(float max) {
        double hMag = velocityMagnitude();
        if (hMag > max && hMag > 0) {
            double scale = max / hMag;
            velocity = new Vec3(velocity.x * scale, velocity.y, velocity.z * scale);
        }
    }

    /**
     * Extracts a normalised XZ movement direction from the given input state.
     * Returns a 2-element float array [dirX, dirZ] based on the input's forward/strafe axes
     * combined with the entity's facing direction.
     *
     * @param input current-tick input snapshot
     * @return float[2] containing the desired horizontal direction components
     */
    private float[] getMovementDirectionFromInput(InputState input) {
        // Combine forward/strafe with facing direction for world-space direction
        double fx = facingDirection.x;
        double fz = facingDirection.z;
        // Right vector is perpendicular to facing (rotated 90 degrees clockwise in XZ)
        double rx = -fz;
        double rz = fx;

        // Minecraft's raw xxa is A=+1 and D=-1, while rx/rz is the
        // facing-relative RIGHT vector. Negate the raw axis before applying it;
        // using it directly mirrors both physical motion and the selected source
        // left/right animation.
        double sourceRightAxis = -input.strafe;
        double dirX = fx * input.forward + rx * sourceRightAxis;
        double dirZ = fz * input.forward + rz * sourceRightAxis;

        // Normalise if non-zero
        double mag = Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (mag > 0.001) {
            dirX /= mag;
            dirZ /= mag;
        }
        return new float[]{ (float) dirX, (float) dirZ };
    }

    // =========================================================================
    // Public state queries
    // =========================================================================

    /** Returns the current movement state. */
    public MovementState getCurrentState() {
        return currentState;
    }

    /** Returns the state occupied during the previous tick. */
    public MovementState getPreviousState() {
        return previousState;
    }

    /**
     * Returns the OBS animation label for the current state.
     * For directional states (RUN, BOOST) the label includes the direction suffix
     * and, for boost, the phase suffix (e.g., {@code "boost_forward_02"}).
     *
     * @return animation name string as used by the original OBS/animation system
     */
    public String getAnimationName() {
        return switch (currentState) {
            case BOOST_START, BOOST_DASH, BOOST_END,
                 THRUST_START, THRUST_DASH, THRUST_END ->
                    "boost_" + directionName(boostDirection) + "_0" + (boostPhase + 1);
            case RUN ->
                    currentRunAnimation;
            case TRANSFORM ->
                    currentTransformAnimation;
            case KNOCKDOWN, KNOCK_UP, KNOCKDOWN_RECOVERY ->
                    knockdownFromBehind ? "knockdown_back" : "knockdown";
            default ->
                    currentState.animationName();
        };
    }

    /**
     * Returns whether the unit is currently in a state that implies horizontal movement.
     * Equivalent to the {@code m_bMoving} query in the original.
     */
    public boolean isMoving() {
        return currentState == MovementState.RUN
                || currentState == MovementState.BOOST_START
                || currentState == MovementState.BOOST_DASH
                || currentState == MovementState.BOOST_END
                || currentState == MovementState.SUPER_BOOST
                || currentState == MovementState.THRUST_START
                || currentState == MovementState.THRUST_DASH
                || currentState == MovementState.THRUST_END
                || currentState == MovementState.DASH;
    }

    /**
     * Returns whether the unit can initiate a boost (energy >= 10.0 threshold).
     * Reference: section 1.6, {@code 0x41200000} as IEEE 754.
     */
    public boolean canBoost() {
        return boostEnergy >= 10.0f;
    }

    /**
     * Returns whether the unit can initiate a quick dash (energy >= 15.0 threshold).
     * Reference: section 1.6, {@code 0x41700000} as IEEE 754.
     */
    public boolean canDash() {
        return boostEnergy >= 15.0f;
    }

    /** Returns the ticks elapsed in the current state. */
    public int getStateTimer() {
        return (int) stateTimer;
    }

    public Vec3 getTickDisplacement() {
        return tickDisplacement;
    }

    /** Returns the timing profile used for movement phase windows. */
    public MovementTimingProfile getTimingProfile() {
        return timingProfile;
    }

    /**
     * Returns the current original velocity vector (explicit, NOT Minecraft's deltaMovement).
     * Callers use this to apply the FSM's computed velocity to the entity's position.
     */
    public Vec3 getVelocity() {
        return velocity;
    }

    /**
     * Directly sets the original velocity. Callers use this to seed initial velocity
     * from Minecraft's deltaMovement on the first tick, or to override from network sync.
     */
    public void setVelocity(Vec3 velocity) {
        this.velocity = velocity;
    }

    /** Returns the FSM's tracked position. */
    public Vec3 getPosition() {
        return position;
    }

    /**
     * Sets the FSM's tracked position. Must be called each tick with the entity's
     * actual Minecraft position to keep the two systems in sync.
     */
    public void setPosition(Vec3 position) {
        this.position = position;
    }

    /**
     * Updates the unit's facing direction. Must be called each tick from the entity's yaw.
     *
     * @param facing normalised XZ facing vector
     */
    public void setFacingDirection(Vec3 facing) {
        this.facingDirection = facing;
    }

    public Vec3[] observedStepFacings() {
        return observedStepFacings == null ? null : observedStepFacings.clone();
    }

    /**
     * Returns the unit's current facing direction (normalised XZ vector).
     * Used by {@link KnockbackCalculator#isHitFromBehind} and by callers
     * that need to orient velocity impulses relative to the entity's heading.
     */
    public Vec3 getFacingDirection() {
        return facingDirection;
    }

    /**
     * Returns the current desired-movement direction vector.
     * Set by boostInit/thrustInit and used in the deceleration blend:
     * {@code vel = vel * 0.6 + desiredDirection * 0.3} (FUN_006d9f40).
     * Exposed so callers implementing the blend logic can read the target direction.
     */
    public Vec3 getDesiredDirection() {
        return desiredDirection;
    }

    /**
     * Sets the desired movement direction for velocity-blend calculations.
     * Must be normalised and scaled by the unit's boost speed before being set.
     * Corresponds to CUnitMoveFSM target-direction fields [0x6e]/[0x6f]/[0x70].
     */
    public void setDesiredDirection(Vec3 desiredDirection) {
        this.desiredDirection = desiredDirection;
    }

    /**
     * Sets the terrain friction factor for this tick. Must be called each tick by
     * the owning entity after querying {@link FrictionModel#getTerrainType} at the
     * entity's position.
     *
     * <p>original queries terrain type at the unit's position via FUN_004090d0 every frame.
     * The friction value should be the MC-converted value (original friction^3):
     * NORMAL=0.729, ICE=0.912, SPACE=0.970.
     *
     * @param friction MC per-tick friction factor from
     *                 {@link FrictionModel.TerrainType#getMcFriction()}
     */
    /** The coast of this Minecraft tick's updates ({@link SourceTerrainCoast}); normal ground
     * keeps the exact default per-tick factor. */
    public void setSourceTerrainCoast(FrictionModel.TerrainType coast) {
        this.terrainFriction = coast == FrictionModel.TerrainType.NORMAL ? DEFAULT_FRICTION : coast.getMcFriction();
    }

    public void setTerrainFriction(float friction) {
        this.terrainFriction = friction;
    }

    /** Returns the current terrain friction factor used by this FSM. */
    public float getTerrainFriction() {
        return terrainFriction;
    }

    /**
     * Returns the knockback direction vector stored during the last
     * {@link #hurtInit} or {@link #knockdownInit} call.
     * Available to HurtUpdate/KnockdownUpdate logic for per-tick velocity integration.
     */
    public Vec3 getKnockbackDirection() {
        return knockbackDirection;
    }

    /**
     * Returns the knockback speed magnitude stored during the last
     * {@link #hurtInit} or {@link #knockdownInit} call.
     * Corresponds to incoming damage event data at CUnit +0x1C8.
     */
    public float getKnockbackSpeed() {
        return knockbackSpeed;
    }

    /** Returns the current boost direction enum value (1-8, 0 = none). */
    public int getBoostDirection() {
        return boostDirection;
    }

    /** Returns the current boost animation phase (0=start, 1=loop/dash, 2=deceleration). */
    public int getBoostPhase() {
        return boostPhase;
    }

    /**
     * Sets whether the entity is currently on the ground.
     * Must be called each tick by the owning entity before {@link #tick}.
     *
     * @param onGround true if the entity has ground contact
     */
    public void setOnGround(boolean onGround) {
        this.isOnGround = onGround;
    }

    /** Returns whether the entity is considered to be on the ground. */
    public boolean getOnGround() {
        return isOnGround;
    }

    /**
     * Sets the maximum run speed for this unit.
     *
     * @param speed maximum horizontal speed during RUN state (blocks per tick)
     */
    public void setMaxRunSpeed(float speed) {
        this.maxRunSpeed = speed;
    }

    /**
     * Sets the boost dash speed for this unit.
     *
     * @param speed speed used in the boost velocity blend formula (blocks per tick)
     */
    public void setBoostDashSpeed(float speed) {
        this.boostDashSpeed = speed;
    }

    /** Sets the source-derived quick-step velocity input for this form. */
    public void setQuickStepSpeed(float speed) {
        this.quickStepSpeed = speed;
    }

    public float getMaxRunSpeed() {
        return maxRunSpeed;
    }

    public float getBoostDashSpeed() {
        return boostDashSpeed;
    }

    public float getQuickStepSpeed() {
        return quickStepSpeed;
    }

    /**
     * Sets the hurt recovery duration in ticks.
     *
     * @param ticks number of ticks before automatic recovery from HURT state
     */
    public void setHurtRecoveryTicks(int ticks) {
        this.hurtRecoveryTicks = ticks;
    }

    /**
     * Sets the knockdown recovery duration in ticks.
     *
     * @param ticks number of ticks before recovery from KNOCKDOWN state
     */
    public void setKnockdownRecoveryTicks(int ticks) {
        this.knockdownRecoveryTicks = ticks;
    }

    /** Sets runtime hooks for animation/VFX/energy side effects. */
    public void setRuntimeBridge(RuntimeBridge bridge) {
        this.runtimeBridge = bridge != null ? bridge : INERT_RUNTIME_BRIDGE;
    }

    // =========================================================================
    // Private utilities
    // =========================================================================

    /**
     * Computes the desired velocity vector for a boost direction, scaled by
     * {@link #boostDashSpeed}. Recomputed at entry and each active source update
     * from the retained relative direction and the live world heading. BoostEnd
     * applies source friction, not this active-input acceleration.
     *
     * @param direction original boost direction enum (1=fwd, 2=back, 3=right, 4=left, 5-8=diag)
     * @return velocity-scaled direction vector (Y=0 for ground boost)
     */
    private Vec3 computeBoostDirection(int direction) {
        // 006D79F0's backward branches (2,6,8) multiply input by 0.8.
        float multiplier = direction == 2 || direction == 6 || direction == 8 ? 0.8f : 1.0f;
        return computeMovementDirection(direction, boostDashSpeed * multiplier);
    }

    public void setFlightMovementView(Vec3 direction, boolean runUsesView) {
        flightMovementView = direction;
        flightRunUsesView = runUsesView;
    }

    public boolean hasFlightMovementView() {
        return flightMovementView != null;
    }

    private Vec3 cameraMovementImpulse(int direction, float speed) {
        Vec3 forward = flightMovementView;
        Vec3 right = new Vec3(-forward.z, 0, forward.x);
        Vec3 input = switch (direction) {
            case 1 -> forward;
            case 2 -> forward.reverse();
            case 3 -> right;
            case 4 -> right.reverse();
            case 5 -> forward.add(right).normalize();
            case 6 -> right.subtract(forward).normalize();
            case 7 -> forward.subtract(right).normalize();
            case 8 -> forward.add(right).reverse().normalize();
            default -> Vec3.ZERO;
        };
        return input.scale(direction == 2 || direction == 6 || direction == 8 ? speed * 0.8 : speed);
    }

    private Vec3 computeMovementDirection(int direction, float speed) {
        double fx = facingDirection.x;
        double fz = facingDirection.z;
        // Right vector is perpendicular to facing (rotated 90 degrees clockwise in XZ)
        double rx = -fz;
        double rz = fx;

        double dirX, dirZ;
        switch (direction) {
            case 2 -> { dirX = -fx; dirZ = -fz; }                             // backward
            case 3 -> { dirX = rx;  dirZ = rz; }                              // right
            case 4 -> { dirX = -rx; dirZ = -rz; }                             // left
            case 5 -> { dirX = fx + rx;  dirZ = fz + rz; }                    // forward-right
            case 6 -> { dirX = -fx + rx; dirZ = -fz + rz; }                   // backward-right
            case 7 -> { dirX = fx - rx;  dirZ = fz - rz; }                    // forward-left
            case 8 -> { dirX = -fx - rx; dirZ = -fz - rz; }                   // backward-left
            default -> { dirX = fx; dirZ = fz; }                              // forward (1)
        }

        // Normalise diagonal directions
        double mag = Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (mag > 0.001) {
            dirX /= mag;
            dirZ /= mag;
        }

        return new Vec3(dirX * speed, 0, dirZ * speed);
    }

    /** Resolve the current run animation from directional input. */
    private static String runAnimationName(InputState input) {
        float forward = input.forward;
        float strafe = input.strafe;
        if (Math.abs(strafe) > Math.abs(forward)) {
            // Raw Minecraft xxa is A=positive (left), D=negative (right).
            return strafe > 0.0f ? "run_left" : "run_right";
        }
        return forward < -0.05f ? "run_backward" : "run_forward";
    }

    /**
     * Converts a original boost direction enum value to the direction name suffix used in
     * original animation names (e.g., direction 1 -> {@code "forward"}).
     * Diagonal directions map to the original's primary-axis animation groups.
     */
    private static String directionName(int dir) {
        // 006D7D20: 5/7 add forward; 6/8 subtract it and apply the backward factor.
        return switch (dir) {
            case 1, 5, 7 -> "forward";   // forward and both forward diagonals
            case 2, 6, 8 -> "backward";  // backward and both backward diagonals
            case 3       -> "right";
            case 4       -> "left";
            default      -> "forward";   // original groups unknown/neutral directions with forward.
        };
    }
}
