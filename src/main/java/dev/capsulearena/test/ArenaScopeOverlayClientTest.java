package dev.capsulearena.test;

import com.mojang.blaze3d.platform.NativeImage;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaSniperKeyInput;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalTestControlPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.neoforge.network.PacketDistributor;

/** Samples the same live framebuffer on both sides of the camera-overlay pass. */
public final class ArenaScopeOverlayClientTest {
    public static final String SCENARIO = "runtime_input_scope_overlay";
    private static final int[][] VIEWPORTS = {{854, 480, 1}, {960, 720, 2}};
    private static int stage, age, viewport, generation;
    private static int oldWidth, oldHeight, oldScale;
    private static boolean resized, armed;
    private static NativeImage before;
    private static Sample sample;

    private record Sample(int width, int height, double guiScale, int changed,
                          int centerChanges, int eligibleCorners, int darkenedCorners) {}

    private ArenaScopeOverlayClientTest() {}

    public static void resetForBatch() {
        cleanup();
        stage = age = viewport = generation = 0;
    }

    public static void cleanup() {
        if (before != null) {
            before.close();
            before = null;
        }
        armed = false;
        sample = null;
        if (resized) {
            resized = false;
            resize(oldWidth, oldHeight, oldScale);
        }
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.getOverlay() != null) return null;
        if (++age > 120) return fail("timed out, stage " + stage);
        var owner = mc.player.getVehicle() instanceof UnitEntity unit
                && unit.getTestFixtureGeneration() == generation ? unit : null;
        int slot = Integer.getInteger("capsulearena.tests.scopeOverlaySlot", 2);
        switch (stage) {
            case 0 -> {
                String id = System.getProperty("capsulearena.tests.scopeOverlayUnit");
                if (id == null) return fail("no scope overlay unit fixture declared");
                oldWidth = mc.getWindow().getWidth();
                oldHeight = mc.getWindow().getHeight();
                oldScale = mc.options.guiScale().get();
                var request = new BareMetalTestControlPayload(id);
                generation = request.generation();
                PacketDistributor.sendToServer(request);
                arrangeViewport();
                advance(1);
            }
            case 1 -> {
                if (owner == null || !owner.hasAppliedUnitDefinition() || !owner.onGround() || age < 10) return null;
                ArenaKeyboardFixture.tapSlot(slot);
                advance(2);
            }
            case 2 -> {
                if (owner == null || age < 5 || owner.getWeaponSlot() != slot
                        || owner.getSyncedAttackFsmState() != AttackState.IDLE) return null;
                armed = true;
                advance(3);
            }
            case 3 -> {
                if (sample == null) return null;
                if (!checkSample("before") || sample.changed() != 0) return fail("unscoped HUD contains the overlay");
                ArenaEvidenceCapture.still("scope-overlay-before-" + viewport);
                ArenaKeyboardFixture.tapScope();
                advance(4);
            }
            case 4 -> {
                if (owner == null) return fail("scope fixture lost its pilot");
                if (age <= 24) ArenaEvidenceCapture.frame("scope-overlay-transition-" + viewport);
                if (age < 24 || owner.getSyncedAttackFsmState() != AttackState.SNIPING
                        || !ArenaSniperKeyInput.cameraScoped(owner)) return null;
                armed = true;
                advance(5);
            }
            case 5 -> {
                if (sample == null) return null;
                boolean expectsOverlay = Boolean.getBoolean("capsulearena.tests.expectScopeOverlay");
                if (!checkSample("scoped") || sample.centerChanges() != 0
                        || (expectsOverlay ? sample.eligibleCorners() < 64
                                || sample.darkenedCorners() < sample.eligibleCorners() * .8
                                : sample.changed() != 0)) {
                    return fail("scope perimeter or aperture mismatch: " + sample);
                }
                ArenaEvidenceCapture.still("scope-overlay-steady-" + viewport);
                ArenaKeyboardFixture.tapScope();
                armed = true;
                advance(6);
            }
            case 6 -> {
                if (age <= 6) ArenaEvidenceCapture.frame("scope-overlay-transition-" + viewport);
                if (sample == null || owner == null || owner.getSyncedAttackFsmState() != AttackState.IDLE) return null;
                if (!checkSample("exited") || sample.changed() != 0) return fail("scope frame survived exit");
                ArenaEvidenceCapture.still("scope-overlay-exited-" + viewport);
                if (++viewport == VIEWPORTS.length) {
                    cleanup();
                    return 0;
                }
                arrangeViewport();
                advance(2);
            }
            default -> throw new IllegalStateException("unknown camera overlay fixture stage");
        }
        return null;
    }

    private static void arrangeViewport() {
        var size = VIEWPORTS[viewport];
        resized = true;
        resize(size[0], size[1], size[2]);
    }

    private static void resize(int width, int height, int guiScale) {
        var mc = Minecraft.getInstance();
        mc.options.guiScale().set(guiScale);
        mc.getWindow().setWindowed(width, height);
        mc.resizeDisplay();
    }

    private static void advance(int next) {
        stage = next;
        age = 0;
        sample = null;
    }

    private static boolean checkSample(String phase) {
        CapsuleArena.LOGGER.info("[Arena scope overlay framebuffer] view={} phase={} sample={}", viewport, phase, sample);
        var size = VIEWPORTS[viewport];
        return sample.width() == size[0] && sample.height() == size[1] && sample.guiScale() == size[2];
    }

    public static void beforeOverlay(GuiGraphics graphics, UnitEntity entity) {
        if (!armed || entity.getTestFixtureGeneration() != generation) return;
        graphics.flush();
        before = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }

    public static void afterOverlay(GuiGraphics graphics) {
        if (before == null) return;
        graphics.flush();
        var mc = Minecraft.getInstance();
        try (NativeImage start = before; NativeImage end = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int w = start.getWidth(), h = start.getHeight();
            int changed = 0, centerChanges = 0, eligibleCorners = 0, darkenedCorners = 0;
            for (int y = 2; y < h; y += 4) {
                for (int x = 2; x < w; x += 4) {
                    int prior = start.getPixelRGBA(x, y), drawn = end.getPixelRGBA(x, y);
                    boolean differs = ((prior ^ drawn) & 0x00ffffff) != 0;
                    if (differs) changed++;
                    if (Math.abs(x - w / 2) < w / 20 && Math.abs(y - h / 2) < h / 20 && differs)
                        centerChanges++;
                    if ((x < w / 10 || x >= w * 9 / 10) && (y < h / 10 || y >= h * 9 / 10)) {
                        int light = brightness(prior);
                        if (light >= 96) {
                            eligibleCorners++;
                            if (brightness(drawn) * 5 < light * 4) darkenedCorners++;
                        }
                    }
                }
            }
            sample = new Sample(w, h, mc.getWindow().getGuiScale(), changed,
                    centerChanges, eligibleCorners, darkenedCorners);
        } finally {
            before = null;
            armed = false;
        }
    }

    private static int brightness(int rgba) {
        return (rgba & 255) + ((rgba >>> 8) & 255) + ((rgba >>> 16) & 255);
    }

    private static int fail(String reason) {
        CapsuleArena.LOGGER.error("[Arena scope overlay framebuffer] {}", reason);
        cleanup();
        return 1;
    }
}
