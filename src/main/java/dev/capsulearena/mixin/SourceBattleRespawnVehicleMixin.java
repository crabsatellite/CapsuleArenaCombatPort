package dev.capsulearena.mixin;

import dev.capsulearena.entity.UnitEntity;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class SourceBattleRespawnVehicleMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleMoveVehicle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getX()D", ordinal = 0), cancellable = true)
    private void capsulearena$checkRespawnAnchor(ServerboundMoveVehiclePacket movement, CallbackInfo callback) {
        if (player.getRootVehicle() instanceof UnitEntity unit
                && !unit.acceptsSourceBattleRespawnVehicleMove(player, movement.getX(), movement.getY(), movement.getZ()))
            callback.cancel();
    }
}
