package dev.capsulearena.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.ModEntities;
import dev.capsulearena.combat.SourceEquipmentSkillRegistry;
import dev.capsulearena.combat.SourceCombatItemRegistry;
import dev.capsulearena.data.UnitRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.movement.SourceCustomMovementSkillRegistry;

import java.util.List;

/**
 * Server commands for Capsule Arena.
 * <p>
 * Available commands (require permission level 2 = operator):
 * <ul>
 *   <li>{@code /arena spawn <unitId>} — Spawns a UnitEntity at the executor's
 *       position with the given unit ID. The unit ID is tab-completed from
 *       {@link UnitRegistry#getUnitIds()}. Stats are applied via
 *       {@link UnitEntity#setUnitId(String)}.</li>
 *   <li>{@code /arena list} — Lists all available unit IDs (up to 50, sorted).</li>
 *   <li>{@code /arena spawnequipment <unitId> <skillId>} — Spawns a unit with
 *       one explicit current-client CUnit+0xAC8 resistance skill.</li>
 *   <li>{@code /arena spawnleader <unitId>} — Spawns a unit after the source
 *       OBJ_MSG_SET_LEADER speed branch has been applied.</li>
 * </ul>
 */
public final class ArenaCommands {

    private ArenaCommands() {}

    /**
     * Register the {@code /arena} command tree with the server's command dispatcher.
     * Called from the mod's RegisterCommandsEvent handler.
     */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("arena")
                        .requires(source -> source.hasPermission(2)) // op-only
                        .then(Commands.literal("spawn")
                                .then(Commands.argument("unitId", StringArgumentType.string())
                                        .suggests(SUGGEST_UNIT_IDS)
                                        .executes(ArenaCommands::spawnUnit)))
                        .then(Commands.literal("spawnprofile")
                                .then(Commands.argument("unitId", StringArgumentType.string())
                                        .suggests(SUGGEST_SERVER_RUSH_UNIT_IDS)
                                        .then(Commands.literal("server-rush")
                                                .executes(ArenaCommands::spawnServerRushUnit))))
                        .then(Commands.literal("spawnloadout")
                                .then(Commands.argument("unitId", StringArgumentType.string())
                                        .suggests(SUGGEST_UNIT_IDS)
                                        .then(Commands.argument(
                                                        "skillIds", StringArgumentType.string())
                                                .suggests(SUGGEST_CUSTOM_MOVEMENT_SKILL_IDS)
                                                .executes(ArenaCommands::spawnLoadoutUnit))))
                        .then(Commands.literal("spawnequipment")
                                .then(Commands.argument("unitId", StringArgumentType.string())
                                        .suggests(SUGGEST_UNIT_IDS)
                                        .then(Commands.argument(
                                                        "skillId", IntegerArgumentType.integer())
                                                .suggests(SUGGEST_RUNTIME_EQUIPMENT_SKILL_IDS)
                                                .executes(ArenaCommands::spawnEquipmentUnit))))
                        .then(Commands.literal("spawnitem")
                                .then(Commands.argument("unitId", StringArgumentType.string())
                                        .suggests(SUGGEST_UNIT_IDS)
                                        .then(Commands.argument("itemId", IntegerArgumentType.integer())
                                                .suggests(SUGGEST_COMBAT_ITEM_IDS)
                                                .then(Commands.argument("count", IntegerArgumentType.integer(1))
                                                        .executes(ArenaCommands::spawnCombatItemUnit)))))
                        .then(Commands.literal("spawnleader")
                                .then(Commands.argument("unitId", StringArgumentType.string())
                                        .suggests(SUGGEST_UNIT_IDS)
                                        .executes(ArenaCommands::spawnLeaderUnit)))
                        .then(Commands.literal("list")
                                .executes(ArenaCommands::listUnits))
        );
    }

    /** Tab-completion provider that suggests all registered unit IDs. */
    private static final SuggestionProvider<CommandSourceStack> SUGGEST_UNIT_IDS =
            (context, builder) -> SharedSuggestionProvider.suggest(
                    UnitRegistry.getUnitIds(), builder);

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_SERVER_RUSH_UNIT_IDS =
            (context, builder) -> SharedSuggestionProvider.suggest(
                    UnitRegistry.getUnitIds().stream()
                            .filter(id -> UnitRegistry.getUnit(id).getServerRushProfile() != null)
                            .sorted(), builder);

    private static final SuggestionProvider<CommandSourceStack>
            SUGGEST_CUSTOM_MOVEMENT_SKILL_IDS =
            (context, builder) -> SharedSuggestionProvider.suggest(
                    SourceCustomMovementSkillRegistry.getSkillIds().stream()
                            .sorted().map(String::valueOf), builder);

    private static final SuggestionProvider<CommandSourceStack>
            SUGGEST_RUNTIME_EQUIPMENT_SKILL_IDS =
            (context, builder) -> SharedSuggestionProvider.suggest(
                    SourceEquipmentSkillRegistry.getKnownSkillIds().stream()
                            .filter(id -> SourceEquipmentSkillRegistry.getProfile(id) != null
                                    && SourceEquipmentSkillRegistry.getProfile(id)
                                    .runtimeSupported())
                            .sorted().map(String::valueOf), builder);

    private static final SuggestionProvider<CommandSourceStack> SUGGEST_COMBAT_ITEM_IDS =
            (context, builder) -> SharedSuggestionProvider.suggest(
                    SourceCombatItemRegistry.ids().stream()
                            .filter(id -> SourceCombatItemRegistry.get(id).runtimeConsumed()
                                    && SourceCombatItemRegistry.get(id).allowedInNormalMode())
                            .sorted().map(String::valueOf), builder);

    /**
     * Spawns a new UnitEntity at the command executor's position.
     * The entity is created with the specified unit ID, which triggers
     * stat application (HP, speed, boost) from the UnitDefinition.
     */
    private static int spawnUnit(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String unitId = StringArgumentType.getString(context, "unitId");
        if (UnitRegistry.getUnit(unitId) == null) {
            source.sendFailure(Component.literal("Unknown unit: " + unitId));
            return 0;
        }

        ServerLevel level = source.getLevel();
        Vec3 spawnPos = source.getPosition();

        UnitEntity entity = new UnitEntity(ModEntities.UNIT_ENTITY.get(), level);
        entity.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, 0.0f, 0.0f);
        entity.setUnitId(unitId); // triggers applyUnitStats() -> sets HP, speed, boost
        level.addFreshEntity(entity);

        source.sendSuccess(() -> Component.literal(
                "Spawned unit " + unitId), true);
        return 1;
    }

    private static int spawnServerRushUnit(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String unitId = StringArgumentType.getString(context, "unitId");
        var definition = UnitRegistry.getUnit(unitId);
        if (definition == null || definition.getServerRushProfile() == null) {
            source.sendFailure(Component.literal(
                    "No explicit server Rush profile for unit: " + unitId));
            return 0;
        }
        ServerLevel level = source.getLevel();
        Vec3 spawnPos = source.getPosition();
        UnitEntity entity = new UnitEntity(ModEntities.UNIT_ENTITY.get(), level);
        entity.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, 0.0f, 0.0f);
        entity.setUnitId(unitId);
        if (!entity.enableServerRushProfile()) {
            source.sendFailure(Component.literal("Failed to install server Rush profile for " + unitId));
            return 0;
        }
        level.addFreshEntity(entity);
        source.sendSuccess(() -> Component.literal(
                "Spawned unit " + unitId + " with explicit server-rush profile "
                        + definition.getServerRushProfile().profileId()), true);
        return 1;
    }

    private static int spawnLoadoutUnit(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String unitId = StringArgumentType.getString(context, "unitId");
        if (UnitRegistry.getUnit(unitId) == null) {
            source.sendFailure(Component.literal("Unknown unit: " + unitId));
            return 0;
        }
        List<Integer> skillIds;
        try {
            skillIds = SourceCustomMovementSkillRegistry.parseLoadout(
                    StringArgumentType.getString(context, "skillIds"));
        } catch (IllegalArgumentException exception) {
            source.sendFailure(Component.literal("Invalid custom movement loadout"));
            return 0;
        }
        ServerLevel level = source.getLevel();
        Vec3 spawnPos = source.getPosition();
        UnitEntity entity = new UnitEntity(ModEntities.UNIT_ENTITY.get(), level);
        entity.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, 0.0f, 0.0f);
        entity.setUnitId(unitId);
        if (!entity.setSourceCustomMovementLoadout(skillIds)) {
            source.sendFailure(Component.literal("Failed to install custom movement loadout"));
            return 0;
        }
        level.addFreshEntity(entity);
        source.sendSuccess(() -> Component.literal(
                "Spawned unit " + unitId + " with source custom movement loadout "
                        + SourceCustomMovementSkillRegistry.serialize(skillIds)), true);
        return 1;
    }

    private static int spawnEquipmentUnit(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String unitId = StringArgumentType.getString(context, "unitId");
        int skillId = IntegerArgumentType.getInteger(context, "skillId");
        if (UnitRegistry.getUnit(unitId) == null) {
            source.sendFailure(Component.literal("Unknown unit: " + unitId));
            return 0;
        }
        var equipmentProfile = SourceEquipmentSkillRegistry.getProfile(skillId);
        if (equipmentProfile == null || !equipmentProfile.runtimeSupported()) {
            source.sendFailure(Component.literal(
                    "Equipment skill is unknown or its effect fields are not ported: "
                            + skillId));
            return 0;
        }
        ServerLevel level = source.getLevel();
        Vec3 spawnPos = source.getPosition();
        UnitEntity entity = new UnitEntity(ModEntities.UNIT_ENTITY.get(), level);
        entity.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, 0.0f, 0.0f);
        entity.setUnitId(unitId);
        if (!entity.setSourceEquipmentSkillId(skillId)) {
            source.sendFailure(Component.literal(
                    "Failed to install source equipment skill " + skillId));
            return 0;
        }
        level.addFreshEntity(entity);
        source.sendSuccess(() -> Component.literal(
                "Spawned unit " + unitId + " with source equipment skill " + skillId), true);
        return 1;
    }

    private static int spawnCombatItemUnit(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String unitId = StringArgumentType.getString(context, "unitId");
        int itemId = IntegerArgumentType.getInteger(context, "itemId");
        int count = IntegerArgumentType.getInteger(context, "count");
        var item = SourceCombatItemRegistry.get(itemId);
        if (UnitRegistry.getUnit(unitId) == null || item == null
                || !item.runtimeConsumed()) {
            source.sendFailure(Component.literal(
                    "Unknown unit/item or item feature still requires reverse engineering"));
            return 0;
        }
        ServerLevel level = source.getLevel();
        Vec3 spawnPos = source.getPosition();
        UnitEntity entity = new UnitEntity(ModEntities.UNIT_ENTITY.get(), level);
        entity.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, 0.0f, 0.0f);
        entity.setUnitId(unitId);
        if (!entity.setSourceCombatItem(itemId, count)) return 0;
        level.addFreshEntity(entity);
        source.sendSuccess(() -> Component.literal(
                "Spawned unit " + unitId + " with source combat item "
                        + itemId + " x" + count), true);
        return 1;
    }

    private static int spawnLeaderUnit(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String unitId = StringArgumentType.getString(context, "unitId");
        if (UnitRegistry.getUnit(unitId) == null) {
            source.sendFailure(Component.literal("Unknown unit: " + unitId));
            return 0;
        }
        ServerLevel level = source.getLevel();
        Vec3 spawnPos = source.getPosition();
        UnitEntity entity = new UnitEntity(ModEntities.UNIT_ENTITY.get(), level);
        entity.moveTo(spawnPos.x, spawnPos.y, spawnPos.z, 0.0f, 0.0f);
        entity.setUnitId(unitId);
        if (!entity.setSourceLeader(true)) {
            source.sendFailure(Component.literal(
                    "Failed to install source leader state for " + unitId));
            return 0;
        }
        level.addFreshEntity(entity);
        source.sendSuccess(() -> Component.literal(
                "Spawned source leader unit " + unitId + " at speed multiplier "
                        + entity.getSourceSpeedMultiplier()), true);
        return 1;
    }

    /**
     * Lists all registered unit IDs in chat. Caps output at 50 entries to
     * avoid flooding the chat window for large unit collections.
     */
    private static int listUnits(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        var unitIds = UnitRegistry.getUnitIds();
        source.sendSuccess(() -> Component.literal(
                "Available units (" + unitIds.size() + "): " +
                        String.join(", ", unitIds.stream().sorted().limit(50).toList()) +
                        (unitIds.size() > 50 ? "... (+" + (unitIds.size() - 50) + " more)" : "")),
                false);
        return 1;
    }
}
