package dev.capsulearena.combat;

import java.util.Locale;

/** Source UnitWeaponGridData.m_nHitType (+0x6B) material/reaction family. */
public enum WeaponHitType {
    SPECIAL_OR_STATUS(0, "special_or_status"),
    MELEE_PHYSICAL(1, "melee_physical"),
    PROJECTILE_PHYSICAL(2, "projectile_physical"),
    BEAM_ENERGY(3, "beam_energy"),
    UNKNOWN(-1, "unknown");

    private final int sourceRaw;
    private final String id;

    WeaponHitType(int sourceRaw, String id) {
        this.sourceRaw = sourceRaw;
        this.id = id;
    }

    public int getSourceRaw() { return sourceRaw; }
    public String getId() { return id; }

    public static WeaponHitType fromSourceRaw(int raw) {
        for (WeaponHitType type : values()) {
            if (type.sourceRaw == raw) return type;
        }
        return UNKNOWN;
    }

    public static WeaponHitType fromId(String id) {
        if (id == null) return UNKNOWN;
        String normalized = id.trim().toLowerCase(Locale.ROOT);
        for (WeaponHitType type : values()) {
            if (type.id.equals(normalized)) return type;
        }
        return UNKNOWN;
    }
}
