package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import java.util.Map;
import java.util.HashMap;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import com.google.gson.JsonParser;

/**
 * Current-client CreateFang weapon-to-actor join.
 *
 * <p>The hash-pinned {@code original client} consumes the weapon actor reference at
 * runtime offset {@code +0x61D}.  In its matching current table this is
 * {@code 0238.gdt int32 +0x61D}; the actor record is then resolved from
 * {@code 0240.gdt}.  These profiles deliberately do not reuse the older
 * {@code 0012.gdt +0x619} layout.</p>
 */
public record SourceFangActorProfile(
        int weaponId,
        int actorRecordId,
        int speedRateRaw,
        int rangeRaw,
        String modelPath,
        float scaleRaw,
        int actorTypeRaw,
        int contactLimit,
        int attackLimit,
        String initializerFunction,
        int volleyCount,
        boolean blockRelaunchWhileActive,
        boolean feature39Hijackable) {

    public SourceFangActorProfile(
            int weaponId,
            int actorRecordId,
            int speedRateRaw,
            int rangeRaw,
            String modelPath,
            float scaleRaw,
            int actorTypeRaw,
            int contactLimit,
            int attackLimit,
            String initializerFunction) {
        this(weaponId, actorRecordId, speedRateRaw, rangeRaw, modelPath, scaleRaw,
                actorTypeRaw, contactLimit, attackLimit, initializerFunction, 1, false, false);
    }

    private static final Map<Integer, SourceFangActorProfile> BY_WEAPON = load();

    private static Map<Integer, SourceFangActorProfile> load() {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/fang_actors.json");
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) return Map.of();
            var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.get("schemaVersion").getAsInt() != 1) throw new IllegalStateException("unsupported Fang corpus");
            var profiles = new HashMap<Integer, SourceFangActorProfile>();
            for (var entry : root.getAsJsonArray("weapons")) {
                var row = entry.getAsJsonObject();
                var profile = new SourceFangActorProfile(row.get("weaponId").getAsInt(),
                        row.get("actorRecordId").getAsInt(), row.get("speedRateRaw").getAsInt(),
                        row.get("rangeRaw").getAsInt(), row.get("actorModelPath").getAsString(),
                        row.get("actorScaleRaw").getAsFloat(), row.get("actorTypeRaw").getAsInt(),
                        row.get("contactLimit").getAsInt(), row.get("attackLimit").getAsInt(),
                        row.get("projectileInitFunction").getAsString(),
                        row.has("volleyCount") ? row.get("volleyCount").getAsInt() : 1,
                        row.has("blockRelaunchWhileActive") && row.get("blockRelaunchWhileActive").getAsBoolean(),
                        row.has("feature39Hijackable") && row.get("feature39Hijackable").getAsBoolean());
                if (profile.actorTypeRaw != 3 || profile.speedRateRaw <= 0 || profile.rangeRaw <= 0
                        || profile.contactLimit <= 0 || profile.attackLimit <= 0 || profile.volleyCount <= 0
                        || !(profile.scaleRaw > 0) || profiles.putIfAbsent(profile.weaponId, profile) != null)
                    throw new IllegalStateException("invalid/duplicate Fang actor " + profile.weaponId);
            }
            return Map.copyOf(profiles);
        } catch (Exception error) { throw new IllegalStateException("source Fang corpus unavailable", error); }
    }

    public static SourceFangActorProfile forWeapon(int weaponId) {
        return BY_WEAPON.get(weaponId);
    }

    public static Map<Integer, SourceFangActorProfile> all() {
        return BY_WEAPON;
    }

    /** FangInit02 is authenticated structurally but its script is not recovered; never impersonate Init01. */
    public boolean hasRecoveredInitializer() { return "FangInit01".equals(initializerFunction); }
}
