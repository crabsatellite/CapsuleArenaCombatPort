package dev.capsulearena.client.hud;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.combat.SourceCombatItemRegistry;
import dev.capsulearena.combat.SourceSniperControl;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.ArenaBattleHudLayout;
import dev.capsulearena.hud.ArenaBattleHudAnimationState;
import dev.capsulearena.hud.ArenaBattleHudPolicy;
import dev.capsulearena.hud.ArenaBattleHudRenderPlan;
import dev.capsulearena.hud.ArenaBattleHudState;
import dev.capsulearena.hud.ArenaCombatItemFlashState;
import dev.capsulearena.hud.ArenaSundryBoostAnimationState;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/** Renders the imported original battle interface without Minecraft HUD widgets or font. */
public final class ArenaBattleHudRenderer {
    private static final ArenaBattleHudAnimationState PLAYER_INFO_ANIMATION =
            new ArenaBattleHudAnimationState();
    private static final ArenaSundryBoostAnimationState SUNDRY_BOOST_ANIMATION =
            new ArenaSundryBoostAnimationState();
    private static final ArenaCombatItemFlashState COMBAT_ITEM_FLASH =
            new ArenaCombatItemFlashState();
    private static final ArenaMiniMapTerrainTexture MINI_MAP_TERRAIN =
            new ArenaMiniMapTerrainTexture();
    private static volatile int lastRenderedCombatItemFlashAlpha;
    private static volatile TypeIconDraw lastTypeIconDraw;
    private static volatile ArenaBattleHudRenderPlan.SourceTextureCommand lastItemIcon;
    public static ArenaBattleHudRenderPlan.SourceTextureCommand lastItemIcon() { return lastItemIcon; }
    private static volatile java.util.List<SkillIconDraw> lastSkillIconDraws=java.util.List.of();
    public record SkillProgressDraw(int slot,int skillId,dev.capsulearena.hud.SourceSkillHud.Progress progress,ArenaBattleHudLayout.ScaledDestination destination){}
    private static java.util.List<SkillProgressDraw> lastSkillProgressDraws=java.util.List.of();
    public static java.util.List<SkillProgressDraw> lastSkillProgressDraws(){return lastSkillProgressDraws;}
    private static volatile boolean lastSundryBoostFrameDrawn;
    private static volatile boolean cinematicSuppressedLastFrame;
    private static volatile java.util.List<dev.capsulearena.hud.SourceUiPanel.Draw> lastRespawnDraws = java.util.List.of();
    public static java.util.List<dev.capsulearena.hud.SourceUiPanel.Draw> lastRespawnDraws() { return lastRespawnDraws; }
    private static int hudAudioEntityId = -1;
    private static String hudAudioUnitId = "";
    private static int hudAudioSlot = -1;
    private static boolean hudAudioSpBar1Ready;
    private static boolean hudAudioSpMaxReady;
    private static long weaponSelectCueCount, spReadyCueCount, spMaxCueCount;
    public static long weaponSelectCueCount() { return weaponSelectCueCount; }
    public static long spReadyCueCount() { return spReadyCueCount; }
    public static long spMaxCueCount() { return spMaxCueCount; }
    public record SkillIconDraw(int slot,int skillId,int tintArgb,ArenaBattleHudLayout.ScaledDestination destination) {}
    public static java.util.List<SkillIconDraw> lastSkillIconDraws() { return lastSkillIconDraws; }

    public record TypeIconDraw(int entityId, int sourceAffinityTypeRaw,
                              ArenaBattleHudRenderPlan.SpriteCommand command) {}

    public static TypeIconDraw lastTypeIconDraw() { return lastTypeIconDraw; }
    public static boolean lastSundryBoostFrameDrawn() { return lastSundryBoostFrameDrawn; }
    public static void resetTestAnimationState(UnitEntity entity) {
        if (entity != null) SUNDRY_BOOST_ANIMATION.resetForTest(entity.getId(), entity.getBoostGauge());
    }

    private ArenaBattleHudRenderer() {}

    public static void suppressVanillaLayer(RenderGuiLayerEvent.Pre event,
                                            boolean piloting) {
        ResourceLocation name = event.getName();
        if (ArenaBattleHudPolicy.suppressVanillaLayer(
                piloting, name.getNamespace(), name.getPath())) {
            event.setCanceled(true);
        }
    }

