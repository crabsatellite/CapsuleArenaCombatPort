package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** The custom-option critical's effect at its victim. The offsets (source units, 0x4088B0) are the
 * attacker's own; other viewers draw theirs on receipt. */
public record CustomCriticalEffectPayload(int victimId, int attackerId, float sourceOffsetX, float sourceOffsetY) implements CustomPacketPayload {
    public CustomCriticalEffectPayload {
        if (victimId < 0 || attackerId < 0 || !Float.isFinite(sourceOffsetX) || !Float.isFinite(sourceOffsetY))
            throw new IllegalArgumentException("invalid custom critical effect");
    }
    public static final Type<CustomCriticalEffectPayload> TYPE =
            new Type<>(ResourceLocation.parse("capsulearena:custom_critical_effect"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CustomCriticalEffectPayload> STREAM_CODEC =
            StreamCodec.of((b, p) -> { b.writeVarInt(p.victimId); b.writeVarInt(p.attackerId);
                        b.writeFloat(p.sourceOffsetX); b.writeFloat(p.sourceOffsetY); },
                    b -> new CustomCriticalEffectPayload(b.readVarInt(), b.readVarInt(), b.readFloat(), b.readFloat()));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
