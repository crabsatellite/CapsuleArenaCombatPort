package dev.capsulearena.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.combat.CinematicTargetMotionControl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public abstract class CinematicVictimMovementMixin {
    @Inject(method = "move", at = @At("HEAD"), cancellable = true)
    private void capsulearena$controlledVictimCannotMove(MoverType type, Vec3 movement, CallbackInfo ci) {
        Entity entity = (Entity) (Object) this;
        if (CinematicTargetMotionControl.active(entity)) {
            entity.setDeltaMovement(Vec3.ZERO);
            ci.cancel();
        }
    }
}