    public static void render(
            GuiGraphics graphics, UnitEntity entity, float partialTick) {
        if (dev.capsulearena.client.camera.ArenaSpecialCameraController.active()) {
            // Source scripted specials own the whole screen.  The native HUD
            // is not composited over a Camera.setup sequence; the cinematic
            // overlay is drawn by ClientSetup after vanilla GUI layers.
            cinematicSuppressedLastFrame = true;
            return;
        }
        cinematicSuppressedLastFrame = false;
        // This GuiGraphics.blit overload does not enable blending. Without an
        // explicit pass, source alpha (e.g. the weapon fill's 77/255 * 127/255)
        // is written as opaque white over the world instead of composited.
        graphics.flush();
        boolean previousBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        int sourceRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int destinationRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int sourceAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int destinationAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        float[] previousColor = RenderSystem.getShaderColor().clone();
        theme = entity.hasAppliedUnitDefinition() ? entity.getUnitDefinition().getHudTheme() : null;
        try {
            prepareSourceBlit();
            renderSourceHud(graphics, entity, partialTick);
        } finally {
            theme = null;
            graphics.flush();
            graphics.setColor(previousColor[0], previousColor[1],
                    previousColor[2], previousColor[3]);
            RenderSystem.blendFuncSeparate(
                    sourceRgb, destinationRgb, sourceAlpha, destinationAlpha);
            if (previousBlend) RenderSystem.enableBlend();
            else RenderSystem.disableBlend();
        }
    }

    /** Testable marker for the source special-camera HUD gate. */
    public static boolean cinematicSuppressedLastFrame() {
        return cinematicSuppressedLastFrame;
    }

    /** Mark the GUI-layer gate when ClientSetup short-circuits the whole HUD. */
    public static void markCinematicSuppressed() {
        cinematicSuppressedLastFrame = true;
    }

    private static void prepareSourceBlit() {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
    }

    private static int weaponTintSlot(Minecraft minecraft, UnitEntity entity, ArenaBattleHudState state) {
        int committed = state.selectedWeaponSlot();
        if (minecraft.player == null || minecraft.player.getVehicle() != entity
                || state.sourceRespawning() || !entity.getTransformAnimationAction().isBlank()) {
            return committed;
        }
        int requested = minecraft.player.getInventory().selected;
        if (requested == committed || requested < 0 || requested >= state.weapons().size()) {
            return committed;
        }
        var entry = state.weapons().get(requested);
        if (!entry.enabled()) return committed;
        if (requested == SourceCombatItemRegistry.ITEM_ACTION_SLOT) return requested;
        if (SourceSniperControl.blocksWeaponSelection(entity.getSyncedAttackFsmState())) return committed;
        var definition = entity.getUnitDefinition();
        var weapon = definition == null ? null : definition.getCombatWeapon(requested);
        return weapon == null || (weapon.getDeliveryKind() == WeaponDeliveryKind.FUNNEL
                && entry.ammoCurrent() == 0) ? committed : requested;
    }

