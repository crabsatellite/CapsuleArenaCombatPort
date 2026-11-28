package dev.capsulearena.network;
import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
/** A normal local-world notify1 admission, not a model reload or active-ID diff. */
public record SkillActivationFlashPayload(int actorId,UUID actorUuid,String form,int slot,int skillId,long sequence,long serverTick) implements CustomPacketPayload {
    public SkillActivationFlashPayload {if(actorId<0||actorUuid==null||form==null||form.isBlank()||slot<0||slot>2||skillId<=0||sequence<=0||serverTick<0)throw new IllegalArgumentException("invalid skill flash admission");}
    public static final Type<SkillActivationFlashPayload> TYPE=new Type<>(ResourceLocation.parse("capsulearena:skill_activation_flash"));
    public static final StreamCodec<RegistryFriendlyByteBuf,SkillActivationFlashPayload> STREAM_CODEC=StreamCodec.of((b,v)->{
        b.writeVarInt(v.actorId);b.writeUUID(v.actorUuid);b.writeUtf(v.form,32);b.writeVarInt(v.slot);b.writeVarInt(v.skillId);b.writeVarLong(v.sequence);b.writeVarLong(v.serverTick);
    },b->new SkillActivationFlashPayload(b.readVarInt(),b.readUUID(),b.readUtf(32),b.readVarInt(),b.readVarInt(),b.readVarLong(),b.readVarLong()));
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
