package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedScriptSession.Vector;
import dev.capsulearena.combat.SourceRangedScriptSession.Orientation;
import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;

/** The same DirectX-Z reflection and isotropic world scale as the renderer.
 * Positions use an owner-relative affine anchor to retain native-sized float
 * precision anywhere in a large Minecraft world. Direction/cross arithmetic
 * executes in source coordinates, never in the reflected MC coordinate frame. */
public final class SourceRangedScriptSceneAdapter {
    private SourceRangedScriptSceneAdapter() {}
    public static final class OrientationUnavailableException extends IllegalArgumentException {
        public OrientationUnavailableException(String message){super(message);}
    }
    public static Vector point(Vec3 relative,double sourceUnitsPerBlock) {
        scale(sourceUnitsPerBlock);
        return new Vector((float)(relative.x()*sourceUnitsPerBlock),(float)(relative.y()*sourceUnitsPerBlock),
                (float)(-relative.z()*sourceUnitsPerBlock));
    }
    public static Vector direction(Vec3 direction) {
        return new Vector((float)direction.x(),(float)direction.y(),(float)-direction.z());
    }
    public static Vec3 point(Vector source,double sourceUnitsPerBlock) {
        scale(sourceUnitsPerBlock);return new Vec3(source.x()/sourceUnitsPerBlock,source.y()/sourceUnitsPerBlock,-source.z()/sourceUnitsPerBlock);
    }
    public static Vec3 direction(Vector source) {return new Vec3(source.x(),source.y(),-source.z());}
    /** A889D0/A89510/BF5540 copy the actual complete orientation. Preserve all
     * three supplied camera axes, including vertical/rolled cameras. Do not
     * reconstruct the missing right vector or mutate the camera itself. */
    public static Orientation orientation(Vec3 relativePosition,Vec3 mcRight,Vec3 mcUp,Vec3 mcForward,double scale) {
        scale(scale);
        if(!finite(relativePosition)||!SourceFunnelCreatorAim.validCameraBasis(mcForward,mcRight,mcUp))
            throw new OrientationUnavailableException("complete finite render-camera orientation required");
        return new Orientation(point(relativePosition,scale),direction(mcRight),direction(mcUp),direction(mcForward));
    }
    /** Explicit roll-free NPC/declared-scene adapter, not a player camera getter. */
    public static Orientation orientation(Vec3 relativePosition,Vec3 mcDirection,double scale) {
        var forward=new Vec3(mcDirection.x(),mcDirection.y(),-mcDirection.z()).normalize();
        var right=new Vec3(0,1,0).cross(forward);
        if(right.lengthSqr()<1e-12)throw new OrientationUnavailableException("vertical source camera needs actual roll/right carrier");
        right=right.normalize();var up=forward.cross(right).normalize();
        return new Orientation(point(relativePosition,scale),new Vector((float)right.x(),(float)right.y(),(float)right.z()),
                new Vector((float)up.x(),(float)up.y(),(float)up.z()),new Vector((float)forward.x(),(float)forward.y(),(float)forward.z()));
    }
    private static boolean finite(Vec3 v){return v!=null&&Double.isFinite(v.x())&&Double.isFinite(v.y())&&Double.isFinite(v.z());}
    private static void scale(double scale) {if(!Double.isFinite(scale)||scale<=0)throw new IllegalArgumentException("invalid source world scale");}
}
