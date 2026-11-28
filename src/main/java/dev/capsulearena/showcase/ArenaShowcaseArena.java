package dev.capsulearena.showcase;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Deterministic promotional arena (ruined-city plaza) built far from the test fixtures and removed afterwards. */
final class ArenaShowcaseArena {
    static final int AX = 600, AZ = 0;
    private static final Map<BlockPos, BlockState> ORIGINAL = new LinkedHashMap<>();
    private static int floorY = Integer.MIN_VALUE;
    private static final TicketType<ChunkPos> MEDIA_TICKET = TicketType.create(
            "arena_showcase", java.util.Comparator.comparingLong(ChunkPos::toLong));
    private static final List<ChunkPos> HELD_CHUNKS = new ArrayList<>();
    private static ServerLevel heldLevel;
    private static boolean observingRemovals;

    private ArenaShowcaseArena() {}

    static int floor(ServerLevel level) {
        if (floorY == Integer.MIN_VALUE) {
            level.getChunk(AX >> 4, AZ >> 4);
            floorY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, AX, AZ);
        }
        return floorY;
    }

    static void build(ServerLevel level) {
        holdArena(level);
        if (!ORIGINAL.isEmpty()) return;
        int y0 = floor(level);
        Map<BlockPos, BlockState> plan = plan(y0);
        for (var e : plan.entrySet()) {
            ORIGINAL.putIfAbsent(e.getKey(), level.getBlockState(e.getKey()));
            level.setBlock(e.getKey(), e.getValue(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    static int teardown(ServerLevel level) {
        try {
        int n = 0;
        if (ORIGINAL.isEmpty()) {
            // Fresh JVM after an interrupted run: the plan is deterministic, so restore superflat defaults.
            int y0 = floor(level);
            for (var pos : plan(y0).keySet()) {
                level.setBlock(pos, pos.getY() == y0 - 1 ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                n++;
            }
            return n;
        }
        var entries = new ArrayList<>(ORIGINAL.entrySet());
        java.util.Collections.reverse(entries);
        for (var e : entries) { level.setBlock(e.getKey(), e.getValue(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE); n++; }
        ORIGINAL.clear();
        return n;
        } finally {
            releaseArena(level);
        }
    }

    /** Batch reset returns the pilot to the origin between chapters. Persistent
     * mobs still unload with their chunks; a respawned runtime id is not the
     * registered actor/controller. Keep only the owned plaza ticking until
     * teardown, without persisting /forceload state or changing world settings. */
    private static void holdArena(ServerLevel level) {
        if (!ArenaShowcaseRecorder.available())
            throw new IllegalStateException("showcase chunk lease requires media mode");
        dev.capsulearena.test.ArenaTestFixtures.requireDedicatedWorld(level);
        if (heldLevel != null && heldLevel != level)
            throw new IllegalStateException("showcase lease belongs to another world");
        if (!observingRemovals) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    (net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) -> {
                        if (!event.getLevel().isClientSide()
                                && event.getEntity().getTags().contains(dev.capsulearena.test.ArenaTestFixtures.TAG))
                            dev.capsulearena.CapsuleArena.LOGGER.info(
                                    "[Arena showcase entity leave] id={} uuid={} reason={} chunk={}",
                                    event.getEntity().getId(), event.getEntity().getUUID(),
                                    event.getEntity().getRemovalReason(), event.getEntity().chunkPosition());
                    });
            observingRemovals = true;
        }
        heldLevel = level;
        if (!HELD_CHUNKS.isEmpty()) return;
        for (int x = (AX >> 4) - 3; x <= (AX >> 4) + 3; x++) {
            for (int z = (AZ >> 4) - 3; z <= (AZ >> 4) + 3; z++) {
                var chunk = new ChunkPos(x, z);
                level.getChunkSource().addRegionTicket(MEDIA_TICKET, chunk, 2, chunk);
                HELD_CHUNKS.add(chunk);
                level.getChunk(x, z);
            }
        }
        dev.capsulearena.CapsuleArena.LOGGER.info(
                "[Arena showcase arena] heldChunks={} persistedForceloadChanged=false", HELD_CHUNKS.size());
    }

    private static void releaseArena(ServerLevel level) {
        if (heldLevel != null && heldLevel != level)
            throw new IllegalStateException("cannot release another world's showcase lease");
        for (var chunk : HELD_CHUNKS)
            level.getChunkSource().removeRegionTicket(MEDIA_TICKET, chunk, 2, chunk);
        int released = HELD_CHUNKS.size();
        HELD_CHUNKS.clear();
        heldLevel = null;
        dev.capsulearena.CapsuleArena.LOGGER.info("[Arena showcase arena] releasedChunks={}", released);
    }

    private static Map<BlockPos, BlockState> plan(int y0) {
        Map<BlockPos, BlockState> m = new LinkedHashMap<>();
        Random r = new Random(1234);
        BlockState light = Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState(), smooth = Blocks.SMOOTH_STONE.defaultBlockState(),
                gray = Blocks.GRAY_CONCRETE.defaultBlockState(), white = Blocks.WHITE_CONCRETE.defaultBlockState(),
                glass = Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState(), trim = Blocks.POLISHED_ANDESITE.defaultBlockState(),
                brick = Blocks.STONE_BRICKS.defaultBlockState(), cyan = Blocks.CYAN_TERRACOTTA.defaultBlockState(),
                quartz = Blocks.QUARTZ_PILLAR.defaultBlockState(), lamp = Blocks.SEA_LANTERN.defaultBlockState();
        // Plaza floor: concentric rings with a road cross.
        for (int dx = -30; dx <= 30; dx++) for (int dz = -30; dz <= 30; dz++) {
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d > 30.5) continue;
            BlockState s = (Math.abs(dx) <= 2 || Math.abs(dz) <= 2) ? gray
                    : ((int) d % 7 == 0) ? white : ((dx + dz) & 1) == 0 ? light : smooth;
            if (d > 28) s = trim;
            m.put(new BlockPos(AX + dx, y0 - 1, AZ + dz), s);
        }
        // Low cover walls and lit pillars inside the plaza.
        int[][] walls = {}; // open plaza: low walls hid the source third-person camera
        for (int[] w : walls) for (int k = -3; k <= 3; k++) for (int h = 0; h < 2; h++) {
            int x = w[2] == 0 ? w[0] : k, z = w[2] == 0 ? k : w[1];
            if (Math.abs(k) <= 3 && !(h == 1 && Math.abs(k) == 3)) m.put(new BlockPos(AX + x, y0 + h, AZ + z), brick);
        }
        for (int[] p : new int[][]{{10, 10}, {-10, 10}, {10, -10}, {-10, -10}}) {
            for (int h = 0; h < 5; h++) m.put(new BlockPos(AX + p[0], y0 + h, AZ + p[1]), quartz);
            m.put(new BlockPos(AX + p[0], y0 + 5, AZ + p[1]), lamp);
        }
        // Ring of ruined buildings just outside the plaza.
        for (int i = 0; i < 9; i++) {
            double a = i * Math.PI * 2 / 9 + 0.2;
            int cx = AX + (int) Math.round(Math.cos(a) * 40), cz = AZ + (int) Math.round(Math.sin(a) * 40);
            int w = 7 + r.nextInt(4), dpt = 6 + r.nextInt(4), h = 9 + r.nextInt(10);
            building(m, r, cx - w / 2, cz - dpt / 2, w, dpt, y0, h, i % 3 == 0 ? cyan : light, glass, trim, true);
        }
        // Distant skyline: tall hollow towers.
        for (int i = 0; i < 12; i++) {
            double a = i * Math.PI * 2 / 12 + 0.45;
            double rad = 78 + r.nextInt(22);
            int cx = AX + (int) Math.round(Math.cos(a) * rad), cz = AZ + (int) Math.round(Math.sin(a) * rad);
            int w = 8 + r.nextInt(5), h = 22 + r.nextInt(22);
            building(m, r, cx - w / 2, cz - w / 2, w, w, y0, h, i % 2 == 0 ? white : gray, glass, trim, false);
        }
        // A few trees between the ring and the skyline.
        for (int i = 0; i < 14; i++) {
            double a = i * Math.PI * 2 / 14 + 0.05;
            int cx = AX + (int) Math.round(Math.cos(a) * 58), cz = AZ + (int) Math.round(Math.sin(a) * 58);
            for (int h = 0; h < 5; h++) m.put(new BlockPos(cx, y0 + h, cz), Blocks.OAK_LOG.defaultBlockState());
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int h = 3; h <= 6; h++) {
                if (dx * dx + dz * dz + (h - 4) * (h - 4) > 6 || (dx == 0 && dz == 0 && h < 5)) continue;
                m.putIfAbsent(new BlockPos(cx + dx, y0 + h, cz + dz),
                        Blocks.OAK_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true));
            }
        }
        return m;
    }

    private static void building(Map<BlockPos, BlockState> m, Random r, int x0, int z0, int w, int d, int y0, int h,
                                 BlockState wall, BlockState glass, BlockState trim, boolean ruined) {
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) for (int z = 0; z < d; z++) {
            boolean edge = x == 0 || z == 0 || x == w - 1 || z == d - 1;
            if (!edge && y != h - 1) continue;
            int top = ruined ? h - 1 - Math.floorMod((x * 7 + z * 3) ^ 5, 4) : h - 1;
            if (y > top) continue;
            boolean corner = (x == 0 || x == w - 1) && (z == 0 || z == d - 1);
            boolean window = !corner && y % 3 == 1 && y < h - 1 && ((x + z) % 3 != 0);
            BlockState s = y == top || corner ? trim : window ? glass : wall;
            m.put(new BlockPos(x0 + x, y0 + y, z0 + z), s);
        }
    }
}
