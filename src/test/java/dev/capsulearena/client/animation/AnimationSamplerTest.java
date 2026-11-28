package dev.capsulearena.client.animation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link AnimationSampler} — the core matrix/quaternion math utilities.
 * These must be rock-solid since every bone transform depends on them.
 */
class AnimationSamplerTest {

    private static final float EPSILON = 1e-5f;

    // =========================================================================
    // Matrix identity and multiplication
    // =========================================================================

    @Nested
    @DisplayName("Matrix Operations")
    class MatrixOps {

        @Test
        @DisplayName("Identity * Identity = Identity")
        void identityTimesIdentity() {
            float[] result = AnimationSampler.mulMat4(AnimationSampler.IDENTITY, AnimationSampler.IDENTITY);
            assertMatEquals(AnimationSampler.IDENTITY, result);
        }

        @Test
        @DisplayName("M * Identity = M")
        void matTimesIdentity() {
            float[] m = translationMatrix(3, 5, 7);
            float[] result = AnimationSampler.mulMat4(m, AnimationSampler.IDENTITY);
            assertMatEquals(m, result);
        }

        @Test
        @DisplayName("Identity * M = M")
        void identityTimesMat() {
            float[] m = translationMatrix(3, 5, 7);
            float[] result = AnimationSampler.mulMat4(AnimationSampler.IDENTITY, m);
            assertMatEquals(m, result);
        }

        @Test
        @DisplayName("Translation composition: T(a) * T(b) = T(a+b)")
        void translationComposition() {
            float[] ta = translationMatrix(1, 2, 3);
            float[] tb = translationMatrix(4, 5, 6);
            float[] result = AnimationSampler.mulMat4(ta, tb);
            // In DX row-major row-vector convention: v' = v * T(a) * T(b)
            // T(a) * T(b) should translate by (a+b)
            assertEquals(5.0f, result[12], EPSILON, "tx");
            assertEquals(7.0f, result[13], EPSILON, "ty");
            assertEquals(9.0f, result[14], EPSILON, "tz");
        }

        @Test
        @DisplayName("M * inv(M) = Identity")
        void matTimesInverse() {
            // Build a non-trivial matrix: scale + rotation + translation
            float[] scale = {2, 3, 0.5f};
            float[] quat = normalizeQuat(0.1f, 0.2f, 0.3f, 0.9f);
            float[] pos = {10, -5, 7};
            float[] m = AnimationSampler.composeSQT(scale, quat, pos);

            float[] inv = AnimationSampler.invertMat4(m);
            assertNotNull(inv, "Matrix should be invertible");

            float[] product = AnimationSampler.mulMat4(m, inv);
            assertMatEquals(AnimationSampler.IDENTITY, product);
        }

        @Test
        @DisplayName("Singular matrix returns null on invert")
        void singularMatrixReturnsNull() {
            float[] singular = new float[16]; // all zeros
            assertNull(AnimationSampler.invertMat4(singular));
        }

        @Test
        @DisplayName("matMaxError returns 0 for identical matrices")
        void matMaxErrorIdentical() {
            float[] m = translationMatrix(1, 2, 3);
            assertEquals(0.0f, AnimationSampler.matMaxError(m, m), EPSILON);
        }

        @Test
        @DisplayName("matMaxError returns correct max difference")
        void matMaxErrorDifference() {
            float[] a = AnimationSampler.identityCopy();
            float[] b = AnimationSampler.identityCopy();
            b[5] = 1.5f; // change one element by 0.5
            assertEquals(0.5f, AnimationSampler.matMaxError(a, b), EPSILON);
        }
    }

    // =========================================================================
    // SQT Composition
    // =========================================================================

    @Nested
    @DisplayName("SQT Composition")
    class SQTComposition {

        @Test
        @DisplayName("Identity SQT produces identity matrix")
        void identitySQT() {
            float[] scale = {1, 1, 1};
            float[] quat = {0, 0, 0, 1}; // identity quaternion
            float[] pos = {0, 0, 0};
            float[] result = AnimationSampler.composeSQT(scale, quat, pos);
            assertMatEquals(AnimationSampler.IDENTITY, result);
        }

