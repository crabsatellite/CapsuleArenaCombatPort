package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Literal owner-axis OBS motion for zero-damage utility weapon actions. */
public final class SourceWeaponActionMotion {
    private static final String RESOURCE =
            ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/weapon-action-motion.json");
    private static final Map<Integer, Profile> PROFILES = new LinkedHashMap<>();
    private static boolean loaded;

    private SourceWeaponActionMotion() {}

    @Nullable
    public static synchronized Profile get(int weaponId) {
        ensureLoaded();
        return PROFILES.get(weaponId);
    }

    public static synchronized Map<Integer, Profile> profiles() {
        ensureLoaded();
        return Collections.unmodifiableMap(PROFILES);
    }

    private static void ensureLoaded() {
        if (loaded) return;
        try (InputStream stream = dev.capsulearena.content.PrivateContentStreams.open(RESOURCE)) {
            if (stream == null) throw new IllegalStateException(
                    "missing weapon action-motion registry");
            JsonObject root = JsonParser.parseString(
                    new String(stream.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            if (root.get("schemaVersion").getAsInt() != 1) {
                throw new IllegalArgumentException(
                        "unsupported weapon action-motion schema");
            }
            Map<Integer, Profile> parsed = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry
                    : root.getAsJsonObject("profiles").entrySet()) {
                JsonObject value = entry.getValue().getAsJsonObject();
                int weaponId = value.get("weaponId").getAsInt();
                if (weaponId != Integer.parseInt(entry.getKey())) {
                    throw new IllegalArgumentException(
                            "weapon action-motion identity drift");
                }
                ArrayList<Event> events = new ArrayList<>();
                for (JsonElement element : value.getAsJsonArray("ownerMotionEvents")) {
                    JsonObject event = element.getAsJsonObject();
                    events.add(new Event(
                            event.get("frame").getAsInt(),
                            event.get("minecraftTick").getAsInt(),
                            Axis.fromId(event.get("axis").getAsString()),
                            event.get("distanceRaw").getAsFloat()));
                }
                Profile profile = new Profile(
                        weaponId,
                        value.get("weaponName").getAsString(),
                        value.get("action").getAsString(),
                        value.get("animationId").getAsString(),
                        value.get("animationFrameCount").getAsInt(),
                        value.get("playbackRate").getAsFloat(),
                        events,
                        value.get("forwardDistanceRawTotal").getAsFloat(),
                        value.get("minecraftDistanceTotal").getAsFloat(),
                        value.get("runtimeStatus").getAsString());
                if (!profile.runtimeReady()) {
                    throw new IllegalArgumentException(
                            "weapon action-motion profile is not runtime ready: " + weaponId);
                }
                parsed.put(weaponId, profile);
            }
            if (parsed.size() != root.get("profileCount").getAsInt()) {
                throw new IllegalArgumentException(
                        "weapon action-motion profile count drift");
            }
            PROFILES.clear();
            PROFILES.putAll(parsed);
            loaded = true;
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "failed to load weapon action-motion registry", exception);
        }
    }

    public enum Axis {
        FORWARD("forward"), RIGHT("right"), UP("up");

        private final String id;

        Axis(String id) { this.id = id; }

        static Axis fromId(String id) {
            for (Axis value : values()) {
                if (value.id.equals(id)) return value;
            }
            throw new IllegalArgumentException("unknown owner motion axis: " + id);
        }
    }

    public record Event(int frame, int minecraftTick, Axis axis, float distanceRaw) {
        public Event {
            if (frame < 0 || minecraftTick <= 0 || axis == null
                    || !Float.isFinite(distanceRaw)) {
                throw new IllegalArgumentException("invalid owner motion event");
            }
        }
    }

    public record Step(float forwardRaw, float rightRaw, float upRaw) {
        public static final Step ZERO = new Step(0.0f, 0.0f, 0.0f);

        public boolean isZero() {
            return forwardRaw == 0.0f && rightRaw == 0.0f && upRaw == 0.0f;
        }
    }

    public record Profile(
            int weaponId,
            String weaponName,
            String action,
            String animationId,
            int animationFrameCount,
            float playbackRate,
            List<Event> events,
            float forwardDistanceRawTotal,
            float minecraftDistanceTotal,
            String runtimeStatus) {
        public Profile {
            events = events == null ? List.of() : List.copyOf(events);
        }

        public boolean runtimeReady() {
            return weaponId > 0 && !action.isBlank() && !animationId.isBlank()
                    && animationFrameCount > 0
                    && Float.isFinite(playbackRate) && playbackRate > 0.0f
                    && !events.isEmpty()
                    && "source-owner-motion-runtime-consumed".equals(runtimeStatus);
        }

        public Step stepAtMinecraftTick(int tick) {
            if (tick <= 0) return Step.ZERO;
            float forward = 0.0f;
            float right = 0.0f;
            float up = 0.0f;
            for (Event event : events) {
                if (event.minecraftTick() != tick) continue;
                switch (event.axis()) {
                    case FORWARD -> forward += event.distanceRaw();
                    case RIGHT -> right += event.distanceRaw();
                    case UP -> up += event.distanceRaw();
                }
            }
            return new Step(forward, right, up);
        }
    }
}
