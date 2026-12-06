package dev.capsulearena.combat;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.movement.KnockbackCalculator;

import java.util.List;
import java.util.Objects;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;

/**
 * Main attack finite state machine — port of CUnitAttackFSM from
 * {@code client/chunk_013.c} (address range 0x00671710 – 0x006D98B0).
 *
 * <p>One instance lives on each {@code UnitEntity} (server side).  It owns the
 * four source weapon slots (normal keys 1/2/3 plus fatal/special key 4), the combo tracker, the
 * guard system, and all timing counters.  The {@link #tick} method drives the
 * same 8-phase update loop documented in CUnit::UpdateProc (0x006899B0).
 *
 * <h2>8 Update Phases (from CUnit::UpdateProc)</h2>
 * <ol>
 *   <li>Destroy expired objects (projectiles, effects)</li>
 *   <li>Combat collision checks (melee hit-scan, projectile overlap)</li>
 *   <li>Spawn projectiles queued this tick</li>
 *   <li>Animation state sync (push current AttackState to animation controller)</li>
 *   <li>Sniping mode update (turret yaw/pitch interpolation)</li>
 *   <li>Cooldown ticks (decrement per-slot cooldowns, regen guard HP)</li>
 *   <li>FSM state transitions (check pending inputs, advance state machine)</li>
 *   <li>Movement sync (signal CUnitMoveFSM of any mobility restrictions)</li>
 * </ol>
 *
 * <h2>Key CUnitAttackFSM Struct Fields</h2>
 * <ul>
 *   <li>+0x0020 — m_LockOn state object</li>
 *   <li>+0x0048 — weapon state sub-object</li>
 *   <li>+0x0124 — m_Guard state object</li>
 *   <li>+0x0224 — current animation handle</li>
 *   <li>+0x0240 — combo index (managed by {@link ComboTracker})</li>
     *   <li>+0x0248 — current 0012 weapon record pointer</li>
 *   <li>+0x0960 — tracking timer</li>
 *   <li>+0x0AD1 — guard active flag (managed by {@link GuardSystem})</li>
 *   <li>+0x0AD2 — guard sub-state</li>
 *   <li>+0x0B2C — back-pointer to owning CUnit (m_pOwnerUnit)</li>
     *   <li>+0x0B34 — animation/controller subsystem pointer</li>
 *   <li>+0x0B38 — tracking enabled flag</li>
 *   <li>+0x0BBC — attack chain counter</li>
 * </ul>
 *
 * <h2>Key CUnit Drain/Cost Fields</h2>
 * <ul>
 *   <li>CUnit+0xBA0 — melee boost drain factor</li>
 *   <li>CUnit+0xBA4 — range boost drain factor</li>
 *   <li>CUnit+0xBA8 — special boost drain factor</li>
 *   <li>CUnit+0xC10 — base boost cost multiplier</li>
 * </ul>
 */
public class AttackFSM {

    // -------------------------------------------------------------------------
    // Callback interfaces
    // -------------------------------------------------------------------------

    /**
     * Callback for routing the requested reaction through MovementFSM.
     * Real unit owners enqueue; HurtInit/KnockdownInit and impulse are MOVE-entered.
     */
    @FunctionalInterface
    public interface KnockbackHandler {
        KnockbackHandler NOOP = (knockbackDir, knockbackSpeed, isKnockdown) -> {};

        void apply(Vec3 knockbackDir, float knockbackSpeed, boolean isKnockdown);
    }

    /**
     * Result of one target-side common damage transaction.
     *
     * <p>{@code admitted} means the target accepted the packet after Minecraft
     * immunity checks. {@code survived} is separate because recovered
     * BattleServer function {@code 0x0047C240} applies lethal HP/shield damage
     * but bypasses the victim stun accumulator and ordinary hurt state.</p>
     */
    public record HitResolution(
            boolean admitted,
            boolean survived,
            boolean shieldHitValid,
            float healthDamage) {
        private static HitResolution rejected(boolean shieldHitValid) {
            return new HitResolution(false, false, shieldHitValid, 0.0f);
        }

        private static HitResolution accepted(
                boolean survived, boolean shieldHitValid, float healthDamage) {
            return new HitResolution(true, survived, shieldHitValid,
                    Math.max(0.0f, healthDamage));
        }
    }

    @FunctionalInterface
    public interface ReloadRateResolver {
        ReloadRateResolver IDENTITY = (slotIndex, scoped) -> 1.0f;

        float resolve(int slotIndex, boolean scoped);
    }

    @FunctionalInterface
    public interface SpecialPointGate {
        SpecialPointGate ALLOW = () -> true;

        boolean tryConsume();
    }

    @FunctionalInterface
    public interface BoostConsumptionGate {
        BoostConsumptionGate ALLOW = state -> true;

        boolean shouldConsume(AttackState targetState);
    }

    /**
     * Runtime bridge for AttackFSM phases that touch world, renderer, or network
     * systems. The default implementation is intentionally no-op so the pure FSM
     * remains deterministic in unit tests while UnitEntity can wire real hooks.
     */
    public interface RuntimeBridge {
        RuntimeBridge NOOP = new RuntimeBridge() {};
        default boolean canStartSniping(LivingEntity owner,WeaponSlot slot,int slotIndex) {return false;}

        default void destroyExpiredCombatObjects(LivingEntity owner, int currentTick) {}
        /** 6899B0 model phase and post-Attack Jump dispatcher. These hooks run
         * once per source update, not once around a batch of three. */
        default void beforeAttackSourceUpdate(LivingEntity owner,int tick,int substep) {}
        /** Read-only observation after this step's model motion, before Move. */
        default void afterAttackModelSourceUpdate(LivingEntity owner,int tick,int substep) {}
        /** Read-only observation after Move, before this Attack controller. */
        default void beforeAttackControllerSourceUpdate(LivingEntity owner,int tick,int substep) {}
        default void afterAttackSourceUpdate(LivingEntity owner,int tick,int substep) {}
        /** Failure cleanup, never a completed Jump/controller receipt. */
        default void abortAttackSourceUpdate(LivingEntity owner,int tick,int substep) {}
        /** The entity replaced this controller during the step; not success. */
        default void retireAttackSourceUpdate(LivingEntity owner,int tick,int substep) {}
        default boolean sourceStepScheduling(){return false;}
        default boolean observedSourceModelSplit(LivingEntity owner){return false;}
        default boolean isSourceCharging(LivingEntity owner) { return false; }

        default boolean runMeleeHitScan(LivingEntity owner, WeaponSlot slot, int comboIndex,
                                        float damage, float range, int hitCount,
                                        int preferredTargetId) { return false; }

        default void applyOwnerAxisMotion(LivingEntity owner, WeaponSlot slot, AttackState state,
                List<SourceActionTiming.Motion> motions, int preferredTargetId, int currentTick) {}

        /** Fresh raw cursor only, never a retained control-1 same-action request. */
        default void beginOwnerAxisMotion(LivingEntity owner) {}

        default float resolveMeleeRange(LivingEntity owner, WeaponSlot slot,
                                        int slotIndex, float baseRange) {
            return baseRange;
        }

        default float resolveAttackPlaybackRate(
                LivingEntity owner, WeaponSlot slot, AttackState state,
                int slotIndex, String token, float weaponAttackSpeed) {
            return weaponAttackSpeed;
        }
        /** Exact action selected by the original ordinary RangeInit after its
         * movement/direction snapshot has been frozen. Null retains the slot's
         * declared token binding. */
        default SourceActionContext resolveSourceActionContext(
                LivingEntity owner, WeaponSlot slot, AttackState state,
                int slotIndex, String token) { return null; }
        default dev.capsulearena.client.animation.SourceRangedAnimationDecision resolveSourceRangedDecision(
                LivingEntity owner,WeaponSlot slot,int slotIndex){
            return dev.capsulearena.client.animation.SourceRangedAnimationDecision.notApplicable();
        }
        /** MC capability boundary, not an original-game admission rule. An
         * unsupported clock must be rejected before entering/changing an
         * action; it must never crash the world's entity tick. */
        default boolean canAdmitOrdinaryRangeClock(LivingEntity owner,WeaponSlot slot,int slotIndex){return true;}
        default boolean canAdmitRangedSpecialPreparation(LivingEntity owner, WeaponSlot slot, int slotIndex) { return true; }
        default boolean ownsSelectedActionDelay(SourceActionContext context,float rate){return false;}
        default SourceOwnerAxisMotionCursor createOwnerAxisMotionClock(LivingEntity owner,SourceActionContext context,
                SourceActionTiming.Profile profile,int frames,float rate){return new SourceOwnerAxisMotionCursor(profile,frames,rate);}

        default int resolveMeleeTrackingTarget(LivingEntity owner, WeaponSlot slot,
                                               int currentTargetId) { return -1; }

        default int resolveSpecialMeleeTrackingTarget(LivingEntity owner, WeaponSlot slot) { return -1; }

        default boolean allowsOrdinaryMeleeTracking(LivingEntity owner, int targetId) { return true; }

        default void onOrdinaryAttackAccepted(LivingEntity owner, AttackState entry, int slot) {}
        default void onTrackingEntry(LivingEntity owner, WeaponSlot slot, long entry, int target) {}
        default void onTrackingExit(LivingEntity owner, AttackState next) {}
        default TrackingInput trackingInput(LivingEntity owner, WeaponSlot slot, long entry, int target,
                                            boolean conflictingSelection) { return TrackingInput.FOLLOW; }

        /** One source update of MeleeTracking: Move's tracking step (0x6D9280) with the
         * input the previous update wrote, unless {@code moveStep} is false (the entry
         * update, whose Move already ran in its own state); the start phase's turn when
         * {@code startPhaseTurn}; and the loop body (0x697600) when {@code state} is
         * MELEE_TRACKING. Returns true when the loop ends. */
        default boolean updateMeleeTracking(LivingEntity owner, WeaponSlot slot,
                                            AttackState state, int targetEntityId,
                                            int currentTick, boolean moveStep,
                                            boolean startPhaseTurn) { return false; }

        default void spawnProjectile(LivingEntity owner, WeaponSlot slot, AttackState state,
                                     int activeSlot, int currentTick) {}
        default boolean sourceAmmoConsumptionInhibited(LivingEntity owner, int slotIndex) { return false; }
        default void sourceAttackMessage(LivingEntity owner, WeaponSlot slot, AttackState state,
                                         int slotIndex, SourceActionTiming.Message message, int currentTick) {
            if (message.value() != 1) throw new IllegalArgumentException("secondary source factory is not a primary alias");
            spawnProjectile(owner, slot, state, slotIndex, currentTick);
        }

        default void activateWeaponStatusFeature(
                LivingEntity owner, WeaponSlot slot, int activeSlot, int currentTick) {}

        default void beginWeaponActionMotion(
                LivingEntity owner, WeaponSlot slot, int activeSlot, int currentTick) {}

        default boolean prepareFunnelRequest(LivingEntity owner, WeaponSlot slot) { return true; }
        default boolean commitFunnelRequest(LivingEntity owner, WeaponSlot slot, int slotIndex, int tick) { return false; }
        default void onFunnelAmmoCommitted(LivingEntity owner, WeaponSlot slot) {}
        /** Selected +240 bank is independent of the last executing action slot. */
        default int selectedWeaponSlot(LivingEntity owner, int activeActionSlot) { return activeActionSlot; }
        default void selectWeapon(LivingEntity owner, int slot, int tick, boolean neutral) {}
        default void completeWeaponSelection(LivingEntity owner, int tick) {}
        /** One source update of 0x6B6570 over the inactive banks ({@code update} 0..2 of its tick). */
        default void advanceInactiveWeaponBanks(LivingEntity owner, int update) {}
        /** 6B6570's item block: the combat item slot's cooldown and charge. */
        /** One source update of the item slot's recharge (+0x88C, +0x890). */
        default void advanceSourceItemClock(LivingEntity owner) {}
        /** 0x6B6579: whether 6B6570 returns at once (Move in Transform). */
        default boolean reloadRoutineSkipped(LivingEntity owner) { return false; }
        /** The unit's tag carry when its standard bank reloads in tag mode, else null. */
        default SourceTagCarryReload sourceTagCarry(LivingEntity owner) { return null; }
        /** 6B8DE0's movement checks (0x6B8E21..0x6B90AD): the input returns before AttackBranch.
         * {@code slot} is the weapon the request fires, the port's stand-in for the current weapon. */
        default boolean attackInputReturnsBeforeAttackBranch(LivingEntity owner, int slot) { return false; }
        default boolean knockdownBlocksAttack(LivingEntity owner) { return false; }
        /** 6B8DE0 after AttackBranch (0x6B9213): the tag-mode carry arm for the requested weapon. */
        default void afterAttackBranch(LivingEntity owner, int slot) {}
        /** The type routine's admission (0x6903B0 / 0x6904F0) refused the command with a sound:
         * {@code empty} or cooling, {@code freshSample} for a hit-type-2 weapon. */
        default void attackRefused(LivingEntity owner, boolean empty, boolean freshSample) {}
        /** Unit {@code +0xCF4} (range type 2) or {@code +0xCF6} (type 3): the reduction 0x68E680
         * subtracts from a cooldown armed at Ranged's release (SourceRangedCooldown). */
        default short rangedCooldownReduction(LivingEntity owner, int rangeTypeRaw) { return 0; }
        /** 0x6CA770: whether the unit holds {@code feature}; features 9..11 make 0x6B6570 count
         * standard slots 0..2 down twice. */
        default boolean unitFeatureActive(LivingEntity owner, int feature) { return false; }
        default boolean guardInputAllowed(LivingEntity owner) { return true; }
        default boolean reloadInhibited(LivingEntity owner) { return false; }
        default SourceWeaponNodeScripts.Profile weaponNodeProfile(LivingEntity owner, int slot, int weapon) { return null; }
        default void beginWeaponNodeScript(LivingEntity owner, SourceWeaponNodeScripts.Profile profile) {}
        default void weaponNodeScriptEvent(LivingEntity owner, int eventIndex, int slot) {}

        default void syncAnimation(LivingEntity owner, AttackState state, int activeSlot,
                                   String token, String animationId, int comboIndex) {}

        default void updateSnipingAim(LivingEntity owner, Vec3 lookDirection) {}

        default void syncMovementLock(LivingEntity owner, AttackState state, boolean movementLocked) {}
        default boolean movementReactionLocked(LivingEntity owner) { return false; }
        /** Actual MOVE entry owns the real entity's victim reaction action;
         * HURT/KD AttackState values are a compatibility presentation shadow. */
        default boolean deferredMovementReactionEntry() { return false; }
        /** Command1C state2 only requests MOVE; it carries no new impulse input. */
        default void requestStateOnlyKnockdown(LivingEntity owner) {}
        /** Surviving admitted damage-command0C input writer. This is NOT
         * SyncUnitHurtState(raw0), which returns before any writes. */
        default void admittedVictimCommandInput(LivingEntity owner,Vec3 direction,float speed,int commandHurtTypeRaw) {}
        default boolean selectedKnockdownBack(LivingEntity owner, boolean suggested) { return suggested; }
        default void onAttackStateTransition(LivingEntity owner, AttackState previous, AttackState next) {}
        /** The entered state's action is configured: its weapon slot, animation token and playback rate. */
        default void onAttackActionEntered(LivingEntity owner, AttackState previous, AttackState state,
                                           int slotIndex, String token, float rate) {}
        /** MeleeTrackingInit 0x697360: Move is in BoostDash (+0x5C) heading forward (+0x1A8 == 1). */
        default boolean meleeTrackingStartsInLoop(LivingEntity owner) { return false; }
        /** The weapon a charging slot's reached stage fires (0x6B5CE0 after RangeInit), or null. */
        default WeaponSlot chargeStageSlot(LivingEntity owner, int slotIndex) { return null; }
        default SourceMapWeaponTiming.Profile resolveMapWeaponTiming(LivingEntity owner, WeaponSlot slot) {return null;}
        default void beginMapWeaponCombo(LivingEntity owner, WeaponSlot slot) {}
        default void mapWeaponMessage(LivingEntity owner, WeaponSlot slot, boolean firstAttackPoint,
                                      int attackPointCount, boolean stopped, int currentTick) {}

        default void beginSpecialAttack(LivingEntity owner, WeaponSlot slot,
                                        SpecialAttackFamily family, AttackState state,
                                        int activeSlot, int currentTick) {}

        default void tickSpecialAttack(LivingEntity owner, WeaponSlot slot,
                                       SpecialAttackFamily family, AttackState state,
                                       int activeSlot, int currentTick) {}

        default void endSpecialAttack(LivingEntity owner, WeaponSlot slot,
                                      SpecialAttackFamily family, AttackState previousState,
                                      int activeSlot, int currentTick) {}
        default boolean sourceCinematicReady(LivingEntity owner){return true;}
        default boolean sourceRangedSpecialFeedbackPending(LivingEntity owner){return false;}
        default void sourceCinematicClock(LivingEntity owner,int update,int initialRemainingTicks) {}
        default SourceCinematicTerminalMessage.Resolution sourceCinematicTerminalMessages(
                LivingEntity owner,WeaponSlot slot,SourceCinematicTimeline timeline){
            return SourceCinematicTerminalMessage.resolve(timeline,slot);
        }
        default void sourceCinematicTerminalMessage(LivingEntity owner,WeaponSlot slot,
                SourceCinematicTerminalMessage.Event event){}
    }

    /** Intent from a controller that owns the tracking input, evaluated at the tracking boundary. */
    public enum TrackingInput { FOLLOW, HOLD, SWING, RELEASE }

    public record SourceActionContext(
            String model,
            String action,
            String animation,
            int inclusiveFrames,
            int presentationReleaseFrame,
            SourceActionTiming.Profile profile,
            SourceModelActionCatalog.Binding binding) {
        /** Supplied runtime-bridge fixture context, never packaged authority.
         * Ordinary PLAY admission below requires its exact packaged binding. */
        public SourceActionContext(String model,String action,String animation,int inclusiveFrames,
                int presentationReleaseFrame,SourceActionTiming.Profile profile) {
            this(model,action,animation,inclusiveFrames,presentationReleaseFrame,profile,null);
        }
        public SourceActionContext(SourceModelActionCatalog.Binding binding,int presentationReleaseFrame) {
            this(binding.model(),binding.action(),binding.animation(),binding.inclusiveFrames(),
                    presentationReleaseFrame,binding.profile(),binding);
        }
        public SourceActionContext {
            Objects.requireNonNull(model);
            Objects.requireNonNull(action);
            Objects.requireNonNull(animation);
            Objects.requireNonNull(profile);
            if (model.isBlank() || action.isBlank() || animation.isBlank()
                    || inclusiveFrames <= 0
                    || presentationReleaseFrame < -1
                    || !profile.model().equals(model)
                    || !profile.action().equals(action)
                    || !profile.animation().equals(animation))
                throw new IllegalArgumentException("source action context identity differs");
            if(binding!=null && (!binding.ownsProfile(profile)
                    || !binding.model().equals(model) || !binding.action().equals(action)
                    || !binding.animation().equals(animation) || binding.inclusiveFrames()!=inclusiveFrames))
                throw new IllegalArgumentException("source action context differs from its packaged binding");
        }
    }

    // -------------------------------------------------------------------------
    // Constants
    // -------------------------------------------------------------------------

    /** Number of source weapon slots: keys 1/2/3 plus key 4 fatal/special. */
    public static final int WEAPON_SLOT_COUNT = 4;

    // -------------------------------------------------------------------------
    // Core state
    // -------------------------------------------------------------------------

    /** Current FSM state. Mirrors CUnit+0x09D8 (current FSM state ID). */
    private AttackState currentState;

    /**
     * Four source weapon slots: normal weapons at 0/1/2 and fatal/special at 3.
     * Populated at entity creation from the unit's GridData (GDT) record.
     * Mirrors the weapon-state sub-object at CUnitAttackFSM+0x0048.
     */
    private final WeaponSlot[] weaponSlots;
    private final SourceWeaponBank weaponBank;

    /** Index of the currently active weapon slot (0–2). */
    private int activeSlot;

    // -------------------------------------------------------------------------
    // Sub-systems
    // -------------------------------------------------------------------------

    /** Melee combo chain tracker. Manages CUnitAttackFSM+0x0240. */
    private final ComboTracker comboTracker;

    /** Shield / guard HP system. Manages CUnitAttackFSM+0x0AD1 and m_Guard. */
    private final GuardSystem guardSystem;

    // -------------------------------------------------------------------------
    // Timers (all in server ticks, 20 TPS)
    // -------------------------------------------------------------------------

