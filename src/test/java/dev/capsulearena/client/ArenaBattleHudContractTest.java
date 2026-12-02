package dev.capsulearena.client;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.hud.ArenaBattleHudLayout;
import dev.capsulearena.hud.ArenaBattleHudPolicy;
import dev.capsulearena.hud.ArenaBattleHudAnimationState;
import dev.capsulearena.hud.ArenaBattleHudState;
import dev.capsulearena.hud.ArenaRadarProjection;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class ArenaBattleHudContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void sourceAlphaHasAnExplicitCompositingPassAndRestoresCallerState() throws IOException {
        String renderer = read(
                "src/main/java/dev/capsulearena/client/hud/ArenaBattleHudRenderer.java");
        assertTrue(renderer.contains("RenderSystem.enableBlend()"));
        assertTrue(renderer.contains("RenderSystem.defaultBlendFunc()"));
        assertTrue(renderer.contains("GL14.GL_BLEND_SRC_ALPHA"));
        assertTrue(renderer.contains("GL14.GL_BLEND_DST_ALPHA"));
        assertTrue(renderer.contains("if (previousBlend) RenderSystem.enableBlend()"));
        assertTrue(renderer.contains("previousColor[2], previousColor[3]"));
        // Actual compositing is separately checked from before/after GPU PNGs.
        assertTrue(read("scripts/audit_arena_battle_hud_client_render.py")
                .contains("inspect_weapon_alpha(raw)"));
    }

    @Test
    void pilotingSuppressesEveryMinecraftCombatHudLayer() {
        List<String> required = List.of(
                "crosshair", "hotbar", "jump_meter", "experience_bar",
                "player_health", "armor_level", "food_level", "vehicle_health",
                "air_level", "selected_item_name", "overlay_message", "experience_level", "effects",
                "boss_overlay", "scoreboard_sidebar");
        assertEquals(required.size(), ArenaBattleHudPolicy.SUPPRESSED_VANILLA_LAYER_PATHS.size());
        for (String path : required) {
            assertTrue(ArenaBattleHudPolicy.suppressVanillaLayer(
                    true, "minecraft", path), path);
        }
        assertFalse(ArenaBattleHudPolicy.suppressVanillaLayer(false, "minecraft", "hotbar"));
        assertFalse(ArenaBattleHudPolicy.suppressVanillaLayer(true, "minecraft", "chat"));
        assertFalse(ArenaBattleHudPolicy.suppressVanillaLayer(true, "another_mod", "hotbar"));
    }

    @Test
    void sourceCoordinateViewportNeverStretchesOrMirrors() {
        ArenaBattleHudLayout.Viewport widescreen = ArenaBattleHudLayout.fit(1920, 1080);
        assertEquals(1.40625f, widescreen.scale(), 0.00001f);
        assertEquals(240.0f, widescreen.offsetX(), 0.00001f);
        assertEquals(0.0f, widescreen.offsetY(), 0.00001f);

        ArenaBattleHudLayout.Viewport source = ArenaBattleHudLayout.fit(1024, 768);
        assertEquals(1.0f, source.scale());
        assertEquals(0.0f, source.offsetX());
        assertEquals(0.0f, source.offsetY());
    }

    @Test
    void sourceHudFamiliesDynamicallyAnchorToEveryLiveGuiExtent() {
        int[][] dimensions = {
                {1024, 768}, {1920, 1080}, {2560, 1080},
                {3440, 1440}, {1280, 1024}, {854, 480}
        };
        for (int[] size : dimensions) {
            ArenaBattleHudLayout.Viewport viewport =
                    ArenaBattleHudLayout.fit(size[0], size[1]);
            assertTrue(viewport.scale() > 0.0f);
            assertTrue(viewport.offsetX() >= 0.0f);
            assertTrue(viewport.offsetY() >= 0.0f);
            assertTrue(viewport.offsetX() + viewport.safeWidth() <= size[0] + 0.001f);
            assertTrue(viewport.offsetY() + viewport.safeHeight() <= size[1] + 0.001f);

            var player = viewport.map(ArenaBattleHudLayout.PLAYER_INFO_PANEL);
            var radar = viewport.map(ArenaBattleHudLayout.RADAR);
            var map = viewport.map(ArenaBattleHudLayout.MINI_MAP_OVERLAY);
            var boost = viewport.map(ArenaBattleHudLayout.SUNDRY_BOOST_FRAME);
            assertEquals(size[0], radar.right(), 0.001f,
                    "radar physical-right anchor " + size[0] + "x" + size[1]);
            assertEquals(6 * viewport.scale(), player.x(), 0.001f,
                    "player physical-left anchor " + size[0] + "x" + size[1]);
            assertTrue(map.right() <= size[0] + 0.001f);
            assertEquals(viewport.anchorOffsetY(
                            ArenaBattleHudLayout.Anchor.BOOST_GAUGE)
                            + (608 + 12) * viewport.scale(),
                    boost.bottom(), 0.001f);
            for (int slot = 0; slot < 4; slot++) {
                var weapon = viewport.map(
                        ArenaBattleHudLayout.weaponSlot(slot, 0));
                assertTrue(weapon.x() >= 0.0f);
                assertTrue(weapon.right() <= size[0] + 0.001f);
                assertEquals(viewport.anchorOffsetY(
                                ArenaBattleHudLayout.Anchor.WEAPON_STRIP)
                                + (slot == 0 ? 752 : 765) * viewport.scale(),
                        weapon.bottom(), 0.001f);
            }
            float weaponStripCenter = (viewport.map(
                    ArenaBattleHudLayout.weaponSlot(0, true)).x()
                    + viewport.map(ArenaBattleHudLayout.weaponSlot(3, 0)).right()) * 0.5f;
            assertEquals(size[0] * 0.5f,
                    weaponStripCenter, 0.001f,
                    "weapon family itself must be centered on the live viewport "
                            + size[0] + "x" + size[1]);
            assertEquals(size[0] * 0.5f, boost.x() + boost.width() * 0.5f, 0.001f);
            var firstSlot = viewport.map(ArenaBattleHudLayout.weaponSlot(0, true));
            assertEquals(15 * viewport.scale(), firstSlot.y() - boost.bottom(), 0.001f);
            assertEquals(16 * viewport.scale(),
                    size[1] - viewport.map(ArenaBattleHudLayout.weaponSlot(3, 0)).bottom(),
                    0.001f);
        }
    }

    @Test
    void flashTargetsTheLiveGuiInsteadOfTheReferenceCanvas() throws IOException {
        String source = Files.readString(ROOT.resolve(
                "src/main/java/dev/capsulearena/client/hud/ArenaSourceScreenFlashRenderer.java"));
        assertTrue(source.contains("lastGuiWidth = graphics.guiWidth()"));
        assertTrue(source.contains("lastGuiHeight = graphics.guiHeight()"));
        assertTrue(source.contains(
                "graphics.fill(0, 0, lastGuiWidth, lastGuiHeight, argb)"));
        assertFalse(source.contains("ArenaBattleHudLayout.SOURCE_WIDTH"));
        assertFalse(source.contains("ArenaBattleHudLayout.SOURCE_HEIGHT"));
    }

    @Test
    void battleHudUsesOnlySourceConsumedRenderElements() {
        assertEquals(ArenaBattleHudLayout.ATLAS_PLAYER_INFO, ArenaBattleHudLayout.STATUS_PANEL.atlasRole());
        assertEquals(ArenaBattleHudLayout.ATLAS_RADAR, ArenaBattleHudLayout.RADAR.atlasRole());
        assertEquals(ArenaBattleHudLayout.ATLAS_PLAYER_INFO, ArenaBattleHudLayout.SHIELD.atlasRole());
        assertEquals(ArenaBattleHudLayout.ATLAS_SUNDRY_INFO, ArenaBattleHudLayout.SUNDRY_BOOST_FRAME.atlasRole());
        // The imported table maps each role to the original atlas these crops were taken from.
        var imported = dev.capsulearena.content.EngineResourcesFixture.imported();
        assertEquals("9291", imported.textureId(ArenaBattleHudLayout.ATLAS_PLAYER_INFO));
        assertEquals("9294", imported.textureId(ArenaBattleHudLayout.ATLAS_RADAR));
        assertEquals("9294", imported.textureId(ArenaBattleHudLayout.ATLAS_MINI_MAP));
        assertEquals("9311", imported.textureId(ArenaBattleHudLayout.ATLAS_MINI_MAP_OVERLAY));
        assertEquals("9297", imported.textureId(ArenaBattleHudLayout.ATLAS_EXPANDED_MINI_MAP));
        assertEquals("9558", imported.textureId(ArenaBattleHudLayout.ATLAS_SUNDRY_INFO));
        assertEquals("9292", imported.textureId(ArenaBattleHudLayout.ATLAS_WEAPON_SLOT));
        assertEquals("1536", imported.textureId(dev.capsulearena.hud.ArenaTargetReticlePlan.ATLAS_ROLE));
        assertEquals(794, dev.capsulearena.hud.ArenaTargetReticlePlan.ACQUIRED_LEFT.x());
        assertEquals(965, dev.capsulearena.hud.ArenaTargetReticlePlan.ACQUIRED_RIGHT.x());
        assertEquals(807, dev.capsulearena.hud.ArenaTargetReticlePlan.TRACKED_LEFT.x());
        assertEquals(ArenaBattleHudLayout.Evidence.SOURCE_CONFIRMED,
                ArenaBattleHudLayout.STATUS_PANEL.evidence());
        assertEquals(ArenaBattleHudLayout.Evidence.SOURCE_CONFIRMED,
                ArenaBattleHudLayout.RADAR.evidence());
        assertArrayEquals(new ArenaBattleHudLayout.Evidence[]{
                        ArenaBattleHudLayout.Evidence.SOURCE_CONFIRMED},
                ArenaBattleHudLayout.Evidence.values());
        assertTrue(ArenaBattleHudLayout.sourceConfirmedStaticElements().stream()
                .allMatch(element -> element.evidence()
                        == ArenaBattleHudLayout.Evidence.SOURCE_CONFIRMED));
        assertEquals(0x7FFFFFFF,
                ArenaBattleHudLayout.weaponTintArgb(true, false));
        assertEquals(0xFFFF0000,
                ArenaBattleHudLayout.weaponTintArgb(false, false));
        assertEquals(0xFFFF2020,
                ArenaBattleHudLayout.weaponTintArgb(false, true));
        assertEquals(new ArenaBattleHudLayout.Rect(9, 10, 323, 218),
                ArenaBattleHudLayout.RADAR.source());
        assertEquals(new ArenaBattleHudLayout.Destination(701, 0, 323, 218),
                ArenaBattleHudLayout.RADAR.destination());
        assertEquals(new ArenaBattleHudLayout.Rect(9, 245, 323, 294),
                ArenaBattleHudLayout.MINI_MAP_PANEL.source());
        assertEquals(new ArenaBattleHudLayout.Destination(701, 5, 323, 294),
                ArenaBattleHudLayout.MINI_MAP_PANEL.destination());
        assertEquals(new ArenaBattleHudLayout.Rect(0, 0, 256, 256),
                ArenaBattleHudLayout.MINI_MAP_OVERLAY.source());
        assertEquals(new ArenaBattleHudLayout.Destination(744, 36, 256, 256),
                ArenaBattleHudLayout.MINI_MAP_OVERLAY.destination());
        assertEquals(new ArenaBattleHudLayout.Rect(19, 10, 441, 306),
                ArenaBattleHudLayout.EXPANDED_MINI_MAP_PANEL.source());
        assertEquals(new ArenaBattleHudLayout.Destination(297, 271, 441, 306),
                ArenaBattleHudLayout.EXPANDED_MINI_MAP_PANEL.destination());
        assertEquals(new ArenaBattleHudLayout.Destination(384, 276, 256, 256),
                ArenaBattleHudLayout.EXPANDED_MINI_MAP_OVERLAY.destination());
        assertEquals(new ArenaBattleHudLayout.Rect(10, 9, 323, 137),
                ArenaBattleHudLayout.PLAYER_INFO_PANEL.source());
        assertEquals(new ArenaBattleHudLayout.Destination(6, 2, 323, 137),
                ArenaBattleHudLayout.PLAYER_INFO_PANEL.destination());
        assertEquals(193,
                ArenaBattleHudLayout.playerInfoHealthFill(193).source().width());
        assertEquals(171,
                ArenaBattleHudLayout.playerInfoShieldFill(171).source().width());
        assertEquals(75,
                ArenaBattleHudLayout.playerInfoSpecialFill(75).source().width());
        assertEquals(new ArenaBattleHudLayout.Rect(19, 276, 371, 12),
                ArenaBattleHudLayout.SUNDRY_BOOST_FRAME.source());
        assertEquals(new ArenaBattleHudLayout.Destination(297, 608, 371, 12),
                ArenaBattleHudLayout.SUNDRY_BOOST_FRAME.destination());
        assertEquals(new ArenaBattleHudLayout.Rect(75, 299, 314, 12),
                ArenaBattleHudLayout.sundryBoostFill(
                        ArenaBattleHudLayout.SundryBoostFill.DEFAULT, 314).source());
        assertEquals(new ArenaBattleHudLayout.Rect(75, 321, 157, 12),
                ArenaBattleHudLayout.sundryBoostFill(
                        ArenaBattleHudLayout.SundryBoostFill.DRAIN_PENALTY, 157).source());
        assertEquals(new ArenaBattleHudLayout.Rect(75, 343, 314, 12),
                ArenaBattleHudLayout.sundryBoostFill(
                        ArenaBattleHudLayout.SundryBoostFill.DRAIN_DISCOUNT, 314).source());
        assertEquals(new ArenaBattleHudLayout.Destination(353, 608, 314, 12),
                ArenaBattleHudLayout.sundryBoostFill(
                        ArenaBattleHudLayout.SundryBoostFill.DRAIN_DISCOUNT, 314)
                        .destination());
        assertEquals(new ArenaBattleHudLayout.Rect(67, 292, 15, 15),
                ArenaBattleHudLayout.playerInfoUnitType(2).source());
        assertEquals(new ArenaBattleHudLayout.Rect(37, 292, 15, 15),
                ArenaBattleHudLayout.playerInfoUnitType(3).source());
        assertEquals(new ArenaBattleHudLayout.Rect(97, 292, 15, 15),
                ArenaBattleHudLayout.playerInfoUnitType(4).source());
        assertEquals(new ArenaBattleHudLayout.Rect(127, 292, 15, 15),
                ArenaBattleHudLayout.playerInfoUnitType(0).source());
        assertEquals(new ArenaBattleHudLayout.Destination(33, 13, 15, 15),
                ArenaBattleHudLayout.playerInfoUnitType(4).destination());
        for (int raw : new int[]{-1, 1, 5, 6, 99}) {
            assertEquals(new ArenaBattleHudLayout.Rect(127, 292, 15, 15),
                    ArenaBattleHudLayout.playerInfoUnitType(raw).source());
        }
        for (int slot = 0; slot < 4; slot++) {
            assertEquals(ArenaBattleHudLayout.ATLAS_WEAPON_SLOT, ArenaBattleHudLayout.weaponSlot(slot, true).atlasRole());
            assertEquals(ArenaBattleHudLayout.ATLAS_WEAPON_SLOT, ArenaBattleHudLayout.weaponSlot(slot, false).atlasRole());
            assertEquals(ArenaBattleHudLayout.Evidence.SOURCE_CONFIRMED,
                    ArenaBattleHudLayout.weaponSlot(slot, true).evidence());
            assertEquals(10 + slot * 180,
                    ArenaBattleHudLayout.weaponSlot(slot, true).source().x());
            assertEquals(160 + slot * 132,
                    ArenaBattleHudLayout.weaponSlot(slot, true).destination().x());
            assertEquals(670,
                    ArenaBattleHudLayout.weaponSlot(slot, true).destination().y());
            assertEquals(new ArenaBattleHudLayout.Rect(310, 292, 153, 59),
                    ArenaBattleHudLayout.weaponFill(slot, slot, 153).source());
            assertEquals(new ArenaBattleHudLayout.Rect(10 + slot * 180, 95, 173, 82),
                    ArenaBattleHudLayout.weaponSlot(slot, slot, true).source());
            assertEquals(new ArenaBattleHudLayout.Rect(147, 292, 76, 59),
                    ArenaBattleHudLayout.weaponFill(slot, slot, 76, true).source());
            assertEquals(new ArenaBattleHudLayout.Destination(
                            170 + slot * 132, 686, 153, 59),
                    ArenaBattleHudLayout.weaponFill(slot, slot, 153).destination());
            assertEquals(10, ArenaBattleHudLayout.weaponFill(slot, 127).source().x());
            assertEquals(292, ArenaBattleHudLayout.weaponFill(slot, 127).source().y());
            assertEquals(165 + slot * 132,
                    ArenaBattleHudLayout.weaponFill(slot, 127).destination().x());
            assertEquals(724,
                    ArenaBattleHudLayout.weaponFill(slot, 127).destination().y());
        }
    }

    @Test
    void selectedFrameReservesItsSourceWidthAndWholeStripRemainsCentered() {
        for (int selected = 0; selected < 4; selected++) {
            var viewport = ArenaBattleHudLayout.fit(1600, 720, selected);
            for (int slot = 0; slot < 4; slot++) {
                var frame = ArenaBattleHudLayout.weaponSlot(slot, selected);
                assertEquals(160 + slot * 132 + (slot > selected ? 40 : 0),
                        frame.destination().x());
                assertEquals(slot == selected ? 173 : 137, frame.source().width());
                assertEquals(slot == selected ? 670 : 708, frame.destination().y());
            }
            assertEquals(800, (viewport.map(ArenaBattleHudLayout.weaponSlot(0, selected)).x()
                    + viewport.map(ArenaBattleHudLayout.weaponSlot(3, selected)).right()) / 2,
                    0.001f);
        }
    }

    @Test
    void packagedBattleAtlasesAreReadableAndNativeMagentaIsTransparent()
            throws IOException {
        for (String atlas : List.of(
                "7106", "7240", "7363", "7364", "7365", "7366",
                "1535", "1505", "1534", "1536", "9292", "9511", "9517",
                "9291", "9510", "9516", "8018",
                "9294", "9513", "9519", "9558", "7408",
                "9293", "9297", "9311", "9515", "9521", "9370")) {
            Path path = ROOT.resolve(
                    ("content/original/assets/"+ContentIdentity.namespace()+"/textures/"+ContentIdentity.root()+"/hud/")
                            + atlas + ".png");
            assertTrue(Files.isRegularFile(path), "missing source HUD atlas " + atlas);
            BufferedImage image = ImageIO.read(path.toFile());
            assertNotNull(image, atlas);
            assertEquals(List.of("9311", "9370").contains(atlas) ? 256
                    : atlas.equals("8018") ? 512 : 1024, image.getWidth());
            assertEquals(List.of("7240", "7365", "9291", "9292", "9510", "9516",
                             "8018", "9558", "7408", "9297", "9515")
                    .contains(atlas) ? 512
                    : List.of("9311", "9370").contains(atlas) ? 256 : 1024,
                    image.getHeight());
            boolean sawTransparentNativeKey = false;
            boolean sawTransparency = false;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int argb = image.getRGB(x, y);
                    sawTransparency |= ((argb >>> 24) & 0xFF) < 255;
                    if ((argb & 0x00FFFFFF) == 0x00FF00FF) {
                        assertEquals(0, (argb >>> 24) & 0xFF,
                                atlas + " retained opaque native chroma key");
                        sawTransparentNativeKey = true;
                    }
                }
            }
            if (!atlas.equals("9370")) {
                assertTrue(sawTransparency,
                        atlas + " has no native alpha or transparent HUD background");
            }
            if (List.of("7106", "1535", "1505", "1536").contains(atlas)) {
                assertTrue(sawTransparentNativeKey,
                        atlas + " has no converted native key pixels");
            }
        }
    }

    @Test
    void clientNoLongerDrawsMinecraftGaugeOrMinecraftFont() throws IOException {
        String setup = read("src/main/java/dev/capsulearena/client/ClientSetup.java");
        String renderer = read(
                "src/main/java/dev/capsulearena/client/hud/ArenaBattleHudRenderer.java");
        String miniMap = read(
                "src/main/java/dev/capsulearena/client/hud/ArenaMiniMapTerrainTexture.java");
        String reticle = read(
                "src/main/java/dev/capsulearena/client/hud/ArenaTargetReticleRenderer.java");
        String mod = read("src/main/java/dev/capsulearena/CapsuleArena.java");
        String manifest = read(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/battle-hud-assets.json"));
        String runtimeAudit = read((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"battle-hud-runtime.json"));

        assertTrue(setup.contains("RenderGuiLayerEvent.Pre"));
        assertTrue(setup.contains("ArenaBattleHudRenderer.render"));
        assertTrue(mod.contains("ClientSetup::onRenderGuiLayer"));
        assertTrue(renderer.contains("(\"textures/\"+ContentIdentity.root()+\"/hud/\")"));
        assertFalse(setup.contains("Minimal readable Minecraft adapter"));
        assertFalse(setup.contains("drawGauge"));
        assertFalse(setup.contains("drawString"));
        assertFalse(renderer.contains("drawString"));
        assertFalse(renderer.contains("graphics.fill"));
        assertTrue(renderer.contains("MINI_MAP_TERRAIN.render"));
        assertTrue(miniMap.contains("DynamicTexture"));
        assertTrue(miniMap.contains("getMapColor"));
        assertFalse(renderer.contains("9370"));
        assertFalse(miniMap.contains("9370"));
        assertFalse(reticle.contains("import net.minecraft.client.renderer.LightTexture;"));
        // Restore the caller's actual slots, not a fixed "off" state that would
        // break a preceding renderer which still owns its lightmap binding.
        assertTrue(reticle.contains("RenderSystem.setShaderTexture(2, previousLightTexture)"));
        assertTrue(reticle.contains("ArenaShaders.targetReticleShader()"));
        assertTrue(reticle.contains("DefaultVertexFormat.POSITION_TEX_COLOR"));
        assertFalse(reticle.contains("GameRenderer::getParticleShader"));
        assertTrue(reticle.contains("alphaRef.set(previousAlphaRef)"));
        String reticleVertex = read(("content/original/assets/"+ContentIdentity.namespace()+"/shaders/core/"+ContentIdentity.root()+"_target_reticle.vsh"));
        assertTrue(reticleVertex.contains("vertexColor = Color;"));
        assertFalse(reticleVertex.contains("Sampler2"));
        assertFalse(reticleVertex.contains("fog_distance"));
        assertTrue(read(("content/original/assets/"+ContentIdentity.namespace()+"/shaders/core/"+ContentIdentity.root()+"_particle_alpha_test.fsh"))
                .contains("color.a <= AlphaRef"));
        assertTrue(reticle.contains("sourceUnitPivotOffsetBlocks"));
        assertTrue(reticle.contains("hasAllocatedTargetBracket(owner)"));
        assertTrue(manifest.contains("\"address\": \"0x00AB5DD0\""));
        assertTrue(manifest.contains("\"address\": \"0x00AB9CC0\""));
        assertTrue(manifest.contains("\"address\": \"0x0052FD70\""));
        assertTrue(manifest.contains("\"address\": \"0x00539A70\""));
        assertTrue(manifest.contains("source-screen-layout-closed"));
        assertTrue(runtimeAudit.contains(
                "source-anchor-carriers-closed-no-independent-panel-draw"));
        assertTrue(runtimeAudit.contains("\"claimStatus\": \"source-runtime-consumed\""));
        assertTrue(runtimeAudit.contains("\"uirDependency\": false"));
    }

    @Test
    void actualClientScenarioBracketsTheProductionHudWithFramebufferReads()
            throws IOException {
        String setup = read("src/main/java/dev/capsulearena/client/ClientSetup.java");
        String scenario = read(
                "src/main/java/dev/capsulearena/test/ArenaBareMetalHudRenderTest.java");
        String regression = read("scripts/run_client_regression.ps1");
        String audit = read("scripts/audit_arena_battle_hud_client_render.py");

        assertTrue(setup.indexOf("beforeHudRender")
                < setup.indexOf("ArenaBattleHudRenderer.render"));
        assertTrue(setup.indexOf("afterHudRender")
                > setup.indexOf("ArenaBattleHudRenderer.render"));
        assertTrue(scenario.contains("Screenshot.takeScreenshot"));
        assertTrue(scenario.contains("graphics.flush()"));
        assertTrue(scenario.contains("player-info"));
        assertTrue(scenario.contains("radar-minimap"));
        assertTrue(scenario.contains("sundry-boost"));
        assertTrue(scenario.contains("weapon-strip"));
        assertTrue(regression.contains("runtime_render_battle_hud"));
        assertTrue(audit.contains("stdoutSha256"));
        assertTrue(audit.contains("original-client-pixel-differential-open"));
    }

    @Test
    void playerInfoUsesTheAuthenticatedSourceSmoothingConstants() {
        assertEquals(94,
                ArenaBattleHudAnimationState.sourceWeightedStep(0, 100));
        assertEquals(97,
                ArenaBattleHudAnimationState.sourceWeightedStep(50, 100));
        assertEquals(0.05000000074505806,
                ArenaBattleHudAnimationState.CURRENT_WEIGHT, 0.0);
        assertEquals(0.949999988079071,
                ArenaBattleHudAnimationState.PREVIOUS_WEIGHT, 0.0);
        assertEquals(3, ArenaBattleHudAnimationState.SOURCE_UPDATES_PER_MINECRAFT_TICK);
        assertEquals(250, ArenaBattleHudAnimationState.DAMAGE_SHAKE_MILLISECONDS);
        assertEquals(-10.0f, ArenaBattleHudAnimationState.DAMAGE_SHAKE_MIN_OFFSET);
        assertEquals(10.0f, ArenaBattleHudAnimationState.DAMAGE_SHAKE_MAX_OFFSET);
    }

    @Test
    void radarProjectionPreservesSourceScaleAndMinecraftDirection() {
        var ahead = ArenaRadarProjection.project(new ArenaBattleHudState.RadarContact(
                10, 0.0, 5.0, 0.0f, 0.0f,
                ArenaRadarProjection.ContactType.LOCKED_DEFAULT));
        assertEquals(917.0f, ahead.centerX(), 0.0001f);
        assertEquals(130.0f - 5.0f * (40.0f / 60.0f),
                ahead.centerY(), 0.0001f);
        assertTrue(ahead.inside());

        var right = ArenaRadarProjection.project(new ArenaBattleHudState.RadarContact(
                11, -5.0, 0.0, 0.0f, 0.0f,
                ArenaRadarProjection.ContactType.ENEMY));
        assertTrue(right.centerX() > ArenaRadarProjection.CENTER_X);
        assertEquals(ArenaRadarProjection.CENTER_Y, right.centerY(), 0.0001f);

        var westFacingAhead = ArenaRadarProjection.project(
                new ArenaBattleHudState.RadarContact(
                        12, -5.0, 0.0, 90.0f, 90.0f,
                        ArenaRadarProjection.ContactType.ALLY));
        assertEquals(ArenaRadarProjection.CENTER_X,
                westFacingAhead.centerX(), 0.0001f);
        assertTrue(westFacingAhead.centerY() < ArenaRadarProjection.CENTER_Y);
        assertEquals(111.0f, ArenaRadarProjection.RANGE_BLOCKS, 0.0001f);

        var outsideAhead = ArenaRadarProjection.project(
                new ArenaBattleHudState.RadarContact(
                        13, 0.0, 160.0, 0.0f, 90.0f,
                        ArenaRadarProjection.ContactType.ENEMY));
        assertFalse(outsideAhead.inside());
        assertEquals(ArenaRadarProjection.ContactType.OUTSIDE_ENEMY,
                outsideAhead.type());
        assertEquals(ArenaRadarProjection.CENTER_X,
                outsideAhead.centerX(), 0.0001f);
        assertEquals(ArenaRadarProjection.CENTER_Y
                        - ArenaRadarProjection.RADIUS_PIXELS,
                outsideAhead.centerY(), 0.0001f);
        assertEquals(0.0f, outsideAhead.rotationDegrees(), 0.0001f);

        var outsideRight = ArenaRadarProjection.project(
                new ArenaBattleHudState.RadarContact(
                        14, -160.0, 0.0, 0.0f, 0.0f,
                        ArenaRadarProjection.ContactType.ALLY));
        assertFalse(outsideRight.inside());
        assertEquals(ArenaRadarProjection.ContactType.OUTSIDE_ALLY,
                outsideRight.type());
        assertEquals(ArenaRadarProjection.CENTER_X
                        + ArenaRadarProjection.RADIUS_PIXELS,
                outsideRight.centerX(), 0.0001f);
        assertEquals(90.0f, outsideRight.rotationDegrees(), 0.0001f);
        assertEquals(new ArenaBattleHudLayout.Rect(364, 58, 18, 16),
                ArenaBattleHudLayout.radarContact(
                        ArenaRadarProjection.ContactType.OUTSIDE_ALLY,
                        0, 0).source());
        assertEquals(new ArenaBattleHudLayout.Rect(364, 79, 18, 16),
                ArenaBattleHudLayout.radarContact(
                        ArenaRadarProjection.ContactType.OUTSIDE_ENEMY,
                        0, 0).source());
        assertEquals(new ArenaBattleHudLayout.Rect(908, 264, 14, 15),
                ArenaBattleHudLayout.radarContact(
                        ArenaRadarProjection.ContactType.ENEMY_ALTERNATE,
                        0, 0).source());
        assertEquals(new ArenaBattleHudLayout.Rect(849, 410, 14, 15),
                ArenaBattleHudLayout.radarContact(
                        ArenaRadarProjection.ContactType.LOCKED_ALTERNATE,
                        0, 0).source());
    }

    @Test
    void pilotingSuppressesThirdPartyHealthOverlaysAtHighestPriorityAndLeavesNormalLayers() throws IOException {
        String app = read("src/main/java/dev/capsulearena/CapsuleArena.java");
        assertTrue(app.contains("addListener(EventPriority.HIGHEST, ClientSetup::onRenderGuiLayer)"));
        assertTrue(ArenaBattleHudPolicy.suppressLayer(true, "retrodamageindicators", "health_bar"));
        assertTrue(ArenaBattleHudPolicy.suppressLayer(true, "minecraft", "boss_overlay"));
        assertFalse(ArenaBattleHudPolicy.suppressLayer(false, "retrodamageindicators", "health_bar"));
        assertFalse(ArenaBattleHudPolicy.suppressLayer(false, "minecraft", "boss_overlay"));
        assertFalse(ArenaBattleHudPolicy.suppressLayer(true, "minecraft", "chat"));
        assertFalse(ArenaBattleHudPolicy.suppressLayer(true, "journeymap", "minimap"));
    }

    @Test
    void creativeTabUsesDefaultNeoForgeOrderingWithoutFirstPageMixin() throws IOException {
        assertFalse(Files.exists(ROOT.resolve(
                "src/main/java/dev/capsulearena/mixin/CreativeInventoryTabOrderMixin.java")));
        String mixins = read("src/main/resources/capsulearena.mixins.json");
        assertFalse(mixins.contains("CreativeInventoryTabOrderMixin"));
    }

    @Test
    void spReadyCuePlays0081OnlyAtFullSpecialGauge() throws IOException {
        String renderer = read("src/main/java/dev/capsulearena/client/hud/ArenaBattleHudRenderer.java");
        assertTrue(renderer.contains("SPECIAL_REQUIRED_SP"));
        assertTrue(renderer.contains("\"source-hud-sp-ready-2D\", \"0081\""));
        assertFalse(renderer.contains("\"0197\""));
        assertFalse(renderer.contains("source-hud-sp-max-2D"));
    }

    private static String read(String relative) throws IOException {
        return Files.readString(ROOT.resolve(relative), StandardCharsets.UTF_8);
    }
}
