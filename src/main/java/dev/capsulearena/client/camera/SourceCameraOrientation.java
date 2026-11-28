package dev.capsulearena.client.camera;

/** Preserve the source direction through Minecraft's quaternion camera representation. */
public final class SourceCameraOrientation {
    private SourceCameraOrientation() {}
    public record Quaternion(float x,float y,float z,float w) {}
    public static Quaternion fromForward(double x,double y,double z) {
        double yaw=Math.atan2(-x,z),pitch=-Math.atan2(y,Math.hypot(x,z));
        double halfYaw=(Math.PI-yaw)*0.5,halfPitch=-pitch*0.5;
        // Float cos-from-sin loses relative precision near halfYaw=PI/2.
        // Form both half-angle terms independently in double, then store once.
        double sy=Math.sin(halfYaw),cy=Math.cos(halfYaw);
        double sx=Math.sin(halfPitch),cx=Math.cos(halfPitch);
        return new Quaternion((float)(cy*sx),(float)(sy*cx),(float)(-sy*sx),(float)(cy*cx));
    }
}
