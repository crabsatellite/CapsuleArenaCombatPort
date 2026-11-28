package dev.capsulearena.combat;

/**
 * Attack FSM state enum — mirrors the function-table entries in CUnitAttackFSM
 * (client/chunk_013.c, chunk_057.c, address range 0x00671710 – 0x006D98B0).
 *
 * <p>Each state corresponds to a distinct named sub-state in the original original
 * binary.  The priority value controls which state wins when two transitions are
 * requested in the same tick (higher value = higher priority).
 *
 * <p>original full enum order: Unknown(IDLE), LockOn, RangedAttack, MeleeTracking,
 * MeleeAttack, Sniping, SniperAttack, SpecialMeleeAttack, SpecialMeleeCombo,
 * SpecialRangedAttack, SpecialRangedCombo, SpecialMapWeaponAttack,
 * SpecialMapWeaponCombo, SpecialRushAttack, SpecialRushCombo, GuardStart, Guard,
 * GuardEnd, EditMode, EditPlayMode, FunnelShootingOut, FunnelReady,
 * FunnelRecovery, WeaponChange.
 *
 * <p>The transition rules encoded in {@link #canTransitionTo} are derived from
 * the guard checks at the top of each original *Init and *Update function.
 */
public enum AttackState {

    // ---- Neutral / recovery ------------------------------------------------
    /**
     * No attack action; unit is fully available for any new input.
     * Default state after constructor and after any terminal recovery.
     * original enum: Unknown (index 0).
     */
    IDLE(0, true),

    // ---- Lock-on -----------------------------------------------------------
    /**
     * Pre-targeting phase before melee approach — acquires and validates a
     * melee target. Distinct from MELEE_TRACKING which is the actual approach.
     * original enum: LockOn (index 1).
     */
    LOCK_ON(8, true),

    // ---- Melee chain -------------------------------------------------------
    /**
     * Lock-on tracking toward a melee target before the hit lands.
     * CUnitAttackFSM: MeleeTrackingInit @ 0x00697360 and update @ 0x00697600.
     * Timer field: CUnitAttackFSM+0x0960.
     * original enum: MeleeTracking (index 3).
     */
    MELEE_TRACKING(10, true),

    /**
     * Active melee hit frame — hitbox active, combo index being consumed.
     * CUnitAttackFSM: AttackBranch case 1 @ 0x006B11F0.
     * Combo index: CUnitAttackFSM+0x0240.
     * original enum: MeleeAttack (index 4).
     */
    MELEE_ATTACK(20, false),

    /**
     * Post-melee recovery — animation playing out, inputs buffered.
     * Interruptible by guard or a dash input (original allows cancel into dash).
     */
    MELEE_RECOVERY(5, true),

    // ---- Range chain -------------------------------------------------------
    /**
     * Ranged/beam attack — projectile spawned, cooldown started.
     * CUnitAttackFSM: AttackBranch cases 2 and 5 @ 0x006B11F0.
     * original enum: RangedAttack (index 2).
     */
    RANGE_ATTACK(20, false),

    /** Post-range recovery (shorter than melee). */
    RANGE_RECOVERY(5, true),

    // ---- Special / heavy ---------------------------------------------------
    /**
     * Generic special attack active (funnel deploy, rush charge, heavy beam, etc.).
     * CUnitAttackFSM: SpecialAttackBranch @ 0x006B92A0.
     */
    SPECIAL_ATTACK(25, false),

    /** Post-special recovery. */
    SPECIAL_RECOVERY(5, true),

    // ---- Sniper ------------------------------------------------------------
    /**
     * Sniper scope mode active — zoomed in, aiming.
     * CUnitAttackFSM: SnipingInit @ 0x00698B90.
     * Uses turret yaw/pitch at CUnit+0xD94/0xD9C; pitch clamped [-PI/2, 0.524 rad].
     * original enum: Sniping (index 5).
     */
    SNIPING(20, false),

    /**
     * Actual sniper fire state — the shot is fired while in sniper mode.
     * Distinct from SNIPING which is the aiming/scope state.
     * original enum: SniperAttack (index 6).
     */
    SNIPER_ATTACK(22, false),

    // ---- Special melee / ranged / map / rush -------------------------------
    /**
     * Special melee attack — distinct from normal melee (e.g., powered slash).
     * original enum: SpecialMeleeAttack (index 7).
     */
    SPECIAL_MELEE_ATTACK(25, false),

