package dev.capsulearena.movement;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Source-ordered optional custom loadouts from current-client 0234/0235 GDT. */
public final class SourceCustomMovementSkillRegistry {
    private static final String BUNDLED_RESOURCE =
            ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/custom-movement-skills.json");
    private static final Map<Integer, SkillProfile> PROFILES = new LinkedHashMap<>();
    private static final Map<Integer, OptionDefinition> OPTIONS = new HashMap<>();
    private static final Map<Integer, RawOptionDefinition> PROJECTILE_SPEED_OPTIONS =
            new HashMap<>();
    private static final Map<Integer, RawOptionDefinition> ATTACK_RANGE_OPTIONS =
            new HashMap<>();
    private static final Map<Integer, RawOptionDefinition> SHIELD_ROUTING_OPTIONS =
            new HashMap<>();
    private static final Map<Integer, RawOptionDefinition> UNIT_SP_OPTIONS =
            new HashMap<>();
    private static boolean loaded;

    private SourceCustomMovementSkillRegistry() {}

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
            throw new IllegalStateException("failed to load bundled custom movement map", exception);
        }
    }

    public static synchronized void install(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (root.get("schemaVersion").getAsInt() != 7) {
            throw new IllegalArgumentException("unsupported custom movement schema");
        }
        Map<Integer, OptionDefinition> options = parseOptionDefinitions(
                root, "optionDefinitions");
        Map<Integer, OptionDefinition> attackPlaybackOptions = parseOptionDefinitions(
                root, "attackPlaybackOptionDefinitions");
        for (Map.Entry<Integer, OptionDefinition> entry : attackPlaybackOptions.entrySet()) {
            if (options.put(entry.getKey(), entry.getValue()) != null) {
                throw new IllegalArgumentException(
                        "duplicate scaled custom option " + entry.getKey());
            }
        }
        Map<Integer, RawOptionDefinition> projectileSpeedOptions =
                parseRawOptionDefinitions(
                        root, "projectileSpeedOptionDefinitions", true);
        Map<Integer, RawOptionDefinition> attackRangeOptions =
                parseRawOptionDefinitions(
                        root, "attackRangeOptionDefinitions", true);
        Map<Integer, RawOptionDefinition> shieldRoutingOptions =
                parseRawOptionDefinitions(root, "shieldRoutingOptionDefinitions", true);
        Map<Integer, RawOptionDefinition> unitSpOptions =
                parseRawOptionDefinitions(root, "unitSpOptionDefinitions", true);

        Map<Integer, SkillProfile> profiles = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry
                : root.getAsJsonObject("profiles").entrySet()) {
            JsonObject value = entry.getValue().getAsJsonObject();
            int skillId = value.get("skillId").getAsInt();
            if (skillId != Integer.parseInt(entry.getKey())) {
                throw new IllegalArgumentException("custom movement skill identity drift");
            }
            List<SkillOption> skillOptions = parseSkillOptions(
                    value, "options", options, false);
            List<SkillOption> attackPlaybackSkillOptions = parseSkillOptions(
                    value, "attackPlaybackOptions", options, true);
            List<RawSkillOption> projectileSpeedSkillOptions = parseRawSkillOptions(
                    value, "projectileSpeedOptions", projectileSpeedOptions, true);
            List<RawSkillOption> attackRangeSkillOptions = parseRawSkillOptions(
                    value, "attackRangeOptions", attackRangeOptions, true);
            List<RawSkillOption> shieldRoutingSkillOptions = parseRawSkillOptions(
                    value, "shieldRoutingOptions", shieldRoutingOptions, true);
            List<RawSkillOption> unitSpSkillOptions = parseRawSkillOptions(
                    value, "unitSpOptions", unitSpOptions, false);
            profiles.put(skillId, new SkillProfile(
                    skillId, value.get("name").getAsString(), skillOptions,
                    attackPlaybackSkillOptions, projectileSpeedSkillOptions,
                    attackRangeSkillOptions,
                    shieldRoutingSkillOptions, unitSpSkillOptions));
        }
        if (profiles.size() != root.get("profileCount").getAsInt()) {
            throw new IllegalArgumentException("custom movement profile count drift");
        }
        OPTIONS.clear();
        OPTIONS.putAll(options);
        PROJECTILE_SPEED_OPTIONS.clear();
        PROJECTILE_SPEED_OPTIONS.putAll(projectileSpeedOptions);
        ATTACK_RANGE_OPTIONS.clear();
        ATTACK_RANGE_OPTIONS.putAll(attackRangeOptions);
        SHIELD_ROUTING_OPTIONS.clear();
        SHIELD_ROUTING_OPTIONS.putAll(shieldRoutingOptions);
        UNIT_SP_OPTIONS.clear();
        UNIT_SP_OPTIONS.putAll(unitSpOptions);
        PROFILES.clear();
        PROFILES.putAll(profiles);
        loaded = true;
    }

    @Nullable
    public static synchronized SkillProfile getProfile(int skillId) {
        ensureLoaded();
        var existing=PROFILES.get(skillId);
        if(existing!=null)return existing;
        var gauge=SourceCustomGaugeRegistry.profile(skillId);
        // The old resource already includes every recognized movement family.
        // A newly selectable profile has no options in those old families.
        // All raw options/features (including unknown conditional admission)
        // live in the separate authenticated carrier; don't filter presence
        // producers out merely because they don't own a gauge scalar case.
        return gauge!=null?new SkillProfile(skillId,gauge.name(),
                List.of(),List.of(),List.of(),List.of(),List.of(),List.of()):null;
    }

    public static synchronized Set<Integer> getSkillIds() {
        ensureLoaded();
        var result=new HashSet<>(PROFILES.keySet());result.addAll(SourceCustomGaugeRegistry.skillIds());
        return Collections.unmodifiableSet(result);
    }

    public static synchronized ResolvedLoadout resolve(List<Integer> requestedSkillIds) {
        ensureLoaded();
        List<Integer> skillIds = List.copyOf(requestedSkillIds);
        Set<Integer> unique = new HashSet<>();
        for (int skillId : skillIds) {
            if (!unique.add(skillId)) {
                throw new IllegalArgumentException("duplicate custom movement skill " + skillId);
            }
            if (getProfile(skillId)==null) {
                throw new IllegalArgumentException("unknown custom movement skill " + skillId);
            }
        }

        float jumpScale = defaultValue(RuntimeKey.JUMP_SCALE);
        float animationRateBonus = defaultValue(RuntimeKey.ANIMATION_RATE_BONUS);
        float quickStepScale = defaultValue(RuntimeKey.QUICK_STEP_SCALE);
        float gravityScale = defaultValue(RuntimeKey.GRAVITY_SCALE);
        float diveAccelerationScale = defaultValue(
                RuntimeKey.DIVE_ACCELERATION_SCALE);
        float meleeSphereRadiusMultiplier = defaultValue(
                RuntimeKey.MELEE_SPHERE_RADIUS_MULTIPLIER);
        float meleeTrackingRangeMultiplier = OPTIONS.values().stream()
                .filter(option -> option.runtimeKey() == RuntimeKey.MELEE_TRACKING_RANGE_MULTIPLIER)
                .findFirst().map(OptionDefinition::defaultValue).orElse(1.0f);
        float sightRangeAdditionRaw = defaultValue(RuntimeKey.SIGHT_RANGE_ADDITION_RAW);
        int stealthIdleThresholdSourceUpdates = (int) defaultValue(
                RuntimeKey.STEALTH_IDLE_THRESHOLD_SOURCE_UPDATES);
        boolean stealthIdleEnabled = false;
        float closeRangePlaybackMultiplier = defaultValue(
                RuntimeKey.CLOSE_RANGE_PLAYBACK_MULTIPLIER);
        float mediumRangePlaybackMultiplier = defaultValue(
                RuntimeKey.MEDIUM_RANGE_PLAYBACK_MULTIPLIER);
        float longRangePlaybackMultiplier = defaultValue(
                RuntimeKey.LONG_RANGE_PLAYBACK_MULTIPLIER);
        int mediumRangeProjectileSpeedAddRaw = defaultRawValue(
                PROJECTILE_SPEED_OPTIONS,
                RawRuntimeKey.MEDIUM_RANGE_PROJECTILE_SPEED_ADD_RAW);
        int longRangeProjectileSpeedAddRaw = defaultRawValue(
                PROJECTILE_SPEED_OPTIONS,
                RawRuntimeKey.LONG_RANGE_PROJECTILE_SPEED_ADD_RAW);
        int mediumRangeAttackRangeAddRaw = defaultRawValue(
                ATTACK_RANGE_OPTIONS,
                RawRuntimeKey.MEDIUM_RANGE_ATTACK_RANGE_ADD_RAW);
        int longRangeAttackRangeAddRaw = defaultRawValue(
                ATTACK_RANGE_OPTIONS,
                RawRuntimeKey.LONG_RANGE_ATTACK_RANGE_ADD_RAW);
        int targetRangeType3BonusRaw = defaultRawValue(
                SHIELD_ROUTING_OPTIONS, RawRuntimeKey.TARGET_RANGE_TYPE3_BONUS_RAW);
        int unitSpCase3BonusRaw = defaultRawValue(
                UNIT_SP_OPTIONS, RawRuntimeKey.UNIT_SP_CASE3_BONUS_RAW);
        for (int skillId : skillIds) {
            SkillProfile profile = getProfile(skillId);
            for (SkillOption option : profile.options()) {
                OptionDefinition definition = OPTIONS.get(option.optionId());
                switch (definition.runtimeKey()) {
                    case JUMP_SCALE -> jumpScale = definition.apply(jumpScale, option.dispatcherDelta());
                    case ANIMATION_RATE_BONUS -> animationRateBonus =
                            definition.apply(animationRateBonus, option.dispatcherDelta());
                    case QUICK_STEP_SCALE -> quickStepScale =
                            definition.apply(quickStepScale, option.dispatcherDelta());
                    case GRAVITY_SCALE -> gravityScale =
                            definition.apply(gravityScale, option.dispatcherDelta());
                    case DIVE_ACCELERATION_SCALE -> diveAccelerationScale =
                            definition.apply(
                                    diveAccelerationScale, option.dispatcherDelta());
                    case MELEE_SPHERE_RADIUS_MULTIPLIER ->
                            meleeSphereRadiusMultiplier = definition.apply(
                                    meleeSphereRadiusMultiplier,
                                    option.dispatcherDelta());
                    case MELEE_TRACKING_RANGE_MULTIPLIER -> meleeTrackingRangeMultiplier =
                            definition.apply(meleeTrackingRangeMultiplier, option.dispatcherDelta());
                    case SIGHT_RANGE_ADDITION_RAW ->
                            sightRangeAdditionRaw = definition.apply(
                                    sightRangeAdditionRaw, option.dispatcherDelta());
                    case STEALTH_IDLE_THRESHOLD_SOURCE_UPDATES -> {
                        stealthIdleThresholdSourceUpdates = Math.round(
                                definition.apply(
                                        stealthIdleThresholdSourceUpdates,
                                        option.dispatcherDelta()));
                        stealthIdleEnabled = true;
                    }
                    default -> throw new IllegalStateException(
                            "attack option leaked into movement list");
                }
            }
            for (SkillOption option : profile.attackPlaybackOptions()) {
                OptionDefinition definition = OPTIONS.get(option.optionId());
                switch (definition.runtimeKey()) {
                    case CLOSE_RANGE_PLAYBACK_MULTIPLIER ->
                            closeRangePlaybackMultiplier = definition.apply(
                                    closeRangePlaybackMultiplier,
                                    option.dispatcherDelta());
                    case MEDIUM_RANGE_PLAYBACK_MULTIPLIER ->
                            mediumRangePlaybackMultiplier = definition.apply(
                                    mediumRangePlaybackMultiplier,
                                    option.dispatcherDelta());
                    case LONG_RANGE_PLAYBACK_MULTIPLIER ->
                            longRangePlaybackMultiplier = definition.apply(
                                    longRangePlaybackMultiplier,
                                    option.dispatcherDelta());
                    default -> throw new IllegalStateException(
                            "movement option leaked into attack playback list");
                }
            }
            for (RawSkillOption option : profile.projectileSpeedOptions()) {
                RawOptionDefinition definition = PROJECTILE_SPEED_OPTIONS.get(
                        option.optionId());
                switch (definition.runtimeKey()) {
                    case MEDIUM_RANGE_PROJECTILE_SPEED_ADD_RAW ->
                            mediumRangeProjectileSpeedAddRaw = definition.apply(
                                    mediumRangeProjectileSpeedAddRaw,
                                    option.dispatcherDeltaRaw());
                    case LONG_RANGE_PROJECTILE_SPEED_ADD_RAW ->
                            longRangeProjectileSpeedAddRaw = definition.apply(
                                    longRangeProjectileSpeedAddRaw,
                                    option.dispatcherDeltaRaw());
                    default -> throw new IllegalStateException(
                            "non-projectile option leaked into projectile list");
                }
            }
            for (RawSkillOption option : profile.attackRangeOptions()) {
                RawOptionDefinition definition = ATTACK_RANGE_OPTIONS.get(
                        option.optionId());
                switch (definition.runtimeKey()) {
                    case MEDIUM_RANGE_ATTACK_RANGE_ADD_RAW ->
                            mediumRangeAttackRangeAddRaw = definition.apply(
                                    mediumRangeAttackRangeAddRaw,
                                    option.dispatcherDeltaRaw());
                    case LONG_RANGE_ATTACK_RANGE_ADD_RAW ->
                            longRangeAttackRangeAddRaw = definition.apply(
                                    longRangeAttackRangeAddRaw,
                                    option.dispatcherDeltaRaw());
                    default -> throw new IllegalStateException(
                            "non-range option leaked into attack range list");
                }
            }
            for (RawSkillOption option : profile.shieldRoutingOptions()) {
                RawOptionDefinition definition = SHIELD_ROUTING_OPTIONS.get(option.optionId());
                if (definition.runtimeKey() == RawRuntimeKey.TARGET_RANGE_TYPE3_BONUS_RAW) {
                    targetRangeType3BonusRaw = definition.apply(
                            targetRangeType3BonusRaw, option.dispatcherDeltaRaw());
                }
            }
            for (RawSkillOption option : profile.unitSpOptions()) {
                RawOptionDefinition definition = UNIT_SP_OPTIONS.get(option.optionId());
                if (definition.runtimeKey() == RawRuntimeKey.UNIT_SP_CASE3_BONUS_RAW) {
                    unitSpCase3BonusRaw = definition.apply(
                            unitSpCase3BonusRaw, option.dispatcherDeltaRaw());
                }
            }
        }
        return new ResolvedLoadout(
                skillIds, jumpScale, animationRateBonus, quickStepScale, gravityScale,
                diveAccelerationScale,
                meleeSphereRadiusMultiplier, sightRangeAdditionRaw,
                stealthIdleEnabled, stealthIdleThresholdSourceUpdates,
                closeRangePlaybackMultiplier, mediumRangePlaybackMultiplier,
                longRangePlaybackMultiplier, mediumRangeProjectileSpeedAddRaw,
                longRangeProjectileSpeedAddRaw,
                true, 0, 0, targetRangeType3BonusRaw, false,
                unitSpCase3BonusRaw, true, true,
                mediumRangeAttackRangeAddRaw, longRangeAttackRangeAddRaw, meleeTrackingRangeMultiplier);
    }

    private static Map<Integer, OptionDefinition> parseOptionDefinitions(
            JsonObject root, String member) {
        Map<Integer, OptionDefinition> result = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry
                : root.getAsJsonObject(member).entrySet()) {
            JsonObject value = entry.getValue().getAsJsonObject();
            int optionId = value.get("optionId").getAsInt();
            if (optionId != Integer.parseInt(entry.getKey())) {
                throw new IllegalArgumentException(member + " identity drift");
            }
            OptionDefinition definition = new OptionDefinition(
                    optionId,
                    RuntimeKey.fromJson(value.get("runtimeKey").getAsString()),
                    value.get("target").getAsString(),
                    value.get("default").getAsFloat(),
                    value.get("valueScale").getAsFloat(),
                    value.get("applyTypeRaw").getAsInt(),
                    value.get("applicabilityClassRaw").getAsInt(),
                    value.get("minimumRaw").getAsInt(),
                    value.get("maximumRaw").getAsInt(),
                    value.get("clampMinimum").getAsFloat(),
                    value.get("clampMaximum").getAsFloat(),
                    value.get("dispatcherBranch").getAsString());
            boolean sourceStealthFeature18 = definition.runtimeKey()
                    == RuntimeKey.STEALTH_IDLE_THRESHOLD_SOURCE_UPDATES
                    && definition.applicabilityClassRaw() == 18;
            if (definition.applyTypeRaw() != 0
                    || (definition.applicabilityClassRaw() != 0
                            && !sourceStealthFeature18)) {
                throw new IllegalArgumentException(
                        "unsupported conditional scaled option: " + optionId);
            }
            result.put(optionId, definition);
        }
        return result;
    }

    private static List<SkillOption> parseSkillOptions(
            JsonObject profile, String member,
            Map<Integer, OptionDefinition> definitions,
            boolean requireAttackRuntimeKey) {
        List<SkillOption> result = new ArrayList<>();
        for (JsonElement element : profile.getAsJsonArray(member)) {
            JsonObject option = element.getAsJsonObject();
            int optionId = option.get("optionId").getAsInt();
            OptionDefinition definition = definitions.get(optionId);
            if (definition == null
                    || definition.runtimeKey().isAttackPlayback()
                    != requireAttackRuntimeKey) {
                throw new IllegalArgumentException(
                        "unknown or misrouted scaled custom option " + optionId);
            }
            int rawValue = option.get("rawValue").getAsInt();
            float dispatcherDelta = option.get("dispatcherDelta").getAsFloat();
            List<Integer> auxiliary = new ArrayList<>();
            for (JsonElement auxiliaryValue
                    : option.getAsJsonArray("auxiliaryValuesRaw")) {
                auxiliary.add(auxiliaryValue.getAsInt());
            }
            int dispatcherRaw = definition.runtimeKey().usesFirstAuxiliary()
                    ? auxiliary.getFirst() : rawValue;
            if (Math.abs(dispatcherDelta - dispatcherRaw * definition.valueScale())
                    > 0.00001f) {
                throw new IllegalArgumentException("scaled dispatcher delta drift");
            }
            result.add(new SkillOption(
                    option.get("slot").getAsInt(), optionId,
                    option.get("valueTypeRaw").getAsInt(), rawValue,
                    List.copyOf(auxiliary), dispatcherDelta));
        }
        result.sort(java.util.Comparator.comparingInt(SkillOption::slot));
        return List.copyOf(result);
    }

    private static float defaultValue(RuntimeKey key) {
        if (OPTIONS.isEmpty()) {
            return switch (key) {
                case ANIMATION_RATE_BONUS,
                        SIGHT_RANGE_ADDITION_RAW,
                        STEALTH_IDLE_THRESHOLD_SOURCE_UPDATES -> 0.0f;
                default -> 1.0f;
            };
        }
        return OPTIONS.values().stream()
                .filter(option -> option.runtimeKey() == key)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("missing movement option " + key))
                .defaultValue();
    }

    private static Map<Integer, RawOptionDefinition> parseRawOptionDefinitions(
            JsonObject root, String member, boolean requireResolvedConsumer) {
        Map<Integer, RawOptionDefinition> result = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry
                : root.getAsJsonObject(member).entrySet()) {
            JsonObject value = entry.getValue().getAsJsonObject();
            int optionId = value.get("optionId").getAsInt();
            if (optionId != Integer.parseInt(entry.getKey())) {
                throw new IllegalArgumentException(member + " identity drift");
            }
            RawOptionDefinition definition = new RawOptionDefinition(
                    optionId,
                    RawRuntimeKey.fromJson(value.get("runtimeKey").getAsString()),
                    value.get("target").getAsString(),
                    value.get("defaultRaw").getAsInt(),
                    value.get("applyTypeRaw").getAsInt(),
                    value.get("applicabilityClassRaw").getAsInt(),
                    value.get("minimumRaw").getAsInt(),
                    value.get("maximumRaw").getAsInt(),
                    value.has("setterFunction")
                            ? value.get("setterFunction").getAsString()
                            : value.get("dispatcherBranch").getAsString(),
                    value.has("additionMode")
                            ? value.get("additionMode").getAsString()
                            : "signedInt32AddWrap",
                    requireResolvedConsumer);
            if (definition.applyTypeRaw() != 0
                    || (requireResolvedConsumer && definition.applicabilityClassRaw() != 0)) {
                throw new IllegalArgumentException(
                        "unsupported conditional raw custom option: " + optionId);
            }
            String expectedAdditionMode =
                    definition.runtimeKey() == RawRuntimeKey.LONG_RANGE_ATTACK_RANGE_ADD_RAW
                            ? "float32AddThenCvttss2si" : "signedInt32AddWrap";
            if (!expectedAdditionMode.equals(definition.additionMode())) {
                throw new IllegalArgumentException(
                        "raw custom arithmetic drift: " + optionId);
            }
            result.put(optionId, definition);
        }
        return result;
    }

    private static List<RawSkillOption> parseRawSkillOptions(
            JsonObject profile, String member,
            Map<Integer, RawOptionDefinition> definitions,
            boolean hasExplicitDispatcherDelta) {
        List<RawSkillOption> result = new ArrayList<>();
        for (JsonElement element : profile.getAsJsonArray(member)) {
            JsonObject option = element.getAsJsonObject();
            int optionId = option.get("optionId").getAsInt();
            if (!definitions.containsKey(optionId)) {
                throw new IllegalArgumentException("unknown raw custom option " + optionId);
            }
            int rawValue = option.get("rawValue").getAsInt();
            int dispatcherDeltaRaw = hasExplicitDispatcherDelta
                    ? option.get("dispatcherDeltaRaw").getAsInt() : rawValue;
            if (dispatcherDeltaRaw != rawValue) {
                throw new IllegalArgumentException("raw custom dispatcher delta drift");
            }
            List<Integer> auxiliary = new ArrayList<>();
            for (JsonElement auxiliaryValue : option.getAsJsonArray("auxiliaryValuesRaw")) {
                auxiliary.add(auxiliaryValue.getAsInt());
            }
            result.add(new RawSkillOption(
                    option.get("slot").getAsInt(), optionId,
                    option.get("valueTypeRaw").getAsInt(), rawValue,
                    List.copyOf(auxiliary), dispatcherDeltaRaw));
        }
        result.sort(java.util.Comparator.comparingInt(RawSkillOption::slot));
        return List.copyOf(result);
    }

    private static int defaultRawValue(
            Map<Integer, RawOptionDefinition> definitions, RawRuntimeKey key) {
        if (definitions.isEmpty()) return 0;
        return definitions.values().stream()
                .filter(option -> option.runtimeKey() == key)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("missing raw custom option " + key))
                .defaultRaw();
    }

    public static String serialize(List<Integer> skillIds) {
        return skillIds.stream().map(String::valueOf)
                .collect(java.util.stream.Collectors.joining(","));
    }

    public static List<Integer> parseLoadout(String serialized) {
        if (serialized == null || serialized.isBlank()) return List.of();
        List<Integer> result = new ArrayList<>();
        for (String token : serialized.split(",", -1)) {
            if (token.isBlank()) throw new IllegalArgumentException("blank loadout skill id");
            result.add(Integer.parseInt(token.trim()));
        }
        resolve(result);
        return List.copyOf(result);
    }

    public enum RuntimeKey {
        JUMP_SCALE("jumpScale"),
        ANIMATION_RATE_BONUS("animationRateBonus"),
        QUICK_STEP_SCALE("quickStepScale"),
        GRAVITY_SCALE("gravityScale"),
        DIVE_ACCELERATION_SCALE("diveAccelerationScale"),
        MELEE_SPHERE_RADIUS_MULTIPLIER("meleeSphereRadiusMultiplier"),
        MELEE_TRACKING_RANGE_MULTIPLIER("meleeTrackingRangeMultiplier"),
        SIGHT_RANGE_ADDITION_RAW("sightRangeAdditionRaw"),
        STEALTH_IDLE_THRESHOLD_SOURCE_UPDATES(
                "stealthIdleThresholdSourceUpdates"),
        CLOSE_RANGE_PLAYBACK_MULTIPLIER("closeRangePlaybackMultiplier"),
        MEDIUM_RANGE_PLAYBACK_MULTIPLIER("mediumRangePlaybackMultiplier"),
        LONG_RANGE_PLAYBACK_MULTIPLIER("longRangePlaybackMultiplier");

        private final String json;

        RuntimeKey(String json) { this.json = json; }

        static RuntimeKey fromJson(String value) {
            for (RuntimeKey key : values()) if (key.json.equals(value)) return key;
            throw new IllegalArgumentException("unknown movement runtime key " + value);
        }

        boolean isAttackPlayback() {
            return this == CLOSE_RANGE_PLAYBACK_MULTIPLIER
                    || this == MEDIUM_RANGE_PLAYBACK_MULTIPLIER
                    || this == LONG_RANGE_PLAYBACK_MULTIPLIER;
        }

        boolean usesFirstAuxiliary() {
            return this == DIVE_ACCELERATION_SCALE
                    || this == STEALTH_IDLE_THRESHOLD_SOURCE_UPDATES;
        }
    }

    public enum RawRuntimeKey {
        TARGET_RANGE_TYPE3_BONUS_RAW("targetRangeType3BonusRaw"),
        UNIT_SP_CASE3_BONUS_RAW("unitSpCase3BonusRaw"),
        MEDIUM_RANGE_PROJECTILE_SPEED_ADD_RAW(
                "mediumRangeProjectileSpeedAddRaw"),
        LONG_RANGE_PROJECTILE_SPEED_ADD_RAW(
                "longRangeProjectileSpeedAddRaw"),
        MEDIUM_RANGE_ATTACK_RANGE_ADD_RAW(
                "mediumRangeAttackRangeAddRaw"),
        LONG_RANGE_ATTACK_RANGE_ADD_RAW(
                "longRangeAttackRangeAddRaw");

        private final String json;

        RawRuntimeKey(String json) { this.json = json; }

        static RawRuntimeKey fromJson(String value) {
            for (RawRuntimeKey key : values()) if (key.json.equals(value)) return key;
            throw new IllegalArgumentException("unknown raw custom runtime key " + value);
        }
    }

    public record OptionDefinition(
            int optionId, RuntimeKey runtimeKey, String target,
            float defaultValue, float valueScale,
            int applyTypeRaw, int applicabilityClassRaw,
            int minimumRaw, int maximumRaw,
            float clampMinimum, float clampMaximum,
            String dispatcherBranch) {
        float apply(float current, float delta) {
            return Math.max(clampMinimum, Math.min(clampMaximum, current + delta));
        }
    }

    public record SkillOption(
            int slot, int optionId, int valueTypeRaw, int rawValue,
            List<Integer> auxiliaryValuesRaw, float dispatcherDelta) {}

    public record RawOptionDefinition(
            int optionId, RawRuntimeKey runtimeKey, String target,
            int defaultRaw, int applyTypeRaw, int applicabilityClassRaw,
            int minimumRaw, int maximumRaw, String setterFunction,
            String additionMode, boolean consumerResolved) {
        int apply(int current, int delta) {
            int applied;
            if (runtimeKey == RawRuntimeKey.LONG_RANGE_ATTACK_RANGE_ADD_RAW) {
                if (!"float32AddThenCvttss2si".equals(additionMode)) {
                    throw new IllegalStateException("long range arithmetic drift");
                }
                float sum = (float) current + (float) delta;
                applied = !Float.isFinite(sum)
                        || sum >= 2147483648.0f || sum < -2147483648.0f
                        ? Integer.MIN_VALUE : (int) sum;
            } else {
                if (!"signedInt32AddWrap".equals(additionMode)) {
                    throw new IllegalStateException("raw integer arithmetic drift");
                }
                // Java int addition preserves the source x86 ADD modulo-2^32 result.
                applied = current + delta;
            }
            if (maximumRaw != 0 && applied > maximumRaw) return maximumRaw;
            if (minimumRaw != 0 && applied < minimumRaw) return minimumRaw;
            return applied;
        }
    }

    public record RawSkillOption(
            int slot, int optionId, int valueTypeRaw, int rawValue,
            List<Integer> auxiliaryValuesRaw, int dispatcherDeltaRaw) {}

    public record SkillProfile(
            int skillId, String name, List<SkillOption> options,
            List<SkillOption> attackPlaybackOptions,
            List<RawSkillOption> projectileSpeedOptions,
            List<RawSkillOption> attackRangeOptions,
            List<RawSkillOption> shieldRoutingOptions,
            List<RawSkillOption> unitSpOptions) {}

    public record ResolvedLoadout(
            List<Integer> skillIds,
            float jumpScale,
            float animationRateBonus,
            float quickStepScale,
            float gravityScale,
            float diveAccelerationScale,
            float meleeSphereRadiusMultiplier,
            float sightRangeAdditionRaw,
            boolean stealthIdleEnabled,
            int stealthIdleThresholdSourceUpdates,
            float closeRangePlaybackMultiplier,
            float mediumRangePlaybackMultiplier,
            float longRangePlaybackMultiplier,
            int mediumRangeProjectileSpeedAddRaw,
            int longRangeProjectileSpeedAddRaw,
            boolean shieldRoutingInputsResolved,
            int attackerShieldRateModifierRaw,
            int targetRangeType2BonusRaw,
            int targetRangeType3BonusRaw,
            boolean attackerType3BypassFlag,
            int unitSpCase3BonusRaw,
            boolean unitSpSourceConsumerResolved,
            boolean unitSpRuntimeConsumed,
            int mediumRangeAttackRangeAddRaw,
            int longRangeAttackRangeAddRaw,
            float meleeTrackingRangeMultiplier) {
        /**
         * Compatibility constructor for existing test fixtures. The appended zeros
         * are adapter defaults only; bundled typed fields remain source-authored.
         */
        public ResolvedLoadout(
                List<Integer> skillIds,
                float jumpScale,
                float animationRateBonus,
                float quickStepScale,
                float gravityScale,
                float diveAccelerationScale,
                float meleeSphereRadiusMultiplier,
                float sightRangeAdditionRaw,
                boolean stealthIdleEnabled,
                int stealthIdleThresholdSourceUpdates,
                float closeRangePlaybackMultiplier,
                float mediumRangePlaybackMultiplier,
                float longRangePlaybackMultiplier,
                int mediumRangeProjectileSpeedAddRaw,
                int longRangeProjectileSpeedAddRaw,
                boolean shieldRoutingInputsResolved,
                int attackerShieldRateModifierRaw,
                int targetRangeType2BonusRaw,
                int targetRangeType3BonusRaw,
                boolean attackerType3BypassFlag,
                int unitSpCase3BonusRaw,
                boolean unitSpSourceConsumerResolved,
                boolean unitSpRuntimeConsumed) {
            this(skillIds, jumpScale, animationRateBonus, quickStepScale, gravityScale,
                    diveAccelerationScale, meleeSphereRadiusMultiplier,
                    sightRangeAdditionRaw, stealthIdleEnabled,
                    stealthIdleThresholdSourceUpdates,
                    closeRangePlaybackMultiplier, mediumRangePlaybackMultiplier,
                    longRangePlaybackMultiplier, mediumRangeProjectileSpeedAddRaw,
                    longRangeProjectileSpeedAddRaw, shieldRoutingInputsResolved,
                    attackerShieldRateModifierRaw, targetRangeType2BonusRaw,
                    targetRangeType3BonusRaw, attackerType3BypassFlag,
                    unitSpCase3BonusRaw, unitSpSourceConsumerResolved,
                    unitSpRuntimeConsumed, 0, 0, 1.0f);
        }

        public static final ResolvedLoadout EMPTY = new ResolvedLoadout(
                List.of(), 1.0f, 0.0f, 1.0f, 1.0f, 1.0f, 1.0f,
                0.0f,
                false, 0,
                1.0f, 1.0f, 1.0f, 0, 0,
                true, 0, 0, 0, false, 0, true, true, 0, 0, 1.0f);
    }
}
