package dev.capsulearena.combat;

/**
 * Pure runtime rules and reflection geometry for Unit Feature 38
 * (non-special ranged beam nullification and visual beam scattering).
 */
public final class SourceBeamReflectRuntime {
    /** Engine-independent vector carrier so reflection math runs cleanly in plain JUnit. */
    public record Vec3(double x, double y, double z) {
        public Vec3 subtract(Vec3 other) { return new Vec3(x - other.x, y - other.y, z - other.z); }
        public Vec3 add(Vec3 other) { return new Vec3(x + other.x, y + other.y, z + other.z); }
        public Vec3 scale(double value) { return new Vec3(x * value, y * value, z * value); }
        public double dot(Vec3 other) { return x * other.x + y * other.y + z * other.z; }
        public double lengthSqr() { return dot(this); }
        public double length() { return Math.sqrt(lengthSqr()); }
        public Vec3 normalize() {
            double len = length();
            return len > 1.0E-8 ? scale(1.0 / len) : new Vec3(0.0, 0.0, 0.0);
        }
    }

    public static final int FEATURE_BEAM_REFLECT = 38;
    public static final int BEAM_HIT_TYPE_RAW = 3;
    public static final float VISUAL_REFLECT_LENGTH_BLOCKS = 25.0f;
    private static final double SOURCE_VERTICAL_SCATTER_BLOCKS = 2.5;

    private SourceBeamReflectRuntime() {}

    /**
     * Non-special ranged/actor attacks whose hit material is raw beam energy
     * (3) are nullified and visually deflected when Feature 38 is active.
     */
    public static boolean reflectsIncomingHit(
            boolean defenderAlive,
            boolean feature38Active,
            int attackStyleRaw,
            int rangeTypeRaw,
            WeaponHitType hitType) {
        if (!defenderAlive || !feature38Active || attackStyleRaw == 2 || rangeTypeRaw == 1) {
            return false;
        }
        return hitType != null && hitType.getSourceRaw() == BEAM_HIT_TYPE_RAW;
    }

    /**
     * Computes the reflected visual ray endpoint from the defender's origin:
     * 1/9 probability directly toward the attacker, 8/9 probability scattered
     * horizontally with +/-2.5 blocks vertical spread.
     */
    public static Vec3 computeReflectedEndpoint(
            Vec3 defenderOrigin,
            Vec3 attackerOrigin,
            int roll,
            double scatterXSample,
            double scatterZSample,
            double scatterYSample) {
        Vec3 toAttacker = attackerOrigin.subtract(defenderOrigin);
        Vec3 baseDir = toAttacker.lengthSqr() > 1.0E-8
                ? toAttacker.normalize() : new Vec3(0.0, 0.0, 1.0);
        if (Math.floorMod(roll, 9) == 0) {
            return defenderOrigin.add(baseDir.scale(VISUAL_REFLECT_LENGTH_BLOCKS));
        }
        Vec3 perp = new Vec3(-baseDir.z(), 0.0, baseDir.x());
        if (perp.lengthSqr() < 1.0E-8) {
            perp = new Vec3(1.0, 0.0, 0.0);
        } else {
            perp = perp.normalize();
        }
        double hx = baseDir.x() + perp.x() * scatterXSample * 1.5 + scatterZSample * 0.5;
        double hz = baseDir.z() + perp.z() * scatterXSample * 1.5 + scatterZSample * 0.5;
        double hy = scatterYSample * SOURCE_VERTICAL_SCATTER_BLOCKS / VISUAL_REFLECT_LENGTH_BLOCKS;
        Vec3 dir = new Vec3(hx, hy, hz);
        if (dir.lengthSqr() < 1.0E-8) {
            dir = baseDir;
        }
        return defenderOrigin.add(dir.normalize().scale(VISUAL_REFLECT_LENGTH_BLOCKS));
    }
}
