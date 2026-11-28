package dev.capsulearena.movement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Locale;

/**
 * A box of one dimension whose terrain carries source terrain flags. Entries are datapack
 * registry members ({@code data/<namespace>/capsulearena/terrain_region/<name>.json}) synced to
 * clients, so a map defines its flight, low-gravity or low-friction areas without new blocks:
 *
 * <pre>{"dimension": "minecraft:overworld", "from": [0, -64, 0], "to": [63, 320, 63],
 *  "flags": ["flight"]}</pre>
 *
 * <p>Both corners are inclusive block positions. Flag names: {@code low_friction} (0x0004),
 * {@code low_gravity} (0x0100), {@code flight} (0x0400), {@code falling_space} (0x0800) and
 * {@code reentry} (0x1000). A cell bit the engine reads without a name, such as the ground cells
 * of the unit environment adaptation, is written as its bit: {@code "0x0001"}. Block, dimension
 * and dimension-type tags and code-registered {@link TerrainFlagSource}s add to the same flags.</p>
 */
public record TerrainRegion(ResourceKey<Level> dimension, BlockPos from, BlockPos to, List<String> flags) {
    public static final ResourceKey<Registry<TerrainRegion>> REGISTRY = ResourceKey.createRegistryKey(
            ResourceLocation.fromNamespaceAndPath(dev.capsulearena.CapsuleArena.MODID, "terrain_region"));

    public static final Codec<TerrainRegion> CODEC = RecordCodecBuilder.<TerrainRegion>create(instance -> instance.group(
            ResourceKey.codec(Registries.DIMENSION).fieldOf("dimension").forGetter(TerrainRegion::dimension),
            BlockPos.CODEC.fieldOf("from").forGetter(TerrainRegion::from),
            BlockPos.CODEC.fieldOf("to").forGetter(TerrainRegion::to),
            Codec.STRING.listOf().fieldOf("flags").forGetter(TerrainRegion::flags)
    ).apply(instance, TerrainRegion::new)).validate(TerrainRegion::validate);

    public TerrainRegion {
        flags = List.copyOf(flags);
    }

    /** The source flag bits the region's names stand for. */
    public int mask() {
        int mask = 0;
        for (String name : flags) mask |= flagBit(name);
        return mask;
    }

    public boolean contains(BlockPos position) {
        return position.getX() >= Math.min(from.getX(), to.getX()) && position.getX() <= Math.max(from.getX(), to.getX())
                && position.getY() >= Math.min(from.getY(), to.getY()) && position.getY() <= Math.max(from.getY(), to.getY())
                && position.getZ() >= Math.min(from.getZ(), to.getZ()) && position.getZ() <= Math.max(from.getZ(), to.getZ());
    }

    /** The flag bit for a region flag name or a single written cell bit ({@code 0x0001} to
     * {@code 0x8000}); an unknown name has none. */
    public static int flagBit(String name) {
        String flag = name.toLowerCase(Locale.ROOT);
        return switch (flag) {
            case "low_friction" -> SourceTerrainFlags.LOW_FRICTION;
            case "low_gravity" -> SourceTerrainFlags.LOW_GRAVITY;
            case "flight" -> SourceTerrainFlags.FLIGHT;
            case "falling_space" -> SourceTerrainFlags.FALLING_SPACE;
            case "reentry" -> SourceTerrainFlags.REENTRY;
            default -> writtenCellBit(flag);
        };
    }

    private static int writtenCellBit(String flag) {
        if (!flag.matches("0x[0-9a-f]{4}")) return 0;
        int bit = Integer.parseInt(flag.substring(2), 16);
        return Integer.bitCount(bit) == 1 ? bit : 0;
    }

    private static DataResult<TerrainRegion> validate(TerrainRegion region) {
        if (region.flags().isEmpty()) return DataResult.error(() -> "a terrain region needs at least one flag");
        for (String name : region.flags())
            if (flagBit(name) == 0) return DataResult.error(() -> "unknown terrain flag " + name);
        return DataResult.success(region);
    }
}