    /**
     * Ticks remaining in the current attack animation.
     * Set to the weapon slot's cooldownTicks when an attack starts;
     * decremented in phase 6 of {@link #tick}.
     */
    private int attackTimer;
    /** Source updates run so far ({@link #advanceSourceStep}), and LOCK_ON's own clock:
     * the update its start action finishes on, counted from the update after entry. */
    private long sourceStepSerial;
    private int lockOnSourceUpdates;
    private int lockOnTerminalSourceUpdate;
    /** The source update MeleeTracking was entered in, and whether a direct loop entry
     * still owes the loop body BE38A0 runs with its init. */
    private long meleeTrackingEntrySerial;
    private long meleeTrackingEntryId;
    private boolean meleeTrackingEntryBodyPending;
    /** MeleeTrackingUpdate's loop update count (+0xBBC), cleared by MeleeTrackingInit. */
    private int meleeTrackingLoopUpdates;
    /** 0x697600 ends the loop on an attack press (+0xDCD) once +0xBBC reaches 15. */
    private static final int MELEE_TRACKING_PRESS_END_LOOP_UPDATES = 15;
    private int actionAdmittedTick=Integer.MIN_VALUE;
    /** The source update each slot's cooldown was armed in; 0x6B6570 counts it from the next. */
    private final long[] cooldownArmedSerial={Long.MIN_VALUE,Long.MIN_VALUE,Long.MIN_VALUE,Long.MIN_VALUE};
    private boolean sourceJumpLoopAllowed=true; // ctor/Idle B39=1
    /** 694640 closes B38. The matching 6B41A0 model receipt can reopen it. */
    private boolean sourceRangeMovementOpen;
    public boolean sourceRangeMovementOpen(){return sourceRangeMovementOpen;}
    /** Native 6B3960 ctor / 6C5FA0 entry / 6BDEA0 release. This is not a
     * lazily inferred "any special active" flag. */
    private int sourceBc8;
    public int sourceBc8(){return sourceBc8;}
    /** The bounded local Idle path queues the stable descriptor Attack+34.
     * It is not a captured weapon pointer or a second input-event queue. */
    private enum SourcePendingDescriptor { ORDINARY_RANGE_34 }
    private SourcePendingDescriptor sourcePendingDescriptor;
    public boolean hasPendingSourceOrdinaryRange(){return sourcePendingDescriptor==SourcePendingDescriptor.ORDINARY_RANGE_34;}
    /** Explicit MC unsupported-writer recovery, never a forged native terminal. */
    public void rejectUnrepresentedRetainedClock(int tick){
        if(ownerAxisMotionCursor!=null&&ownerAxisMotionCursor.retainedModelOwnsClock())
            forceEnterState(AttackState.IDLE,tick);
    }
    /** Recovered pending-first membership only for ordinary Range+34. */
    public boolean isEffectiveSourceOrdinaryRange(){return sourcePendingDescriptor!=null
            ?sourcePendingDescriptor==SourcePendingDescriptor.ORDINARY_RANGE_34:currentState==AttackState.RANGE_ATTACK;}
    public boolean sourceJumpLoopAllowed(){return sourceJumpLoopAllowed;}
    public void writeSourceJumpLoopAllowed(boolean allowed){sourceJumpLoopAllowed=allowed;}
    /** Current-client BaseMelee continuation lifetime, counted in literal
     * source updates. It is opened by message2/current input or a matching
     * non-final terminal receipt, never by physical contact. */
    private int meleeContinuationSourceUpdatesRemaining;
    private boolean meleeMessage2Latched;
    private boolean meleeRawHandleArmed;
    private int pendingMeleeComboCommandSlot = -1;
    private int pendingMeleeComboCommandTick = Integer.MIN_VALUE;

    public boolean isMeleeComboCancelWindowOpen() {
        return currentState == AttackState.MELEE_ATTACK
                && (meleeContinuationSourceUpdatesRemaining > 0 || meleeMessage2Latched);
    }
    private List<String> activeScriptAnimationTokens = List.of();
    private int activeScriptAnimationIndex = -1;
    private int activeScriptAnimationTicksRemaining;
    private SourceSwordLightTimeline activeSourceSwordLightTimeline =
            SourceSwordLightTimeline.NONE;
    private boolean activeScriptPostSequenceStarted;
    private int activeScriptPostSequenceTicksRemaining;
    private int activeScriptPostSequenceElapsedTicks;
    private int activeScriptPostSequenceHoldTicks;
    private SourceCinematicTimeline activeCinematicTimeline;
    private int sourceCinematicUpdate=-1;
    private int cinematicPrepareRemainingTicks;
    /** The special melee preparation started without an action handle (see holdWithoutPreparationHandle). */
    private boolean specialMeleePreparationHandleMissing;
    private SourceCinematicTerminalMessage.Resolution cinematicTerminalMessages;
    private final SourceSwordLightPlayback sourceSwordLightPlayback =
            new SourceSwordLightPlayback();
    private final SourceSwordLightSlots sourceSwordLightSlots;
    private SourceWeaponNodeScripts.Profile activeWeaponNodeProfile;
    private int activeAnimationDurationTicks;
    private SourceActionTiming.Plan activeSourceActionTiming;
    private SourceActionTiming.Profile activeSourceActionProfile;
    private int activeSourceAnimationFrames;
    private SourceActionContext activeSourceActionOverride;
    private dev.capsulearena.client.animation.SourceRangedAnimationDecision activeRangedDecision=
            dev.capsulearena.client.animation.SourceRangedAnimationDecision.notApplicable();
    /** Special melee +0x98 holding with handle 0: no clock, no new action, no strike. */
    public boolean sourceSpecialMeleeWithoutHandle(){
        return currentState==AttackState.SPECIAL_MELEE_ATTACK&&specialMeleePreparationHandleMissing;
    }
    public boolean sourceRangeWithoutHandle(){
        return currentState==AttackState.RANGE_ATTACK&&(activeRangedDecision.disposition()==
                dev.capsulearena.client.animation.SourceRangedAnimationDecision.Disposition.LOOKUP_MISS_RETAIN_RAW
                ||activeRangedDecision.disposition()==dev.capsulearena.client.animation.SourceRangedAnimationDecision.Disposition.UNSUPPORTED_D8C);
    }
    private String activeReleaseTimingProducer = "presentation-candidate-not-native-message";
    private int activeReleaseTick;
    private float activePlaybackRate = 1.0f;
    /**
     * Raw primary-slot binding, distinct from the logical combo action above.
     * 697DC0 always requests the next logical stay action, but BF27B0
     * control-1 keeps these fields when that request resolves to the same ANI.
     */
    private String playbackAnimationToken = "idle";
    private String playbackAnimationId;
    private SourceActionTiming.Plan playbackSourceActionTiming;
    private SourceActionTiming.Profile playbackSourceActionProfile;
    private int playbackSourceAnimationFrames;
    private float playbackRate = 1.0f;
    /** Initial rate of the current raw generation. Same-ANI control-1 writes
     * change the live/cached raw rate without rewriting this history anchor. */
    private float playbackEntryRate = 1.0f;
    private boolean retainingMeleeRawPlayback;

    /**
     * Per-slot cooldown timers — indexed by slot.
     * Set when an attack completes; decremented in phase 6 of {@link #tick}.
     * An attack cannot be initiated while the slot's timer > 0.
     */
    private final int[] cooldownTimers;

    // -------------------------------------------------------------------------
    // Pending input flags (set by player input handlers, consumed in phase 7)
    // -------------------------------------------------------------------------

    /** Slot index of a queued attack request (-1 = none). */
    private int pendingAttackSlot;
    /** The slot of a pending attack command (the key's press edge 0x672FD0 {@code +0xDCD}, or a
     * programmatic command); -1 when the pending request only comes from the held key. */
    private int pendingAttackCommandSlot = -1;
    private boolean pendingAttackRequiresSelection;
    private int meleeTargetId = -1;

    /** Whether a guard input was requested this tick. */
    private boolean pendingGuard;

    /** Whether guard input was released this tick. */
    private boolean pendingGuardRelease;
    private int pendingSniperSlot;
    private boolean pendingSniperRelease;
    private boolean releaseScopeAfterPilotShot;
    private int pendingSniperPresses,pendingSniperPressSlot,sniperPrepareTicks;
    private boolean sourceKnockdownBackSelected;
    private int sourceStunScaleClassRaw = -1;
    private float sourceDynamicStunMultiplier = 1.0f;

    // -------------------------------------------------------------------------
    // Back-reference to the owning entity
    // -------------------------------------------------------------------------

    /**
     * Reference to the owning Minecraft entity.
     * Used for position queries, damage application, and boost gauge access.
     * Mirrors CUnitAttackFSM+0x0B2C (m_pOwnerUnit back-pointer).
     */
    private final LivingEntity owner;

    // -------------------------------------------------------------------------
    // Legacy attack-labelled gauge arithmetic (not a gameplay call carrier)
    // -------------------------------------------------------------------------

    /** CUnit+0xBA0 — melee boost drain factor [0, 1]. */
    private float meleeDrainFactor;

    /** CUnit+0xBA4 — range boost drain factor [0, 1]. */
    private float rangeDrainFactor;

    /** CUnit+0xBA8 — special boost drain factor [0, 1]. */
    private float specialDrainFactor;

    /** CUnit+0xC10 — base boost cost multiplier. */
    private float baseBoostCost;

    /**
     * Compatibility-only callback. UnitEntity must not bind this to its gauge:
     * 671D40's flags describe Move/Jump callers, not AttackState categories.
     */
    private DoubleConsumer boostDeductor;

    /**
     * Callback that routes knockback velocity through MovementFSM instead of
     * directly setting MC's deltaMovement. Wired by UnitEntity at construction
     * time so that {@link #handleHit} delegates to MovementFSM.hurtInit() or
     * knockdownInit() which apply the correct original velocity formula and state
     * transition internally.
     */
    private KnockbackHandler knockbackHandler = KnockbackHandler.NOOP;
    private ReloadRateResolver reloadRateResolver = ReloadRateResolver.IDENTITY;
    private SpecialPointGate specialPointGate = SpecialPointGate.ALLOW;
    private BoostConsumptionGate boostConsumptionGate = BoostConsumptionGate.ALLOW;

    private RuntimeBridge runtimeBridge = RuntimeBridge.NOOP;
    private boolean sourceTickOpen,sourceTickFailed;
    private boolean sourceControllerRetired,sourceTickInitialized;
    private int scheduledMinecraftTick,nextScheduledSourceStep;
    private int pendingWeaponSelection = -1;
    private boolean selectionAnimationOverride;
    private boolean projectileSpawnQueued;
    private int queuedProjectileReleaseTicks;
    private int queuedProjectileSlot = -1;
    private AttackState queuedProjectileState = AttackState.IDLE;
    private SourcePrimaryAttackCursor primaryMessageCursor;
    private SourceOwnerAxisMotionCursor ownerAxisMotionCursor;
    private boolean sourceRangeTerminalPending;
    private int rushActionSourceUpdate=-1;
    private int rangedPreparationSourceUpdate=-1;
    private int primaryMessageCount;
    private String activeAnimationToken = "idle";
    private String activeAnimationId;
    private boolean movementLocked;
    private boolean externalSpecialHurtLatched;
    private SourceMapWeaponTiming.Profile activeMapTiming;
    private int mapLastEventTick=-1;
    private int mapAttackPointCount;

    // -------------------------------------------------------------------------
    // Constructor
    // -------------------------------------------------------------------------

    /**
     * Construct an AttackFSM for the given entity with its four source weapon slots
     * and unit-specific boost drain factors.
     *
     * @param owner           owning entity (for position, boost gauge, damage)
     * @param meleeSlot       slot 0 — melee weapon configuration
     * @param rangeSlot       slot 1 — range weapon configuration
     * @param heavySlot       slot 2 — heavy/special weapon configuration
     * @param specialSlot     slot 3 — fatal/special weapon selected by original key 4
     * @param maxGuardHp      maximum guard HP (from GridData)
     * @param meleeDrain      CUnit+0xBA0
     * @param rangeDrain      CUnit+0xBA4
     * @param specialDrain    CUnit+0xBA8
     * @param baseBoostCost   CUnit+0xC10
     */
    public AttackFSM(
            LivingEntity owner,
            WeaponSlot meleeSlot,
            WeaponSlot rangeSlot,
            WeaponSlot heavySlot,
            WeaponSlot specialSlot,
            float maxGuardHp,
            float meleeDrain,
            float rangeDrain,
            float specialDrain,
            float baseBoostCost) {
        this(owner, meleeSlot, rangeSlot, heavySlot, specialSlot,
                SourceGuardProfile.provisional(maxGuardHp), meleeDrain, rangeDrain,
                specialDrain, baseBoostCost);
    }

    public AttackFSM(
            LivingEntity owner,
            WeaponSlot meleeSlot,
            WeaponSlot rangeSlot,
            WeaponSlot heavySlot,
            WeaponSlot specialSlot,
            SourceGuardProfile guardProfile,
            float meleeDrain,
            float rangeDrain,
            float specialDrain,
            float baseBoostCost) {
        this(owner, new SourceWeaponBank("", false, meleeSlot, rangeSlot, heavySlot, specialSlot),
                guardProfile, meleeDrain, rangeDrain, specialDrain, baseBoostCost);
    }

    public AttackFSM(
            LivingEntity owner, SourceWeaponBank bank, SourceGuardProfile guardProfile,
            float meleeDrain, float rangeDrain, float specialDrain, float baseBoostCost) {
        this(owner, bank, guardProfile, meleeDrain, rangeDrain, specialDrain, baseBoostCost,
                new SourceSwordLightSlots());
    }

    public AttackFSM(
            LivingEntity owner, SourceWeaponBank bank, SourceGuardProfile guardProfile,
            float meleeDrain, float rangeDrain, float specialDrain, float baseBoostCost,
            SourceSwordLightSlots sourceSwordLightSlots) {
        this.owner = owner;
        this.sourceSwordLightSlots = Objects.requireNonNull(sourceSwordLightSlots);
        this.weaponBank = bank;
        this.weaponSlots = bank.slots;
        this.comboTracker = new ComboTracker();
        this.guardSystem = bank.guardState(guardProfile);
        this.guardSystem.endGuard();
        this.currentState = AttackState.IDLE;
        this.activeSlot = 0;
        this.attackTimer = 0;
        this.cooldownTimers = bank.cooldowns;
        this.pendingAttackSlot = -1;
        this.pendingAttackCommandSlot = -1;
        this.pendingGuard = false;
        this.pendingGuardRelease = false;
        this.pendingSniperSlot = -1;
        this.pendingSniperRelease = false;
        this.queuedProjectileReleaseTicks = 0;
        this.meleeDrainFactor = meleeDrain;
        this.rangeDrainFactor = rangeDrain;
        this.specialDrainFactor = specialDrain;
        this.baseBoostCost = baseBoostCost;
    }

    // -------------------------------------------------------------------------
    // Main tick — 8-phase UpdateProc (CUnit::UpdateProc @ 0x006899B0)
    // -------------------------------------------------------------------------

    /**
     * Per-server-tick update.  Must be called exactly once per tick from the
     * owning entity's {@code tick()} override.
     *
     * <p>Implements the 8-phase loop documented in CUnit::UpdateProc:
     * <ol>
     *   <li>Destroy expired objects</li>
     *   <li>Combat collision checks</li>
     *   <li>Spawn projectiles</li>
     *   <li>Animation state sync</li>
     *   <li>Sniping mode update</li>
     *   <li>Cooldown ticks</li>
     *   <li>FSM state transitions</li>
     *   <li>Movement sync</li>
     * </ol>
     *
     * @param currentTick current server tick (from entity.tickCount)
     */
    public void tick(int currentTick) {
        tick(currentTick,ignored->{});
    }

    /** One model -> Move -> Attack -> Jump sequence per source update. The
     * entity supplies its real Move dispatcher, not a second three-step batch.
     * This boundary does not claim the separate raw-model-bank or gauge phases
     * are complete. Standalone callers may retain the no-Move overload. */
    public void tick(int currentTick,IntConsumer dispatchMoveSourceStep) {
        Objects.requireNonNull(dispatchMoveSourceStep,"dispatchMoveSourceStep");
        for(int substep=0;substep<3;substep++)
            if(advanceSourceStep(currentTick,substep,dispatchMoveSourceStep)!=SourceStepOutcome.COMPLETED)return;
    }

    public enum SourceStepOutcome { COMPLETED, RETIRED_AFTER_MOVE, RETIRED_AFTER_ATTACK }

    /** Explicit controller replacement, not an animation reset on a retained
     * model. Outstanding local receipts cannot belong to the new controller. */
    public void retireForReplacement(){
        restoreChargeBaseSlot(); // the bank keeps its base records
        sourceControllerRetired=true;ownerAxisMotionCursor=null;
        sourcePendingDescriptor=null;
        if(primaryMessageCursor!=null)primaryMessageCursor.cancel();
        primaryMessageCursor=null;projectileSpawnQueued=false;
    }
    public boolean isSourceControllerRetired(){return sourceControllerRetired;}

    /** The unit orchestrator owns all three steps and may change controllers
     * between them. A stable controller must not skip/repeat a source step. */
    public SourceStepOutcome advanceSourceStep(int currentTick,int substep,IntConsumer dispatchMoveSourceStep){
        return advanceSourceStep(currentTick,substep,dispatchMoveSourceStep,false);
    }

    /** Only an unused, explicitly new MC controller may enter after this
     * step's old-model/Move phases. No old receipt is advanced or adopted. */
    public SourceStepOutcome advanceReplacementAfterMove(int currentTick,int substep){
        admitReplacementBoundary(currentTick,substep);
        return advanceSourceStep(currentTick,substep,ignored->{},true);
    }

    /** Replacement during Attack does not re-enter Attack in the same source
     * update (BE38A0 has no update/enter loop). Complete only the unit's tail. */
    public void completeReplacementAfterAttack(int currentTick,int substep){
        admitReplacementBoundary(currentTick,substep);
        sourceTickOpen=true;
        try{finishSourceStep(currentTick,substep);nextScheduledSourceStep=substep+1;}
        catch(RuntimeException|Error failure){sourceTickFailed=true;throw failure;}
        finally{sourceTickOpen=false;}
    }

    private void admitReplacementBoundary(int currentTick,int substep){
        if(sourceTickInitialized||sourceTickOpen||sourceTickFailed||sourceControllerRetired||substep<0||substep>2)
            throw new IllegalStateException("replacement requires a fresh controller and exact source-step boundary");
        sourceTickInitialized=true;scheduledMinecraftTick=currentTick;nextScheduledSourceStep=substep;
    }

