package dev.capsulearena.client.camera;

/** Numerical core of original client 0x00494442 SetAssailantLookAtRotate smoothing. */
public final class SourceSpecialCameraLookAtKernel {
    public static final float SOURCE_SMOOTHING_COEFFICIENT = 0.0020000000949949026f;
    private SourceSpecialCameraLookAtKernel() {}

    public static Step advance(Vector current, Vector target,
                               boolean smoothCamera, float coefficient) {
        if (current == null || target == null || !Float.isFinite(coefficient)) {
            throw new IllegalArgumentException("invalid source cinematic camera state");
        }
        Vector delta = target.subtract(current);
        if (delta.x == 0.0 && delta.y == 0.0 && delta.z == 0.0) {
            return new Step(current, false);
        }
        Vector applied = smoothCamera ? delta.scale(coefficient) : delta;
        return new Step(current.add(applied), true);
    }

    public static Step advanceAssailantLookAt(
            Vector current, Vector sourceTarget, boolean smoothCamera) {
        return advance(current, sourceTarget, smoothCamera,
                SOURCE_SMOOTHING_COEFFICIENT);
    }

    /** Source SetAssailantLookAtRotate rotates literal (0,100,-400) about Y. */
    public static Vector targetOffset(float signedTargetYawRadians) {
        double sin=Math.sin(signedTargetYawRadians);
        double cos=Math.cos(signedTargetYawRadians);
        return new Vector(-400.0*sin,100.0,-400.0*cos);
    }

    public record Step(Vector value, boolean active) {}
    public record Vector(double x,double y,double z) {
        public Vector subtract(Vector other){return new Vector(x-other.x,y-other.y,z-other.z);}
        public Vector add(Vector other){return new Vector(x+other.x,y+other.y,z+other.z);}
        public Vector scale(double value){return new Vector(x*value,y*value,z*value);}
    }
}
