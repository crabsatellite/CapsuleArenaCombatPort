package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.CapsuleArena;

/** Test-only request that prepares a live integrated-server mech for bare-metal input E2E. */
public record BareMetalTestControlPayload(String unitId, int generation) implements CustomPacketPayload {
    private static final java.util.concurrent.atomic.AtomicInteger NEXT_GENERATION=new java.util.concurrent.atomic.AtomicInteger();
    public BareMetalTestControlPayload(String unitId) { this(unitId,NEXT_GENERATION.incrementAndGet()); }
    public static final Type<BareMetalTestControlPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "bare_metal_test_control"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BareMetalTestControlPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8.cast(),
                    BareMetalTestControlPayload::unitId,
                    ByteBufCodecs.VAR_INT.cast(),
                    BareMetalTestControlPayload::generation,
                    BareMetalTestControlPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
