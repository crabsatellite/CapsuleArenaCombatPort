package dev.capsulearena.combat;

/**
 * Weapon type enum — mirrors the switch dispatch in CUnitAttackFSM::AttackBranch
 * (0x006B11F0) and SpecialAttackBranch (0x006B92A0).
 *
 * <p>In the original original binary, weapon types are stored as integer case values.
 * RANGE_ALT (5) shares the same handler branch as RANGE (2); FUNNEL_ALT (6) and
 * FUNNEL_ALT2 (7) share the funnel handler branch with FUNNEL (4).
 *
 * <p>CUnit struct: weapon type field lives inside the weapon-state sub-object at
 * CUnit+0x09D4 (m_pWeaponState).
 */
public enum WeaponType {

    // Values match original switch-case constants from AttackBranch @ 0x006B11F0
    MELEE      (1, "Melee"),
    RANGE      (2, "Range"),
    SNIPER     (3, "Sniper"),
    FUNNEL     (4, "Funnel"),
    RANGE_ALT  (5, "Range (Alt)"),    // same handler as RANGE
    FUNNEL_ALT (6, "Funnel (Alt)"),   // same handler as FUNNEL
    FUNNEL_ALT2(7, "Funnel (Alt2)"),  // same handler as FUNNEL
    RUSH       (8, "Rush");

    // -------------------------------------------------------------------------

    /** Original original integer discriminant used in AttackBranch switch. */
    public final int id;

    /** Human-readable display name (for UI / debug). */
    public final String displayName;

    WeaponType(int id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    // -------------------------------------------------------------------------
    // Classification helpers
    // -------------------------------------------------------------------------

    /**
     * Returns {@code true} for weapon types whose primary delivery mechanism is
     * close-range physical contact.  Corresponds to case 1 in AttackBranch and
     * the melee-drain factor at CUnit+0xBA0.
     */
    public boolean isMelee() {
        return this == MELEE;
    }

    /**
     * Returns {@code true} for weapon types that fire a projectile or beam and
     * draw from the range-drain factor at CUnit+0xBA4.
     *
     * <p>RANGE_ALT shares the same original code path as RANGE (both hit case 2/5
     * of the AttackBranch switch, which falls through to the same handler).
     */
    public boolean isRanged() {
        return this == RANGE || this == RANGE_ALT || this == SNIPER;
    }

    /**
     * Returns {@code true} for funnel / remote weapon types.  All three funnel
     * variants (4, 6, 7) route to FunnelShootingOutInit @ 0x006B1A70.
     */
    public boolean isFunnel() {
        return this == FUNNEL || this == FUNNEL_ALT || this == FUNNEL_ALT2;
    }

    // -------------------------------------------------------------------------
    // Lookup helper
    // -------------------------------------------------------------------------

    /**
     * Resolve a WeaponType from its raw original integer id.
     *
     * @param id raw original weapon type integer
     * @return matching WeaponType, or {@link #MELEE} as a safe default if unknown
     */
    public static WeaponType fromId(int id) {
        for (WeaponType type : values()) {
            if (type.id == id) return type;
        }
        return MELEE; // safe default -- should never occur with valid original data
    }

    public static WeaponType fromId(String id) {
        if (id == null || id.isBlank()) {
            return MELEE;
        }
        String normalized = id.trim().toLowerCase(java.util.Locale.ROOT);
        return switch (normalized) {
            case "melee", "saber", "beam_saber", "beam-saber" -> MELEE;
            case "range", "ranged", "beam", "rifle", "beam_rifle", "beam-rifle" -> RANGE;
            case "sniper", "snipe" -> SNIPER;
            case "funnel", "remote" -> FUNNEL;
            case "range_alt", "range-alt" -> RANGE_ALT;
            case "funnel_alt", "funnel-alt" -> FUNNEL_ALT;
            case "funnel_alt2", "funnel-alt2" -> FUNNEL_ALT2;
            case "rush" -> RUSH;
            default -> MELEE;
        };
    }
}
