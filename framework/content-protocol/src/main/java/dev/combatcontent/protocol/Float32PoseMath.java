package dev.combatcontent.protocol;

/** Explicit binary32 pose profile. Raw XYZW coefficients are never normalized.
 * Spherical dot accumulation is x,z,y,w; the near branch uses one float ULP.
 * Composition returns column-major T*R*S. Callers own shape/domain validation. */
public final class Float32PoseMath {
    private Float32PoseMath(){}
    public static void linear(float[] a, float[] b, float t, float[] result) {
        for (int i = 0; i < a.length; i++) {
            result[i] = a[i] + (b[i] - a[i]) * t;
        }
    }

    public static void sphericalRaw(float[] a, float[] b, float t, float[] result) {
        float dot = a[0] * b[0] + a[2] * b[2] + a[1] * b[1] + a[3] * b[3];
        float bx = b[0], by = b[1], bz = b[2], bw = b[3];
        if (dot < 0.0f) {
            bx = -bx; by = -by; bz = -bz; bw = -bw;
            dot = -dot;
        }
        if (1.0f - dot <= Math.ulp(1.0f)) {
            result[0] = a[0] + (bx - a[0]) * t;
            result[1] = a[1] + (by - a[1]) * t;
            result[2] = a[2] + (bz - a[2]) * t;
            result[3] = a[3] + (bw - a[3]) * t;
            return;
        }
        float sinTheta = (float) Math.sqrt(1.0f - dot * dot);
        float theta = (float) Math.atan2(sinTheta, dot);
        float inverseSin = 1.0f / sinTheta;
        float w0 = (float) Math.sin((1.0f - t) * theta) * inverseSin;
        float w1 = (float) Math.sin(t * theta) * inverseSin;
        result[0] = w0 * a[0] + w1 * bx;
        result[1] = w0 * a[1] + w1 * by;
        result[2] = w0 * a[2] + w1 * bz;
        result[3] = w0 * a[3] + w1 * bw;
    }

    public static void composeRaw(float[] scale, float[] quat, float[] pos, float[] out) {
        float qx = quat[0], qy = quat[1], qz = quat[2], qw = quat[3];
        float sx = scale[0], sy = scale[1], sz = scale[2];
        float r00 = 1 - 2 * (qy * qy + qz * qz);
        float r01 = 2 * (qx * qy + qw * qz);
        float r02 = 2 * (qx * qz - qw * qy);
        float r10 = 2 * (qx * qy - qw * qz);
        float r11 = 1 - 2 * (qx * qx + qz * qz);
        float r12 = 2 * (qy * qz + qw * qx);
        float r20 = 2 * (qx * qz + qw * qy);
        float r21 = 2 * (qy * qz - qw * qx);
        float r22 = 1 - 2 * (qx * qx + qy * qy);
        out[0]  = sx * r00;  out[1]  = sx * r01;  out[2]  = sx * r02;  out[3]  = 0;
        out[4]  = sy * r10;  out[5]  = sy * r11;  out[6]  = sy * r12;  out[7]  = 0;
        out[8]  = sz * r20;  out[9]  = sz * r21;  out[10] = sz * r22;  out[11] = 0;
        out[12] = pos[0];    out[13] = pos[1];    out[14] = pos[2];    out[15] = 1;
    }
}
