package dev.capsulearena.test;

import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.entity.UnitEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Turns the actual camera toward a point with injected mouse motion, scaled through the source
 * mouse profile the way a player's mouse is. The caller owns the deterministic mouse session
 * (ArenaMouseInputController.beginDeterministicTest / endDeterministicTest). */
final class ArenaCameraAimFixture {
    private static final float ALIGNED_DEGREES = 0.5f;
    private static final int ALIGNED_TICKS = 3;
    /** Fraction of the remaining error injected per tick, so the camera settles without overshoot. */
    private static final double STEP_FRACTION = 0.75;

    private int alignedTicks;
    private float yawError;
    private float pitchError;

    void reset() {
        alignedTicks = 0;
        yawError = pitchError = 0;
    }

    /** One tick of motion toward the point; true once the camera has stayed on it for three ticks. */
    boolean step(UnitEntity owner, Vec3 point, SourceMouseProfile mouse) {
        Minecraft minecraft = Minecraft.getInstance();
        var camera = minecraft.gameRenderer.getMainCamera();
        Vec3 delta = point.subtract(camera.getPosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()));
        yawError = Mth.wrapDegrees(yaw - camera.getYRot());
        pitchError = pitch - camera.getXRot();
        double denominator = owner.getSourceCameraInputScale() * (mouse.mouseSettingRaw208() * 30 + 150);
        int dx = (int) Math.round(Math.toRadians(yawError) * denominator * STEP_FRACTION);
        int dy = (int) Math.round(Math.toRadians(pitchError) * denominator * STEP_FRACTION);
        ((SourceMouseTestAccess) (Object) minecraft.mouseHandler).capsulearena$injectMouseMotion(
                dx, mouse.invertMouseY() ? -dy : dy, 1.0 / 60);
        boolean aligned = Math.abs(yawError) < ALIGNED_DEGREES && Math.abs(pitchError) < ALIGNED_DEGREES;
        alignedTicks = aligned ? alignedTicks + 1 : 0;
        return alignedTicks >= ALIGNED_TICKS;
    }

    float yawError() { return yawError; }
    float pitchError() { return pitchError; }
}
