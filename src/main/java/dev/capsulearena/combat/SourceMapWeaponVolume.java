package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import dev.capsulearena.movement.ArenaMovementSpatialAdapter;

/**
 * MapWeaponAttackProc (006C2370) box, not an explosion at the first victim.
 *
 * <p>The source keeps Y-cross-forward and forward-cross-right UNNORMALIZED.
 * BF9640 inverts that basis for sphere contact without scaling the radius;
 * BF8E10 uses its literal 15-axis box test. Minecraft living-entity AABBs are
 * an explicit target adapter. Singular vertical rays fail closed: the native
 * inverse-matrix failure result is not established, so no basis is invented.</p>
 */
public record SourceMapWeaponVolume(
        Vec3 start, Vec3 end, Vec3 center, Vec3 right, Vec3 up, Vec3 forward,
        double halfWidth, double halfHeight, double halfLength) {

    public static final double CAMERA_FAR_BLOCKS =
            6000.0 / ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
    public static final int MAX_TARGETS = 12;

    public static SourceMapWeaponVolume create(
            Vec3 start, Vec3 end, double widthRaw, double heightRaw) {
        if (!finite(start) || !finite(end) || !Double.isFinite(widthRaw)
                || !Double.isFinite(heightRaw) || widthRaw < 0 || heightRaw < 0)
            throw new IllegalArgumentException("invalid source map volume");
        Vec3 delta = end.subtract(start);
        double length = delta.length();
        Vec3 forward = length > 0 ? delta.scale(1 / length) : Vec3.ZERO;
        Vec3 right = new Vec3(forward.z(), 0, -forward.x());
        Vec3 up = cross(forward, right);
        double scale = ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        return new SourceMapWeaponVolume(start, end, start.add(delta.scale(0.5)),
                right, up, forward, widthRaw / (2 * scale), heightRaw / (2 * scale),
                length * 0.5);
    }

    public boolean invertible() {
        return halfLength > 0 && right.lengthSqr() > 1e-12 && up.lengthSqr() > 1e-12;
    }

    /** BF9640: inverse affine basis, unchanged sphere radius, closest AABB point. */
    public boolean intersectsSphere(Vec3 sphereCenter, double radius) {
        if (!invertible() || !finite(sphereCenter) || !Double.isFinite(radius) || radius < 0)
            return false;
        Vec3 delta = sphereCenter.subtract(center);
        double x = Math.max(0, Math.abs(delta.dot(right) / right.lengthSqr()) - halfWidth);
        double y = Math.max(0, Math.abs(delta.dot(up) / up.lengthSqr()) - halfHeight);
        double z = Math.max(0, Math.abs(delta.dot(forward)) - halfLength);
        return x*x + y*y + z*z <= radius*radius;
    }

    /** BF8E10 formula with a Minecraft axis-aligned target, not inflated aim assistance. */
    public boolean intersectsBox(Vec3 minimum, Vec3 maximum) {
        if (!invertible() || !finite(minimum) || !finite(maximum)
                || minimum.x() > maximum.x() || minimum.y() > maximum.y()
                || minimum.z() > maximum.z()) return false;
        Vec3 targetCenter = minimum.add(maximum).scale(0.5);
        Vec3 delta = targetCenter.subtract(center);
        Vec3[] axes = {right, up, forward};
        double[] a = {halfWidth, halfHeight, halfLength};
        Vec3 extent = maximum.subtract(minimum).scale(0.5);
        double[] b = {extent.x(), extent.y(), extent.z()};
        double[] worldDelta = {delta.x(), delta.y(), delta.z()};
        double[][] r = new double[3][3], abs = new double[3][3];
        double[] t = new double[3];
        boolean parallel = false;
        for (int i=0; i<3; i++) {
            r[i] = new double[]{axes[i].x(), axes[i].y(), axes[i].z()};
            t[i] = delta.dot(axes[i]);
            double projected = 0;
            for (int j=0; j<3; j++) {
                abs[i][j] = Math.abs(r[i][j]);
                parallel |= abs[i][j] > 0.999999;
                projected += b[j] * abs[i][j];
            }
            if (Math.abs(t[i]) > a[i] + projected) return false;
        }
        for (int j=0; j<3; j++) {
            double projected = 0;
            for (int i=0; i<3; i++) projected += a[i] * abs[i][j];
            if (Math.abs(worldDelta[j]) > b[j] + projected) return false;
        }
        // Literal native shortcut, after all six face axes (no added epsilon).
        if (parallel) return true;
        for (int i=0; i<3; i++) {
            int i1=(i+1)%3, i2=(i+2)%3;
            for (int j=0; j<3; j++) {
                int j1=(j+1)%3, j2=(j+2)%3;
                double ra = a[i1]*abs[i2][j] + a[i2]*abs[i1][j];
                double rb = b[j1]*abs[i][j2] + b[j2]*abs[i][j1];
                if (Math.abs(t[i2]*r[i1][j] - t[i1]*r[i2][j]) > ra + rb) return false;
            }
        }
        return true;
    }

    /** World-axis support bounds, before the candidate scene-sphere expansion. */
    public Vec3 extent() {
        return new Vec3(
                Math.abs(right.x())*halfWidth + Math.abs(up.x())*halfHeight + Math.abs(forward.x())*halfLength,
                Math.abs(right.y())*halfWidth + Math.abs(up.y())*halfHeight + Math.abs(forward.y())*halfLength,
                Math.abs(right.z())*halfWidth + Math.abs(up.z())*halfHeight + Math.abs(forward.z())*halfLength);
    }

    private static Vec3 cross(Vec3 a, Vec3 b) {
        return new Vec3(a.y()*b.z()-a.z()*b.y(), a.z()*b.x()-a.x()*b.z(), a.x()*b.y()-a.y()*b.x());
    }

    private static boolean finite(Vec3 value) {
        return value != null && Double.isFinite(value.x())
                && Double.isFinite(value.y()) && Double.isFinite(value.z());
    }
}
