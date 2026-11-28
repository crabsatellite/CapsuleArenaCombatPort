package dev.capsulearena.client.camera;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Explicit voxel focus-to-eye adapter; native OBB/terrain scene equivalence remains open. */
public final class ArenaCameraCollisionAdapter {
    private ArenaCameraCollisionAdapter() {}
    public record Contact(Vec3 position,float pushRaw) {}
    public static Contact clip(Level level,Entity entity,Vec3 focus,Vec3 eye,Vec3 towardFocus,float sourceUnitsPerBlock) {
        var hit=level.clip(new ClipContext(focus,eye,ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,entity));
        if(hit.getType()==HitResult.Type.MISS)return new Contact(eye,0);
        float margin=hit.getDirection()==Direction.UP?10f:0;
        return new Contact(hit.getLocation().add(towardFocus.scale(margin/sourceUnitsPerBlock)),
                (float)(hit.getLocation().distanceTo(eye)*sourceUnitsPerBlock)+margin);
    }
}