    /**
     * Special melee combo continuation.
     * original enum: SpecialMeleeCombo (index 8).
     */
    SPECIAL_MELEE_COMBO(25, false),

    /**
     * Special ranged attack (e.g., charged beam, spread shot).
     * original enum: SpecialRangedAttack (index 9).
     */
    SPECIAL_RANGED_ATTACK(25, false),

    /**
     * Special ranged combo continuation.
     * original enum: SpecialRangedCombo (index 10).
     */
    SPECIAL_RANGED_COMBO(25, false),

    /**
     * Special map weapon attack (e.g., pickup weapon fire).
     * original enum: SpecialMapWeaponAttack (index 11).
     */
    SPECIAL_MAP_WEAPON_ATTACK(25, false),

    /**
     * Special map weapon combo continuation.
     * original enum: SpecialMapWeaponCombo (index 12).
     */
    SPECIAL_MAP_WEAPON_COMBO(25, false),

    /**
     * Special rush attack (e.g., charge tackle).
     * original enum: SpecialRushAttack (index 13).
     */
    SPECIAL_RUSH_ATTACK(25, false),

    /**
     * Special rush combo continuation.
     * original enum: SpecialRushCombo (index 14).
     */
    SPECIAL_RUSH_COMBO(25, false),

    // ---- Guard chain -------------------------------------------------------
    /**
     * Entering guard stance — brief entry animation.
     * CUnitAttackFSM: GuardStartInit @ 0x00698E50.
     * original enum: GuardStart (index 15).
     */
    GUARD_START(15, false),

    /**
     * Guard active — absorbing hits into the guard HP pool.
     * CUnitAttackFSM: GuardStartUpdate @ 0x00692A20 -> m_Guard.
     * Guard state object: CUnitAttackFSM+0x0124.
     * original enum: Guard (index 16).
     */
    GUARDING(15, false),

    /**
     * Exiting guard stance — brief exit animation before returning to IDLE.
     * Transitioned from GUARDING on input release or guard-break.
     * original enum: GuardEnd (index 17).
     */
    GUARD_END(5, false),

    /**
     * Stagger reaction from taking damage while guarding — brief recoil
     * animation before returning to GUARDING or GUARD_END.
     */
    GUARD_REACT(18, false),

    // ---- Funnel ------------------------------------------------------------
    /**
     * Weapon-selection shooting-out animation; an ordinary fire request does
     * not enter this state or wait for autonomous actors to finish.
     * CUnitAttackFSM: FunnelShootingOutInit @ 0x006B1A70.
     * WeaponTypes 4, 6, 7 all route here.
     * original enum: FunnelShootingOut (index 20).
     */
    FUNNEL_DEPLOY(20, false),

    /**
     * Native ready-input state, not an owner lock while actors are attacking.
     * original enum: FunnelReady (index 21).
     */
    FUNNEL_READY(15, false),

    /**
     * Recalling deployed funnels back to the unit.
     * original enum: FunnelRecovery (index 22).
     */
    FUNNEL_RECALL(10, true),

    // ---- Weapon change -----------------------------------------------------
    /**
     * Weapon switch animation.
     * original enum: WeaponChange (index 23).
     */
    WEAPON_CHANGE(5, false),

    // ---- Hit reactions -----------------------------------------------------
    /**
     * Flinch / hurt reaction — brief stagger, unit briefly uncontrollable.
     * CUnitMoveFSM: HurtInit @ 0x006DBD90.
     * Velocity formula: vel * 0.6 + knockbackDir * knockbackSpeed.
     */
    HURT_FLINCH(30, false),

    /**
     * Full knockdown — unit is floored, plays knockdown animation.
     * CUnitMoveFSM: KnockdownInit; velocity *= 3.0 vs normal flinch.
     * Duration: 0x7A frames (122 frames at 60fps, ceil(122/3.0)=41 ticks at 20 TPS).
     * Animation chosen by dot(facing, knockbackDir) >= 0.3 -> "knockdown_back".
     */
    KNOCKDOWN(35, false),

    /**
     * Explicit externally authored stun/hitstun state (for example HyperStiff
     * control or forced-transform combat messages). Shield depletion alone does
     * not select this state.
     */
    STUNNED(32, false),

    /**
     * Source UnitHurtState 4 during a cinematic special hit. Current-client
     * producers at 0x006C0C30/0x006C1610 assign this to controlled victims;
     * it uses the per-unit hurt_special animation rather than knockdown.
     */
    SPECIAL_HURT(34, false);

