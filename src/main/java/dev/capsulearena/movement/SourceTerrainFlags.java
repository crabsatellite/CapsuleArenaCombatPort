package dev.capsulearena.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Minecraft adapter for the current TRN uint32 terrain-flag grid.
 *
 * <p>The original producer samples X/Z only. Minecraft cannot reproduce a TRN cell grid in
 * an arbitrary world, so the environment is declared, and the declarations add up: block
 * tags ({@code <namespace>:<flag>_terrain}, for the block at, below or on top of the
 * position), dimension and dimension-type tags ({@code <namespace>:<flag>_maps}),
 * {@link TerrainRegion} boxes from datapacks, and {@link TerrainFlagSource}s registered in
 * code.</p>
 */
public final class SourceTerrainFlags {
    /** Low-friction ground: Move coasts at 0.97 on it (SourceTerrainCoast). */
    public static final int LOW_FRICTION = 0x0004;
    public static final int LOW_GRAVITY = 0x0100;
    public static final int FLIGHT = 0x0400;
    public static final int FALLING_SPACE = 0x0800;
    public static final int REENTRY = 0x1000;
    /** A grounded unit in this destination cell receives a direct melee swing instead of tracking. */
    public static final int GROUNDED_MELEE_TRACKING_RESTRICTION = 0x40000000;
    public static final int DIVE_ENVIRONMENT = LOW_GRAVITY | FLIGHT;

    private static final String NAMESPACE = dev.capsulearena.CapsuleArena.MODID;
    private static final java.util.Map<net.minecraft.resources.ResourceLocation, TerrainFlagSource> SOURCES =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic.AtomicInteger EPOCH = new java.util.concurrent.atomic.AtomicInteger();

    private SourceTerrainFlags() {}

    public static int epoch() {
        return EPOCH.get();
    }

    /**
     * Adds a code-defined source of terrain flags under an id; registering the same id again
     * replaces it. Sources run on both sides on every sample, so keep them cheap.
     */
    public static void registerSource(net.minecraft.resources.ResourceLocation id, TerrainFlagSource source) {
        SOURCES.put(java.util.Objects.requireNonNull(id), java.util.Objects.requireNonNull(source));
        EPOCH.incrementAndGet();
    }

    public static void unregisterSource(net.minecraft.resources.ResourceLocation id) {
        SOURCES.remove(id);
        EPOCH.incrementAndGet();
    }

    public static int at(Level level, BlockPos position) {
        if (level == null || position == null) return 0;
        BlockState here = level.getBlockState(position);
        BlockState below = level.getBlockState(position.below());
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                position.getX(), position.getZ()) - 1;
        BlockState surface = level.getBlockState(new BlockPos(
                position.getX(), surfaceY, position.getZ()));
        int flags = 0;
        if (matches(level, here, below, surface,
                Tags.LOW_FRICTION_BLOCKS, Tags.LOW_FRICTION_TYPES,
                Tags.LOW_FRICTION_DIMENSIONS)) flags |= LOW_FRICTION;
        if (matches(level, here, below, surface,
                Tags.LOW_GRAVITY_BLOCKS, Tags.LOW_GRAVITY_TYPES,
                Tags.LOW_GRAVITY_DIMENSIONS)) flags |= LOW_GRAVITY;
        if (matches(level, here, below, surface,
                Tags.SPACE_BLOCKS, Tags.SPACE_TYPES, Tags.SPACE_DIMENSIONS)) flags |= FLIGHT;
        if (matches(level, here, below, surface,
                Tags.FALLING_SPACE_BLOCKS, Tags.FALLING_SPACE_TYPES,
                Tags.FALLING_SPACE_DIMENSIONS)) flags |= FALLING_SPACE;
        if (matches(level, here, below, surface,
                Tags.REENTRY_BLOCKS, Tags.REENTRY_TYPES, Tags.REENTRY_DIMENSIONS)) flags |= REENTRY;
        flags |= regionFlags(level, position);
        for (var source : SOURCES.values()) flags |= source.flags(level, position);
        return flags;
    }

    private static int regionFlags(Level level, BlockPos position) {
        var regions = level.registryAccess().registry(TerrainRegion.REGISTRY);
        if (regions.isEmpty()) return 0;
        int flags = 0;
        for (var region : regions.get())
            if (region.dimension().equals(level.dimension()) && region.contains(position)) flags |= region.mask();
        return flags;
    }

    public static boolean has(int flags, int mask) {
        return (flags & mask) != 0;
    }

    private static boolean matches(Level level, BlockState here, BlockState below,
                                   BlockState surface,
                                   TagKey<Block> blocks,
                                   TagKey<DimensionType> types,
                                   TagKey<Level> dimensions) {
        if (here.is(blocks) || below.is(blocks) || surface.is(blocks)) return true;
        if (level.dimensionTypeRegistration().is(types)) return true;
        return level.registryAccess().registry(Registries.DIMENSION)
                .flatMap(registry -> registry.getHolder(level.dimension()))
                .map(holder -> holder.is(dimensions)).orElse(false);
    }

    private static TagKey<Block> blockTag(String prefix) {
        return TagKey.create(Registries.BLOCK,
                ResourceLocation.fromNamespaceAndPath(NAMESPACE, prefix + "_terrain"));
    }

    private static TagKey<DimensionType> dimensionTypeTag(String prefix) {
        return TagKey.create(Registries.DIMENSION_TYPE,
                ResourceLocation.fromNamespaceAndPath(NAMESPACE, prefix + "_maps"));
    }

    private static TagKey<Level> dimensionTag(String prefix) {
        return TagKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(NAMESPACE, prefix + "_maps"));
    }

    /**
     * Defers Minecraft registry-key initialization until the world adapter is
     * actually sampled.  Pure source-curve tests can therefore read the raw
     * flag constants without bootstrapping a Minecraft registry, while the
     * live per-tick path still reuses one stable key per carrier.
     */
    private static final class Tags {
        private static final TagKey<Block> LOW_FRICTION_BLOCKS = blockTag("low_friction");
        private static final TagKey<Block> LOW_GRAVITY_BLOCKS = blockTag("low_gravity");
        private static final TagKey<Block> SPACE_BLOCKS = blockTag("space");
        private static final TagKey<Block> FALLING_SPACE_BLOCKS = blockTag("falling_space");
        private static final TagKey<Block> REENTRY_BLOCKS = blockTag("reentry");
        private static final TagKey<DimensionType> LOW_FRICTION_TYPES = dimensionTypeTag("low_friction");
        private static final TagKey<DimensionType> LOW_GRAVITY_TYPES = dimensionTypeTag("low_gravity");
        private static final TagKey<DimensionType> SPACE_TYPES = dimensionTypeTag("space");
        private static final TagKey<DimensionType> FALLING_SPACE_TYPES = dimensionTypeTag("falling_space");
        private static final TagKey<DimensionType> REENTRY_TYPES = dimensionTypeTag("reentry");
        private static final TagKey<Level> LOW_FRICTION_DIMENSIONS = dimensionTag("low_friction");
        private static final TagKey<Level> LOW_GRAVITY_DIMENSIONS = dimensionTag("low_gravity");
        private static final TagKey<Level> SPACE_DIMENSIONS = dimensionTag("space");
        private static final TagKey<Level> FALLING_SPACE_DIMENSIONS = dimensionTag("falling_space");
        private static final TagKey<Level> REENTRY_DIMENSIONS = dimensionTag("reentry");

        private Tags() {}
    }
}
