package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;

/** CFang's independent BF51D0 / BF52D0 scene basis. Vectors already cross
 * the global-X reflection into Minecraft. Model PI and local-mesh Z are
 * applied only by SourceProjectileOrientation at emission, never here. */
public final class SourceFangOrientation {
    private SourceFangOrientation() {}
    private static final double INDEX_YAW_RADIANS=Double.longBitsToDouble(0x3FBACEEA00000000L);
    public record Basis(Vec3 forward, Vec3 secondary, Vec3 right) {
        public Basis(Vec3 forward, Vec3 secondary) {
            // Reflection changes cross order; right is the literal reflected
            // scene row, not the convenient MC right-handed cross.
            this(forward,secondary,normalize(secondary.cross(forward)).scale(-1));
        }
    }

    /** First/Find turn branches retain scene+60 exactly, not world-up or the
     * newly computed tracking-plane axis (486E70,487100). */
    public static Basis tracked(Vec3 direction, Vec3 retainedSecondary) {
        return new Basis(direction, retainedSecondary);
    }

    /** 486560 clears Y and supplies literal world-up after the first delay. */
    public static Basis delay(Vec3 direction, int fangId) {
        var horizontal = normalize(new Vec3(direction.x(),0,direction.z()));
        double angle=(float)(-fangId*INDEX_YAW_RADIANS),c=Math.cos(angle),s=Math.sin(angle);
        return new Basis(new Vec3(horizontal.x()*c+horizontal.z()*s,0,horizontal.z()*c-horizontal.x()*s), new Vec3(0, 1, 0));
    }

    /** 4867A0 held Turn and 486D50 Find entry construct a projected up via
     * two crosses. Exact vertical/zero inputs stay degenerate, not invented. */
    public static Basis target(Vec3 targetDelta) {
        Vec3 forward = normalize(targetDelta);
        Vec3 right = normalize(new Vec3(0, 1, 0).cross(forward));
        return new Basis(forward, normalize(forward.cross(right)));
    }

    /** BF51D0 converts its raw rows to a quaternion (CA58DC). BF52D0
     * multiplies an axis quaternion then CA4C5C rebuilds ALL three rows. This
     * is not Rodrigues on a potentially non-orthogonal retained secondary.
     * No quaternion normalization or post-rebuild right re-normalization. */
    public static Basis rolled(Basis basis, double sourceRadians) {
        Vec3 f=reflect(basis.forward()),u=reflect(basis.secondary()),r=reflect(basis.right());
        double[][] m={{r.x(),r.y(),r.z()},{u.x(),u.y(),u.z()},{f.x(),f.y(),f.z()}};
        double[] q=new double[4];double trace=m[0][0]+m[1][1]+m[2][2];
        if(trace>0) {
            double w=Math.sqrt(trace+1)*.5,inv=.25/w;
            q[0]=(float)((m[1][2]-m[2][1])*inv);q[1]=(float)((m[2][0]-m[0][2])*inv);
            q[2]=(float)((m[0][1]-m[1][0])*inv);q[3]=(float)w;
        }else {
            int i=0;if(m[1][1]>m[0][0])i=1;if(m[2][2]>m[i][i])i=2;
            int j=(i+1)%3,k=(j+1)%3;double component=Math.sqrt(1+m[i][i]-m[j][j]-m[k][k])*.5,inv=.25/component;
            q[i]=(float)component;q[j]=(float)((m[i][j]+m[j][i])*inv);q[k]=(float)((m[i][k]+m[k][i])*inv);
            q[3]=(float)((m[j][k]-m[k][j])*inv);
        }
        Vec3 axis=normalize(f);double sin=Math.sin((float)sourceRadians*.5);
        double ax=(float)(axis.x()*sin),ay=(float)(axis.y()*sin),az=(float)(axis.z()*sin),aw=(float)Math.cos((float)sourceRadians*.5);
        double x=(float)(aw*q[0]+ax*q[3]+ay*q[2]-az*q[1]);
        double y=(float)(aw*q[1]-ax*q[2]+ay*q[3]+az*q[0]);
        double z=(float)(aw*q[2]+ax*q[1]-ay*q[0]+az*q[3]);
        double w=(float)(aw*q[3]-ax*q[0]-ay*q[1]-az*q[2]);
        Vec3 resultR=new Vec3((float)(1-2*y*y-2*z*z),(float)(2*x*y+2*w*z),(float)(2*x*z-2*w*y));
        Vec3 resultU=new Vec3((float)(2*x*y-2*w*z),(float)(1-2*x*x-2*z*z),(float)(2*y*z+2*w*x));
        Vec3 resultF=new Vec3((float)(2*x*z+2*w*y),(float)(2*y*z-2*w*x),(float)(1-2*x*x-2*y*y));
        return new Basis(reflect(resultF),reflect(resultU),reflect(resultR));
    }
    private static Vec3 reflect(Vec3 v){return new Vec3(-v.x(),v.y(),v.z());}

    static Vec3 rotate(Vec3 vector, Vec3 unitAxis, double radians) {
        double c = Math.cos(radians), s = Math.sin(radians);
        return vector.scale(c).add(unitAxis.cross(vector).scale(s))
                .add(unitAxis.scale(unitAxis.dot(vector) * (1 - c)));
    }
    private static Vec3 normalize(Vec3 vector) {
        return vector.length()<1E-4?Vec3.ZERO:vector.normalize();
    }
    public record Approach(Vec3 forward, Vec3 secondary, double accumulatedRadians) {}
    public static Approach approach(Vec3 currentDirection, Vec3 delta, double accumulated,
                                    double threshold, double add) {
        Vec3 current=normalize(currentDirection);
        if(delta==null||delta.lengthSqr()<=1E-12)return new Approach(current,null,accumulated);
        Vec3 desired=normalize(delta);
        double angle=Math.acos(Math.clamp(current.dot(desired),-1,1));
        if(angle<=threshold)return new Approach(current,null,accumulated-add);
        Vec3 axis=normalize(current.cross(desired));
        double next=accumulated+add;
        return new Approach(rotate(current,axis,next),axis.scale(-1),next);
    }
}
