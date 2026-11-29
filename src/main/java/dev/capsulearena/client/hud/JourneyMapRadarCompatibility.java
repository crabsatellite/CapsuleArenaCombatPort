package dev.capsulearena.client.hud;

import dev.capsulearena.CapsuleArena;
import journeymap.api.v2.client.entity.WrappedEntity;
import journeymap.api.v2.common.tuple.Tuple2;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.world.entity.player.Player;

import java.lang.reflect.Method;
import java.util.Map;

/**
 * JourneyMap 6.0.9 only populates the public radar events as its radar data is
 * fetched. The pilot HUD suppresses the ordinary overlay, so borrow that data
 * and the existing icon textures without rendering a second map.
 */
final class JourneyMapRadarCompatibility implements ArenaMiniMapMarkers.JourneyMapPortraitSource {
    private final Object cache;
    private final Method mobs;
    private final Method players;
    private final Method animals;
    private final Method villagers;
    private final Method ambientCreatures;
    private final Method mobIcon;
    private final Method playerIcon;

    private JourneyMapRadarCompatibility() throws ReflectiveOperationException {
        var cacheClass = Class.forName("journeymap.client.data.DataCache");
        cache = cacheClass.getField("INSTANCE").get(null);
        mobs = cacheClass.getMethod("getMobs", boolean.class);
        players = cacheClass.getMethod("getPlayers", boolean.class);
        animals = cacheClass.getMethod("getAnimals", boolean.class);
        villagers = cacheClass.getMethod("getVillagers", boolean.class);
        ambientCreatures = cacheClass.getMethod("getAmbientCreatures", boolean.class);
        var dtoClass = Class.forName("journeymap.client.model.entity.EntityDTO");
        mobIcon = Class.forName("journeymap.client.render.draw.MobIconCache").getMethod("getMobIcon", dtoClass, boolean.class);
        playerIcon = Class.forName("journeymap.client.texture.TextureCache")
                .getMethod("getPlayerSkin", com.mojang.authlib.GameProfile.class);
    }

    static void install() {
        // The addon initializer runs before JourneyMap finishes configuring its
        // caches. First access must wait until the pilot HUD is actually drawn.
        ArenaMiniMapMarkers.installPortraitSource((hostile, players, other) -> {
            try {
                var source = new JourneyMapRadarCompatibility();
                ArenaMiniMapMarkers.installPortraitSource(source);
                source.refresh(hostile, players, other);
            } catch (ReflectiveOperationException | LinkageError error) {
                ArenaMiniMapMarkers.installPortraitSource(null);
                CapsuleArena.LOGGER.warn("JourneyMap radar cache is unavailable; keeping public radar events", error);
            }
        });
    }

    @Override
    public void refresh(boolean hostile, boolean showPlayers, boolean other) {
        try {
            if (hostile) collect(mobs);
            if (showPlayers) collect(players);
            if (other) {
                collect(animals);
                collect(villagers);
                collect(ambientCreatures);
            }
        } catch (ReflectiveOperationException | LinkageError error) {
            ArenaMiniMapMarkers.installPortraitSource(null);
            CapsuleArena.LOGGER.warn("JourneyMap radar cache refresh unavailable; using contact fallback icons", error);
        }
    }

    private void collect(Method provider) throws ReflectiveOperationException {
        if (!(provider.invoke(cache, false) instanceof Map<?, ?> entities)) return;
        for (Object value : entities.values()) {
            if (!(value instanceof WrappedEntity wrapped)) continue;
            var entity = wrapped.getEntityRef().get();
            if (entity == null || !ArenaMiniMapMarkers.acceptsJourneyMapIcon(entity)) continue;

            ArenaMiniMapMarkers.observeJourneyMapIcon(entity, wrapped.getEntityIconLocation());
            if (entity instanceof Player player) {
                if (playerIcon.invoke(null, player.getGameProfile()) instanceof DynamicTexture texture) {
                    ArenaMiniMapMarkers.borrowJourneyMapIcon(entity, texture);
                }
            } else if (mobIcon.invoke(null, value, false) instanceof Tuple2<?, ?> icon
                    && icon.b() instanceof DynamicTexture texture) {
                ArenaMiniMapMarkers.borrowJourneyMapIcon(entity, texture);
            }
        }
    }
}
