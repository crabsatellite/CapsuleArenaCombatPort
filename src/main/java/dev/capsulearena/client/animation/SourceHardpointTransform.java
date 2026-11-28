package dev.capsulearena.client.animation;

import net.minecraft.world.phys.Vec3;
import dev.capsulearena.client.model.BakedArenaModel;

/** Shared source-model to Minecraft transform used by rendering and GameTest. */
public final class SourceHardpointTransform {
    private SourceHardpointTransform() {}

    /** 699E00 reads named CScene matrix+10: the second row, NOT a guessed
     * local +Z. Translation/model size do not enter this normalized vector. */
    public static Vec3 namedLaunchDirection(float[] tm, float entityYaw) {
        var value=dev.capsulearena.combat.SourceRangedAimRuntime.namedNodeDirection(tm,entityYaw);
        return new Vec3(value.x(),value.y(),value.z());
    }

    /** Convert one DirectX row-major source bone transform to Minecraft world space. */
    public static Vec3 worldPosition(float[] worldTm, float modelScale,
                                     float entityYaw, float floorMinY,
                                     Vec3 entityPosition) {
        if (worldTm == null || worldTm.length < 16) {
            throw new IllegalArgumentException("source hardpoint requires a 4x4 world matrix");
        }
        Vec3 origin = entityPosition != null ? entityPosition : Vec3.ZERO;
        double yawRadians = Math.toRadians(-entityYaw);
        double cosYaw = Math.cos(yawRadians);
        double sinYaw = Math.sin(yawRadians);
        double sourceX = worldTm[12] * modelScale;
        double sourceY = (worldTm[13] - floorMinY) * modelScale;
        double sourceZ = -worldTm[14] * modelScale;
        double worldX = sourceX * cosYaw + sourceZ * sinYaw;
        double worldZ = -sourceX * sinYaw + sourceZ * cosYaw;
        return origin.add(worldX, sourceY, worldZ);
    }

}
