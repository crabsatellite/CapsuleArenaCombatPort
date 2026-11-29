package dev.capsulearena.client.hud;

import dev.capsulearena.entity.UnitEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Local visibility preferences. Match radar admission is evaluated separately. */
public final class ArenaMiniMapSettings {
    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.BooleanValue MECHS;
    private static final ModConfigSpec.BooleanValue HOSTILES;
    private static final ModConfigSpec.BooleanValue PLAYERS;
    private static final ModConfigSpec.BooleanValue OTHER_MOBS;

    static {
        var builder = new ModConfigSpec.Builder();
        MECHS = marker(builder, "mechs", true);
        HOSTILES = marker(builder, "hostileMobs", true);
        PLAYERS = marker(builder, "players", false);
        OTHER_MOBS = marker(builder, "otherMobs", false);
        SPEC = builder.build();
    }

    private ArenaMiniMapSettings() {}

    public static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, SPEC, "capsulearena-pilot-map-client.toml");
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }

    private static ModConfigSpec.BooleanValue marker(ModConfigSpec.Builder builder, String key, boolean initial) {
        return builder.translation("capsulearena.configuration.minimap." + key).define(key, initial);
    }

    static boolean shows(LivingEntity entity) {
        if (entity instanceof UnitEntity) return MECHS.get();
        if (entity instanceof Player) return PLAYERS.get() && !(entity.getVehicle() instanceof UnitEntity);
        if (isHostile(entity)) return HOSTILES.get();
        return entity instanceof Mob && OTHER_MOBS.get();
    }

    static boolean isHostile(LivingEntity entity) {
        return entity instanceof Enemy || entity.getType().getCategory() == MobCategory.MONSTER;
    }
}
