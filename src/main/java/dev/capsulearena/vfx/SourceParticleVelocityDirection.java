package dev.capsulearena.vfx;

/** Native SpawnParticle direction consumer. Inputs/outputs are source-space values. */
public final class SourceParticleVelocityDirection {
    public static final double MINIMUM_LENGTH_SQUARED = 1.0e-8;
    private SourceParticleVelocityDirection() {}

    /**
     * Literal common+0x112 consumer in the pinned zoa_graphics SpawnParticle.
     * ACTOR/OFFSET/NORMAL construct identity CFCoords for both position and
     * velocity. Do not synthesize actor/normal rotations from enum names.
     * See <research>particle-rotation-oracle.json (3,456 full native births).
     */
    public static Vector resolveRotationSource(int mode, Vector value) {
        return switch (mode) {
            case 0, 1, 2, 3 -> value;
            default -> throw new IllegalArgumentException("unsupported source particle rotation mode: " + mode);
        };
    }

    public static Vector resolve(int mode, int coordinateSystem, Vector position,
                                 Vector ownerPosition, Vector preparedVelocity,
                                 float radialSpeed, boolean transformRadial, float[] particleMatrix) {
        if (mode < 0 || mode > 3 || coordinateSystem < 0 || coordinateSystem > 2)
            throw new IllegalArgumentException("unsupported source particle direction/coordinate mode");
        if (mode == 0) return preparedVelocity;
        // CParticleEmitterCommon+0xA1, not the unrelated byte at +0xA0.
        Vector direction = normalize(coordinateSystem == 1 ? position : ownerPosition.subtract(position));
        if (mode == 1 || mode == 2) {
            // Literal source behavior is a replicated X product, NOT a dot product.
            float value = direction.x * preparedVelocity.x;
            if (mode == 1) value = -value;
            return new Vector(value, value, value);
        }
        if (transformRadial) {
            Vector delta = transform(direction.scale(radialSpeed), particleMatrix);
            return preparedVelocity.add(delta);
        }
        // Native X keeps the extended product until addition; Y/Z spill to float.
        return new Vector((float) ((double) direction.x * radialSpeed + preparedVelocity.x),
                preparedVelocity.y + direction.y * radialSpeed,
                preparedVelocity.z + direction.z * radialSpeed);
    }

    public static Vector preparePosition(int coordinateSystem, Vector localPosition,
                                         Vector ownerPosition, boolean transformPosition, float[] matrix) {
        Vector result = transformPosition ? transform(localPosition, matrix) : localPosition;
        return coordinateSystem == 0 ? result.add(ownerPosition) : result;
    }

    private static Vector normalize(Vector value) {
        double squared = (double) value.z * value.z + (double) value.y * value.y + (double) value.x * value.x;
        if (squared < MINIMUM_LENGTH_SQUARED) return Vector.ZERO;
        double inverse = 1.0 / Math.sqrt(squared);
        return new Vector((float) (value.x * inverse), (float) (value.y * inverse), (float) (value.z * inverse));
    }

    /** D3D row-vector affine direction transform: translation is explicitly excluded. */
    public static Vector transform(Vector value, float[] matrix) {
        if (matrix == null || matrix.length != 16) throw new IllegalArgumentException("source affine matrix required");
        return new Vector(value.x * matrix[0] + value.y * matrix[4] + value.z * matrix[8],
                value.x * matrix[1] + value.y * matrix[5] + value.z * matrix[9],
                value.x * matrix[2] + value.y * matrix[6] + value.z * matrix[10]);
    }

    public record Vector(float x, float y, float z) {
        public static final Vector ZERO = new Vector(0, 0, 0);
        public Vector add(Vector other) { return new Vector(x + other.x, y + other.y, z + other.z); }
        public Vector subtract(Vector other) { return new Vector(x - other.x, y - other.y, z - other.z); }
        public Vector scale(float factor) { return new Vector(x * factor, y * factor, z * factor); }
    }
}