    private static void renderSourceHud(
            GuiGraphics graphics, UnitEntity entity, float partialTick) {
        Minecraft minecraft = Minecraft.getInstance();
        var contacts = ArenaMiniMapMarkers.contacts(entity);
        ArenaMiniMapMarkers.refreshPortraits(entity, contacts);
        ArenaBattleHudState state = ArenaBattleHudState.capture(entity, contacts);
        updateHudAudioCues(minecraft, entity, state);
        ArenaBattleHudLayout.Viewport viewport = ArenaBattleHudLayout.fit(
                (float) (minecraft.getWindow().getWidth() / minecraft.getWindow().getGuiScale()),
                (float) (minecraft.getWindow().getHeight() / minecraft.getWindow().getGuiScale()),
                state.selectedWeaponSlot());
        double sourceClockMilliseconds = (entity.tickCount
                + Math.clamp(partialTick, 0.0f, 1.0f)) * 50.0;
        ArenaCombatItemFlashState.VisualState flash =
                COMBAT_ITEM_FLASH.advanceSourceClock(
                        entity.getId(), sourceClockMilliseconds,
                        entity.isSourceCombatItemFlashStatusActive());
        lastRenderedCombatItemFlashAlpha = flash.alpha();
        ArenaBattleHudRenderPlan plan = ArenaBattleHudRenderPlan.compile(
                state, PLAYER_INFO_ANIMATION.advanceSourceClock(
                        entity.getId(), sourceClockMilliseconds, state),
                SUNDRY_BOOST_ANIMATION.advanceSourceClock(
                        entity.getId(), sourceClockMilliseconds, state),
                weaponTintSlot(minecraft, entity, state));
        lastTypeIconDraw = null;
        lastItemIcon = null;
        lastSundryBoostFrameDrawn = false;
        // AB3C00 draws active cursor virtual+C before AAE060 (weapon strip).
        // The special-entry ring starts at scale two and can intersect buttons.
        // Keep it under the HUD, not as a final overlay over selected icons.
        prepareSourceBlit();
        dev.capsulearena.test.ArenaScopeOverlayClientTest.beforeOverlay(graphics, entity);
        ArenaScopeOverlayRenderer.render(graphics, entity, partialTick);
        dev.capsulearena.test.ArenaScopeOverlayClientTest.afterOverlay(graphics);
        ArenaWeaponCursorRenderer.render(graphics, entity, sourceClockMilliseconds);
        for (ArenaBattleHudRenderPlan.SpriteCommand command : plan.sprites()) {
            // Native CMiniMap assigns its frame +0.2 (normal) / +0.1
            // (expanded), ahead of the map carrier at zero. MC GUI commands
            // flatten those native depths, so preserve the layering explicitly:
            // backing -> terrain -> frame. A final terrain pass erased edges.
            if (minecraft.level != null
                    && (command.element().id().equals("mini-map-panel")
                    || command.element().id().equals("expanded-mini-map-panel"))) {
                blitMiniMapTerrainAnchored(
                        graphics, minecraft.level, viewport, plan.miniMapTerrain());
            }
            blitAnchored(graphics, viewport, command);
            if (command.element().id().equals("sundry-boost-frame")) {
                lastSundryBoostFrameDrawn = true;
            }
            if (command.element().id().startsWith("player-info-unit-type-")) {
                lastTypeIconDraw = new TypeIconDraw(entity.getId(), state.sourceAffinityTypeRaw(), command);
            }
        }
        for (ArenaBattleHudRenderPlan.SourceTextureCommand command
                : plan.weaponIcons()) {
            blitWeaponIconAnchored(graphics, viewport, command);
            if (command.id().startsWith("weapon-5-")) lastItemIcon = command;
        }
        for (ArenaBattleHudRenderPlan.RadarContactCommand command
                : plan.radarContacts()) {
            blitRadarContactAnchored(graphics, viewport, command,
                    minecraft.level == null ? null : minecraft.level.getEntity(command.entityId()));
        }
        if (plan.miniMapTerrain().mode() == ArenaBattleHudRenderPlan.MiniMapMode.NORMAL) {
            pushSourceTransform(graphics.pose(), viewport, ArenaBattleHudLayout.Anchor.TOP_RIGHT);
            try {
                ArenaMiniMapMarkers.drawPilot(graphics, plan.miniMapTerrain(), entity);
            } finally {
                graphics.pose().popPose();
            }
        }
        renderSourceSkills(graphics,viewport,entity);
        ArenaPersonaHudRenderer.renderScreen(graphics, viewport, partialTick);
        renderSourceRespawn(graphics, state);
        if (flash.alpha() > 0) {
            ArenaSourceScreenFlashRenderer.render(graphics, flash.argb());
        }
    }

    /** Actual-GUI-render telemetry for bare-metal client regression. */
    public static int lastRenderedCombatItemFlashAlpha() {
        return lastRenderedCombatItemFlashAlpha;
    }

    public static void reloadTerrainSamples() {
        MINI_MAP_TERRAIN.clearSamples();
        ArenaMiniMapMarkers.clear();
    }

