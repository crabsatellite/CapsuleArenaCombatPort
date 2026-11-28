package dev.capsulearena.combat;

/** Exact current-client damage-resistance order from original client 0x006749A0. */
public final class HitMaterialResistanceRuntime {
    private HitMaterialResistanceRuntime() {}

    public static float resolveMultiplier(
            SourceUnitSkillModifier.Resolved resistance,
            WeaponHitType hitType,
            WeaponType weaponType,
            int beamPierceRateRaw) {
        float result = 1.0f;
        if (hitType == WeaponHitType.BEAM_ENERGY) {
            float beam = resistance.beamHitMultiplier();
            if (beamPierceRateRaw > 0 && beam != 1.0f) {
                float pierce = Math.clamp(beamPierceRateRaw, 0, 100) * 0.01f;
                beam = beam + pierce * (1.0f - beam);
            }
            result *= beam;
        } else if (hitType == WeaponHitType.PROJECTILE_PHYSICAL) {
            result *= resistance.projectileHitMultiplier();
        }

        result *= resistance.globalDamageMultiplier();
        result *= switch (weaponType) {
            case MELEE, RANGE_ALT -> resistance.meleeDeliveryMultiplier();
            case RANGE -> resistance.rangedDeliveryMultiplier();
            case SNIPER -> resistance.sniperDeliveryMultiplier();
            default -> 1.0f;
        };
        return result;
    }
}
