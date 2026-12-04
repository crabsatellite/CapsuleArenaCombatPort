package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.Nullable;
import dev.capsulearena.movement.SourceMovementProfile;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Current-client {@code 0063.gdt} equipment skills carried by {@code CUnit+0xAC8}.
 *
 * <p>The two resistance, two movement/boost (75002/75010), two fighting-technique
 * critical, two V Vaccine, one Feature-8 maximum-damage profile, and two
 * Feature-13 fatal-awakening profiles are accepted by this runtime. Paired-server
 * Feature-17 skill 75008 also owns the engine-test respawn reduction, and
 * Feature-1 skill 75014 owns manual-sniper packet/reload branches. Skill 75013
 * is accepted only as explicitly paired-version inert; all fourteen IDs therefore
 * have a source-audited runtime disposition.</p>
 */
public final class SourceEquipmentSkillRegistry {
    public static final int SOURCE_RESPAWN_TICKS_PER_SECOND = 20;
    public static final int CURRENT_ENGINE_TEST_RESPAWN_BASE_SECONDS = 7;
    public static final int SOURCE_MAX_RESPAWN_REDUCTION_SECONDS = 4;
    private static final String BUNDLED_RESOURCE =
            ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/source-equipment-skill-modifiers.json");
    private static final Set<Integer> KNOWN_SKILL_IDS = new HashSet<>();
    private static final Map<Integer, EquipmentProfile> PROFILES = new HashMap<>();
    private static final Map<Integer, SourceUnitSkillModifier> MODIFIERS = new HashMap<>();
    private static final Map<Integer, VaccineRemovableEffect> VACCINE_EFFECTS = new HashMap<>();
    private static final Map<Integer, MovementLevel> MOVEMENT_LEVELS = new HashMap<>();
    private static boolean loaded;

    private SourceEquipmentSkillRegistry() {}

    private static synchronized void ensureLoaded() {
        if (loaded) return;
        installBundled();
    }

    public static synchronized void installBundled() {
        try (InputStream stream = dev.capsulearena.content.PrivateContentStreams.open(BUNDLED_RESOURCE)) {
            if (stream == null) {
                loaded = true;
                return;
            }
            install(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "failed to load bundled equipment skill map", exception);
        }
    }

