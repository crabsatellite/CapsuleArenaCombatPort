package dev.capsulearena.battle;

import dev.combatcontent.protocol.ContentId;
import dev.combatcontent.protocol.FolderPack;
import dev.combatcontent.protocol.MapSupportsDocument;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/** Binds actual Minecraft collision cells to authored destructible scene instances. */
public final class SourceMapSupports {
    private record Binding(ContentId support, ResourceLocation block) { }

    private final Map<BlockPos, Binding> bindings;

    public SourceMapSupports(MapSupportsDocument document, BlockPos worldOffset) {
        var origin = document.origin();
        var carriers = new HashMap<BlockPos, Binding>();
        for (var support : document.supports()) {
            for (var carrier : support.carriers()) {
                var cell = carrier.cell();
                var position = new BlockPos(
                        Math.addExact(worldOffset.getX(),Math.addExact(origin.x(),cell.x())),
                        Math.addExact(worldOffset.getY(),Math.addExact(origin.y(),cell.y())),
                        Math.addExact(worldOffset.getZ(),Math.addExact(origin.z(),cell.z())));
                var block = ResourceLocation.parse(carrier.block().value());
                if (!BuiltInRegistries.BLOCK.containsKey(block))
                    throw new IllegalArgumentException("unknown map support carrier block " + block);
                carriers.put(position,new Binding(support.id(),block));
            }
        }
        bindings = Map.copyOf(carriers);
    }

    ContentId at(ServerLevel level, BlockPos position) {
        var binding = bindings.get(position);
        return binding != null && level.hasChunkAt(position)
                && BuiltInRegistries.BLOCK.getKey(level.getBlockState(position).getBlock()).equals(binding.block())
                ? binding.support() : null;
    }

    static SourceMapSupports configured(ServerLevel level) {
        String root=System.getProperty("capsulearena.battleMapPacks","");
        if (root.isBlank()) return null;
        try {
            var data=FolderPack.load(Path.of(root)).hostData();
            SourceMapSupports found=null;
            for (var member : data.values()) {
                if (!MapSupportsDocument.PROFILE.equals(member.profile())) continue;
                var document=MapSupportsDocument.decode(member);
                if (!document.dimension().value().equals(level.dimension().location().toString())) continue;
                if (found!=null) throw new IllegalArgumentException("ambiguous map support bindings");
                found=new SourceMapSupports(document,BlockPos.ZERO);
            }
            return found;
        } catch (IOException failure) {
            throw new IllegalStateException("cannot load placed map support bindings",failure);
        }
    }
}
