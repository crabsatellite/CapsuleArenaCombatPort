package dev.capsulearena.mixin;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CreativeModeTab;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Access only: no replacement of search, rendering, inventory or packets. */
@Mixin(CreativeModeInventoryScreen.class)
public interface CreativeInventoryTestAccessor {
    @Invoker("selectTab") void capsulearena$selectTab(CreativeModeTab tab);
    @Invoker("getTabX") int capsulearena$getTabX(CreativeModeTab tab);
    @Invoker("getTabY") int capsulearena$getTabY(CreativeModeTab tab);
    @Invoker("slotClicked") void capsulearena$slotClicked(Slot slot,int index,int button,ClickType type);
    @Accessor("searchBox") EditBox capsulearena$searchBox();
    @Accessor("selectedTab") static CreativeModeTab capsulearena$selectedTab(){throw new AssertionError();}
    @Accessor("selectedTab") static void capsulearena$selectedTab(CreativeModeTab tab){throw new AssertionError();}
}
