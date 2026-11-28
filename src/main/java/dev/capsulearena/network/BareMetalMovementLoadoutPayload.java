package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.CapsuleArena;

/** Test-only source custom movement loadout request for integrated-client E2E. */
public record BareMetalMovementLoadoutPayload(String serializedSkillIds)
        implements CustomPacketPayload {
    public static final Type<BareMetalMovementLoadoutPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(
                    CapsuleArena.MODID, "bare_metal_movement_loadout"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BareMetalMovementLoadoutPayload>
            STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8.cast(),
            BareMetalMovementLoadoutPayload::serializedSkillIds,
            BareMetalMovementLoadoutPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
