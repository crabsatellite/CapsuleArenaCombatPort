package dev.capsulearena.client.hud;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Owns the visible map tiles and a single asynchronous request for the current pilot. */
final class ArenaPilotMapTiles implements AutoCloseable {
    private static final int RETRY_TICKS = 20;
    private static final int REFRESH_TICKS = 120;
    private static final int TIMEOUT_TICKS = 100;
    private static final int MAX_IMAGE_SIDE = 512;
    private static volatile Provider provider;
    private Region bounds;
    private List<Region> required = List.of();
    private final Map<Region, Tile> tiles = new HashMap<>();
    private final Map<Region, Long> lastRequests = new HashMap<>();
    private Pending pending;
    private long requestedAt = Long.MIN_VALUE;

    interface Provider {
        List<Region> partition(Region bounds);
        void request(ResourceKey<Level> dimension, Region region, BiConsumer<Region, NativeImage> reply);
    }

    record Region(int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        static Region forRaster(int firstX, int firstZ, int blocks) {
            return new Region(firstX >> 4, firstZ >> 4,
                    (firstX + blocks - 1) >> 4, (firstZ + blocks - 1) >> 4);
        }

        List<Region> splitAt(int chunksPerSide) {
            var parts = new ArrayList<Region>();
            for (int z = minChunkZ; z <= maxChunkZ;) {
                int lastZ = Math.min(maxChunkZ, (Math.floorDiv(z, chunksPerSide) + 1) * chunksPerSide - 1);
                for (int x = minChunkX; x <= maxChunkX;) {
                    int lastX = Math.min(maxChunkX, (Math.floorDiv(x, chunksPerSide) + 1) * chunksPerSide - 1);
                    parts.add(new Region(x, z, lastX, lastZ));
                    x = lastX + 1;
                }
                z = lastZ + 1;
            }
            return List.copyOf(parts);
        }

        Region alignedStart(int chunksPerSide) {
            return new Region(Math.floorDiv(minChunkX, chunksPerSide) * chunksPerSide,
                    Math.floorDiv(minChunkZ, chunksPerSide) * chunksPerSide, maxChunkX, maxChunkZ);
        }
    }

    record Tile(Region region, int width, int height, int[] colors, boolean opaque) {
        int colorAt(double worldX, double worldZ) {
            int firstX = region.minChunkX() << 4;
            int firstZ = region.minChunkZ() << 4;
            int blocksX = (region.maxChunkX() - region.minChunkX() + 1) << 4;
            int blocksZ = (region.maxChunkZ() - region.minChunkZ() + 1) << 4;
            int x = (int) Math.floor((worldX - firstX) * width / blocksX);
            int z = (int) Math.floor((worldZ - firstZ) * height / blocksZ);
            return x >= 0 && x < width && z >= 0 && z < height ? colors[z * width + x] : 0;
        }
    }

    private static final class Pending {
        private final Region region;
        private volatile boolean closed;
        private volatile Reply reply;

        private Pending(Region region) { this.region = region; }

        private void accept(Region source, NativeImage image) {
            try (image) {
                if (closed) return;
                Tile result = image == null ? null : readImage(region, source, image);
                synchronized (this) {
                    if (!closed) reply = new Reply(result);
                }
            }
        }

        private synchronized void cancel() {
            closed = true;
            reply = null;
        }
    }

    private record Reply(Tile tile) {}

    static void install(Provider source) { provider = source; }
    Collection<Tile> tiles() { return tiles.values(); }
    boolean hasResources() { return !tiles.isEmpty() || pending != null; }

    boolean fullyMapped() {
        return !required.isEmpty() && required.size() == tiles.size() && tiles.values().stream().allMatch(Tile::opaque);
    }

    boolean update(ResourceKey<Level> dimension, int firstX, int firstZ, int blocks, long tick) {
        var source = provider;
        if (source == null) return false;

        Region nextBounds = Region.forRaster(firstX, firstZ, blocks);
        boolean changed = !nextBounds.equals(bounds);
        if (changed) {
            bounds = nextBounds;
            required = source.partition(bounds);
            tiles.keySet().retainAll(required);
            lastRequests.keySet().retainAll(required);
            if (pending != null && !required.contains(pending.region)) clearPending();
        }
        Reply reply = pending == null ? null : pending.reply;
        if (reply != null) {
            Tile result = reply.tile();
            if (result != null) {
                tiles.put(result.region(), result);
                changed = true;
            }
            clearPending();
        }
        if (pending != null && tick - requestedAt >= TIMEOUT_TICKS) clearPending();

        if (pending == null && (requestedAt == Long.MIN_VALUE || tick - requestedAt >= RETRY_TICKS)) {
            Region region = nextRequest(tick);
            if (region == null) return changed;
            requestedAt = tick;
            lastRequests.put(region, tick);
            var request = new Pending(region);
            pending = request;
            try {
                source.request(dimension, region, request::accept);
            } catch (RuntimeException unavailable) {
                clearPending();
            }
        }
        return changed;
    }

    private Region nextRequest(long tick) {
        Region next = null;
        long oldest = Long.MAX_VALUE;
        for (Region region : required) {
            long last = lastRequests.getOrDefault(region, Long.MIN_VALUE);
            int interval = tiles.containsKey(region) ? REFRESH_TICKS : RETRY_TICKS;
            if (last < oldest && (last == Long.MIN_VALUE || tick - last >= interval)) {
                next = region;
                oldest = last;
            }
        }
        return next;
    }

    private void clearPending() {
        if (pending != null) pending.cancel();
        pending = null;
    }

    private static Tile readImage(Region region, Region source, NativeImage image) {
        int imageWidth = image.getWidth();
        int imageHeight = image.getHeight();
        if (imageWidth <= 0 || imageHeight <= 0 || imageWidth > MAX_IMAGE_SIDE || imageHeight > MAX_IMAGE_SIDE) return null;
        int chunksX = source.maxChunkX() - source.minChunkX() + 1;
        int chunksZ = source.maxChunkZ() - source.minChunkZ() + 1;
        int startX = (region.minChunkX() - source.minChunkX()) * imageWidth / chunksX;
        int startZ = (region.minChunkZ() - source.minChunkZ()) * imageHeight / chunksZ;
        int endX = (region.maxChunkX() - source.minChunkX() + 1) * imageWidth / chunksX;
        int endZ = (region.maxChunkZ() - source.minChunkZ() + 1) * imageHeight / chunksZ;
        if (startX < 0 || startZ < 0 || endX > imageWidth || endZ > imageHeight
                || endX <= startX || endZ <= startZ) return null;
        int width = endX - startX;
        int height = endZ - startZ;
        int[] colors = new int[width * height];
        boolean allOpaque = true;
        boolean hasTerrain = false;
        for (int z = 0; z < height; z++) {
            for (int x = 0; x < width; x++) {
                int color = image.getPixelRGBA(startX + x, startZ + z);
                int alpha = color >>> 24;
                allOpaque &= alpha == 255;
                hasTerrain |= alpha >= 128;
                colors[z * width + x] = color;
            }
        }
        return hasTerrain ? new Tile(region, width, height, colors, allOpaque) : null;
    }

    @Override
    public void close() {
        clearPending();
        bounds = null;
        required = List.of();
        tiles.clear();
        lastRequests.clear();
        requestedAt = Long.MIN_VALUE;
    }
}