    private static void updateHudAudioCues(Minecraft minecraft, UnitEntity entity, ArenaBattleHudState state) {
        if (minecraft.player == null || minecraft.player.getVehicle() != entity) return;
        if (hudAudioEntityId != entity.getId() || state.sourceRespawning() || !entity.isAlive()) {
            hudAudioEntityId = entity.getId();
            hudAudioUnitId = entity.getUnitId();
            hudAudioSlot = state.sourceRespawning() || !entity.isAlive() ? -1 : state.selectedWeaponSlot();
            hudAudioSpBar1Ready = state.specialPoints() >= dev.capsulearena.combat.SourceSpSystem.SPECIAL_COST_SP;
            hudAudioSpMaxReady = state.specialPoints() >= dev.capsulearena.combat.SourceSpSystem.MAX_SP;
            return;
        }
        int currentSlot = state.selectedWeaponSlot();
        if (hudAudioSlot != currentSlot || !entity.getUnitId().equals(hudAudioUnitId)) {
            hudAudioSlot = currentSlot;
            hudAudioUnitId = entity.getUnitId();
            var definition = entity.getUnitDefinition();
            var weapon = definition == null ? null : definition.getCombatWeapon(currentSlot);
            if (weapon != null && !weapon.getSourceProfile().secondarySoundPath().isBlank()) {
                dev.capsulearena.client.audio.SourceAcquiredSoundInstance.playCue(
                        entity.getId(), "source-hud-weapon-select-2D",
                        weapon.getSourceProfile().secondarySoundPath());
                weaponSelectCueCount++;
            }
        }
        boolean bar1 = state.specialPoints() >= dev.capsulearena.combat.SourceSpSystem.SPECIAL_COST_SP;
        if (bar1 && !hudAudioSpBar1Ready) {
            dev.capsulearena.client.audio.SourceAcquiredSoundInstance.playCue(
                    entity.getId(), "source-hud-sp-ready-2D", "0081");
            spReadyCueCount++;
        }
        hudAudioSpBar1Ready = bar1;
        boolean maxSp = state.specialPoints() >= dev.capsulearena.combat.SourceSpSystem.MAX_SP;
        if (maxSp && !hudAudioSpMaxReady) {
            dev.capsulearena.client.audio.SourceAcquiredSoundInstance.playCue(
                    entity.getId(), "source-hud-sp-max-2D", "0197");
            spMaxCueCount++;
        }
        hudAudioSpMaxReady = maxSp;
    }

    public static void releasePilotMap() {
        hudAudioEntityId = -1;
        hudAudioUnitId = "";
        hudAudioSlot = -1;
        hudAudioSpBar1Ready = false;
        hudAudioSpMaxReady = false;
        MINI_MAP_TERRAIN.close();
        ArenaMiniMapMarkers.clear();
    }

    public static boolean hasPilotMapResources() {
        return MINI_MAP_TERRAIN.hasResources();
    }

    public static boolean pilotMapDisplaysExternalTile() {
        return MINI_MAP_TERRAIN.displaysExternalTile();
    }

    public static int pilotMapExternalTileCount() {
        return MINI_MAP_TERRAIN.externalTileCount();
    }

    public static void closeDynamicResources() {
        releasePilotMap();
        COMBAT_ITEM_FLASH.clear();
        ArenaWeaponCursorRenderer.clear();
        ArenaScopeOverlayRenderer.reset();
        ArenaSourceScreenFlashRenderer.resetTelemetry();
        lastRenderedCombatItemFlashAlpha = 0;
        lastTypeIconDraw = null;
        lastItemIcon = null;
        lastSundryBoostFrameDrawn = false;
        cinematicSuppressedLastFrame = false;
        lastSkillIconDraws = java.util.List.of();
        lastRespawnDraws = java.util.List.of();
    }

