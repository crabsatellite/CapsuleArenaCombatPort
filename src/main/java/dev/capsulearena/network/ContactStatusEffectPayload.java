package dev.capsulearena.network;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** One accepted victim status application, even when its gameplay state expires in the same tick. */
public record ContactStatusEffectPayload(int victimId, UUID victimUuid, String form,
        int statusId, long gameTick) implements CustomPacketPayload {
    public ContactStatusEffectPayload {
        if (victimId < 0 || victimUuid == null || form == null || form.isBlank() || statusId <= 0 || gameTick < 0)
            throw new IllegalArgumentException("invalid contact status effect");
    }

    public static final Type<ContactStatusEffectPayload> TYPE =
            new Type<>(ResourceLocation.parse("capsulearena:contact_status_effect"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ContactStatusEffectPayload> STREAM_CODEC =
            StreamCodec.of((buffer, value) -> {
                buffer.writeVarInt(value.victimId);
                buffer.writeUUID(value.victimUuid);
                buffer.writeUtf(value.form, 32);
                buffer.writeVarInt(value.statusId);
                buffer.writeVarLong(value.gameTick);
            }, buffer -> new ContactStatusEffectPayload(buffer.readVarInt(), buffer.readUUID(),
                    buffer.readUtf(32), buffer.readVarInt(), buffer.readVarLong()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