        @Test
        @DisplayName("Translation-only SQT")
        void translationOnlySQT() {
            float[] scale = {1, 1, 1};
            float[] quat = {0, 0, 0, 1};
            float[] pos = {10, 20, 30};
            float[] result = AnimationSampler.composeSQT(scale, quat, pos);
            assertEquals(10.0f, result[12], EPSILON);
            assertEquals(20.0f, result[13], EPSILON);
            assertEquals(30.0f, result[14], EPSILON);
            // Rotation part should be identity
            assertEquals(1.0f, result[0], EPSILON);
            assertEquals(1.0f, result[5], EPSILON);
            assertEquals(1.0f, result[10], EPSILON);
        }

        @Test
        @DisplayName("Scale-only SQT")
        void scaleOnlySQT() {
            float[] scale = {2, 3, 4};
            float[] quat = {0, 0, 0, 1};
            float[] pos = {0, 0, 0};
            float[] result = AnimationSampler.composeSQT(scale, quat, pos);
            assertEquals(2.0f, result[0], EPSILON, "sx * r00");
            assertEquals(3.0f, result[5], EPSILON, "sy * r11");
            assertEquals(4.0f, result[10], EPSILON, "sz * r22");
        }

        @Test
        @DisplayName("90-degree Y rotation quaternion")
        void rotation90Y() {
            // 90-degree rotation around Y axis: quat = (0, sin(45°), 0, cos(45°))
            float sin45 = (float) Math.sin(Math.PI / 4);
            float cos45 = (float) Math.cos(Math.PI / 4);
            float[] scale = {1, 1, 1};
            float[] quat = {0, sin45, 0, cos45};
            float[] pos = {0, 0, 0};
            float[] result = AnimationSampler.composeSQT(scale, quat, pos);

            // After 90° Y rotation in DX row-vector convention:
            // X axis (1,0,0) should map to (0,0,-1) in row 0
            // Z axis (0,0,1) should map to (1,0,0) in row 2
            assertEquals(0.0f, result[0], EPSILON, "r00 ~= 0 (cos90)");
            assertEquals(-1.0f, result[2], EPSILON, "r02 ~= -1");
            assertEquals(1.0f, result[5], EPSILON, "r11 = 1 (Y unchanged)");
            assertEquals(1.0f, result[8], EPSILON, "r20 ~= 1");
            assertEquals(0.0f, result[10], EPSILON, "r22 ~= 0 (cos90)");
        }

        @Test
        @DisplayName("composeSQT with out parameter matches return value")
        void composeSQTOutParam() {
            float[] scale = {1.5f, 2.0f, 0.5f};
            float[] quat = normalizeQuat(0.1f, 0.2f, 0.3f, 0.9f);
            float[] pos = {5, 10, 15};

            float[] returned = AnimationSampler.composeSQT(scale, quat, pos);
            float[] outParam = new float[16];
            AnimationSampler.composeSQT(scale, quat, pos, outParam);

            assertMatEquals(returned, outParam);
        }

        @Test
        @DisplayName("Row 3 is always [0,0,0,1] padding + translation")
        void matrixStructure() {
            float[] scale = {2, 3, 4};
            float[] quat = normalizeQuat(0.5f, 0.5f, 0.5f, 0.5f);
            float[] pos = {1, 2, 3};
            float[] result = AnimationSampler.composeSQT(scale, quat, pos);

            assertEquals(0.0f, result[3], EPSILON, "m[3] = 0");
            assertEquals(0.0f, result[7], EPSILON, "m[7] = 0");
            assertEquals(0.0f, result[11], EPSILON, "m[11] = 0");
            assertEquals(1.0f, result[15], EPSILON, "m[15] = 1");
        }
    }

    // =========================================================================
    // Interpolation
    // =========================================================================

    @Nested
    @DisplayName("Interpolation")
    class Interpolation {

