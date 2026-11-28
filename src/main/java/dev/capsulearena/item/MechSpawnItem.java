package dev.capsulearena.item;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import dev.capsulearena.ModEntities;
import dev.capsulearena.combat.SourceModelActionCatalog;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;

/**
 * Packaged-unit world item.  The unit id is immutable in the item definition;
 * right-clicking a block creates the generic production unit entity with the
 * selected source definition, then mounts the player into that same entity.
 */
public final class MechSpawnItem extends Item {
    private final String unitId;
    private final String displayName;

    public MechSpawnItem(Properties properties, String unitId, String displayName) {
        super(properties);
        if (unitId == null || !unitId.matches("[0-9]+")) {
            throw new IllegalArgumentException("invalid packaged unit id: " + unitId);
        }
        this.unitId = unitId;
        this.displayName = displayName == null || displayName.isBlank() ? unitId : displayName;
    }

    public String unitId() { return unitId; }

    @Override
    public Component getName(ItemStack stack) {
        return Component.literal(displayName);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity owner, int slot, boolean selected) {
        if (selected && owner instanceof Player player && !player.isSpectator()) {
            SourceModelActionCatalog.preloadUnit(unitId);
        }
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null || player.isSpectator() || player.getVehicle() != null
                || UnitRegistry.getUnit(unitId) == null) {
            return InteractionResult.FAIL;
        }
        BlockPos spawnPos = context.getClickedPos().relative(context.getClickedFace());
        // The player becomes a pilot during this use. Vanilla SUCCESS emits
        // an arm swing (on both use-on paths); the rider compatibility bridge
        // would mistake that deployment animation for a first weapon attack.
        if (level.isClientSide) return InteractionResult.CONSUME;
        UnitEntity suit = ModEntities.UNIT_ENTITY.get().create(level);
        if (suit == null) return InteractionResult.FAIL;
        if(!suit.initializeDeployedForm(unitId)){
            suit.discard();
            return InteractionResult.FAIL;
        }
        suit.setNoAi(true);
        suit.setPersistenceRequired();
        suit.moveTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5,
                player.getYRot(), 0.0f);
        // Match normal world/hangar admission. Collision alone does not
        // authorize deployment beyond a border or outside build height.
        if (!level.getWorldBorder().isWithinBounds(suit.getBoundingBox())
                || suit.getBoundingBox().minY < level.getMinBuildHeight()
                || suit.getBoundingBox().maxY > level.getMaxBuildHeight()
                || !level.noCollision(suit, suit.getBoundingBox())) {
            suit.discard();
            return InteractionResult.FAIL;
        }
        if (!level.addFreshEntity(suit) || !player.startRiding(suit, true)) {
            suit.discard();
            return InteractionResult.FAIL;
        }
        suit.getPersistentData().putUUID("ArenaWorldAssembler", player.getUUID());
        if (!player.isCreative()) context.getItemInHand().shrink(1);
        return InteractionResult.CONSUME;
    }
}
