package dev.capsulearena.test;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import java.util.ArrayList;
import java.util.List;

/** Explicit fixture ownership, never permission to erase every mech in a world. */
public final class ArenaTestFixtures {
    public static final String TAG = "arena_bare_metal_fixture";
    private ArenaTestFixtures() {}

    public static boolean owns(Entity entity) {
        if (entity.getTags().contains(TAG)) return true;
        return entity instanceof Projectile projectile
                && projectile.getOwner() != null && projectile.getOwner().getTags().contains(TAG);
    }

    public static void requireDedicatedWorld(ServerLevel level) {
        var path = level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .toAbsolutePath().normalize();
        if (!path.getFileName().toString().equals(ArenaRuntimeTests.AUTO_WORLD_NAME))
            throw new IllegalStateException("refusing fixture reset outside the dedicated test world: " + path);
    }

    public static List<Integer> discardOwned(ServerLevel level) {
        requireDedicatedWorld(level);
        var owned = new ArrayList<Entity>();
        // Resolve projectile ownership BEFORE removing its source entity.
        for (var entity : level.getAllEntities()) if (owns(entity)) owned.add(entity);
        var ids = owned.stream().map(Entity::getId).toList();
        owned.forEach(Entity::discard);
        return ids;
    }

    /** One pilot's own fixture unit and the projectiles it owns, ownership resolved before
     * removal, in any world: a shared server keeps every other pilot's unit. */
    public static List<Integer> discardOwnedUnit(ServerLevel level, Entity unit) {
        if (!owns(unit)) throw new IllegalStateException("refusing to remove an unowned unit: " + unit.getUUID());
        var owned = new ArrayList<Entity>();
        for (var entity : level.getAllEntities())
            if (entity instanceof Projectile projectile && projectile.getOwner() == unit) owned.add(entity);
        owned.add(unit);
        var ids = owned.stream().map(Entity::getId).toList();
        owned.forEach(Entity::discard);
        return ids;
    }
}