    private SourceStepOutcome advanceSourceStep(int currentTick,int substep,IntConsumer dispatchMoveSourceStep,boolean replacementAfterMove) {
        Objects.requireNonNull(dispatchMoveSourceStep,"dispatchMoveSourceStep");
        if(sourceTickOpen||sourceTickFailed)throw new IllegalStateException("attack source phase is recursive or has incomplete history");
        if(sourceControllerRetired)throw new IllegalStateException("retired attack controller cannot resume");
        if(substep<0||substep>2)throw new IllegalArgumentException("source step must be 0..2");
        boolean newTick=!sourceTickInitialized||scheduledMinecraftTick!=currentTick;
        if(newTick){
            if(substep!=0||sourceTickInitialized&&nextScheduledSourceStep!=3)
                throw new IllegalStateException("attack source tick skipped a step");
            sourceTickInitialized=true;scheduledMinecraftTick=currentTick;nextScheduledSourceStep=0;
        }
        if(substep!=nextScheduledSourceStep)throw new IllegalStateException("attack source step repeated or out of order");
        sourceTickOpen=true;sourceStepSerial++;
        try {
        // --- Phase 1: Destroy expired objects --------------------------------
        if(newTick)runtimeBridge.destroyExpiredCombatObjects(owner, currentTick);

        Throwable sourceFailure=null;
        try {
        if(!replacementAfterMove)runtimeBridge.beforeAttackSourceUpdate(owner,currentTick,substep);
        var modelClock=replacementAfterMove?null:ownerAxisMotionCursor;
        var modelMessages=primaryMessageCursor;
        var modelState=currentState;
        int modelSlot=activeSlot;
        boolean ordinaryMessagesAdvancedWithModel=modelClock!=null&&modelMessages!=null
                &&(modelState==AttackState.RANGE_ATTACK||modelState==AttackState.SNIPER_ATTACK);
        SourceOwnerAxisMotionCursor.Receipt modelReceipt=null;

        // --- Phase 2: Combat collision checks --------------------------------
        if(!replacementAfterMove&&rushActionSourceUpdate>=0&&activeSourceActionTiming!=null)
            rushActionSourceUpdate=Math.min(activeSourceActionTiming.terminalSourceUpdate(),rushActionSourceUpdate+1);
        if(!replacementAfterMove&&rangedPreparationSourceUpdate>=0&&activeSourceActionTiming!=null)
            rangedPreparationSourceUpdate=Math.min(activeSourceActionTiming.terminalSourceUpdate(),rangedPreparationSourceUpdate+1);
        // CModelObs updates its own position before the matching attack FSM
        // consumes messages/contacts. Ordinary melee, thrown attacks and ranged
        // recoil use the same self-model event clock, never a second utility timer.
        if (modelClock != null) {
            if(ordinaryMessagesAdvancedWithModel&&modelMessages.sourceUpdate()
                    !=(modelClock.receiptOwnsMessages()?modelClock.sourceUpdate():Math.min(modelClock.sourceUpdate(),activeSourceActionTiming.terminalSourceUpdate())))
                throw new IllegalStateException("ordinary model/message source clocks diverged");
            modelReceipt=modelClock.advanceSourceUpdateReceipt();
            runtimeBridge.applyOwnerAxisMotion(owner,weaponSlots[modelSlot],modelState,
                    modelReceipt.motions(),meleeTargetId,currentTick);
        }
        // 6899B0 updates the model before dispatching Move, then Attack.
        // In particular, melee contacts and ranged message delivery may not
        // run before the Move controller has consumed this source update.
        if(!replacementAfterMove){
            runtimeBridge.afterAttackModelSourceUpdate(owner,currentTick,substep);
            dispatchMoveSourceStep.accept(substep);
        }
        if(sourceControllerRetired)return SourceStepOutcome.RETIRED_AFTER_MOVE;
        runtimeBridge.beforeAttackControllerSourceUpdate(owner,currentTick,substep);
        // The state whose update runs in this source update; it decides 0x6B6570 below.
        AttackState slotUpdateState=currentState;
        consumePendingOrdinaryRangeDescriptor(currentTick);
        boolean sameModelOwner=modelClock==ownerAxisMotionCursor&&modelMessages==primaryMessageCursor
                &&modelState==currentState&&modelSlot==activeSlot;
        if(modelReceipt!=null&&sameModelOwner){
            if(modelState==AttackState.MELEE_ATTACK)consumeMeleeRawReceipt(currentTick,modelReceipt);
            else if(ordinaryMessagesAdvancedWithModel)consumeOrdinaryRangedRawReceipt(currentTick,modelReceipt);
        }
        if(sourceControllerRetired)return SourceStepOutcome.RETIRED_AFTER_ATTACK;
        // MeleeTrackingUpdate 0x697600 runs in every source update after its entry update.
        if ((currentState == AttackState.LOCK_ON || currentState == AttackState.MELEE_TRACKING)
                && sourceStepSerial != meleeTrackingEntrySerial) {
            boolean entryBody = meleeTrackingEntryBodyPending; // entered outside a source update
            meleeTrackingEntryBodyPending = false;
            // The update's attack press edge (CUnit+0xDCD, the FSMs' input +0xD).
            boolean attackPress = pendingAttackSlot >= 0 && pendingAttackCommandSlot == pendingAttackSlot
                    && attackMatchesSelection(pendingAttackSlot);
            WeaponSlot slot = weaponSlots[activeSlot];
            // The native refresh gate reads a joystick action. Keyboard and mouse keep
            // the target admitted at entry, even if the entity disappears during the lunge.
            boolean startPhase = currentState == AttackState.LOCK_ON;
            var trackingInput=runtimeBridge.trackingInput(owner,slot,meleeTrackingEntryId,meleeTargetId,
                    pendingWeaponSelection>=0 && pendingWeaponSelection!=activeSlot);
            if (trackingInput == TrackingInput.RELEASE) {
                releaseUnconsumedAttackInput();
                doEnterState(AttackState.IDLE,currentTick);
            } else if (trackingInput == TrackingInput.SWING) {
                releaseUnconsumedAttackInput();
                finishMeleeTracking(slot, currentTick);
            } else if (trackingInput == TrackingInput.FOLLOW) {
            // The start phase turns on its action's receipt, then plays the loop once that
            // receipt is finished (0xBEFE50: its frame grows by 0.5 x rate each update) and
            // runs the loop body in the same update.
            if (startPhase && lockOnTerminalSourceUpdate > 0
                    && ++lockOnSourceUpdates >= lockOnTerminalSourceUpdate) {
                doEnterState(AttackState.MELEE_TRACKING, currentTick);
                if(sourceControllerRetired)return SourceStepOutcome.RETIRED_AFTER_ATTACK;
            }
            boolean trackingComplete = runtimeBridge.updateMeleeTracking(
                    owner, slot, currentState, meleeTargetId, currentTick, !entryBody, startPhase);
            if (currentState == AttackState.MELEE_TRACKING
                    && (endsMeleeTrackingLoop(attackPress) | trackingComplete)) {
                finishMeleeTracking(slot, currentTick);
            }
            }
            if(sourceControllerRetired)return SourceStepOutcome.RETIRED_AFTER_ATTACK;
        }
        boolean ageWholeTickState=!runtimeBridge.sourceStepScheduling()||actionAdmittedTick!=currentTick;
        if (substep==2 && ageWholeTickState && isSpecialState(currentState)) {
            WeaponSlot slot = weaponSlots[activeSlot];
            runtimeBridge.tickSpecialAttack(owner, slot, slot.getSpecialAttackFamily(),
                    currentState, activeSlot, currentTick);
        }
        if(sourceControllerRetired)return SourceStepOutcome.RETIRED_AFTER_ATTACK;

        // --- Phase 3: Spawn projectiles --------------------------------------
        if (!ordinaryMessagesAdvancedWithModel && sameModelOwner
                &&modelClock==ownerAxisMotionCursor&&modelMessages==primaryMessageCursor
                &&modelState==currentState&&modelSlot==activeSlot
                && primaryMessageCursor != null && (currentState == AttackState.RANGE_ATTACK || currentState == AttackState.SNIPER_ATTACK)) {
            var cursor = primaryMessageCursor;
            for (var message : cursor.advanceSourceUpdateWithMovement()) {
                if (cursor != primaryMessageCursor) break; // A downstream state change cannot use the next action's handle.
                if (consumeSourceRangeMovement(message)) continue;
                var slot = weaponSlots[activeSlot];
                consumeObservedMessageAmmo(slot, activeSlot, message.value());
                primaryMessageCount++;
                runtimeBridge.sourceAttackMessage(owner, slot, currentState, activeSlot, message, currentTick);
            }
        }
        if(sourceControllerRetired)return SourceStepOutcome.RETIRED_AFTER_ATTACK;
        if(substep==2 && ageWholeTickState && currentState==AttackState.SPECIAL_MAP_WEAPON_COMBO && activeMapTiming!=null) {
            // Entry already dispatches frame zero. The first subsequent tick
            // ends at elapsed=1; Phase 7 has not decremented attackTimer yet.
            // Omitting +1 delays every literal DELAY message by a full MC tick.
            tickMapWeaponMessages(currentTick,Math.max(0,activeMapTiming.comboDurationTicks()-attackTimer+1));
        }
        if (substep==2 && ageWholeTickState && projectileSpawnQueued) {
            if (queuedProjectileReleaseTicks > 0) {
                queuedProjectileReleaseTicks--;
            }
            if (queuedProjectileReleaseTicks == 0) {
                runtimeBridge.spawnProjectile(owner, weaponSlots[queuedProjectileSlot],
                        queuedProjectileState, queuedProjectileSlot, currentTick);
                projectileSpawnQueued = false;
                queuedProjectileSlot = -1;
                queuedProjectileState = AttackState.IDLE;
            }
        }

        // --- Phase 4: Animation state sync -----------------------------------
        if(sourceControllerRetired)return SourceStepOutcome.RETIRED_AFTER_ATTACK;
        if(substep==2)tickAnimationSync();
        if(sourceControllerRetired)return SourceStepOutcome.RETIRED_AFTER_ATTACK;

        // --- Phase 5: Sniping mode update ------------------------------------
        if(substep==2)tickSnipingUpdate();
        if(sourceControllerRetired)return SourceStepOutcome.RETIRED_AFTER_ATTACK;

        // --- Phase 6: Cooldown ticks -----------------------------------------
        if(substep==2)tickCooldowns(currentTick);
        if(sourceControllerRetired)return SourceStepOutcome.RETIRED_AFTER_ATTACK;

        // --- Phase 7: FSM state transitions ----------------------------------
        if(substep==2||runtimeBridge.sourceStepScheduling())tickStateTransitions(currentTick,substep==2);
        if(sourceControllerRetired)return SourceStepOutcome.RETIRED_AFTER_ATTACK;
        // Idle's update 0x6BA6D0 calls 0x6B6570 after the attack head, once per source update.
        advanceSlotUpdate(slotUpdateState, substep);
        // BE38A0 runs a new state's update right after its init: a direct loop entry
        // (MeleeTrackingInit's +0x210 = 1) runs the loop body in its entry update.
        if (meleeTrackingEntryBodyPending && currentState == AttackState.MELEE_TRACKING
                && sourceStepSerial == meleeTrackingEntrySerial) {
            meleeTrackingEntryBodyPending = false;
            WeaponSlot slot = weaponSlots[activeSlot];
            var trackingInput=runtimeBridge.trackingInput(owner,slot,meleeTrackingEntryId,meleeTargetId,
                    pendingWeaponSelection>=0 && pendingWeaponSelection!=activeSlot);
            if (trackingInput == TrackingInput.RELEASE || trackingInput == TrackingInput.SWING) {
                releaseUnconsumedAttackInput();
                if (trackingInput == TrackingInput.SWING) finishMeleeTracking(slot, currentTick);
                else doEnterState(AttackState.IDLE, currentTick);
            } else if (trackingInput == TrackingInput.FOLLOW) {
                boolean trackingComplete = runtimeBridge.updateMeleeTracking(
                        owner, slot, currentState, meleeTargetId, currentTick, false, false);
                if (currentState == AttackState.MELEE_TRACKING
                        && (endsMeleeTrackingLoop(false) | trackingComplete)) {
                    finishMeleeTracking(slot, currentTick);
                }
            }
            if(sourceControllerRetired)return SourceStepOutcome.RETIRED_AFTER_ATTACK;
        }

        // --- Phase 8: Movement sync ------------------------------------------
        tickMovementSync();
        return sourceControllerRetired?SourceStepOutcome.RETIRED_AFTER_ATTACK:SourceStepOutcome.COMPLETED;
        } catch(RuntimeException|Error failure) {
            sourceFailure=failure;throw failure;
        } finally {
            if(sourceFailure==null&&sourceControllerRetired)runtimeBridge.retireAttackSourceUpdate(owner,currentTick,substep);
            else if(sourceFailure==null)finishSourceStep(currentTick,substep);
            else try{runtimeBridge.abortAttackSourceUpdate(owner,currentTick,substep);}
                catch(RuntimeException|Error cleanup){sourceFailure.addSuppressed(cleanup);}
        }
        }catch(RuntimeException|Error failure){sourceTickFailed=true;throw failure;}
        finally{sourceTickOpen=false;if(!sourceTickFailed&&!sourceControllerRetired)nextScheduledSourceStep=substep+1;}
    }

    private void finishSourceStep(int currentTick,int substep){
        try{runtimeBridge.afterAttackSourceUpdate(owner,currentTick,substep);}
        catch(RuntimeException|Error failure){
            try{runtimeBridge.abortAttackSourceUpdate(owner,currentTick,substep);}
            catch(RuntimeException|Error cleanup){failure.addSuppressed(cleanup);}
            throw failure;
        }
    }

    private void consumeOrdinaryRangedRawReceipt(int currentTick,SourceOwnerAxisMotionCursor.Receipt receipt) {
        var modelClock=ownerAxisMotionCursor;var messages=primaryMessageCursor;
        int slotIndex=activeSlot;var slot=weaponSlots[slotIndex];var state=currentState;
        if(sourceRangeTerminalPending){doEnterState(AttackState.IDLE,currentTick);return;}
        for(var message:modelClock.receiptOwnsMessages()?messages.consumeModelReceipt(receipt,true):messages.advanceSourceUpdateWithMovement()) {
                if(ownerAxisMotionCursor!=modelClock||primaryMessageCursor!=messages||currentState!=state||activeSlot!=slotIndex)return;
                    if(consumeSourceRangeMovement(message))continue;
                    consumeObservedMessageAmmo(slot, slotIndex, message.value());
                    primaryMessageCount++;
                    runtimeBridge.sourceAttackMessage(owner,slot,state,slotIndex,message,currentTick);
        }
        if(receipt.finished()&&ownerAxisMotionCursor==modelClock&&primaryMessageCursor==messages
                &&activeRangedDecision.disposition()==dev.capsulearena.client.animation.SourceRangedAnimationDecision.Disposition.PLAY)
            sourceRangeTerminalPending=true;
    }

    private boolean consumeSourceRangeMovement(SourceActionTiming.Message message) {
        if(message.value()!=3)return false;
        if(currentState==AttackState.RANGE_ATTACK && runtimeBridge.observedSourceModelSplit(owner))
            sourceRangeMovementOpen=true;
        return true;
    }

    private void consumeObservedMessageAmmo(WeaponSlot slot, int slotIndex, int message) {
        int before = slot.getAmmoCurrent();
        slot.consumeSourceMessageAmmo(message, runtimeBridge.sourceAmmoConsumptionInhibited(owner, slotIndex));
        int after = slot.getAmmoCurrent();
        if (after < before && !owner.level().isClientSide() && SourceCombatEventObservation.watches(owner.getUUID())) {
            SourceCombatEventObservation.entity("server", "source-weapon-ammo-spent", owner.getUUID(), null, null,
                    owner.level().getGameTime(), owner.tickCount, -1,
                    java.util.Map.of("slot", slotIndex, "weaponId", slot.getSourceWeaponId(), "before", before, "after", after));
        }
    }

    /** PlayerMeleeUpdate 6B71C0 consumes one OBS receipt at a time. Message1
     * wins over message2 inside the same receipt, then BaseMeleeUpdate 691A80
     * consumes the repeated terminal flag and ages the 20-update window. */
    private void consumeMeleeRawReceipt(int currentTick,SourceOwnerAxisMotionCursor.Receipt receipt) {
        var receiptOwner=ownerAxisMotionCursor;
        int receiptSlot=activeSlot;
        WeaponSlot slot = weaponSlots[activeSlot];
            boolean bufferedComboCommand = pendingMeleeComboCommandSlot == activeSlot
                    && currentTick - pendingMeleeComboCommandTick <= 2;
            boolean currentInput = (pendingAttackCommandSlot == activeSlot || bufferedComboCommand)
                    && attackMatchesSelection(activeSlot);
            boolean changedPendingWeapon = pendingWeaponSelection >= 0
                    && pendingWeaponSelection != activeSlot;
            var decision = decideMeleeReceipt(
                    receipt.messages(), receipt.finished(), meleeRawHandleArmed,
                    meleeMessage2Latched, meleeContinuationSourceUpdatesRemaining,
                    currentInput, changedPendingWeapon,
                    comboTracker.getCurrentCombo(), slot.comboMax);
            if (decision.runHitScan()) {
                int comboIndex = comboTracker.getCurrentCombo();
                runtimeBridge.runMeleeHitScan(owner, slot, comboIndex,
                        slot.getDamageForCombo(comboIndex),
                        runtimeBridge.resolveMeleeRange(owner, slot, activeSlot,
                                slot.getRangeForCombo(comboIndex)),
                        slot.getHitCountForCombo(comboIndex), meleeTargetId);
                // Minecraft damage/retaliation callbacks can synchronously
                // replace this action. Its outgoing terminal/continuation
                // decision cannot reset the newly admitted interrupt to Idle.
                if(currentState!=AttackState.MELEE_ATTACK||activeSlot!=receiptSlot
                        ||ownerAxisMotionCursor!=receiptOwner)return;
            }
            meleeMessage2Latched = decision.message2Latched();
            meleeContinuationSourceUpdatesRemaining =
                    decision.continuationSourceUpdatesRemaining();
            meleeRawHandleArmed = decision.rawHandleArmed();
            if (decision.release()) {
                doEnterState(AttackState.IDLE, currentTick);
                return;
            }
            if (decision.continueNow()) {
                pendingAttackSlot = -1;
                pendingAttackCommandSlot = -1;
                pendingMeleeComboCommandSlot = -1;
                startMeleeContinuation(currentTick);
                slot = weaponSlots[activeSlot];
                // An unresolved next action has no admitted raw clock. Do not
                // replay the previous action or fabricate a per-current-token
                // empty-action branch: 6B71C0 checks weapon+0x265 (action 1).
                if (ownerAxisMotionCursor == null) return;
            }
    }

    static int selectMeleeReceiptMessage(List<SourceActionTiming.Message> messages) {
        if (messages.stream().anyMatch(message -> message.value() == 1)) return 1;
        if (messages.stream().anyMatch(message -> message.value() == 2)) return 2;
        return 0;
    }

    record MeleeReceiptDecision(
            boolean runHitScan,
            boolean message2Latched,
            int continuationSourceUpdatesRemaining,
            boolean rawHandleArmed,
            boolean continueNow,
            boolean release) { }

    /** One PlayerMeleeUpdate + BaseMeleeUpdate receipt. Message1 wins over
     * message2; current input can open +218 before Base ages it; terminal
     * receipts clear +224; continuation is tested only after that Base update. */
    static MeleeReceiptDecision decideMeleeReceipt(
            List<SourceActionTiming.Message> messages,
            boolean finished,
            boolean rawHandleArmed,
            boolean message2Latched,
            int continuationSourceUpdatesRemaining,
            boolean currentInput,
            boolean changedPendingWeapon,
            int comboIndex,
            int comboMax) {
        if (comboIndex < 0 || comboMax <= 0 || comboIndex >= comboMax
                || continuationSourceUpdatesRemaining < 0) {
            throw new IllegalArgumentException("invalid melee receipt state");
        }
        boolean nonFinal = comboIndex < comboMax - 1;
        boolean runHitScan = false;
        boolean handle = rawHandleArmed;
        int remaining = continuationSourceUpdatesRemaining;
        if (handle) {
            int receiptMessage = selectMeleeReceiptMessage(messages);
            runHitScan = receiptMessage == 1;
            if (receiptMessage == 2 && nonFinal) message2Latched = true;
            if (message2Latched && currentInput && !changedPendingWeapon) {
                remaining = 20;
            }
            if (finished) {
                handle = false;
                if (nonFinal) remaining = 20;
                else return new MeleeReceiptDecision(
                        runHitScan, message2Latched, 0, false, false, true);
            }
        }
        if (remaining > 0) {
            remaining--;
            if (changedPendingWeapon || remaining == 0) {
                return new MeleeReceiptDecision(
                        runHitScan, message2Latched, 0, handle, false, true);
            }
        }
        boolean continueNow = currentInput && remaining > 0 && nonFinal;
        return new MeleeReceiptDecision(
                runHitScan, message2Latched, remaining, handle, continueNow, false);
    }

    // -------------------------------------------------------------------------
    // Phase implementations
    // -------------------------------------------------------------------------

    /**
     * Phase 4 — Animation state sync.
     *
     * <p>Pushes the current {@link #currentState} to the animation controller
     * so the renderer can select the correct animation clip.  In the original this reads
     * the animation name from the table at CUnitAttackFSM+0x0248 and calls
     * FUN_00C571F0 (load/play animation by name).
     *
     * The resolved token/id pair is exposed through accessors and forwarded to
     * the runtime bridge for entity-data or packet synchronization.
     */
    private void tickAnimationSync() {
        activeAnimationToken = activeScriptAnimationIndex >= 0
                && activeScriptAnimationIndex < activeScriptAnimationTokens.size()
                ? activeScriptAnimationTokens.get(activeScriptAnimationIndex)
                : getActiveAnimationSlot() + (activeCinematicTimeline != null
                        || sourceSpecialMeleeWithoutHandle() ? "_combo" : "");
        if (sourceSpecialMeleeWithoutHandle()) activeAnimationId = null;
        else if (!selectionAnimationOverride&&!sourceRangeWithoutHandle())
            activeAnimationId = activeSourceActionOverride != null
                    ? activeSourceActionOverride.animation()
                    : weaponSlots[activeSlot].getAnimationId(activeAnimationToken);
        if (!retainingMeleeRawPlayback&&!sourceRangeWithoutHandle()&&!sourceSpecialMeleeWithoutHandle())
            bindRawPlaybackToActive();
        runtimeBridge.syncAnimation(owner, currentState, activeSlot,
                activeAnimationToken, activeAnimationId, comboTracker.getCurrentCombo());
    }

    /**
     * Phase 5 — Sniping mode update.
     *
     * <p>In the original: interpolates turret yaw (CUnit+0xD94) and pitch (CUnit+0xD9C)
     * toward the crosshair aim point, respecting per-axis speed limits
     * (+0xDB0 yaw speed, +0xDB4 pitch speed) and the countdown timer (+0xDAC).
     * Pitch is clamped to [-PI/2, 0.524 rad (~30°)].
     *
     * Turret interpolation itself is renderer/entity state, so the FSM forwards
     * the current look direction to the runtime bridge when sniping is active.
     */
    private void tickSnipingUpdate() {
        if (currentState != AttackState.SNIPING) return;
        Vec3 lookDirection = owner != null ? owner.getLookAngle() : Vec3.ZERO;
        runtimeBridge.updateSnipingAim(owner, lookDirection);
    }

    /**
     * Phase 6 — Cooldown ticks and guard HP regeneration.
     *
     * <p>Decrements all per-slot cooldown timers.  Advances the combo window
     * timer via {@link ComboTracker#tick()}.  Regenerates guard HP when not
     * guarding (mirrors the passive regen that occurs between guard uses in the original).
     *
     * @param currentTick current server tick
     */
    private void tickCooldowns(int currentTick) {
        boolean ageAction=!runtimeBridge.sourceStepScheduling()||actionAdmittedTick!=currentTick;
        if(ageAction&&currentState==AttackState.SNIPING && sniperPrepareTicks>0)sniperPrepareTicks--;
        // The slot routine 0x6B6570 (cooldowns, reloads, item recharge) runs per source
        // update in advanceSlotUpdate.

        // Decrement active attack animation timer
        if(ageAction){
        if(activeCinematicTimeline!=null)tickSourceCinematicClock();
        else if(!sourceSpecialMeleeWithoutHandle()){
        if (attackTimer > 0) attackTimer--;
        if (activeScriptAnimationIndex >= 0
                && activeScriptAnimationIndex < activeScriptAnimationTokens.size()) {
            if (!activeScriptPostSequenceStarted) {
                if (activeScriptAnimationTicksRemaining > 0) {
                    activeScriptAnimationTicksRemaining--;
                }
                if (activeScriptAnimationTicksRemaining == 0) {
                    if (activeScriptAnimationIndex + 1
                            < activeScriptAnimationTokens.size()) {
                        enterScriptActionBurst(activeScriptAnimationIndex + 1);
                    } else {
                        activeScriptPostSequenceStarted = true;
                        activeScriptPostSequenceElapsedTicks = 0;
                        activeScriptPostSequenceTicksRemaining =
                                activeScriptPostSequenceHoldTicks;
                        applySourceSwordLightPostSequence(0);
                    }
                }
            } else if (activeScriptPostSequenceTicksRemaining > 0) {
                activeScriptPostSequenceTicksRemaining--;
                activeScriptPostSequenceElapsedTicks++;
                applySourceSwordLightPostSequence(
                        activeScriptPostSequenceElapsedTicks);
            }
        }
        }
        }

        // The client has current/max shield fields and receives explicit shield
        // values in combat packets. No client-side per-frame shield increment is
        // present in the recovered runtime. Do not invent passive regeneration;
        // repair/skill restoration will enter through an explicit source event.
    }

