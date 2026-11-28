package dev.capsulearena.vfx;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SourceMeshParticleRenderStateTest {
    private static final float EPSILON = 0.00001f;

    @Test
    void drawStylesMatchLiteralD3d9SourceAndDestinationFactors() {
        assertBlend(ArenaEmitterDef.DrawStyle.REGULAR, 1, 0, false);
        assertBlend(ArenaEmitterDef.DrawStyle.ALPHA_BLEND, 0x302, 0x303, true);
        assertBlend(ArenaEmitterDef.DrawStyle.MODULATED, 0x306, 0x300, true);
        assertBlend(ArenaEmitterDef.DrawStyle.TRANSLUCENT, 1, 1, true);
        assertBlend(ArenaEmitterDef.DrawStyle.ALPHA_MODULATE, 1, 0x303, true);
        assertBlend(ArenaEmitterDef.DrawStyle.DARKEN, 0, 0x301, true);
        assertBlend(ArenaEmitterDef.DrawStyle.BRIGHTEN, 1, 0x301, true);
    }

    @Test
    void sourcePitchIsConjugatedAcrossDxToMinecraftZReflection() {
        SourceMeshParticleRenderState.RotatedVector actual =
                SourceMeshParticleRenderState.meshRotation(
                        (float) (Math.PI / 2.0), 0f, 0f).transform(0, 1, 0);
        assertVector(actual, 0f, 0f, -1f);
    }

    @Test
    void sourceYawIsConjugatedAcrossDxToMinecraftZReflection() {
        SourceMeshParticleRenderState.RotatedVector actual =
                SourceMeshParticleRenderState.meshRotation(
                        0f, (float) (Math.PI / 2.0), 0f).transform(1, 0, 0);
        assertVector(actual, 0f, 0f, 1f);
    }

    @Test
    void sourceRollKeepsItsSignAcrossTheZReflection() {
        SourceMeshParticleRenderState.RotatedVector actual =
                SourceMeshParticleRenderState.meshRotation(
                        0f, 0f, (float) (Math.PI / 2.0)).transform(1, 0, 0);
        assertVector(actual, 0f, 1f, 0f);
    }

    @Test
    void compositeOrderIsRollThenPitchThenYawLikeD3dx() {
        float pitch = 0.31f;
        float yaw = -0.47f;
        float roll = 0.63f;
        SourceMeshParticleRenderState.RotatedVector actual =
                SourceMeshParticleRenderState.meshRotation(
                        pitch, yaw, roll).transform(0.2f, -0.4f, 0.7f);

        float cosZ = (float) Math.cos(roll);
        float sinZ = (float) Math.sin(roll);
        float x1 = cosZ * 0.2f - sinZ * -0.4f;
        float y1 = sinZ * 0.2f + cosZ * -0.4f;
        float z1 = 0.7f;
        float cosX = (float) Math.cos(pitch);
        float sinX = (float) Math.sin(pitch);
        float x2 = x1;
        float y2 = cosX * y1 + sinX * z1;
        float z2 = -sinX * y1 + cosX * z1;
        float cosY = (float) Math.cos(yaw);
        float sinY = (float) Math.sin(yaw);
        float x3 = cosY * x2 - sinY * z2;
        float y3 = y2;
        float z3 = sinY * x2 + cosY * z2;
        assertVector(actual, x3, y3, z3);
    }

    private static void assertBlend(
            ArenaEmitterDef.DrawStyle style, int source, int destination,
            boolean enabled) {
        SourceMeshParticleRenderState.BlendFactors factors =
                SourceMeshParticleRenderState.blendFactors(style);
        assertEquals(source, factors.sourceFactor());
        assertEquals(destination, factors.destinationFactor());
        assertEquals(enabled, factors.alphaBlendEnabled());
    }

    private static void assertVector(
            SourceMeshParticleRenderState.RotatedVector actual,
            float x, float y, float z) {
        assertEquals(x, actual.x(), EPSILON);
        assertEquals(y, actual.y(), EPSILON);
        assertEquals(z, actual.z(), EPSILON);
    }
}
