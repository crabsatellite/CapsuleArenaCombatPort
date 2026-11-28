package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

/** MC request identity prevents foreign entity, stale round, and ABA bank replay. */
public record TagSelectPayload(UUID request, UUID authority, UUID entity, long revision,
                               int expectedActive, int target) implements CustomPacketPayload {
    public static final Type<TagSelectPayload> TYPE=new Type<>(ResourceLocation.parse("capsulearena:tag_select"));
    public static final StreamCodec<RegistryFriendlyByteBuf,TagSelectPayload> STREAM_CODEC=StreamCodec.of((b,p)->{
        b.writeUUID(p.request);b.writeUUID(p.authority);b.writeUUID(p.entity);b.writeLong(p.revision);
        b.writeInt(p.expectedActive);b.writeInt(p.target);
    },b->new TagSelectPayload(b.readUUID(),b.readUUID(),b.readUUID(),b.readLong(),b.readInt(),b.readInt()));
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
