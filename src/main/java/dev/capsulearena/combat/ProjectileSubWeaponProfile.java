package dev.capsulearena.combat;

import java.util.Map;

/** Literal source profile for a projectile created by another weapon initializer. */
public record ProjectileSubWeaponProfile(
        int weaponId,
        int attackStyleRaw,
        int rangeTypeRaw,
        int damageRaw,
        int speedRateRaw,
        int rangeRaw,
        int knockbackRaw,
        int hurtTypeRaw,
        int stunBaseRaw,
        int stunFinalRaw,
        WeaponHitType hitType,
        WeaponDeliveryKind deliveryKind,
        float collisionWidthRaw,
        float collisionHeightRaw,
        float collisionRadiusRaw,
        String muzzleEffectPath,
        String impactEffectPath,
        String projectileInitFunction,
        String projectileInitializerScript,
        Map<String, Double> projectileInitializerParameters,
        String projectileModelPath,
        float projectileScaleRaw,
        String projectileTexturePath,
        float projectileVisualScaleRaw,
        int projectileVisualLifetimeMsRaw,
        int projectileVisualFlag42Raw,
        int projectileVisualFlag43Raw,
        String projectileTrailTexturePath,
        float projectileTrailSizeRaw,
        String claimStatus) {

    public static final ProjectileSubWeaponProfile UNRESOLVED =
            new ProjectileSubWeaponProfile(
                    -1, 0, 0, 0, 0, 0, 0, 0, 0, 0, WeaponHitType.UNKNOWN,
                    WeaponDeliveryKind.UNRESOLVED, 0.0f, 0.0f,
                    0.0f, "", "", "", "", Map.of(), "", 1.0f, "",
                    0.0f, 0, 0, 0, "", 0.0f,
                    "reverse-engineering-required");

    public ProjectileSubWeaponProfile {
        hitType = hitType != null ? hitType : WeaponHitType.UNKNOWN;
        deliveryKind = deliveryKind != null ? deliveryKind : WeaponDeliveryKind.UNRESOLVED;
        muzzleEffectPath = muzzleEffectPath != null ? muzzleEffectPath : "";
        impactEffectPath = impactEffectPath != null ? impactEffectPath : "";
        projectileInitFunction = projectileInitFunction != null ? projectileInitFunction : "";
        projectileInitializerScript = projectileInitializerScript != null
                ? projectileInitializerScript : "";
        projectileInitializerParameters = projectileInitializerParameters != null
                ? Map.copyOf(projectileInitializerParameters) : Map.of();
        projectileModelPath = projectileModelPath != null ? projectileModelPath : "";
        projectileTexturePath = projectileTexturePath != null ? projectileTexturePath : "";
        projectileTrailTexturePath = projectileTrailTexturePath != null
                ? projectileTrailTexturePath : "";
        claimStatus = claimStatus != null ? claimStatus : "reverse-engineering-required";
    }

    public boolean isResolved() {
        return weaponId > 0 && deliveryKind != WeaponDeliveryKind.UNRESOLVED;
    }
}
