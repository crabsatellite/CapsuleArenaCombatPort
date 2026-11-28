package dev.capsulearena.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.capsulearena.ModCreativeTabs;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CreativeModeInventoryScreen.class)
abstract class CreativeInventoryTabOrderMixin {
    @ModifyExpressionValue(method = "init", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/CreativeModeTabRegistry;getSortedCreativeModeTabs()Ljava/util/List;",
            remap = false))
    private List<CreativeModeTab> capsulearena$placeArenaTabOnFirstPage(List<CreativeModeTab> original) {
        var arena = ModCreativeTabs.ARENA.get();
        var anchor = BuiltInRegistries.CREATIVE_MODE_TAB.getOrThrow(CreativeModeTabs.TOOLS_AND_UTILITIES);
        if (!original.contains(arena) || !original.contains(anchor)) return original;

        // NeoForge automatically links its last vanilla tab to the first mod tab while sorting
        // the registry. Reorder the screen's own list so an earlier placement cannot form a cycle.
        var visibleOrder = new ArrayList<>(original);
        visibleOrder.remove(arena);
        visibleOrder.add(visibleOrder.indexOf(anchor), arena);
        return visibleOrder;
    }
}
