package dev.capsulearena.movement;

/**
 * Immutable snapshot of player input for one Minecraft tick, consumed by {@link MovementFSM}.
 *
 * <p>Captured once per tick in {@code UnitEntity.clientTickMovement()} and passed into
 * {@link MovementFSM#tick(InputState, float)} so that the FSM never reads raw key state
 * directly. This mirrors how the original's {@code CUnitController} polls button state before
 * dispatching to the FSM.
 *
 * <h2>Axis conventions</h2>
 * <ul>
 *   <li>{@link #forward}: positive = W (forward), negative = S (backward)</li>
 *   <li>{@link #strafe}: raw Minecraft {@code xxa}; positive = A (left), negative = D (right)</li>
 * </ul>
 *
 * <h2>Boost/dash direction mapping</h2>
 * The {@link #dashDirection} field encodes the 8-directional boost direction enum from
 * original field {@code +0x1A8} (CUnitMoveFSM offset, also listed as {@code [0x6a]}):
 * <pre>
 *   0 = none
 *   1 = forward       (W held)
 *   2 = backward      (S held)
 *   3 = right         (D held)
 *   4 = left          (A held)
 *   5 = forward-right (W+D)
 *   6 = backward-right(S+D)
 *   7 = forward-left  (W+A)
 *   8 = backward-left (S+A)
 * </pre>
 * Reference: {@code MC-IMPLEMENTATION-REFERENCE.md} §1.9 (Boost Direction Enum).
 */
public final class InputState {

    // =========================================================================
    // Fields
    // =========================================================================

    /**
     * Forward/backward axis from W/S keys.
     * Range: -1.0 (full backward, S) to +1.0 (full forward, W).
     * Maps to {@code Player.zza} in Minecraft.
     */
    public final float forward;

    /**
     * Left/right strafe axis from A/D keys.
     * Range: -1.0 (D/right) to +1.0 (A/left), matching raw {@code Player.xxa}.
     */
    public final float strafe;

    /**
     * Whether the jump key (Space) is currently held.
     * Used for hover entry and double-jump detection.
     */
    public final boolean jump;

    /**
     * Whether the boost input is active this tick.
     * In the original: requires boost energy >= 10.0 ({@code 0x41200000} IEEE 754).
     * In Minecraft: source-backed double-tap WASD; sprint is not a boost fallback.
     * Reference: §1.6 boost energy threshold.
     */
    public final boolean boost;

    /**
     * Whether a quick dash input was triggered this tick.
     * In the original: single-tap + boost button combination (energy >= 15.0).
     * In Minecraft: Q (left dash) or E (right dash) edge press.
     * Reference: §1.6 dash energy threshold (15.0).
     */
    public final boolean dash;

    /**
     * Whether the guard/block input is active (right-click / designated key).
     * Maps to the original's {@code GuardStartInit} (0x00698E50) trigger condition.
     */
    public final boolean guard;

    /**
     * Directional hint for the boost or dash being requested this tick.
     * Encoded as the original boost direction enum (CUnitMoveFSM +0x1A8 / [0x6a]):
     * <pre>
     *   0 = none   1 = fwd    2 = back
     *   3 = right  4 = left
     *   5 = fwd+right  6 = back+right
     *   7 = fwd+left   8 = back+left
     * </pre>
     */
    public final int dashDirection;

    /**
     * True only on the tick when the jump key was first pressed (rising edge).
     * Used for single-tap jump vs. held-hover distinction, and for double-jump detection.
     * Must be false on all subsequent ticks while jump remains held.
     */
    public final boolean jumpEdge;

    // =========================================================================
    // Constructor
    // =========================================================================

