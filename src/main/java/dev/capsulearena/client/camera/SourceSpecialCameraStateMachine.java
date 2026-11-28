package dev.capsulearena.client.camera;

/**
 * Source-order state carrier for original client's six scripted cinematic camera APIs.
 * Values remain in the original units; Minecraft conversion belongs at the view edge.
 */
public final class SourceSpecialCameraStateMachine {
    private static final double DEGREES_TO_RADIANS = 0.01745329238474369;
    private static final double NORMAL_Z_MULTIPLIER = 1.08695650100708;
    private static final float NORMAL_ROTATION_RATE = 0.1f;
    private static final float SCRIPT_ROTATION_FOV = 1.0471975803375244f;

    private final NormalProfile normal;
    private Vector position = Vector.ZERO;
    private Vector destination = Vector.ZERO;
    private Vector target = Vector.ZERO;
    private float rotationRadians;
    private float rotationRate = NORMAL_ROTATION_RATE;
    private float rotationAux;
    private float fovRadians = (float) (45.0 * DEGREES_TO_RADIANS);
    private float targetRate;
    private boolean smoothCamera;
    private boolean targetActive;
    private int normalResetSequence;

    public SourceSpecialCameraStateMachine(NormalProfile normal) {
        if (normal == null || !normal.valid()) {
            throw new IllegalArgumentException("invalid source special camera normal profile");
        }
        this.normal = normal;
        setCameraNormal(45.0f);
    }

    /** original client 0x004936D0: direct current-offset write. */
    public void setCameraPos(Vector value) { position = require(value); }

    /** original client 0x00493700: direct destination-offset write. */
    public void setDestOffsetPos(Vector value) { destination = require(value); }

    /** original client 0x00493650: direct write for rate >= 1, otherwise target+latch. */
    public void setCameraPosEx(Vector value, float rate) {
        value = require(value);
        requireFinite(rate);
        if (rate >= 1.0f) {
            position = value;
            targetActive = false;
            targetRate = 0.0f;
        } else {
            target = value;
            targetActive = true;
            targetRate = rate;
        }
    }

    /** original client 0x00493730: degree conversion plus scripted smooth-rotate mode. */
    public void setCameraRotate(float degrees, float rate) {
        requireFinite(degrees); requireFinite(rate);
        rotationRadians = (float) (degrees * DEGREES_TO_RADIANS);
        rotationRate = rate;
        rotationAux = 0.0f;
        fovRadians = SCRIPT_ROTATION_FOV;
        smoothCamera = true;
    }

    /** original client 0x00493780, supplied with 0x0068EDF0's signed target yaw. */
    public void setAssailantLookAtRotate(float signedTargetYawRadians) {
        requireFinite(signedTargetYawRadians);
        var value = SourceSpecialCameraLookAtKernel.targetOffset(
                signedTargetYawRadians);
        target = new Vector((float) value.x(), (float) value.y(), (float) value.z());
        targetRate = SourceSpecialCameraLookAtKernel.SOURCE_SMOOTHING_COEFFICIENT;
        targetActive = true;
    }

    /** original client 0x00495790 -> 0x00495490 reset; target memory is intentionally retained. */
    public void setCameraNormal(float fovDegrees) {
        requireFinite(fovDegrees);
        position = new Vector(0.0f,
                normal.positionY() * normal.scale(),
                (float) (normal.positionZ() * NORMAL_Z_MULTIPLIER) * normal.scale());
        destination = new Vector(0.0f,
                normal.destinationY() * normal.scale(), 0.0f);
        rotationRadians = 0.0f;
        rotationRate = NORMAL_ROTATION_RATE;
        rotationAux = 0.0f;
        fovRadians = (float) (fovDegrees * DEGREES_TO_RADIANS);
        targetRate = 0.0f;
        smoothCamera = false;
        targetActive = false;
        normalResetSequence++;
    }

    /** original client 0x00494442 latch consumer; one invocation is one source update. */
    public void advanceSourceUpdate() {
        if (!targetActive) return;
        float dx = target.x() - position.x();
        float dy = target.y() - position.y();
        float dz = target.z() - position.z();
        if (dx == 0.0f && dy == 0.0f && dz == 0.0f) {
            targetActive = false;
            return;
        }
        if (smoothCamera) {
            dx *= targetRate; dy *= targetRate; dz *= targetRate;
        }
        position = new Vector(position.x() + dx,
                position.y() + dy, position.z() + dz);
    }

    public Snapshot snapshot() {
        return new Snapshot(position, destination, target, rotationRadians,
                rotationRate, rotationAux, fovRadians, targetRate,
                smoothCamera, targetActive, normalResetSequence);
    }

    private static Vector require(Vector value) {
        if (value == null || !value.valid()) {
            throw new IllegalArgumentException("invalid source special camera vector");
        }
        return value;
    }
    private static void requireFinite(float value) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("invalid source special camera scalar");
        }
    }

    public record NormalProfile(float positionY, float positionZ,
                                float destinationY, float scale) {
        private boolean valid() {
            return Float.isFinite(positionY) && Float.isFinite(positionZ)
                    && Float.isFinite(destinationY) && Float.isFinite(scale)
                    && scale > 0.0f;
        }
    }
    public record Vector(float x, float y, float z) {
        public static final Vector ZERO = new Vector(0.0f, 0.0f, 0.0f);
        private boolean valid() {
            return Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z);
        }
    }
    public record Snapshot(Vector position, Vector destination, Vector target,
                           float rotationRadians, float rotationRate,
                           float rotationAux, float fovRadians, float targetRate,
                           boolean smoothCamera, boolean targetActive,
                           int normalResetSequence) {}
}
