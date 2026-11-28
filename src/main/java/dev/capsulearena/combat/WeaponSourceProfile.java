package dev.capsulearena.combat;

import java.util.Map;
import java.util.List;

/** Literal 0012.gdt runtime fields carried intact through the Minecraft weapon slot. */
public record WeaponSourceProfile(
        int attackStyleRaw,
        int rangeTypeRaw,
        int speedRateRaw,
        int rangeRaw,
        int extraAttackTypeRaw,
        int specialFeatureId,
        String meleeTrackingStartAction,
        String meleeTrackingLoopAction,
        float meleeTrackingFactorRaw,
        float attackSpeedRate,
        int reloadThresholdRaw,
        int knockbackRaw,
        int cooldownRaw,
        int hurtTypeRaw,
        int stunBaseRaw,
        int stunFinalRaw,
        int pierce,
        int pierceRate,
        int movingShot,
        float collisionWidthRaw,
        float collisionHeightRaw,
        float collisionRadiusRaw,
        String meleeCollisionNodeNames,
        String muzzleEffectPath,
        String impactEffectPath,
        String soundPath,
        String secondarySoundPath,
        String rangedScriptFunction,
        String specialRangedScriptFunction,
        int projectileInitRaw,
        String projectileInitFunction,
        String projectileInitializerScript,
        Map<String, Double> projectileInitializerParameters,
        String projectileModelPath,
        float projectileScaleRaw,
        String weaponHudTexturePath,
        String weaponHudSelectedTexturePath,
        String projectileTexturePath,
        float projectileVisualScaleRaw,
        int projectileVisualLifetimeMsRaw,
        int projectileVisualFlag42Raw,
        int projectileVisualFlag43Raw,
        String projectileTrailTexturePath,
        float projectileTrailSizeRaw,
        List<String> actorNodes,
        String actorNodeStatus,
        ProjectileSubWeaponProfile projectileSubWeapon,
        String claimStatus) {

    public static final WeaponSourceProfile UNRESOLVED = new WeaponSourceProfile(
            0, 0, 0, 0, 0, 0, "", "", 0.0f, 0.0f, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            0.0f, 0.0f, 0.0f, "", "", "", "", "", "", "", 0, "", "", Map.of(),
            "", 1.0f, "", "", "",
            0.0f, 0, 0, 0, "", 0.0f,
            List.of(), "not-applicable",
            ProjectileSubWeaponProfile.UNRESOLVED,
            "reverse-engineering-required");

    public WeaponSourceProfile {
        meleeTrackingStartAction = meleeTrackingStartAction != null
                ? meleeTrackingStartAction : "";
        meleeTrackingLoopAction = meleeTrackingLoopAction != null
                ? meleeTrackingLoopAction : "";
        meleeCollisionNodeNames = meleeCollisionNodeNames != null
                ? meleeCollisionNodeNames : "";
        muzzleEffectPath = muzzleEffectPath != null ? muzzleEffectPath : "";
        impactEffectPath = impactEffectPath != null ? impactEffectPath : "";
        soundPath = soundPath != null ? soundPath : "";
        secondarySoundPath = secondarySoundPath != null ? secondarySoundPath : "";
        rangedScriptFunction = rangedScriptFunction != null ? rangedScriptFunction : "";
        specialRangedScriptFunction = specialRangedScriptFunction != null
                ? specialRangedScriptFunction : "";
        projectileInitFunction = projectileInitFunction != null ? projectileInitFunction : "";
        projectileInitializerScript = projectileInitializerScript != null
                ? projectileInitializerScript : "";
        projectileInitializerParameters = projectileInitializerParameters != null
                ? Map.copyOf(projectileInitializerParameters) : Map.of();
        projectileModelPath = projectileModelPath != null ? projectileModelPath : "";
        weaponHudTexturePath = weaponHudTexturePath != null ? weaponHudTexturePath : "";
        weaponHudSelectedTexturePath = weaponHudSelectedTexturePath != null
                ? weaponHudSelectedTexturePath : "";
        projectileTexturePath = projectileTexturePath != null ? projectileTexturePath : "";
        projectileTrailTexturePath = projectileTrailTexturePath != null
                ? projectileTrailTexturePath : "";
        actorNodes = actorNodes != null ? List.copyOf(actorNodes) : List.of();
        actorNodeStatus = actorNodeStatus != null ? actorNodeStatus : "not-applicable";
        projectileSubWeapon = projectileSubWeapon != null
                ? projectileSubWeapon : ProjectileSubWeaponProfile.UNRESOLVED;
        claimStatus = claimStatus != null ? claimStatus : "reverse-engineering-required";
    }
}
