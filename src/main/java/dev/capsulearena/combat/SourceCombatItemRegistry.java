package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Current-client 0064.gdt combat-item profiles, separate from unit weapons. */
public final class SourceCombatItemRegistry {
    public static final int ITEM_ACTION_SLOT = 4;
    public static final int PHYSICAL_ITEM_SELECT_ACTION = 18;
    public static final int PHYSICAL_ITEM_SHORTCUT_ACTION = 8;
    private static final String RESOURCE =
            ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/combat-items.json");
    private static final Map<Integer, Profile> PROFILES = new LinkedHashMap<>();
    private static final Map<Integer, Profile> STATUS_PROFILES = new LinkedHashMap<>();
    private static final Map<Integer, UseWeaponProfile> USE_WEAPONS = new LinkedHashMap<>();
    private static boolean loaded;

    private SourceCombatItemRegistry() {}

    private static synchronized void ensureLoaded() {
        if (loaded) return;
        try (InputStream stream = dev.capsulearena.content.PrivateContentStreams.open(RESOURCE)) {
            if (stream == null) throw new IllegalStateException(
                    "missing bundled combat-item registry");
            install(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "failed to load bundled combat-item registry", exception);
        }
    }

    static synchronized void install(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (root.get("schemaVersion").getAsInt() != 1) {
            throw new IllegalArgumentException("unsupported combat-item schema");
        }
        Map<Integer, Profile> parsed = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry
                : root.getAsJsonObject("items").entrySet()) {
            JsonObject value = entry.getValue().getAsJsonObject();
            int itemId = value.get("itemId").getAsInt();
            if (itemId != Integer.parseInt(entry.getKey())) {
                throw new IllegalArgumentException("combat-item identity drift");
            }
            Profile profile = parseProfile(value);
            if (profile.durationSourceUpdates() < 0
                    || profile.useTypeRaw() < 0 || profile.useTargetRaw() < 0) {
                throw new IllegalArgumentException("invalid combat-item profile " + itemId);
            }
            parsed.put(itemId, profile);
        }
        if (parsed.size() != root.get("itemCount").getAsInt()) {
            throw new IllegalArgumentException("combat-item profile count drift");
        }
        Map<Integer, Profile> parsedStatuses = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry
                : root.getAsJsonObject("statusProfiles").entrySet()) {
            JsonObject value = entry.getValue().getAsJsonObject();
            int itemId = value.get("itemId").getAsInt();
            if (itemId != Integer.parseInt(entry.getKey())) {
                throw new IllegalArgumentException("status profile identity drift");
            }
            Profile profile = parseProfile(value);
            if (!profile.sourceWeaponSpecialFeatureConsumed()
                    && profile.runtimeStatus().contains("weapon-special-feature")) {
                throw new IllegalArgumentException(
                        "invalid weapon status runtime profile " + itemId);
            }
            parsedStatuses.put(itemId, profile);
        }
        if (parsedStatuses.size() != root.get("statusProfileCount").getAsInt()) {
            throw new IllegalArgumentException("status profile count drift");
        }
        Map<Integer, UseWeaponProfile> parsedWeapons = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry
                : root.getAsJsonObject("useWeapons").entrySet()) {
            JsonObject value = entry.getValue().getAsJsonObject();
            int weaponId = value.get("weaponId").getAsInt();
            if (weaponId != Integer.parseInt(entry.getKey())) {
                throw new IllegalArgumentException("combat-item weapon identity drift");
            }
            JsonObject fields = value.getAsJsonObject("sourceFields");
            JsonObject client = value.has("clientProjectile")
                    && value.get("clientProjectile").isJsonObject()
                    ? value.getAsJsonObject("clientProjectile") : null;
            parsedWeapons.put(weaponId, new UseWeaponProfile(
                    weaponId,
                    fields.get("WeaponName").getAsString(),
                    fields.get("AttackSpeed").getAsFloat(),
                    fields.get("AttackStyle").getAsInt(),
                    fields.get("BulletRemain").getAsInt(),
                    fields.get("CoolTime").getAsInt(),
                    fields.get("DamageSize").getAsInt(),
                    fields.get("ExtraAttackType").getAsInt(),
                    fields.get("FunnelID").getAsInt(),
                    fields.get("HitType").getAsInt(),
                    fields.get("MaxCombo").getAsInt(),
                    fields.get("MovingShot").getAsInt(),
                    fields.get("Pierce").getAsInt(),
                    fields.get("PierceRate").getAsInt(),
                    fields.get("PushDist").getAsInt(),
                    fields.get("PushType").getAsInt(),
                    fields.get("RangeSize").getAsInt(),
                    fields.get("RangeType").getAsInt(),
                    fields.get("ReloadTime").getAsInt(),
                    fields.get("SpecialFeature").getAsInt(),
                    fields.get("SpeedRate").getAsInt(),
                    fields.get("StunBase").getAsInt(),
                    fields.get("StunFinal").getAsInt(),
                    parseProjectileProfile(client),
                    client != null && client.has("projectileSubWeapon")
                            && client.get("projectileSubWeapon").isJsonObject()
                            ? parseProjectileProfile(
                                    client.getAsJsonObject("projectileSubWeapon"))
                            : ProjectileSubWeaponProfile.UNRESOLVED,
                    parseSplitDeployment(client),
                    value.get("claimStatus").getAsString()));
        }
        if (parsedWeapons.size() != root.get("useWeaponCount").getAsInt()) {
            throw new IllegalArgumentException("combat-item use-weapon count drift");
        }
        for (Profile profile : parsed.values()) {
            if (profile.useWeaponId() > 0
                    && !parsedWeapons.containsKey(profile.useWeaponId())) {
                throw new IllegalArgumentException(
                        "missing combat-item use weapon " + profile.useWeaponId());
            }
        }
        PROFILES.clear();
        PROFILES.putAll(parsed);
        STATUS_PROFILES.clear();
        STATUS_PROFILES.putAll(parsedStatuses);
        USE_WEAPONS.clear();
        USE_WEAPONS.putAll(parsedWeapons);
        loaded = true;
    }

    private static Profile parseProfile(JsonObject value) {
        int itemId = value.get("itemId").getAsInt();
        JsonObject fields = value.getAsJsonObject("fields");
        JsonObject resources = value.getAsJsonObject("resources");
        JsonObject modes = value.getAsJsonObject("allowedModes");
        return new Profile(
                itemId,
                value.get("currentName").getAsString(),
                value.get("serverName").getAsString(),
                fields.get("useTypeRaw").getAsInt(),
                fields.get("useTargetRaw").getAsInt(),
                fields.get("durationSourceUpdates").getAsInt(),
                intOr(fields, "hpRaw", 0),
                fields.get("hpRecoveryRaw").getAsInt(),
                fields.get("moveLevelDelta").getAsInt(),
                fields.get("dashLevelDelta").getAsInt(),
                fields.get("quickStepLevelDelta").getAsInt(),
                fields.get("motiveLevelDelta").getAsInt(),
                fields.get("boostIncreaseRateRaw").getAsFloat(),
                fields.get("boostPowerRaw").getAsInt(),
                fields.get("attackRaw").getAsInt(),
                fields.get("defenseRaw").getAsInt(),
                fields.get("radarRadiusRaw").getAsInt(),
                fields.get("spDeltaRaw").getAsInt(),
                fields.get("scaleRaw").getAsFloat(),
                List.of(
                        fields.getAsJsonArray("weaponRateRaw").get(0).getAsFloat(),
                        fields.getAsJsonArray("weaponRateRaw").get(1).getAsFloat(),
                        fields.getAsJsonArray("weaponRateRaw").get(2).getAsFloat()),
                fields.get("featureRaw").getAsInt(),
                fields.get("useWeaponId").getAsInt(),
                resources.get("activationEffect").getAsString(),
                resources.get("sound").getAsString(),
                resources.get("appliedEffect").getAsString(),
                resources.get("impactEffect").getAsString(),
                resources.get("deliveryModel").getAsString(),
                resources.get("primaryRoomSprite").getAsString(),
                resources.get("secondaryRoomSprite").getAsString(),
                modes.get("mission").getAsInt() != 0,
                modes.get("normal").getAsInt() != 0,
                modes.get("death").getAsInt() != 0,
                modes.get("practice").getAsInt() != 0,
                modes.get("gridMatch").getAsInt() != 0,
                modes.get("leaderMatch").getAsInt() != 0,
                modes.get("aiMatch").getAsInt() != 0,
                value.get("runtimeStatus").getAsString());
    }

    private static ProjectileSubWeaponProfile parseProjectileProfile(
            @Nullable JsonObject value) {
        if (value == null) return ProjectileSubWeaponProfile.UNRESOLVED;
        return new ProjectileSubWeaponProfile(
                intOr(value, "weaponId", -1),
                intOr(value, "attackStyleRaw", 0),
                intOr(value, "rangeTypeRaw", 0),
                intOr(value, "damageRaw", 0),
                intOr(value, "speedRateRaw", 0),
                intOr(value, "rangeRaw", 0),
                intOr(value, "knockbackRaw", 0),
                intOr(value, "hurtTypeRaw", 0),
                intOr(value, "stunBaseRaw", 0),
                intOr(value, "stunFinalRaw", 0),
                WeaponHitType.fromId(stringOr(value, "hitType", "unknown")),
                WeaponDeliveryKind.fromId(
                        stringOr(value, "deliveryKind", "unresolved")),
                floatOr(value, "collisionWidthRaw", 0.0f),
                floatOr(value, "collisionHeightRaw", 0.0f),
                floatOr(value, "collisionRadiusRaw", 0.0f),
                stringOr(value, "muzzleEffectPath", ""),
                stringOr(value, "impactEffectPath", ""),
                stringOr(value, "projectileInitFunction", ""),
                stringOr(value, "projectileInitializerScript", ""),
                numericMap(value, "projectileInitializerParameters"),
                stringOr(value, "projectileModelPath", ""),
                floatOr(value, "projectileScaleRaw", 1.0f),
                stringOr(value, "projectileTexturePath", ""),
                floatOr(value, "projectileVisualScaleRaw", 0.0f),
                intOr(value, "projectileVisualLifetimeMsRaw", 0),
                intOr(value, "projectileVisualFlag42Raw", 0),
                intOr(value, "projectileVisualFlag43Raw", 0),
                stringOr(value, "projectileTrailTexturePath", ""),
                floatOr(value, "projectileTrailSizeRaw", 0.0f),
                stringOr(value, "claimStatus", "reverse-engineering-required"));
    }

    private static SourceSplitMissileDeployment parseSplitDeployment(
            @Nullable JsonObject projectile) {
        if (projectile == null || !projectile.has("splitDeployment")
                || !projectile.get("splitDeployment").isJsonObject()) {
            return SourceSplitMissileDeployment.UNRESOLVED;
        }
        JsonObject value = projectile.getAsJsonObject("splitDeployment");
        java.util.ArrayList<SourceSplitMissileDeployment.Launch> launches =
                new java.util.ArrayList<>();
        if (value.has("launches") && value.get("launches").isJsonArray()) {
            for (JsonElement element : value.getAsJsonArray("launches")) {
                JsonObject launch = element.getAsJsonObject();
                launches.add(new SourceSplitMissileDeployment.Launch(
                        intOr(launch, "frame", -1),
                        stringOr(launch, "node", ""),
                        intOr(launch, "sourceSlot", -1)));
            }
        }
        return new SourceSplitMissileDeployment(
                stringOr(value, "modelPath", ""),
                stringOr(value, "action", ""),
                stringOr(value, "animationPath", ""),
                intOr(value, "animationFrames", 0),
                intOr(value, "sourceFramesPerSecond", 30),
                intOr(value, "sourceUpdatesPerSecond", 60),
                launches,
                intOr(value, "terminalFallbackLaunchCount", 0),
                stringOr(value, "claimStatus", "reverse-engineering-required"));
    }

    private static Map<String, Double> numericMap(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonObject()) return Map.of();
        Map<String, Double> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry
                : object.getAsJsonObject(key).entrySet()) {
            if (entry.getValue().isJsonPrimitive()) {
                var prim = entry.getValue().getAsJsonPrimitive();
                if (prim.isNumber()) {
                    result.put(entry.getKey(), prim.getAsDouble());
                } else if (prim.isBoolean()) {
                    result.put(entry.getKey(), prim.getAsBoolean() ? 1.0 : 0.0);
                }
            }
        }
        return Map.copyOf(result);
    }

    private static int intOr(JsonObject value, String key, int fallback) {
        return value.has(key) ? value.get(key).getAsInt() : fallback;
    }

    private static float floatOr(JsonObject value, String key, float fallback) {
        return value.has(key) ? value.get(key).getAsFloat() : fallback;
    }

    private static String stringOr(JsonObject value, String key, String fallback) {
        return value.has(key) ? value.get(key).getAsString() : fallback;
    }

    @Nullable
    /** The weapon slots a Feature 26/27/28 reload supply refills: 26 slot 1, 27 slot 2, 28 slots 1 and 2. */
    public static int firstReloadSupplySlot(int featureRaw) {
        return featureRaw == 27 ? 2 : 1;
    }

    public static int lastReloadSupplySlot(int featureRaw) {
        return featureRaw == 28 ? 2 : firstReloadSupplySlot(featureRaw);
    }

    public static synchronized Profile get(int itemId) {
        ensureLoaded();
        return PROFILES.get(itemId);
    }

    public static synchronized Set<Integer> ids() {
        ensureLoaded();
        return Collections.unmodifiableSet(PROFILES.keySet());
    }

    @Nullable
    public static synchronized Profile getStatusProfile(int itemId) {
        ensureLoaded();
        return STATUS_PROFILES.get(itemId);
    }

    public static synchronized Set<Integer> statusProfileIds() {
        ensureLoaded();
        return Collections.unmodifiableSet(STATUS_PROFILES.keySet());
    }

    @Nullable
    public static synchronized UseWeaponProfile getUseWeapon(int weaponId) {
        ensureLoaded();
        return USE_WEAPONS.get(weaponId);
    }

    public record UseWeaponProfile(
            int weaponId,
            String weaponName,
            float attackSpeed,
            int attackStyleRaw,
            int bulletRemain,
            int cooldownRaw,
            int damageRaw,
            int extraAttackTypeRaw,
            int funnelId,
            int hitTypeRaw,
            int maxCombo,
            int movingShot,
            int pierce,
            int pierceRate,
            int pushDistanceRaw,
            int pushTypeRaw,
            int rangeRaw,
            int rangeTypeRaw,
            int reloadTimeRaw,
            int specialFeature,
            int speedRateRaw,
            int stunBaseRaw,
            int stunFinalRaw,
            ProjectileSubWeaponProfile clientProjectile,
            ProjectileSubWeaponProfile projectileSubWeapon,
            SourceSplitMissileDeployment splitDeployment,
            String claimStatus) {
        public UseWeaponProfile {
            clientProjectile = clientProjectile != null
                    ? clientProjectile : ProjectileSubWeaponProfile.UNRESOLVED;
            projectileSubWeapon = projectileSubWeapon != null
                    ? projectileSubWeapon : ProjectileSubWeaponProfile.UNRESOLVED;
            splitDeployment = splitDeployment != null
                    ? splitDeployment : SourceSplitMissileDeployment.UNRESOLVED;
        }
    }

    public record Profile(
            int itemId,
            String currentName,
            String serverName,
            int useTypeRaw,
            int useTargetRaw,
            int durationSourceUpdates,
            int hpRaw,
            int hpRecoveryRaw,
            int moveLevelDelta,
            int dashLevelDelta,
            int quickStepLevelDelta,
            int motiveLevelDelta,
            float boostIncreaseRateRaw,
            int boostPowerRaw,
            int attackRaw,
            int defenseRaw,
            int radarRadiusRaw,
            int spDeltaRaw,
            float scaleRaw,
            List<Float> weaponRateRaw,
            int featureRaw,
            int useWeaponId,
            String activationEffectPath,
            String soundPath,
            String appliedEffectPath,
            String impactEffectPath,
            String deliveryModelPath,
            String primaryRoomSpritePath,
            String secondaryRoomSpritePath,
            boolean allowedInMissionMode,
            boolean allowedInNormalMode,
            boolean allowedInDeathMode,
            boolean allowedInPracticeMode,
            boolean allowedInGridMatchMode,
            boolean allowedInLeaderMatchMode,
            boolean allowedInAiMatchMode,
            String runtimeStatus) {
        public Profile {
            weaponRateRaw = weaponRateRaw == null
                    ? List.of(0.0f, 0.0f, 0.0f) : List.copyOf(weaponRateRaw);
            if (weaponRateRaw.size() != 3) {
                throw new IllegalArgumentException("item weapon-rate vector must have 3 slots");
            }
        }

        public int durationTicks20() {
            return ArenaTimebase.sourceTicksToMinecraftTicks(
                    durationSourceUpdates);
        }

        public boolean allowedIn(SourceCombatItemMode mode) {
            if (mode == null) return false;
            return switch (mode) {
                case MISSION -> allowedInMissionMode;
                case NORMAL -> allowedInNormalMode;
                case DEATH -> allowedInDeathMode;
                case PRACTICE -> allowedInPracticeMode;
                case GRID_MATCH -> allowedInGridMatchMode;
                case LEADER_MATCH -> allowedInLeaderMatchMode;
                case AI_MATCH -> allowedInAiMatchMode;
            };
        }

        public boolean sourceSpDeltaConsumed() {
            return durationSourceUpdates == 0 && spDeltaRaw != 0
                    && "source-sp-delta-runtime-consumed".equals(runtimeStatus);
        }

        public boolean isSourceWeaponRepairStatus() {
            return featureRaw == 18 && hpRaw > 0 && durationSourceUpdates >= 60;
        }

        public boolean sourceHpRecoveryConsumed() {
            if (hpRecoveryRaw <= 0) return false;
            return "source-hp-recovery-runtime-consumed".equals(runtimeStatus)
                    || "source-reload-supply-runtime-consumed".equals(runtimeStatus)
                    || "source-scalar-status-runtime-consumed".equals(runtimeStatus)
                    || sourceUseWeaponContactConsumed();
        }

        public boolean sourceReloadSupplyConsumed() {
            return featureRaw >= 26 && featureRaw <= 28
                    && "source-reload-supply-runtime-consumed".equals(runtimeStatus);
        }

        public boolean runtimeConsumed() {
            return sourceSpDeltaConsumed() || sourceHpRecoveryConsumed()
                    || sourceReloadSupplyConsumed()
                    || sourceBoostZeroConsumed() || sourceBoosterUpConsumed()
                    || sourceForceWarpConsumed()
                    || sourceUseWeaponContactConsumed()
                    || sourceLeaderRoleSwapConsumed()
                    || sourceLeaderJammingConsumed()
                    || sourceServerItemProjectileAdapter()
                    || sourceCurrentPairStatusVfxOnlyConsumed()
                    || sourceNoEffectConsumed()
                    || sourceScalarStatusConsumed()
                    || sourceActiveStealthConsumed() || sourceFlashConsumed()
                    || sourceWeaponSpecialFeatureConsumed() || sourceRangedReleaseOwnerStatusConsumed();
        }

        public boolean sourceBoostZeroConsumed() {
            return featureRaw == 5
                    && "source-boost-zero-runtime-consumed".equals(runtimeStatus);
        }

        public boolean sourceBoosterUpConsumed() {
            return featureRaw == 6
                    && "source-booster-up-runtime-consumed".equals(runtimeStatus);
        }

        public boolean sourceForceWarpConsumed() {
            return featureRaw == 7
                    && "source-force-warp-runtime-consumed-minecraft-spatial-adapter"
                    .equals(runtimeStatus);
        }

        /**
         * Feature 8: the item slot enters the ordinary collision/contact
         * producer and sends its resolved UseWeaponID through request 0x094D.
         */
        public boolean sourceUseWeaponContactConsumed() {
            return featureRaw == 8 && useWeaponId > 0
                    && durationSourceUpdates > 0
                    && "source-current-client-use-weapon-contact-runtime-consumed"
                    .equals(runtimeStatus);
        }

        public boolean sourceNoEffectConsumed() {
            return itemId == 51017 && featureRaw == 25
                    && durationSourceUpdates == 0 && spDeltaRaw == 0
                    && activationEffectPath.isBlank() && soundPath.isBlank()
                    && appliedEffectPath.isBlank() && impactEffectPath.isBlank()
                    && "source-no-effect-current-client-server-consumed"
                    .equals(runtimeStatus);
        }

        public boolean sourceLeaderRoleSwapConsumed() {
            return featureRaw == 36 && durationSourceUpdates == 0
                    && "source-leader-role-swap-runtime-consumed"
                    .equals(runtimeStatus);
        }

        public boolean sourceLeaderJammingConsumed() {
            return featureRaw == 37 && durationSourceUpdates > 0
                    && "source-leader-jamming-runtime-consumed"
                    .equals(runtimeStatus);
        }

        public boolean sourceServerItemProjectileAdapter() {
            return featureRaw == 51 && useWeaponId > 0
                    && "source-current-client-split-projectile-runtime-consumed"
                    .equals(runtimeStatus);
        }

        public boolean sourceCurrentPairStatusVfxOnlyConsumed() {
            return (featureRaw == 31 || featureRaw == 32)
                    && durationSourceUpdates > 0
                    && "source-current-pair-status-vfx-only-client-weapon-profile-resolved"
                    .equals(runtimeStatus);
        }

        public boolean sourceWeaponSpecialFeatureConsumed() {
            return durationSourceUpdates > 0
                    && "source-weapon-special-feature-runtime-consumed"
                    .equals(runtimeStatus);
        }

        /** A ranged source point creates this timed owner effect. */
        public boolean sourceRangedReleaseOwnerStatusConsumed() {
            return durationSourceUpdates > 0 && useTargetRaw == 0
                    && "source-ranged-release-owner-status-runtime-consumed".equals(runtimeStatus);
        }

        public boolean sourceScalarStatusConsumed() {
            if (durationSourceUpdates <= 0) return false;
            return moveLevelDelta != 0 || dashLevelDelta != 0
                    || quickStepLevelDelta != 0 || motiveLevelDelta != 0
                    || boostIncreaseRateRaw != 0.0f || boostPowerRaw != 0
                    || attackRaw != 0 || defenseRaw != 0 || radarRadiusRaw != 0
                    || scaleRaw != 1.0f
                    || weaponRateRaw.stream().anyMatch(value -> value != 0.0f);
        }

        public float weaponRateRaw(int slotIndex) {
            return slotIndex >= 0 && slotIndex < weaponRateRaw.size()
                    ? weaponRateRaw.get(slotIndex) : 0.0f;
        }

        public boolean sourceActiveStealthConsumed() {
            return (featureRaw == 19 || featureRaw == 21)
                    && ("source-active-stealth-runtime-consumed".equals(runtimeStatus)
                    || sourceWeaponSpecialFeatureConsumed()
                    || sourceProjectileOwnerStealthConsumed());
        }

        /** Real projectile CItem producer, separate from zero-range utility. */
        public boolean sourceProjectileOwnerStealthConsumed() {
            return useTargetRaw == 0 && durationSourceUpdates > 0
                    && (featureRaw == 19 || featureRaw == 21)
                    && "source-projectile-owner-stealth-runtime-consumed".equals(runtimeStatus);
        }

        public boolean sourceFlashConsumed() {
            return featureRaw == 22
                    && "source-screen-flash-runtime-consumed".equals(runtimeStatus);
        }
    }
}
