package dev.capsulearena.combat;

import java.util.Locale;

/**
 * Source-visible original special/fatal attack families.
 *
 * <p>The first three families are selected by {@code AttackStyle=2} and
 * {@code RangeType=1/2/3} in UnitWeaponGridData. Rush is retained because the
 * original SpecialAttackBranch has an explicit {@code RangeType=8} route even
 * though the current-client key-4 table has no such row.</p>
 */
public enum SpecialAttackFamily {
    NONE("none"),
    SPECIAL_MELEE("special_melee"),
    SPECIAL_RANGED("special_ranged"),
    SPECIAL_MAP_WEAPON("special_map_weapon"),
    SPECIAL_RUSH("special_rush"),
    UNRESOLVED("unresolved");

    private final String id;

    SpecialAttackFamily(String id) {
        this.id = id;
    }

    public String getId() {
        return id;
    }

    public boolean isSpecial() {
        return this != NONE && this != UNRESOLVED;
    }

    public static SpecialAttackFamily fromId(String id) {
        if (id == null) return UNRESOLVED;
        String normalized = id.trim().toLowerCase(Locale.ROOT);
        for (SpecialAttackFamily family : values()) {
            if (family.id.equals(normalized)) return family;
        }
        return UNRESOLVED;
    }

    public static SpecialAttackFamily fromDeliveryKind(WeaponDeliveryKind kind) {
        if (kind == null) return UNRESOLVED;
        return switch (kind) {
            case SPECIAL_MELEE -> SPECIAL_MELEE;
            case SPECIAL_RANGED -> SPECIAL_RANGED;
            case SPECIAL_MAP_WEAPON -> SPECIAL_MAP_WEAPON;
            case SPECIAL_RUSH, RUSH -> SPECIAL_RUSH;
            default -> NONE;
        };
    }
}
