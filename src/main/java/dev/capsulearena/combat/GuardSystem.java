package dev.capsulearena.combat;

/**
 * Shield / guard mechanics — port of GuardStartInit (0x00698E50) and
 * GuardStartUpdate (0x00692A20) in CUnitAttackFSM (client/chunk_013.c).
 *
 * <p>In the original, guard is a held defensive stance. The source unit record also
 * supplies a separate shield pool; the current client copies GDT +0x145 into
 * current/max shield at construction. Shield depletion is capacity state only:
 * the current-client HP/Shield synchronization path does not derive an attack
 * state transition from a zero shield value, and Guard input has no capacity
 * gate. The relevant FSM fields:
 * <ul>
 *   <li>CUnitAttackFSM+0x0AD1 — guard active flag</li>
 *   <li>CUnitAttackFSM+0x0AD2 — guard sub-state</li>
 *   <li>CUnitAttackFSM+0x0124 — m_Guard state object pointer</li>
 *   <li>CUnit+0x0D39          — guard lock flag</li>
 * </ul>
 *
 * <p>Network packets involved:
 * <ul>
 *   <li>0x274D — shield mode notification (server ↔ client)</li>
 *   <li>0x073C — guard state packet (client → server)</li>
 * </ul>
 */
public class GuardSystem {

    // -------------------------------------------------------------------------
    // State
    // -------------------------------------------------------------------------

    /**
     * Whether the unit is currently in guard stance.
     * Mirrors CUnitAttackFSM+0x0AD1 (m_bGuardActive).
     */
    private boolean isGuarding;

    /**
     * Current shield capacity. Source-valid hits reduce it whether the shield
     * is passive or the independent Guard stance is held.
     */
    private float guardHp;

    /**
     * Maximum guard HP — set at unit creation from GridData.
     * Acts as the capacity of the shield pool.
     */
    private final float maxGuardHp;

    /** Literal source fields and evidence status for this unit form. */
    private final SourceGuardProfile sourceProfile;

    /** Last raw direction class and validity emitted by the source hit gate. */
    private int lastDirectionClassRaw;
    private boolean lastShieldHitValid;

    /**
     * Server tick at which guard was last started (used for guard duration
     * and network sync timing).  Analogous to GuardStartInit's internal timer.
     */
    private int guardStartTick;

    /**
     * Minimum ticks between guard activations.
     * the original's GuardStartInit (0x00698E50) shows no evidence of a between-guard cooldown.
     */
    private static final int GUARD_COOLDOWN_TICKS = 0;

    // NOTE: original has NO max guard duration. Guard is held indefinitely until
    // the player releases the button or a source hit reaction forces it to end.

    // -------------------------------------------------------------------------
    // Constructor
    // -------------------------------------------------------------------------

    /**
     * @param maxGuardHp maximum guard HP for this unit (from GridData)
     */
    public GuardSystem(float maxGuardHp) {
        this(SourceGuardProfile.provisional(maxGuardHp));
    }

    public GuardSystem(SourceGuardProfile sourceProfile) {
        this.sourceProfile = sourceProfile;
        this.maxGuardHp = sourceProfile.capacity();
        this.guardHp = this.maxGuardHp;
        this.isGuarding = false;
        this.lastDirectionClassRaw = 0;
        this.lastShieldHitValid = false;
        this.guardStartTick = -GUARD_COOLDOWN_TICKS; // available immediately
    }

    // -------------------------------------------------------------------------
    // Guard lifecycle
    // -------------------------------------------------------------------------

    /**
     * Returns {@code true} if guard can be activated right now.
     *
     * <p>Conditions mirroring GuardStartInit pre-conditions:
     * <ul>
     *   <li>Not already guarding</li>
     *   <li>Cooldown elapsed since last guard</li>
     * </ul>
     *
     * @param currentTick current server tick
     */
    public boolean canGuard(int currentTick) {
        if (isGuarding) return false;
        int ticksSinceLastGuard = currentTick - guardStartTick;
        return ticksSinceLastGuard >= GUARD_COOLDOWN_TICKS;
    }

