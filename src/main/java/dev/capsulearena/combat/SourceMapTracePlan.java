package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;

/** Persistent type-3 map trace, 006C2370; distinct from ordinary length/215 shots. */
public record SourceMapTracePlan(boolean active, String effectPath, Vec3 start,
        Vec3 end, Vec3 right, Vec3 up, Vec3 forward, Vec3 scale) {
    public static SourceMapTracePlan compile(String path, Vec3 start, Vec3 end) {
        String effect = path == null ? "" : path.trim();
        Vec3 delta = end.subtract(start);
        double distance = delta.length();
        Vec3 forward = distance > 1e-12 && Double.isFinite(distance)
                ? delta.scale(1.0 / distance) : Vec3.ZERO;
        // 6C2370 supplies forward/up to64B960,not its temporary raw right.
        Vec3 up = new Vec3(-forward.y()*forward.x(),
                forward.z()*forward.z()+forward.x()*forward.x(), -forward.y()*forward.z());
        // Reuse the actual BF51D0 free-effect setter: normalize rebuilt right
        // andreflect its cross product at the source-world/MC boundary.
        Vec3 right = SourceProjectileOrientation.freeEffectBasis(forward,up)[0];
        boolean active = !effect.isBlank() && distance > 1e-12 && Double.isFinite(distance)
                && right.lengthSqr() > 1e-12;
        return new SourceMapTracePlan(active, effect, start, end, right, up, forward,
                new Vec3(5,5,distance * ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK / 90.0));
    }
}
