package dev.capsulearena.vfx;

/**
 * Literal CMeshEmitter render-state conversion from the ZOA D3D9 callback.
 *
 * <p>{@code CMeshEmitter::RenderCallback} at zoa_graphics.dll
 * {@code 0x1003B560} writes D3DRS_SRCBLEND (19), D3DRS_DESTBLEND (20), and
 * D3DRS_ALPHABLENDENABLE (27) directly from {@code DrawStyle}.  Mesh particle
 * matrices were previously inferred from {@code 0x1003AE10}; the current EXE
 * consumer is now proved separately in {@link SourceMeshParticleTransform}.
 * This class's radians helper accepts already-reflected Minecraft vectors,
 * not raw OBS child vectors (see {@link SourceObsAttachmentTransform}). Minecraft uses right-handed column
 * vectors after the source model Z coordinate is reflected, so the exact
 * conjugated rotation is {@code Ry(-yaw) * Rx(-pitch) * Rz(roll)}.
 */
public final class SourceMeshParticleRenderState {
    // OpenGL factors corresponding to the literal D3D9 values in 0x1003B560.
    public static final int GL_ZERO = 0;
    public static final int GL_ONE = 1;
    public static final int GL_SRC_COLOR = 0x0300;
    public static final int GL_ONE_MINUS_SRC_COLOR = 0x0301;
    public static final int GL_SRC_ALPHA = 0x0302;
    public static final int GL_ONE_MINUS_SRC_ALPHA = 0x0303;
    public static final int GL_DST_COLOR = 0x0306;

    private SourceMeshParticleRenderState() {}

    public static BlendFactors blendFactors(ArenaEmitterDef.DrawStyle style) {
        return switch (style) {
            case REGULAR -> new BlendFactors(GL_ONE, GL_ZERO, false);
            case ALPHA_BLEND -> new BlendFactors(
                    GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, true);
            case MODULATED -> new BlendFactors(
                    GL_DST_COLOR, GL_SRC_COLOR, true);
            case TRANSLUCENT -> new BlendFactors(GL_ONE, GL_ONE, true);
            case ALPHA_MODULATE -> new BlendFactors(
                    GL_ONE, GL_ONE_MINUS_SRC_ALPHA, true);
            case DARKEN -> new BlendFactors(
                    GL_ZERO, GL_ONE_MINUS_SRC_COLOR, true);
            case BRIGHTEN -> new BlendFactors(
                    GL_ONE, GL_ONE_MINUS_SRC_COLOR, true);
        };
    }

    /**
     * Convert source pitch-X/yaw-Y/roll-Z radians to the Minecraft basis.
     */
    public static MeshRotation meshRotation(
            float sourcePitchX, float sourceYawY, float sourceRollZ) {
        return new MeshRotation(sourcePitchX, sourceYawY, sourceRollZ);
    }

    public record BlendFactors(
            int sourceFactor, int destinationFactor, boolean alphaBlendEnabled) {}

    /** Right-handed Minecraft transform equivalent to D3DX yaw/pitch/roll. */
    public record MeshRotation(float sourcePitchX, float sourceYawY, float sourceRollZ) {
        public RotatedVector transform(float x, float y, float z) {
            // D3DX applies roll, then pitch, then yaw. Reflecting source Z into
            // Minecraft reverses the pitch and yaw signs while preserving roll.
            float cosZ = (float) Math.cos(sourceRollZ);
            float sinZ = (float) Math.sin(sourceRollZ);
            float x1 = cosZ * x - sinZ * y;
            float y1 = sinZ * x + cosZ * y;
            float z1 = z;

            float cosX = (float) Math.cos(sourcePitchX);
            float sinX = (float) Math.sin(sourcePitchX);
            float x2 = x1;
            float y2 = cosX * y1 + sinX * z1;
            float z2 = -sinX * y1 + cosX * z1;

            float cosY = (float) Math.cos(sourceYawY);
            float sinY = (float) Math.sin(sourceYawY);
            return new RotatedVector(
                    cosY * x2 - sinY * z2,
                    y2,
                    sinY * x2 + cosY * z2);
        }
    }

    public record RotatedVector(float x, float y, float z) {}
}
