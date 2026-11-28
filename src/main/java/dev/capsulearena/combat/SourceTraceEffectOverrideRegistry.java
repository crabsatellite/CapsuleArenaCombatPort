package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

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

/** Current-client SCP SetTraceEffect call graph plus the outer +0xA4 gate. */
public final class SourceTraceEffectOverrideRegistry {
    private static final String RESOURCE =
            ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/trace-effect-overrides.json");
    public static final String SUPPRESSED_EMPTY_BASE =
            "source-suppressed-empty-base-trace-path";
    public static final String REACHABLE_UNIQUE =
            "source-reachable-unique-override";
    private static Map<Integer, Profile> profiles;

    private SourceTraceEffectOverrideRegistry() {}

    public record Profile(
            int weaponId,
            String baseTraceEffectPath,
            List<String> overridePaths,
            int setterEventCount,
            String status,
            String effectiveTraceEffectPath) {
        public Profile {
            baseTraceEffectPath = clean(baseTraceEffectPath);
            overridePaths = overridePaths != null
                    ? List.copyOf(overridePaths) : List.of();
            status = clean(status);
            effectiveTraceEffectPath = clean(effectiveTraceEffectPath);
            if (weaponId <= 0 || setterEventCount <= 0 || overridePaths.isEmpty()
                    || status.isBlank()) {
                throw new IllegalArgumentException("invalid source trace override profile");
            }
            if (SUPPRESSED_EMPTY_BASE.equals(status)
                    && (!baseTraceEffectPath.isBlank()
                    || !effectiveTraceEffectPath.isBlank())) {
                throw new IllegalArgumentException("suppressed trace override escaped base gate");
            }
            if (REACHABLE_UNIQUE.equals(status)
                    && (baseTraceEffectPath.isBlank()
                    || overridePaths.size() != 1
                    || !effectiveTraceEffectPath.equals(overridePaths.getFirst()))) {
                throw new IllegalArgumentException("invalid reachable trace override");
            }
        }
    }

    public static String effectiveTraceEffectPath(int weaponId, String basePath) {
        String base = clean(basePath);
        Profile profile = forWeapon(weaponId);
        if (profile == null) return base;
        if (!profile.baseTraceEffectPath().equalsIgnoreCase(base)) {
            // Snapshot or generated-data mismatch: preserve the live literal
            // base path rather than applying an unrelated script override.
            return base;
        }
        return REACHABLE_UNIQUE.equals(profile.status())
                ? profile.effectiveTraceEffectPath() : base;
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
                throw new IllegalStateException("missing source trace override registry");
            }
            install(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "failed to load source trace override registry", exception);
        }
    }

    static synchronized void install(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        if (root.get("schemaVersion").getAsInt() != 1) {
            throw new IllegalArgumentException("unsupported trace override schema");
        }
        JsonObject summary = root.getAsJsonObject("summary");
        if (summary.get("scriptOverrideWeaponCount").getAsInt() != 47
                || summary.get("setterEventCount").getAsInt() != 218
                || summary.get("baseGateReachableWeaponCount").getAsInt() != 0
                || summary.get("sourceSuppressedWeaponCount").getAsInt() != 47) {
            throw new IllegalArgumentException("current trace override summary drift");
        }
        Map<Integer, Profile> parsed = new LinkedHashMap<>();
        for (JsonElement element : root.getAsJsonArray("entries")) {
            JsonObject value = element.getAsJsonObject();
            List<String> overrides = new ArrayList<>();
            for (JsonElement path : value.getAsJsonArray("overridePaths")) {
                overrides.add(path.getAsString());
            }
            Profile profile = new Profile(
                    value.get("weaponId").getAsInt(),
                    value.get("baseTraceEffectPath").getAsString(),
                    overrides,
                    value.get("setterEventCount").getAsInt(),
                    value.get("status").getAsString(),
                    value.get("effectiveTraceEffectPath").getAsString());
            if (parsed.put(profile.weaponId(), profile) != null) {
                throw new IllegalArgumentException(
                        "duplicate trace override weapon " + profile.weaponId());
            }
        }
        if (parsed.size() != 47 || parsed.values().stream().anyMatch(
                profile -> !SUPPRESSED_EMPTY_BASE.equals(profile.status()))) {
            throw new IllegalArgumentException("current trace override corpus drift");
        }
        profiles = Collections.unmodifiableMap(parsed);
    }

    private static String clean(String value) {
        return value != null ? value.trim() : "";
    }
}
