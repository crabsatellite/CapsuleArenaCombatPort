package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Current-client Feature-39 authorization gate for stealing Type-2 CFunnel actors. */
public final class SourceFunnelStealRuntime {
    public static final int FEATURE_RAW = 39;
    public static final int TYPE2_ACTOR_RAW = 2;
    public static final int STRICT_RADIUS_RAW = 1200;
    public static final int REQUEST_OPCODE = 0x0639;
    public static final int REQUEST_SIZE = 0x11;
    public static final int TARGET_CHANGE_OBJECT_MESSAGE = 0x5E;
    private static final String RESOURCE =
            ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/funnel-steal-runtime.json");
    private static Map<Integer, Profile> profiles;
    private static Set<Integer> eligibleUnitIds;
    private static Set<Integer> currentEligibleUnitIds;

    private SourceFunnelStealRuntime() {}

    public record Profile(
            int skillId,
            int featureRaw,
            int activationTypeRaw,
            int activationValueRaw,
            Set<Integer> currentPackagedUnitIds) {
        public Profile {
            currentPackagedUnitIds = Collections.unmodifiableSet(
                    new LinkedHashSet<>(currentPackagedUnitIds));
            if (skillId <= 0 || featureRaw != FEATURE_RAW
                    || (activationTypeRaw != 0 && activationTypeRaw != 1
                    && activationTypeRaw != 2 && activationTypeRaw != 6)) {
                throw new IllegalArgumentException("invalid source funnel-steal profile");
            }
        }

        /** 0x0066E290 uses integer-truncated current HP percent for types 1/2. */
        public boolean isActive(float health, float maximumHealth) {
            if (activationTypeRaw == 0 || activationTypeRaw == 6) return true;
            if (!Float.isFinite(health) || !Float.isFinite(maximumHealth)
                    || maximumHealth <= 0.0f) return false;
            int currentPercent = (int) (Math.max(0.0f, health) * 100.0f / maximumHealth);
            return currentPercent <= activationValueRaw;
        }
    }

    public static Map<Integer, Profile> all() {
        ensureLoaded();
        return profiles;
    }

    public static Profile forSkill(int skillId) {
        ensureLoaded();
        return profiles.get(skillId);
    }

    public static boolean isClientEligibleUnitId(int unitId) {
        ensureLoaded();
        return eligibleUnitIds.contains(unitId);
    }

    public static Set<Integer> currentEligiblePackagedUnitIds() {
        ensureLoaded();
        return currentEligibleUnitIds;
    }

    public static boolean hasActiveFeature39(
            List<Integer> sourceSkillRefs, float health, float maximumHealth) {
        if (sourceSkillRefs == null || sourceSkillRefs.isEmpty()) return false;
        ensureLoaded();
        for (int skillId : sourceSkillRefs) {
            Profile profile = profiles.get(skillId);
            if (profile != null && profile.isActive(health, maximumHealth)) {
                return true;
            }
        }
        return false;
    }

    /** CUnit E90 Feature39 comes from active effects, not a reference/HP alone. */
    public static boolean hasSelectedFeature39(List<Integer> activeSkillIds) {
        if(activeSkillIds==null)return false;
        ensureLoaded();
        return activeSkillIds.stream().anyMatch(profiles::containsKey);
    }

    /**
     * Integrated-server carrier for the client eligibility/range gate and the
     * current BattleServer's active-skill, alive, indexed-funnel and non-inert
     * validation chain. Actor creation and the Shooting-only call site supply
     * the server weapon/funnel-record preconditions.
     */
    public static boolean canTransfer(
            int actorTypeRaw,
            boolean alreadyRequested,
            boolean alreadyStolen,
            boolean originalOwnerAlive,
            boolean candidateAlive,
            boolean clientEligibleUnit,
            boolean feature39Active,
            double sourceDistanceRaw) {
        return actorTypeRaw == TYPE2_ACTOR_RAW
                && !alreadyRequested && !alreadyStolen
                && originalOwnerAlive && candidateAlive && clientEligibleUnit
                && feature39Active
                && Double.isFinite(sourceDistanceRaw)
                && sourceDistanceRaw < STRICT_RADIUS_RAW;
    }

