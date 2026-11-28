package dev.capsulearena.mixin;

import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import dev.capsulearena.network.SourceReactionRoutes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the deepest send overload; accepted inbound delivery, not HEAD. */
@Mixin(Connection.class)
public abstract class ReactionRouteConnectionMixin {
    @Inject(method="send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;Z)V",at=@At("HEAD"))
    private void capsulearena$reactionOutbound(Packet<?> packet,PacketSendListener listener,boolean flush,CallbackInfo ci){
        SourceReactionRoutes.outbound((Connection)(Object)this,packet);
    }
    @ModifyArg(method="channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/network/Connection;genericsFtw(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;)V"),index=0)
    private Packet<?> capsulearena$reactionIngress(Packet<?> packet){return SourceReactionRoutes.inbound((Connection)(Object)this,packet);}
}
