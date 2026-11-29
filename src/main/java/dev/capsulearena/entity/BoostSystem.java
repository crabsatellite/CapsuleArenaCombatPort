package dev.capsulearena.entity;

/**
 * Server-side helper managing the unit's boost gauge mechanics.
 * <p>
 * The boost gauge is a shared resource consumed by multiple movement abilities:
 * <ul>
 *   <li><b>Dash</b> — instant cost ({@link #DASH_COST}), triggers a timed speed burst</li>
 *   <li><b>Ground Space</b> — source vertical curve; no fixed entry deduction</li>
 *   <li><b>Double Jump</b> — 25-unit gate, 15-unit cost, once per airborne period</li>
 *   <li><b>Hover</b> — continuous drain ({@link #HOVER_DRAIN_PER_SECOND}), holds altitude</li>
 *   <li><b>Flight</b> — continuous drain ({@link #FLIGHT_DRAIN_PER_SECOND}), full 3D movement</li>
 * </ul>
 * <p>
 * Regeneration occurs only while grounded and not dashing, at a rate of
 * {@link #DEFAULT_REGEN_PER_SECOND} units/sec (configurable per unit via
 * {@link #setRegenPerSecond}).
 * <p>
 * This class is primarily ticked on the server ({@code UnitEntity.serverTick()}).
 * The controlling client predicts hover, flight, and dash speed from the same
 * stable input snapshot used by {@code UnitEntity.clientTickMovement()}.
 * The server's boost gauge value is synched to the client via {@code BOOST_GAUGE}
 * synched data for HUD rendering.
 */
public class BoostSystem implements dev.capsulearena.movement.SourceGaugeRuntime.Store {

    // --- Gauge defaults (overridden per-unit by UnitDefinition) ---
    public static final float DEFAULT_MAX_BOOST = 100.0f;
    public static final float DEFAULT_REGEN_PER_SECOND = 15.0f;

    /** Static constant used for synched data default value in UnitEntity.defineSynchedData(). */
    public static final float MAX_BOOST = DEFAULT_MAX_BOOST;
    /** Current max boost capacity for this instance (may differ from MAX_BOOST after UnitDefinition applies). */
    private float maxBoost = DEFAULT_MAX_BOOST;
    /** Source booster-increase rate in gauge units per tick (= raw / 20 TPS). */
    private float regenPerTick = DEFAULT_REGEN_PER_SECOND / 20.0f;
    /** Source booster-decrease rate in gauge units per tick (= raw / 20 TPS). */
    private float drainPerTick = 20.0f / 20.0f;

    // --- Cost constants (gauge units) ---
    /** Flat boost cost to initiate a dash. */
    public static final float DASH_COST = 15.0f;
    /** Flat boost cost for a mid-air double jump. */
    public static final float DOUBLE_JUMP_COST = 15.0f;
    // --- Timing constants (in ticks, 20 ticks = 1 second) ---
    /** How long a dash lasts after activation. */
    public static final int DASH_DURATION_TICKS = 12;       // 0.6 seconds
    /** Minimum interval between consecutive dashes (starts counting from dash start). */
    public static final int DASH_COOLDOWN_TICKS = 6;        // 0.3 seconds after dash ends
    /** How long the player must hold the hover key before transitioning to flight. */
    public static final int FLIGHT_ENTRY_TICKS = 30;        // 1.5 seconds hold-to-fly

    // --- State ---
    /** Current boost fuel level (0 to maxBoost). */
    private float boostGauge;
    /** Ticks remaining in current dash burst (0 = not dashing). */
    private int dashTimer;
    /** Ticks remaining before another dash can be initiated. */
    private int dashCooldownTimer;
    /** Whether the one-per-airborne-period double jump has been consumed. */
    private boolean doubleJumpUsed;
    /** Ticks the hover key has been held continuously (resets on ground or key release). */
    private int hoverHoldTicks;
    /** Whether the entity has transitioned from hover to full flight mode. */
    private boolean inFlight;
    /** Whether the entity is currently in the hover phase (pre-flight). */
    private boolean isHovering;

