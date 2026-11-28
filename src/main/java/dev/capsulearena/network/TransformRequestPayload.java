package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.CapsuleArena;

/** Client-to-server edge-triggered request for the original original R transform input. */
public record TransformRequestPayload() implements CustomPacketPayload {
    public static final Type<TransformRequestPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "transform_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TransformRequestPayload> STREAM_CODEC =
            StreamCodec.unit(new TransformRequestPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
