package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.CapsuleArena;

/** Press edge for original source action 8 / physical Left Ctrl item shortcut. */
public record CombatItemUsePayload() implements CustomPacketPayload {
    public static final Type<CombatItemUsePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "combat_item_use"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CombatItemUsePayload> STREAM_CODEC =
            StreamCodec.unit(new CombatItemUsePayload());

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
