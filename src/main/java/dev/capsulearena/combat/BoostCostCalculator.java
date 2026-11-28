package dev.capsulearena.combat;

/**
 * Compatibility-only arithmetic, NOT a source-authoritative gameplay port.
 * The historical interpretation documented below was disproved: 00671D40's
 * flags are Move continuous / Move dash entry / Jump continuous; unitSpec+136
 * is MasteredWeaponType, not WeaponRank. No live attack may use these methods.
 * Historical formula names are retained for isolated compatibility callers.
 *
 * <p>All three methods follow the same general formula:
 * <pre>
 *   boostCost = (1.0 - drainFactor) * baseCost * rankMultiplier
 * </pre>
 *
 * Where:
 * <ul>
 *   <li>{@code drainFactor} is a per-unit discount stored in CUnit at offsets
 *       +0xBA0 (melee), +0xBA4 (range), +0xBA8 (special).  A higher value
 *       makes the action cheaper (drain → 1.0 means free).</li>
 *   <li>{@code baseCost} is the unit's base boost cost multiplier at CUnit+0xC10.</li>
 *   <li>{@code rankMultiplier} comes from the weapon rank and attack type; see
 *       {@link WeaponRank} for the constant table.</li>
 * </ul>
 *
 * <p>Range attacks are a special case: they ignore {@code baseCost} and
 * {@code rankMultiplier} entirely.  The formula becomes:
 * <pre>
 *   rangeCost = (1.0 - rangeDrainFactor) * 15.0
 * </pre>
 * where 15.0 is the hard-coded range base cost constant in the original
 * (see MC-IMPLEMENTATION-REFERENCE.md §6, "Range base cost").
 *
 * <p>No instances — all methods are static.
 */
@Deprecated(forRemoval = true)
public final class BoostCostCalculator {

    /** Hard-coded flat cost for range attacks (original: 0x41700000 as IEEE 754 = 15.0f). */
    public static final float RANGE_BASE_COST = 15.0f;

    private BoostCostCalculator() {}

    // -------------------------------------------------------------------------
    // Core formulas
    // -------------------------------------------------------------------------

    /**
     * Compute boost cost for a melee attack.
     *
     * <p>Source: ConsumeBoostGauge melee branch, CUnit+0xBA0 drain field.
     *
     * @param drainFactor unit-specific melee discount [0.0, 1.0]; from CUnit+0xBA0
     * @param baseCost    unit's base boost cost multiplier; from CUnit+0xC10
     * @param rank        weapon rank — determines {@link WeaponRank#meleeMultiplier}
     * @return boost energy to consume (always >= 0)
     */
    public static float meleeCost(float drainFactor, float baseCost, WeaponRank rank) {
        // boostCost = (1.0 - drainFactor) * baseCost * rank.meleeMultiplier
        float cost = (1.0f - drainFactor) * baseCost * rank.meleeMultiplier;
        return Math.max(0.0f, cost);
    }

    /**
     * Compute boost cost for a ranged attack.
     *
     * <p>Source: ConsumeBoostGauge range branch, CUnit+0xBA4 drain field.
     * Unlike melee and special, range cost is flat — rank and baseCost are
     * both ignored.  This is a deliberate original design choice to make range
     * spam consistently expensive regardless of weapon configuration.
     *
     * @param drainFactor unit-specific range discount [0.0, 1.0]; from CUnit+0xBA4
     * @return boost energy to consume (always >= 0)
     */
    public static float rangeCost(float drainFactor) {
        // rangeCost = (1.0 - drainFactor) * 15.0  (flat, no rank scaling)
        float cost = (1.0f - drainFactor) * RANGE_BASE_COST;
        return Math.max(0.0f, cost);
    }

    /**
     * Compute boost cost for a special/heavy attack.
     *
     * <p>Source: ConsumeBoostGauge special branch, CUnit+0xBA8 drain field.
     * Uses {@link WeaponRank#specialMultiplier}, which is the inverse of the
     * melee multiplier (C rank = most expensive special, A rank = cheapest).
     *
     * @param drainFactor unit-specific special discount [0.0, 1.0]; from CUnit+0xBA8
     * @param baseCost    unit's base boost cost multiplier; from CUnit+0xC10
     * @param rank        weapon rank — determines {@link WeaponRank#specialMultiplier}
     * @return boost energy to consume (always >= 0)
     */
    public static float specialCost(float drainFactor, float baseCost, WeaponRank rank) {
        // boostCost = (1.0 - drainFactor) * baseCost * rank.specialMultiplier
        float cost = (1.0f - drainFactor) * baseCost * rank.specialMultiplier;
        return Math.max(0.0f, cost);
    }

    // -------------------------------------------------------------------------
    // Convenience overload — derives drain factors from a WeaponSlot
    // -------------------------------------------------------------------------

    /**
     * Compute the boost cost for a specific weapon slot and attack category,
     * given the unit's global drain factors and base cost.
     *
     * <p>This is the primary entry point used by {@link AttackFSM#consumeBoost}.
     *
     * <p>the original's ConsumeBoostGauge routes by the ATTACK CATEGORY (isMeleeAttack,
     * isRangeAttack, isSpecialAttack), NOT by the weapon type. A special melee
     * attack uses specialCost even though the weapon is a melee weapon.
     *
     * @param slot             the weapon slot being fired (for rank lookup)
     * @param meleeDrain       CUnit+0xBA0
     * @param rangeDrain       CUnit+0xBA4
     * @param specialDrain     CUnit+0xBA8
     * @param baseCost         CUnit+0xC10
     * @param attackCategory   the category of the current attack state
     * @return boost energy to consume
     */
    public static float computeCost(
            WeaponSlot slot,
            float meleeDrain,
            float rangeDrain,
            float specialDrain,
            float baseCost,
            AttackState.Category attackCategory) {
        // original bail-out: unknown rank → zero boost cost (chunk_013.c:792-793)
        if (slot.weaponRank == null) return 0f;
        return switch (attackCategory) {
            case MELEE   -> meleeCost(meleeDrain, baseCost, slot.weaponRank);
            case RANGED  -> rangeCost(rangeDrain);
            case SPECIAL -> specialCost(specialDrain, baseCost, slot.weaponRank);
            case SNIPER  -> rangeCost(rangeDrain); // sniping uses range drain
            case FUNNEL  -> specialCost(specialDrain, baseCost, slot.weaponRank);
            // GUARD, HIT_REACTION, UTILITY, NEUTRAL: no boost cost
            default      -> 0f;
        };
    }
}
