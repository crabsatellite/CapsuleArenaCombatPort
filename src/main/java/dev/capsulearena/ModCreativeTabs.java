package dev.capsulearena;

import dev.capsulearena.collectible.FigureItem;
import dev.capsulearena.content.CollectiblePacks;
import dev.capsulearena.data.CreativeFormVisibility;
import dev.capsulearena.item.MechSpawnItem;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTab.TabVisibility;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Predicate;

public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, CapsuleArena.MODID);
    public static final TagKey<Item> ARENA_ITEMS = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "creative_items"));
    public static final TagKey<Item> HIDDEN_ITEMS = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "hidden_creative_items"));

    private static final int TAB_ICON_MODEL_DATA = 190001;

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> ARENA = TABS.register("arena",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.capsulearena.arena"))
                    .icon(ModCreativeTabs::arenaIcon)
                    .withSearchBar()
                    .displayItems((parameters, output) -> {
                        output.accept(ModItems.MECH_ASSEMBLY_KIT.get());
                        output.accept(ModItems.UNIT_SPAWNER.get());
                        ModItems.PACKAGED_MECH_ITEMS.forEach((unitId, item) -> {
                            if (!CreativeFormVisibility.hidden(unitId)) output.accept(item.get());
                        });
                        CollectiblePacks.forEachCreativeItem(output::accept);
                    })
                    .build());

    private static ItemStack arenaIcon() {
        var icon = new ItemStack(ModItems.MECH_ASSEMBLY_KIT.get());
        icon.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(TAB_ICON_MODEL_DATA));
        return icon;
    }

    static void collectTaggedItems(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(ARENA.getKey())) {
            removeItems(event, ModCreativeTabs::isHidden);
            BuiltInRegistries.ITEM.getTag(ARENA_ITEMS)
                    .ifPresent(items -> items.forEach(item -> {
                        ItemStack stack = item.value().getDefaultInstance();
                        if (!isHidden(stack) && !event.getParentEntries().contains(stack)) {
                            event.accept(stack);
                        }
                    }));
        } else if (event.getTab().getType() == CreativeModeTab.Type.CATEGORY) {
            removeItems(event, stack -> stack.is(ARENA_ITEMS) || isHidden(stack));
        } else if (event.getTab().getType() == CreativeModeTab.Type.SEARCH) {
            removeItems(event, ModCreativeTabs::isHidden);
        }
    }

    private static void removeItems(BuildCreativeModeTabContentsEvent event, Predicate<ItemStack> filter) {
        for (ItemStack stack : event.getParentEntries().stream().filter(filter).toList()) {
            event.remove(stack, TabVisibility.PARENT_TAB_ONLY);
        }
        for (ItemStack stack : event.getSearchEntries().stream().filter(filter).toList()) {
            event.remove(stack, TabVisibility.SEARCH_TAB_ONLY);
        }
    }

    private static boolean isHidden(ItemStack stack) {
        if (stack.is(HIDDEN_ITEMS)) return true;
        if (stack.getItem() instanceof MechSpawnItem item) {
            return CreativeFormVisibility.hidden(item.unitId());
        }
        if (stack.getItem() instanceof FigureItem figure) {
            return CreativeFormVisibility.hidden(Integer.toString(figure.figure().unit()));
        }
        return false;
    }

    private ModCreativeTabs() {}
}
