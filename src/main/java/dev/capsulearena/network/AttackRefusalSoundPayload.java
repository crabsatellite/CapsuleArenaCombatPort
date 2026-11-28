package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** An attack command's admission refused it with a sound (SourceAttackRefusal); sent only to the
 * client controlling the unit, the original's local player. */
public record AttackRefusalSoundPayload(int unitId, boolean empty, boolean freshSample) implements CustomPacketPayload {
    public AttackRefusalSoundPayload {
        if (unitId < 0) throw new IllegalArgumentException("invalid attack refusal unit");
    }
    public static final Type<AttackRefusalSoundPayload> TYPE =
            new Type<>(ResourceLocation.parse("capsulearena:attack_refusal_sound"));
    public static final StreamCodec<RegistryFriendlyByteBuf, AttackRefusalSoundPayload> STREAM_CODEC =
            StreamCodec.of((b, v) -> { b.writeVarInt(v.unitId); b.writeBoolean(v.empty); b.writeBoolean(v.freshSample); },
                    b -> new AttackRefusalSoundPayload(b.readVarInt(), b.readBoolean(), b.readBoolean()));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
