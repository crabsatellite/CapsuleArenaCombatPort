package dev.capsulearena.mixin;

import dev.capsulearena.entity.UnitEntity;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A unit's water splashes and sound are the source presentation's
 * ({@code SourceWaterPresentation}); Minecraft's own splash particles and sound, for the unit
 * or its pilot touching water, would layer a second splash over it. */
@Mixin(Entity.class)
abstract class UnitWaterSplashMixin {
    @Inject(method = "doWaterSplashEffect", at = @At("HEAD"), cancellable = true)
    private void capsulearena$sourceSplashOnly(CallbackInfo callback) {
        Entity self = (Entity) (Object) this;
        if (self instanceof UnitEntity || self.getVehicle() instanceof UnitEntity) callback.cancel();
    }
}
