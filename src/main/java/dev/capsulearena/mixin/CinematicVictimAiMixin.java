package dev.capsulearena.mixin;

import net.minecraft.world.entity.Mob;
import dev.capsulearena.combat.CinematicTargetMotionControl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mob.class)
public abstract class CinematicVictimAiMixin {
    @Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true)
    private void capsulearena$controlledVictimCannotRunAi(CallbackInfo ci) {
        if (CinematicTargetMotionControl.active((Mob) (Object) this)) ci.cancel();
    }
}
