package dev.capsulearena.client.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.ArenaBattleHudRenderPlan.MiniMapTerrainCommand;
import dev.capsulearena.hud.ArenaBattleHudRenderPlan.RadarContactCommand;
import dev.capsulearena.hud.ArenaMiniMapTerrainPlan;
import dev.capsulearena.hud.ArenaRadarProjection;
import dev.capsulearena.hud.SourceUnitCatalog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Owns the pilot HUD's contact snapshot and borrowed icon references. */
final class ArenaMiniMapMarkers {
    private static final int PILOT_FILL = 0xFFF4FFFA;
    private static final int PILOT_OUTLINE = 0xFF18362E;
    private static final int CONTACT_OUTLINE = 0xFF242321;
    private static final int ALLY_FRAME = 0xFF63ECB6;
    private static final int ENEMY_FRAME = 0xFFFF5757;
    private static final int LOCK_FRAME = 0xFFFFCB62;
    private static final int ICON_SIZE = 17;
    private static final int PORTRAIT_UPDATE_TICKS = 20;

    private static UnitEntity pilot;
    private static long sampledTick = Long.MIN_VALUE;
    private static long refreshedPortraitsAt = Long.MIN_VALUE;
    private static volatile JourneyMapPortraitSource portraitSource;

    interface JourneyMapPortraitSource {
        void refresh(boolean hostile, boolean players, boolean other);
    }

    static void installPortraitSource(JourneyMapPortraitSource source) {
        portraitSource = source;
    }
    private static List<LivingEntity> contacts = List.of();
    private static final Map<Integer, UUID> eligible = new HashMap<>();
    private static final Map<Integer, JourneyMapIcon> journeyMapIcons = new HashMap<>();
    private static final Map<String, Optional<Portrait>> unitPortraits = new HashMap<>();

    private ArenaMiniMapMarkers() {}

    static synchronized List<LivingEntity> contacts(UnitEntity owner) {
        if (pilot != owner) {
            clear();
            pilot = owner;
        }
        long tick = owner.level().getGameTime();
        if (sampledTick == tick) return contacts;

        double range = ArenaRadarProjection.RANGE_BLOCKS;
        contacts = owner.level().getEntitiesOfClass(LivingEntity.class, owner.getBoundingBox().inflate(range),
                entity -> entity != owner && entity.isAlive() && entity.distanceToSqr(owner) <= range * range
                        && ArenaMiniMapSettings.shows(entity));
        eligible.clear();
        for (LivingEntity contact : contacts) eligible.put(contact.getId(), contact.getUUID());
        journeyMapIcons.entrySet().removeIf(entry -> !entry.getValue().entityId().equals(eligible.get(entry.getKey())));
        sampledTick = tick;
        return contacts;
    }

    static void refreshPortraits(UnitEntity owner, List<LivingEntity> candidates) {
        var source = portraitSource;
        if (source == null) return;
        long tick = owner.level().getGameTime();
        if (refreshedPortraitsAt != Long.MIN_VALUE && tick >= refreshedPortraitsAt
                && tick - refreshedPortraitsAt < PORTRAIT_UPDATE_TICKS) return;
        refreshedPortraitsAt = tick;

        boolean hostile = false;
        boolean players = false;
        boolean other = false;
        for (LivingEntity contact : candidates) {
            if (contact instanceof UnitEntity) continue;
            if (contact instanceof Player) players = true;
            else if (ArenaMiniMapSettings.isHostile(contact)) hostile = true;
            else other = true;
        }
        if (hostile || players || other) source.refresh(hostile, players, other);
    }

    /** JourneyMap owns the textures. This HUD retains only identifiers for current radar candidates. */
    static synchronized void observeJourneyMapIcon(Entity entity, ResourceLocation icon) {
        if (pilot == null || pilot.level() != entity.level()
                || !entity.getUUID().equals(eligible.get(entity.getId()))) return;
        if (icon == null) {
            journeyMapIcons.remove(entity.getId());
        } else {
            var previous = journeyMapIcons.get(entity.getId());
            if (previous == null || previous.borrowed() == null && !icon.equals(previous.resource())) {
                journeyMapIcons.put(entity.getId(), new JourneyMapIcon(entity.getUUID(), icon, null));
            }
        }
    }

    static synchronized boolean acceptsJourneyMapIcon(Entity entity) {
        return pilot != null && pilot.level() == entity.level()
                && entity.getUUID().equals(eligible.get(entity.getId()))
                && !(entity instanceof UnitEntity);
    }

    static synchronized void borrowJourneyMapIcon(Entity entity, DynamicTexture texture) {
        if (texture != null && acceptsJourneyMapIcon(entity)) {
            journeyMapIcons.put(entity.getId(), new JourneyMapIcon(entity.getUUID(), null, texture));
        }
    }

    private static synchronized JourneyMapIcon journeyMapPortrait(Entity entity) {
        var icon = journeyMapIcons.get(entity.getId());
        return icon != null && icon.entityId().equals(entity.getUUID()) ? icon : null;
    }

    static synchronized void clear() {
        pilot = null;
        sampledTick = Long.MIN_VALUE;
        refreshedPortraitsAt = Long.MIN_VALUE;
        contacts = List.of();
        eligible.clear();
        journeyMapIcons.clear();
        unitPortraits.clear();
    }

