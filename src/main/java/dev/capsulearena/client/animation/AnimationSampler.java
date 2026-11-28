package dev.capsulearena.client.animation;

/**
 * Pure utility class with static methods for keyframe sampling, interpolation,
 * matrix composition, and quaternion operations.
 * <p>
 * All matrices use the DirectX row-major, row-vector convention ({@code v' = v * M}).
 * Translation is in row 3 (indices [12..14]). Quaternions are XYZW (scalar last).
 */
public final class AnimationSampler {

    private AnimationSampler() {} // utility class, no instances

    // =========================================================================
    // Interpolation
    // =========================================================================

    /**
     * Linear interpolation between two float arrays.
     * {@code result[i] = a[i] + (b[i] - a[i]) * t}
     *
     * @param a      start values
     * @param b      end values
     * @param t      interpolation factor [0, 1]
     * @param result output array (must be same length as a and b)
     */
    public static void lerp(float[] a, float[] b, float t, float[] result) {
        dev.combatcontent.protocol.Float32PoseMath.linear(a,b,t,result);
    }

    /**
     * Normalized linear interpolation for quaternions (NLERP).
     * Handles quaternion double-cover: if dot(a,b) < 0, negates b.
     * <p>
     * NLERP is faster than SLERP and sufficient for sub-frame interpolation
     * where adjacent frames are very close in rotation space.
     *
     * @param a      start quaternion (x, y, z, w)
     * @param b      end quaternion (x, y, z, w)
     * @param t      interpolation factor [0, 1]
     * @param result output quaternion (x, y, z, w)
     */
    public static void nlerp(float[] a, float[] b, float t, float[] result) {
        float dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];

        float bx = b[0], by = b[1], bz = b[2], bw = b[3];
        if (dot < 0.0f) {
            bx = -bx; by = -by; bz = -bz; bw = -bw;
        }

        float rx = a[0] + (bx - a[0]) * t;
        float ry = a[1] + (by - a[1]) * t;
        float rz = a[2] + (bz - a[2]) * t;
        float rw = a[3] + (bw - a[3]) * t;

        float len = (float) Math.sqrt(rx * rx + ry * ry + rz * rz + rw * rw);
        if (len > 1e-6f) {
            float invLen = 1.0f / len;
            rx *= invLen; ry *= invLen; rz *= invLen; rw *= invLen;
        }