    /** A2A 4C2586/4C2656/4C2662 revalidates record state and the remapped pilot.
     * The transfer-time client unit-id/range gates are not repeated at impact. */
    public static boolean admitsStolenHit(int actorTypeRaw, boolean shootingRecord,
                                         int requestCount, boolean stealingOwnerAlive,
                                         boolean feature39Active) {
        return actorTypeRaw == TYPE2_ACTOR_RAW && shootingRecord && requestCount == 1
                && stealingOwnerAlive && feature39Active;
    }

    public static boolean canTransferFang(
            boolean hijackable,
            boolean alreadyStolen,
            boolean originalOwnerAlive,
            boolean candidateAlive,
            boolean clientEligibleUnit,
            boolean feature39Active,
            double sourceDistanceRaw) {
        return hijackable
                && !alreadyStolen
                && originalOwnerAlive && candidateAlive && clientEligibleUnit
                && feature39Active
                && Double.isFinite(sourceDistanceRaw)
                && sourceDistanceRaw < STRICT_RADIUS_RAW;
    }

    public static boolean admitsStolenFangHit(boolean hijackable, boolean activeState,
                                             int requestCount, boolean stealingOwnerAlive,
                                             boolean feature39Active) {
        return hijackable && activeState && requestCount == 1
                && stealingOwnerAlive && feature39Active;
    }

    private static synchronized void ensureLoaded() {
        if (profiles != null) return;
        try (InputStream stream = dev.capsulearena.content.PrivateContentStreams.open(RESOURCE)) {
            if (stream == null) {
                profiles = Map.of();
                return;
            }
            install(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException("failed to load funnel-steal runtime", exception);
        }
    }

    public static synchronized void install(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (root.get("schemaVersion").getAsInt() != 1
                || root.get("featureRaw").getAsInt() != FEATURE_RAW
                || root.get("strictRadiusRaw").getAsInt() != STRICT_RADIUS_RAW
                || root.get("requestOpcode").getAsInt() != REQUEST_OPCODE
                || root.get("requestSize").getAsInt() != REQUEST_SIZE
                || root.get("targetChangeObjectMessage").getAsInt()
                != TARGET_CHANGE_OBJECT_MESSAGE) {
            throw new IllegalArgumentException("funnel-steal runtime identity drift");
        }
        Map<Integer, Profile> parsed = new LinkedHashMap<>();
        for (JsonElement element : root.getAsJsonArray("profiles")) {
            JsonObject value = element.getAsJsonObject();
            Set<Integer> unitIds = new LinkedHashSet<>();
            for (JsonElement unit : value.getAsJsonArray("packagedUnitIds")) {
                unitIds.add(unit.getAsInt());
            }
            Profile profile = new Profile(
                    value.get("skillId").getAsInt(),
                    value.get("featureRaw").getAsInt(),
                    value.get("activationTypeRaw").getAsInt(),
                    value.get("activationValueRaw").getAsInt(),
                    unitIds);
            if (parsed.put(profile.skillId(), profile) != null) {
                throw new IllegalArgumentException(
                        "duplicate funnel-steal skill " + profile.skillId());
            }
        }
        // The client's eligible units and the packaged eligible forms come from the table;
        // a distribution checks its exact corpus on its own export.
        Set<Integer> parsedEligible = new LinkedHashSet<>();
        for (JsonElement unit : root.getAsJsonArray("clientEligibleUnitIds")) {
            parsedEligible.add(unit.getAsInt());
        }
        Set<Integer> currentEligible = new LinkedHashSet<>();
        for (JsonElement unit : root.getAsJsonArray(
                "currentEligiblePackagedUnitIds")) {
            currentEligible.add(unit.getAsInt());
        }
        if (!parsedEligible.containsAll(currentEligible)) {
            throw new IllegalArgumentException("a packaged funnel-steal form is not client-eligible");
        }
        profiles = Collections.unmodifiableMap(parsed);
        eligibleUnitIds = Collections.unmodifiableSet(parsedEligible);
        currentEligibleUnitIds = Collections.unmodifiableSet(currentEligible);
    }
}
