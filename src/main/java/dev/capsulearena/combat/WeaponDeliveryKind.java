package dev.capsulearena.combat;

import java.util.Locale;

/** Source-derived delivery family compiled from weapon class, type, hit material, speed, ammo, and cadence. */
public enum WeaponDeliveryKind {
    MELEE("melee"),
    BEAM("beam"),
    RAPID_BEAM("rapid_beam"),
    RAPID_BALLISTIC("rapid_ballistic"),
    /** Current-client factory type 0x15 CMissile: fixed-direction, no-gravity flight. */
    LINEAR_UNGUIDED_PROJECTILE("linear_unguided_projectile"),
    HOMING_MISSILE("homing_missile"),
    SCRIPTED_MISSILE("scripted_missile"),
    SPLIT_MISSILE("split_missile"),
    BOOMERANG_HOMING("boomerang_homing"),
    CHAIN_ARM("chain_arm"),
    PHYSICAL_RANGED("physical_ranged"),
    SNIPER_BEAM("sniper_beam"),
    SNIPER_PHYSICAL("sniper_physical"),
    FUNNEL("funnel"),
    REMOTE_MELEE("remote_melee"),
    THROWN_MELEE("thrown_melee"),
    STATUS_PROJECTILE("status_projectile"),
    /** Combo-zero UnitWeaponGridData+0x84 creates a self status object, not a projectile. */
    WEAPON_STATUS_FEATURE("weapon_status_feature"),
    /** Zero-damage utility whose OBS owner-axis events move the firing unit. */
    WEAPON_ACTION_MOTION("weapon_action_motion"),
    SPECIAL_MELEE("special_melee"),
    SPECIAL_RANGED("special_ranged"),
    SPECIAL_MAP_WEAPON("special_map_weapon"),
    SPECIAL_RUSH("special_rush"),
    RUSH("rush"),
    UNRESOLVED("unresolved");

    private final String id;

    WeaponDeliveryKind(String id) {
        this.id = id;
    }

    public String getId() { return id; }

    /** The initializer name alone does not distinguish linear and homing flight. */
    public boolean requiresNamedMissileFactory() {
        return this == BOOMERANG_HOMING || this == CHAIN_ARM;
    }


    /** Families whose source initializer/name identifies a target-seeking flight phase. */
    public boolean seeksTarget() {
        return this == HOMING_MISSILE || this == SPLIT_MISSILE || this == BOOMERANG_HOMING
                || this == CHAIN_ARM || this == FUNNEL || this == REMOTE_MELEE;
    }

    /** A family name is not authority to install an owner-return state. CFang has its own FSM. */
    public boolean returnsToOwner() {
        return false;
    }

    public static WeaponDeliveryKind fromId(String id) {
        if (id == null) return UNRESOLVED;
        String normalized = id.trim().toLowerCase(Locale.ROOT);
        for (WeaponDeliveryKind kind : values()) {
            if (kind.id.equals(normalized)) return kind;
        }
        return UNRESOLVED;
    }
}
