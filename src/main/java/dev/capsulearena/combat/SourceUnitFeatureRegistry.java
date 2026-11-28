package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** E90 flags from the actual selected CSkill activation IDs, not mere unit refs. */
public final class SourceUnitFeatureRegistry {
    private static final Map<Integer, Integer> FEATURES = load();
    private SourceUnitFeatureRegistry() { }
    public static long selectedMask(List<Integer> activeIds) {
        long mask = 0;
        for (int id : activeIds) mask |= SourceAmmoConsumption.featureBit(FEATURES.getOrDefault(id, 0));
        return mask;
    }
    public static int feature(int skill) { return FEATURES.getOrDefault(skill, 0); }
    /** Query only admitted active IDs. An absent definition is UNKNOWN, not
     * Feature0; a known true contributor still proves the union true. */
    public static Boolean selectedFeature(List<Integer> activeIds,int feature){
        if(feature<1||feature>64)throw new IllegalArgumentException("native feature1..64 required");
        boolean observed=true;
        for(int id:activeIds){Integer value=FEATURES.get(id);if(value==null)observed=false;
            else if(value==feature)return true;}
        return observed?false:null;
    }
    private static Map<Integer, Integer> load() {
        try (var stream = dev.capsulearena.content.PrivateContentStreams.open(("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/runtime/ammo_features.json"))) {
            if (stream == null) throw new IllegalStateException("missing ammo feature carrier");
            var root = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.get("schemaVersion").getAsInt() != 1 || !dev.capsulearena.content.RuntimeTableIdentity.wellFormed(root.get("sourceSkillSha256").getAsString()))
                throw new IllegalStateException("ammo feature source identity differs");
            var result = new HashMap<Integer, Integer>();root.getAsJsonObject("features").entrySet().forEach(e -> result.put(Integer.parseInt(e.getKey()), e.getValue().getAsInt()));
            return Map.copyOf(result);
        } catch (Exception error) { throw new IllegalStateException("source unit feature carrier cannot load", error); }
    }
}
