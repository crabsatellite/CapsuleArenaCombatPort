package dev.capsulearena.hud;

import java.util.Set;

/** Fail-closed policy for replacing Minecraft's combat HUD while piloting. */
public final class ArenaBattleHudPolicy {
    private ArenaBattleHudPolicy() {}

    /**
     * Vanilla gameplay layers that conflict with the source battle interface.
     * Chat, subtitles, titles and the debug overlay remain platform services,
     * not mobile-suit gauges, and are intentionally outside this set.
     */
    public static final Set<String> SUPPRESSED_VANILLA_LAYER_PATHS = Set.of(
            "crosshair",
            "hotbar",
            "jump_meter",
            "experience_bar",
            "player_health",
            "armor_level",
            "food_level",
            "vehicle_health",
            "air_level",
            "selected_item_name",
            "overlay_message",
            "experience_level",
            "effects",
            "boss_overlay",
            "scoreboard_sidebar"
    );

    public static final Set<String> SUPPRESSED_THIRD_PARTY_HUD_NAMESPACES = Set.of(
            "retrodamageindicators",
            "torohealth",
            "neat",
            "jade",
            "wthit",
            "theoneprobe",
            "appleskin",
            "healthoverlay",
            "damageindicator"
    );

    public static boolean suppressVanillaLayer(boolean piloting, String namespace,
                                               String path) {
        return piloting && "minecraft".equals(namespace)
                && SUPPRESSED_VANILLA_LAYER_PATHS.contains(path);
    }

    public static boolean suppressLayer(boolean piloting, String namespace, String path) {
        if (!piloting) return false;
        if (suppressVanillaLayer(true, namespace, path)) return true;
        return namespace != null && SUPPRESSED_THIRD_PARTY_HUD_NAMESPACES.contains(namespace);
    }
}
