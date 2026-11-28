package dev.capsulearena;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.entity.ArenaProjectileEntity;

/**
 * Deferred registration of all entity types for Capsule Arena.
 */
public final class ModEntities {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, CapsuleArena.MODID);

    /**
     * Generic unit entity. The visual model and stats are determined
     * by the UNIT_ID synched data on each instance, not by the entity type.
     * Kept as "unit" registry name for save compatibility.
     */
    public static final DeferredHolder<EntityType<?>, EntityType<UnitEntity>> UNIT_ENTITY =
            ENTITY_TYPES.register("unit", () ->
                    EntityType.Builder.of(UnitEntity::new, MobCategory.MISC)
                            .sized(1.5f, 3.0f)
                            .clientTrackingRange(10)
                            .build("unit")
            );

    public static final DeferredHolder<EntityType<?>, EntityType<ArenaProjectileEntity>> PROJECTILE =
            ENTITY_TYPES.register("projectile", () ->
                    EntityType.Builder.<ArenaProjectileEntity>of(
                                    ArenaProjectileEntity::new, MobCategory.MISC)
                            .sized(0.1f, 0.1f)
                            .clientTrackingRange(64)
                            .updateInterval(1)
                            .build("projectile")
            );

    private ModEntities() {
        // no instances
    }
}
