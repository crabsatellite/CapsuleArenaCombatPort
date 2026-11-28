package dev.capsulearena.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** One MC-authoritative contact, addressed only to the attacking pilot.
 * Native +120 -> C4B500 is a local 2D confirmation, not a broadcast muzzle sound.
 * serverTick is provenance, not a requested delay or original predictive timing.
 * serverDispatchNanos is comparable only in the integrated-server same-JVM test;
 * never subtract remote machines' monotonic clocks or use it to schedule playback. */
public record HitConfirmationSoundPayload(int ownerId, UUID ownerUuid, int targetId,
        int weaponId, long sequence, long serverTick, long serverDispatchNanos,
        String sourcePath, boolean livingMobExtension, UUID callerUuid,dev.capsulearena.combat.ContactIdentity contactKey)
        implements CustomPacketPayload,dev.capsulearena.combat.SourceHitSoundContact {
    /** CMissile terminal contact with terrain has no recipient actor. */
    public static final int TERRAIN_TARGET = -2;

    public HitConfirmationSoundPayload {
        if (ownerId < 0 || (targetId < 0 && targetId != TERRAIN_TARGET)
                || weaponId <= 0 || sequence <= 0 || serverTick < 0
                || ownerUuid == null || callerUuid == null || sourcePath == null || sourcePath.isBlank())
            throw new IllegalArgumentException("invalid source contact sound");
        if (targetId == TERRAIN_TARGET && (livingMobExtension || contactKey != null || ownerUuid.equals(callerUuid)))
            throw new IllegalArgumentException("terrain sound must name its delivery object");
        if(contactKey!=null&&(contactKey.weaponId()!=weaponId||!contactKey.callerUuid().equals(callerUuid)))
            throw new IllegalArgumentException("actor confirmation identity differs");
    }
    public HitConfirmationSoundPayload(int ownerId,UUID ownerUuid,int targetId,int weaponId,long sequence,
            long serverTick,long serverDispatchNanos,String sourcePath,boolean livingMobExtension,UUID callerUuid) {
        this(ownerId,ownerUuid,targetId,weaponId,sequence,serverTick,serverDispatchNanos,sourcePath,livingMobExtension,callerUuid,null);
    }
    /** Ordinary primary/melee caller is the creator's own attack FSM. */
    public HitConfirmationSoundPayload(int ownerId,UUID ownerUuid,int targetId,int weaponId,long sequence,
            long serverTick,long serverDispatchNanos,String sourcePath,boolean livingMobExtension) {
        this(ownerId,ownerUuid,targetId,weaponId,sequence,serverTick,serverDispatchNanos,sourcePath,livingMobExtension,ownerUuid);
    }
    public static final Type<HitConfirmationSoundPayload> TYPE =
            new Type<>(ResourceLocation.parse("capsulearena:hit_confirmation_sound"));
    public static final StreamCodec<RegistryFriendlyByteBuf, HitConfirmationSoundPayload> STREAM_CODEC =
            StreamCodec.of((buffer, value) -> {
                buffer.writeVarInt(value.ownerId); buffer.writeUUID(value.ownerUuid);
                buffer.writeVarInt(value.targetId); buffer.writeVarInt(value.weaponId);
                buffer.writeVarLong(value.sequence); buffer.writeVarLong(value.serverTick); buffer.writeLong(value.serverDispatchNanos);
                buffer.writeUtf(value.sourcePath, 512); buffer.writeBoolean(value.livingMobExtension); buffer.writeUUID(value.callerUuid);
                ContactIdentityCodec.write(buffer,value.contactKey);
            }, buffer -> new HitConfirmationSoundPayload(buffer.readVarInt(), buffer.readUUID(),
                    buffer.readVarInt(), buffer.readVarInt(), buffer.readVarLong(), buffer.readVarLong(), buffer.readLong(),
                    buffer.readUtf(512), buffer.readBoolean(),buffer.readUUID(),ContactIdentityCodec.read(buffer)));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