    public BoostSystem() {
        this.boostGauge = maxBoost;
        this.dashTimer = 0;
        this.dashCooldownTimer = 0;
        this.doubleJumpUsed = false;
        this.hoverHoldTicks = 0;
        this.inFlight = false;
        this.isHovering = false;
    }

    /**
     * Main per-tick update. Advances all timers, processes hover/flight state
     * transitions, drains or regenerates boost as appropriate.
     * <p>
     * <b>Boost lifecycle per tick:</b>
     * <ol>
     *   <li>Decrement dash timer and cooldown</li>
     *   <li>If grounded: reset all air state (double-jump, hover, flight)</li>
     *   <li>If airborne + hover input: drain hover fuel and count toward flight entry</li>
     *   <li>If in flight: drain flight fuel (higher rate than hover)</li>
     *   <li>If grounded + not dashing: regenerate boost</li>
     *   <li>Clamp gauge to [0, maxBoost]</li>
     * </ol>
     *
     * @param onGround    whether the entity is currently on the ground
     * @param hoverInput  whether the player is holding the hover/fly key.
     *                    On the server this is inferred from the entity's NoGravity
     *                    flag (set by the client when space is held mid-air).
     * @param isInAir     whether the entity is airborne (inverse of onGround in
     *                    most cases, but passed separately for clarity)
     */
    public void tick(boolean onGround, boolean hoverInput, boolean isInAir) {
        tick(onGround, hoverInput, isInAir, false);
    }

    /**
     * Source-rate tick. Sustained boost and jump/hover flight consume the
     * per-form {@code BoosterDecrease} rate; non-consuming states restore the
     * per-form {@code BoosterIncrease} rate.
     */
    public void tick(boolean onGround, boolean hoverInput, boolean isInAir,
                     boolean sustainedBoost) {
        tick(onGround,hoverInput,isInAir,sustainedBoost,null);
    }

    /** Compatibility wrapper. The frozen budget is not a native source-phase
     * gauge contract; real unit scheduling uses separate timer/step seams. */
    public void tick(boolean onGround,boolean hoverInput,boolean isInAir,
                     boolean sustainedBoost,dev.capsulearena.movement.SourceJumpGaugeBudget sourceBudget){
        tickCompatibilityTimers(onGround,hoverInput,isInAir);
        for(int step=0;step<3;step++)advanceCompatibilityGaugeStep(hoverInput,isInAir,sustainedBoost,sourceBudget);
    }

    /** MC-only legacy hover/dash timers. Never hides source gauge writes. */
    public void tickCompatibilityTimers(boolean onGround,boolean hoverInput,boolean isInAir){
        // Dash timer countdown
        if (dashTimer > 0) {
            dashTimer--;
        }

        // Dash cooldown countdown (starts at DASH_DURATION + DASH_COOLDOWN on consumeDash)
        if (dashCooldownTimer > 0) {
            dashCooldownTimer--;
        }

        // Reset all air-related state when grounded
        if (onGround) {
            doubleJumpUsed = false;
            hoverHoldTicks = 0;
            inFlight = false;
            isHovering = false;
        }

        // ---- Hover / Flight state machine ----
        // Phases: (airborne + holding hover) -> HOVER -> (hold FLIGHT_ENTRY_TICKS) -> FLIGHT
        // Dash suppresses hover (can't hover and dash simultaneously).
        if (isInAir && hoverInput && !isDashing()) {
            if (!inFlight) {
                // HOVER phase: accumulate hold time toward flight transition
                if (boostGauge > 0) {
                    isHovering = true;
                    hoverHoldTicks++;
                    // Transition: hover -> flight after holding long enough
                    if (hoverHoldTicks >= FLIGHT_ENTRY_TICKS) {
                        inFlight = true;
                        isHovering = false;
                    }
                } else {
                    // Out of boost — cancel hover, entity falls
                    isHovering = false;
                    hoverHoldTicks = 0;
                }
            } else {
                // FLIGHT phase: sustained flight drains at a higher rate
                if (boostGauge > 0) {
                } else {
                    // Out of boost — exit flight, entity falls
                    inFlight = false;
                }
            }
        } else if (isInAir) {
            // Released hover key mid-air: cancel hover but preserve flight.
            // Once in flight mode, releasing the key does NOT exit flight on the server
            // (the client's clientHoverTicks=0 handles the actual physics exit).
            if (!inFlight) {
                isHovering = false;
                hoverHoldTicks = 0;
            }
        }

    }

