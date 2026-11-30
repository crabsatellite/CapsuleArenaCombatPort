package dev.capsulearena.combat;

/**
 * original client 006A9B00 / 006A7B30: camera ray selects a point; a separate
 * named muzzle aims at that point. Scene queries and camera placement are
 * engine adapters, not recovered original camera/OBB parity.
 */
public final class SourceRangedAimRuntime {
    /** Engine-independent carrier, so source geometry is executable in plain JUnit. */
    public record Vec3(double x, double y, double z) {
        public static final Vec3 ZERO = new Vec3(0, 0, 0);
        public Vec3 subtract(Vec3 other) { return new Vec3(x-other.x, y-other.y, z-other.z); }
        public Vec3 add(Vec3 other) { return new Vec3(x+other.x, y+other.y, z+other.z); }
        public Vec3 scale(double value) { return new Vec3(x*value, y*value, z*value); }
        public double dot(Vec3 other) { return x*other.x+y*other.y+z*other.z; }
        public Vec3 cross(Vec3 other) { return new Vec3(y*other.z-z*other.y,z*other.x-x*other.z,x*other.y-y*other.x); }
        public double lengthSqr() { return dot(this); }
        public double length() { return Math.sqrt(lengthSqr()); }
        public double distanceTo(Vec3 other) { return subtract(other).length(); }
        public Vec3 normalize() { return scale(1.0/length()); }
    }
    // Explicit Minecraft transport bounds, not source constants.
    public static final double MAX_CAMERA_OFFSET_BLOCKS = 64.0;
    public static final float MAX_CAMERA_FAR_BLOCKS = 4096.0f;
    public static final int SNAPSHOT_MAX_AGE_TICKS = 10;

    private SourceRangedAimRuntime() {}

    /** Native699E00 reads CScene matrix second row. Apply the renderer's
     * DirectX-Z reflection and entity yaw before normalizing; no translation. */
    public static Vec3 namedNodeDirection(float[] tm, float entityYaw) {
        return namedNodeAxis(tm,entityYaw,4);
    }

    /** 006A7B30 supplies the exact node's third row as the secondary plane axis. */
    public static Vec3 namedNodeSecondary(float[] tm, float entityYaw) {
        return namedNodeAxis(tm,entityYaw,8);
    }

    private static Vec3 namedNodeAxis(float[] tm, float entityYaw,int row) {
        if(tm==null||tm.length<16)throw new IllegalArgumentException("source direction requires matrix");
        double yaw=Math.toRadians(-entityYaw),c=Math.cos(yaw),s=Math.sin(yaw);
        var result=new Vec3(tm[row]*c-tm[row+2]*s,tm[row+1],-tm[row]*s-tm[row+2]*c);
        if(!Double.isFinite(result.lengthSqr()))throw new IllegalArgumentException("nonfinite source node direction");
        // Match the MC adapter's existing normalized-vector zero boundary.
        return result.length()<1e-4?Vec3.ZERO:result.normalize();
    }

    public static boolean validSnapshot(Vec3 offset, Vec3 direction, float far) {
        return finite(offset) && finite(direction)
                && offset.lengthSqr() <= MAX_CAMERA_OFFSET_BLOCKS * MAX_CAMERA_OFFSET_BLOCKS
                && direction.lengthSqr() >= 0.99 && direction.lengthSqr() <= 1.01
                && Float.isFinite(far) && far > 0 && far <= MAX_CAMERA_FAR_BLOCKS;
    }

    /** Source candidate gates: both camera direction and muzzle-to-point face forward. */
    public static boolean acceptsPoint(Vec3 facing, Vec3 cameraDirection,
                                       Vec3 muzzle, Vec3 point) {
        Vec3 delta = point.subtract(muzzle);
        return finite(delta) && delta.lengthSqr() > 1.0e-12
                && facing.dot(cameraDirection) >= 0.0 && facing.dot(delta) >= 0.0;
    }

    public static Vec3 muzzleDirection(Vec3 muzzle, Vec3 selectedCameraPoint) {
        Vec3 delta = selectedCameraPoint.subtract(muzzle);
        if (!finite(delta) || delta.lengthSqr() <= 1.0e-12) {
            throw new IllegalArgumentException("degenerate camera/muzzle aim ray");
        }
        return delta.normalize();
    }