    /**
     * Phase 7 — FSM state transitions.
     *
     * <p>Consumes any pending input flags ({@link #pendingAttackSlot},
     * {@link #pendingGuard}) and advances the state machine.  Mirrors the
     * dispatch logic in AttackBranch (0x006B11F0) and SpecialAttackBranch
     * (0x006B92A0), gated by the state transition table in {@link AttackState}.
     *
     * @param currentTick current server tick
     */
    private void tickStateTransitions(int currentTick,boolean minecraftTimers) {
        if (!runtimeBridge.guardInputAllowed(owner)) {
            pendingGuard = false;
            pendingGuardRelease = true;
        }
        if (pendingWeaponSelection >= 0 && currentState != AttackState.WEAPON_CHANGE) {
            int requested = pendingWeaponSelection;
            WeaponSlot destination = weaponSlots[requested];
            if (requested == runtimeBridge.selectedWeaponSlot(owner, activeSlot)
                    || !SourceWeaponSelection.admitsDestination(destination)) {
                pendingWeaponSelection = -1;
            } else {
                // PlayerMeleeUpdate 6B87C6..6B87E7 writes pending+244 even
                // during the action. BaseMeleeUpdate 691BC1..691BD8 releases
                // on a DIFFERENT pending slot only after a message2/terminal
                // continuation receipt opened +218.
                // Dropping every non-idle request made source sheath/MCA
                // impossible. A wind-up is still not freely cancellable.
                if (SourceWeaponSelection.canSheathMelee(currentState,
                        meleeContinuationSourceUpdatesRemaining)
                        || (currentState == AttackState.RANGE_ATTACK && sourceRangeMovementOpen
                        && SourceWeaponSelection.admitsDestination(destination)))
                    doEnterState(AttackState.IDLE, currentTick);
                boolean waiting = currentState == AttackState.MELEE_ATTACK
                        || currentState == AttackState.RANGE_ATTACK
                        || currentState == AttackState.LOCK_ON
                        || currentState == AttackState.MELEE_TRACKING;
                if (!waiting) {
                    pendingWeaponSelection = -1;
                    boolean neutral = (currentState == AttackState.IDLE
                            || currentState == AttackState.HURT_FLINCH
                            || currentState == AttackState.KNOCKDOWN)
                            && !pendingGuard && pendingSniperPresses == 0;
                    runtimeBridge.selectWeapon(owner, requested, currentTick, neutral);
                }
            }
        }
        if (pendingSniperRelease) {
            if (currentState == AttackState.SNIPING
                    && currentState.canTransitionTo(AttackState.IDLE)) {
                pendingSniperRelease = false;
                enterState(AttackState.IDLE, currentTick);
            } else pendingSniperRelease = false;
        }

        if (pendingGuardRelease) {
            pendingGuardRelease = false;
            if ((currentState == AttackState.GUARD_START
                    || currentState == AttackState.GUARDING
                    || currentState == AttackState.GUARD_REACT)
                    && currentState.canTransitionTo(AttackState.GUARD_END)) {
                enterState(AttackState.GUARD_END, currentTick);
            }
        }

        // Consume pending guard input first (guard has pre-emption over attacks
        // in the original — GuardStartInit can interrupt most non-hit states)
        if (pendingGuard) {
            pendingGuard = false;
            // Guard has pre-emption priority over attacks in the original --
            // GuardStartInit can interrupt most non-hit states. This is why
            // guard input is consumed before attack input.
            if (guardSystem.canGuard(currentTick)
                    && currentState.canTransitionTo(AttackState.GUARD_START)) {
                enterState(AttackState.GUARD_START, currentTick);
            }
        }

        // Idle's final guard queue overwrites its scope queue in 6BA6D0.
        // Preserve guard priority before committing our immediate MC transition.
        while(pendingSniperPresses>0) {
            pendingSniperPresses--;
            if(currentState==AttackState.IDLE) {
                WeaponSlot slot=weaponSlots[pendingSniperPressSlot];
                if(slot!=null && slot.isEnabled() && runtimeBridge.canStartSniping(owner,slot,pendingSniperPressSlot)) {
                    activeSlot=pendingSniperPressSlot;enterState(AttackState.SNIPING,currentTick);
                }
            } else if(currentState==AttackState.SNIPING) {
                boolean held=pendingAttackSlot==activeSlot;
                if(SourceSniperControl.scopedUpdate(true,held,sniperPrepareTicks==0,true)==SourceSniperControl.Decision.EXIT) {
                    pendingAttackSlot=-1;pendingAttackCommandSlot=-1;enterState(AttackState.IDLE,currentTick);
                }
            }
            // Source SniperAttack and other callbacks do not retain this edge.
        }
        if (pendingSniperSlot >= 0) {
            int requestedSlot = pendingSniperSlot;
            pendingSniperSlot = -1;
            WeaponSlot slot = weaponSlots[requestedSlot];
            if (currentState == AttackState.IDLE && slot != null && slot.isEnabled()
                    && runtimeBridge.canStartSniping(owner,slot,requestedSlot)
                    && currentState.canTransitionTo(AttackState.SNIPING)) {
                activeSlot = requestedSlot;
                enterState(AttackState.SNIPING, currentTick);
            }
        }

        // Consume pending attack input (lower priority than guard above)
        if (pendingAttackSlot >= 0 && !awaitingPilotRangedSelection()) {
            int requestedSlot = pendingAttackSlot;
            boolean command = pendingAttackCommandSlot == requestedSlot;
            boolean selected = attackMatchesSelection(requestedSlot);
            pendingAttackSlot = -1;
            pendingAttackCommandSlot = -1;
            pendingAttackRequiresSelection = false;
            boolean down = runtimeBridge.knockdownBlocksAttack(owner);
            if (selected && !down && SourceAttackRefusal.rangedPressPlaysCooling(currentState, command)) noteRangedPress();
            if (!selected || down) {
                // Drop invalidated input at the source consume boundary.
                // The requested weapon did not become the selected weapon in
                // this source step. Its press cannot fire the old slot.
            } else if (currentState == AttackState.LOCK_ON || currentState == AttackState.MELEE_TRACKING) {
                // MeleeTrackingUpdate 0x697600 never calls the attack head: it reads the
                // press only for its own end test, so any other press is lost.
            } else if (currentState == AttackState.MELEE_ATTACK && requestedSlot == activeSlot) {
                boolean bufferedComboCommand = pendingMeleeComboCommandSlot == requestedSlot
                        && currentTick - pendingMeleeComboCommandTick <= 2;
                if (command || bufferedComboCommand) {
                    if (isMeleeContinuationRequest(requestedSlot)) {
                        pendingMeleeComboCommandSlot = -1;
                        startMeleeContinuation(currentTick);
                    } else {
                        pendingMeleeComboCommandSlot = requestedSlot;
                        pendingMeleeComboCommandTick = currentTick;
                    }
                }
            } else if (isMeleeContinuationRequest(requestedSlot)) {
                pendingMeleeComboCommandSlot = -1;
                startMeleeContinuation(currentTick);
            } else if (currentState == AttackState.IDLE && !command && !heldKeyIssuesCommand(requestedSlot)) {
                // 0x6BA6D0: Idle calls the head for a held key only when the weapon's hit type is 2.
            } else if (!runtimeBridge.attackInputReturnsBeforeAttackBranch(owner, requestedSlot)) {
                noteAttackRefusal(requestedSlot, command);
                // Source PlayerMeleeUpdate has no pre-contact carry. An early
                // edge reaches the active non-interruptible state and is lost.
                processAttackRequest(requestedSlot, currentTick);
                runtimeBridge.afterAttackBranch(owner, requestedSlot);
            }
        }

        // LOCK_ON targeting phase: each tick while in LOCK_ON, search for the
        // nearest valid melee target. The attackTimer (3 ticks) gives a brief
        // window for target acquisition before auto-transitioning to MELEE_TRACKING.
        // The actual target entity resolution is handled externally by UnitEntity;
        // this FSM just manages the timing.
        if (currentState == AttackState.LOCK_ON && attackTimer > 0) {
            // Target acquisition happens via external query each tick.
            // When attackTimer expires, advanceExpiredState transitions to MELEE_TRACKING.
        }

        // Advance any timed states whose animation timer has expired.
        // This is what drives the automatic MELEE_ATTACK -> MELEE_RECOVERY -> IDLE
        // progression (and similar chains) when no new input arrives.
        if (minecraftTimers && attackTimer == 0 && !sourceRangeWithoutHandle() && !sourceSpecialMeleeWithoutHandle()
                &&!(currentState==AttackState.RANGE_ATTACK&&primaryMessageCursor!=null
                &&activeRangedDecision.disposition()==dev.capsulearena.client.animation.SourceRangedAnimationDecision.Disposition.PLAY)
                && !(currentState == AttackState.MELEE_ATTACK
                && ownerAxisMotionCursor != null)) {
            advanceExpiredState(currentTick);
        }

        // Tick guard update -- pass 0 damage because actual hit damage is
        // handled externally via handleHit(). This call only checks for
        // max-duration expiry and guard-break from accumulated damage.
        if (minecraftTimers && currentState == AttackState.GUARDING) {
            guardSystem.tickGuard(currentTick, 0.0f);
            if (!guardSystem.isGuarding()) {
                enterState(AttackState.GUARD_END, currentTick);
            }
        }
    }

    /**
     * Phase 8 — Movement sync.
     *
     * <p>Signals the movement FSM of any mobility restrictions imposed by the
     * current attack state.  In the original, most attack states lock out boost/dash
     * inputs, and knockdown/flinch states apply forced velocity via HurtInit.
     *
     * The resulting lock flag is exposed through {@link #isMovementLocked()}
     * and forwarded to the runtime bridge for MovementFSM/entity integration.
     */
    private void tickMovementSync() {
        WeaponSlot weapon=getWeaponSlot(activeSlot);
        movementLocked=SourceAttackMovementPermission.locked(currentState,
                weapon==null?0:weapon.getSourceProfile().movingShot());
        runtimeBridge.syncMovementLock(owner, currentState, movementLocked);
    }

    // -------------------------------------------------------------------------
    // Public input API
    // -------------------------------------------------------------------------

    /** Minecraft pilot lifecycle, not a source attack cancellation. Discard only
     * unconsumed commands; committed shots/actions, ammo, cooldown and reload live
     * on. A scoped shot finishes before giving up the departed pilot's scope. */
    public void releasePilotInputs() {
        releaseUnconsumedAttackInput();
        pendingWeaponSelection = -1;
        pendingGuard = false;
        pendingGuardRelease = currentState == AttackState.GUARD_START
                || currentState == AttackState.GUARDING || currentState == AttackState.GUARD_REACT;
        pendingSniperSlot = -1;
        pendingSniperPresses = 0;
        pendingSniperPressSlot = -1;
        pendingSniperRelease = currentState == AttackState.SNIPING;
        releaseScopeAfterPilotShot = currentState == AttackState.SNIPER_ATTACK;
    }

    /** Drop input before it is consumed. Any committed action keeps its release owner. */
    public void releaseUnconsumedAttackInput() {
        pendingAttackSlot = -1;
        pendingAttackCommandSlot = -1;
        pendingAttackRequiresSelection = false;
        pendingMeleeComboCommandSlot = -1;
    }

    /**
     * Request an attack on the given slot index.
     *
     * <p>The request is queued and processed in phase 7 of the next {@link #tick}
     * call.  This matches the original's input buffering behaviour where player commands
     * are collected each frame and resolved in the FSM update.
     *
     * @param slot 0/1/2 = normal weapons 1/2/3, 3 = fatal/special weapon 4
     */
    public void tryAttack(int slot) {
        if (slot < 0 || slot >= WEAPON_SLOT_COUNT) return;
        pendingAttackSlot = slot;
        pendingAttackCommandSlot = slot;
        pendingAttackRequiresSelection = false;
        if (currentState == AttackState.MELEE_ATTACK && slot == activeSlot) {
            pendingMeleeComboCommandSlot = slot;
            pendingMeleeComboCommandTick = owner != null ? owner.tickCount : 0;
        }
    }

    /** The attack key held down (0x672FD0 {@code +0xDCE}) without a new press. Idle turns it into a
     * command only for a hit-type-2 weapon (SourceAttackRefusal#localCommand); the other states
     * read it as before. */
    public void tryAttackHeld(int slot) {
        if (slot < 0 || slot >= WEAPON_SLOT_COUNT) return;
        pendingAttackSlot = slot;
        pendingAttackRequiresSelection = false;
    }

    public boolean hasPendingPrimaryAttackCommand() {
        return pendingAttackCommandSlot >= 0;
    }

    public void tryAttackSelected(int slot, boolean pressed) {
        if (slot < 0 || slot >= WEAPON_SLOT_COUNT) return;
        if (!pressed && pendingAttackCommandSlot >= 0) return;
        if (pressed) tryAttack(slot);
        else tryAttackHeld(slot);
        pendingAttackRequiresSelection = true;
    }

    private boolean attackMatchesSelection(int slot) {
        return !pendingAttackRequiresSelection || slot == runtimeBridge.selectedWeaponSlot(owner, activeSlot);
    }

    /**
     * Request entry into guard stance.
     *
     * <p>Queued and resolved in phase 7.  Mirrors the guard input handler that
     * calls GuardStartInit (0x00698E50) on the next FSM tick.
     */
    public void tryGuard() {
        pendingGuard = true;
    }

    /**
     * Request guard release. Guard is a held input in the original, so releasing the
     * key exits GUARD_START/GUARDING/GUARD_REACT through GUARD_END.
     */
    public void tryReleaseGuard() {
        pendingGuardRelease = true;
    }

    public void trySelectWeapon(int slot) {
        if (slot >= 0 && slot < WEAPON_SLOT_COUNT) pendingWeaponSelection = slot;
    }

    public int getPendingWeaponSelection() { return pendingWeaponSelection; }

    /** Source selection actions have their own carrier/rate; no ammo, shot or boost commit. */
    public void startWeaponSelectionAnimation(int slot, AttackState state, String token,
                                              String animation, int frames, float rate,
                                              boolean queuedImmediateNeutral, int tick) {
        if (state != AttackState.WEAPON_CHANGE && state != AttackState.FUNNEL_DEPLOY)
            throw new IllegalArgumentException("not a weapon-selection action");
        activeSlot = slot;
        doEnterState(state, tick);
        activeAnimationToken = token;
        activeAnimationId = animation;
        selectionAnimationOverride = true;
        activePlaybackRate = rate;
        var selectionPlan = state == AttackState.FUNNEL_DEPLOY && slot >= 0
                && slot < weaponSlots.length && weaponSlots[slot] != null
                ? weaponSlots[slot].getSourceActionTiming(token, rate) : null;
        activeAnimationDurationTicks = selectionPlan != null
                ? selectionPlan.durationTicks20()
                : ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(frames, rate);
        // Native BE3920 queues a state for the next source update. The MC
        // synchronized state carrier has a minimum one-server-tick interval.
        attackTimer = queuedImmediateNeutral ? 1 : activeAnimationDurationTicks;
        projectileSpawnQueued = false;
        runtimeBridge.syncAnimation(owner, currentState, activeSlot,
                activeAnimationToken, activeAnimationId, comboTracker.getCurrentCombo());
    }

    /** Request entry into raw-DIK_LSHIFT sniper scope for the selected weapon. */
    public void tryStartSniping(int slot) {
        if (slot < 0 || slot >= WEAPON_SLOT_COUNT) return;
        pendingSniperSlot = slot;
    }

    /** Action B is a press edge. Source ignores it during SniperAttack, not queues it for later. */
    public void tryToggleSniping(int slot) {
        if(slot<0 || slot>=WEAPON_SLOT_COUNT || currentState==AttackState.SNIPER_ATTACK)return;
        pendingSniperPressSlot=slot;pendingSniperPresses++;
    }
    public boolean isSniperPrepared() {return currentState==AttackState.SNIPING && sniperPrepareTicks==0;}

    /** Explicit scope-exit request. Physical keyboard input uses tryToggleSniping. */
    public void tryReleaseSniping() {
        if(currentState==AttackState.SNIPING)pendingSniperRelease = true;
    }

    /**
     * Process an incoming hit — apply damage to guard or health, trigger flinch
     * or knockdown.
     *
     * <p>Mirrors CUnitMoveFSM::HurtInit (0x006DBD90) and KnockdownInit.
     * Velocity formulas:
     * <ul>
     *   <li>Flinch:    {@code vel = vel * 0.6 + knockbackDir * knockbackSpeed}</li>
     *   <li>Knockdown: {@code vel = vel * 0.6 + knockbackDir * knockbackSpeed * 3.0}</li>
     * </ul>
     *
     * @param damage        incoming damage amount
     * @param knockbackDir  normalised direction of the hit (from attacker toward this unit)
     * @param knockbackSpeed speed scalar from the incoming damage data (CUnit+0x1C8 equivalent)
     */
    public void handleHit(float damage, Vec3 knockbackDir, float knockbackSpeed) {
        handleHit(damage, knockbackDir, knockbackSpeed,
                WeaponHitType.UNKNOWN, SourceShieldHitResolver.CLASS_1,
                SourceUnitHurtState.NORMAL);
    }

    /** Source-linked hit path with the exact raw client direction/type gate. */
    public void handleHit(float damage, Vec3 knockbackDir, float knockbackSpeed,
                          WeaponHitType incomingHitType, int directionClassRaw) {
        handleHit(damage, knockbackDir, knockbackSpeed, incomingHitType,
                directionClassRaw, SourceUnitHurtState.NORMAL);
    }

    /** Source-linked hit path with the server/client-authored unit hurt state. */
    public void handleHit(float damage, Vec3 knockbackDir, float knockbackSpeed,
                          WeaponHitType incomingHitType, int directionClassRaw,
                          SourceUnitHurtState unitHurtState) {
        handleHit(damage, knockbackDir, knockbackSpeed, incomingHitType,
                directionClassRaw, unitHurtState,
                SourceShieldDamageRouter.Context.UNRESOLVED);
    }

    /** Source-linked hit path including current-server ShieldType=3 inputs. */
    public void handleHit(float damage, Vec3 knockbackDir, float knockbackSpeed,
                          WeaponHitType incomingHitType, int directionClassRaw,
                          SourceUnitHurtState unitHurtState,
                          SourceShieldDamageRouter.Context shieldRoutingContext) {
        handleHit(damage,knockbackDir,knockbackSpeed,incomingHitType,directionClassRaw,unitHurtState,shieldRoutingContext,null);
    }
    public HitResolution handleHit(float damage,Vec3 knockbackDir,float knockbackSpeed,WeaponHitType incomingHitType,int directionClassRaw,
            SourceUnitHurtState unitHurtState,SourceShieldDamageRouter.Context shieldRoutingContext,SourceIntegerDamagePacket sourcePacket) {
        return handleHit(damage,knockbackDir,knockbackSpeed,incomingHitType,directionClassRaw,
                unitHurtState,shieldRoutingContext,sourcePacket,unitHurtState==null?-1:unitHurtState.getSourceRaw());
    }
    /** The selected reaction and literal MOVE+1C4 writer are separate inputs.
     * Ordinary command0C nonzero requests Hurt; server state2 is a later Sync. */
    public HitResolution handleHit(float damage,Vec3 knockbackDir,float knockbackSpeed,WeaponHitType incomingHitType,int directionClassRaw,
            SourceUnitHurtState unitHurtState,SourceShieldDamageRouter.Context shieldRoutingContext,SourceIntegerDamagePacket sourcePacket,
            int commandHurtTypeRaw) {
        if (!owner.isAlive() || owner.isInvulnerable()
                || (owner instanceof dev.capsulearena.entity.UnitEntity u && u.isSourcePhaseEvadeActive())) {
            return HitResolution.rejected(false);
        }
        Boolean sourceGuardByte=sourcePacket!=null?sourcePacket.guard():null;
        int shieldSlot = runtimeBridge.selectedWeaponSlot(owner, activeSlot);
        boolean shieldHitValid=sourceGuardByte!=null?sourceGuardByte:guardSystem.evaluateSourceShieldHit(shieldSlot,directionClassRaw,incomingHitType);
        if(sourceGuardByte!=null)guardSystem.observeSourceShieldPacket(shieldHitValid,directionClassRaw);
        boolean activeGuard = guardSystem.isGuarding();
        float healthDamage = damage;
        SourceShieldDamageRouter.Result shieldSplit = null;
        WeaponHitType effectiveHitType = incomingHitType != null && incomingHitType != WeaponHitType.UNKNOWN
                ? incomingHitType
                : (shieldRoutingContext != null ? shieldRoutingContext.hitType() : WeaponHitType.UNKNOWN);
        int rangeTypeRaw = shieldRoutingContext != null ? shieldRoutingContext.rangeTypeRaw() : 0;
        if (shieldHitValid&&(guardSystem.hasShieldPool()||sourceGuardByte!=null)) {
            shieldSplit = sourcePacket!=null
                    ? guardSystem.previewSourceDamagePacket(
                            sourcePacket.reportedRaw(), shieldRoutingContext)
                    : guardSystem.previewSourceDamage(damage,shieldRoutingContext);
            healthDamage = shieldSplit.healthDamage();
            if (owner instanceof dev.capsulearena.entity.UnitEntity u) {
                healthDamage = u.absorbSourceBeamMantleDamage(healthDamage, effectiveHitType, rangeTypeRaw);
            }
            if (!applySourceHealthDamage(healthDamage)) {
                return HitResolution.rejected(shieldHitValid);
            }
            guardSystem.commitSourceDamage(shieldSplit);
            if (!owner.isAlive()) {
                return HitResolution.accepted(false, shieldHitValid, healthDamage);
            }
            if (!specialAuthorizedAgainstHits())
                runtimeBridge.admittedVictimCommandInput(owner,knockbackDir,knockbackSpeed,commandHurtTypeRaw);
            if (activeGuard && unitHurtState != SourceUnitHurtState.KNOCKDOWN) {
                // Current-client shield sync (CUnit::OnNetworkMessage 0x006832F0,
                // case 0x1C) writes current Shield and dispatches the independent
                // packet hurt state; it has no shield==0 transition. The only
                // located direct m_Stunned transition is OBJ_MSG_UNIT_TRANSFORM
                // (CUnit::ProcessCombatEvent 0x006892A0, case 0x1D). Keep Guard
                // reaction independent of shield depletion.
                forceEnterState(AttackState.GUARD_REACT, owner.tickCount);
                return HitResolution.accepted(true, shieldHitValid, healthDamage);
            }
        }

        if (activeGuard && unitHurtState != SourceUnitHurtState.KNOCKDOWN) {
            // The original input/FSM allows Guard on units whose source Shield
            // capacity is zero. A direction/type-invalid hit also bypasses the
            // shield pool. Keep the stance/react state but route such damage
            // to health normally through the recovered current-server split;
            // never grant an invented infinite shield or a fake shield break.
            float postMantle = owner instanceof dev.capsulearena.entity.UnitEntity u
                    ? u.absorbSourceBeamMantleDamage(damage, effectiveHitType, rangeTypeRaw)
                    : damage;
            if (!applySourceHealthDamage(postMantle)) {
                return HitResolution.rejected(shieldHitValid);
            }
            if (!owner.isAlive()) {
                return HitResolution.accepted(false, shieldHitValid, postMantle);
            }
            runtimeBridge.admittedVictimCommandInput(owner,knockbackDir,knockbackSpeed,commandHurtTypeRaw);
            forceEnterState(AttackState.GUARD_REACT, owner.tickCount);
            return HitResolution.accepted(true, shieldHitValid, postMantle);
        }

        // A source-valid passive shield hit already applied only the HP share.
        // Otherwise apply the full incoming damage.
        if (shieldSplit == null) {
            if (owner instanceof dev.capsulearena.entity.UnitEntity u) {
                healthDamage = u.absorbSourceBeamMantleDamage(healthDamage, effectiveHitType, rangeTypeRaw);
            }
            if (!applySourceHealthDamage(healthDamage)) {
                return HitResolution.rejected(shieldHitValid);
            }
            if (!owner.isAlive()) {
                return HitResolution.accepted(false, shieldHitValid, healthDamage);
            }
            if (!specialAuthorizedAgainstHits())
                runtimeBridge.admittedVictimCommandInput(owner,knockbackDir,knockbackSpeed,commandHurtTypeRaw);
        }
        if (specialAuthorizedAgainstHits()) {
            sourceKnockdownBackSelected = false;
            return HitResolution.accepted(true, shieldHitValid, healthDamage);
        }
        // The packet's explicit hurt state is independent of the HP share.
        // A passive shield can absorb all HP damage without cancelling state 1/2.
        // Active guard already took its separate GUARD_REACT branch above.

        // This is the selected immediate reaction, not the common server's
        // UnitHurtState. Real ordinary receivers resolve command0C+18 first;
        // their state2 Sync is a separate state-only request after admission.
        SourceUnitHurtState resolvedHurtState = unitHurtState != null
                ? unitHurtState : SourceUnitHurtState.UNKNOWN;
        if (resolvedHurtState == SourceUnitHurtState.SPECIAL_HURT) {
            // Cinematic special control is position-locked by the owning
            // SpecialAttackSession. It must not inherit ordinary knockdown
            // velocity or the knockdown animation.
            forceEnterState(AttackState.SPECIAL_HURT, owner.tickCount);
            return HitResolution.accepted(true, shieldHitValid, healthDamage);
        }
        if (resolvedHurtState == SourceUnitHurtState.NO_REACTION) {
            // Admitted command0C raw0 already wrote shared input above but
            // requests no new reaction. Status-only Sync(raw0) is separate.
            sourceKnockdownBackSelected = false;
            return HitResolution.accepted(true, shieldHitValid, healthDamage);
        }
        if (resolvedHurtState == SourceUnitHurtState.UNKNOWN) {
            // Unknown producers remain fail-closed; defaulting an untraced
            // packet family to ordinary HurtInit would invent a state value.
            sourceKnockdownBackSelected = false;
            return HitResolution.accepted(true, shieldHitValid, healthDamage);
        }
        requestMovementReaction(knockbackDir, knockbackSpeed, resolvedHurtState.isKnockdown());
        return HitResolution.accepted(true, shieldHitValid, healthDamage);
    }