    /** Existing compatibility accounting, now visibly separate from timers.
     * This is NOT 6D9090/B6/B7/Feature-gated native gauge parity. Callers must
     * replace it with those state-owned producers, not rename it as native. */
    public void advanceCompatibilityGaugeStep(boolean hoverInput,boolean isInAir,boolean sustainedBoost,
            dev.capsulearena.movement.SourceJumpGaugeBudget sourceBudget){
        advanceCompatibilityGaugeStep(hoverInput,isInAir,sustainedBoost,sourceBudget,false);
    }

    /** {@code sourceOwnsRegeneration}: this source update's Move state either ran the native
     * regeneration 0x6D9090 with every fact known or never calls it, so the compatibility
     * regeneration is skipped; drains and the Jump budget's debit are unchanged. */
    public void advanceCompatibilityGaugeStep(boolean hoverInput,boolean isInAir,boolean sustainedBoost,
            dev.capsulearena.movement.SourceJumpGaugeBudget sourceBudget,boolean sourceOwnsRegeneration){
        boolean sustainedAirUse = isInAir && hoverInput && (isHovering || inFlight);
        if (sustainedBoost) drainBoost(drainPerTick / 3f);
        if (sourceBudget != null) {
            if (sourceBudget.consumerActive()) consume(sourceBudget.debitPerSourceUpdate());
            else if (sourceBudget.regenerationAllowed() && !sourceOwnsRegeneration && !sustainedBoost)
                regenBoost(sourceBudget.regenPerSourceUpdate());
        } else if (!sustainedBoost && sustainedAirUse) {
            drainBoost(drainPerTick / 3f);
        } else if (!sustainedBoost && !isInAir && !isDashing() && !sourceOwnsRegeneration) {
            regenBoost(regenPerTick / 3f);
        }

        clampBoost();
    }

    // --- Query methods (used by UnitEntity for state decisions) ---

    /** Whether a new dash can be initiated: enough boost AND not already dashing/on cooldown. */
    public boolean canDash() {
        return boostGauge >= DASH_COST && dashTimer <= 0 && dashCooldownTimer <= 0;
    }

    /** Whether a mid-air double jump is available (once per airborne period). */
    public boolean canDoubleJump() {
        // original client 0x006D6490 gates the second jump at 25, then subtracts 15.
        return !doubleJumpUsed && boostGauge >= 25.0f;
    }

    /** Whether the entity has enough boost to begin or continue hovering. */
    public boolean canHover() {
        return boostGauge > 0;
    }

    /** Whether the entity is in active flight mode with fuel remaining. */
    public boolean canFly() {
        return inFlight && boostGauge > 0;
    }

    /** Whether a dash is currently in progress (dashTimer > 0). */
    public boolean isDashing() {
        return dashTimer > 0;
    }

    /** Whether the entity is in the hover phase (pre-flight, holding altitude). */
    public boolean isHovering() {
        return isHovering;
    }

    /** Whether the entity has transitioned to full flight mode. */
    public boolean isInFlight() {
        return inFlight;
    }

    // --- Consumption methods ---

    /** Deduct a source-owned gauge call; attack categories are not call carriers. */
    public void consume(float amount) {
        // 65CC20 stores the subtraction. The subsequent source body, not this
        // primitive, owns depletion/transition; a lower clamp loses history.
        if(!Float.isFinite(amount)||!Float.isFinite(boostGauge))
            throw new IllegalArgumentException("non-finite gauge debit");
        float next=boostGauge-amount;
        if(!Float.isFinite(next))throw new IllegalArgumentException("non-finite gauge result");
        boostGauge=next;
    }

