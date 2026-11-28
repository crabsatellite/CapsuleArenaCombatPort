package dev.capsulearena.combat;

/** Server-authoritative phases shared by all special-attack runtime templates. */
public enum SpecialAttackPhase {
    IDLE,
    ACQUIRE_TARGET,
    APPROACH,
    PROJECTILE_RELEASE,
    IMPACT_CONTROL_LOCK,
    CINEMATIC,
    MAP_WEAPON_WINDUP,
    MAP_WEAPON_COMBO,
    MAP_WEAPON_VOLUME,
    RUSH_PREPARE,
    RUSHING,
    RUSH_IMPACT,
    RECOVERY
}
