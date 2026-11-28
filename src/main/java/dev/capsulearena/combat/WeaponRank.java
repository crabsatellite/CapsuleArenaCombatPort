package dev.capsulearena.combat;

/**
 * Weapon rank enum — maps to the rank-multiplier table inside
 * CUnit::ConsumeBoostGauge (see CUnitAttackFSM @ chunk_013.c).
 *
 * <p>Three ranks exist in the original: C (ordinal 0), B (ordinal 1), A (ordinal 2).
 * The boost-cost relationship is intentionally inverse between melee and
 * special attacks:
 * <ul>
 *   <li>C rank = cheap melee, expensive special (good for melee specialists)</li>
 *   <li>A rank = expensive melee, cheap special (good for special-attack specialists)</li>
 *   <li>Range cost is always flat — rank has no effect (see {@link BoostCostCalculator})</li>
 * </ul>
 *
 * <p>Reference constants from MC-IMPLEMENTATION-REFERENCE.md §2.3 and §6.
 */
public enum WeaponRank {

    // ordinal, meleeMultiplier, rangeMultiplier, specialMultiplier
    // Range multiplier is retained here as documentation; the actual formula
    // always uses the flat 15.0 constant regardless of rank.
    C(0, 1.25f, 1.0f, 1.75f),
    B(1, 1.50f, 1.0f, 1.50f),
    A(2, 1.75f, 1.0f, 1.25f);

    // -------------------------------------------------------------------------

    /** Raw ordinal matching original rank storage (0 = C, 1 = B, 2 = A). */
    public final int ordinalId;

    /**
     * Boost-cost multiplier applied to melee attacks.
     * C rank (1.25) is cheapest; A rank (1.75) is most expensive.
     * From ConsumeBoostGauge melee branch — float array at the call site.
     */
    public final float meleeMultiplier;

    /**
     * Retained for completeness.  Range attacks use a flat formula and do NOT
     * use this field — see {@link BoostCostCalculator#rangeCost}.
     */
    public final float rangeMultiplier;

    /**
     * Boost-cost multiplier applied to special attacks (inverse of melee).
     * C rank (1.75) is most expensive; A rank (1.25) is cheapest.
     */
    public final float specialMultiplier;

    WeaponRank(int ordinalId, float meleeMultiplier, float rangeMultiplier, float specialMultiplier) {
        this.ordinalId = ordinalId;
        this.meleeMultiplier = meleeMultiplier;
        this.rangeMultiplier = rangeMultiplier;
        this.specialMultiplier = specialMultiplier;
    }

    // -------------------------------------------------------------------------
    // Lookup helper
    // -------------------------------------------------------------------------

    /**
     * Resolve a WeaponRank from its raw original ordinal id (0, 1, or 2).
     * <p>
     * the original's ConsumeBoostGauge (chunk_013.c:792-793) returns early (zero cost)
     * for any rank value outside {0, 1, 2}. We return {@code null} for unknown
     * IDs so callers can replicate this bail-out behavior.
     *
     * @param id raw ordinal (0=C, 1=B, 2=A)
     * @return matching WeaponRank, or {@code null} if ID is not valid
     */
    public static WeaponRank fromId(int id) {
        for (WeaponRank rank : values()) {
            if (rank.ordinalId == id) return rank;
        }
        return null; // unknown rank → caller should bail (zero boost cost)
    }

    public static WeaponRank fromId(String id) {
        if (id == null || id.isBlank()) {
            return C;
        }
        String normalized = id.trim().toUpperCase(java.util.Locale.ROOT);
        for (WeaponRank rank : values()) {
            if (rank.name().equals(normalized)) {
                return rank;
            }
        }
        return C;
    }
}
