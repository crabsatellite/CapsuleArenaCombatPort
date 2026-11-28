package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

/** One authoritative CFunnel target-initialization event, not an attack-point
 * or spatial sound. Dispatch clocks are provenance, never playback delays. */
public record FunnelInitializationSoundPayload(int ownerId, UUID ownerUuid,
        int targetId, UUID targetUuid, int actorId, UUID actorUuid, int weaponId,
        long sequence, long serverTick, long serverDispatchNanos) implements CustomPacketPayload {
    public FunnelInitializationSoundPayload {
        if(ownerId<0||targetId<0||actorId<0||weaponId<=0||sequence<=0||serverTick<0
                ||ownerUuid==null||targetUuid==null||actorUuid==null)
            throw new IllegalArgumentException("invalid funnel initialization sound");
    }
    public boolean addresses(int controlledId,UUID controlledUuid) {
        return controlledId==ownerId&&ownerUuid.equals(controlledUuid)
                ||controlledId==targetId&&targetUuid.equals(controlledUuid);
    }
    public static final Type<FunnelInitializationSoundPayload> TYPE=
            new Type<>(ResourceLocation.parse("capsulearena:funnel_initialization_sound"));
    public static final StreamCodec<RegistryFriendlyByteBuf,FunnelInitializationSoundPayload> STREAM_CODEC=
            StreamCodec.of((b,v)->{
                b.writeVarInt(v.ownerId);b.writeUUID(v.ownerUuid);b.writeVarInt(v.targetId);b.writeUUID(v.targetUuid);
                b.writeVarInt(v.actorId);b.writeUUID(v.actorUuid);b.writeVarInt(v.weaponId);
                b.writeVarLong(v.sequence);b.writeVarLong(v.serverTick);b.writeLong(v.serverDispatchNanos);
            },b->new FunnelInitializationSoundPayload(b.readVarInt(),b.readUUID(),b.readVarInt(),b.readUUID(),
                    b.readVarInt(),b.readUUID(),b.readVarInt(),b.readVarLong(),b.readVarLong(),b.readLong()));
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