    /** An accepted Minecraft mob hit has already applied health damage and its impulse. */
    public boolean requestMobHitReaction(Vec3 direction) {
        if (!owner.isAlive() || specialAuthorizedAgainstHits()) return false;
        runtimeBridge.admittedVictimCommandInput(owner, direction, 0, SourceUnitHurtState.NORMAL.getSourceRaw());
        requestMovementReaction(direction, 0, false);
        return true;
    }

    private void requestMovementReaction(Vec3 knockbackDir, float knockbackSpeed, boolean isKnockdown) {
        if(runtimeBridge.deferredMovementReactionEntry()){
            knockbackHandler.apply(knockbackDir,knockbackSpeed,isKnockdown);
            return;
        }
        sourceKnockdownBackSelected = isKnockdown
                && KnockbackCalculator.isHitFromBehind(owner.getLookAngle(), knockbackDir);
        AttackState hitState = isKnockdown ? AttackState.KNOCKDOWN : AttackState.HURT_FLINCH;

        // Route knockback through MovementFSM so it applies the correct original
        // velocity formula (HurtInit 0x006DBD90 / KnockdownInit 0x006DC0E0)
        // and transitions the movement state machine. The velocity calculation,
        // 0.6 retention factor, 3x knockdown multiplier, and sanity clamp are
        // all handled inside MovementFSM.hurtInit() / knockdownInit() via
        // KnockbackCalculator.
        knockbackHandler.apply(knockbackDir, knockbackSpeed, isKnockdown);
        if (isKnockdown) sourceKnockdownBackSelected = runtimeBridge.selectedKnockdownBack(owner, sourceKnockdownBackSelected);

        // Force-transition into hit reaction (bypasses normal transition rules)
        forceEnterState(hitState, owner.tickCount);
    }

    // -------------------------------------------------------------------------
    // Boost consumption
    // -------------------------------------------------------------------------

    /**
     * Legacy arithmetic entry point, not a native Attack Init/Update consumer.
     * 671D40 flags1/2/3 are Move continuous / Move dash entry / Jump continuous;
     * unitSpec+136 is MasteredWeaponType, not the selected weapon's rank.
     * Kept only for old isolated callers; never invoke it from attack admission.
     */
    @Deprecated(forRemoval = true)
    public float consumeBoost(AttackState targetState) {
        if (!boostConsumptionGate.shouldConsume(targetState)) {
            return 0.0f;
        }
        WeaponSlot slot = weaponSlots[activeSlot];
        float cost = BoostCostCalculator.computeCost(
                slot,
                meleeDrainFactor,
                rangeDrainFactor,
                specialDrainFactor,
                baseBoostCost,
                targetState.getCategory());
        if (boostDeductor != null) {
            boostDeductor.accept(cost);
        }
        return cost;
    }

    /**
     * Compatibility observer for the deprecated arithmetic API. Not a source
     * gauge producer; the owning entity deliberately does not wire it.
     */
    @Deprecated(forRemoval = true)
    public void setBoostDeductor(DoubleConsumer deductor) {
        this.boostDeductor = deductor;
    }

    public void setSpecialPointGate(SpecialPointGate gate) {
        this.specialPointGate = gate != null ? gate : SpecialPointGate.ALLOW;
    }

    @Deprecated(forRemoval = true)
    public void setBoostConsumptionGate(BoostConsumptionGate gate) {
        this.boostConsumptionGate = gate != null
                ? gate : BoostConsumptionGate.ALLOW;
    }

    /**
     * Set the callback that routes knockback through MovementFSM.
     * Wired by UnitEntity after construction so that {@link #handleHit}
     * delegates to MovementFSM.hurtInit() / knockdownInit() instead of
     * directly writing MC's deltaMovement.
     *
     * @param handler callback receiving (knockbackDir, knockbackSpeed, isKnockdown)
     */
    public void setKnockbackHandler(KnockbackHandler handler) {
        this.knockbackHandler = handler != null ? handler : KnockbackHandler.NOOP;
    }

    /**
     * Apply one server-authored original hit without Minecraft's unrelated
     * LivingEntity hurt-cooldown subtraction. Source combo, burst, funnel, and
     * multi-projectile packets are independently damage-bearing; environmental
     * Minecraft damage still keeps the vanilla invulnerability window.
     */
    private boolean applySourceHealthDamage(float damage) {
        if (damage <= 0.0f) return true;
        owner.invulnerableTime = 0;
        return owner.hurt(owner.level().damageSources().generic(), damage);
    }

    /** Final8DC/488 packet guard byte0 bypasses 47C240 ->4A2440 shield
     * splitting. HP only: local reply state2 is consumed independently. */
    public HitResolution applyCinematicFinalHealthDamage(float damage){
        if(!owner.isAlive()||owner.isInvulnerable()
                ||(owner instanceof dev.capsulearena.entity.UnitEntity u && u.isSourcePhaseEvadeActive())
                ||!applySourceHealthDamage(damage))
            return HitResolution.rejected(false);
        return HitResolution.accepted(owner.isAlive(),false,damage);
    }

    public void setReloadRateResolver(ReloadRateResolver resolver) {
        this.reloadRateResolver = resolver != null ? resolver : ReloadRateResolver.IDENTITY;
    }

    public void setRuntimeBridge(RuntimeBridge bridge) {
        this.runtimeBridge = bridge != null ? bridge : RuntimeBridge.NOOP;
    }

    // -------------------------------------------------------------------------
    // Damage calculation
    // -------------------------------------------------------------------------

    /**
     * Compute final damage using per-combo GDT lookup and the stat/type portion
     * of the original damage packet formula.
     *
     * <p>the original's packet damage comes from per-combo values in the weapon data
     * table (GridData offsets 0xA59/0xA5D/0xA61), then
     * {@code CUnit::OnNetworkDamageReceived} applies type affinity and
     * {@code 1 + (attackerAttack - defenderDefense) * 0.01}.
     *
     * @param weaponSlot       the weapon slot providing per-combo damage values
     * @param attackerAttack   attack stat of the owning unit
     * @param defenderDefense  defense stat of the target unit
     * @param typeMultiplier   rock-paper-scissors type advantage multiplier
     * @param comboIndex       current combo hit index (0-2)
     * @return the final damage value after type and attack/defense scaling
     */
    public float computeDamage(WeaponSlot weaponSlot, int attackerAttack, int defenderDefense,
                               float typeMultiplier, int comboIndex) {
        float perComboDamage = weaponSlot.getDamageForCombo(comboIndex);
        return ArenaDamageFormula.compute(perComboDamage, attackerAttack, defenderDefense, typeMultiplier);
    }

    /**
     * Compatibility overload for callers without unit attack data.
     * Uses neutral attacker attack 100, matching the centered original stat scale.
     */
    public float computeDamage(WeaponSlot weaponSlot, int defenseStat,
                               float typeMultiplier, int comboIndex) {
        return computeDamage(weaponSlot, 100, defenseStat, typeMultiplier, comboIndex);
    }

    // -------------------------------------------------------------------------
    // Animation slot query
    // -------------------------------------------------------------------------

    /**
     * Returns the canonical animation state token for the current FSM state and
     * active weapon slot.  The token can be looked up in the active slot's
     * animation map via {@link WeaponSlot#getAnimationId}.
     *
     * <p>For melee states, the combo suffix is appended via
     * {@link ComboTracker#getAnimationSuffix()} to produce tokens like
     * {@code "stay1"} through {@code "stay5"}, as declared by the source
     * weapon action array.
     *
     * @return animation token string, or {@code "idle"} if no mapping applies
     */
    public String getActiveAnimationSlot() {
        return switch (currentState) {
            case MELEE_ATTACK             -> comboTracker.getAnimationSuffix();
            case LOCK_ON                  -> "lock_on";
            case MELEE_TRACKING           -> "dash02";   // source tracking-loop animation
            case MELEE_RECOVERY           -> "recovery";
            case RANGE_ATTACK             -> "range_fire";
            case RANGE_RECOVERY           -> "recovery";
            case SPECIAL_ATTACK           -> "special";
            case SPECIAL_RECOVERY         -> "recovery";
            case SNIPING                  -> "snipe_loop";
            case SNIPER_ATTACK            -> "snipe_fire";
            case SPECIAL_MELEE_ATTACK     -> "sp_melee";
            case SPECIAL_MELEE_COMBO      -> "sp_melee_combo";
            case SPECIAL_RANGED_ATTACK    -> "sp_ranged";
            case SPECIAL_RANGED_COMBO     -> "sp_ranged_combo";
            case SPECIAL_MAP_WEAPON_ATTACK-> "sp_map";
            case SPECIAL_MAP_WEAPON_COMBO -> "sp_map_combo";
            case SPECIAL_RUSH_ATTACK      -> "sp_rush";
            case SPECIAL_RUSH_COMBO       -> "sp_rush_combo";
            case GUARD_START              -> "guard_01";   // GuardStartInit loads "guard_01" (chunk_013.c:26930)
            case GUARDING                 -> "guard_01";   // GuardInit loads "guard_01" (chunk_013.c:27036)
            case GUARD_END                -> "guard_03";   // GuardEndInit loads "guard_03" (chunk_013.c:27126)
            case GUARD_REACT              -> "guard_react";
            case FUNNEL_DEPLOY            -> "funnel_out";
            case FUNNEL_READY             -> "funnel_ready";
            case FUNNEL_RECALL            -> "funnel_in";
            case WEAPON_CHANGE            -> "swap01";
            case HURT_FLINCH              -> "hurt";
            case KNOCKDOWN                -> "knockdown";
            case STUNNED                  -> "stunned";
            case SPECIAL_HURT             -> "hurt_special";
            case IDLE                     -> "idle";
        };
    }

    // -------------------------------------------------------------------------
    // Internal state management
    // -------------------------------------------------------------------------

    /**
     * Attempt a validated state transition.  Does nothing if
     * {@link AttackState#canTransitionTo} returns {@code false}.
     */
    private void enterState(AttackState nextState, int currentTick) {
        if (!currentState.canTransitionTo(nextState)) return;
        doEnterState(nextState, currentTick);
    }

    /**
     * Force a state transition regardless of the transition table.
     * Used only for hit reactions (HURT_FLINCH, KNOCKDOWN) which must
     * interrupt any ongoing action.
     */
    private void forceEnterState(AttackState nextState, int currentTick) {
        doEnterState(nextState, currentTick);
    }

    private void doEnterState(AttackState nextState, int currentTick) {
        doEnterState(nextState, currentTick, false, false);
    }

    private void doEnterState(AttackState nextState, int currentTick,
                              boolean retainMeleeRawPlayback, boolean inPlaceMeleeContinuation) {
        if(sourceControllerRetired)return;
        // Existing immediate MC reaction/guard/lifecycle transitions supersede
        // the bounded pending request. This is not an invented native schedule
        // for those still-unmigrated descriptor families.
        sourcePendingDescriptor=null;
        actionAdmittedTick=currentTick;
        sourceRangeTerminalPending=false;
        if(nextState==AttackState.IDLE)sourceJumpLoopAllowed=true;
        if(nextState==AttackState.RANGE_ATTACK)sourceRangeMovementOpen=false;
        var outgoingRawCursor=ownerAxisMotionCursor;
        if (!retainMeleeRawPlayback) ownerAxisMotionCursor = null;
        pendingMeleeComboCommandSlot = -1;
        rushActionSourceUpdate=-1;
        rangedPreparationSourceUpdate=-1;
        activeSourceActionOverride = null;
        activeSourceActionProfile = null;
        activeSourceAnimationFrames = 0;
        if (primaryMessageCursor != null) primaryMessageCursor.cancel();
        primaryMessageCursor = null;primaryMessageCount = 0;
        if (nextState != AttackState.SNIPER_ATTACK && nextState != AttackState.SNIPING)
            releaseScopeAfterPilotShot = false;
        selectionAnimationOverride = false;
        AttackState previousState = currentState;
        WeaponSlot previousSlot = weaponSlots[activeSlot];
        // BE38A0 releases the old state before the new Init: Ranged's release
        // 0x6B5D30 arms the cooldown of the slot that action fired.
        if (previousState == AttackState.RANGE_ATTACK) {
            armRangedReleaseCooldown(currentTick);
            // 0x6B5D30: after RangeExit armed the stage record's cooldown, the base record returns.
            restoreChargeBaseSlot();
        }
        if (nextState == AttackState.RANGE_ATTACK) rangedActionSlot = activeSlot;
        boolean entersTracking = nextState == AttackState.LOCK_ON || nextState == AttackState.MELEE_TRACKING;
        if (entersTracking && previousState != AttackState.LOCK_ON
                && previousState != AttackState.MELEE_TRACKING) {
            meleeTrackingEntryId++;
            runtimeBridge.onTrackingEntry(owner,weaponSlots[activeSlot],meleeTrackingEntryId,meleeTargetId);
            meleeTrackingEntrySerial = sourceStepSerial;
            meleeTrackingEntryBodyPending = nextState == AttackState.MELEE_TRACKING;
            meleeTrackingLoopUpdates = 0;
        }
        if(!entersTracking && (previousState==AttackState.LOCK_ON||previousState==AttackState.MELEE_TRACKING))
            runtimeBridge.onTrackingExit(owner,nextState);
        if (!entersTracking) meleeTrackingEntryBodyPending = false;
        if (nextState == AttackState.LOCK_ON) {
            // MeleeTrackingInit 0x697360 plays the start action (+0x19C) at rate 1.
            int frames = weaponSlots[activeSlot].getSourceAnimationFrames("lock_on");
            lockOnSourceUpdates = 0;
            if (frames > 0) {
                lockOnTerminalSourceUpdate = Math.max(1, ArenaTimebase.animationEventFrameToSourceUpdates(frames - 1, 1.0f));
            } else {
                int staticTicks = weaponSlots[activeSlot].getSourceAnimationTicks("lock_on");
                lockOnTerminalSourceUpdate = (weaponSlots[activeSlot].getSourceWeaponId() >= 0
                        && staticTicks <= 0
                        && weaponSlots[activeSlot].getAnimationId("lock_on") == null) ? 1 : 0;
            }
        }
        // BE38A0 old Release precedes new Init. PlayerMeleeUpdate advances
        // combo actions in-place, without another melee Release/Init pair.
        if (!inPlaceMeleeContinuation && previousState == AttackState.MELEE_ATTACK)
            sourceSwordLightSlots.control(false, 3);
        if(previousState==AttackState.SPECIAL_RUSH_COMBO)sourceBc8=0;
        if (isSpecialState(previousState) && !isSpecialState(nextState)) {
            runtimeBridge.endSpecialAttack(owner, previousSlot,
                    previousSlot.getSpecialAttackFamily(), previousState, activeSlot, currentTick);
        }
        runtimeBridge.onAttackStateTransition(owner,previousState,nextState);
        if(sourceControllerRetired)return;
        if(nextState!=AttackState.SPECIAL_MAP_WEAPON_ATTACK && nextState!=AttackState.SPECIAL_MAP_WEAPON_COMBO)activeMapTiming=null;

        currentState = nextState;
        if (!inPlaceMeleeContinuation && nextState == AttackState.MELEE_ATTACK)
            sourceSwordLightSlots.control(true, 3); // current MC source-quality policy
        if(nextState==AttackState.SPECIAL_RUSH_COMBO)sourceBc8=1;
        meleeContinuationSourceUpdatesRemaining = 0;
        meleeMessage2Latched = false;

        // Action duration and weapon reuse cooldown are distinct source clocks.
        // ANI duration owns the active action when available; GDT cooldown still
        // gates the next request through cooldownTimers.
        activeAnimationToken = getActiveAnimationSlot();
        // A map special never runs its script: 0x6B92A0 case 3 enters the map states
        // (0x6C7040 -> 0x6C73B0), and only the melee script states and the ranged strike
        // result (0x6C1610 -> 0x6C1160) reach the script runner 0x691850.
        boolean mapWeaponState = nextState == AttackState.SPECIAL_MAP_WEAPON_ATTACK
                || nextState == AttackState.SPECIAL_MAP_WEAPON_COMBO;
        activeScriptAnimationTokens = mapWeaponState ? List.of() : weaponSlots[activeSlot]
                .getSourceScriptAnimationTokens(activeAnimationToken);
        activeSourceSwordLightTimeline = SourceSwordLightTimeline.NONE;
        activeWeaponNodeProfile = null;
        sourceSwordLightPlayback.start(SourceSwordLightTimeline.NONE);
        activeScriptPostSequenceStarted = false;
        activeScriptPostSequenceTicksRemaining = 0;
        activeScriptPostSequenceElapsedTicks = 0;
        activeScriptPostSequenceHoldTicks = 0;
        activeCinematicTimeline=null;
        specialMeleePreparationHandleMissing=false;
        sourceCinematicUpdate=-1;
        cinematicPrepareRemainingTicks=0;
        cinematicTerminalMessages=null;
        if (!activeScriptAnimationTokens.isEmpty()) {
            activeScriptPostSequenceHoldTicks = weaponSlots[activeSlot]
                    .getSourceScriptPostSequenceHoldTicks20();
            activeWeaponNodeProfile = runtimeBridge.weaponNodeProfile(owner, activeSlot,
                    weaponSlots[activeSlot].getSourceWeaponId());
            if (activeWeaponNodeProfile != null) {
                if (activeWeaponNodeProfile.postSequenceHoldTicks20() != activeScriptPostSequenceHoldTicks
                        || activeWeaponNodeProfile.actionSequence().size() != activeScriptAnimationTokens.size()
                        || activeWeaponNodeProfile.events().stream().anyMatch(
                        e -> e.actionIndex() >= activeScriptAnimationTokens.size()))
                    throw new IllegalStateException("weapon-node script/action clock mismatch");
                runtimeBridge.beginWeaponNodeScript(owner, activeWeaponNodeProfile);
            }
            SourceSwordLightTimeline declaredTimeline = weaponSlots[activeSlot]
                    .getSourceSwordLightTimeline();
            if (declaredTimeline.isDeclared()) {
                if (declaredTimeline.postSequenceHoldTicks20()
                        != activeScriptPostSequenceHoldTicks) {
                    throw new IllegalStateException(
                            "source sword-light and script post-sequence clocks disagree");
                }
                for (SourceSwordLightTimeline.Event event
                        : declaredTimeline.events()) {
                    if (event.actionIndex() >= activeScriptAnimationTokens.size()) {
                        throw new IllegalStateException(
                                "source sword-light action index exceeds sequence");
                    }
                }
                activeSourceSwordLightTimeline = declaredTimeline;
                sourceSwordLightPlayback.start(declaredTimeline);
            }
            attackTimer = 0;
            for (int i = 0; i < activeScriptAnimationTokens.size(); i++) {
                if (activeWeaponNodeProfile == null || activeWeaponNodeProfile.waitsAfterAction(i))
                    attackTimer += resolveAnimationDuration(nextState, activeScriptAnimationTokens.get(i));
            }
            attackTimer += activeScriptPostSequenceHoldTicks;
            activeCinematicTimeline=weaponSlots[activeSlot].getSourceCinematicTimeline(0);
            if(activeCinematicTimeline==null&&activeWeaponNodeProfile!=null
                    &&activeWeaponNodeProfile.events().stream().anyMatch(e->e.timing().equals("cinematic-call")))
                throw new IllegalStateException("literal conditional weapon selections require their attributed cinematic VM clock");
            if(activeCinematicTimeline==null&&nextState==AttackState.SPECIAL_MELEE_ATTACK
                    &&weaponSlots[activeSlot].isSourceSpecialMeleePreparationMissing())
                holdWithoutPreparationHandle(nextState);
            else if(activeCinematicTimeline==null)enterScriptActionBurst(0);
            else {
                // 6C0A50/6C0FB0 load weapon+265 (current GDT+265, normalized+261, action index0).
                // Its handle survives Combo Init until Lua's first ChangeAnim.
                activeAnimationToken=getActiveAnimationSlot()+"_combo";
                if(weaponSlots[activeSlot].getAnimationId(activeAnimationToken)==null)
                    throw new IllegalStateException("missing literal cinematic preparation action");
                configureActiveAnimationTiming(nextState,activeAnimationToken);
                cinematicPrepareRemainingTicks=activeAnimationDurationTicks;
                activeScriptAnimationIndex=-1;
                activeScriptAnimationTicksRemaining=0;
            }
        } else {
            activeScriptAnimationTokens = List.of();
            activeScriptAnimationIndex = -1;
            activeScriptAnimationTicksRemaining = 0;
            configureActiveAnimationTiming(nextState, activeAnimationToken);
            attackTimer = isWeaponAnimationTimedState(nextState)
                    ? activeAnimationDurationTicks
                    : AttackTimingProfile.timerFor(
                            nextState, weaponSlots, activeSlot, activeAnimationToken);
        }
        activeAnimationId = sourceRangeWithoutHandle()||sourceSpecialMeleeWithoutHandle()?null
                :activeSourceActionOverride != null
                ? activeSourceActionOverride.animation()
                : weaponSlots[activeSlot].getAnimationId(activeAnimationToken);
        retainingMeleeRawPlayback = retainMeleeRawPlayback;
        if(sourceRangeWithoutHandle()||sourceSpecialMeleeWithoutHandle()){
            ownerAxisMotionCursor=outgoingRawCursor;
            meleeRawHandleArmed=false;
        }else if (retainMeleeRawPlayback) {
            if (nextState != AttackState.MELEE_ATTACK
                    || !sameRawAction(playbackSourceActionProfile,activeSourceActionProfile)) {
                throw new IllegalStateException(
                        "control1 raw playback retention lost its model/action/raw identity");
            }
            if (ownerAxisMotionCursor == null)
                throw new IllegalStateException("retained raw playback lost its live cursor");
            ownerAxisMotionCursor.writeExternalRate(activePlaybackRate);
            playbackRate = activePlaybackRate;
            meleeRawHandleArmed = true;
        } else {
            if(outgoingRawCursor!=null)outgoingRawCursor.cancel();
            bindRawPlaybackToActive();
            if (ordinarySourceClockState(nextState) && activeSourceActionTiming != null
                    || mapWeaponModelClock(nextState)) {
                if(ownerAxisMotionCursor==null){
                    ownerAxisMotionCursor = runtimeBridge.createOwnerAxisMotionClock(owner,activeSourceActionOverride,
                            playbackSourceActionProfile,playbackSourceAnimationFrames,playbackRate);
                    runtimeBridge.beginOwnerAxisMotion(owner);
                }
                meleeRawHandleArmed = nextState == AttackState.MELEE_ATTACK;
            } else {
                meleeRawHandleArmed = false;
            }
        }
        if((nextState==AttackState.SPECIAL_RUSH_ATTACK||nextState==AttackState.SPECIAL_RUSH_COMBO)
                &&activeSourceActionTiming!=null)rushActionSourceUpdate=0;
        if(nextState==AttackState.SNIPING)sniperPrepareTicks=activeAnimationDurationTicks;
        runtimeBridge.onAttackActionEntered(owner,previousState,nextState,activeSlot,
                activeAnimationToken,activePlaybackRate);

        // Breaking the melee chain: any non-melee state resets the combo tracker.
        // This ensures that entering guard, range, special, or a hit reaction
        // always starts fresh when returning to melee later.
        if (nextState != AttackState.MELEE_ATTACK
                && nextState != AttackState.MELEE_TRACKING
                && nextState != AttackState.LOCK_ON) {
            comboTracker.reset();
        }

        // Start guard system on guard entry (guard is NOT active during raise animation)
        if (nextState == AttackState.GUARD_START) {
            guardSystem.startGuard(currentTick);
        }
        // Activate guard when raise animation completes (GUARD_START -> GUARDING)
        if (nextState == AttackState.GUARDING) {
            guardSystem.activateGuard();
        }
        if (nextState == AttackState.GUARD_END) {
            guardSystem.endGuard();
        }
        if (nextState == AttackState.IDLE
                || nextState.getCategory() != AttackState.Category.MELEE) {
            meleeTargetId = -1;
        }
        if (!isSpecialState(previousState) && isSpecialState(nextState)) {
            WeaponSlot slot = weaponSlots[activeSlot];
            runtimeBridge.beginSpecialAttack(owner, slot, slot.getSpecialAttackFamily(),
                    nextState, activeSlot, currentTick);
        }
        if(nextState==AttackState.SPECIAL_MAP_WEAPON_COMBO && activeMapTiming!=null) {
            mapLastEventTick=-1;mapAttackPointCount=0;
            runtimeBridge.beginMapWeaponCombo(owner,weaponSlots[activeSlot]);
            tickMapWeaponMessages(currentTick,0);
        }
        // 0x6B5CE0: after RangeInit ran with the base record, a charging slot's reached
        // stage swaps in its own weapon record (0x6B5B70); the slot keeps its ammo and reload.
        if (nextState == AttackState.RANGE_ATTACK && currentState == AttackState.RANGE_ATTACK
                && chargeBaseIndex < 0) {
            var stage = runtimeBridge.chargeStageSlot(owner, activeSlot);
            if (stage != null) {
                stage.adoptSlotState(weaponSlots[activeSlot]);
                chargeBaseSlot = weaponSlots[activeSlot];
                chargeBaseIndex = activeSlot;
                weaponSlots[activeSlot] = stage;
            }
        }
    }

