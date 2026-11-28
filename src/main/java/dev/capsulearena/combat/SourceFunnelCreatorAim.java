package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import dev.capsulearena.combat.SourceRangedScriptSession.Orientation;
import dev.capsulearena.combat.SourceRangedScriptSession.Vector;

/** CFunnel inherits690550: original creator local-camera or creator scene,
 * never outer Funnel scene. Global source X reflection and /40 are the
 * declared MC transport boundary; native local flag/network parity is separate. */
public final class SourceFunnelCreatorAim {
    private SourceFunnelCreatorAim() { }
    public static boolean validCameraBasis(Vec3 f,Vec3 r,Vec3 u) {
        if(!finite(f)||!finite(r)||!finite(u))return false;
        return Math.abs(f.lengthSqr()-1)<.002&&Math.abs(r.lengthSqr()-1)<.002&&Math.abs(u.lengthSqr()-1)<.002
                &&Math.abs(f.dot(r))<.002&&Math.abs(f.dot(u))<.002&&Math.abs(r.dot(u))<.002
                &&r.cross(u).add(f).lengthSqr()<.000004;
    }
    public static Vector direction(Vec3 mc) {
        if(!finite(mc))throw new IllegalArgumentException("finite creator aim vector required");
        return new Vector((float)-mc.x(),(float)mc.y(),(float)mc.z());
    }
    public static Vector point(Vec3 mcRelative) {
        return direction(mcRelative.scale(ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK));
    }
    public static Vec3 direction(Vector source){return new Vec3(-source.x(),source.y(),source.z());}
    public static Vec3 point(Vector source){return direction(source).scale(1.0/ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK);}
    public static Orientation orientation(Vec3 position,Vec3 right,Vec3 up,Vec3 forward) {
        return new Orientation(point(position),direction(right),direction(up),direction(forward));
    }
    private static boolean finite(Vec3 v){return v!=null&&Double.isFinite(v.x())&&Double.isFinite(v.y())&&Double.isFinite(v.z());}
}