    public static synchronized void install(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (root.get("schemaVersion").getAsInt() != 1) {
            throw new IllegalArgumentException("unsupported equipment skill schema");
        }
        Set<Integer> known = new HashSet<>();
        for (JsonElement element : root.getAsJsonArray("knownEquipmentSkillIds")) {
            known.add(element.getAsInt());
        }
        Set<Integer> runtimeSupported = new HashSet<>();
        for (JsonElement element : root.getAsJsonArray("runtimeSupportedSkillIds")) {
            runtimeSupported.add(element.getAsInt());
        }
        Map<Integer, MovementLevel> levels = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry
                : root.getAsJsonObject("movementLevels").entrySet()) {
            JsonObject value = entry.getValue().getAsJsonObject();
            int levelId = value.get("levelId").getAsInt();
            if (levelId != Integer.parseInt(entry.getKey())) {
                throw new IllegalArgumentException("movement level identity drift");
            }
            levels.put(levelId, new MovementLevel(
                    levelId,
                    value.get("runCoefficientRaw").getAsInt(),
                    value.get("boostCoefficientRaw").getAsInt(),
                    value.get("quickStepCoefficientRaw").getAsInt(),
                    value.get("motionRateRaw").getAsFloat()));
        }
        Map<Integer, SourceUnitSkillModifier> modifiers = new HashMap<>();
        Map<Integer, EquipmentProfile> profiles = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry
                : root.getAsJsonObject("profiles").entrySet()) {
            JsonObject value = entry.getValue().getAsJsonObject();
            int skillId = value.get("skillId").getAsInt();
            if (skillId != Integer.parseInt(entry.getKey()) || !known.contains(skillId)) {
                throw new IllegalArgumentException("equipment skill identity drift");
            }
            float[] reductions = {
                    value.get("beamHitReduction").getAsFloat(),
                    value.get("projectileHitReduction").getAsFloat(),
                    value.get("meleeDeliveryReduction").getAsFloat(),
                    value.get("rangedDeliveryReduction").getAsFloat(),
                    value.get("sniperDeliveryReduction").getAsFloat(),
                    value.get("globalDamageReduction").getAsFloat(),
                    value.get("stunReduction").getAsFloat()
            };
            SourceUnitSkillModifier modifier = null;
            for (float reduction : reductions) {
                if (reduction != 0.0f) {
                    modifier = new SourceUnitSkillModifier(
                            skillId,
                            value.get("activationTypeRaw").getAsInt(),
                            value.get("activationValueRaw").getAsInt(),
                            reductions[0], reductions[1], reductions[2], reductions[3],
                            reductions[4], reductions[5], reductions[6]);
                    modifiers.put(skillId, modifier);
                    break;
                }
            }
            profiles.put(skillId, new EquipmentProfile(
                    skillId,
                    value.get("activationTypeRaw").getAsInt(),
                    value.get("activationValueRaw").getAsInt(),
                    value.get("moveLevelDelta").getAsInt(),
                    value.get("dashLevelDelta").getAsInt(),
                    value.get("quickStepLevelDelta").getAsInt(),
                    value.get("motiveLevelDelta").getAsInt(),
                    value.get("boostIncreaseRateDelta").getAsFloat(),
                    value.get("boostPowerDelta").getAsInt(),
                    value.get("attackDelta").getAsInt(),
                    value.get("defenseDelta").getAsInt(),
                    value.get("spIncreaseRate").getAsInt(),
                    value.get("fatalAttackPowerRaw").getAsInt(),
                    value.get("activeRateRaw").getAsInt(),
                    value.get("featureRaw").getAsInt(),
                    value.get("activeResultRaw").getAsInt(),
                    runtimeSupported.contains(skillId),
                    modifier));
        }
        Map<Integer, VaccineRemovableEffect> vaccineEffects = new HashMap<>();
        JsonObject vaccineRoot = root.getAsJsonObject("vaccineSemantics");
        for (Map.Entry<String, JsonElement> entry
                : vaccineRoot.getAsJsonObject("currentClientRemovableEffects").entrySet()) {
            JsonObject value = entry.getValue().getAsJsonObject();
            int skillId = value.get("skillId").getAsInt();
            if (skillId != Integer.parseInt(entry.getKey())
                    || value.get("vaccineRemovableRaw").getAsInt() != 1) {
                throw new IllegalArgumentException("vaccine-removable effect identity drift");
            }
            float[] reductions = {
                    value.get("beamHitReduction").getAsFloat(),
                    value.get("projectileHitReduction").getAsFloat(),
                    value.get("meleeDeliveryReduction").getAsFloat(),
                    value.get("rangedDeliveryReduction").getAsFloat(),
                    value.get("sniperDeliveryReduction").getAsFloat(),
                    value.get("globalDamageReduction").getAsFloat(),
                    value.get("stunReduction").getAsFloat()
            };
            SourceUnitSkillModifier modifier = null;
            for (float reduction : reductions) {
                if (reduction != 0.0f) {
                    modifier = new SourceUnitSkillModifier(
                            skillId,
                            value.get("activationTypeRaw").getAsInt(),
                            value.get("activationValueRaw").getAsInt(),
                            reductions[0], reductions[1], reductions[2], reductions[3],
                            reductions[4], reductions[5], reductions[6]);
                    break;
                }
            }
            vaccineEffects.put(skillId, new VaccineRemovableEffect(
                    skillId,
                    value.get("sourceTable").getAsString(),
                    value.get("recordIndex").getAsInt(),
                    value.get("attackDelta").getAsInt(),
                    value.get("defenseDelta").getAsInt(),
                    modifier));
        }
        if (known.size() != 14 || profiles.size() != root.get("profileCount").getAsInt()
                || profiles.size() != 14 || runtimeSupported.size() != 14
                || modifiers.size() != 2 || vaccineEffects.size() != 4
                || vaccineEffects.size() != vaccineRoot.get(
                        "currentClientRemovableEffectCount").getAsInt()
                || levels.size() != 100) {
            throw new IllegalArgumentException("equipment skill corpus count drift");
        }
        KNOWN_SKILL_IDS.clear();
        KNOWN_SKILL_IDS.addAll(known);
        PROFILES.clear();
        PROFILES.putAll(profiles);
        MODIFIERS.clear();
        MODIFIERS.putAll(modifiers);
        VACCINE_EFFECTS.clear();
        VACCINE_EFFECTS.putAll(vaccineEffects);
        MOVEMENT_LEVELS.clear();
        MOVEMENT_LEVELS.putAll(levels);
        loaded = true;
    }

    public static synchronized Set<Integer> getKnownSkillIds() {
        ensureLoaded();
        return Collections.unmodifiableSet(new HashSet<>(KNOWN_SKILL_IDS));
    }

    @Nullable
    public static synchronized SourceUnitSkillModifier getModifier(int skillId) {
        ensureLoaded();
        return MODIFIERS.get(skillId);
    }

    @Nullable
    public static synchronized EquipmentProfile getProfile(int skillId) {
        ensureLoaded();
        return PROFILES.get(skillId);
    }

    public static synchronized boolean isKnownButUnsupported(int skillId) {
        ensureLoaded();
        EquipmentProfile profile = PROFILES.get(skillId);
        return profile != null && !profile.runtimeSupported();
    }

    public static synchronized Set<Integer> getVaccineRemovableEffectIds() {
        ensureLoaded();
        return Collections.unmodifiableSet(new HashSet<>(VACCINE_EFFECTS.keySet()));
    }

    @Nullable
    public static synchronized VaccineRemovableEffect getVaccineRemovableEffect(int skillId) {
        ensureLoaded();
        return VACCINE_EFFECTS.get(skillId);
    }

    public static synchronized boolean isVaccineActive(
            int equipmentSkillId, float health, float maximumHealth) {
        ensureLoaded();
        EquipmentProfile profile = PROFILES.get(equipmentSkillId);
        return profile != null && profile.runtimeSupported()
                && profile.featureRaw() == 14 && profile.isActive(health, maximumHealth);
    }

    public static synchronized ResolvedMovement resolveMovement(
            int skillId,
            SourceMovementProfile base,
            float quickStepScale,
            float health,
            float maximumHealth) {
        return resolveMovement(skillId, base, quickStepScale, health, maximumHealth,
                0, 0, 0, 0, 0.0f, 0);
    }

    public static synchronized ResolvedMovement resolveMovement(
            int skillId,
            SourceMovementProfile base,
            float quickStepScale,
            float health,
            float maximumHealth,
            int itemMoveLevelDelta,
            int itemDashLevelDelta,
            int itemQuickStepLevelDelta,
            int itemMotiveLevelDelta,
            float itemBoostIncreaseRateDelta,
            int itemBoostPowerDelta) {
        ensureLoaded();
        EquipmentProfile profile = PROFILES.get(skillId);
        boolean equipmentActive = profile != null && profile.runtimeSupported()
                && profile.hasMovementAndBoost() && profile.isActive(health, maximumHealth);
        if (!equipmentActive && itemMoveLevelDelta == 0 && itemDashLevelDelta == 0
                && itemQuickStepLevelDelta == 0 && itemMotiveLevelDelta == 0
                && itemBoostIncreaseRateDelta == 0.0f && itemBoostPowerDelta == 0) {
            return ResolvedMovement.fromBase(base, quickStepScale);
        }
        if (MOVEMENT_LEVELS.isEmpty()) {
            return ResolvedMovement.fromBase(base, quickStepScale);
        }
        int equipmentMove = equipmentActive ? profile.moveLevelDelta() : 0;
        int equipmentDash = equipmentActive ? profile.dashLevelDelta() : 0;
        int equipmentQuick = equipmentActive ? profile.quickStepLevelDelta() : 0;
        int equipmentMotive = equipmentActive ? profile.motiveLevelDelta() : 0;
        float equipmentBoostIncrease = equipmentActive
                ? profile.boostIncreaseRateDelta() : 0.0f;
        int equipmentBoostPower = equipmentActive ? profile.boostPowerDelta() : 0;
        MovementLevel move = level(base.moveLevelRaw()
                + equipmentMove + itemMoveLevelDelta);
        MovementLevel dash = level(base.dashLevelRaw()
                + equipmentDash + itemDashLevelDelta);
        MovementLevel quick = level(base.quickStepLevelRaw()
                + equipmentQuick + itemQuickStepLevelDelta);
        MovementLevel motive = level(base.motivePowerRaw()
                + equipmentMotive + itemMotiveLevelDelta);
        float aggregateBoostIncrease = Math.clamp(
                1.0f + equipmentBoostIncrease + itemBoostIncreaseRateDelta,
                1.0f, 2.5f);
        int aggregateBoostPower = Math.clamp(
                equipmentBoostPower + itemBoostPowerDelta, 0, 100);
        return new ResolvedMovement(
                move.runCoefficientRaw()
                        * (base.runSpeedBlocksPerTick() / base.runCoefficientRaw()),
                dash.boostCoefficientRaw()
                        * (base.boostSpeedBlocksPerTick() / base.boostCoefficientRaw()),
                quick.quickStepCoefficientRaw()
                        * (base.quickStepSpeedBlocksPerTick()
                        / base.quickStepCoefficientRaw()) * quickStepScale,
                motive.motionRateRaw(),
                base.boostGaugeMaximumRaw() + aggregateBoostPower,
                base.boosterIncreaseRaw() * aggregateBoostIncrease,
                base.boostDecreasePerSecond());
    }

    public static synchronized CriticalResult resolveAttackPacketDamage(
            int skillId,
            float health,
            float maximumHealth,
            int sourcePacketDamage,
            int randomRoll) {
        ensureLoaded();
        if (sourcePacketDamage < 0) {
            throw new IllegalArgumentException("source packet damage must be non-negative");
        }
        EquipmentProfile profile = PROFILES.get(skillId);
        boolean eligible = profile != null && profile.runtimeSupported()
                && profile.featureRaw() == 16 && profile.isActive(health, maximumHealth);
        return applyMeleeCritical(sourcePacketDamage, randomRoll,
                eligible ? profile.activeRateRaw() : 0, eligible ? profile.activeResultRaw() : 0);
    }

    public static CriticalResult applyMeleeCritical(int sourcePacketDamage, int randomRoll,
            int chance, int bonusPercent) {
        return applyPostPacketCritical(sourcePacketDamage, randomRoll, chance, bonusPercent);
    }

    public static CriticalResult applyPostPacketCritical(int sourcePacketDamage, int randomRoll,
            int chance, int bonusPercent) {
        int normalizedRoll = Math.floorMod(randomRoll, 100);
        if (normalizedRoll >= chance) {
            return new CriticalResult(sourcePacketDamage, sourcePacketDamage, false,
                    normalizedRoll);
        }
        int increment = (int) (sourcePacketDamage * (bonusPercent * 0.01f));
        return new CriticalResult(
                sourcePacketDamage, sourcePacketDamage + increment, true, normalizedRoll);
    }

    /**
     * Consume the exact Feature-8 scalar override from {@code original client 0x00693F00}.
     * Apply the sampled ordinary scalar too. Open live reseed/call-schedule
     * parity is not authority to replace the known 0.9..1.15 rule with 1.0;
     * CUnitAttackFSM+99C and its HIT/Smash selector consume this same result.
     */
    public static synchronized AttackPacketResult resolveAttackBasePacketDamage(
            int skillId,
            float health,
            float maximumHealth,
            int sourceBasePacketDamage,
            int sourceRandomRaw) {
        ensureLoaded();
        if (sourceBasePacketDamage < 0) {
            throw new IllegalArgumentException("source packet damage must be non-negative");
        }
        if (sourceRandomRaw < 0 || sourceRandomRaw > SourceAttackRandom.RAND_MAX) {
            throw new IllegalArgumentException("source random raw must be in [0,32767]");
        }
        float ordinaryScalar = SourceAttackRandom.scalarFromRaw(sourceRandomRaw);
        EquipmentProfile profile = PROFILES.get(skillId);
        boolean maximized = profile != null && profile.runtimeSupported()
                && profile.featureRaw() == 8 && profile.isActive(health, maximumHealth);
        if (!maximized) {
            return new AttackPacketResult(
                    sourceBasePacketDamage, SourceAttackRandom.truncatePacketDamage(sourceBasePacketDamage,ordinaryScalar), sourceRandomRaw,
                    ordinaryScalar, ordinaryScalar, false);
        }
        float appliedScalar = Float.intBitsToFloat(0x3F933333);
        int after = SourceAttackRandom.truncatePacketDamage(
                sourceBasePacketDamage, appliedScalar);
        return new AttackPacketResult(
                sourceBasePacketDamage, after, sourceRandomRaw,
                ordinaryScalar, appliedScalar, true);
    }

    /**
     * Consume Feature 13 after the source fatal/special packet has already been
     * converted to an integer. Current {@code 0063.gdt +0x158} is 150 for both
     * equipment profiles; {@code 0x006CB2B0} publishes that as
     * {@code CUnit+0xCA8 = 1.5}. The melee and missile consumers then multiply
     * the integer packet and truncate toward zero again.
     */
    public static synchronized FatalAttackResult resolveFatalAttackPacketDamage(
            int skillId,
            float health,
            float maximumHealth,
            int sourcePacketDamage,
            SpecialAttackFamily family) {
        ensureLoaded();
        if (sourcePacketDamage < 0) {
            throw new IllegalArgumentException("source packet damage must be non-negative");
        }
        EquipmentProfile profile = PROFILES.get(skillId);
        boolean awakened = profile != null && profile.runtimeSupported()
                && profile.featureRaw() == 13
                && profile.fatalAttackPowerRaw() > 0
                && profile.isActive(health, maximumHealth)
                && family != null && family.isSpecial();
        if (!awakened) {
            return new FatalAttackResult(
                    sourcePacketDamage, sourcePacketDamage, 0, 1.0f, false);
        }
        float multiplier = profile.fatalAttackPowerRaw() * 0.01f;
        int after = SourceAttackRandom.truncatePacketDamage(sourcePacketDamage, multiplier);
        return new FatalAttackResult(
                sourcePacketDamage, after, profile.fatalAttackPowerRaw(), multiplier, true);
    }

    /**
     * Resolve the paired-server Feature-17 repair/respawn deadline step.
     *
     * <p>{@code BattleServer.exe 0x00489574} adds 75008's signed
     * {@code ActiveResult=2} to {@code BattlePilot+0x1CD8} and clamps the
     * accumulator to four. {@code BattlePilot::CalcRespawnTime} at
     * {@code 0x004ACBF0} subtracts that whole-second value from the deadline
     * except in raw battle modes 6, 7, and 9. Skill 75013 is deliberately not
     * generalized into this path because neither the paired host nor the
     * materialized SDBattlePlus image contains its ID.</p>
     */
    public static synchronized RespawnCountdownResult resolveRespawnCountdown(
            int skillId,
            float health,
            float maximumHealth,
            int baseSeconds,
            boolean reductionAllowedForBattleMode) {
        ensureLoaded();
        if (baseSeconds < 0) {
            throw new IllegalArgumentException("base respawn seconds must be non-negative");
        }
        EquipmentProfile profile = PROFILES.get(skillId);
        boolean eligible = profile != null && profile.runtimeSupported()
                && profile.skillId() == 75008 && profile.featureRaw() == 17
                && profile.activeResultRaw() > 0
                && profile.isActive(health, maximumHealth);
        int reductionSeconds = eligible && reductionAllowedForBattleMode
                ? Math.clamp(profile.activeResultRaw(), 0,
                SOURCE_MAX_RESPAWN_REDUCTION_SECONDS)
                : 0;
        int effectiveSeconds = Math.max(0, baseSeconds - reductionSeconds);
        return new RespawnCountdownResult(
                baseSeconds,
                reductionSeconds,
                effectiveSeconds,
                effectiveSeconds * SOURCE_RESPAWN_TICKS_PER_SECOND,
                eligible && reductionAllowedForBattleMode,
                skillId);
    }

    /**
     * Resolve the integer mode passed to {@code original client 0x00693F00} by the
     * ranged/sniper attack paths. Direction class two selects the existing
     * source back-direction modes 2/3. A scoped manual shot with Feature 1 adds
     * one to the mode, producing multipliers 1.5 or 2.5 instead of 1.0 or 2.0.
     */
    public static synchronized SniperPacketResult resolveSniperManualPacketDamage(
            int skillId,
            float health,
            float maximumHealth,
            int sourcePacketDamage,
            boolean scopedManualShot,
            boolean sourceMachineTarget,
            int sourceDirectionClassRaw) {
        return resolveSniperManualPacketDamage(hasActiveSniperFeature(skillId, health, maximumHealth),
                sourcePacketDamage, scopedManualShot, sourceMachineTarget, sourceDirectionClassRaw);
    }

    public static SniperPacketResult resolveSniperManualPacketDamage(boolean admittedFeature,
            int sourcePacketDamage, boolean scopedManualShot, boolean sourceMachineTarget,
            int sourceDirectionClassRaw) {
        if (sourcePacketDamage < 0) {
            throw new IllegalArgumentException("source packet damage must be non-negative");
        }
        if (sourceMachineTarget && (sourceDirectionClassRaw < 1
                || sourceDirectionClassRaw > 4)) {
            throw new IllegalArgumentException("source direction class must be in [1,4]");
        }
        boolean featureActive = admittedFeature && scopedManualShot;
        boolean directionClassTwo = sourceMachineTarget
                && sourceDirectionClassRaw == SourceShieldHitResolver.CLASS_2;
        int mode = (directionClassTwo ? 2 : 0) + (featureActive ? 1 : 0);
        float multiplier = switch (mode) {
            case 1 -> 1.5f;
            case 2 -> 2.0f;
            case 3 -> 2.5f;
            default -> 1.0f;
        };
        int after = mode == 0 ? sourcePacketDamage
                : SourceAttackRandom.truncatePacketDamage(sourcePacketDamage, multiplier);
        return new SniperPacketResult(
                sourcePacketDamage, after, mode, multiplier,
                featureActive, sourceMachineTarget ? sourceDirectionClassRaw : 0);
    }

    /** Source scoped reload/charge branch at {@code original client 0x006B684A}. */
    public static synchronized SniperReloadResult resolveSniperReloadRate(
            int skillId,
            float health,
            float maximumHealth,
            boolean scoped,
            boolean paperUnit,
            boolean nonMeleeRangeType) {
        return resolveSniperReloadRate(hasActiveSniperFeature(skillId, health, maximumHealth),
                scoped, paperUnit, nonMeleeRangeType);
    }

    public static SniperReloadResult resolveSniperReloadRate(boolean admittedFeature,
            boolean scoped, boolean paperUnit, boolean nonMeleeRangeType) {
        if (!scoped || !paperUnit || !nonMeleeRangeType) {
            return new SniperReloadResult(1.0f, false, false);
        }
        return new SniperReloadResult(admittedFeature ? 1.2f : 1.1f, true, admittedFeature);
    }

    public static synchronized boolean hasActiveSniperFeature(int skillId, float health, float maximumHealth) {
        ensureLoaded();
        EquipmentProfile profile = PROFILES.get(skillId);
        return profile != null && profile.runtimeSupported()
                && profile.featureRaw() == 1
                && profile.isActive(health, maximumHealth);
    }

    private static MovementLevel level(int requested) {
        int clamped = Math.clamp((short)requested, 1, MOVEMENT_LEVELS.size());
        MovementLevel level = MOVEMENT_LEVELS.get(clamped);
        if (level == null) throw new IllegalStateException("missing movement level " + clamped);
        return level;
    }

    public record EquipmentProfile(
            int skillId,
            int activationTypeRaw,
            int activationValueRaw,
            int moveLevelDelta,
            int dashLevelDelta,
            int quickStepLevelDelta,
            int motiveLevelDelta,
            float boostIncreaseRateDelta,
            int boostPowerDelta,
            int attackDelta,
            int defenseDelta,
            int spIncreaseRate,
            int fatalAttackPowerRaw,
            int activeRateRaw,
            int featureRaw,
            int activeResultRaw,
            boolean runtimeSupported,
            @Nullable SourceUnitSkillModifier resistanceModifier) {
        public boolean isActive(float health, float maximumHealth) {
            if (activationTypeRaw == 0 || activationTypeRaw == 6) return true;
            if ((activationTypeRaw != 1 && activationTypeRaw != 2)
                    || !Float.isFinite(health) || !Float.isFinite(maximumHealth)
                    || maximumHealth <= 0.0f) return false;
            return (int) (Math.max(0.0f, health) * 100.0f / maximumHealth)
                    <= activationValueRaw;
        }

        public boolean hasMovementAndBoost() {
            return moveLevelDelta != 0 || dashLevelDelta != 0
                    || quickStepLevelDelta != 0 || motiveLevelDelta != 0
                    || boostIncreaseRateDelta != 0.0f || boostPowerDelta != 0;
        }
    }

    public record MovementLevel(
            int levelId,
            int runCoefficientRaw,
            int boostCoefficientRaw,
            int quickStepCoefficientRaw,
            float motionRateRaw) {}

    public record CriticalResult(
            int packetDamageBefore,
            int packetDamageAfter,
            boolean critical,
            int normalizedRoll) {}

    public record AttackPacketResult(
            int packetDamageBefore,
            int packetDamageAfter,
            int sourceRandomRaw,
            float ordinaryScalar,
            float appliedScalar,
            boolean maximized) {}

    public record FatalAttackResult(
            int packetDamageBefore,
            int packetDamageAfter,
            int fatalAttackPowerRaw,
            float multiplier,
            boolean awakened) {}

    public record RespawnCountdownResult(
            int baseSeconds,
            int reductionSeconds,
            int effectiveSeconds,
            int minecraftTicks,
            boolean reductionApplied,
            int sourceSkillId) {}

    public record SniperPacketResult(
            int packetDamageBefore,
            int packetDamageAfter,
            int modeRaw,
            float multiplier,
            boolean featureActive,
            int directionClassRaw) {}

    public record SniperReloadResult(
            float multiplier,
            boolean scopedPaperBranch,
            boolean featureActive) {}

    /**
     * One current-client Type-13 active effect whose literal {@code +0x210} byte is one.
     * {@code original client 0x006CCBB0} removes exactly these records while Feature 14 is active.
     */
    public record VaccineRemovableEffect(
            int skillId,
            String sourceTable,
            int recordIndex,
            int attackDelta,
            int defenseDelta,
            @Nullable SourceUnitSkillModifier resistanceModifier) {}

    public record ResolvedMovement(
            float runSpeedBlocksPerTick,
            float boostSpeedBlocksPerTick,
            float quickStepSpeedBlocksPerTick,
            float motionRateRaw,
            float boostGaugeMaximum,
            float boostIncreasePerSecond,
            float boostDecreasePerSecond) {
        static ResolvedMovement fromBase(SourceMovementProfile base, float quickStepScale) {
            return new ResolvedMovement(
                    base.runSpeedBlocksPerTick(),
                    base.boostSpeedBlocksPerTick(),
                    base.quickStepSpeedBlocksPerTick() * quickStepScale,
                    base.motionRateRaw(),
                    base.boostGaugeMaximum(),
                    base.boostIncreasePerSecond(),
                    base.boostDecreasePerSecond());
        }
    }
}
