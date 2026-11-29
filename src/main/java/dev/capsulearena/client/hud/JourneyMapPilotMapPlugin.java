package dev.capsulearena.client.hud;

import dev.capsulearena.CapsuleArena;
import com.mojang.blaze3d.platform.NativeImage;
import journeymap.api.v2.client.IClientAPI;
import journeymap.api.v2.client.IClientPlugin;
import journeymap.api.v2.client.display.Context;
import journeymap.api.v2.common.JourneyMapPlugin;
import journeymap.api.v2.common.event.ClientEventRegistry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import java.util.List;
import java.util.function.BiConsumer;

/** Discovered and loaded by JourneyMap when its client API is present. */
@JourneyMapPlugin(apiVersion = IClientAPI.API_VERSION)
public final class JourneyMapPilotMapPlugin implements IClientPlugin {
    private static final int REGION_CHUNKS = 32;
    @Override
    public String getModId() {
        return CapsuleArena.MODID;
    }

    @Override
    public void initialize(IClientAPI api) {
        ClientEventRegistry.ENTITY_RADAR_UPDATE_EVENT.subscribe(getModId(), event -> {
            var wrapped = event.getWrappedEntity();
            var entity = wrapped.getEntityRef().get();
            if (entity != null) ArenaMiniMapMarkers.observeJourneyMapIcon(entity, wrapped.getEntityIconLocation());
        });
        JourneyMapRadarCompatibility.install();
        ArenaPilotMapTiles.install(new ArenaPilotMapTiles.Provider() {
            @Override
            public List<ArenaPilotMapTiles.Region> partition(ArenaPilotMapTiles.Region bounds) {
                // JourneyMap 6.0.9 can fail to merge requests crossing its region boundaries.
                return bounds.splitAt(REGION_CHUNKS);
            }

            @Override
            public void request(ResourceKey<Level> dimension, ArenaPilotMapTiles.Region region,
                    BiConsumer<ArenaPilotMapTiles.Region, NativeImage> reply) {
                // JourneyMap 6.0.9 writes from the region origin. Request an aligned prefix and retain only the pilot's crop.
                var source = region.alignedStart(REGION_CHUNKS);
                api.requestMapTile(getModId(), dimension, Context.MapType.Day,
                        new ChunkPos(source.minChunkX(), source.minChunkZ()),
                        new ChunkPos(source.maxChunkX(), source.maxChunkZ()), null, 0, false,
                        image -> reply.accept(source, image));
            }
        });
    }
}
