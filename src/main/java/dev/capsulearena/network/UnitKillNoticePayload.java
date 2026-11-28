package dev.capsulearena.network;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
/** To the attacker's pilot: its unit's hit destroyed {@code victimId} (persona HUD kill notices). Nothing in combat reads it. */
public record UnitKillNoticePayload(int attackerId,int victimId) implements CustomPacketPayload {
    public static final Type<UnitKillNoticePayload> TYPE=new Type<>(ResourceLocation.parse("capsulearena:unit_kill_notice"));
    public static final StreamCodec<RegistryFriendlyByteBuf,UnitKillNoticePayload> STREAM_CODEC=StreamCodec.of(
        (b,p)->{b.writeVarInt(p.attackerId);b.writeVarInt(p.victimId);},
        b->new UnitKillNoticePayload(b.readVarInt(),b.readVarInt()));
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
