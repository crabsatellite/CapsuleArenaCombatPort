package dev.capsulearena.combat;

/**
 * Exact raw direction-class and shield-validity control flow recovered from
 * {@code original client} SHA-256
 * {@code e2dba73c10302b50cb0e6f2e58dd0a14effa8d224989ae570a7f8e05af79ff92}.
 *
 * <p>The source functions are {@code 0x0068EBC0} (direction class 1..4) and
 * {@code 0x0068EFB0} (active Guard / per-weapon shield direction and hit-type
 * gate). Raw classes are kept numeric because their geometry is proven while
 * localized semantic names are not required by the original branch table.
 */
public final class SourceShieldHitResolver {
    public record Vector3(double x, double y, double z) {
        public static final Vector3 ZERO = new Vector3(0.0, 0.0, 0.0);

        public Vector3 scale(double value) {
            return new Vector3(x * value, y * value, z * value);
        }

        public Vector3 subtract(Vector3 other) {
            return new Vector3(x - other.x, y - other.y, z - other.z);
        }

        public double dot(Vector3 other) {
            return x * other.x + y * other.y + z * other.z;
        }

        public double lengthSqr() {
            return x * x + y * y + z * z;
        }
    }

    public static final int CLASS_1 = 1;
    public static final int CLASS_2 = 2;
    public static final int CLASS_3 = 3;
    public static final int CLASS_4 = 4;

    private static final double QUARTER_PI_SOURCE = 0.7853981852531433;
    private static final double THREE_QUARTER_PI_SOURCE = 2.356194496154785;
    private static final double AXIAL_PRODUCT_THRESHOLD = 0.009999999776482582;

    private SourceShieldHitResolver() {}

    /**
     * Reproduces the original raw 1..4 direction classifier.
     *
     * @param targetFacing full target forward vector
     * @param attackerFacing full attacker forward vector
     * @param targetPosition target world position
     * @param attackerPosition attacker world position
     */
    public static int classify(Vector3 targetFacing, Vector3 attackerFacing,
                               Vector3 targetPosition, Vector3 attackerPosition) {
        Vector3 flatTarget = normalizeFlat(targetFacing);
        Vector3 flatIncoming = normalizeFlat(attackerFacing.scale(-1.0));
        double dot = clamp(flatTarget.dot(flatIncoming), -1.0, 1.0);
        double angle = Math.acos(dot);

        if (angle > QUARTER_PI_SOURCE && angle <= THREE_QUARTER_PI_SOURCE) {
            double cross = flatIncoming.x * flatTarget.z
                    - flatIncoming.z * flatTarget.x;
            return cross > 0.0 ? CLASS_3 : CLASS_4;
        }

        Vector3 attackerToTargetOrigin = attackerPosition.subtract(targetPosition);
        double axialProduct = targetFacing.dot(attackerFacing)
                * attackerFacing.dot(attackerToTargetOrigin);
        return axialProduct > AXIAL_PRODUCT_THRESHOLD ? CLASS_1 : CLASS_2;
    }

    /** Exact jump table at {@code original client 0x0068F0B4}. */
    public static boolean directionModeAccepts(int directionModeRaw, int directionClassRaw) {
        return switch (directionModeRaw) {
            case 0 -> false;
            case 1 -> directionClassRaw == CLASS_4;
            case 2 -> directionClassRaw == CLASS_3;
            case 3 -> directionClassRaw == CLASS_3 || directionClassRaw == CLASS_4;
            case 4 -> directionClassRaw == CLASS_2;
            case 5 -> isKnownClass(directionClassRaw);
            case 6 -> directionClassRaw == CLASS_1;
            case 7 -> directionClassRaw == CLASS_1
                    || directionClassRaw == CLASS_3
                    || directionClassRaw == CLASS_4;
            case 8 -> directionClassRaw == CLASS_2
                    || directionClassRaw == CLASS_3
                    || directionClassRaw == CLASS_4;
            default -> false;
        };
    }

    /** GDT +0x149: zero accepts every hit type; otherwise exact raw equality. */
    public static boolean hitTypeAccepts(int shieldTypeRaw, WeaponHitType incomingHitType) {
        return shieldTypeRaw == 0
                || (incomingHitType != null
                && shieldTypeRaw == incomingHitType.getSourceRaw());
    }

    /** Active Guard bypasses the per-slot mode but only accepts source class 1. */
    public static boolean activeGuardAccepts(SourceGuardProfile profile,
                                             int directionClassRaw,
                                             WeaponHitType incomingHitType) {
        return directionClassRaw == CLASS_1
                && hitTypeAccepts(profile.shieldTypeRaw(), incomingHitType);
    }

    /** Passive shield uses the current target weapon-slot mode plus the type gate. */
    public static boolean passiveShieldAccepts(SourceGuardProfile profile,
                                               int targetWeaponSlot,
                                               int directionClassRaw,
                                               WeaponHitType incomingHitType) {
        return directionModeAccepts(
                profile.directionModeForWeaponSlot(targetWeaponSlot), directionClassRaw)
                && hitTypeAccepts(profile.shieldTypeRaw(), incomingHitType);
    }

    private static Vector3 normalizeFlat(Vector3 vector) {
        Vector3 flat = new Vector3(vector.x, 0.0, vector.z);
        double lengthSqr = flat.lengthSqr();
        return lengthSqr > 1.0e-12
                ? flat.scale(1.0 / Math.sqrt(lengthSqr)) : Vector3.ZERO;
    }

    private static boolean isKnownClass(int raw) {
        return raw >= CLASS_1 && raw <= CLASS_4;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
