package dev.capsulearena.test;

import dev.capsulearena.ModCreativeTabs;
import dev.capsulearena.collectible.FigureItem;
import dev.capsulearena.collectible.FigurineEntity;
import dev.capsulearena.content.CollectiblePacks;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.JukeboxPlayable;
import net.minecraft.world.item.JukeboxSong;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

final class CollectiblePackProbe {
    private CollectiblePackProbe() {}

    private static List<Item> items() {
        var items = new ArrayList<Item>();
        CollectiblePacks.forEachCreativeItem(items::add);
        return items;
    }

    static int client(Minecraft mc, CreativeModeTab tab) {
        var items = items().stream().filter(item -> !item.getDefaultInstance().is(ModCreativeTabs.HIDDEN_ITEMS)).toList();
        for (var item : items) {
            var stack = item.getDefaultInstance();
            require(tab.contains(stack), "missing collectible in creative tab " + item);
            if (item instanceof FigureItem figure) {
                require(mc.getResourceManager().getResource(figure.figure().mesh()).isPresent(),
                        "missing prepared figure mesh " + figure.figure().mesh());
            } else {
                var song = JukeboxSong.fromStack(mc.level.registryAccess(), stack).orElseThrow().value();
                var sound = mc.getSoundManager().getSoundEvent(song.soundEvent().value().getLocation());
                require(sound != null, "missing jukebox sound " + song.soundEvent().value().getLocation());
                require(sound.getSound(mc.level.random).shouldStream(), "jukebox sound must stream");
            }
        }
        items.stream().filter(FigureItem.class::isInstance).findFirst().ifPresent(item -> {
            require(!dev.capsulearena.client.collectible.FigureMeshes.get(((FigureItem) item).figure()).isEmpty(),
                    "could not decode the prepared figure mesh");
        });
        return items.size();
    }

    static void server(ServerPlayer player) {
        var items = items();
        if (items.isEmpty()) return;
        var level = player.serverLevel();
        var pos = BlockPos.containing(3, player.getY() - 1, 3);
        var old = level.getBlockState(pos);
        var hand = player.getMainHandItem();
        try {
            items.stream().filter(FigureItem.class::isInstance).findFirst().ifPresent(item -> {
                var figure = (FigureItem) item;
                var stack = readSavedItem(player, item);
                var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, .5, 0), Direction.UP, pos, false);
                level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
                player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                require(figure.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit)).consumesAction(),
                        "figure placement failed");
                var area = new AABB(pos).expandTowards(0, 1, 0);
                var placed = level.getEntitiesOfClass(FigurineEntity.class, area).stream().findFirst().orElseThrow();
                try {
                    float yaw = placed.getYRot();
                    placed.interact(player, InteractionHand.MAIN_HAND);
                    require(placed.getYRot() == yaw + 15, "placed figure rotation changed");
                    var tag = new CompoundTag();
                    require(placed.save(tag), "figure did not save");
                    require(tag.getInt("Unit") == figure.figure().unit(), "legacy Unit field changed");
                    var restored = (FigurineEntity) EntityType.create(tag, level).orElseThrow();
                    require(restored.getPickResult().is(item) && restored.getYRot() == placed.getYRot(),
                            "saved figure item or rotation changed after reload");
                    restored.discard();
                } finally {
                    placed.discard();
                }
            });
            items.stream().filter(item -> item.getDefaultInstance().has(DataComponents.JUKEBOX_PLAYABLE))
                    .findFirst().ifPresent(item -> {
                        level.setBlockAndUpdate(pos, Blocks.JUKEBOX.defaultBlockState());
                        var stack = readSavedItem(player, item);
                        require(JukeboxPlayable.tryInsertIntoJukebox(level, pos, stack, player).consumesAction(),
                                "old disc item failed to insert");
                        var jukebox = (JukeboxBlockEntity) level.getBlockEntity(pos);
                        require(jukebox.getSongPlayer().isPlaying() && jukebox.getSongPlayer().getSong() != null,
                                "Minecraft jukebox did not start the declared track");
                        jukebox.clearContent();
                    });
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, hand);
            level.setBlockAndUpdate(pos, old);
        }
    }

    private static ItemStack readSavedItem(ServerPlayer player, Item item) {
        var saved = new CompoundTag();
        saved.putString("id", BuiltInRegistries.ITEM.getKey(item).toString());
        saved.putInt("count", 1);
        return ItemStack.parse(player.registryAccess(), saved).orElseThrow();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
