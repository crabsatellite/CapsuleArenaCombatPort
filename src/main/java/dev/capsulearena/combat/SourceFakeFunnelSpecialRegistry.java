package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;

/** Current-client SetSpecialAttackFunnelEffect -> CFakeFunnel profiles. */
public final class SourceFakeFunnelSpecialRegistry {
    private static final String RESOURCE =
            ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/fake-funnel-specials.json");
    private static Map<Integer, Profile> profiles;

    private SourceFakeFunnelSpecialRegistry() {}

    public record Profile(
            int weaponId,
            Set<Integer> unitIds,
            String scriptFile,
            String function,
            String prototypeSha256,
            int enablePc,
            int disablePc,
            int startActionIndex,
            int endActionIndex,
            List<String> actionNames,
            int actorCount,
            List<Integer> fakeFunnelIds,
            int speedRateRaw,
            int rangeRaw,
            int actorRecordId,
            float actorScaleRaw,
            List<String> actorModelSlots,
            int randomWaitModulo,
            List<ActorAction> selectedActorActions) {

        public Profile {
            unitIds = Collections.unmodifiableSet(new LinkedHashSet<>(unitIds));
            actionNames = List.copyOf(actionNames);
            fakeFunnelIds = List.copyOf(fakeFunnelIds);
            actorModelSlots = List.copyOf(actorModelSlots);
            selectedActorActions = List.copyOf(selectedActorActions);
            if (weaponId <= 0 || unitIds.isEmpty() || scriptFile.isBlank()
                    || function.isBlank() || prototypeSha256.isBlank()
                    || enablePc < 0 || disablePc <= enablePc
                    || startActionIndex < 0 || endActionIndex < startActionIndex
                    || endActionIndex >= actionNames.size()
                    || actorCount < 1 || actorCount != fakeFunnelIds.size()
                    || speedRateRaw <= 0 || rangeRaw <= 0 || actorRecordId <= 0
                    || !(actorScaleRaw > 0.0f) || actorModelSlots.size() != 6
                    || randomWaitModulo != 30
                    || selectedActorActions.size() != actorCount
                    || selectedActorActions.stream().anyMatch(action ->
                        action.attackPointFrames().isEmpty()
                                || action.attackPointFrames().size()
                                    != action.attackPointMinecraftTicks().size()
                                || action.attackSoundPath().isBlank())) {
                throw new IllegalArgumentException("invalid source fake-funnel profile");
            }
        }

        public boolean activeAtActionIndex(int index) {
            return index >= startActionIndex && index <= endActionIndex;
        }

        public String modelPathForFakeFunnelId(int funnelId) {
            if (funnelId < 0 || funnelId >= actorModelSlots.size()) {
                return actorModelSlots.getFirst();
            }
            return actorModelSlots.get(funnelId);
        }

        public ActorAction actorActionForFakeFunnelId(int funnelId) {
            int index = fakeFunnelIds.indexOf(funnelId);
            return index >= 0 ? selectedActorActions.get(index)
                    : selectedActorActions.getFirst();
        }

        /** Compatibility accessor for the first selected actor's first pulse. */
        public int attackPointMinecraftTicks() {
            return selectedActorActions.getFirst()
                    .attackPointMinecraftTicks().getFirst();
        }

        /** Compatibility accessor for the first selected actor. */
        public String attackSoundPath() {
            return selectedActorActions.getFirst().attackSoundPath();
        }
    }

    public record ActorAction(
            String modelPath,
            List<Integer> attackPointFrames,
            List<Integer> attackPointMinecraftTicks,
            String attackSoundPath) {
        public ActorAction {
            attackPointFrames = List.copyOf(attackPointFrames);
            attackPointMinecraftTicks = List.copyOf(attackPointMinecraftTicks);
            if (modelPath.isBlank() || attackPointFrames.isEmpty()
                    || attackPointFrames.size() != attackPointMinecraftTicks.size()
                    || attackSoundPath.isBlank()) {
                throw new IllegalArgumentException("invalid fake-funnel actor action");
            }
            int previousFrame = -1;
            int previousTick = -1;
            for (int index = 0; index < attackPointFrames.size(); index++) {
                int frame = attackPointFrames.get(index);
                int tick = attackPointMinecraftTicks.get(index);
                if (frame <= previousFrame || tick < previousTick || tick < 0) {
                    throw new IllegalArgumentException(
                            "unordered fake-funnel attack points");
                }
                previousFrame = frame;
                previousTick = tick;
            }
        }
    }