    private static void renderSourceRespawn(GuiGraphics graphics, ArenaBattleHudState state) {
        lastRespawnDraws = dev.capsulearena.hud.SourceRespawnHud.draws(state.sourceRespawning(),
                state.sourceRespawnTotalTicks(), state.sourceRespawnRemainingTicks());
        if (lastRespawnDraws.isEmpty()) return;
        graphics.flush();
        dev.capsulearena.test.ArenaDestructionClientTest.beforeHud(graphics);
        var window = Minecraft.getInstance().getWindow();
        var viewport = dev.capsulearena.hud.SourceUiPanel.fit(
                window.getWidth()/window.getGuiScale(), window.getHeight()/window.getGuiScale());
        var oldShader = RenderSystem.getShader(); int oldTexture = RenderSystem.getShaderTexture(0);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE), depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean write = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        graphics.pose().pushPose();
        try {
            RenderSystem.disableCull(); RenderSystem.disableDepthTest(); RenderSystem.depthMask(false);
            prepareSourceBlit(); RenderSystem.setShaderColor(1,1,1,1);
            if (dev.capsulearena.client.ArenaShaders.sourceUiShader() == null)
                throw new IllegalStateException("source respawn UI shader unavailable");
            RenderSystem.setShader(dev.capsulearena.client.ArenaShaders::sourceUiShader);
            graphics.pose().translate(viewport.x(),viewport.y(),0);
            graphics.pose().scale((float)viewport.scale(),(float)viewport.scale(),1);
            var matrix = graphics.pose().last().pose();
            for (var draw : lastRespawnDraws) {
                RenderSystem.setShaderTexture(0,ResourceLocation.parse(draw.texture()));
                var buffer = com.mojang.blaze3d.vertex.Tesselator.getInstance().begin(
                        com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS,
                        com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX_COLOR);
                buffer.addVertex(matrix,draw.x(),draw.y(),0).setUv(draw.u0(),draw.v0()).setColor(draw.argb());
                buffer.addVertex(matrix,draw.x(),draw.y()+draw.height(),0).setUv(draw.u0(),draw.v1()).setColor(draw.argb());
                buffer.addVertex(matrix,draw.x()+draw.width(),draw.y()+draw.height(),0).setUv(draw.u1(),draw.v1()).setColor(draw.argb());
                buffer.addVertex(matrix,draw.x()+draw.width(),draw.y(),0).setUv(draw.u1(),draw.v0()).setColor(draw.argb());
                com.mojang.blaze3d.vertex.BufferUploader.drawWithShader(buffer.buildOrThrow());
            }
            dev.capsulearena.test.ArenaDestructionClientTest.afterHud(graphics);
        } finally {
            graphics.pose().popPose(); RenderSystem.setShader(() -> oldShader); RenderSystem.setShaderTexture(0,oldTexture);
            RenderSystem.depthMask(write);
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
        }
    }
    private static void renderSourceSkills(GuiGraphics graphics,ArenaBattleHudLayout.Viewport viewport,UnitEntity entity) {
        var definition=entity.getUnitDefinition();var draws=new java.util.ArrayList<SkillIconDraw>();
        var progressDraws=new java.util.ArrayList<SkillProgressDraw>();
        if(definition==null){lastSkillIconDraws=java.util.List.of();return;}
        var skills=definition.getSourceSkillRefs();
        dev.capsulearena.test.ArenaBareMetalHudRenderTest.beforeSkillRender(graphics);
        dev.capsulearena.test.ArenaUnitSkillClientTest.beforeSkills(graphics);
        for(int slot=0;slot<4;slot++) {
            int id=dev.capsulearena.hud.SourceSkillHud.skillAt(skills,entity.getSourceEquipmentSkillId(),slot);
            var icon=dev.capsulearena.hud.SourceSkillHud.icon(id);
            // Current source GDT carries two normal skills. Its third HUD
            // object is 70072, created from the key4 weapon, with a different
            // texture/crop selected by literal RangeType. Keep any explicitly
            // provided third reference (other source banks) unchanged.
            var special=definition.getCombatWeapon(3);
            if(slot==2 && skills.size()==2 && special!=null && special.getSourceWeaponId()>0) {
                icon=dev.capsulearena.hud.SourceSkillHud.specialIcon(special.getSourceProfile().rangeTypeRaw());
                id=70072;
            }
            if(icon==null)continue;
            boolean active=slot<3?entity.isSourceUnitSkillSlotActive(slot):
                    icon.active(entity.getHealth(),entity.getMaxHealth(),entity.getSourceSp(),slot);
            int tint=active?0xFFFFFFFF:0x7FFFFFFF;
            var dst=new ArenaBattleHudLayout.Destination(dev.capsulearena.hud.SourceSkillHud.x(slot),dev.capsulearena.hud.SourceSkillHud.Y,48,48);
            pushSourceTransform(graphics.pose(),viewport,ArenaBattleHudLayout.Anchor.TOP_LEFT);
            float[] previousColor=RenderSystem.getShaderColor().clone();
            try {
                prepareSourceBlit();graphics.setColor(1,1,1,((tint>>>24)&255)/255f);
                graphics.blit(ResourceLocation.parse(icon.resource()),dst.x(),dst.y(),48,48,icon.x(),icon.y(),48,48,icon.atlasWidth(),icon.atlasHeight());
                var progress=dev.capsulearena.hud.SourceSkillHud.progress(entity.getSourceSp(),slot,active);
                if(progress.enabled()&&progress.sourceWidth()>0){
                    // Imported0734 uses its actual atlas dimensions, not a
                    // Minecraft primitive or a guessed dark rectangle.
                    var texture=dev.capsulearena.hud.SourceSkillHud.progressAtlas();
                    if(!dev.capsulearena.client.ArenaTextureManager.ensureRegisteredIfAvailable(ResourceLocation.parse(texture.resource())))
                        throw new IllegalStateException("native skill progress texture missing");
                    graphics.flush();graphics.setColor(1,1,1,153/255f);
                    graphics.pose().pushPose();graphics.pose().translate(progress.filledSourcePixels(),0,0);
                    try{graphics.blit(ResourceLocation.parse(dev.capsulearena.hud.SourceSkillHud.progressAtlas().resource()),dst.x(),dst.y(),
                            progress.sourceWidth(),48,progress.sourceX(),0,progress.sourceWidth(),48,texture.width(),texture.height());}
                    finally{graphics.pose().popPose();}
                    var mapped=viewport.map(dst,ArenaBattleHudLayout.Anchor.TOP_LEFT);
                    progressDraws.add(new SkillProgressDraw(slot,id,progress,new ArenaBattleHudLayout.ScaledDestination(
                            mapped.x()+progress.filledSourcePixels()*viewport.scale(),mapped.y(),progress.sourceWidth()*viewport.scale(),48*viewport.scale())));
                }
            }finally{
                graphics.flush();
                graphics.setColor(previousColor[0],previousColor[1],previousColor[2],previousColor[3]);
                graphics.pose().popPose();
            }
            draws.add(new SkillIconDraw(slot,id,tint,viewport.map(dst,ArenaBattleHudLayout.Anchor.TOP_LEFT)));
        }
        lastSkillIconDraws=java.util.List.copyOf(draws);
        lastSkillProgressDraws=java.util.List.copyOf(progressDraws);
        dev.capsulearena.test.ArenaBareMetalHudRenderTest.afterSkillRender(graphics);
        dev.capsulearena.test.ArenaUnitSkillClientTest.afterSkills(graphics);
    }

    /** The piloted unit's HUD theme during one render pass, else {@code null}. */
    private static dev.capsulearena.data.UnitDefinition.HudTheme theme;

    private static void blit(GuiGraphics graphics, ArenaBattleHudLayout.Element element) {
        ArenaBattleHudLayout.Rect source = element.source();
        ArenaBattleHudLayout.Destination destination = element.destination();
        prepareSourceBlit();
        var themed = theme;
        int[] origin = themed == null ? null : themed.origin(element.id(), source.x(), source.y());
        if (origin != null) {
            // Same source size and screen place as the SD element; only the picture is the unit's own.
            graphics.blit(
                    ResourceLocation.fromNamespaceAndPath(
                            ContentIdentity.namespace(),
                            ("textures/"+ContentIdentity.root()+"/hud/") + themed.atlas() + ".png"),
                    destination.x(), destination.y(), destination.width(), destination.height(),
                    origin[0], origin[1], source.width(), source.height(),
                    themed.width(), themed.height());
            return;
        }
        var atlas = ArenaBattleHudLayout.atlasSize(element.atlasRole());
        graphics.blit(
                ResourceLocation.fromNamespaceAndPath(
                        ContentIdentity.namespace(),
                        ("textures/"+ContentIdentity.root()+"/hud/") + element.atlasId() + ".png"),
                destination.x(), destination.y(), destination.width(), destination.height(),
                source.x(), source.y(), source.width(), source.height(),
                atlas.width(), atlas.height());
    }

    private static void blit(
            GuiGraphics graphics, ArenaBattleHudRenderPlan.SpriteCommand command) {
        boolean translated = command.offsetX() != 0.0f || command.offsetY() != 0.0f;
        if (translated) {
            graphics.pose().pushPose();
            graphics.pose().translate(command.offsetX(), command.offsetY(), 0.0f);
        }
        boolean colored = command.alpha() != 255 || command.colorArgb() != 0xFFFFFFFF;
        if (colored) {
            setSourceColor(graphics, command.colorArgb(), command.alpha());
        }
        try {
            blit(graphics, command.element());
        } finally {
            if (colored) {
                graphics.setColor(1.0f, 1.0f, 1.0f, 1.0f);
            }
            if (translated) {
                graphics.pose().popPose();
            }
        }
    }

    private static void blitAnchored(
            GuiGraphics graphics, ArenaBattleHudLayout.Viewport viewport,
            ArenaBattleHudRenderPlan.SpriteCommand command) {
        pushSourceTransform(graphics.pose(), viewport,
                ArenaBattleHudLayout.anchorFor(command.element()));
        try {
            blit(graphics, command);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static void blitMiniMapTerrainAnchored(
            GuiGraphics graphics, net.minecraft.client.multiplayer.ClientLevel level,
            ArenaBattleHudLayout.Viewport viewport,
            ArenaBattleHudRenderPlan.MiniMapTerrainCommand command) {
        ArenaBattleHudLayout.Anchor anchor = command.mode()
                == ArenaBattleHudRenderPlan.MiniMapMode.NORMAL
                ? ArenaBattleHudLayout.Anchor.TOP_RIGHT
                : ArenaBattleHudLayout.Anchor.CENTER;
        pushSourceTransform(graphics.pose(), viewport, anchor);
        try {
            MINI_MAP_TERRAIN.render(graphics, level, command);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static void blitWeaponIconAnchored(
            GuiGraphics graphics, ArenaBattleHudLayout.Viewport viewport,
            ArenaBattleHudRenderPlan.SourceTextureCommand command) {
        pushSourceTransform(graphics.pose(), viewport,
                ArenaBattleHudLayout.Anchor.WEAPON_STRIP);
        try {
            blitWeaponIcon(graphics, command);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static void blitWeaponIcon(
            GuiGraphics graphics,
            ArenaBattleHudRenderPlan.SourceTextureCommand command) {
        boolean colored = command.colorArgb() != 0xFFFFFFFF;
        if (colored) setSourceColor(graphics, command.colorArgb(), 255);
        try {
            prepareSourceBlit();
            graphics.blit(
                    ResourceLocation.fromNamespaceAndPath(
                            ContentIdentity.namespace(),
                            ("textures/"+ContentIdentity.root()+"/") + command.textureId() + ".png"),
                    command.destinationX(), command.destinationY(),
                    command.destinationWidth(), command.destinationHeight(),
                    command.sourceX(), command.sourceY(),
                    command.sourceWidth(), command.sourceHeight(),
                    command.textureWidth(), command.textureHeight());
        } finally {
            if (colored) graphics.setColor(1.0f, 1.0f, 1.0f, 1.0f);
        }
    }

    private static void setSourceColor(
            GuiGraphics graphics, int argb, int additionalAlpha) {
        float alpha = ((argb >>> 24) & 0xFF) / 255.0f
                * (additionalAlpha / 255.0f);
        float red = ((argb >>> 16) & 0xFF) / 255.0f;
        float green = ((argb >>> 8) & 0xFF) / 255.0f;
        float blue = (argb & 0xFF) / 255.0f;
        graphics.setColor(red, green, blue, alpha);
    }

    private static void blitRadarContact(
            GuiGraphics graphics,
            ArenaBattleHudRenderPlan.RadarContactCommand command) {
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(command.pivotX(), command.pivotY(), 0.0f);
        pose.mulPose(Axis.ZP.rotationDegrees(command.rotationDegrees()));
        pose.translate(-command.pivotX(), -command.pivotY(), 0.0f);
        try {
            blit(graphics, command.element());
        } finally {
            pose.popPose();
        }
    }

    private static void blitRadarContactAnchored(
            GuiGraphics graphics, ArenaBattleHudLayout.Viewport viewport,
            ArenaBattleHudRenderPlan.RadarContactCommand command, net.minecraft.world.entity.Entity entity) {
        pushSourceTransform(graphics.pose(), viewport,
                ArenaBattleHudLayout.Anchor.TOP_RIGHT);
        try {
            if (!ArenaMiniMapMarkers.drawContactPortrait(graphics, entity, command)) {
                blitRadarContact(graphics, command);
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    private static void pushSourceTransform(
            PoseStack pose, ArenaBattleHudLayout.Viewport viewport,
            ArenaBattleHudLayout.Anchor anchor) {
        pose.pushPose();
        pose.translate(viewport.anchorOffsetX(anchor),
                viewport.anchorOffsetY(anchor), 0.0f);
        pose.scale(viewport.scale(), viewport.scale(), 1.0f);
    }
}
