package dev.capsulearena.client.camera;

/** Observation-fixture geometry only, never a native gameplay-camera policy. */
public final class DiagnosticCameraFit {
    private DiagnosticCameraFit() {}
    public static double sphereDistance(double radius,double verticalFovRadians,double nearMargin) {
        if(!Double.isFinite(radius)||radius<=0||!Double.isFinite(verticalFovRadians)
                ||verticalFovRadians<=0||verticalFovRadians>=Math.PI||!Double.isFinite(nearMargin)||nearMargin<0)
            throw new IllegalArgumentException("finite radius, RADIAN FOV in (0,pi), and nonnegative near margin required");
        return radius/Math.sin(verticalFovRadians*.5)+nearMargin;
    }
}
