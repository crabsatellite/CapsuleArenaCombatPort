package dev.capsulearena.combat;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Source-node launch sequence and live actor ledger for CreateFang weapons. */
public final class RemoteMeleeRuntime {
    private final Set<Integer> actorIds = new LinkedHashSet<>();
    private int sourceWeaponId = -1;
    private int nextNodeIndex;
    private String lastActorNode = "";
    private int lastLaunchTick = -1;

    public String beginLaunch(WeaponSlot slot, int currentTick) {
        sourceWeaponId = slot != null ? slot.getSourceWeaponId() : -1;
        List<String> nodes = slot != null ? slot.getSourceProfile().actorNodes() : List.of();
        if (nodes.isEmpty()) {
            lastActorNode = "";
        } else {
            lastActorNode = nodes.get(nextNodeIndex % nodes.size());
            nextNodeIndex = (nextNodeIndex + 1) % nodes.size();
        }
        lastLaunchTick = currentTick;
        return lastActorNode;
    }

    public void recordActor(Entity actor) {
        if (actor != null) actorIds.add(actor.getId());
    }
    /** Source Lua calls already chose a literal node; no round-robin rewrite. */
    public void recordSourceLaunch(int weapon,String node,int tick,Entity actor) {
        sourceWeaponId=weapon;lastActorNode=node;lastLaunchTick=tick;recordActor(actor);
    }

    public void prune(Level level) {
        if (level == null) return;
        actorIds.removeIf(id -> {
            Entity actor = level.getEntity(id);
            return actor == null || !actor.isAlive();
        });
    }

    public int getActiveActorCount(Level level) {
        prune(level);
        return actorIds.size();
    }

    public boolean hasActiveActorForWeapon(Level level, int weaponId) {
        prune(level);
        if (level == null) return false;
        for (int id : actorIds) {
            Entity actor = level.getEntity(id);
            if (actor instanceof dev.capsulearena.entity.ArenaProjectileEntity proj
                    && proj.isAlive() && proj.getSourceWeaponId() == weaponId) {
                return true;
            }
        }
        return false;
    }
    public int getSourceWeaponId() { return sourceWeaponId; }
    public String getLastActorNode() { return lastActorNode; }
    public int getLastLaunchTick() { return lastLaunchTick; }
}