        @Test
        @DisplayName("LERP at t=0 returns a")
        void lerpAtZero() {
            float[] a = {1, 2, 3};
            float[] b = {4, 5, 6};
            float[] result = new float[3];
            AnimationSampler.lerp(a, b, 0.0f, result);
            assertArrayEquals(a, result, EPSILON);
        }

        @Test
        @DisplayName("LERP at t=1 returns b")
        void lerpAtOne() {
            float[] a = {1, 2, 3};
            float[] b = {4, 5, 6};
            float[] result = new float[3];
            AnimationSampler.lerp(a, b, 1.0f, result);
            assertArrayEquals(b, result, EPSILON);
        }

        @Test
        @DisplayName("LERP at t=0.5 returns midpoint")
        void lerpAtHalf() {
            float[] a = {0, 0, 0};
            float[] b = {10, 20, 30};
            float[] result = new float[3];
            AnimationSampler.lerp(a, b, 0.5f, result);
            assertEquals(5.0f, result[0], EPSILON);
            assertEquals(10.0f, result[1], EPSILON);
            assertEquals(15.0f, result[2], EPSILON);
        }

        @Test
        @DisplayName("NLERP of identical quaternions returns same quaternion")
        void nlerpIdentical() {
            float[] q = {0, 0, 0, 1};
            float[] result = new float[4];
            AnimationSampler.nlerp(q, q, 0.5f, result);
            assertQuatEquals(q, result);
        }

        @Test
        @DisplayName("NLERP result is normalized")
        void nlerpNormalized() {
            float[] a = normalizeQuat(0.1f, 0.2f, 0.3f, 0.9f);
            float[] b = normalizeQuat(0.5f, 0.3f, 0.1f, 0.8f);
            float[] result = new float[4];
            AnimationSampler.nlerp(a, b, 0.5f, result);
            float len = quatLength(result);
            assertEquals(1.0f, len, EPSILON, "NLERP result should be unit length");
        }

        @Test
        @DisplayName("NLERP handles double-cover (negative dot)")
        void nlerpDoubleCover() {
            float[] a = {0, 0, 0, 1};
            float[] b = {0, 0, 0, -1}; // Same rotation, opposite hemisphere
            float[] result = new float[4];
            AnimationSampler.nlerp(a, b, 0.5f, result);
            // Should still produce identity rotation (or its negative)
            float len = quatLength(result);
            assertEquals(1.0f, len, EPSILON);
            // The actual rotation should be identity
            float absDot = Math.abs(result[0] * a[0] + result[1] * a[1]
                    + result[2] * a[2] + result[3] * a[3]);
            assertEquals(1.0f, absDot, 0.01f, "Result should be equivalent to identity");
        }

        @Test
        @DisplayName("SLERP at endpoints matches inputs")
        void slerpEndpoints() {
            float[] a = normalizeQuat(0.1f, 0.2f, 0.3f, 0.9f);
            float[] b = normalizeQuat(0.5f, 0.3f, 0.1f, 0.8f);
            float[] r0 = new float[4];
            float[] r1 = new float[4];
            AnimationSampler.slerp(a, b, 0.0f, r0);
            AnimationSampler.slerp(a, b, 1.0f, r1);
            assertQuatEquals(a, r0);
            assertQuatEquals(b, r1);
        }

        @Test
        @DisplayName("SLERP result is normalized")
        void slerpNormalized() {
            float[] a = normalizeQuat(0.1f, 0.2f, 0.3f, 0.9f);
            float[] b = normalizeQuat(0.5f, 0.3f, 0.1f, 0.8f);
            float[] result = new float[4];
            AnimationSampler.slerp(a, b, 0.5f, result);
            float len = quatLength(result);
            assertEquals(1.0f, len, EPSILON, "SLERP result should be unit length");
        }
    }

    // =========================================================================
    // Quaternion Operations
    // =========================================================================

    @Nested
    @DisplayName("Quaternion Operations")
    class QuaternionOps {

