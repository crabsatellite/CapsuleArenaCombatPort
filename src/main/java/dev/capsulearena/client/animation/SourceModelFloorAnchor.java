package dev.capsulearena.client.animation;

import dev.capsulearena.client.model.BakedArenaModel;

/** Where a unit model stands. The original places the model origin
 * (node-space Y 0) on the unit position and measures no floor: landing
 * (0x6D5BB0) writes the model Y as the terrain height, model creation
 * (0x67EC60) adds no translation and COrientation::GetMatrix (0xBF4FE0) uses
 * the position as the world translation. Hidden meshes therefore cannot
 * lift a unit, and an idle pose above its origin hovers as in the original. */
public final class SourceModelFloorAnchor {
    private SourceModelFloorAnchor() { }
    public record Reference(String animation,float sourceFrame,float minimumY,String policy) { }
    public static Reference resolve(BakedArenaModel model,AnimationClip idle) {
        if(model==null)throw new IllegalArgumentException("floor reference requires the actual model");
        return new Reference(idle==null?"":idle.getFilename(),0,0f,"source-model-origin-on-unit-position");
    }
    /** Diagnostic only: the lowest mesh vertex of a pose. Placement never
     * uses it. Source node-vector identity also works for duplicate names. */
    public static float measure(BakedArenaModel model,AnimationBinding binding) {
        if(model==null||binding==null||binding.getModel()!=model)throw new IllegalArgumentException("floor model/binding identity mismatch");
        float minimum=Float.MAX_VALUE;
        for(var bone:model.getMeshBones()){
            var tm=binding.getCorrectedWorldTM(model.sourceIndex(bone));
            if(tm==null)throw new IllegalStateException("missing source node-vector floor transform");
            for(var group:bone.meshGroups)for(int i=0;i<group.positions.length;i+=3){
                float y=group.positions[i]*tm[1]+group.positions[i+1]*tm[5]+group.positions[i+2]*tm[9]+tm[13];
                if(!Float.isFinite(y))throw new IllegalStateException("nonfinite source floor vertex");
                minimum=Math.min(minimum,y);
            }
        }
        return minimum==Float.MAX_VALUE?model.getMinY():minimum;
    }
}
