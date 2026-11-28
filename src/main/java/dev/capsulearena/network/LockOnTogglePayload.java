package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.CapsuleArena;

/** Edge-triggered source action 12 / default middle-mouse lock toggle. */
public record LockOnTogglePayload() implements CustomPacketPayload {
    public static final Type<LockOnTogglePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "lock_on_toggle"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LockOnTogglePayload> STREAM_CODEC =
            StreamCodec.unit(new LockOnTogglePayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
