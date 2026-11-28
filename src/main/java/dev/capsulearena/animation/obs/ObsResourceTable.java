package dev.capsulearena.animation.obs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CFrameEventSys local indices -> CModelObsCommon resource descriptors.
 * Native LoadRes (zoa_obs 10005D60) shares ordinary descriptors across actions,
 * but not repeated occurrences within an action or Global_Script reservations.
 * These descriptors are NOT live sound IDs: MakeResArray allocates new IDs for
 * each model instance. Preserve literal wchar path comparison, without global
 * filename deduplication or path/case normalization.
 */
public final class ObsResourceTable {
    public record Resource(int index, int type, String path, boolean global) {
        public boolean isSound() { return type == ObsDataStore.RES_TYPE_SOUND; }
    }

    private final List<Resource> resources;
    private final Map<String, List<Integer>> actionIndices;

    private ObsResourceTable(List<Resource> resources, Map<String, List<Integer>> actions) {
        this.resources = List.copyOf(resources);
        this.actionIndices = Map.copyOf(actions);
    }

    public List<Resource> resources() { return resources; }

    /** Compiled descriptor/local-slot identity, not live instance resource allocation. */
    public static ObsResourceTable fromInputs(List<Resource> resources,Map<String,List<Integer>> actions){
        for(int i=0;i<resources.size();i++)if(resources.get(i).index()!=i)throw new IllegalArgumentException("ordered descriptor identity required");var mappings=new LinkedHashMap<String,List<Integer>>();
        actions.forEach((name,indices)->{for(int index:indices)if(index< -1||index>=resources.size())throw new IllegalArgumentException("compiled local resource binding");mappings.put(name,List.copyOf(indices));});return new ObsResourceTable(resources,mappings);
    }

    public Resource resolve(String action, int localIndex) {
        List<Integer> indices = actionIndices.get(action);
        if (indices == null || localIndex < 0 || localIndex >= indices.size()) return null;
        int index=indices.get(localIndex);return index<0?null:resources.get(index);
    }

    public static final class Builder {
        private final List<Resource> resources = new ArrayList<>();
        private final Map<String, List<Integer>> byPath = new HashMap<>();
        private final Map<String, List<Integer>> actions = new LinkedHashMap<>();

        public void addAction(String action, List<String> paths, List<Integer> types) {
            if (paths.size() != types.size()) throw new IllegalArgumentException("resource descriptor sizes differ");
            boolean global = "Global_Script".equals(action);
            Map<String, Integer> used = new HashMap<>();
            List<Integer> indices = new ArrayList<>();
            for (int local = 0; local < paths.size(); local++) {
                String path = paths.get(local);
                List<Integer> candidates = byPath.computeIfAbsent(path, unused -> new ArrayList<>());
                int candidate = used.getOrDefault(path, 0);
                int index = -1;
                if (!global) {
                    // Literal native vector-size start and +0x8D reservation scan.
                    while (candidate < candidates.size()) {
                        Resource resource = resources.get(candidates.get(candidate++));
                        if (!resource.global()) { index = resource.index(); break; }
                    }
                }
                if (index < 0) {
                    index = resources.size();
                    resources.add(new Resource(index, types.get(local), path, global));
                    candidates.add(index);
                }
                indices.add(index);
                used.merge(path, 1, Integer::sum);
            }
            actions.put(action, List.copyOf(indices));
        }

        public ObsResourceTable build() { return new ObsResourceTable(resources, actions); }
    }
}
