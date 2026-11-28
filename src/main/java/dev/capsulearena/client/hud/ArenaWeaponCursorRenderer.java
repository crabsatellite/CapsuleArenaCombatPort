package dev.capsulearena.client.hud;

import dev.capsulearena.content.ContentIdentity;

import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.MechVfx;
import dev.capsulearena.client.camera.ArenaCameraController;
import dev.capsulearena.client.camera.ArenaSniperKeyInput;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.hud.SourceWeaponCursorController;
import dev.capsulearena.hud.SourceWeaponCursorRegistry;
import dev.capsulearena.hud.SourceWeaponCursorState;
import dev.capsulearena.hud.ArenaBattleHudLayout;

/** Native cursor sprites, under the battle HUD's alpha/state-restoring pass. */
public final class ArenaWeaponCursorRenderer {
    private static final SourceWeaponCursorController CONTROLLER = new SourceWeaponCursorController();
    private static SourceWeaponCursorState.Snapshot lastDraw;
    private static int lastWeaponId;
    private static boolean lastAcquired;
    private static long querySourceStep = Long.MIN_VALUE;
    private static long queryFrame = Long.MIN_VALUE, previewQueries;
    private static UnitEntity queryCarrier;
    private static String queryForm;
    private static int querySlot = Integer.MIN_VALUE;
    private static MechVfx.WeaponNodeSample queryMuzzle;
    private static int queryWeapon = Integer.MIN_VALUE;
    private static AimPreviewProbe lastPreview;

    private ArenaWeaponCursorRenderer() {}

    public static void render(GuiGraphics graphics, UnitEntity entity, double sourceMilliseconds) {
        Minecraft mc = Minecraft.getInstance();
        int slot = entity.getWeaponSlot();
        int weapon = entity.getSyncedWeaponHudSourceWeaponId(slot);
        var profile = SourceWeaponCursorRegistry.find(weapon);
        var camera = mc.gameRenderer.getMainCamera();
        boolean acquired = queryAcquired(entity, camera, sourceMilliseconds);
        dev.capsulearena.test.ArenaBareMetalLockOnTest.observeHudPreview(entity);
        var snapshot = CONTROLLER.advance(entity.getId(), entity.getUnitId(),
                slot, weapon, profile, sourceMilliseconds, acquired, ArenaSniperKeyInput.cameraScoped(entity),
                entity.getSourceFunnelRequestSequence(), entity.wasSourceFunnelRequestAccepted());
        lastDraw = snapshot;
        lastWeaponId = weapon;
        if (snapshot == null) return;
        boolean visible = entity.isSourceWeaponCursorVisible();
        dev.capsulearena.test.ArenaBareMetalCursorFeedbackCapture.before(graphics, entity, snapshot, visible);
        if (visible) draw(graphics, mc, snapshot);
        dev.capsulearena.test.ArenaBareMetalCursorFeedbackCapture.after(graphics);
    }

    /** Shared camera -> muzzle preview: world reticle and HUD cannot disagree or query twice. */
    public static boolean queryAcquired(UnitEntity entity, net.minecraft.client.Camera camera,
                                        double sourceMilliseconds) {
        int slot = entity.getWeaponSlot();
        int weapon = entity.getSyncedWeaponHudSourceWeaponId(slot);
        long step = (long) Math.floor(sourceMilliseconds * .06 + 1e-7);
        long frame = ArenaCameraController.appliedFrames();
        var sample = MechVfx.getWeaponSample(entity, slot);
        if (querySourceStep != step || queryFrame != frame || queryCarrier != entity
                || !entity.getUnitId().equals(queryForm) || querySlot != slot
                || queryWeapon != weapon || queryMuzzle != sample) {
            Vec3 drawnMuzzle = sample == null ? null : sample.worldPosition();
            lastAcquired = camera.isInitialized()
                    && entity.previewSourceWeaponCursorTarget(camera.getPosition(),
                            new Vec3(camera.getLookVector()),
                            Minecraft.getInstance().gameRenderer.getDepthFar(), drawnMuzzle);
            querySourceStep = step; queryFrame = frame; queryCarrier = entity;
            queryForm = entity.getUnitId(); querySlot = slot; queryWeapon = weapon; queryMuzzle = sample;
            lastPreview = new AimPreviewProbe(++previewQueries, frame, sourceMilliseconds,
                    entity.getId(), entity.getUnitId(), slot, weapon, drawnMuzzle, camera.getPosition(),
                    new Vec3(camera.getLookVector()), lastAcquired);
        }
        return lastAcquired;
    }

    private static void draw(GuiGraphics graphics, Minecraft mc, SourceWeaponCursorState.Snapshot snapshot) {
        float width = (float) (mc.getWindow().getWidth() / mc.getWindow().getGuiScale());
        float height = (float) (mc.getWindow().getHeight() / mc.getWindow().getGuiScale());
        float viewportScale = Math.min(width / 1024.0f, height / 768.0f);
        for (var sprite : snapshot.sprites()) {
            if (sprite.alpha() == 0 || sprite.scale() <= 0) continue;
            graphics.pose().pushPose();
            try {
                // BF7560: anchor -> rotation/uniform scale -> negative literal pivot.
                // Anchor is screen-relative, sprite scale stays isotropic at every aspect/GUI scale.
                graphics.pose().translate(width * .5f, height * sprite.centerY() / 768.0f, 0);
                graphics.pose().mulPose(Axis.ZP.rotation(sprite.radians()));
                float scale = viewportScale * sprite.scale();
                graphics.pose().scale(scale, scale, 1);
                graphics.pose().translate(-sprite.pivotX(), -sprite.pivotY(), 0);
                graphics.setColor(((sprite.rgb() >> 16) & 255) / 255.0f,
                        ((sprite.rgb() >> 8) & 255) / 255.0f,
                        (sprite.rgb() & 255) / 255.0f, sprite.alpha() / 255.0f);
                var atlas = ArenaBattleHudLayout.atlasSize(sprite.atlasRole());
                graphics.blit(ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),
                                ("textures/"+ContentIdentity.root()+"/hud/") + ArenaBattleHudLayout.atlasId(sprite.atlasRole()) + ".png"),
                        0, 0, sprite.width(), sprite.height(), sprite.u(), sprite.v(),
                        sprite.width(), sprite.height(), atlas.width(), atlas.height());
            } finally {
                graphics.setColor(1, 1, 1, 1);
                graphics.pose().popPose();
            }
        }
    }

    public static SourceWeaponCursorState.Snapshot lastDraw() { return lastDraw; }
    public static int lastWeaponId() { return lastWeaponId; }
    public static boolean lastAcquired() { return lastAcquired; }
    public record AimPreviewProbe(long sequence, long frame, double sourceMilliseconds,
            int entityId, String formId, int slot, int weapon, Vec3 renderedMuzzle,
            Vec3 cameraPosition, Vec3 cameraDirection, boolean acquired) {}
    public static AimPreviewProbe lastPreview() { return lastPreview; }
    public static long previewQueries() { return previewQueries; }
    public static void clear() {
        CONTROLLER.clear(); lastDraw = null; lastWeaponId = -1; lastAcquired = false;
        querySourceStep = queryFrame = Long.MIN_VALUE; queryCarrier = null; queryForm = null;
        querySlot = queryWeapon = Integer.MIN_VALUE; queryMuzzle = null; lastPreview = null;
        previewQueries = 0;
    }
}
