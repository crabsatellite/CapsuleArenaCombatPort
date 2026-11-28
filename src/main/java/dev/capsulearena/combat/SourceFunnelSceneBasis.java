package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;

/** Normal Funnel scene axes: 63F800/648000/647C90 -> BF51D0.
 * Global source X reflection reverses cross products. Input forward/secondary
 * stay literal in BF51D0; only its rebuilt right row is normalized. This is
 * paired with the independently installed extra-Y(pi) at 646A0D..646A3A,
 * composed by BEB930 just as for the ordinary missile model. */
public record SourceFunnelSceneBasis(Vec3 right, Vec3 secondary, Vec3 forward) {
    public SourceFunnelSceneBasis {
        if (!finite(right) || !finite(secondary) || !finite(forward))
            throw new IllegalArgumentException("finite Funnel scene axes required");
    }

    public static SourceFunnelSceneBasis supplied(Vec3 forward, Vec3 secondary) {
        return new SourceFunnelSceneBasis(normalizeBoundary(secondary.cross(forward)).scale(-1), secondary, forward);
    }

    /** The explicit native look writer; never called merely because motion changed.
     * No invented near-vertical substitute axis. Degenerate normalization is
     * the declared MC Vec3 boundary, not proven original D3DX zero behavior. */
    public static SourceFunnelSceneBasis lookAlong(Vec3 delta) {
        Vec3 forward = normalizeBoundary(delta);
        Vec3 cross = new Vec3(0, 1, 0).cross(forward);
        return supplied(forward, normalizeBoundary(forward.cross(cross)));
    }

    public Vec3 modelPointToWorld(Vec3 sourceModelPoint, Vec3 scenePosition, float sourceScale) {
        if (!finite(sourceModelPoint) || !finite(scenePosition) || !Float.isFinite(sourceScale))
            throw new IllegalArgumentException("finite Funnel model transform required");
        double scale = sourceScale / ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
        float angle=SourceProjectileOrientation.MODEL_Y_ROTATION;
        float c=(float)Math.cos(angle),s=(float)Math.sin(angle);
        double x=sourceModelPoint.x()*c+sourceModelPoint.z()*s;
        double z=-sourceModelPoint.x()*s+sourceModelPoint.z()*c;
        return scenePosition.add(right.scale(x * scale))
                .add(secondary.scale(sourceModelPoint.y() * scale))
                .add(forward.scale(z * scale));
    }

    /** Columns for the renderer's already Z-reflected local geometry. */
    public float[] modelMatrix(float scale) {
        if (!Float.isFinite(scale)) throw new IllegalArgumentException("finite Funnel scale required");
        return SourceProjectileOrientation.sceneModelMatrix(right,forward,secondary,scale);
    }

    private static boolean finite(Vec3 v) {
        return v != null && Double.isFinite(v.x()) && Double.isFinite(v.y()) && Double.isFinite(v.z());
    }
    private static Vec3 normalizeBoundary(Vec3 v) { return v.length()<1e-4?Vec3.ZERO:v.normalize(); }
}
