package dev.capsulearena.combat;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.IntPredicate;

/** Independent actor ledger keyed by native form/slot/index, not one owner action. */
public final class FunnelRuntime {
    private final Map<SourceFunnelDeployment.Key, Integer> actorIds = new LinkedHashMap<>();
    public boolean contains(SourceFunnelDeployment.Key key) { return actorIds.containsKey(key); }
    public boolean recordActor(SourceFunnelDeployment.Key key, int actorId) {
        if (key == null || key.index() < 0 || actorId < 0 || actorIds.containsValue(actorId)) return false;
        return actorIds.putIfAbsent(key, actorId) == null;
    }

    public void prune(Level level) {
        if (level == null) return;
        retain(id -> {
            Entity actor = level.getEntity(id);
            return actor != null && actor.isAlive();
        });
    }
    public void retain(IntPredicate alive) { actorIds.values().removeIf(id -> !alive.test(id)); }
    public boolean hasBegun() { return !actorIds.isEmpty(); }
    public int size() { return actorIds.size(); }
    public java.util.Collection<Integer> activeActorIds() {
        return java.util.Collections.unmodifiableCollection(actorIds.values());
    }
    public int getActiveActorCount(Level level) {
        prune(level);
        return actorIds.size();
    }
    public void clear() { actorIds.clear(); }
}