    static void drawPilot(GuiGraphics graphics, MiniMapTerrainCommand terrain, UnitEntity owner) {
        var projection = ArenaMiniMapTerrainPlan.projection(
                terrain.centerBlockX(), terrain.centerBlockZ(), terrain.pilotYawDegrees());
        var position = projection.markerPixel(owner.getX(), owner.getZ());
        int x = terrain.destinationX() + Math.round(position.x());
        int y = terrain.destinationY() + Math.round(position.y());
        if (drawPortrait(graphics, owner, x, y, PILOT_FILL)) {
            graphics.fill(x - 2, y - 13, x + 3, y - 11, PILOT_FILL);
            return;
        }
        graphics.fill(x - 3, y - 8, x + 4, y + 3, PILOT_OUTLINE);
        graphics.fill(x - 7, y - 3, x + 8, y + 5, PILOT_OUTLINE);
        graphics.fill(x - 1, y - 6, x + 2, y + 3, PILOT_FILL);
        graphics.fill(x - 5, y - 1, x + 6, y + 3, PILOT_FILL);
    }

    static boolean drawContactPortrait(GuiGraphics graphics, Entity entity, RadarContactCommand command) {
        if (entity == null || command.sourceType() == ArenaRadarProjection.ContactType.OUTSIDE_ALLY.sourceType()
                || command.sourceType() == ArenaRadarProjection.ContactType.OUTSIDE_ENEMY.sourceType()) return false;
        int color = command.sourceType() == ArenaRadarProjection.ContactType.ALLY.sourceType() ? ALLY_FRAME
                : command.sourceType() == ArenaRadarProjection.ContactType.LOCKED_DEFAULT.sourceType()
                || command.sourceType() == ArenaRadarProjection.ContactType.LOCKED_ALTERNATE.sourceType()
                ? LOCK_FRAME : ENEMY_FRAME;
        return drawPortrait(graphics, entity, Math.round(command.pivotX()), Math.round(command.pivotY()), color);
    }

    private static boolean drawPortrait(GuiGraphics graphics, Entity entity, int x, int y, int frame) {
        var minecraft = Minecraft.getInstance();
        Portrait portrait = null;
        DynamicTexture borrowed = null;
        if (entity instanceof UnitEntity unit) {
            portrait = unitPortraits.computeIfAbsent(unit.getUnitId(), ArenaMiniMapMarkers::unitPortrait).orElse(null);
        } else {
            var icon = journeyMapPortrait(entity);
            if (icon == null) return false;
            borrowed = icon.borrowed();
            if (borrowed != null && borrowed.getPixels() == null) return false;
            if (borrowed == null) {
                ResourceLocation resource = icon.resource();
                if (minecraft.getTextureManager().getTexture(resource, null) == null
                        && minecraft.getResourceManager().getResource(resource).isEmpty()) return false;
                portrait = new Portrait(resource, 0, 0, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE);
            }
        }
        if (portrait == null && borrowed == null) return false;

        int left = x - ICON_SIZE / 2;
        int top = y - ICON_SIZE / 2;
        graphics.fill(left - 2, top - 2, left + ICON_SIZE + 2, top + ICON_SIZE + 2, CONTACT_OUTLINE);
        graphics.fill(left - 1, top - 1, left + ICON_SIZE + 1, top + ICON_SIZE + 1, frame);
        if (borrowed != null) {
            blitBorrowed(graphics, borrowed, left, top);
        } else {
            graphics.blit(portrait.texture(), left, top, ICON_SIZE, ICON_SIZE, portrait.u(), portrait.v(),
                    portrait.width(), portrait.height(), portrait.textureWidth(), portrait.textureHeight());
        }
        return true;
    }

    private static void blitBorrowed(GuiGraphics graphics, DynamicTexture borrowed, int left, int top) {
        graphics.flush();
        int priorTexture = RenderSystem.getShaderTexture(0);
        var priorShader = RenderSystem.getShader();
        var pose = graphics.pose().last().pose();
        try {
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.setShaderTexture(0, borrowed.getId());
            var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            buffer.addVertex(pose, left, top, 0).setUv(0, 0);
            buffer.addVertex(pose, left, top + ICON_SIZE, 0).setUv(0, 1);
            buffer.addVertex(pose, left + ICON_SIZE, top + ICON_SIZE, 0).setUv(1, 1);
            buffer.addVertex(pose, left + ICON_SIZE, top, 0).setUv(1, 0);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        } finally {
            RenderSystem.setShaderTexture(0, priorTexture);
            RenderSystem.setShader(() -> priorShader);
        }
    }

    private static Optional<Portrait> unitPortrait(String unitId) {
        var catalogue = SourceUnitCatalog.world();
        var entry = catalogue.entry(Integer.parseInt(unitId));
        if (entry == null) return Optional.empty();
        var frame = catalogue.library().sprite(entry.nonzeroNodeFlagSprite()).frames().getFirst();
        var texture = catalogue.library().texture(frame.texturePath());
        if (texture == null) return Optional.empty();
        var location = ResourceLocation.parse(texture.resource());
        if (Minecraft.getInstance().getResourceManager().getResource(location).isEmpty()) return Optional.empty();
        int width = Math.round(Math.abs(frame.u1() - frame.u0()) * texture.width());
        int height = Math.round(Math.abs(frame.v1() - frame.v0()) * texture.height());
        if (width == 0 || height == 0) return Optional.empty();
        return Optional.of(new Portrait(location,
                Math.min(frame.u0(), frame.u1()) * texture.width(),
                Math.min(frame.v0(), frame.v1()) * texture.height(),
                width, height, texture.width(), texture.height()));
    }

    private record JourneyMapIcon(UUID entityId, ResourceLocation resource, DynamicTexture borrowed) {}

    private record Portrait(ResourceLocation texture, float u, float v, int width, int height,
                            int textureWidth, int textureHeight) {}
}
