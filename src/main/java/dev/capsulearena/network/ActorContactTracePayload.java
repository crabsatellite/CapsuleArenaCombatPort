package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.combat.ActorContactKey;

/** Immutable MC trace event; synchronized last-value counters may coalesce.
 * Geometry/path are snapshots of the existing authoritative trace producer. */
public record ActorContactTracePayload(dev.capsulearena.combat.ActorShotKey shotKey,ActorContactKey contactKey,Vec3 start,Vec3 end,String path) implements CustomPacketPayload {
    public ActorContactTracePayload {
        if(shotKey==null||path==null||start==null||end==null||!Double.isFinite(start.x+start.y+start.z+end.x+end.y+end.z))
            throw new IllegalArgumentException("invalid MC actor trace event");
        if(contactKey!=null&&(!contactKey.actorUuid().equals(shotKey.actorUuid())||contactKey.weaponId()!=shotKey.weaponId()))
            throw new IllegalArgumentException("trace attempt/contact producer identity differs");
    }
    public ActorContactTracePayload(ActorContactKey key,Vec3 start,Vec3 end,String path){this(new dev.capsulearena.combat.ActorShotKey(key.actorUuid(),key.ordinal(),key.weaponId()),key,start,end,path);}
    public static final Type<ActorContactTracePayload> TYPE=new Type<>(ResourceLocation.parse("capsulearena:actor_contact_trace"));
    public static final StreamCodec<RegistryFriendlyByteBuf,ActorContactTracePayload> STREAM_CODEC=StreamCodec.of(
        (b,p)->{b.writeUUID(p.shotKey.actorUuid());b.writeVarLong(p.shotKey.ordinal());b.writeVarInt(p.shotKey.weaponId());ActorContactKeyCodec.write(b,p.contactKey);b.writeDouble(p.start.x);b.writeDouble(p.start.y);b.writeDouble(p.start.z);
            b.writeDouble(p.end.x);b.writeDouble(p.end.y);b.writeDouble(p.end.z);b.writeUtf(p.path,512);},
        b->new ActorContactTracePayload(new dev.capsulearena.combat.ActorShotKey(b.readUUID(),b.readVarLong(),b.readVarInt()),ActorContactKeyCodec.read(b),new Vec3(b.readDouble(),b.readDouble(),b.readDouble()),
            new Vec3(b.readDouble(),b.readDouble(),b.readDouble()),b.readUtf(512)));
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