    // -------------------------------------------------------------------------
    // Properties
    // -------------------------------------------------------------------------

    /**
     * Priority used when resolving simultaneous transition requests.
     * Higher value wins.  Hit reactions (HURT_FLINCH, KNOCKDOWN) have the
     * highest priority to ensure they cannot be blocked by attack animations.
     */
    public final int priority;

    /**
     * Whether this state can be interrupted mid-execution by a new input.
     * {@code false} states must complete (or be overridden by a higher-priority
     * state such as a knockdown) before accepting a new action.
     */
    public final boolean interruptible;

    AttackState(int priority, boolean interruptible) {
        this.priority = priority;
        this.interruptible = interruptible;
    }

    // -------------------------------------------------------------------------
    // State categories
    // -------------------------------------------------------------------------

    /**
     * Broad categories for grouping attack states.
     * Used by AI, HUD, and animation systems to make category-level decisions
     * without checking every individual state.
     */
    public enum Category {
        NEUTRAL, MELEE, RANGED, SPECIAL, GUARD, SNIPER, FUNNEL, HIT_REACTION, UTILITY
    }

    /**
     * Returns the broad category this state belongs to.
     *
     * @return the category for this state
     */
    public Category getCategory() {
        return switch (this) {
            case IDLE -> Category.NEUTRAL;
            case LOCK_ON, MELEE_TRACKING, MELEE_ATTACK, MELEE_RECOVERY -> Category.MELEE;
            case RANGE_ATTACK, RANGE_RECOVERY -> Category.RANGED;
            case SPECIAL_ATTACK, SPECIAL_RECOVERY,
                 SPECIAL_MELEE_ATTACK, SPECIAL_MELEE_COMBO,
                 SPECIAL_RANGED_ATTACK, SPECIAL_RANGED_COMBO,
                 SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_MAP_WEAPON_COMBO,
                 SPECIAL_RUSH_ATTACK, SPECIAL_RUSH_COMBO -> Category.SPECIAL;
            case GUARD_START, GUARDING, GUARD_END, GUARD_REACT -> Category.GUARD;
            case SNIPING, SNIPER_ATTACK -> Category.SNIPER;
            case FUNNEL_DEPLOY, FUNNEL_READY, FUNNEL_RECALL -> Category.FUNNEL;
            case HURT_FLINCH, KNOCKDOWN, STUNNED, SPECIAL_HURT -> Category.HIT_REACTION;
            case WEAPON_CHANGE -> Category.UTILITY;
        };
    }

    // -------------------------------------------------------------------------
    // Transition rules
    // -------------------------------------------------------------------------

