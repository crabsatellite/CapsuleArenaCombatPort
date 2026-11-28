package dev.capsulearena.network;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.CapsuleArena;
/** One accepted source keyboard press edge, not a held/released level. */
public record SniperScopePressPayload() implements CustomPacketPayload {
    public static final Type<SniperScopePressPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID,"sniper_scope_press"));
    public static final StreamCodec<RegistryFriendlyByteBuf,SniperScopePressPayload> STREAM_CODEC=StreamCodec.unit(new SniperScopePressPayload());
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
