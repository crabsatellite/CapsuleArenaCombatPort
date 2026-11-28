package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** Server-only birth event; does not depend on the destroyed entity remaining tracked. */
public record UnitDestructionPayload(int actorId, UUID actorUuid, int sequence, Vec3 position, float scale,
                                     Vec3 soundPosition, boolean mapDefeat) implements CustomPacketPayload {
    public UnitDestructionPayload {
        if (actorId < 0 || actorUuid == null || sequence <= 0 || !Double.isFinite(position.x) || !Double.isFinite(position.y)
                || !Double.isFinite(position.z) || !Float.isFinite(scale) || scale <= 0)
            throw new IllegalArgumentException("invalid destruction presentation");
        if (soundPosition == null || !Double.isFinite(soundPosition.x) || !Double.isFinite(soundPosition.y) || !Double.isFinite(soundPosition.z))
            throw new IllegalArgumentException("invalid base-node sound position");
    }
    public static final Type<UnitDestructionPayload> TYPE =
            new Type<>(ResourceLocation.parse("capsulearena:unit_destruction"));
    public static final StreamCodec<RegistryFriendlyByteBuf, UnitDestructionPayload> STREAM_CODEC =
            StreamCodec.of((b,p) -> { b.writeVarInt(p.actorId); b.writeUUID(p.actorUuid); b.writeVarInt(p.sequence);
                b.writeDouble(p.position.x); b.writeDouble(p.position.y); b.writeDouble(p.position.z); b.writeFloat(p.scale);
                b.writeDouble(p.soundPosition.x); b.writeDouble(p.soundPosition.y); b.writeDouble(p.soundPosition.z);
                b.writeBoolean(p.mapDefeat); },
                b -> new UnitDestructionPayload(b.readVarInt(), b.readUUID(), b.readVarInt(),
                        new Vec3(b.readDouble(), b.readDouble(), b.readDouble()), b.readFloat(),
                        new Vec3(b.readDouble(), b.readDouble(), b.readDouble()), b.readBoolean()));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