        result[0] = rx;
        result[1] = ry;
        result[2] = rz;
        result[3] = rw;
    }

    /**
     * Spherical linear interpolation for quaternions (SLERP).
     * Handles quaternion double-cover using the shared raw binary32 profile.
     * The near-parallel branch retains its coefficients without normalization.
     * <p>
     * Use SLERP for animation blending (crossfade) where angular distances may be large.
     *
     * @param a      start quaternion (x, y, z, w)
     * @param b      end quaternion (x, y, z, w)
     * @param t      interpolation factor [0, 1]
     * @param result output quaternion (x, y, z, w)
     */
    public static void slerp(float[] a, float[] b, float t, float[] result) {
        dev.combatcontent.protocol.Float32PoseMath.sphericalRaw(a,b,t,result);
    }

    // =========================================================================
    // SQT Composition
    // =========================================================================

    /**
     * Compose Scale * Rotation * Translation into a 4x4 DX row-major matrix.
     * <p>
     * DX row-vector convention:
     * <pre>
     *   m[0..2]   = sx * rotRow0
     *   m[4..6]   = sy * rotRow1
     *   m[8..10]  = sz * rotRow2
     *   m[12..14] = translation
     *   m[3]=m[7]=m[11]=0, m[15]=1
     * </pre>
     *
     * @param scale 3 floats (sx, sy, sz)
     * @param quat  4 floats (qx, qy, qz, qw) -- XYZW
     * @param pos   3 floats (tx, ty, tz)
     * @return new 16-float row-major 4x4 matrix
     */
    public static float[] composeSQT(float[] scale, float[] quat, float[] pos) {
        float[] out = new float[16];
        composeSQT(scale, quat, pos, out);
        return out;
    }

    /**
     * Compose Scale * Rotation * Translation into a 4x4 DX row-major matrix.
     *
     * @param scale 3 floats (sx, sy, sz)
     * @param quat  4 floats (qx, qy, qz, qw) -- XYZW
     * @param pos   3 floats (tx, ty, tz)
     * @param out   output 16-float array
     */
    public static void composeSQT(float[] scale, float[] quat, float[] pos, float[] out) {
        dev.combatcontent.protocol.Float32PoseMath.composeRaw(scale,quat,pos,out);
    }

    // =========================================================================
    // Matrix Operations
    // =========================================================================

    /**
     * 4x4 row-major multiply: C = A * B.
     *
     * @return new 16-float array
     */
    public static float[] mulMat4(float[] a, float[] b) {
        float[] c = new float[16];
        mulMat4(a, b, c);
        return c;
    }

    /**
     * 4x4 row-major multiply: out = A * B.
     */
    public static void mulMat4(float[] a, float[] b, float[] out) {
        dev.combatcontent.kernel.OrderedModelTransforms.multiply(a,b,out);
    }

    /**
     * Compute the inverse of a 4x4 row-major matrix using cofactor expansion.
     * <p>
     * Uses the standard adjugate/determinant method with 2x2 sub-determinants
     * factored out for efficiency. Returns null if the matrix is singular
     * (determinant near zero).
     *
     * @param m 16-float row-major 4x4 matrix
     * @return new 16-float inverse matrix, or null if singular
     */
    public static float[] invertMat4(float[] m) {
        // Extract matrix elements using row-column naming: aRC where R=row, C=column
        float a00 = m[0],  a01 = m[1],  a02 = m[2],  a03 = m[3];
        float a10 = m[4],  a11 = m[5],  a12 = m[6],  a13 = m[7];
        float a20 = m[8],  a21 = m[9],  a22 = m[10], a23 = m[11];
        float a30 = m[12], a31 = m[13], a32 = m[14], a33 = m[15];

        // Compute 2x2 sub-determinants (reused in both determinant and cofactor expansion).
        // subDetNN = 2x2 determinant from rows and columns indicated by the element indices.
        float subDet00 = a00 * a11 - a01 * a10;
        float subDet01 = a00 * a12 - a02 * a10;
        float subDet02 = a00 * a13 - a03 * a10;
        float subDet03 = a01 * a12 - a02 * a11;
        float subDet04 = a01 * a13 - a03 * a11;
        float subDet05 = a02 * a13 - a03 * a12;
        float subDet06 = a20 * a31 - a21 * a30;
        float subDet07 = a20 * a32 - a22 * a30;
        float subDet08 = a20 * a33 - a23 * a30;
        float subDet09 = a21 * a32 - a22 * a31;
        float subDet10 = a21 * a33 - a23 * a31;
        float subDet11 = a22 * a33 - a23 * a32;

        // Full 4x4 determinant from the sub-determinants
        float det = subDet00 * subDet11 - subDet01 * subDet10 + subDet02 * subDet09
                  + subDet03 * subDet08 - subDet04 * subDet07 + subDet05 * subDet06;
        if (Math.abs(det) < 1e-12f) return null; // Singular matrix
        float invDet = 1.0f / det;

        // Compute adjugate (transposed cofactor matrix) divided by determinant
        float[] inv = new float[16];
        inv[0]  = ( a11 * subDet11 - a12 * subDet10 + a13 * subDet09) * invDet;
        inv[1]  = (-a01 * subDet11 + a02 * subDet10 - a03 * subDet09) * invDet;
        inv[2]  = ( a31 * subDet05 - a32 * subDet04 + a33 * subDet03) * invDet;
        inv[3]  = (-a21 * subDet05 + a22 * subDet04 - a23 * subDet03) * invDet;
        inv[4]  = (-a10 * subDet11 + a12 * subDet08 - a13 * subDet07) * invDet;
        inv[5]  = ( a00 * subDet11 - a02 * subDet08 + a03 * subDet07) * invDet;
        inv[6]  = (-a30 * subDet05 + a32 * subDet02 - a33 * subDet01) * invDet;
        inv[7]  = ( a20 * subDet05 - a22 * subDet02 + a23 * subDet01) * invDet;
        inv[8]  = ( a10 * subDet10 - a11 * subDet08 + a13 * subDet06) * invDet;
        inv[9]  = (-a00 * subDet10 + a01 * subDet08 - a03 * subDet06) * invDet;
        inv[10] = ( a30 * subDet04 - a31 * subDet02 + a33 * subDet00) * invDet;
        inv[11] = (-a20 * subDet04 + a21 * subDet02 - a23 * subDet00) * invDet;
        inv[12] = (-a10 * subDet09 + a11 * subDet07 - a12 * subDet06) * invDet;
        inv[13] = ( a00 * subDet09 - a01 * subDet07 + a02 * subDet06) * invDet;
        inv[14] = (-a30 * subDet03 + a31 * subDet01 - a32 * subDet00) * invDet;
        inv[15] = ( a20 * subDet03 - a21 * subDet01 + a22 * subDet00) * invDet;

        return inv;
    }

    /**
     * Max absolute element-wise error between two 4x4 matrices.
     */
    public static float matMaxError(float[] a, float[] b) {
        float maxErr = 0;
        for (int i = 0; i < 16; i++) {
            float err = Math.abs(a[i] - b[i]);
            if (err > maxErr) maxErr = err;
        }
        return maxErr;
    }

    // =========================================================================
    // Quaternion Operations
    // =========================================================================

    /**
     * Normalize quaternion in-place.
     */
    public static void quatNormalize(float[] q) {
        float len = (float) Math.sqrt(q[0] * q[0] + q[1] * q[1] + q[2] * q[2] + q[3] * q[3]);
        if (len > 1e-6f) {
            float inv = 1.0f / len;
            q[0] *= inv; q[1] *= inv; q[2] *= inv; q[3] *= inv;
        }
    }

    /**
     * Quaternion dot product.
     */
    public static float quatDot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];
    }

    /**
     * Quaternion multiply: c = a * b (Hamilton product).
     * XYZW convention (scalar last).
     */
    public static void quatMul(float[] a, float[] b, float[] c) {
        c[0] = a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1];
        c[1] = a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0];
        c[2] = a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3];
        c[3] = a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2];
    }

    /**
     * Convert quaternion (XYZW) to 3x3 rotation matrix in DX row-vector convention.
     * Output is 9 floats: [r00, r01, r02, r10, r11, r12, r20, r21, r22].
     */
    public static void quatToRotMatrix(float[] quat, float[] rot9) {
        float qx = quat[0], qy = quat[1], qz = quat[2], qw = quat[3];

        rot9[0] = 1 - 2 * (qy * qy + qz * qz);
        rot9[1] = 2 * (qx * qy + qw * qz);
        rot9[2] = 2 * (qx * qz - qw * qy);
        rot9[3] = 2 * (qx * qy - qw * qz);
        rot9[4] = 1 - 2 * (qx * qx + qz * qz);
        rot9[5] = 2 * (qy * qz + qw * qx);
        rot9[6] = 2 * (qx * qz + qw * qy);
        rot9[7] = 2 * (qy * qz - qw * qx);
        rot9[8] = 1 - 2 * (qx * qx + qy * qy);
    }

    // =========================================================================
    // Identity matrix constant
    // =========================================================================

    /** 4x4 identity matrix (DX row-major). */
    public static final float[] IDENTITY = {1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1};

    /**
     * Return a new copy of the identity matrix.
     */
    public static float[] identityCopy() {
        return IDENTITY.clone();
    }
}
