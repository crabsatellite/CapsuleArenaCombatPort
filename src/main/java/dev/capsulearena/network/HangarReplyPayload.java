package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

public record HangarReplyPayload(UUID request,int unitId,int status,int entityId) implements CustomPacketPayload {
    public static final Type<HangarReplyPayload> TYPE = new Type<>(ResourceLocation.parse("capsulearena:hangar_reply"));
    public static final StreamCodec<RegistryFriendlyByteBuf,HangarReplyPayload> STREAM_CODEC = StreamCodec.of(
            (buf,p) -> {buf.writeUUID(p.request);buf.writeVarInt(p.unitId);buf.writeVarInt(p.status);buf.writeVarInt(p.entityId);},
            buf -> new HangarReplyPayload(buf.readUUID(),buf.readVarInt(),buf.readVarInt(),buf.readVarInt()));
    @Override public Type<? extends CustomPacketPayload> type() {return TYPE;}
}