    private WeaponSlot chargeBaseSlot;
    private int chargeBaseIndex = -1;

    /** The slot's base record returns with the stage's ammo and reload state. */
    private void restoreChargeBaseSlot() {
        if (chargeBaseIndex < 0) return;
        chargeBaseSlot.adoptSlotState(weaponSlots[chargeBaseIndex]);
        weaponSlots[chargeBaseIndex] = chargeBaseSlot;
        chargeBaseSlot = null;
        chargeBaseIndex = -1;
    }

    /** The weapon record a charging slot fires right now (the stage's while swapped). */
    public boolean firesChargeStageWeapon() { return chargeBaseIndex >= 0; }

    /**
     * 6C0A50 plays the runtime weapon's stay action (+0x265) and keeps the handle at +0x224. A name
     * the model lacks gets handle 0, and the update 6C6B20 only reads model messages carrying that
     * handle: no action end, no contact, so neither PT_REQ_SPECIAL_STRIKE (0x6CD) nor the exit
     * 6C0C30, and no client timer. The state holds, the model keeps its current action, and no
     * strike lands until something outside the state ends the Attack FSM. The server's record
     * goes back to normal after its 10 s watchdog (0x486EE0, 0x942), which only syncs the unit's
     * hurt status (0x6D84B0) and does not touch the Attack FSM.
     */
    private void holdWithoutPreparationHandle(AttackState state) {
        specialMeleePreparationHandleMissing = true;
        activeAnimationToken = getActiveAnimationSlot() + "_combo";
        activeScriptAnimationIndex = -1;
        activeScriptAnimationTicksRemaining = 0;
        configureActiveAnimationTiming(state, activeAnimationToken);
        attackTimer = 1;
    }

    /** 699560 replaces +224 immediately; an overwritten call cannot add ANI waiting time. */
    private void enterScriptActionBurst(int firstIndex) {
        for (int i = firstIndex; i < activeScriptAnimationTokens.size(); i++) {
            activeScriptAnimationIndex = i;
            activeAnimationToken = activeScriptAnimationTokens.get(i);
            activeAnimationId = weaponSlots[activeSlot].getAnimationId(activeAnimationToken);
            configureActiveAnimationTiming(currentState, activeAnimationToken);
            applySourceSwordLightActionEntry(i);
            if (activeWeaponNodeProfile == null || activeWeaponNodeProfile.waitsAfterAction(i)) {
                activeScriptAnimationTicksRemaining = Math.max(1, activeAnimationDurationTicks);
                return;
            }
        }
        throw new IllegalStateException("source action burst lacks a final elapsed action");
    }

    private void applySourceSwordLightActionEntry(int actionIndex) {
        sourceSwordLightPlayback.enterAction(actionIndex, play -> sourceSwordLightSlots.control(play, 3));
        applyWeaponNodeScriptEvents("action-entry", actionIndex, 0);
    }

    private void tickSourceCinematicClock(){
        if(sourceCinematicUpdate<0){
            if(!runtimeBridge.sourceCinematicReady(owner)){
                if(cinematicPrepareRemainingTicks>0)cinematicPrepareRemainingTicks--;
                // 6BFC60 waits for BA0's missile message28, not an ANI/script
                // timeout. Keep the unrelated melee acquire horizon unchanged.
                if(attackTimer>0 && !runtimeBridge.sourceRangedSpecialFeedbackPending(owner))attackTimer--;
                return;
            }
            activeCinematicTimeline=weaponSlots[activeSlot].getSourceCinematicTimeline(cinematicPrepareRemainingTicks);
            cinematicTerminalMessages=runtimeBridge.sourceCinematicTerminalMessages(owner,weaponSlots[activeSlot],activeCinematicTimeline);
            sourceCinematicUpdate=0;
            applyCinematicActions(-1,0);
            dispatchCinematicTerminalMessages(-1,0);
        }else{
            int previous=sourceCinematicUpdate;
            sourceCinematicUpdate=Math.min(activeCinematicTimeline.terminalUpdate(),previous+3);
            applyCinematicActions(previous,sourceCinematicUpdate);
            dispatchCinematicTerminalMessages(previous,sourceCinematicUpdate);
        }
        int end=activeCinematicTimeline.finalAnimationEndUpdate();
        if(sourceCinematicUpdate>=end){
            int previousElapsed=activeScriptPostSequenceStarted?activeScriptPostSequenceElapsedTicks:-1;
            activeScriptPostSequenceStarted=true;
            int elapsed=(sourceCinematicUpdate-end)/3;
            for(int tick=previousElapsed+1;tick<=elapsed;tick++){
                applySourceSwordLightPostSequence(tick);
            }
            activeScriptPostSequenceElapsedTicks=elapsed;
            activeScriptPostSequenceTicksRemaining=activeCinematicTimeline.tailRemainingTicks20(sourceCinematicUpdate);
        }
        attackTimer=(activeCinematicTimeline.terminalUpdate()-sourceCinematicUpdate+2)/3;
        runtimeBridge.sourceCinematicClock(owner,sourceCinematicUpdate,
                activeCinematicTimeline.initialRemainingTicks20());
    }

    private void dispatchCinematicTerminalMessages(int after,int through){
        if(cinematicTerminalMessages==null||!cinematicTerminalMessages.supported())return;
        for(var message:cinematicTerminalMessages.events())
            if(message.sourceUpdate()>after&&message.sourceUpdate()<=through)
                runtimeBridge.sourceCinematicTerminalMessage(owner,weaponSlots[activeSlot],message);
    }
    public SourceCinematicTerminalMessage.Resolution getCinematicTerminalMessages(){return cinematicTerminalMessages;}

    private void applyCinematicActions(int after,int through){
        record Entry(int update,int pc,SourceCinematicTimeline.ActionStart action,int event){}
        var entries=new java.util.ArrayList<Entry>();
        for(var a:activeCinematicTimeline.actions())if(a.sourceUpdate()>after&&a.sourceUpdate()<=through)
            entries.add(new Entry(a.sourceUpdate(),a.callPc(),a,-1));
        if(activeWeaponNodeProfile!=null)for(var call:activeCinematicTimeline.nodeCalls()) {
            if(call.sourceUpdate()<=after||call.sourceUpdate()>through)continue;
            for(int i=0;i<activeWeaponNodeProfile.events().size();i++) {
                var e=activeWeaponNodeProfile.events().get(i);
                if(e.timing().equals("cinematic-call")&&e.callPc()==call.callPc())
                    entries.add(new Entry(call.sourceUpdate(),call.callPc(),null,i));
            }
        }
        entries.sort(java.util.Comparator.comparingInt(Entry::update).thenComparingInt(Entry::pc));
        for(var entry:entries){
            if(entry.action()==null){runtimeBridge.weaponNodeScriptEvent(owner,entry.event(),activeSlot);continue;}
            var action=entry.action();activeScriptAnimationIndex=action.index();
            activeAnimationToken=activeScriptAnimationTokens.get(action.index());
            activeAnimationId=weaponSlots[activeSlot].getAnimationId(activeAnimationToken);
            configureActiveAnimationTiming(currentState,activeAnimationToken);
            applySourceSwordLightActionEntry(action.index());
        }
        if(activeScriptAnimationIndex>=0){
            var last=activeCinematicTimeline.actions().stream()
                    .filter(a->a.index()==activeScriptAnimationIndex).findFirst().orElseThrow();
            int remaining=last.sourceUpdate()+activeAnimationDurationTicks*3-through;
            activeScriptAnimationTicksRemaining=Math.max(0,(remaining+2)/3);
        }
    }

    public SourceCinematicTimeline getActiveCinematicTimeline(){return activeCinematicTimeline;}
    public int getSourceCinematicUpdate(){return sourceCinematicUpdate;}

    private void applySourceSwordLightPostSequence(int elapsedTicks) {
        sourceSwordLightPlayback.advancePostSequence(elapsedTicks, play -> sourceSwordLightSlots.control(play, 3));
        applyWeaponNodeScriptEvents("post-sequence", activeScriptAnimationIndex, elapsedTicks);
    }

    private void applyWeaponNodeScriptEvents(String timing, int index, int elapsed) {
        if (activeWeaponNodeProfile == null) return;
        for (int i = 0; i < activeWeaponNodeProfile.events().size(); i++) {
            var event = activeWeaponNodeProfile.events().get(i);
            if (event.timing().equals(timing) && event.actionIndex() == index
                    && event.delayTicks20() == elapsed)
                runtimeBridge.weaponNodeScriptEvent(owner, i, activeSlot);
        }
    }

    private void tickMapWeaponMessages(int currentTick,int elapsed) {
        for(int tick=mapLastEventTick+1;tick<=elapsed;tick++) {
            int points=activeMapTiming.pulsesAtTick(tick);
            boolean stopped=activeMapTiming.stopsAtTick(tick);
            if(points>0 || stopped) {
                boolean first=points>0 && mapAttackPointCount==0;
                mapAttackPointCount+=points;
                runtimeBridge.mapWeaponMessage(owner,weaponSlots[activeSlot],first,mapAttackPointCount,stopped,currentTick);
            }
        }
        mapLastEventTick=elapsed;
    }

    /**
     * Called in phase 7 when {@link #attackTimer} reaches 0 to advance timed
     * states to their natural successor.
     */
    private void advanceExpiredState(int currentTick) {
        switch (currentState) {
            case LOCK_ON                  -> {
                // Only a start action without a known frame count keeps the tick timer.
                if (lockOnTerminalSourceUpdate == 0) enterState(AttackState.MELEE_TRACKING, currentTick);
            }
            // MeleeTrackingUpdate 0x00697600 is not an unconditional fixed
            // timer. The runtime bridge releases it on source scene collision
            // or accumulated RangeSize travel.
            case MELEE_TRACKING           -> { }
            case MELEE_ATTACK             -> doEnterState(AttackState.IDLE, currentTick);
            case MELEE_RECOVERY           -> enterState(AttackState.IDLE, currentTick);
            case RANGE_ATTACK             -> doEnterState(AttackState.IDLE, currentTick);
            case RANGE_RECOVERY           -> enterState(AttackState.IDLE, currentTick);
            case SPECIAL_ATTACK           -> doEnterState(AttackState.IDLE, currentTick);
            case SPECIAL_RECOVERY         -> enterState(AttackState.IDLE, currentTick);
            case SNIPER_ATTACK            -> enterState(releaseScopeAfterPilotShot
                    ? AttackState.IDLE : AttackState.SNIPING, currentTick);
            case SPECIAL_MAP_WEAPON_ATTACK -> {
                if(activeMapTiming!=null)enterState(AttackState.SPECIAL_MAP_WEAPON_COMBO,currentTick);
                else doEnterState(AttackState.IDLE,currentTick);
            }
            case SPECIAL_RUSH_ATTACK -> {
                WeaponSlot slot = activeSlot >= 0 && activeSlot < weaponSlots.length
                        ? weaponSlots[activeSlot] : null;
                if (slot != null && slot.hasAttributedSourceRushMotion()) {
                    enterState(AttackState.SPECIAL_RUSH_COMBO, currentTick);
                } else {
                    doEnterState(AttackState.IDLE, currentTick);
                }
            }
            case SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO,
                 SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO,
                 SPECIAL_MAP_WEAPON_COMBO,
                 SPECIAL_RUSH_COMBO ->
                    doEnterState(AttackState.IDLE, currentTick);
            case GUARD_START              -> enterState(AttackState.GUARDING, currentTick);
            case GUARD_END                -> enterState(AttackState.IDLE, currentTick);
            case GUARD_REACT              -> enterState(AttackState.GUARDING, currentTick);
            // 6B1C30: shooting-out presentation ends at animation end, not
            // when independently running CFunnel actors finish their missions.
            case FUNNEL_DEPLOY            -> enterState(AttackState.IDLE, currentTick);
            case FUNNEL_RECALL            -> enterState(AttackState.IDLE, currentTick);
            case WEAPON_CHANGE            -> {
                enterState(AttackState.IDLE, currentTick);
                runtimeBridge.completeWeaponSelection(owner, currentTick);
            }
            case HURT_FLINCH, KNOCKDOWN -> {
                if (!runtimeBridge.movementReactionLocked(owner)) enterState(AttackState.IDLE, currentTick);
            }
            case STUNNED                  -> enterState(AttackState.IDLE, currentTick);
            case SPECIAL_HURT             -> {
                if (!externalSpecialHurtLatched) enterState(AttackState.IDLE, currentTick);
            }
            default -> { /* no automatic advancement (IDLE, GUARDING, SNIPING, FUNNEL_READY) */ }
        }
    }

    /** The admission's refusal sound for a command that passed the head (SourceAttackRefusal):
     * decided before the port's own gates, which do not change. Only Idle's update issues a
     * local command, at the press edge or, for a hit-type-2 weapon, on every held update. */
    private void noteAttackRefusal(int slotIndex, boolean command) {
        WeaponSlot slot = slotIndex >= 0 && slotIndex < weaponSlots.length ? weaponSlots[slotIndex] : null;
        if (slot == null || !slot.isEnabled()
                || !SourceAttackRefusal.localCommand(currentState, command, slot.getHitType().getSourceRaw())) return;
        var source = slot.getSourceProfile();
        boolean magazine = slot.getAmmoMax() != 0;
        int ammo = magazine ? slot.getAmmoCurrent() : 1;
        boolean cooling = cooldownTimers[slotIndex] > 0;
        boolean itemSlot = false;
        var kind = SourceAttackRefusal.decide(source.attackStyleRaw(), source.rangeTypeRaw(),
                magazine, ammo, cooling, itemSlot);
        if (kind == SourceAttackRefusal.Kind.NONE) return;
        lastAttackRefusal = kind;
        attackRefusalSequence++;
        boolean empty = kind == SourceAttackRefusal.Kind.EMPTY;
        runtimeBridge.attackRefused(owner, empty, SourceAttackRefusal.freshSample(slot.getHitType().getSourceRaw()));
    }

    /** Keep one transport press for the new ordinary weapon through the
     * existing selection window. Same-slot combo edges keep source timing. */
    private boolean awaitingPilotRangedSelection() {
        int slot = pendingAttackSlot;
        if (!pendingAttackRequiresSelection || slot != pendingAttackCommandSlot
                || slot != pendingWeaponSelection || slot >= 3
                || attackMatchesSelection(slot) || runtimeBridge.knockdownBlocksAttack(owner)
                || currentState != AttackState.MELEE_ATTACK && currentState != AttackState.RANGE_ATTACK) return false;
        var destination = weaponSlots[slot];
        return SourceWeaponSelection.admitsDestination(destination)
                && destination.getDeliveryKind() != WeaponDeliveryKind.MELEE
                && destination.getDeliveryKind() != WeaponDeliveryKind.FUNNEL;
    }

    private boolean heldKeyIssuesCommand(int slotIndex) {
        WeaponSlot slot = weaponSlots[slotIndex];
        boolean pressEdge = false;
        return slot != null && SourceAttackRefusal.localCommand(AttackState.IDLE, pressEdge, slot.getHitType().getSourceRaw());
    }

    /** Ranged's update 0x6B6F00: the press edge plays the cooling sound with a fresh sample, no admission. */
    private void noteRangedPress() {
        lastAttackRefusal = SourceAttackRefusal.Kind.COOLING;
        attackRefusalSequence++;
        boolean empty = false;
        boolean freshSample = true;
        runtimeBridge.attackRefused(owner, empty, freshSample);
    }

    /** The slot whose Ranged action is running, for its release (0x68E680 reads the current slot). */
    private int rangedActionSlot = -1;

    /** 0x6B5D30 -> 0x68E680: the slot's cooldown becomes the weapon's {@code +0x82}, less the
     * unit's reduction for its range type. A weapon without a source value arms its content cooldown. */
    private void armRangedReleaseCooldown(int currentTick) {
        int slotIndex = rangedActionSlot;
        rangedActionSlot = -1;
        if (slotIndex < 0 || slotIndex >= weaponSlots.length || weaponSlots[slotIndex] == null) return;
        WeaponSlot slot = weaponSlots[slotIndex];
        var source = slot.getSourceProfile();
        int armedUpdates;
        if (source.cooldownRaw() > 0) {
            short type2Reduction = runtimeBridge.rangedCooldownReduction(owner, 2);
            short type3Reduction = runtimeBridge.rangedCooldownReduction(owner, 3);
            armedUpdates = Math.max(0, SourceRangedCooldown.armed(source.cooldownRaw(), source.rangeTypeRaw(),
                    type2Reduction, type3Reduction));
        } else {
            armedUpdates = SourceRangedCooldown.contentCooldownUpdates(slot.cooldownTicks);
        }
        cooldownTimers[slotIndex] = armedUpdates;
        cooldownArmedSerial[slotIndex] = sourceStepSerial;
    }

