package dev.capsulearena.network;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;
public record GridSelectPayload(UUID request,UUID authority,UUID entity,long revision,
                                 int sequence,int expectedActive,int target) implements CustomPacketPayload {
    public static final Type<GridSelectPayload> TYPE=new Type<>(ResourceLocation.parse("capsulearena:grid_select"));
    public static final StreamCodec<RegistryFriendlyByteBuf,GridSelectPayload> STREAM_CODEC=StreamCodec.of((b,p)->{
        b.writeUUID(p.request);b.writeUUID(p.authority);b.writeUUID(p.entity);b.writeLong(p.revision);
        b.writeInt(p.sequence);b.writeInt(p.expectedActive);b.writeInt(p.target);
    },b->new GridSelectPayload(b.readUUID(),b.readUUID(),b.readUUID(),b.readLong(),b.readInt(),b.readInt(),b.readInt()));
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
