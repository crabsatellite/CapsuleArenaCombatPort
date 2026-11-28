package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.CapsuleArena;

/** Test-only request for a live integrated-server special-attack fixture. */
public record BareMetalCombatFixturePayload(String unitId, String fixture, int generation)
        implements CustomPacketPayload {
    private static final java.util.concurrent.atomic.AtomicInteger NEXT_GENERATION =
            new java.util.concurrent.atomic.AtomicInteger();

    public BareMetalCombatFixturePayload(String unitId, String fixture) {
        this(unitId, fixture, NEXT_GENERATION.incrementAndGet());
    }
    public static final Type<BareMetalCombatFixturePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "bare_metal_combat_fixture"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BareMetalCombatFixturePayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.STRING_UTF8.cast(),
                    BareMetalCombatFixturePayload::unitId,
                    ByteBufCodecs.STRING_UTF8.cast(),
                    BareMetalCombatFixturePayload::fixture,
                    ByteBufCodecs.VAR_INT.cast(),
                    BareMetalCombatFixturePayload::generation,
                    BareMetalCombatFixturePayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
