package dev.capsulearena.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import dev.capsulearena.client.SourceReactionClientRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** HEAD also runs on Netty before PacketUtils resubmits. Count only main. */
@Mixin(ClientPacketListener.class)
public abstract class ReactionRouteClientListenerMixin {
    @Inject(method="handleLogin",at=@At("HEAD"))
    private void capsulearena$beginLogin(ClientboundLoginPacket packet,CallbackInfo ci){begin();}
    @Inject(method="handleRespawn",at=@At("HEAD"))
    private void capsulearena$beginRespawn(ClientboundRespawnPacket packet,CallbackInfo ci){begin();}
    @Inject(method="handleLogin",at=@At("RETURN"))
    private void capsulearena$finishLogin(ClientboundLoginPacket packet,CallbackInfo ci){finish();}
    @Inject(method="handleRespawn",at=@At("RETURN"))
    private void capsulearena$finishRespawn(ClientboundRespawnPacket packet,CallbackInfo ci){finish();}
    @org.spongepowered.asm.mixin.Unique private void begin(){if(Minecraft.getInstance().isSameThread())SourceReactionClientRuntime.beginTransition(((ClientPacketListener)(Object)this).getConnection());}
    @org.spongepowered.asm.mixin.Unique private void finish(){if(Minecraft.getInstance().isSameThread())SourceReactionClientRuntime.finishTransition(((ClientPacketListener)(Object)this).getConnection());}
}
