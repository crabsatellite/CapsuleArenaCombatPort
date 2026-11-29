package dev.capsulearena.hud;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Headless rendering plan shared by GameTest and the physical client.
 * The command vocabulary deliberately contains source sprites and bars only;
 * there is no Minecraft widget or font command that a green test could hide.
 */
public record ArenaBattleHudRenderPlan(
        List<SpriteCommand> sprites,
        List<SourceTextureCommand> weaponIcons,
        List<RadarContactCommand> radarContacts,
        MiniMapTerrainCommand miniMapTerrain
) {
    private static final Pattern TEXTURE_STEM = Pattern.compile("[a-z0-9_-][a-z0-9_.-]*");

    public ArenaBattleHudRenderPlan {
        sprites = Collections.unmodifiableList(new ArrayList<>(sprites));
        weaponIcons = Collections.unmodifiableList(new ArrayList<>(weaponIcons));
        radarContacts = Collections.unmodifiableList(new ArrayList<>(radarContacts));
    }

    public static ArenaBattleHudRenderPlan compile(ArenaBattleHudState state) {
        return compile(state, ArenaBattleHudAnimationState.immediate(state),
                ArenaSundryBoostAnimationState.immediate(state));
    }

    public static ArenaBattleHudRenderPlan compile(
            ArenaBattleHudState state,
            ArenaBattleHudAnimationState.VisualState visualState) {
        return compile(state, visualState,
                ArenaSundryBoostAnimationState.immediate(state));
    }

    public static ArenaBattleHudRenderPlan compile(
            ArenaBattleHudState state,
            ArenaBattleHudAnimationState.VisualState visualState,
            ArenaSundryBoostAnimationState.VisualState boostVisualState) {
        return compile(state, visualState, boostVisualState, state.selectedWeaponSlot());
    }

    public static ArenaBattleHudRenderPlan compile(
            ArenaBattleHudState state,
            ArenaBattleHudAnimationState.VisualState visualState,
            ArenaSundryBoostAnimationState.VisualState boostVisualState,
            int weaponTintSlot) {
        List<SpriteCommand> sprites = new ArrayList<>();
        List<SourceTextureCommand> weaponIcons = new ArrayList<>();
        List<RadarContactCommand> radarContacts = new ArrayList<>();
        MiniMapMode miniMapMode = state.sourceRespawning()
                ? MiniMapMode.RESPAWN_EXPANDED : MiniMapMode.NORMAL;
        if (miniMapMode == MiniMapMode.NORMAL) {
            sprites.add(new SpriteCommand(ArenaBattleHudLayout.RADAR));
            sprites.add(new SpriteCommand(ArenaBattleHudLayout.MINI_MAP_OVERLAY));
            sprites.add(new SpriteCommand(ArenaBattleHudLayout.MINI_MAP_PANEL));
        } else {
            sprites.add(new SpriteCommand(
                    ArenaBattleHudLayout.EXPANDED_MINI_MAP_OVERLAY));
            sprites.add(new SpriteCommand(
                    ArenaBattleHudLayout.EXPANDED_MINI_MAP_PANEL));
        }
        for (ArenaBattleHudLayout.Element element
                : ArenaBattleHudLayout.sourceConfirmedStaticElements()) {
            sprites.add(playerInfoSprite(element, visualState));
        }
        sprites.add(playerInfoSprite(
                ArenaBattleHudLayout.playerInfoUnitType(state.sourceAffinityTypeRaw()), visualState));

        addPlayerInfoFill(sprites,
                (int) (ArenaBattleHudLayout.PLAYER_INFO_HP_WIDTH
                        * visualState.smoothedHealthFraction()),
                ArenaBattleHudLayout::playerInfoSmoothedHealthFill, visualState);
        addPlayerInfoFill(sprites,
                (int) (ArenaBattleHudLayout.PLAYER_INFO_HP_WIDTH
                        * visualState.healthFraction()),
                ArenaBattleHudLayout::playerInfoHealthFill, visualState);
        addPlayerInfoFill(sprites,
                (int) (ArenaBattleHudLayout.PLAYER_INFO_SHIELD_WIDTH
                        * visualState.shieldFraction()),
                ArenaBattleHudLayout::playerInfoShieldFill, visualState);
        addPlayerInfoFill(sprites,
                (int) (ArenaBattleHudLayout.PLAYER_INFO_SP_WIDTH
                        * visualState.specialFraction()),
                ArenaBattleHudLayout::playerInfoSpecialFill, visualState);

        if (boostVisualState.alpha() > 0) {
            sprites.add(new SpriteCommand(
                    ArenaBattleHudLayout.SUNDRY_BOOST_FRAME,
                    boostVisualState.alpha()));
            int boostWidth = (int) (ArenaBattleHudLayout.SUNDRY_BOOST_WIDTH
                    * boostVisualState.liveFraction());
            if (boostWidth >= 1) {
                sprites.add(new SpriteCommand(
                        ArenaBattleHudLayout.sundryBoostFill(
                                boostVisualState.fill(), boostWidth),
                        boostVisualState.alpha()));
            }
        }

        for (ArenaBattleHudState.WeaponState weapon : state.weapons()) {
            boolean active = weapon.slot() == state.selectedWeaponSlot();
            boolean item = weapon.slot() == dev.capsulearena.combat.SourceCombatItemRegistry.ITEM_ACTION_SLOT;
            boolean available = weapon.enabled() && (item ? weapon.ammoFraction() >= 1.0f
                    : weapon.slot() == 3 ? state.specialFraction() >= 1.0f
                    : weapon.ammoMax() == 0 || weapon.ammoCurrent() > 0);
            // AAE172/AA7FC4 read pending +244 for tint; AAE212/AA803E
            // still read committed +240 for the expanded geometry.
            int tintArgb = ArenaBattleHudLayout.weaponTintArgb(available, active,
                    weapon.slot() == weaponTintSlot);
            boolean selectedAmmoBranch = active && weapon.ammoMax() > 0;
            boolean unavailableSelected = selectedAmmoBranch && !available;
            ArenaBattleHudLayout.Element frame =
                    ArenaBattleHudLayout.weaponSlot(
                            weapon.slot(), state.selectedWeaponSlot(), unavailableSelected);
            // The source ammo-bearing selected branch draws fill before frame;
            // its no-ammo (melee) branch and inactive branches do the opposite.
            if (!selectedAmmoBranch) {
                sprites.add(new SpriteCommand(frame, 255, tintArgb, 0.0f, 0.0f));
            }
            float sourceFraction = weapon.slot() == 3
                    ? state.specialFraction() : weapon.ammoFraction();
            int sourceWidth = (int) ((active ? 153.0f : 127.0f) * sourceFraction);
            if (weapon.enabled() && sourceWidth >= 1) {
                sprites.add(new SpriteCommand(
                        ArenaBattleHudLayout.weaponFill(
                                weapon.slot(), state.selectedWeaponSlot(), sourceWidth,
                                unavailableSelected),
                        255, unavailableSelected && weapon.slot() == 3 ? 0xFFFFFFFF : tintArgb,
                        0.0f, 0.0f));
            }
            if (selectedAmmoBranch) {
                sprites.add(new SpriteCommand(frame, 255, tintArgb, 0.0f, 0.0f));
            }
            String textureId = sourceTextureId(active
                    ? weapon.selectedHudTexturePath() : weapon.hudTexturePath());
            if (!textureId.isBlank()) {
                if (active && item) {
                    var size = SourceCombatItemHud.selectedSize(textureId);
                    int sourceY = unavailableSelected ? 128 : 0;
                    int cropHeight = Math.min(128, size.height() - sourceY);
                    weaponIcons.add(new SourceTextureCommand(
                            "weapon-5-selected-icon", textureId, 48, sourceY,
                            160, cropHeight, ArenaBattleHudLayout.weaponSlotX(weapon.slot(), state.selectedWeaponSlot()) + 10,
                            653, 160, cropHeight, size.width(), size.height(), 0xFFFFFFFF,
                            "FUN_00AB8920 use weapon +0x50D; FUN_00AA7F70 selected item crop"));
                } else if (active) {
                    weaponIcons.add(new SourceTextureCommand(
                            "weapon-" + (weapon.slot() + 1) + "-selected-icon",
                            textureId, 54, unavailableSelected ? 163 : 35, 168, 93,
                            ArenaBattleHudLayout.weaponSlotX(
                                    weapon.slot(), state.selectedWeaponSlot()) + 10,
                            686, 168, 93,
                            256, 256, 0xFFFFFFFF,
                            "FUN_00AB60D0 +0x50D; FUN_00AAE060 selected +0x19FC,+0x1A0C,+0x1A10"));
                } else {
                    weaponIcons.add(new SourceTextureCommand(
                            "weapon-" + (weapon.slot() + 1) + "-icon",
                            textureId, 0, 8, 128, 56,
                            ArenaBattleHudLayout.weaponSlotX(
                                    weapon.slot(), state.selectedWeaponSlot()) + 5,
                            item ? 717 : 724, 128, 56,
                            128, 64, tintArgb,
                            "FUN_00AB60D0 +0x4D1 and FUN_00AAE060 normal crop"));
                }
            }
        }
        int centerBlockX = (int) Math.floor(state.worldX());
        int centerBlockZ = (int) Math.floor(state.worldZ());
        var terrain = ArenaMiniMapTerrainPlan.projection(centerBlockX, centerBlockZ, state.ownerYawDegrees());
        for (ArenaBattleHudState.RadarContact contact : state.radarContacts()) {
            if (miniMapMode == MiniMapMode.RESPAWN_EXPANDED) break;
            ArenaRadarProjection.ProjectedContact projected = ArenaRadarProjection.projectOnTerrain(
                    contact, state.worldX(), state.worldZ(), terrain);
            ArenaBattleHudLayout.Element marker = ArenaBattleHudLayout.radarContact(
                    projected.type(), 0, 0);
            int width = marker.source().width();
            int height = marker.source().height();
            int destinationX = Math.round(projected.centerX() - width * 0.5f);
            int destinationY = Math.round(projected.centerY() - height * 0.5f);
            radarContacts.add(new RadarContactCommand(
                    ArenaBattleHudLayout.radarContact(
                            projected.type(), destinationX, destinationY),
                    projected.centerX(), projected.centerY(),
                    projected.rotationDegrees(), contact.entityId(),
                    projected.type().sourceType()));
        }
        int miniMapDestinationX = miniMapMode == MiniMapMode.NORMAL
                ? ArenaMiniMapTerrainPlan.DESTINATION_X : 384;
        int miniMapDestinationY = miniMapMode == MiniMapMode.NORMAL
                ? ArenaMiniMapTerrainPlan.DESTINATION_Y : 276;
        MiniMapTerrainCommand miniMapTerrain = new MiniMapTerrainCommand(
                centerBlockX,
                centerBlockZ,
                state.ownerYawDegrees(),
                miniMapDestinationX,
                miniMapDestinationY,
                ArenaMiniMapTerrainPlan.TEXTURE_SIZE,
                ArenaMiniMapTerrainPlan.SAMPLE_DIAMETER_BLOCKS,
                miniMapMode,
                state.sourceRespawnTotalTicks(),
                state.sourceRespawnRemainingTicks(),
                state.sourceRespawnSequence(),
                ArenaRespawnSelectionPlan.currentMinecraftMode(
                        state.sourceRespawning(), state.sourceRespawnSequence()),
                "source-cminimap-256-carrier-minecraft-terrain-adapter-v1");
        return new ArenaBattleHudRenderPlan(
                sprites, weaponIcons, radarContacts, miniMapTerrain);
    }

    private static void addPlayerInfoFill(
            List<SpriteCommand> sprites, int width,
            java.util.function.IntFunction<ArenaBattleHudLayout.Element> factory,
            ArenaBattleHudAnimationState.VisualState visualState) {
        if (width >= 1) {
            sprites.add(playerInfoSprite(factory.apply(width), visualState));
        }
    }

    private static SpriteCommand playerInfoSprite(
            ArenaBattleHudLayout.Element element,
            ArenaBattleHudAnimationState.VisualState visualState) {
        return new SpriteCommand(element, 255, 0xFFFFFFFF,
                visualState.playerInfoOffsetX(), visualState.playerInfoOffsetY());
    }

    public record SpriteCommand(
            ArenaBattleHudLayout.Element element, int alpha, int colorArgb,
            float offsetX, float offsetY) {
        public SpriteCommand(ArenaBattleHudLayout.Element element) {
            this(element, 255, 0xFFFFFFFF, 0.0f, 0.0f);
        }

        public SpriteCommand(ArenaBattleHudLayout.Element element, int alpha) {
            this(element, alpha, 0xFFFFFFFF, 0.0f, 0.0f);
        }

        public SpriteCommand {
            if (element == null || alpha < 0 || alpha > 255
                    || !Float.isFinite(offsetX) || !Float.isFinite(offsetY)) {
                throw new IllegalArgumentException("invalid source sprite command");
            }
        }
    }

    public record RadarContactCommand(
            ArenaBattleHudLayout.Element element,
            float pivotX,
            float pivotY,
            float rotationDegrees,
            int entityId,
            int sourceType
    ) {}

    public record SourceTextureCommand(
            String id, String textureId,
            int sourceX, int sourceY, int sourceWidth, int sourceHeight,
            int destinationX, int destinationY,
            int destinationWidth, int destinationHeight,
            int textureWidth, int textureHeight,
            int colorArgb,
            String provenance) {
        public SourceTextureCommand {
            if (id == null || id.isBlank() || textureId == null
                    || !TEXTURE_STEM.matcher(textureId).matches()) {
                throw new IllegalArgumentException("invalid source weapon icon: " + textureId);
            }
            if (sourceX < 0 || sourceY < 0 || sourceWidth <= 0 || sourceHeight <= 0
                    || sourceX + sourceWidth > textureWidth
                    || sourceY + sourceHeight > textureHeight
                    || destinationX < 0 || destinationY < 0
                    || destinationWidth <= 0 || destinationHeight <= 0) {
                throw new IllegalArgumentException("invalid source weapon icon geometry: " + id);
            }
        }
    }

    public record MiniMapTerrainCommand(
            int centerBlockX,
            int centerBlockZ,
            float pilotYawDegrees,
            int destinationX,
            int destinationY,
            int textureSize,
            int sampleDiameterBlocks,
            MiniMapMode mode,
            int respawnTotalTicks,
            int respawnRemainingTicks,
            int respawnSequence,
            ArenaRespawnSelectionPlan respawnSelection,
            String adapterId
    ) {}

    public enum MiniMapMode {
        NORMAL,
        RESPAWN_EXPANDED
    }

    static String sourceTextureId(String path) {
        if (path == null || path.isBlank()) return "";
        String normalized = path.replace('\\', '/');
        String filename = normalized.substring(normalized.lastIndexOf('/') + 1);
        int dot = filename.lastIndexOf('.');
        String id = (dot >= 0 ? filename.substring(0, dot) : filename).toLowerCase(Locale.ROOT);
        return TEXTURE_STEM.matcher(id).matches() ? id : "";
    }
}