    /** 0x6B6570 once per source update ({@code update} 0..2 of its Minecraft tick): each
     * slot's cooldown (source updates) counts down by one, and once more for standard slot
     * 0/1/2 while unit feature 9/10/11 holds; slots 0..2 of both banks reload (in tag mode
     * the standard bank with the carry) and the item slot recharges. Slots 0..2, the
     * inactive banks and the item hold while Move is in Transform (0x6B6579) or when the
     * update's state does not call the routine ({@link SourceSlotUpdate}). Key 4 is the
     * fatal bank entry, not the combat item's +0x88C. */
    private void advanceSlotUpdate(AttackState updatedState, int update) {
        boolean held = runtimeBridge.reloadRoutineSkipped(owner) || !SourceSlotUpdate.runs(updatedState);
        for (int i = 0; i < WEAPON_SLOT_COUNT; i++) {
            if (i < 3 && held) continue;
            if (cooldownTimers[i] <= 0 || cooldownArmedSerial[i] == sourceStepSerial) continue;
            cooldownTimers[i]--;
            int doubleFeature = SourceRangedCooldown.doubleCountdownFeature(i, weaponBank.alternate());
            if (cooldownTimers[i] > 0 && doubleFeature != 0 && runtimeBridge.unitFeatureActive(owner, doubleFeature))
                cooldownTimers[i]--;
        }
        if (held) return;
        var tagCarry = weaponBank.alternate() ? null : runtimeBridge.sourceTagCarry(owner);
        float[] tagCarryIncrements = tagCarry == null ? null : new float[3];
        boolean tagCarryReloads = false;
        boolean charging = runtimeBridge.isSourceCharging(owner);
        int selectedSlot = runtimeBridge.selectedWeaponSlot(owner, activeSlot);
        for (int i = 0; i < 3; i++) {
            boolean scoped = updatedState == AttackState.SNIPING && activeSlot == i;
            if (charging && i == selectedSlot) continue;
            if (runtimeBridge.reloadInhibited(owner)) weaponSlots[i].clearFromSourceReloadInhibition();
            else if (tagCarry != null) { tagCarryIncrements[i] = reloadRateResolver.resolve(i, scoped); tagCarryReloads = true; }
            else weaponSlots[i].advanceSourceReloadUpdate(update, reloadRateResolver.resolve(i, scoped),
                    weaponSlots[i].reloadThreshold());
        }
        // Inhibition is one status for all three slots: either all reload or none.
        if (tagCarryReloads) weaponBank.advanceStandardReloadWithTagCarry(update, tagCarryIncrements, tagCarry);
        runtimeBridge.advanceInactiveWeaponBanks(owner, update);
        runtimeBridge.advanceSourceItemClock(owner);
    }

    private SourceAttackRefusal.Kind lastAttackRefusal = SourceAttackRefusal.Kind.NONE;
    private int attackRefusalSequence;
    public SourceAttackRefusal.Kind getLastAttackRefusal() { return lastAttackRefusal; }
    public int getAttackRefusalSequence() { return attackRefusalSequence; }

    /**
     * Core attack request processor -- called from phase 7 with a validated slot
     * index.  Checks are applied in the same order as the original's AttackBranch
     * (0x006B11F0): interruptibility, cooldown, ammo, transition table, then commit.
     *
     * @param slotIndex   weapon slot (0=melee, 1=range, 2=special)
     * @param currentTick current server tick for state-entry timestamping
     */
    private void processAttackRequest(int slotIndex, int currentTick) {
        WeaponSlot slot = weaponSlots[slotIndex];
        if (tryRapidHeldRetrigger(slotIndex, slot,currentTick)) {
            return;
        }
        // Gate 1: Interruptibility -- non-interruptible states (active attacks,
        // guard-start animation) reject all new inputs. IDLE.isInterruptible() == true,
        // so IDLE always passes this gate.
        if(currentState==AttackState.SNIPING && sniperPrepareTicks>0)return;
        boolean scopedSniperShot = currentState == AttackState.SNIPING && activeSlot == slotIndex;
        // The flinch shadows Move Hurt, during which the original's Attack stays
        // Idle: the head (0x6B8DE0) lets a special (+0x69 2) through to
        // SpecialAttackBranch (0x6B92A0), which replaces the Hurt with Move Stop.
        boolean specialDuringHurt = currentState == AttackState.HURT_FLINCH && slot != null
                && slot.getSourceProfile() != null && slot.getSourceProfile().attackStyleRaw() == 2;
        if (!currentState.isInterruptible() && !scopedSniperShot && !specialDuringHurt) return;

        // A zero source weapon reference is an empty form slot, not an infinite
        // melee weapon. Empty transformed-form slots are therefore fail-closed.
        if (!slot.isEnabled()) return;

        // Gate 2: Per-slot cooldown (armed at Ranged's release, 0x68E680)
        if (cooldownTimers[slotIndex] > 0) return;

        // Gate 3: Ammo availability (melee has infinite ammo via ammoMax==0)
        if (!slot.hasAmmo()) return;

        AttackState targetState = scopedSniperShot
                ? AttackState.SNIPER_ATTACK : targetStateForDelivery(slot);
        int resolvedMeleeTarget = -1;
        boolean specialMelee = targetState == AttackState.SPECIAL_MELEE_ATTACK;
        if (targetState == AttackState.LOCK_ON || specialMelee) {
            resolvedMeleeTarget = specialMelee
                    ? runtimeBridge.resolveSpecialMeleeTrackingTarget(owner, slot)
                    : runtimeBridge.resolveMeleeTrackingTarget(owner, slot, meleeTargetId);
            // Both melee branches use the same tracking entry when a target is
            // selected and the weapon enables tracking. Otherwise play the strike.
            boolean targetAdmitted = resolvedMeleeTarget >= 0
                    && (specialMelee || runtimeBridge.allowsOrdinaryMeleeTracking(owner, resolvedMeleeTarget));
            if (SourceMeleeTrackingRuntime.usesTracking(slot.getSourceProfile()) && targetAdmitted) {
                targetState = runtimeBridge.meleeTrackingStartsInLoop(owner)
                        ? AttackState.MELEE_TRACKING : AttackState.LOCK_ON;
            } else if (!specialMelee) {
                targetState = AttackState.MELEE_ATTACK;
                if (!targetAdmitted) resolvedMeleeTarget = -1;
            }
        }

        // The special can interrupt a Move flinch that shadows Attack Idle.
        AttackState admission = specialMelee && specialDuringHurt
                ? AttackState.SPECIAL_MELEE_ATTACK : targetState;
        if (!currentState.canTransitionTo(admission)) return;
        // 6A9380 sends no create request when its target query fails. Reject
        // before ammo/boost/cooldown/state commits; ordinary weapons are unaffected.
        if (targetState == AttackState.FUNNEL_DEPLOY) {
            if (!runtimeBridge.prepareFunnelRequest(owner, slot)
                    || !runtimeBridge.commitFunnelRequest(owner, slot, slotIndex, currentTick)) return;
            // NTF_CREATE_FUNNEL / 6A90C0 creates one independent actor and
            // decrements one round. It does not enter a blocking owner animation.
            // 0x6A9380 neither reads nor arms the slot cooldown (only Ranged's
            // release does, 0x68E680).
            slot.consumeAmmo();
            runtimeBridge.onFunnelAmmoCommitted(owner, slot);
            return;
        }

        // Current BattleServer ReqSpecialAttack (0x004C3820) performs all
        // state/alive/weapon checks before requiring full 30000 player SP and
        // applying its -10000 accepted cost. Consume only after every local
        // commit gate above has passed, but before ammo/cooldown/state mutation.
        if (targetState == AttackState.SPECIAL_RANGED_ATTACK
                && !runtimeBridge.canAdmitRangedSpecialPreparation(owner, slot, slotIndex)) return;
        if (slot.getSpecialAttackFamily() != SpecialAttackFamily.NONE
                && !specialPointGate.tryConsume()) return;
        if(sourceControllerRetired)return;

        // 6BA6D0 -> 6B8DE0 -> 6925E0/692730 -> BE3920(+34).
        // Only this authenticated ordinary Idle branch is migrated here.
        // Unresolved fixture/other-family admission retains its explicit
        // compatibility path, not a guessed universal pending schedule.
        var source=slot.getSourceProfile();
        if(runtimeBridge.sourceStepScheduling()&&currentState==AttackState.IDLE
                &&targetState==AttackState.RANGE_ATTACK&&source.attackStyleRaw()==1
                &&(source.rangeTypeRaw()==2||source.rangeTypeRaw()==3||source.rangeTypeRaw()==5)
                &&slot.getSpecialAttackFamily()==SpecialAttackFamily.NONE){
            sourcePendingDescriptor=SourcePendingDescriptor.ORDINARY_RANGE_34;
            return;
        }

        commitAcceptedAttackRequest(slotIndex,targetState,resolvedMeleeTarget,currentTick);
    }

    private void consumePendingOrdinaryRangeDescriptor(int currentTick){
        if(sourcePendingDescriptor==null)return;
        if (runtimeBridge.knockdownBlocksAttack(owner)) {
            sourcePendingDescriptor = null;
            return;
        }
        if(currentState!=AttackState.IDLE)
            throw new IllegalStateException("ordinary pending Range lost its Idle descriptor owner");
        // Idle release thunk 4099D0 -> local Attack vtable+1C -> C0E3B0
        // is literal ret 4. No callback writes pending on this bounded path.
        // Select/re-read pending AFTER that release, then clear before entry;
        // entry/update-created requests are never consumed by a second loop.
        var selectedDescriptor=sourcePendingDescriptor;
        sourcePendingDescriptor=null;
        if(selectedDescriptor!=SourcePendingDescriptor.ORDINARY_RANGE_34)
            throw new IllegalStateException("unsupported source Attack descriptor");
        // 694640 reads current +248. Capturing admission's slot would produce
        // the wrong weapon if selection changed between source boundaries.
        int selectedSlot=runtimeBridge.selectedWeaponSlot(owner,activeSlot);
        if(selectedSlot<0||selectedSlot>=weaponSlots.length||weaponSlots[selectedSlot]==null)
            throw new IllegalStateException("pending Range has no current selected weapon");
        var selected=weaponSlots[selectedSlot];
        // The MC input/AI bridge may change selection while +34 is pending.
        // Reading current +248 is still required, but the earlier ordinary
        // request authorizes neither an empty/cooling weapon nor a special
        // without its own admission/SP gate. Reject before Init or legacy
        // request-time ammo consumption; never replay the old selected weapon.
        // This is the MC bridge's admission boundary, not a newly claimed
        // original-client callback/packet schedule.
        if(!selected.isEnabled()||!selected.hasAmmo()||cooldownTimers[selectedSlot]>0
                ||selected.getSpecialAttackFamily()!=SpecialAttackFamily.NONE
                ||targetStateForDelivery(selected)!=AttackState.RANGE_ATTACK)return;
        commitAcceptedAttackRequest(selectedSlot,AttackState.RANGE_ATTACK,-1,currentTick);
    }

    private void commitAcceptedAttackRequest(int slotIndex,AttackState targetState,int resolvedMeleeTarget,int currentTick){
        WeaponSlot slot=weaponSlots[slotIndex];
        if(targetState==AttackState.RANGE_ATTACK
                &&!runtimeBridge.canAdmitOrdinaryRangeClock(owner,slot,slotIndex))return;

        // A newly admitted melee command always starts at source stay1. Later
        // stayN links are admitted only by the raw PlayerMeleeUpdate/BaseMeleeUpdate
        // receipt path, never by a Minecraft-tick or contact timer.
        if (targetState == AttackState.LOCK_ON || targetState == AttackState.MELEE_ATTACK
                || targetState == AttackState.MELEE_TRACKING) {
            comboTracker.beginChain(slot.comboMax);
            meleeTargetId = resolvedMeleeTarget;
        }

        // Native ordinary ranged actions consume at the matching animation
        // messages, not at key admission. Their exact action is selected only
        // after RangeInit freezes movement/direction, so defer this one decision
        // until doEnterState has installed that selected source context.
        boolean sourceMessageCandidate = targetState == AttackState.RANGE_ATTACK
                || targetState == AttackState.SNIPER_ATTACK;
        // The native special request commits player SP. Slot ammunition in
        // special data is not a second persistent admission resource.
        if (!sourceMessageCandidate && !slot.usesSourceSpecialPoints()) slot.consumeAmmo();

        // Attack admission owns ammo/SP and its action, not a fabricated
        // 671D40 Move/Jump cost call selected by AttackState.Category.
        activeSlot = slotIndex;
        activeMapTiming=targetState==AttackState.SPECIAL_MAP_WEAPON_ATTACK
                ? runtimeBridge.resolveMapWeaponTiming(owner,slot):null;

        // Commit: enter the new FSM state. Admission arms no cooldown: only
        // Ranged's release does (armRangedReleaseCooldown, 0x68E680). Uses
        // doEnterState (not enterState) because the transition table was
        // already validated above.
        doEnterState(targetState, currentTick);
        if(!sourceControllerRetired && slotIndex<3 && slot.getSourceProfile().attackStyleRaw()!=2
                && currentState==targetState)
            runtimeBridge.onOrdinaryAttackAccepted(owner,targetState,slotIndex);
        // Range+224 is zero on literal lookup miss. Old nonzero raw receipts
        // cannot commit ammo/factories; no fixed timer may recover this state.
        if(sourceRangeWithoutHandle()){
            projectileSpawnQueued=false;queuedProjectileSlot=-1;queuedProjectileState=AttackState.IDLE;
            return;
        }
        boolean nativePrimary = sourceMessageCandidate
                && usesPrimaryMessageConsumer(targetState);
        // RangeInit can swap a charged stage into this slot before the debit.
        // RestoreChargeBaseSlot carries that live magazine back to the base.
        if (sourceMessageCandidate && !nativePrimary) {
            var firingSlot = chargeBaseIndex == slotIndex ? weaponSlots[slotIndex] : slot;
            firingSlot.consumeAmmo();
        }
        if (nativePrimary) {
            if (!SourcePrimaryAttackCursor.eligible(activeSourceActionTiming))
                throw new IllegalStateException("declared native action lost its source message plan");
            primaryMessageCursor = new SourcePrimaryAttackCursor(activeSourceActionTiming);
            projectileSpawnQueued = false;queuedProjectileSlot = -1;queuedProjectileState = AttackState.IDLE;
        }
        if (slot.getDeliveryKind() == WeaponDeliveryKind.WEAPON_STATUS_FEATURE) {
            runtimeBridge.activateWeaponStatusFeature(
                    owner, slot, slotIndex, currentTick);
        }
        if (slot.getDeliveryKind() == WeaponDeliveryKind.WEAPON_ACTION_MOTION) {
            runtimeBridge.beginWeaponActionMotion(
                    owner, slot, slotIndex, currentTick);
        }
        if (spawnsProjectile(targetState)
                && primaryMessageCursor == null
                && slot.getDeliveryKind() != WeaponDeliveryKind.WEAPON_STATUS_FEATURE
                && slot.getDeliveryKind() != WeaponDeliveryKind.WEAPON_ACTION_MOTION
                && !(targetState==AttackState.SPECIAL_MAP_WEAPON_ATTACK && activeMapTiming!=null)) {
            projectileSpawnQueued = true;
            queuedProjectileSlot = slotIndex;
            queuedProjectileState = targetState;
            queuedProjectileReleaseTicks = activeReleaseTick;
        }
    }

    /**
     * Rapid beam/ballistic weapons consume the held source action while their
     * firing animation remains active.  Their literal GDT cooldown is the shot
     * cadence; waiting for the whole ANI to finish turns a Vulcan into a slow
     * semi-automatic weapon.
     */
    private boolean tryRapidHeldRetrigger(int slotIndex, WeaponSlot slot,int currentTick) {
        boolean rapid = slot != null && (slot.getDeliveryKind() == WeaponDeliveryKind.RAPID_BEAM
                || slot.getDeliveryKind() == WeaponDeliveryKind.RAPID_BALLISTIC);
        if (!rapid || currentState != AttackState.RANGE_ATTACK || activeSlot != slotIndex) {
            return false;
        }
        if (primaryMessageCursor != null||sourceRangeWithoutHandle()) return true; // Native messages own this action; held input cannot add an extra cooldown train.
        // This request belongs to the active rapid-fire action even when a
        // cadence/ammo gate rejects the individual shot; do not fall through to
        // the ordinary non-interruptible-state path.
        if (!slot.isEnabled() || cooldownTimers[slotIndex] > 0
                || !slot.hasAmmo() || projectileSpawnQueued) {
            return true;
        }
        slot.consumeAmmo();
        cooldownTimers[slotIndex] = SourceRangedCooldown.contentCooldownUpdates(slot.cooldownTicks);
        cooldownArmedSerial[slotIndex]=sourceStepSerial;
        projectileSpawnQueued = true;
        queuedProjectileSlot = slotIndex;
        queuedProjectileState = AttackState.RANGE_ATTACK;
        // The first action owns the ANI release marker. Later held shots use the
        // source cooldown cadence within that already-running action.
        queuedProjectileReleaseTicks = 0;
        return true;
    }

    private void configureActiveAnimationTiming(AttackState state, String token) {
        WeaponSlot slot = weaponSlots[activeSlot];
        activeRangedDecision=state==AttackState.RANGE_ATTACK&&"range_fire".equals(token)
                ?runtimeBridge.resolveSourceRangedDecision(owner,slot,activeSlot)
                :dev.capsulearena.client.animation.SourceRangedAnimationDecision.notApplicable();
        if(sourceSpecialMeleeWithoutHandle()){
            activeSourceActionOverride=null;activeSourceActionProfile=null;activeSourceActionTiming=null;
            activeSourceAnimationFrames=0;activeAnimationDurationTicks=0;activeReleaseTick=-1;
            activeReleaseTimingProducer="source-special-melee-null-handle-no-clock";
            return;
        }
        if(sourceRangeWithoutHandle()){
            activeSourceActionOverride=null;activeSourceActionProfile=null;activeSourceActionTiming=null;
            activeSourceAnimationFrames=0;activeAnimationDurationTicks=0;activeReleaseTick=-1;
            activeReleaseTimingProducer="source-Range-null-handle-no-clock";
            applyRangedInitJumpLoopPolicy();
            return;
        }
        activeSourceActionOverride = runtimeBridge.resolveSourceActionContext(
                owner, slot, state, activeSlot, token);
        if(activeRangedDecision.disposition()==dev.capsulearena.client.animation.SourceRangedAnimationDecision.Disposition.PLAY
                && (activeSourceActionOverride==null || activeSourceActionOverride.binding()!=activeRangedDecision.binding()))
            throw new IllegalStateException("ordinary RangeInit context lost its selected packaged binding");
        activeSourceActionProfile = activeSourceActionOverride != null
                ? activeSourceActionOverride.profile()
                : slot.getSourceActionControl(token);
        activeSourceAnimationFrames = activeSourceActionOverride != null
                ? activeSourceActionOverride.inclusiveFrames()
                : slot.getSourceAnimationFrames(token);
        float baseRate = slot.getSourceAnimationPlaybackRate(token);
        activePlaybackRate = isOrdinaryAttackPlaybackState(state)
                ? runtimeBridge.resolveAttackPlaybackRate(
                        owner, slot, state, activeSlot, token, baseRate)
                : baseRate;
        if (!Float.isFinite(activePlaybackRate) || activePlaybackRate <= 0.0f) {
            activePlaybackRate = baseRate > 0.0f && Float.isFinite(baseRate)
                    ? baseRate : 1.0f;
        }
        boolean rushClock=(state==AttackState.SPECIAL_RUSH_ATTACK||state==AttackState.SPECIAL_RUSH_COMBO)
                &&slot.hasAttributedSourceRushMotion();
        // 6C0FB0 loads literal weapon+265 with rate1. Its preparation handle
        // (not Lua's later ChangeAnim) produces ATTACK_POINT for 6BFC60.
        boolean rangedPreparation = state == AttackState.SPECIAL_RANGED_ATTACK
                && "sp_ranged_combo".equals(token);
        // Exact labels alone do not bind a live raw index/cache to canonical
        // controls. Until that resolver and all writers are connected, never
        // replace this missing delayed clock with compatibility shot timing.
        boolean ownedDelay=activeSourceActionOverride!=null&&activeSourceActionProfile.hasStopDelays()
                &&runtimeBridge.ownsSelectedActionDelay(activeSourceActionOverride,activePlaybackRate);
        if(activeSourceActionOverride!=null&&activeSourceActionProfile.hasStopDelays()&&!ownedDelay)
            throw new IllegalStateException("selected STOPDELAY action lacks live raw-slot/cache and canonical control binding");
        activeSourceActionTiming = rushClock ? slot.getSourceRushActionTiming(token,activePlaybackRate)
                :rangedPreparation?slot.getSourceRangedPreparationTiming(token,activePlaybackRate)
                :ordinarySourceClockState(state)
                    ? SourceActionTiming.resolve(
                            activeSourceActionProfile,
                            activeSourceAnimationFrames,
                            activePlaybackRate,
                            activeSourceActionOverride == null
                                    ? slot.supportsSingleActionDelay(token)
                                    : ownedDelay)
                    :null;
        rangedPreparationSourceUpdate=rangedPreparation&&activeSourceActionTiming!=null?0:-1;
        activeAnimationDurationTicks = activeSourceActionTiming != null
                ? activeSourceActionTiming.durationTicks20()
                : activeSourceActionOverride != null
                    ? ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(
                            activeSourceAnimationFrames, activePlaybackRate)
                    : resolveAnimationDuration(state, token);
        int releaseFrame = activeSourceActionOverride != null
                && activeSourceActionOverride.presentationReleaseFrame() >= 0
                ? activeSourceActionOverride.presentationReleaseFrame()
                : slot.getSourceReleaseFrame(token);
        int factoryTick = activeSourceActionTiming == null ? -1 : activeSourceActionTiming.firstFactoryTick20();
        var control = activeSourceActionProfile;
        if (rangedPreparation && activeSourceActionTiming != null) {
            activeReleaseTick = activeSourceActionTiming.messages().stream()
                    .filter(message -> message.value() == 1)
                    .mapToInt(message -> ArenaTimebase.sourceTicksToMinecraftTicks(message.sourceUpdate()))
                    .min().orElse(activeAnimationDurationTicks + 1);
            activeReleaseTimingProducer = "source-ranged-special-preparation-ATTACK_POINT";
        } else if ((state == AttackState.RANGE_ATTACK || state == AttackState.SNIPER_ATTACK)
                && activeSourceActionTiming != null && control != null
                && control.firstFactoryFrame() >= 0) {
            activeReleaseTick = factoryTick >= 0 ? factoryTick : activeAnimationDurationTicks + 1;
            activeReleaseTimingProducer = factoryTick >= 0 ? "source-ThisEvent-message-first-factory-time"
                    : "source-factory-message-unreachable-before-ANI-end";
        } else {
            // This does not make SOUND a native execution trigger. Retain its
            // explicitly named compatibility candidate only where a literal
            // ordinary range message is unavailable (or a different consumer).
            int controlled = activeSourceActionTiming == null ? -1 : activeSourceActionTiming.tickAtFrame(releaseFrame);
            activeReleaseTick = controlled >= 0 ? controlled : releaseFrame >= 0
                    ? ArenaTimebase.animationEventFrameToMinecraftTicks(releaseFrame, activePlaybackRate)
                    : slot.getSourceReleaseTicks(token);
            activeReleaseTimingProducer = "presentation-candidate-not-native-message";
        }
        // Commit only after PLAY binding/clock admission. Rejected adapter
        // histories (including unresolved STOPDELAY) must not change Jump/B39.
        // Literal lookup misses still perform their source writer above.
        applyRangedInitJumpLoopPolicy();
    }

