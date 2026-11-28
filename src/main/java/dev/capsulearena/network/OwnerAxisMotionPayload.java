package dev.capsulearena.network;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import dev.capsulearena.combat.SourceActionTiming;
import dev.capsulearena.combat.SourceOwnerAxisMotionLedger;

/** Reliable source-produced discrete position write for the pilot's vehicle. */
public record OwnerAxisMotionPayload(int actorId, UUID actorUuid, UUID pilotUuid,
                                    SourceOwnerAxisMotionLedger.Event event) implements CustomPacketPayload {
    public OwnerAxisMotionPayload {
        if (actorId < 0 || actorUuid == null || pilotUuid == null || event == null)
            throw new IllegalArgumentException("invalid owner-motion recipient");
    }
    public static final Type<OwnerAxisMotionPayload> TYPE =
            new Type<>(ResourceLocation.parse("capsulearena:owner_axis_motion"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OwnerAxisMotionPayload> STREAM_CODEC =
            StreamCodec.of((b, p) -> {
                b.writeVarInt(p.actorId()); b.writeUUID(p.actorUuid()); b.writeUUID(p.pilotUuid());
                var e = p.event(); var c = e.context(); var m = e.motion(); var d = e.displacement();
                b.writeVarInt(e.generation()); b.writeUtf(c.form(), 128); b.writeVarInt(c.slot()); b.writeUtf(c.token(), 128);
                b.writeVarInt(m.sourceUpdate()); b.writeVarInt(m.frame()); b.writeVarInt(m.ordinal());
                b.writeVarInt(m.type()); b.writeFloat(m.distanceRaw());
                b.writeDouble(d.x()); b.writeDouble(d.y()); b.writeDouble(d.z()); b.writeBoolean(e.melee());
                b.writeVarInt(e.targetId()); if (e.targetUuid() != null) b.writeUUID(e.targetUuid());
            }, b -> {
                int actor = b.readVarInt(); UUID actorUuid = b.readUUID(), pilot = b.readUUID();
                int generation = b.readVarInt();
                var context = new SourceOwnerAxisMotionLedger.Context(b.readUtf(128), b.readVarInt(), b.readUtf(128));
                var motion = new SourceActionTiming.Motion(b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readFloat());
                var displacement = new SourceOwnerAxisMotionLedger.Displacement(b.readDouble(), b.readDouble(), b.readDouble());
                boolean melee = b.readBoolean(); int target = b.readVarInt();
                UUID targetUuid = target >= 0 ? b.readUUID() : null;
                return new OwnerAxisMotionPayload(actor, actorUuid, pilot,
                        new SourceOwnerAxisMotionLedger.Event(generation, context, motion, displacement, melee, target, targetUuid));
            });
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
