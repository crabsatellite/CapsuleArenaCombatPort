package dev.capsulearena.mixin;

import dev.capsulearena.entity.UnitEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** JourneyMap invokes this one minimap renderer from each supported HUD layer. */
@Pseudo
@Mixin(targets = "journeymap.client.event.handlers.HudOverlayHandler", remap = false)
abstract class JourneyMapMinimapMixin {
    @Inject(method = "onRenderOverlay", at = @At("HEAD"), cancellable = true, require = 0)
    private void capsulearena$hideExternalMinimapWhilePiloting(GuiGraphics graphics, CallbackInfo callback) {
        var player = Minecraft.getInstance().player;
        if (player != null && player.getVehicle() instanceof UnitEntity) callback.cancel();
    }
}
