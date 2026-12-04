package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Current original client CUnit+2F7C, not 0011.gdt MasteredWeaponType.
 * 676960 consumes the first enabled CS only; 6749A0 and 670750 use ordered pairs. */
public final class SourceUnitAffinity {
    public static final int CONSTRUCTOR_DEFAULT = 0;
    private static final Map<Integer, Integer> TYPES = load();
    private SourceUnitAffinity() {}

    private static Map<Integer, Integer> load() {
        String path = ("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/source-unit-affinity.json");
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(path)) {
            if (stream == null) return Map.of();
            var root = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.get("schemaVersion").getAsInt() != 1) throw new IllegalStateException("CS affinity schema drift");
            Map<Integer, Integer> types = new LinkedHashMap<>();
            for (var entry : root.getAsJsonObject("profiles").entrySet()) {
                var row = entry.getValue().getAsJsonObject();
                int skill = row.get("skillId").getAsInt(), raw = row.get("sourceTypeRaw").getAsInt();
                int runtime = row.get("runtimeTypeRaw").getAsInt();
                if (Integer.parseInt(entry.getKey()) != skill || raw < 0 || raw > 5 || runtime != raw + 1)
                    throw new IllegalStateException("CS affinity identity/type drift");
                types.put(skill, runtime);
            }
            if (types.size() != root.get("profileCount").getAsInt())
                throw new IllegalStateException("CS affinity profile count drift");
            return Map.copyOf(types);
        } catch (Exception exception) {
            throw new IllegalStateException("failed to load source CS affinity table", exception);
        }
    }

    /** Existing explicit selected-CS carrier enables every entry. It preserves source order.
     * Native inactive-first/stale-field and room admission are not represented by that carrier. */
    public static int runtimeTypeForActiveLoadout(List<Integer> skillIds) {
        if (skillIds.isEmpty()) return CONSTRUCTOR_DEFAULT;
        if (TYPES.isEmpty()) return CONSTRUCTOR_DEFAULT;
        Integer type = TYPES.get(skillIds.getFirst());
        if (type == null) throw new IllegalArgumentException("unknown first affinity CS " + skillIds.getFirst());
        return type;
    }

    public static float damageMultiplier(int attackerRuntimeType, int defenderRuntimeType) {
        return attackerRuntimeType == 2 && defenderRuntimeType == 4
                || attackerRuntimeType == 4 && defenderRuntimeType == 3
                || attackerRuntimeType == 3 && defenderRuntimeType == 2 ? 0.9f : 1.0f;
    }
}
