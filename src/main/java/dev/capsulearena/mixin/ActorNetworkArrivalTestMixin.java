package dev.capsulearena.mixin;

import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observe transport delivery before PacketUtils/NeoForge main-thread handoff.
 * Does not replace, reschedule, cancel or mutate any incoming packet. */
@Mixin(Connection.class)
public abstract class ActorNetworkArrivalTestMixin {
    @Inject(method="channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V",at=@At("HEAD"))
    private void capsulearena$observeActorArrival(ChannelHandlerContext context, Packet<?> packet, CallbackInfo ci) {
        if(Boolean.getBoolean("capsulearena.tests.enabled")){
            dev.capsulearena.test.ArenaActorPacketClientTrace.networkPacket(packet,System.nanoTime());
            dev.capsulearena.test.ArenaMeleeTimingClientTrace.networkPacket(packet,System.nanoTime());
        }
    }
}
