package dev.capsulearena.client.animation;

/**
 * Represents a single bone's transform as a decomposed SQT triple
 * (Scale, Quaternion rotation, Translation).
 * <p>
 * Supports composing to a 4x4 DX row-major matrix and interpolation
 * between two transforms. Mutable for use as a working buffer during
 * animation sampling.
 * <p>
 * Quaternion order: XYZW (scalar last), matching the original .ani format
 * and D3DXQUATERNION convention.
 */
public final class BoneTransform {

    // Scale
    public float sx, sy, sz;
    // Rotation quaternion (XYZW)
    public float qx, qy, qz, qw;
    // Translation
    public float tx, ty, tz;

    // =========================================================================
    // Constructors
    // =========================================================================

    /** Create an identity transform (scale=1, quat=identity, pos=0). */
    public BoneTransform() {
        setIdentity();
    }

    /**
     * Create from separate arrays.
     *
     * @param scale 3 floats (sx, sy, sz)
     * @param quat  4 floats (qx, qy, qz, qw)
     * @param pos   3 floats (tx, ty, tz)
     */
    public BoneTransform(float[] scale, float[] quat, float[] pos) {
        setFromSQT(scale, quat, pos);
    }

    /**
     * Create from explicit component values.
     */
    public BoneTransform(float sx, float sy, float sz,
                         float qx, float qy, float qz, float qw,
                         float tx, float ty, float tz) {
        this.sx = sx; this.sy = sy; this.sz = sz;
        this.qx = qx; this.qy = qy; this.qz = qz; this.qw = qw;
        this.tx = tx; this.ty = ty; this.tz = tz;
    }

    // =========================================================================
    // Operations
    // =========================================================================

    /**
     * Compose to 4x4 DX row-major matrix, writing into a new array.
     *
     * @return new 16-float row-major matrix
     */
    public float[] toMatrix() {
        float[] out = new float[16];
        toMatrix(out);
        return out;
    }

    /**
     * Compose to 4x4 DX row-major matrix, writing into existing array.
     *
     * @param out output 16-float array
     */
    public void toMatrix(float[] out) {
        float lqx = qx, lqy = qy, lqz = qz, lqw = qw;

        // Preserve source coefficients, just like the native matrix builder.
        // Renormalizing here used to make fractional frames differ from the
        // integer-frame AnimationSampler composition path.

        // Quaternion to rotation matrix (DX row-vector convention)
        float r00 = 1 - 2 * (lqy * lqy + lqz * lqz);
        float r01 = 2 * (lqx * lqy + lqw * lqz);
        float r02 = 2 * (lqx * lqz - lqw * lqy);
        float r10 = 2 * (lqx * lqy - lqw * lqz);
        float r11 = 1 - 2 * (lqx * lqx + lqz * lqz);
        float r12 = 2 * (lqy * lqz + lqw * lqx);
        float r20 = 2 * (lqx * lqz + lqw * lqy);
        float r21 = 2 * (lqy * lqz - lqw * lqx);
        float r22 = 1 - 2 * (lqx * lqx + lqy * lqy);

        out[0]  = sx * r00;  out[1]  = sx * r01;  out[2]  = sx * r02;  out[3]  = 0;
        out[4]  = sy * r10;  out[5]  = sy * r11;  out[6]  = sy * r12;  out[7]  = 0;
        out[8]  = sz * r20;  out[9]  = sz * r21;  out[10] = sz * r22;  out[11] = 0;
        out[12] = tx;        out[13] = ty;        out[14] = tz;        out[15] = 1;
    }

    /**
     * Interpolate between this transform and another.
     * <ul>
     *   <li>Scale: LERP</li>
     *   <li>Position: LERP</li>
     *   <li>Rotation: NLERP (sufficient for sub-frame interpolation)</li>
     * </ul>
     *
     * @param other target transform
     * @param t     interpolation factor [0, 1]
     * @param out   result written here
     */
    public void interpolate(BoneTransform other, float t, BoneTransform out) {
        // LERP scale
        out.sx = sx + (other.sx - sx) * t;
        out.sy = sy + (other.sy - sy) * t;
        out.sz = sz + (other.sz - sz) * t;

        // LERP translation
        out.tx = tx + (other.tx - tx) * t;
        out.ty = ty + (other.ty - ty) * t;
        out.tz = tz + (other.tz - tz) * t;

        // NLERP rotation (handles double-cover)
        float dot = qx * other.qx + qy * other.qy + qz * other.qz + qw * other.qw;
        float bx = other.qx, by = other.qy, bz = other.qz, bw = other.qw;
        if (dot < 0.0f) {
            bx = -bx; by = -by; bz = -bz; bw = -bw;
        }

        float rx = qx + (bx - qx) * t;
        float ry = qy + (by - qy) * t;
        float rz = qz + (bz - qz) * t;
        float rw = qw + (bw - qw) * t;

        float len = (float) Math.sqrt(rx * rx + ry * ry + rz * rz + rw * rw);
        if (len > 1e-6f) {
            float invLen = 1.0f / len;
            rx *= invLen; ry *= invLen; rz *= invLen; rw *= invLen;
        }

        out.qx = rx; out.qy = ry; out.qz = rz; out.qw = rw;
    }

    /**
     * Interpolate between this transform and another using SLERP for rotation.
     * Use for animation blending (crossfade) where angular distances may be large.
     *
     * @param other target transform
     * @param t     interpolation factor [0, 1]
     * @param out   result written here
     */
    public void slerpInterpolate(BoneTransform other, float t, BoneTransform out) {
        // LERP scale
        out.sx = sx + (other.sx - sx) * t;
        out.sy = sy + (other.sy - sy) * t;
        out.sz = sz + (other.sz - sz) * t;

        // LERP translation
        out.tx = tx + (other.tx - tx) * t;
        out.ty = ty + (other.ty - ty) * t;
        out.tz = tz + (other.tz - tz) * t;

        // SLERP rotation
        float[] qa = {qx, qy, qz, qw};
        float[] qb = {other.qx, other.qy, other.qz, other.qw};
        float[] qr = new float[4];
        AnimationSampler.slerp(qa, qb, t, qr);
        out.qx = qr[0]; out.qy = qr[1]; out.qz = qr[2]; out.qw = qr[3];
    }

    /**
     * Set from separate arrays.
     */
    public void setFromSQT(float[] scale, float[] quat, float[] pos) {
        sx = scale[0]; sy = scale[1]; sz = scale[2];
        qx = quat[0]; qy = quat[1]; qz = quat[2]; qw = quat[3];
        tx = pos[0]; ty = pos[1]; tz = pos[2];
    }

    /**
     * Set all components to identity (scale=1, quat=identity, pos=0).
     */
    public void setIdentity() {
        sx = 1; sy = 1; sz = 1;
        qx = 0; qy = 0; qz = 0; qw = 1;
        tx = 0; ty = 0; tz = 0;
    }

    /**
     * Copy values from another BoneTransform.
     */
    public void copyFrom(BoneTransform other) {
        sx = other.sx; sy = other.sy; sz = other.sz;
        qx = other.qx; qy = other.qy; qz = other.qz; qw = other.qw;
        tx = other.tx; ty = other.ty; tz = other.tz;
    }
}
