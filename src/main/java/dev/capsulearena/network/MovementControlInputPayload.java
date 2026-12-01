package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.CapsuleArena;

/** Change-driven sampled movement. First direction is consumed once, not latched. */
public record MovementControlInputPayload(
        boolean jumpHeld, boolean jumpEdge, boolean boostHeld, boolean dashHeld,
        boolean diveHeld, int direction, int firstDirection,
        dev.capsulearena.movement.SourceJumpGaugeFrame jumpGauge,
        dev.capsulearena.movement.OrdinaryJumpDisplaySnapshot jumpDisplay)
        implements CustomPacketPayload {
    public MovementControlInputPayload {
        if (direction < 0 || direction > 8 || firstDirection < 0 || firstDirection > 8)
            throw new IllegalArgumentException("Invalid sampled movement directions");
        java.util.Objects.requireNonNull(jumpGauge);
        java.util.Objects.requireNonNull(jumpDisplay);
    }
    public MovementControlInputPayload(boolean jumpHeld,boolean jumpEdge,boolean boostHeld,
            boolean dashHeld,boolean diveHeld,int direction,int firstDirection,
            dev.capsulearena.movement.SourceJumpGaugeFrame jumpGauge){
        this(jumpHeld,jumpEdge,boostHeld,dashHeld,diveHeld,direction,firstDirection,jumpGauge,
                dev.capsulearena.movement.OrdinaryJumpDisplaySnapshot.unavailable());
    }
    public MovementControlInputPayload(boolean jumpHeld,boolean jumpEdge,boolean boostHeld,
            boolean dashHeld,boolean diveHeld,int direction,int firstDirection){
        this(jumpHeld,jumpEdge,boostHeld,dashHeld,diveHeld,direction,firstDirection,
                dev.capsulearena.movement.SourceJumpGaugeFrame.unavailable(0));
    }
    public MovementControlInputPayload(boolean jumpHeld, boolean jumpEdge, boolean boostHeld,
                                       boolean dashHeld, boolean diveHeld, int direction) {
        this(jumpHeld, jumpEdge, boostHeld, dashHeld, diveHeld,
                dashHeld && (direction == 3 || direction == 4) ? 0 : direction, direction);
    }
    public static final Type<MovementControlInputPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(CapsuleArena.MODID, "movement_control_input"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MovementControlInputPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override public MovementControlInputPayload decode(RegistryFriendlyByteBuf buffer) {
                    return new MovementControlInputPayload(buffer.readBoolean(), buffer.readBoolean(),
                            buffer.readBoolean(), buffer.readBoolean(), buffer.readBoolean(),
                            buffer.readVarInt(), buffer.readVarInt(),
                            new dev.capsulearena.movement.SourceJumpGaugeFrame(buffer.readVarLong(),
                                    buffer.readUtf(32),buffer.readVarInt(),
                                    buffer.readEnum(dev.capsulearena.movement.SourceJumpGaugeFrame.Phase.class)),
                            dev.capsulearena.movement.OrdinaryJumpDisplaySnapshot.read(buffer));
                }
                @Override public void encode(RegistryFriendlyByteBuf buffer, MovementControlInputPayload input) {
                    buffer.writeBoolean(input.jumpHeld()); buffer.writeBoolean(input.jumpEdge());
                    buffer.writeBoolean(input.boostHeld()); buffer.writeBoolean(input.dashHeld());
                    buffer.writeBoolean(input.diveHeld()); buffer.writeVarInt(input.direction());
                    buffer.writeVarInt(input.firstDirection());
                    buffer.writeVarLong(input.jumpGauge().sample());buffer.writeUtf(input.jumpGauge().unit(),32);
                    buffer.writeVarInt(input.jumpGauge().actionSequence());buffer.writeEnum(input.jumpGauge().phase());
                    input.jumpDisplay().write(buffer);
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
