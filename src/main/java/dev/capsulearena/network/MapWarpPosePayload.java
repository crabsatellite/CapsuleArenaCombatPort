package dev.capsulearena.network;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** Immediate pose for a local pilot whose vehicle has completed a map warp. */
public record MapWarpPosePayload(int actorId, UUID actorUuid, Vec3 position, float yaw, float pitch)
        implements CustomPacketPayload {
    public static final Type<MapWarpPosePayload> TYPE = new Type<>(ResourceLocation.parse("capsulearena:map_warp_pose"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MapWarpPosePayload> STREAM_CODEC = StreamCodec.of(
            (buffer, value) -> {
                buffer.writeVarInt(value.actorId());
                buffer.writeUUID(value.actorUuid());
                buffer.writeDouble(value.position().x);
                buffer.writeDouble(value.position().y);
                buffer.writeDouble(value.position().z);
                buffer.writeFloat(value.yaw());
                buffer.writeFloat(value.pitch());
            },
            buffer -> new MapWarpPosePayload(buffer.readVarInt(), buffer.readUUID(),
                    new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                    buffer.readFloat(), buffer.readFloat()));

    public MapWarpPosePayload {
        if (actorId < 0 || actorUuid == null || position == null
                || !Double.isFinite(position.x) || !Double.isFinite(position.y) || !Double.isFinite(position.z)
                || !Float.isFinite(yaw) || !Float.isFinite(pitch) || Math.abs(pitch) > 90)
            throw new IllegalArgumentException("invalid map warp pose");
    }

    @Override public Type<MapWarpPosePayload> type() { return TYPE; }
}
