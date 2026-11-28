package dev.capsulearena.collectible;

import dev.capsulearena.content.CollectiblePacks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;

import java.util.List;
import java.util.Locale;

public final class FigureItem extends Item {
    private final CollectiblePacks.FigureGroup group;
    private final CollectiblePacks.Figure figure;

    public FigureItem(CollectiblePacks.FigureGroup group, CollectiblePacks.Figure figure) {
        super(new Properties().stacksTo(16));
        this.group = group;
        this.figure = figure;
    }

    public CollectiblePacks.Figure figure() { return figure; }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        if (player == null || !player.getAbilities().mayBuild || context.getClickedFace() != Direction.UP) {
            return InteractionResult.PASS;
        }
        var level = context.getLevel();
        if (!level.isClientSide) {
            var entity = new FigurineEntity(group.type(), level, group);
            entity.setUnit(figure.unit());
            var point = context.getClickLocation();
            entity.moveTo(point.x, point.y + .002, point.z, Math.round((player.getYRot() + 180) / 15) * 15, 0);
            entity.updateBounds();
            if (!level.getEntitiesOfClass(FigurineEntity.class, entity.getBoundingBox()).isEmpty()
                    || !level.addFreshEntity(entity)) {
                return InteractionResult.FAIL;
            }
            if (!player.isCreative()) context.getItemInHand().shrink(1);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.literal(figure.name().strip() + " · " + figure.unit() + " · "
                + figure.rank().toUpperCase(Locale.ROOT)).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("capsulearena.figure.instructions").withStyle(ChatFormatting.DARK_GRAY));
        if (!figure.ready()) {
            lines.add(Component.translatable("capsulearena.figure.pose_fallback").withStyle(ChatFormatting.GRAY));
        }
    }
}
