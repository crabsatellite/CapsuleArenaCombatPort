package dev.capsulearena.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.capsulearena.entity.UnitEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderDispatcher.class)
abstract class PilotedPlayerRenderMixin {
    /** Skip the pilot before an installed player renderer can substitute its own model. */
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private <E extends Entity> void capsulearena$hidePilotedPlayer(E entity, double x, double y, double z,
            float yaw, float partialTick, PoseStack poses, MultiBufferSource buffers, int light,
            CallbackInfo callback) {
        if (entity instanceof Player player && player.getVehicle() instanceof UnitEntity) {
            callback.cancel();
        }
    }
}
