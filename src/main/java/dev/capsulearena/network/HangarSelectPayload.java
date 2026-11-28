package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

/** MC creative test-drive adapter, never a native inventory ownership assertion. */
public record HangarSelectPayload(UUID request, int unitId) implements CustomPacketPayload {
    public static final Type<HangarSelectPayload> TYPE = new Type<>(ResourceLocation.parse("capsulearena:hangar_select"));
    public static final StreamCodec<RegistryFriendlyByteBuf,HangarSelectPayload> STREAM_CODEC = StreamCodec.of(
            (buf,p) -> {buf.writeUUID(p.request);buf.writeVarInt(p.unitId);}, buf -> new HangarSelectPayload(buf.readUUID(),buf.readVarInt()));
    @Override public Type<? extends CustomPacketPayload> type() {return TYPE;}
}
