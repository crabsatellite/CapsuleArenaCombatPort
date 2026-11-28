package dev.capsulearena.combat;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;

/** Literal BF51D0 -> BF4FE0 -> BEB930 ordinary CMissile model basis.
 * Global source positions reflect X; emitted local mesh positions reflect Z.
 * These are different boundaries. Never replace the supplied secondary axis
 * with world-up or orthogonalize it: BF4FE0 consumes BF51D0's stored rows. */
public final class SourceProjectileOrientation {
    public static final float MODEL_Y_ROTATION = Float.intBitsToFloat(0x40490FDB);
    private SourceProjectileOrientation() {}

    /** 006A7B30: normalize cross(forward, unit scene right). The reflected
     * global right is (-cos(yaw),0,-sin(yaw)); reflection reverses cross order. */
    public static Vec3 cameraSecondary(Vec3 forward,float yawDegrees) {
        double yaw=Math.toRadians(yawDegrees);
        return normalizeBoundary(forward.cross(new Vec3(Math.cos(yaw),0,Math.sin(yaw))));
    }

    /** Column-major matrix for the already Z-reflected ArenaVertexEmitter.
     * Native row-vector order is extraY(pi) * sceneWorld, not sceneWorld * extra.
     * Mesh-Z conjugates that local rotation to -pi. BF51D0 normalizes right only;
     * supplied forward/up stay literal (even when not mutually perpendicular). */
    public static float[] ordinaryModelMatrix(Vec3 forward,Vec3 secondary,float scale) {
        Vec3 right=normalizeBoundary(secondary.cross(forward));
        return sceneModelMatrix(right.scale(-1),forward,secondary,scale);
    }

    /** CFang BF52D0's rebuilt right row is literal and may not equal the
     * normalized cross of its other rows. Ordinary missiles still use BF51D0. */
    public static float[] sceneModelMatrix(Vec3 reflectedSceneRight,Vec3 forward,Vec3 secondary,float scale) {
        Vec3 baseX=reflectedSceneRight,baseZ=forward.scale(-1);
        float c=(float)Math.cos(MODEL_Y_ROTATION),s=(float)Math.sin(MODEL_Y_ROTATION);
        Vec3 x=baseX.scale(c).add(baseZ.scale(s)).scale(scale);
        Vec3 y=secondary.scale(scale);
        Vec3 z=baseX.scale(-s).add(baseZ.scale(c)).scale(scale);
        return new float[]{(float)x.x(),(float)x.y(),(float)x.z(),0,
                (float)y.x(),(float)y.y(),(float)y.z(),0,
                (float)z.x(),(float)z.y(),(float)z.z(),0,0,0,0,1};
    }

    /** 6524E0/64B960 impact CEffect has no mesh-Z reflection or model PI.
     * Preserve the supplied scene forward/up; global reflection negates cross. */
    public static Vec3[] freeEffectBasis(Vec3 forward,Vec3 secondary) {
        return new Vec3[]{normalizeBoundary(secondary.cross(forward)).scale(-1),secondary,forward};
    }

    // Existing MC normalization boundary; native degenerate/zero math remains
    // explicitly unverified. It is not a guessed world-up or right fallback.
    private static Vec3 normalizeBoundary(Vec3 value) {
        return value.length()<1e-4?Vec3.ZERO:value.normalize();
    }
}
