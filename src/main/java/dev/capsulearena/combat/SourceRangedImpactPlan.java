package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;

/** Ordinary ray contact: original client 006958E0..00695DCE, payload +E0/+11C.
 * The endpoint ZFX is independent of damage, the length-scaled trace and decal.
 * Native contact backs up five source units along the shot and uses its basis
 * with a uniform weapon scale. This is not the CMissile or melee consumer. */
public record SourceRangedImpactPlan(boolean active, Vec3 position,
                                     Vec3 right, Vec3 up, Vec3 forward, Vec3 scale) {
    public static final double SOURCE_CONTACT_BACKOFF_RAW = 5.0;

    public static SourceRangedImpactPlan compile(String path, Vec3 start, Vec3 end, float scaleRaw) {
        boolean active=path!=null&&!path.isBlank()&&finite(start)&&finite(end)&&Float.isFinite(scaleRaw);
        Vec3 delta=active?end.subtract(start):Vec3.ZERO;
        active=active&&delta.length()>1e-12&&Double.isFinite(delta.length());
        Vec3 forward=active?delta.normalize():new Vec3(0,0,1);
        // 6959AF/6959C0 call133-byte408FF0: plain cross products, no
        // normalization or invented near-vertical alternate reference axis.
        Vec3 right=cross(new Vec3(0,1,0),forward);Vec3 up=cross(forward,right);
        Vec3 position = (end!=null?end:Vec3.ZERO).subtract(forward.scale(
                SOURCE_CONTACT_BACKOFF_RAW / ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK));
        return new SourceRangedImpactPlan(active, position, right, up, forward,
                new Vec3(scaleRaw, scaleRaw, scaleRaw));
    }
    private static Vec3 cross(Vec3 a,Vec3 b){return new Vec3(a.y()*b.z()-a.z()*b.y(),a.z()*b.x()-a.x()*b.z(),a.x()*b.y()-a.y()*b.x());}
    private static boolean finite(Vec3 a){return a!=null&&Double.isFinite(a.x())&&Double.isFinite(a.y())&&Double.isFinite(a.z());}
}
