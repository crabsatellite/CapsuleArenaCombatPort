package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Synchronizes Feature 40 phase-evade activation/expiration and triggers its
 * entry/exit world effect on tracking clients without consuming SynchedEntityData slots.
 */
public record PhaseEvadeStatePayload(int actorId, boolean active, boolean spawnEffect)
        implements CustomPacketPayload {
    public static final Type<PhaseEvadeStatePayload> TYPE =
            new Type<>(ResourceLocation.parse("capsulearena:phase_evade_state"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PhaseEvadeStatePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, value) -> {
                        buf.writeVarInt(value.actorId);
                        buf.writeBoolean(value.active);
                        buf.writeBoolean(value.spawnEffect);
                    },
                    buf -> new PhaseEvadeStatePayload(
                            buf.readVarInt(),
                            buf.readBoolean(),
                            buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