    private void applyRangedInitJumpLoopPolicy() {
        switch(activeRangedDecision.b39WriterPolicy()) {
            case SET_ZERO -> sourceJumpLoopAllowed=false;
            case SET_ONE -> sourceJumpLoopAllowed=true;
            default -> { }
        }
    }

    private int resolveAnimationDuration(AttackState state, String token) {
        WeaponSlot slot = weaponSlots[activeSlot];
        float baseRate = slot.getSourceAnimationPlaybackRate(token);
        float rate = isOrdinaryAttackPlaybackState(state)
                ? runtimeBridge.resolveAttackPlaybackRate(
                        owner, slot, state, activeSlot, token, baseRate)
                : baseRate;
        int frames = slot.getSourceAnimationFrames(token);
        if(state==AttackState.SPECIAL_RUSH_ATTACK||state==AttackState.SPECIAL_RUSH_COMBO) {
            var rushPlan=slot.getSourceRushActionTiming(token,rate);
            if(rushPlan!=null)return rushPlan.durationTicks20();
        }
        if (ordinarySourceClockState(state) && Float.isFinite(rate) && rate > 0) {
            var plan = slot.getSourceActionTiming(token, rate);
            if (plan != null) return plan.durationTicks20();
        }
        if (frames > 0 && Float.isFinite(rate) && rate > 0.0f) {
            return ArenaTimebase.inclusiveAnimationFramesToMinecraftTicks(frames, rate);
        }
        int staticTicks = slot.getSourceAnimationTicks(token);
        if (staticTicks > 0) return staticTicks;
        if (state == AttackState.LOCK_ON) {
            return slot.getSourceWeaponId() >= 0 && slot.getAnimationId("lock_on") == null
                    ? 1 : AttackTimingProfile.fixedTimer(AttackState.LOCK_ON);
        }
        return Math.max(1, slot.cooldownTicks);
    }

    private static boolean isOrdinaryAttackPlaybackState(AttackState state) {
        return state == AttackState.MELEE_ATTACK
                || state == AttackState.RANGE_ATTACK;
    }
    private static boolean ordinarySourceClockState(AttackState state) {
        return isOrdinaryAttackPlaybackState(state) || state == AttackState.SNIPER_ATTACK;
    }
    /** A map action is a model action like any other: the self-model event switch 0xC57A20
     * applies its owner-axis rows (15/16/27, e.g. a cannon's recoil) whatever the attack state,
     * so a map state owns the raw model clock for those rows and the published playback. Its
     * type-12 messages stay with the map timing (the per-update loop consumes model messages
     * only for melee and ranged), and its state timers are unchanged. */
    private boolean mapWeaponModelClock(AttackState state) {
        return (state == AttackState.SPECIAL_MAP_WEAPON_ATTACK || state == AttackState.SPECIAL_MAP_WEAPON_COMBO)
                && playbackSourceActionProfile != null && playbackSourceAnimationFrames > 0;
    }
    private boolean usesPrimaryMessageConsumer(AttackState state) {
        if (state != AttackState.RANGE_ATTACK && state != AttackState.SNIPER_ATTACK) return false;
        WeaponSlot slot = weaponSlots[activeSlot];
        if (slot.getDeliveryKind() == WeaponDeliveryKind.WEAPON_STATUS_FEATURE
                || slot.getDeliveryKind() == WeaponDeliveryKind.WEAPON_ACTION_MOTION) return false;
        return activeSourceActionProfile != null
                && activeSourceAnimationFrames > 0
                && activeSourceActionTiming != null
                && (activeRangedDecision.disposition()==dev.capsulearena.client.animation.SourceRangedAnimationDecision.Disposition.PLAY
                    ||activeSourceActionTiming.messages().stream().anyMatch(
                        message -> message.value() == 1
                                || message.value() == 7
                                || message.value() == 8));
    }

    private static boolean isWeaponAnimationTimedState(AttackState state) {
        return switch (state) {
            case LOCK_ON, MELEE_ATTACK, RANGE_ATTACK, SNIPER_ATTACK, SPECIAL_ATTACK,
                 SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO,
                 SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO,
                 SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_MAP_WEAPON_COMBO,
                 SPECIAL_RUSH_ATTACK, SPECIAL_RUSH_COMBO -> true;
            default -> false;
        };
    }

    private void finishMeleeTracking(WeaponSlot slot, int currentTick) {
        AttackState strike = slot.getSpecialAttackFamily() == SpecialAttackFamily.SPECIAL_MELEE
                ? AttackState.SPECIAL_MELEE_ATTACK : AttackState.MELEE_ATTACK;
        doEnterState(strike, currentTick);
    }

    /** One loop body's count (+0xBBC) and its press end test (0x697600). A press that
     * ends the loop is consumed by it. */
    private boolean endsMeleeTrackingLoop(boolean attackPress) {
        meleeTrackingLoopUpdates++;
        if (!attackPress || meleeTrackingLoopUpdates < MELEE_TRACKING_PRESS_END_LOOP_UPDATES) return false;
        pendingAttackSlot = -1;
        pendingAttackCommandSlot = -1;
        return true;
    }

    public int getMeleeTrackingLoopUpdates() {
        return meleeTrackingLoopUpdates;
    }

    private boolean isMeleeContinuationRequest(int requestedSlot) {
        if (currentState != AttackState.MELEE_ATTACK
                || meleeContinuationSourceUpdatesRemaining <= 0
                || requestedSlot != activeSlot) return false;
        WeaponSlot slot = weaponSlots[requestedSlot];
        return slot != null && slot.isEnabled()
                && slot.getDeliveryKind() == WeaponDeliveryKind.MELEE
                && comboTracker.getCurrentCombo() < slot.comboMax - 1;
    }

    private void startMeleeContinuation(int currentTick) {
        WeaponSlot slot = weaponSlots[activeSlot];
        comboTracker.continueFromSourceReceipt(slot.comboMax);
        // PlayerMeleeUpdate increments the combo index and loads the next
        // source action in-place: no lock-on restart, ammo/cooldown mutation,
        // boost charge, or synthetic recovery state.
        String nextToken = getActiveAnimationSlot();
        boolean retainRawPlayback = sameRawAction(playbackSourceActionProfile,slot.getSourceActionControl(nextToken));
        doEnterState(AttackState.MELEE_ATTACK, currentTick, retainRawPlayback, true);
    }
    /** BF27B0 compares the raw action index,NOT an ANI filename. BF0EA0
     * allocates a different index for every distinct name,even when C249A0
     * loads the same ANI file. Within the immutable model/action table the
     * exact source profile identifies that name/index. Missing source identity
     * must not manufacture control1 retention from equal filenames. */
    static boolean sameRawAction(SourceActionTiming.Profile previous,SourceActionTiming.Profile requested) {
        return previous!=null&&requested!=null&&previous.model().equals(requested.model())
                &&previous.action().equals(requested.action())&&previous.animation().equals(requested.animation());
    }

    private void bindRawPlaybackToActive() {
        playbackAnimationToken = activeAnimationToken != null
                ? activeAnimationToken : "idle";
        playbackAnimationId = activeAnimationId;
        playbackSourceActionTiming = activeSourceActionTiming;
        playbackSourceActionProfile = activeSourceActionProfile;
        playbackSourceAnimationFrames = activeSourceAnimationFrames;
        playbackRate = activePlaybackRate;
        playbackEntryRate = activePlaybackRate;
    }

    private static AttackState targetStateForDelivery(WeaponSlot slot) {
        return switch (slot.deliveryKind) {
            case MELEE -> AttackState.LOCK_ON;
            case FUNNEL -> AttackState.FUNNEL_DEPLOY;
            case SPECIAL_MELEE -> AttackState.SPECIAL_MELEE_ATTACK;
            case SPECIAL_RANGED -> AttackState.SPECIAL_RANGED_ATTACK;
            case SPECIAL_MAP_WEAPON -> AttackState.SPECIAL_MAP_WEAPON_ATTACK;
            case SPECIAL_RUSH, RUSH -> AttackState.SPECIAL_RUSH_ATTACK;
            case SNIPER_BEAM, SNIPER_PHYSICAL,
                 BEAM, RAPID_BEAM, RAPID_BALLISTIC, LINEAR_UNGUIDED_PROJECTILE,
                 HOMING_MISSILE, SCRIPTED_MISSILE, SPLIT_MISSILE, BOOMERANG_HOMING, CHAIN_ARM,
                 PHYSICAL_RANGED, REMOTE_MELEE, THROWN_MELEE, STATUS_PROJECTILE,
                 WEAPON_STATUS_FEATURE, WEAPON_ACTION_MOTION ->
                    AttackState.RANGE_ATTACK;
            case UNRESOLVED -> switch (slot.weaponType) {
                case MELEE -> AttackState.LOCK_ON;
                case RANGE, RANGE_ALT, SNIPER -> AttackState.RANGE_ATTACK;
                case FUNNEL, FUNNEL_ALT, FUNNEL_ALT2 -> AttackState.FUNNEL_DEPLOY;
                case RUSH -> AttackState.SPECIAL_RUSH_ATTACK;
            };
        };
    }

    private static boolean isSniperDelivery(WeaponDeliveryKind kind) {
        return kind == WeaponDeliveryKind.SNIPER_BEAM
                || kind == WeaponDeliveryKind.SNIPER_PHYSICAL;
    }

    private static boolean spawnsProjectile(AttackState state) {
        return state == AttackState.RANGE_ATTACK
                || state == AttackState.SNIPER_ATTACK
                || state == AttackState.SPECIAL_RANGED_ATTACK
                || state == AttackState.SPECIAL_MAP_WEAPON_ATTACK;
    }

    /**
     * 0x684A90: the unit's hit command (0xC) stops when Attack +0x9B0 is set ("SpecialAuthorize &&
     * SpecialAttack Damage not"), before its move input and its hurt or knockdown request. The
     * special accept (0x7BF, command 0x25) sets +0x9B0 and the special's exit (0x6BC460) or death
     * clears it; the port's special Attack states represent it, as the cinematic contact
     * (SourceCinematicVictimReactions) already does. A knockdown sync (hurt state 2, 0x6D84B0) is
     * a separate request and still applies.
     */
    private boolean specialAuthorizedAgainstHits() {
        return isSpecialState(currentState);
    }

    public static boolean isSpecialState(AttackState state) {
        return state == AttackState.SPECIAL_ATTACK
                || state == AttackState.SPECIAL_MELEE_ATTACK
                || state == AttackState.SPECIAL_MELEE_COMBO
                || state == AttackState.SPECIAL_RANGED_ATTACK
                || state == AttackState.SPECIAL_RANGED_COMBO
                || state == AttackState.SPECIAL_MAP_WEAPON_ATTACK
                || state == AttackState.SPECIAL_MAP_WEAPON_COMBO
                || state == AttackState.SPECIAL_RUSH_ATTACK
                || state == AttackState.SPECIAL_RUSH_COMBO;
    }

    /** Apply a server-authoritative external control lock such as HyperStiff. */
    public void applyExternalStun(int durationTicks) {
        forceEnterState(AttackState.STUNNED, owner != null ? owner.tickCount : 0);
        attackTimer = Math.max(1, durationTicks);
    }

    public void setSourceStunProfile(int targetClassRaw, float dynamicMultiplier) {
        sourceStunScaleClassRaw = targetClassRaw;
        sourceDynamicStunMultiplier = dynamicMultiplier;
    }

    public int resolveSourceStun(int rawStun) {
        boolean sourceGuardStateActive = currentState == AttackState.GUARD_START
                || currentState == AttackState.GUARDING
                || currentState == AttackState.GUARD_END;
        return SourceStunResolver.resolve(
                rawStun, sourceStunScaleClassRaw,
                sourceGuardStateActive, sourceDynamicStunMultiplier);
    }

    public int getSourceStunScaleClassRaw() { return sourceStunScaleClassRaw; }

    /** Apply source UnitHurtState 4 until the owning special session releases it. */
    public void applyExternalSpecialHurt() {
        externalSpecialHurtLatched = true;
        forceEnterState(AttackState.SPECIAL_HURT, owner != null ? owner.tickCount : 0);
        attackTimer = 0;
    }

    /** End a cinematic state-4 lock when its source special session releases. */
    public void releaseExternalSpecialHurt() {
        externalSpecialHurtLatched = false;
        if (currentState == AttackState.SPECIAL_HURT) {
            forceEnterState(AttackState.IDLE, owner != null ? owner.tickCount : 0);
        }
    }

    /** 6C1610 targetCount < 1 returns to native +20 ready dispatch, not +D4
     * ranged Combo. MC LOCK_ON is a timed melee-acquisition adapter, so the
     * ready dispatch is represented by IDLE here; it must not start a melee. */
    public void finishSourceRangedMiss(int currentTick) {
        if (currentState != AttackState.SPECIAL_RANGED_ATTACK) return;
        doEnterState(AttackState.IDLE, currentTick);
    }

    /** 6BC120 (melee) and6BC300 (ranged) final replies both route local state2
     * separately from server damage/stun and its independent hurt record. */
    public void finishExternalSpecialHurt(Vec3 incomingDirection) {
        externalSpecialHurtLatched = false;
        applySourceNoDamageKnockdown(incomingDirection);
    }

    /** A standalone state-2 packet, including map clear; never duplicates the health packet. */
    public void applySourceNoDamageKnockdown(Vec3 incomingDirection) {
        if(runtimeBridge.deferredMovementReactionEntry()){
            // 4CDE00 -> command1C -> 6D84B0 requests state2, but does not
            // write MOVE direction/speed/type. 6DC0E0 consumes retained input.
            runtimeBridge.requestStateOnlyKnockdown(owner);
            return;
        }
        sourceKnockdownBackSelected = owner != null
                && KnockbackCalculator.isHitFromBehind(owner.getLookAngle(), incomingDirection);
        // Unbound synthetic-FSM compatibility only; real owners use the
        // deferred state-only request above, not this supplied direction.
        knockbackHandler.apply(incomingDirection, 0.0f, true);
        sourceKnockdownBackSelected = runtimeBridge.selectedKnockdownBack(owner, sourceKnockdownBackSelected);
        forceEnterState(AttackState.KNOCKDOWN, owner != null ? owner.tickCount : 0);
    }

    /** No damage, knockback or pending write here: called by actual MOVE enter,
     * never by a physical hit. This is not a recovered native Attack record. */
    public void commitSourceMovementReaction(boolean knockdown){
        if(!runtimeBridge.deferredMovementReactionEntry())
            throw new IllegalStateException("deferred MOVE reaction owner required");
        sourceKnockdownBackSelected=knockdown&&runtimeBridge.selectedKnockdownBack(owner,false);
        forceEnterState(knockdown?AttackState.KNOCKDOWN:AttackState.HURT_FLINCH,owner!=null?owner.tickCount:0);
    }

    // -------------------------------------------------------------------------
    // Accessors
    // -------------------------------------------------------------------------

    public AttackState getCurrentState() { return currentState; }
    /** Read the resource owner, never infer Play from an attack-state label. */
    public boolean isSourceSwordLightPlaying() {
        return sourceSwordLightSlots.snapshot().anyPlaying();
    }
    public boolean isSourceSwordLightTimelineActive() {
        return activeSourceSwordLightTimeline.isDeclared();
    }
    public int getActiveScriptPostSequenceTicksRemaining() {
        return activeScriptPostSequenceTicksRemaining;
    }
    public int getActiveScriptPostSequenceElapsedTicks() {
        return activeScriptPostSequenceElapsedTicks;
    }
    public boolean isSourceKnockdownBackSelected() { return sourceKnockdownBackSelected; }
    public WeaponSlot getWeaponSlot(int index) {
        if (index < 0 || index >= weaponSlots.length) return null;
        return weaponSlots[index];
    }
    public SourceWeaponBank getWeaponBank() { return weaponBank; }
    public boolean replaceWeaponSlotForExplicitProfile(int index, WeaponSlot slot) {
        if (index < 0 || index >= weaponSlots.length || slot == null
                || currentState != AttackState.IDLE) return false;
        weaponSlots[index] = slot;
        cooldownTimers[index] = 0;
        return true;
    }
    public int getActiveSlot() { return activeSlot; }
    public int getMeleeTargetId() { return meleeTargetId; }
    public ComboTracker getComboTracker() { return comboTracker; }
    public GuardSystem getGuardSystem() { return guardSystem; }
    public int getAttackTimer() { return attackTimer; }
    public int getActiveAnimationDurationTicks() { return activeAnimationDurationTicks; }
    public int getOwnerAxisActionSourceUpdate() { return ownerAxisMotionCursor!=null?ownerAxisMotionCursor.sourceUpdate()
            :rangedPreparationSourceUpdate>=0?rangedPreparationSourceUpdate:rushActionSourceUpdate; }
    public boolean ownsRawActionClock(){return ownerAxisMotionCursor!=null;}
    public float getRawPlaybackFrame() {
        return ownerAxisMotionCursor != null ? ownerAxisMotionCursor.frame() : 0.0f;
    }
    public float getRawPlaybackCachedRate() {
        return ownerAxisMotionCursor != null
                ? ownerAxisMotionCursor.cachedActionRate() : playbackEntryRate;
    }
    public int getRawPlaybackStopState() {
        return ownerAxisMotionCursor != null ? ownerAxisMotionCursor.packedStopState() : 0;
    }
    public int getRawPlaybackWriterSerial() {
        return ownerAxisMotionCursor != null ? ownerAxisMotionCursor.externalWriterSerial() : 0;
    }
    /** A projectile can hit after the victim's entity tick. Publish committed
     * pose/lock without advancing cooldowns, clocks or applying another hit. */
    public void publishCommittedState() { tickAnimationSync();tickMovementSync(); }
    public SourceActionTiming.Plan getActiveSourceActionTiming() { return activeSourceActionTiming; }
    public SourceActionTiming.Plan getPlaybackSourceActionTiming() { return playbackSourceActionTiming; }
    public SourceActionTiming.Profile getPlaybackSourceActionProfile() {
        return playbackSourceActionProfile;
    }
    public String getPlaybackSourceActionModel() {
        return playbackSourceActionProfile == null ? "" : playbackSourceActionProfile.model();
    }
    public String getPlaybackSourceActionName() {
        return playbackSourceActionProfile == null ? "" : playbackSourceActionProfile.action();
    }
    public int getPlaybackSourceAnimationFrames() {
        return playbackSourceAnimationFrames;
    }
    public boolean usesSourcePrimaryMessages() { return primaryMessageCursor != null; }
    public int getSourcePrimaryMessageCount() { return primaryMessageCount; }
    public String getActiveReleaseTimingProducer() { return activeReleaseTimingProducer; }
    public int getActiveReleaseTick() { return activeReleaseTick; }
    public float getActivePlaybackRate() { return activePlaybackRate; }
    public float getPlaybackEntryRate() { return playbackEntryRate; }
    public float getPlaybackRate() {
        return ownerAxisMotionCursor != null ? ownerAxisMotionCursor.rate() : playbackRate;
    }
    public int getMeleeContinuationTicksRemaining() {
        return (meleeContinuationSourceUpdatesRemaining + 2) / 3;
    }
    public int getMeleeContinuationSourceUpdatesRemaining() {
        return meleeContinuationSourceUpdatesRemaining;
    }
    public String getActiveAnimationToken() { return activeAnimationToken; }
    public String getActiveAnimationId() { return activeAnimationId; }
    public String getPlaybackAnimationToken() { return playbackAnimationToken; }
    public String getPlaybackAnimationId() { return playbackAnimationId; }
    public boolean isRetainingMeleeRawPlayback() { return retainingMeleeRawPlayback; }
    public int getActiveScriptAnimationIndex() { return activeScriptAnimationIndex; }
    public List<String> getActiveScriptAnimationTokens() {
        return activeScriptAnimationTokens;
    }
    public boolean isMovementLocked() { return movementLocked; }
    /** The slot's remaining cooldown on the Minecraft-tick HUD counter (rounded up). */
    public int getCooldownTimer(int slot) {
        return SourceRangedCooldown.remainingTicks(getCooldownSourceUpdates(slot));
    }
    /** The slot's remaining cooldown in source updates (0x6B6570's counter). */
    public int getCooldownSourceUpdates(int slot) {
        if (slot < 0 || slot >= cooldownTimers.length) return 0;
        return cooldownTimers[slot];
    }

    /** Source CUnit+0xBA0 value consumed by CSundryInfo's Boost tint branch. */
    public float getMeleeDrainFactor() { return meleeDrainFactor; }

    /** Source CUnit+0xBA4 value consumed by CSundryInfo's Boost tint branch. */
    public float getRangeDrainFactor() { return rangeDrainFactor; }

    /** Source CUnit+0xBA8 value consumed by CSundryInfo's Boost tint branch. */
    public float getSpecialDrainFactor() { return specialDrainFactor; }

    public void setMeleeDrainFactor(float factor)  { this.meleeDrainFactor = factor; }
    public void setRangeDrainFactor(float factor)  { this.rangeDrainFactor = factor; }
    public void setSpecialDrainFactor(float factor){ this.specialDrainFactor = factor; }
    public void setBaseBoostCost(float cost)       { this.baseBoostCost = cost; }

    @Override
    public String toString() {
        return "AttackFSM{state=" + currentState
                + " slot=" + activeSlot
                + " atk=" + attackTimer
                + " combo=" + comboTracker
                + " guard=" + guardSystem + "}";
    }
}