    /**
     * Returns {@code true} if a transition from {@code this} state to
     * {@code target} is logically permitted.
     *
     * <p>These rules are derived from the guard checks at the top of each original
     * state-init function.  The table is intentionally conservative — unknown
     * transitions return {@code false} and should be unlocked as more binary
     * evidence is collected.
     *
     * <p>Note: hit reactions (HURT_FLINCH, KNOCKDOWN, STUNNED) can always
     * interrupt any state; that override is handled in {@link AttackFSM#handleHit}
     * rather than here, since it depends on the incoming damage data.
     *
     * @param target the state we want to transition into
     * @return {@code true} if the transition is valid
     */
    public boolean canTransitionTo(AttackState target) {
        // Hit reactions and stun can always be entered from any state
        if (target == HURT_FLINCH || target == KNOCKDOWN
                || target == STUNNED || target == SPECIAL_HURT) return true;

        return switch (this) {
            case IDLE -> switch (target) {
                case LOCK_ON, MELEE_TRACKING, MELEE_ATTACK, RANGE_ATTACK,
                     SPECIAL_ATTACK, GUARD_START, SNIPING, FUNNEL_DEPLOY,
                     SPECIAL_MELEE_ATTACK, SPECIAL_RANGED_ATTACK,
                     SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_RUSH_ATTACK,
                     WEAPON_CHANGE -> true;
                default -> false;
            };
            case LOCK_ON -> switch (target) {
                case MELEE_TRACKING, MELEE_ATTACK, IDLE -> true;
                default -> false;
            };
            case MELEE_TRACKING -> switch (target) {
                case MELEE_ATTACK, IDLE -> true;
                default -> false;
            };
            case MELEE_ATTACK -> switch (target) {
                case MELEE_RECOVERY, MELEE_ATTACK /* combo continuation */ -> true;
                default -> false;
            };
            case MELEE_RECOVERY -> switch (target) {
                case IDLE, MELEE_TRACKING, LOCK_ON, RANGE_ATTACK, GUARD_START,
                     WEAPON_CHANGE -> true;
                default -> false;
            };
            case RANGE_ATTACK -> target == RANGE_RECOVERY;
            case RANGE_RECOVERY -> switch (target) {
                case IDLE, RANGE_ATTACK, MELEE_TRACKING, LOCK_ON, GUARD_START,
                     WEAPON_CHANGE -> true;
                default -> false;
            };
            case SPECIAL_ATTACK -> target == SPECIAL_RECOVERY;
            case SPECIAL_RECOVERY -> switch (target) {
                case IDLE, MELEE_TRACKING, LOCK_ON, RANGE_ATTACK,
                     WEAPON_CHANGE -> true;
                default -> false;
            };
            case SNIPING -> switch (target) {
                case SNIPER_ATTACK, IDLE -> true;
                default -> false;
            };
            case SNIPER_ATTACK -> switch (target) {
                case SNIPING, IDLE -> true;
                default -> false;
            };
            case SPECIAL_MELEE_ATTACK -> switch (target) {
                case SPECIAL_MELEE_COMBO, SPECIAL_RECOVERY -> true;
                default -> false;
            };
            case SPECIAL_MELEE_COMBO -> switch (target) {
                case SPECIAL_MELEE_COMBO /* chain */, SPECIAL_RECOVERY -> true;
                default -> false;
            };
            case SPECIAL_RANGED_ATTACK -> switch (target) {
                case SPECIAL_RANGED_COMBO, SPECIAL_RECOVERY -> true;
                default -> false;
            };
            case SPECIAL_RANGED_COMBO -> switch (target) {
                case SPECIAL_RANGED_COMBO /* chain */, SPECIAL_RECOVERY -> true;
                default -> false;
            };
            case SPECIAL_MAP_WEAPON_ATTACK -> switch (target) {
                case SPECIAL_MAP_WEAPON_COMBO, SPECIAL_RECOVERY -> true;
                default -> false;
            };
            case SPECIAL_MAP_WEAPON_COMBO -> switch (target) {
                case SPECIAL_MAP_WEAPON_COMBO /* chain */, SPECIAL_RECOVERY -> true;
                default -> false;
            };
            case SPECIAL_RUSH_ATTACK -> switch (target) {
                case SPECIAL_RUSH_COMBO, SPECIAL_RECOVERY -> true;
                default -> false;
            };
            case SPECIAL_RUSH_COMBO -> switch (target) {
                case SPECIAL_RUSH_COMBO /* chain */, SPECIAL_RECOVERY -> true;
                default -> false;
            };
            case GUARD_START -> switch (target) {
                // LOCK_ON: network-triggered interrupt (m_bRecvShieldMode, chunk_013.c:22948)
                case GUARDING, GUARD_END, IDLE, LOCK_ON -> true;
                default -> false;
            };
            case GUARDING -> switch (target) {
                case GUARD_END, GUARD_REACT, IDLE /* guard broken force-exit */ -> true;
                default -> false;
            };
            case GUARD_END -> target == IDLE;
            case GUARD_REACT -> switch (target) {
                case GUARDING, GUARD_END, IDLE -> true;
                default -> false;
            };
            case FUNNEL_DEPLOY -> switch (target) {
                case FUNNEL_READY, IDLE -> true;
                default -> false;
            };
            case FUNNEL_READY -> switch (target) {
                case FUNNEL_RECALL, IDLE -> true;
                default -> false;
            };
            case FUNNEL_RECALL -> target == IDLE;
            case WEAPON_CHANGE -> target == IDLE;
            case HURT_FLINCH -> switch (target) {
                // A special replaces Move Hurt (SpecialAttackBranch 0x6B92A0).
                case IDLE, KNOCKDOWN, SPECIAL_ATTACK, SPECIAL_MELEE_ATTACK, SPECIAL_RANGED_ATTACK,
                     SPECIAL_MAP_WEAPON_ATTACK, SPECIAL_RUSH_ATTACK -> true;
                default -> false;
            };
            case KNOCKDOWN -> target == IDLE;
            case STUNNED, SPECIAL_HURT -> target == IDLE;
        };
    }

    /** Convenience alias for {@link #interruptible}. */
    public boolean isInterruptible() {
        return interruptible;
    }
}