        @Test
        @DisplayName("quatNormalize makes unit length")
        void normalizeProducesUnitLength() {
            float[] q = {1, 2, 3, 4};
            AnimationSampler.quatNormalize(q);
            assertEquals(1.0f, quatLength(q), EPSILON);
        }

        @Test
        @DisplayName("quatNormalize preserves direction")
        void normalizePreservesDirection() {
            float[] q = {0, 0, 0, 2}; // 2x identity
            AnimationSampler.quatNormalize(q);
            assertEquals(0.0f, q[0], EPSILON);
            assertEquals(0.0f, q[1], EPSILON);
            assertEquals(0.0f, q[2], EPSILON);
            assertEquals(1.0f, q[3], EPSILON);
        }

        @Test
        @DisplayName("quatMul: identity * q = q")
        void quatMulIdentity() {
            float[] identity = {0, 0, 0, 1};
            float[] q = normalizeQuat(0.1f, 0.2f, 0.3f, 0.9f);
            float[] result = new float[4];
            AnimationSampler.quatMul(identity, q, result);
            assertQuatEquals(q, result);
        }

        @Test
        @DisplayName("quatMul: q * q^-1 = identity")
        void quatMulInverse() {
            float[] q = normalizeQuat(0.3f, 0.4f, 0.5f, 0.7f);
            float[] qInv = {-q[0], -q[1], -q[2], q[3]}; // conjugate = inverse for unit quat
            float[] result = new float[4];
            AnimationSampler.quatMul(q, qInv, result);
            assertEquals(0.0f, result[0], EPSILON, "qx");
            assertEquals(0.0f, result[1], EPSILON, "qy");
            assertEquals(0.0f, result[2], EPSILON, "qz");
            assertEquals(1.0f, Math.abs(result[3]), EPSILON, "qw");
        }

        @Test
        @DisplayName("quatDot of identical quaternions = 1")
        void quatDotIdentical() {
            float[] q = normalizeQuat(0.1f, 0.2f, 0.3f, 0.9f);
            assertEquals(1.0f, AnimationSampler.quatDot(q, q), EPSILON);
        }

        @Test
        @DisplayName("quatToRotMatrix: identity quat produces identity rotation")
        void quatToRotMatrixIdentity() {
            float[] q = {0, 0, 0, 1};
            float[] rot = new float[9];
            AnimationSampler.quatToRotMatrix(q, rot);
            assertEquals(1.0f, rot[0], EPSILON);
            assertEquals(0.0f, rot[1], EPSILON);
            assertEquals(0.0f, rot[2], EPSILON);
            assertEquals(0.0f, rot[3], EPSILON);
            assertEquals(1.0f, rot[4], EPSILON);
            assertEquals(0.0f, rot[5], EPSILON);
            assertEquals(0.0f, rot[6], EPSILON);
            assertEquals(0.0f, rot[7], EPSILON);
            assertEquals(1.0f, rot[8], EPSILON);
        }

        @Test
        @DisplayName("quatToRotMatrix matches composeSQT rotation block")
        void quatToRotMatrixMatchesSQT() {
            float[] q = normalizeQuat(0.3f, 0.4f, 0.5f, 0.7f);
            float[] rot = new float[9];
            AnimationSampler.quatToRotMatrix(q, rot);

            // composeSQT with unit scale should produce same rotation
            float[] sqt = AnimationSampler.composeSQT(new float[]{1,1,1}, q, new float[]{0,0,0});
            assertEquals(rot[0], sqt[0], EPSILON, "r00");
            assertEquals(rot[1], sqt[1], EPSILON, "r01");
            assertEquals(rot[2], sqt[2], EPSILON, "r02");
            assertEquals(rot[3], sqt[4], EPSILON, "r10");
            assertEquals(rot[4], sqt[5], EPSILON, "r11");
            assertEquals(rot[5], sqt[6], EPSILON, "r12");
            assertEquals(rot[6], sqt[8], EPSILON, "r20");
            assertEquals(rot[7], sqt[9], EPSILON, "r21");
            assertEquals(rot[8], sqt[10], EPSILON, "r22");
        }
    }