    public static Profile forWeapon(int weaponId) {
        ensureLoaded();
        return profiles.get(weaponId);
    }

    public static Map<Integer, Profile> all() {
        ensureLoaded();
        return profiles;
    }

    private static synchronized void ensureLoaded() {
        if (profiles != null) return;
        try (InputStream stream = dev.capsulearena.content.PrivateContentStreams.open(RESOURCE)) {
            if (stream == null) {
                throw new IllegalStateException("missing fake-funnel runtime: " + RESOURCE);
            }
            install(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException("failed to load fake-funnel runtime", exception);
        }
    }

    public static synchronized void install(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (root.get("schemaVersion").getAsInt() != 1) {
            throw new IllegalArgumentException("unsupported fake-funnel schema");
        }
        Map<Integer, Profile> parsed = new LinkedHashMap<>();
        for (JsonElement element : root.getAsJsonArray("profiles")) {
            JsonObject value = element.getAsJsonObject();
            int weaponId = value.get("weaponId").getAsInt();
            Set<Integer> unitIds = new LinkedHashSet<>();
            for (JsonElement unit : value.getAsJsonArray("unitIds")) {
                unitIds.add(unit.getAsInt());
            }
            List<String> actions = strings(value.getAsJsonArray("actionNames"));
            List<Integer> fakeIds = integers(value.getAsJsonArray("fakeFunnelIds"));
            List<String> models = strings(value.getAsJsonArray("resolvedActorModelSlots"));
            List<ActorAction> actorActions = new ArrayList<>();
            for (JsonElement actorElement
                    : value.getAsJsonArray("selectedActorActions")) {
                JsonObject actor = actorElement.getAsJsonObject();
                actorActions.add(new ActorAction(
                        actor.get("modelPath").getAsString(),
                        integers(actor.getAsJsonArray("attackPointFrames")),
                        integers(actor.getAsJsonArray(
                                "attackPointMinecraftTicks")),
                        actor.get("attackSoundPath").getAsString()));
            }
            Profile profile = new Profile(
                    weaponId, unitIds,
                    value.get("scriptFile").getAsString(),
                    value.get("function").getAsString(),
                    value.get("prototypeSha256").getAsString(),
                    value.get("enablePc").getAsInt(),
                    value.get("disablePc").getAsInt(),
                    value.get("startActionIndex").getAsInt(),
                    value.get("endActionIndex").getAsInt(),
                    actions,
                    value.get("actorCountRaw7C").getAsInt(),
                    fakeIds,
                    value.get("speedRateRaw").getAsInt(),
                    value.get("rangeRaw").getAsInt(),
                    value.get("resolvedActorRecordId").getAsInt(),
                    value.get("actorScaleRaw").getAsFloat(),
                    models,
                    value.get("randomWaitModulo").getAsInt(),
                    actorActions);
            if (parsed.put(weaponId, profile) != null) {
                throw new IllegalArgumentException("duplicate fake-funnel weapon " + weaponId);
            }
        }
        if (parsed.size() != 47) {
            throw new IllegalArgumentException("fake-funnel weapon corpus drift");
        }
        profiles = Collections.unmodifiableMap(parsed);
    }

    private static List<String> strings(JsonArray array) {
        List<String> values = new ArrayList<>();
        for (JsonElement element : array) values.add(element.getAsString());
        return values;
    }

    private static List<Integer> integers(JsonArray array) {
        List<Integer> values = new ArrayList<>();
        for (JsonElement element : array) values.add(element.getAsInt());
        return values;
    }
}