    /** Constant-velocity intercept for a verified linear projectile speed and a bounded flight time. */
    public static Vec3 interceptDirection(Vec3 muzzle, Vec3 point, Vec3 velocity,
                                           double speedPerSecond, double maximumSeconds) {
        var direct=point.subtract(muzzle);
        if(!finite(direct) || direct.lengthSqr()<1e-12)return Vec3.ZERO;
        if(!finite(velocity) || !Double.isFinite(speedPerSecond) || speedPerSecond<=0
                || !Double.isFinite(maximumSeconds) || maximumSeconds<=0)return direct.normalize();
        double speedSquared=speedPerSecond*speedPerSecond;
        double a=velocity.lengthSqr()-speedSquared;
        double b=2*direct.dot(velocity);
        double c=direct.lengthSqr();
        double time=Double.POSITIVE_INFINITY;
        if(Math.abs(a)<1e-8*speedSquared) {
            if(Math.abs(b)>1e-12 && -c/b>0)time=-c/b;
        } else {
            double discriminant=b*b-4*a*c;
            if(discriminant>=0 && Double.isFinite(discriminant)) {
                double q=-.5*(b+Math.copySign(Math.sqrt(discriminant),b));
                double first=q/a, second=Math.abs(q)>1e-12?c/q:-1;
                if(first>0)time=first;
                if(second>0)time=Math.min(time,second);
            }
        }
        if(!Double.isFinite(time)||time>maximumSeconds)return direct.normalize();
        var lead=direct.add(velocity.scale(time));
        return finite(lead)&&lead.lengthSqr()>1e-12?lead.normalize():direct.normalize();
    }

    /**
     * Axis-aligned Minecraft volume adapter. Preserve the native 00BFA4C0
     * entry/exit choice: an origin inside the volume hits its forward exit,
     * not a fabricated distance-zero contact and not a miss. Native rotated
     * OBB axes and raw epsilon conversion remain outside this adapter.
     */
    public static double boxHitDistance(Vec3 origin, Vec3 direction, Vec3 min, Vec3 max) {
        if (!finite(origin) || !finite(direction) || !finite(min) || !finite(max)
                || direction.lengthSqr() < 1e-12) return Double.NaN;
        double near = Double.NEGATIVE_INFINITY, far = Double.POSITIVE_INFINITY;
        double[] o = {origin.x, origin.y, origin.z}, d = {direction.x, direction.y, direction.z};
        double[] lo = {min.x, min.y, min.z}, hi = {max.x, max.y, max.z};
        for (int axis=0; axis<3; axis++) {
            if (lo[axis] > hi[axis]) return Double.NaN;
            if (Math.abs(d[axis]) < 1e-12) {
                if (o[axis] < lo[axis] || o[axis] > hi[axis]) return Double.NaN;
            } else {
                double a = (lo[axis]-o[axis])/d[axis], b = (hi[axis]-o[axis])/d[axis];
                near = Math.max(near, Math.min(a,b));
                far = Math.min(far, Math.max(a,b));
                if (far < near || far < 0) return Double.NaN;
            }
        }
        return near > 1e-7 ? near : far;
    }

    /** 00409160 chooses the positive exit root when origin is inside/on sphere. */
    public static double sphereHitDistance(Vec3 origin, Vec3 direction, Vec3 center, double radius) {
        if (!finite(origin) || !finite(direction) || !finite(center)
                || !Double.isFinite(radius) || radius < 0) return Double.NaN;
        Vec3 relative = center.subtract(origin);
        double projected = relative.dot(direction);
        double squared = relative.lengthSqr(), radiusSquared = radius*radius;
        if (projected < 0 && squared > radiusSquared) return Double.NaN;
        double discriminant = radiusSquared - (squared - projected*projected);
        if (discriminant < 0) return Double.NaN;
        double root = Math.sqrt(discriminant);
        return squared <= radiusSquared ? projected+root : projected-root;
    }

