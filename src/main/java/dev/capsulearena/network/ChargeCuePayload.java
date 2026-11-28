package dev.capsulearena.network;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * One charge cue of a unit: a stage's start (its sound for the pilot) or a
 * reached stage (its one-time effect for everyone, its sound for the pilot).
 * The attached start effect itself follows the unit's synchronized state.
 */
public record ChargeCuePayload(int actorId, UUID actorUuid, long sequence, boolean reached, int record)
        implements CustomPacketPayload {
    public ChargeCuePayload {
        if (actorId < 0 || actorUuid == null || sequence <= 0 || record <= 0)
            throw new IllegalArgumentException("invalid charge cue");
    }

    public static final Type<ChargeCuePayload> TYPE =
            new Type<>(ResourceLocation.parse("capsulearena:charge_cue"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ChargeCuePayload> STREAM_CODEC = StreamCodec.of(
            (buffer, value) -> {
                buffer.writeVarInt(value.actorId);
                buffer.writeUUID(value.actorUuid);
                buffer.writeVarLong(value.sequence);
                buffer.writeBoolean(value.reached);
                buffer.writeVarInt(value.record);
            },
            buffer -> new ChargeCuePayload(buffer.readVarInt(), buffer.readUUID(), buffer.readVarLong(),
                    buffer.readBoolean(), buffer.readVarInt()));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
