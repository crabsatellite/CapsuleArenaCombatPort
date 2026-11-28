package dev.capsulearena.combat;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import dev.capsulearena.entity.UnitEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Minecraft-only motion/AI bridge for cinematic victims without a CUnit FSM.
 * The source session ledger remains authoritative; this transient, server-thread
 * index never serializes NoAI, gravity or a permanent frozen flag. Entity timers,
 * hurt reactions and effects still tick. Native scene/packet parity is separate.
 */
public final class CinematicTargetMotionControl {
    private static final Map<LivingEntity, LinkedHashMap<UUID, WeakReference<UnitEntity>>>
            OWNERS = new WeakHashMap<>();

    private CinematicTargetMotionControl() {}

    public static void acquire(UnitEntity owner, LivingEntity victim) {
        if (victim instanceof UnitEntity || victim.level().isClientSide
                || owner.level() != victim.level() || !owner.isSpecialTargetControlled(victim.getId())) return;
        OWNERS.computeIfAbsent(victim, ignored -> new LinkedHashMap<>())
                .put(owner.getUUID(), new WeakReference<>(owner));
    }

    public static void release(UnitEntity owner, @Nullable LivingEntity victim) {
        if (victim == null || victim.level().isClientSide) return;
        var owners = OWNERS.get(victim);
        if (owners == null) return;
        owners.remove(owner.getUUID());
        if (owners.isEmpty()) OWNERS.remove(victim);
    }

    @Nullable
    public static Vec3 anchor(Entity entity) {
        if (entity.level().isClientSide || !(entity instanceof LivingEntity victim)
                || entity instanceof UnitEntity) return null;
        var owners = OWNERS.get(victim);
        if (owners == null) return null;
        Vec3 selected = null;
        var iterator = owners.values().iterator();
        while (iterator.hasNext()) {
            UnitEntity owner = iterator.next().get();
            Vec3 anchor = owner != null && !owner.isRemoved() && owner.isAlive()
                    && victim.isAlive() && owner.level() == victim.level()
                    ? owner.getSpecialControlledTargetAnchor(victim.getId()) : null;
            if (anchor == null) iterator.remove();
            else if (selected == null) selected = anchor;
        }
        if (owners.isEmpty()) OWNERS.remove(victim);
        return selected;
    }

    public static boolean active(Entity entity) {
        return anchor(entity) != null;
    }

    public static void onEntityTickPost(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        Vec3 anchor = anchor(entity);
        if (anchor == null) return;
        // Final fence also covers subclass teleports, residual gravity and pushes.
        // Unlike canceling EntityTick.Pre, this preserves the victim's normal tick.
        entity.setPos(anchor.x, anchor.y, anchor.z);
        entity.setDeltaMovement(Vec3.ZERO);
        entity.fallDistance = 0.0f;
    }

    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof LivingEntity victim)
            OWNERS.remove(victim);
    }
}
