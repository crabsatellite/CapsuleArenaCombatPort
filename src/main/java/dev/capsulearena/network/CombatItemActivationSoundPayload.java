package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** CItem activation after authoritative release/application, not action-entry audio. */
public record CombatItemActivationSoundPayload(int ownerId, UUID ownerUuid, int itemId, int sequence,
                                               long applicationTick, Vec3 position) implements CustomPacketPayload {
    public CombatItemActivationSoundPayload {
        if (ownerId < 0 || ownerUuid == null || itemId <= 0 || sequence <= 0 || applicationTick < 0 || position == null
                || !Double.isFinite(position.x) || !Double.isFinite(position.y) || !Double.isFinite(position.z))
            throw new IllegalArgumentException("invalid CItem activation audio");
    }
    public static final Type<CombatItemActivationSoundPayload> TYPE =
            new Type<>(ResourceLocation.parse("capsulearena:combat_item_activation_sound"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CombatItemActivationSoundPayload> STREAM_CODEC =
            StreamCodec.of((buffer, value) -> {
                buffer.writeVarInt(value.ownerId); buffer.writeUUID(value.ownerUuid); buffer.writeVarInt(value.itemId);
                buffer.writeVarInt(value.sequence); buffer.writeVarLong(value.applicationTick);
                buffer.writeDouble(value.position.x); buffer.writeDouble(value.position.y); buffer.writeDouble(value.position.z);
            }, buffer -> new CombatItemActivationSoundPayload(buffer.readVarInt(), buffer.readUUID(), buffer.readVarInt(), buffer.readVarInt(),
                    buffer.readVarLong(), new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble())));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