    @Override public void zeroSourceGauge(){boostGauge=0.0f;}

    /** 671680 then 6D8F40/65CBB0: one add and immediate upper-only clamp. */
    @Override public void addSourceGaugeAndClampUpper(float amount){
        if(!Float.isFinite(amount)||!Float.isFinite(boostGauge)||!Float.isFinite(maxBoost))
            throw new IllegalArgumentException("non-finite gauge regeneration");
        float next=boostGauge+amount;
        if(next>maxBoost)next=maxBoost;
        if(!Float.isFinite(next))throw new IllegalArgumentException("non-finite gauge result");
        boostGauge=next;
    }

    /**
     * Initiates a dash. Consumes {@link #DASH_COST} boost and starts the dash timer.
     * <p>
     * The cooldown timer is set to {@code DASH_DURATION + DASH_COOLDOWN} so that:
     * <ul>
     *   <li>During the first 12 ticks (0.6s): dash is active AND cooldown is running</li>
     *   <li>During the next 6 ticks (0.3s): dash has ended, cooldown prevents another dash</li>
     * </ul>
     * This ensures a minimum interval between consecutive dashes.
     */
    public void consumeDash() {
        if (canDash()) {
            boostGauge -= DASH_COST;
            dashTimer = DASH_DURATION_TICKS;
            dashCooldownTimer = DASH_DURATION_TICKS + DASH_COOLDOWN_TICKS;
            clampBoost();
        }
    }

    /**
     * Consumes boost for a mid-air double-jump.
     */
    public void consumeDoubleJump() {
        if (canDoubleJump()) {
            boostGauge -= DOUBLE_JUMP_COST;
            doubleJumpUsed = true;
            clampBoost();
        }
    }

    /** Deduct boost for a double jump with a specified cost. */
    public void consumeDoubleJump(float cost) {
        consume(cost);
        doubleJumpUsed = true;
    }

    /**
     * Forces the entity out of flight mode (e.g., when releasing the key).
     */
    public void exitFlight() {
        inFlight = false;
        isHovering = false;
        hoverHoldTicks = 0;
    }

    // --- Gauge access ---

    public float getBoostGauge() {
        return boostGauge;
    }

    public void setBoostGauge(float value) {
        this.boostGauge = Math.max(0.0f, Math.min(maxBoost, value));
    }

    public float getMaxBoost() {
        return maxBoost;
    }

    /** Set max boost capacity (from UnitDefinition). */
    public void setMaxBoost(float max) {
        this.maxBoost = max;
        clampBoost();
    }

    /** Set regen rate in units per second (from UnitDefinition). */
    public void setRegenPerSecond(float regenPerSecond) {
        this.regenPerTick = regenPerSecond / 20.0f;
    }

    /** Set sustained source boost drain in gauge units per second. */
    public void setDrainPerSecond(float drainPerSecond) {
        this.drainPerTick = Math.max(0.0f, drainPerSecond) / 20.0f;
    }

    public float getRegenPerSecond() {
        return regenPerTick * 20.0f;
    }

    public float getDrainPerSecond() {
        return drainPerTick * 20.0f;
    }

    public float getBoostPercent() {
        return maxBoost > 0f ? boostGauge / maxBoost : 0f;
    }

    // --- Internal ---

    private void drainBoost(float amount) {
        boostGauge -= amount;
    }

    private void regenBoost(float amount) {
        boostGauge += amount;
    }

    private void clampBoost() {
        if (boostGauge < 0.0f) boostGauge = 0.0f;
        if (boostGauge > maxBoost) boostGauge = maxBoost;
    }

    /**
     * Resets the double-jump flag (called when touching ground).
     */
    public void resetAirState() {
        doubleJumpUsed = false;
        hoverHoldTicks = 0;
        inFlight = false;
        isHovering = false;
    }

    /**
     * Returns the current dash timer remaining in ticks.
     */
    public int getDashTimer() {
        return dashTimer;
    }

    /**
     * Returns the current dash cooldown remaining in ticks.
     */
    public int getDashCooldownTimer() {
        return dashCooldownTimer;
    }
}
