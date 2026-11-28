package dev.capsulearena.combat;

import dev.capsulearena.client.camera.SourceSpecialCameraScriptVm.VectorValue;
import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;

/** 64B960 -> BF51D0 source free-effect boundary, not a model extra-Y rotation. */
public final class SourceCinematicEffectTransform {
    private SourceCinematicEffectTransform() {}
    public static Vec3 position(VectorValue value){
        float unit=ArenaCombatSpatialAdapter.SOURCE_RANGE_UNITS_PER_BLOCK;
        return new Vec3(-value.x()/unit,value.y()/unit,value.z()/unit);
    }
    public static Vec3[] basis(VectorValue forward,VectorValue up){
        var f=new Vec3(-forward.x(),forward.y(),forward.z());
        var u=new Vec3(-up.x(),up.y(),up.z());
        return SourceProjectileOrientation.freeEffectBasis(f,u);
    }
    /** 6499C0 reads literal forward rows, without normalizing or using scale.
     * Source x87 multiplies/adds before storing each float. Convert units only
     * after that store, not at each intermediate Minecraft operation. */
    public static VectorValue forward(VectorValue position,VectorValue direction,float distance){
        return new VectorValue((float)((double)position.x()+(double)direction.x()*distance),
                (float)((double)position.y()+(double)direction.y()*distance),
                (float)((double)position.z()+(double)direction.z()*distance));
    }
}
