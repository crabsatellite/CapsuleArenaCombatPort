package dev.capsulearena.network;

import dev.capsulearena.CapsuleArena;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Physical auto-lock hold and one directional press, bound to the actor at input time. */
public record PilotAutoLockPayload(int actorId, boolean held, Direction direction) implements CustomPacketPayload {
    /** Native priority when multiple direction keys are pressed in one update. */
    public enum Direction { RIGHT, LEFT, FORWARD, BACK, NONE }

    public static final Type<PilotAutoLockPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "pilot_auto_lock"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PilotAutoLockPayload> STREAM_CODEC =
            StreamCodec.of((buffer, input) -> {
                buffer.writeVarInt(input.actorId());
                buffer.writeBoolean(input.held());
                buffer.writeEnum(input.direction());
            }, buffer -> new PilotAutoLockPayload(buffer.readVarInt(), buffer.readBoolean(),
                    buffer.readEnum(Direction.class)));

    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
