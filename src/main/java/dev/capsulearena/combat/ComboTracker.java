package dev.capsulearena.combat;

/**
 * Melee combo chain state — port of the combo-index logic in CUnitAttackFSM.
 *
 * <p>The combo index is stored at CUnitAttackFSM+0x0968 in the original binary
 * (53C1D0/53C1E0/A7CA90). +0x0240 is the active weapon slot, not this counter.
 * The source weapon GridData supplies a one-to-five entry attack-action array
 * (0012.gdt {@code maxCombo} at +0x260 and names from +0x261). The runtime
 * exposes those entries through canonical {@code stayN} tokens:
 * <ul>
 *   <li>index 0 → {@code stay1}  (first hit)</li>
 *   <li>index 1 → {@code stay2}  (second hit)</li>
 *   <li>index 2 → {@code stay3}  (third hit)</li>
 *   <li>index 3 → {@code stay4}</li>
 *   <li>index 4 → {@code stay5}</li>
 * </ul>
 *
 * <p>The "stay" part of the name is the original term for a grounded (non-dash)
 * attack.  Dash-initiated combos use {@code atk01_dash01}, etc., which are
 * handled separately through the dash entry in {@link WeaponSlot#getAnimationId}.
 *
 * <p>This class deliberately does not own a Minecraft-tick combo window.
 * PlayerMeleeUpdate/BaseMeleeUpdate own continuation admission through the
 * source action receipt state ({@code message2}, terminal handle and the
 * 20-source-update {@code +0x218} window).  Once that state admits a link, this
 * class performs only the source combo-index mutation.
 */
public class ComboTracker {

    // -------------------------------------------------------------------------
    // Animation suffix mapping (index → canonical runtime token)
    // -------------------------------------------------------------------------

    private static final int SOURCE_MAX_COMBO = 5;

    // -------------------------------------------------------------------------
    // State
    // -------------------------------------------------------------------------

    /**
     * Current position in the source-declared combo chain (0-4).
     * Capped by {@code comboMax - 1} (sourced from {@link WeaponSlot#comboMax}).
     * CUnitAttackFSM+0x0240.
     */
    private int currentCombo;

    /** Fresh trackers point at the first source action. */
    public ComboTracker() {
        currentCombo = 0;
    }

    // -------------------------------------------------------------------------
    // State transitions
    // -------------------------------------------------------------------------

    /** Start a newly admitted melee chain at source action {@code stay1}. */
    public int beginChain(int comboMax) {
        requireComboMax(comboMax);
        currentCombo = 0;
        return currentCombo;
    }

    /**
     * Advance after PlayerMeleeUpdate/BaseMeleeUpdate admitted a continuation.
     * Timing, message and pending-slot checks must already have succeeded.
     */
    public int continueFromSourceReceipt(int comboMax) {
        requireComboMax(comboMax);
        if (currentCombo >= comboMax - 1) {
            throw new IllegalStateException(
                    "source continuation attempted after final combo action");
        }
        currentCombo++;
        return currentCombo;
    }

    private static void requireComboMax(int comboMax) {
        if (comboMax <= 0 || comboMax > SOURCE_MAX_COMBO) {
            throw new IllegalArgumentException("comboMax out of source range: " + comboMax);
        }
    }

    /**
     * Reset the combo chain back to the first hit unconditionally.
     * Called on knockdown, an explicit guard-ending reaction, entering any non-melee attack state,
     * or whenever the FSM exits the melee-attack state.
     */
    public void reset() {
        currentCombo = 0;
    }

    // -------------------------------------------------------------------------
    // Query
    // -------------------------------------------------------------------------

    /**
     * Returns the original animation suffix string for the current combo index.
     *
     * <p>The generated weapon slot binds each token to the literal action name
     * stored in the source weapon record, so the token number is not assumed to
     * equal an OBS {@code atkNN} group number.
     *
     * @return animation suffix string (never {@code null})
     */
    public String getAnimationSuffix() {
        int safeIndex = Math.max(0, Math.min(currentCombo, SOURCE_MAX_COMBO - 1));
        return "stay" + (safeIndex + 1);
    }

    public int getCurrentCombo() { return currentCombo; }

    @Override
    public String toString() {
        return "ComboTracker{combo=" + currentCombo + "}";
    }
}