    /**
     * Constructs a fully-specified input snapshot.
     *
     * @param forward       W/S axis, -1 to +1
     * @param strafe        raw Minecraft A/D axis, D=-1 and A=+1
     * @param jump          jump key held
     * @param boost         boost input active
     * @param dash          quick dash triggered
     * @param guard         guard/block input active
     * @param dashDirection original direction enum (0–8)
     * @param jumpEdge      true only on the first tick of a new jump press
     */
    public InputState(float forward, float strafe,
                      boolean jump, boolean boost, boolean dash, boolean guard,
                      int dashDirection, boolean jumpEdge) {
        this.forward = forward;
        this.strafe = strafe;
        this.jump = jump;
        this.boost = boost;
        this.dash = dash;
        this.guard = guard;
        this.dashDirection = dashDirection;
        this.jumpEdge = jumpEdge;
    }

    // =========================================================================
    // Factory helpers
    // =========================================================================

    /**
     * Neutral input snapshot: no keys pressed, no movement.
     * Used when no rider is present so each tick still supplies a stable InputState.
     */
    public static final InputState NEUTRAL =
            new InputState(0f, 0f, false, false, false, false, 0, false);

    /** Adapt the source command direction to MC's axis convention, not its
     * opposed-key cancellation. RunUpdate 006DE800 passes the command direction
     * to 006D79F0. The latter normalizes diagonals and applies backward 0.8;
     * leave those operations to the integrator, not this input snapshot. */
    public static InputState fromSourceDirection(int direction, boolean jump, boolean boost,
                                                 boolean dash, boolean guard, boolean jumpEdge) {
        if (direction < 0 || direction > 8)
            throw new IllegalArgumentException("Invalid source movement direction: " + direction);
        float forward = switch (direction) { case 1, 5, 7 -> 1f; case 2, 6, 8 -> -1f; default -> 0f; };
        float strafe = switch (direction) { case 3, 5, 6 -> -1f; case 4, 7, 8 -> 1f; default -> 0f; };
        return new InputState(forward, strafe, jump, boost, dash, guard, direction, jumpEdge);
    }

    /**
     * Computes the original boost direction enum (0–8) from raw forward/strafe axis values.
     *
     * <p>Replicates the direction encoding stored in CUnitMoveFSM at offset {@code +0x1A8}
     * ([0x6a] in dword-array notation). Diagonal directions (5–8) are assigned when both
     * axes are non-zero.
     *
     * @param forward  W/S axis (-1 to +1)
     * @param strafe   source right-positive axis, D=+1 and A=-1 (negate raw MC xxa)
     * @param deadzone absolute axis value below which input is ignored (typically 0.1f)
     * @return original direction enum value 0–8
     */
    public static int computeDashDirection(float forward, float strafe, float deadzone) {
        boolean fwd  = forward  >  deadzone;
        boolean back = forward  < -deadzone;
        boolean rgt  = strafe   >  deadzone;
        boolean lft  = strafe   < -deadzone;

        if (fwd  && rgt)  return 5; // forward-right diagonal
        if (back && rgt)  return 6; // backward-right diagonal
        if (fwd  && lft)  return 7; // forward-left diagonal
        if (back && lft)  return 8; // backward-left diagonal
        if (fwd)          return 1; // forward
        if (back)         return 2; // backward
        if (rgt)          return 3; // right
        if (lft)          return 4; // left
        return 0;                   // none
    }

    /**
     * Returns {@code true} if any movement axis exceeds the dead-zone threshold.
     *
     * @param deadzone axis dead-zone (typically 0.1f)
     */
    public boolean isMoving(float deadzone) {
        return Math.abs(forward) > deadzone || Math.abs(strafe) > deadzone;
    }

    /** Returns {@code true} if any directional input is non-zero (dead-zone = 0.05f). */
    public boolean isMoving() {
        return isMoving(0.05f);
    }

    // =========================================================================
    // Object overrides
    // =========================================================================

    @Override
    public String toString() {
        return "InputState{fwd=" + forward + " str=" + strafe
                + " jump=" + jump + " boost=" + boost + " dash=" + dash
                + " guard=" + guard + " dir=" + dashDirection + " jumpEdge=" + jumpEdge + "}";
    }
}