    /**
     * Enter guard stance.  Should only be called when {@link #canGuard} returns
     * {@code true}.  Mirrors GuardStartInit (0x00698E50).
     *
     * <p>Network-facing state is synchronized by the AttackFSM runtime bridge.
     *
     * @param currentTick current server tick
     */
    public void startGuard(int currentTick) {
        // original: GuardStartInit (chunk_013.c:26919) sets m_bGuardActive = 0.
        // Guard is NOT active during the GUARD_START raise animation.
        // It becomes active when transitioning from GUARD_START to GUARDING.
        isGuarding = false;
        guardStartTick = currentTick;
    }

    /**
     * Activate the guard (set guard active flag to true).
     * Called when transitioning from GUARD_START to GUARDING,
     * matching original where guard becomes active after the raise animation.
     */
    public void activateGuard() {
        isGuarding = true;
    }

    /**
     * Per-tick guard update.  Call every server tick while guard is active.
     * Mirrors GuardStartUpdate (0x00692A20).
     *
     * <p>original has no max duration timer; guard is held until released or an
     * explicit source hit/state packet interrupts it. Shield capacity reaching
     * zero is not itself such a packet.
     *
     * @param currentTick  current server tick
     * @param damageThisTick damage absorbed this tick (0 if no hit)
     */
    public void tickGuard(int currentTick, float damageThisTick) {
        if (!isGuarding) return;

        // Absorb damage into guard HP pool
        if (damageThisTick > 0.0f) {
            guardHp -= damageThisTick;
            if (guardHp < 0.0f) guardHp = 0.0f;
        }

    }

    /**
     * Exit guard stance.  Mirrors the GuardStartUpdate → m_LockOn transition.
     * Resets guarding flag but does NOT reset the independent shield value.
     */
    public void endGuard() {
        isGuarding = false;
    }

    // -------------------------------------------------------------------------
    // Query
    // -------------------------------------------------------------------------

    /** Route one source-valid shield hit through the recovered percentage split. */
    public SourceShieldDamageRouter.Result routeSourceDamage(float damage) {
        return routeSourceDamage(damage, SourceShieldDamageRouter.Context.UNRESOLVED);
    }

    /**
     * Resolve a source-valid shield hit without mutating capacity.
     *
     * <p>The BattleServer common damage path performs target admission before
     * committing HP, shield, stun, and hurt-state changes. Minecraft can still
     * reject an explicitly invulnerable target, so callers need a transactional
     * preview rather than consuming shield before that rejection is known.</p>
     */
    public SourceShieldDamageRouter.Result previewSourceDamage(
            float damage, SourceShieldDamageRouter.Context context) {
        return SourceShieldDamageRouter.routeCurrentServer(
                damage, guardHp, sourceProfile.shieldRateRaw(),
                sourceProfile.shieldTypeRaw(), context);
    }

    /** Packet-integer counterpart of {@link #previewSourceDamage}. */
    public SourceShieldDamageRouter.Result previewSourceDamagePacket(
            int packetRaw, SourceShieldDamageRouter.Context context) {
        return SourceShieldDamageRouter.routeCurrentServerPacket(
                packetRaw,
                Math.max(0, Math.round(guardHp
                        / dev.capsulearena.data.ArenaStatAdapter.SOURCE_HP_DAMAGE_TO_MC)),
                sourceProfile.shieldRateRaw(), sourceProfile.shieldTypeRaw(), context);
    }

    /** Commit one previously resolved source shield result. */
    public void commitSourceDamage(SourceShieldDamageRouter.Result result) {
        if (result == null || !Float.isFinite(result.remainingShield())
                || result.remainingShield() < 0.0f
                || result.remainingShield() > maxGuardHp) {
            throw new IllegalArgumentException("invalid source shield result");
        }
        guardHp = result.remainingShield();
    }