    // =========================================================================
    // Vertex transform correctness (DX row-vector convention)
    // =========================================================================

    @Nested
    @DisplayName("Row-vector Transform")
    class RowVectorTransform {

        @Test
        @DisplayName("v * Translation = v + t")
        void vertexTranslation() {
            float[] m = translationMatrix(10, 20, 30);
            float[] v = {1, 2, 3};
            float[] result = transformVertex(v, m);
            assertEquals(11.0f, result[0], EPSILON);
            assertEquals(22.0f, result[1], EPSILON);
            assertEquals(33.0f, result[2], EPSILON);
        }

        @Test
        @DisplayName("v * Scale = v * s")
        void vertexScale() {
            float[] m = AnimationSampler.composeSQT(
                    new float[]{2, 3, 4}, new float[]{0,0,0,1}, new float[]{0,0,0});
            float[] v = {1, 1, 1};
            float[] result = transformVertex(v, m);
            assertEquals(2.0f, result[0], EPSILON);
            assertEquals(3.0f, result[1], EPSILON);
            assertEquals(4.0f, result[2], EPSILON);
        }

        @Test
        @DisplayName("Hierarchy propagation: child * parent = expected world")
        void hierarchyPropagation() {
            float[] parentLocal = translationMatrix(10, 0, 0);
            float[] childLocal = translationMatrix(0, 5, 0);
            // In DX row-vector: childWorld = childLocal * parentWorld
            float[] childWorld = AnimationSampler.mulMat4(childLocal, parentLocal);

            float[] v = {0, 0, 0};
            float[] result = transformVertex(v, childWorld);
            // Origin should be at (10, 5, 0) in world space
            assertEquals(10.0f, result[0], EPSILON);
            assertEquals(5.0f, result[1], EPSILON);
            assertEquals(0.0f, result[2], EPSILON);
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    /** Create a DX row-major translation matrix. */
    static float[] translationMatrix(float tx, float ty, float tz) {
        float[] m = AnimationSampler.identityCopy();
        m[12] = tx;
        m[13] = ty;
        m[14] = tz;
        return m;
    }

    /** Transform a 3D point by a DX row-major matrix (row-vector convention). */
    static float[] transformVertex(float[] v, float[] m) {
        return new float[]{
                v[0] * m[0] + v[1] * m[4] + v[2] * m[8] + m[12],
                v[0] * m[1] + v[1] * m[5] + v[2] * m[9] + m[13],
                v[0] * m[2] + v[1] * m[6] + v[2] * m[10] + m[14]
        };
    }

    /** Normalize quaternion helper for test data. */
    static float[] normalizeQuat(float x, float y, float z, float w) {
        float len = (float) Math.sqrt(x*x + y*y + z*z + w*w);
        return new float[]{x/len, y/len, z/len, w/len};
    }

    static float quatLength(float[] q) {
        return (float) Math.sqrt(q[0]*q[0] + q[1]*q[1] + q[2]*q[2] + q[3]*q[3]);
    }

    /** Assert two matrices are element-wise equal within EPSILON. */
    static void assertMatEquals(float[] expected, float[] actual) {
        assertEquals(16, expected.length);
        assertEquals(16, actual.length);
        for (int i = 0; i < 16; i++) {
            assertEquals(expected[i], actual[i], EPSILON,
                    "Matrix element [" + i + "] (row=" + (i/4) + ", col=" + (i%4) + ")");
        }
    }

    /** Assert two quaternions are equal (accounting for double-cover). */
    static void assertQuatEquals(float[] expected, float[] actual) {
        // Quaternions q and -q represent the same rotation
        float dot = expected[0]*actual[0] + expected[1]*actual[1]
                + expected[2]*actual[2] + expected[3]*actual[3];
        float sign = dot < 0 ? -1.0f : 1.0f;
        for (int i = 0; i < 4; i++) {
            assertEquals(expected[i], actual[i] * sign, EPSILON,
                    "Quaternion component [" + i + "]");
        }
    }
}