    /** Clips a swept oriented cross-section rectangle against a target sphere (00BF9640). */
    public static Vec3 clipSweptCrossSectionAgainstSphere(
            Vec3 start, Vec3 end, Vec3 axisDirection,
            double halfWidth, double halfHeight,
            Vec3 center, double radius) {
        if (!finite(start) || !finite(end) || !finite(center)
                || !Double.isFinite(halfWidth) || !Double.isFinite(halfHeight)
                || !Double.isFinite(radius) || halfWidth < 0.0 || halfHeight < 0.0 || radius <= 0.0) {
            return null;
        }
        Vec3 delta = end.subtract(start);
        Vec3 forwardSource = axisDirection != null && finite(axisDirection) && axisDirection.lengthSqr() > 1.0E-12
                ? axisDirection
                : (delta.lengthSqr() > 1.0E-12 ? delta : new Vec3(0.0, 0.0, 1.0));
        Vec3 forward = forwardSource.normalize();
        Vec3 referenceUp = Math.abs(forward.y()) < 0.999 ? new Vec3(0.0, 1.0, 0.0) : new Vec3(1.0, 0.0, 0.0);
        Vec3 right = referenceUp.cross(forward).normalize();
        Vec3 up = forward.cross(right).normalize();

        Vec3 relStart = start.subtract(center);
        double r0 = relStart.dot(right), dr = delta.dot(right);
        double u0 = relStart.dot(up), du = delta.dot(up);
        double f0 = relStart.dot(forward), df = delta.dot(forward);
        double rSq = radius * radius;

        if (crossSectionDistSqr(r0, u0, f0, halfWidth, halfHeight) <= rSq) {
            return start;
        }
        if (delta.lengthSqr() <= 1.0E-12) {
            return null;
        }

        double[] splits = new double[6];
        int count = 0;
        splits[count++] = 0.0;
        splits[count++] = 1.0;
        if (Math.abs(dr) > 1.0E-12) {
            double t1 = (-halfWidth - r0) / dr;
            double t2 = (halfWidth - r0) / dr;
            if (t1 > 0.0 && t1 < 1.0) splits[count++] = t1;
            if (t2 > 0.0 && t2 < 1.0) splits[count++] = t2;
        }
        if (Math.abs(du) > 1.0E-12) {
            double t3 = (-halfHeight - u0) / du;
            double t4 = (halfHeight - u0) / du;
            if (t3 > 0.0 && t3 < 1.0) splits[count++] = t3;
            if (t4 > 0.0 && t4 < 1.0) splits[count++] = t4;
        }
        java.util.Arrays.sort(splits, 0, count);

        for (int i = 0; i < count - 1; i++) {
            double ta = splits[i];
            double tb = splits[i + 1];
            if (tb - ta <= 1.0E-12) continue;
            double tm = 0.5 * (ta + tb);
            double rm = r0 + dr * tm;
            double um = u0 + du * tm;

            double ax = 0.0, bx = 0.0;
            if (rm > halfWidth) { ax = r0 - halfWidth; bx = dr; }
            else if (rm < -halfWidth) { ax = r0 + halfWidth; bx = dr; }

            double ay = 0.0, by = 0.0;
            if (um > halfHeight) { ay = u0 - halfHeight; by = du; }
            else if (um < -halfHeight) { ay = u0 + halfHeight; by = du; }

            double qA = bx * bx + by * by + df * df;
            double qB = 2.0 * (ax * bx + ay * by + f0 * df);
            double qC = ax * ax + ay * ay + f0 * f0 - rSq;

            double va = (qA * ta + qB) * ta + qC;
            if (va <= 0.0) {
                return start.add(delta.scale(ta));
            }
            if (qA <= 1.0E-12) {
                if (qB < -1.0E-12) {
                    double t = -qC / qB;
                    if (t >= ta - 1.0E-9 && t <= tb + 1.0E-9) {
                        return start.add(delta.scale(Math.clamp(t, ta, tb)));
                    }
                }
                continue;
            }
            double disc = qB * qB - 4.0 * qA * qC;
            if (disc < 0.0) continue;
            double sqrtDisc = Math.sqrt(disc);
            double tEnter = (-qB - sqrtDisc) / (2.0 * qA);
            if (tEnter >= ta - 1.0E-9 && tEnter <= tb + 1.0E-9) {
                return start.add(delta.scale(Math.clamp(tEnter, ta, tb)));
            }
        }
        return null;
    }

    private static double crossSectionDistSqr(double r, double u, double f, double halfWidth, double halfHeight) {
        double ex = Math.max(0.0, Math.abs(r) - halfWidth);
        double ey = Math.max(0.0, Math.abs(u) - halfHeight);
        return ex * ex + ey * ey + f * f;
    }

    private static boolean finite(Vec3 value) {
        return value != null && Double.isFinite(value.x)
                && Double.isFinite(value.y) && Double.isFinite(value.z);
    }
}