    /** Route one hit through the paired current-server normal/type-3 branches. */
    public SourceShieldDamageRouter.Result routeSourceDamage(
            float damage, SourceShieldDamageRouter.Context context) {
        SourceShieldDamageRouter.Result result = previewSourceDamage(damage, context);
        commitSourceDamage(result);
        return result;
    }
    public SourceShieldDamageRouter.Result routeSourceDamagePacket(int packetRaw,SourceShieldDamageRouter.Context context) {
        var result = previewSourceDamagePacket(packetRaw, context);
        commitSourceDamage(result);
        return result;
    }

    /**
     * Returns {@code true} if the independent shield capacity is empty.
     * This does not imply that the Guard input/FSM stance ended.
     */
    public boolean hasShieldPool() {
        return maxGuardHp > 0.0f;
    }

    public boolean isShieldDepleted() {
        return hasShieldPool() && guardHp <= 0.0f;
    }

    /** Backward-compatible name for the existing UI/debug consumer. */
    public boolean isGuardBroken() {
        return isShieldDepleted();
    }

    /**
     * Evaluate whether the unit's active guard or passive shield accepts the hit
     * before server capacity routing runs: active guard checks direction/type;
     * passive shield also requires an un-depleted shield pool (+0x5F8 / +0x5F9).
     */
    public boolean acceptsSourceShieldHit(int targetWeaponSlot,
                                          int directionClassRaw,
                                          WeaponHitType incomingHitType) {
        if (isGuarding) {
            return SourceShieldHitResolver.activeGuardAccepts(
                    sourceProfile, directionClassRaw, incomingHitType);
        }
        return hasShieldPool() && !isShieldDepleted()
                && SourceShieldHitResolver.passiveShieldAccepts(
                sourceProfile, targetWeaponSlot, directionClassRaw, incomingHitType);
    }

    /**
     * Evaluate the source client shield-validity gate without claiming the
     * still-open server HP/Shield damage split.
     */
    public boolean evaluateSourceShieldHit(int targetWeaponSlot,
                                           int directionClassRaw,
                                           WeaponHitType incomingHitType) {
        lastDirectionClassRaw = directionClassRaw;
        lastShieldHitValid = acceptsSourceShieldHit(
                targetWeaponSlot, directionClassRaw, incomingHitType);
        return lastShieldHitValid;
    }

    public boolean isGuarding() { return isGuarding; }
    public float getGuardHp() { return guardHp; }
    public float getMaxGuardHp() { return maxGuardHp; }
    /** Capacity only: restoring a parked controller never restores held Guard. */
    public boolean restoreCapacity(float value) {
        if (!Float.isFinite(value) || value < 0 || value > maxGuardHp) return false;
        guardHp = value;
        isGuarding = false;
        return true;
    }
    public SourceGuardProfile getSourceProfile() { return sourceProfile; }
    public int getLastDirectionClassRaw() { return lastDirectionClassRaw; }
    public boolean wasLastShieldHitValid() { return lastShieldHitValid; }
    /** Native47C4D1 consumes a validated packet byte, not a second direction query. */
    public void observeSourceShieldPacket(boolean valid,int directionClass) {lastShieldHitValid=valid;lastDirectionClassRaw=directionClass;}
    public int getGuardStartTick() { return guardStartTick; }

    /**
     * Guard HP as a fraction in [0, 1].  Useful for UI rendering.
     */
    public float getGuardHpFraction() {
        if (maxGuardHp <= 0.0f) return 0.0f;
        return guardHp / maxGuardHp;
    }

    @Override
    public String toString() {
        return "GuardSystem{guarding=" + isGuarding
                + " hp=" + guardHp + "/" + maxGuardHp
                + " shieldDepleted=" + isShieldDepleted() + "}";
    }
}
