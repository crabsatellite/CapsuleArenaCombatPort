package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

/** MC adapter intent; clients cannot supply banks, anchors, scores or winners. */
public record RoomActionPayload(UUID request, UUID room, long revision, Action action, int value, int team) implements CustomPacketPayload {
    public enum Action { OPEN, CREATE, JOIN, SELECT, TEAM, READY, START, REPLAY, LEAVE, SELECT_BANK, SELECT_SHIP, REMOVE_LAST_BANK, AI_DIFFICULTY }
    public static final UUID NONE=new UUID(0,0);
    public static final Type<RoomActionPayload> TYPE=new Type<>(ResourceLocation.parse("capsulearena:room_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf,RoomActionPayload> STREAM_CODEC=StreamCodec.of(
            (b,p) -> { b.writeUUID(p.request); b.writeUUID(p.room); b.writeLong(p.revision); b.writeEnum(p.action); b.writeVarInt(p.value); b.writeVarInt(p.team); },
            b -> new RoomActionPayload(b.readUUID(),b.readUUID(),b.readLong(),b.readEnum(Action.class),b.readVarInt(),b.readVarInt()));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
